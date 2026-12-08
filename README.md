# 폰선생

물어볼 사람 없는 어르신이 스마트폰을 쓰다 막혔을 때, AI가 화면을 같이 보고 목소리와 화면 표시로 다음에 누를 곳을 알려 주는 Android 앱입니다.

이 저장소에는 세 가지가 들어 있습니다.

| 폴더·파일 | 내용 |
| --- | --- |
| `landing/` | **랜딩 웹페이지.** 앱 소개 + APK 내려받기 + 방문자 기록(구글 시트) |
| `apps-script/Code.gs` | 방문자 기록을 시트에 쓰는 구글 Apps Script (내 시트로 바꿀 때 사용) |
| `netlify.toml` | Netlify 배포 설정 (`landing/` 폴더를 그대로 올림) |
| `android/` | 앱 소스 코드. 빌드 방법은 [android/README.md](android/README.md) |
| `PRD.md`, `docs/design-policy.md` | 기획서, 어르신용 디자인 정책 |

- 소스 코드: https://github.com/2022149025/phoneteacher
- 배포된 페이지: **https://<사이트 이름>.netlify.app** ← 배포 후 실제 주소로 바꿔 적습니다
- 방문자 기록 시트: https://docs.google.com/spreadsheets/d/1z4XlRQnFBxTEuPCZQXfVWjWEOpuMP0m8axpTn9IY5ZU/edit?usp=sharing

---

## 1. 랜딩 페이지가 하는 일

1. 페이지를 열면 시트의 **`visitors`** 탭에 한 줄이 기록됩니다.
2. **앱 내려받기** 단추를 누르면
   - `landing/download/phoneteacher.apk`(폰선생 시험판 0.1.0)가 내려받아지고,
   - 시트의 **`clicks`** 탭에 `button = apk_download` 한 줄이 기록됩니다.

시트에 기록되는 값:

| 탭 | 열 | 뜻 |
| --- | --- | --- |
| `visitors` | `id` | 방문자 구분값. 무작위 6글자, 쿠키에 180일 저장 (같은 사람이 다시 오면 같은 값) |
| | `landingUrl` | 연 페이지 주소 (`?utm=` 포함) |
| | `ip` | 방문자 IP (`jsonip.com`에서 받음. 2초 안에 못 받으면 `unknown`) |
| | `referer` | 어디서 링크를 눌러 왔는지 |
| | `time_stamp` | 방문 시각 (방문자 기기 시간, `YYYY-MM-DD HH:MM:SS`) |
| | `utm` | 주소 끝 `?utm=값`의 값. 홍보 경로 구분용 (예: `?utm=kakao`) |
| | `device` | `mobile` 또는 `desktop` |
| `clicks` | `id`, `landingUrl`, `time_stamp`, `utm`, `device` | 위와 같음 |
| | `button` | 누른 단추. 지금은 `apk_download` 하나 |

이름·전화번호 같은 개인정보는 받지 않습니다.

## 2. 내 컴퓨터에서 실행하기

빌드가 필요 없는 정적 페이지입니다 (HTML·CSS·JS만 사용, 설치할 패키지 없음).

```bash
git clone https://github.com/2022149025/phoneteacher.git
cd phoneteacher
```

아래 셋 중 편한 방법 하나로 엽니다.

- **가장 쉬운 방법:** `landing/index.html`을 더블클릭해 브라우저로 엽니다.
- **Python이 있으면:**
  ```bash
  python -m http.server 8000 --directory landing
  ```
  브라우저에서 http://localhost:8000 을 엽니다.
- **Node.js가 있으면:**
  ```bash
  npx serve landing
  ```
  화면에 나온 주소(보통 http://localhost:3000)를 엽니다.

### 동작 확인

1. 페이지를 엽니다. 홍보 경로를 시험하려면 주소 끝에 `?utm=test`를 붙여 엽니다 (예: http://localhost:8000/?utm=test).
2. [방문자 기록 시트](https://docs.google.com/spreadsheets/d/1z4XlRQnFBxTEuPCZQXfVWjWEOpuMP0m8axpTn9IY5ZU/edit?usp=sharing)의 `visitors` 탭 맨 아래에 새 줄이 생겼는지 봅니다. 몇 초 걸릴 수 있습니다.
3. **앱 내려받기**를 누릅니다. `phoneteacher.apk`가 내려받아지고, `clicks` 탭에 `apk_download` 줄이 생깁니다.
4. 기록이 안 되면 브라우저 개발자 도구(F12) → Network 탭에서 `script.google.com` 요청이 나갔는지 확인합니다. 광고 차단 확장 프로그램이 막을 수 있습니다.

## 3. Netlify에 배포하기

저장소 맨 위의 `netlify.toml`이 `landing/` 폴더를 올리도록 정해 두었습니다. 빌드 명령은 없습니다.

### 방법 A. GitHub 저장소와 연결 (push하면 저절로 다시 배포)

1. https://app.netlify.com 에 로그인 → **Add new project → Import an existing project → GitHub**.
2. 이 저장소를 고릅니다.
3. 설정은 `netlify.toml`에서 읽으므로 그대로 둡니다. (Publish directory가 `landing`으로 보이면 맞습니다.)
4. **Deploy**를 누릅니다. 1분쯤 뒤 `https://<임의 이름>.netlify.app` 주소가 생깁니다.
5. **Site configuration → Change site name**에서 주소를 바꿀 수 있습니다 (예: `phoneteacher` → https://phoneteacher.netlify.app).

### 방법 B. 끌어다 놓기 (GitHub 없이)

1. https://app.netlify.com/drop 을 엽니다.
2. `landing` 폴더를 통째로 끌어다 놓습니다.
   - 이 방법은 `netlify.toml`을 읽지 않습니다. 페이지와 내려받기는 그대로 되지만, APK 파일의 설치 파일 표시(Content-Type)는 빠집니다.

### 방법 C. Netlify CLI

```bash
npm install -g netlify-cli
netlify login
netlify deploy --prod      # 저장소 맨 위에서 실행. netlify.toml 의 publish = "landing" 을 씁니다
```

## 4. 내 구글 시트로 바꾸기 (선택)

기본값은 위의 방문자 기록 시트로 보냅니다. 다른 시트에 기록하려면:

1. 새 구글 시트를 만들고 탭 두 개를 만듭니다. 첫 줄에 열 이름을 **똑같이** 씁니다.
   - `visitors`: `id` `landingUrl` `ip` `referer` `time_stamp` `utm` `device`
   - `clicks`: `id` `button` `landingUrl` `time_stamp` `utm` `device`
2. 시트 메뉴 **확장 프로그램 → Apps Script**를 열고, [apps-script/Code.gs](apps-script/Code.gs) 내용을 붙여 넣고 저장합니다.
3. **배포 → 새 배포 → 유형: 웹 앱**, 다음 사용자 인증 정보로 실행: **나**, 액세스 권한: **모든 사용자** → **배포**. 처음에는 구글 계정 권한 허용을 묻습니다.
4. 받은 웹 앱 주소(`https://script.google.com/macros/s/.../exec`)를 [landing/tracker.js](landing/tracker.js)의 `SHEET_API`에 넣습니다.
5. 브라우저에서 아래 주소를 열어 `{"ok":true}`가 나오고 `visitors` 탭에 줄이 생기면 성공입니다.
   ```
   <웹 앱 주소>?action=insert&table=visitors&data={"id":"TEST01","device":"desktop"}
   ```

Apps Script 코드를 고친 뒤에는 **배포 관리 → 수정 → 버전: 새 버전**으로 다시 배포해야 반영됩니다.

## 5. 앱(APK) 설치와 교체

- 페이지에서 받은 APK를 Android 8.0 이상 휴대폰에서 열어 설치합니다.
  - '출처를 알 수 없는 앱' 창이 뜨면 **설정 → 이 출처 허용**을 켭니다.
  - 접근성 켜기가 막혀 있으면 **설정 → 애플리케이션 → 폰선생 → ⋮ → 제한된 설정 허용**을 누릅니다.
- **AI 연결:** 시험판은 디버그 빌드라서, 휴대폰마다 Firebase App Check 디버그 토큰을 콘솔에 등록해야 AI가 대답합니다. 자세한 내용은 [android/README.md](android/README.md)의 "처음 준비"를 봅니다.
- **새 APK로 바꾸기:** 앱을 다시 빌드한 뒤 파일을 덮어쓰고 배포합니다.
  ```powershell
  # 빌드 방법은 android/README.md (한글 경로 문제로 subst W: 사용)
  W:\gradlew.bat -p W:\ assembleDebug
  Copy-Item android\app\build\outputs\apk\debug\app-debug.apk landing\download\phoneteacher.apk
  ```
  버전이나 크기가 바뀌면 `landing/index.html`의 "시험판 0.1.0 · 약 64MB" 문구도 고칩니다.

## 6. 파일 구조

```
landing/
├─ index.html              페이지 (소개, 내려받기 단추, 사용법, 설치법)
├─ style.css               디자인 (흰색·검정·파랑, 글자 22px 이상, 그라데이션 없음)
├─ tracker.js              방문자·클릭 기록 → 구글 시트
├─ images/app-icon.png     앱 아이콘
└─ download/phoneteacher.apk   앱 설치 파일
apps-script/Code.gs        시트 기록용 Apps Script (내 시트로 바꿀 때)
netlify.toml               Netlify 설정
```
