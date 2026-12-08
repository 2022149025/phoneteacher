/*
 * 방문자 기록 (visitor check)
 * 구글 시트의 Apps Script 웹 앱으로 보낸다. 시트 탭과 열 이름:
 *   visitors : id, landingUrl, ip, referer, time_stamp, utm, device   (페이지를 열 때 한 줄)
 *   clicks   : id, button, landingUrl, time_stamp, utm, device        (data-track 이 붙은 단추를 누를 때 한 줄)
 * 다른 시트로 바꾸려면 아래 SHEET_API 만 바꾼다 (README 참고).
 */
(function () {
  var SHEET_API =
    'https://script.google.com/macros/s/AKfycbzU4tsbsOB_Dt-h0dIgYUsugCVhp3k4Hbf4iGRwBvukSW5MsBYKVnoVfHKAP_MCW56R/exec';

  // 같은 방문자는 같은 id (쿠키 180일). 이름·연락처 같은 개인정보는 없다.
  function visitorId() {
    var m = document.cookie.match(/(?:^|; )user=([^;]+)/);
    if (m) return m[1];
    var id = Math.random().toString(36).substring(2, 8).toUpperCase();
    document.cookie = 'user=' + id + '; max-age=' + 180 * 24 * 60 * 60 + '; path=/; SameSite=Lax';
    return id;
  }

  function pad(n) { return n < 10 ? '0' + n : String(n); }
  function timeStamp() {
    var d = new Date();
    return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' ' +
      pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds());
  }

  var device = /Android|webOS|iPhone|iPad|iPod|BlackBerry|IEMobile|Opera Mini/i.test(navigator.userAgent)
    ? 'mobile' : 'desktop';
  var utm = new URLSearchParams(location.search).get('utm') || '';

  function send(table, row) {
    var url = SHEET_API + '?action=insert&table=' + table + '&data=' + encodeURIComponent(JSON.stringify(row));
    // Apps Script 는 다른 주소로 한 번 넘긴 뒤 답한다. 답은 읽지 않으므로 no-cors 로 보낸다.
    // keepalive: 다운로드로 페이지를 떠나도 요청이 끝까지 간다.
    return fetch(url, { mode: 'no-cors', keepalive: true }).catch(function (e) {
      console.log('기록 실패', table, e);
    });
  }

  // IP 는 jsonip.com 에서 받는다. 2초 안에 못 받으면 'unknown' 으로 기록한다.
  function getIp() {
    var timeout = new Promise(function (resolve) { setTimeout(function () { resolve('unknown'); }, 2000); });
    var lookup = fetch('https://jsonip.com')
      .then(function (r) { return r.json(); })
      .then(function (j) { return j.ip || 'unknown'; })
      .catch(function () { return 'unknown'; });
    return Promise.race([lookup, timeout]);
  }

  getIp().then(function (ip) {
    send('visitors', {
      id: visitorId(),
      landingUrl: location.href,
      ip: ip,
      referer: document.referrer,
      time_stamp: timeStamp(),
      utm: utm,
      device: device,
    });
  });

  document.querySelectorAll('[data-track]').forEach(function (el) {
    el.addEventListener('click', function () {
      send('clicks', {
        id: visitorId(),
        button: el.dataset.track,
        landingUrl: location.href,
        time_stamp: timeStamp(),
        utm: utm,
        device: device,
      });
    });
  });
})();
