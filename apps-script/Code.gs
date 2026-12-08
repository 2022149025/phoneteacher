/**
 * 방문자 기록용 구글 Apps Script (예시).
 * 랜딩 페이지(tracker.js)가 이 웹 앱으로 GET 요청을 보낸다:
 *   ?action=insert&table=<시트 탭 이름>&data=<JSON 문자열>
 * 탭의 첫 줄(머리글)과 같은 이름의 값을 그 열에 넣어 한 줄을 추가한다.
 *
 * 쓰는 법 (README "내 구글 시트로 바꾸기" 참고)
 * 1. 구글 시트에 탭 visitors, clicks 를 만들고 첫 줄에 열 이름을 쓴다.
 *      visitors: id | landingUrl | ip | referer | time_stamp | utm | device
 *      clicks  : id | button | landingUrl | time_stamp | utm | device
 * 2. 시트 메뉴 확장 프로그램 → Apps Script 에 이 코드를 붙여 넣는다.
 * 3. 배포 → 새 배포 → 웹 앱, 실행: 나, 액세스: 모든 사용자 → 배포.
 * 4. 받은 /exec 주소를 landing/tracker.js 의 SHEET_API 에 넣는다.
 */
var ALLOWED_TABLES = ['visitors', 'clicks', 'tab_final'];

function doGet(e) {
  var p = (e && e.parameter) || {};
  if (p.action !== 'insert') return json({ ok: false, error: 'unknown action' });
  if (ALLOWED_TABLES.indexOf(p.table) < 0) return json({ ok: false, error: 'unknown table' });

  var row;
  try {
    row = JSON.parse(p.data || '{}');
  } catch (err) {
    return json({ ok: false, error: 'bad data' });
  }

  var sheet = SpreadsheetApp.getActiveSpreadsheet().getSheetByName(p.table);
  if (!sheet) return json({ ok: false, error: 'no sheet ' + p.table });

  var lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    var headers = sheet.getRange(1, 1, 1, sheet.getLastColumn()).getValues()[0];
    var values = headers.map(function (h) {
      var v = row[h];
      return v === undefined || v === null ? '' : String(v).substring(0, 500);
    });
    sheet.appendRow(values);
  } finally {
    lock.releaseLock();
  }
  return json({ ok: true });
}

function json(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}
