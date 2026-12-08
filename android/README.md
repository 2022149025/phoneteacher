# 도와줘 — Android 앱

[PRD](../PRD.md)의 F1~F5를 구현한 프로토타입이다. 디자인은 [디자인 정책](../docs/design-policy.md)을 따른다.

## 구조

| 폴더 | 하는 일 | PRD |
| --- | --- | --- |
| `ui/` | 홈 화면, 처음 설치 때 허락 받기, 디자인 토큰(`ui/theme/Tokens.kt`) | 6장 동의·접근성 |
| `session/StartHelpActivity` | 홈 단추·상단 칸 → 화면 같이 보기 허락 창 | 4장 흐름 |
| `session/HelpSessionService` | 도와주는 동안 전체 흐름을 돌리는 서비스 | 4장 흐름 |
| `capture/ScreenCapturer` | 화면 1초 1장, 긴 변 768px JPEG | F1 |
| `a11y/GuideAccessibilityService` | 화면 글자·단추 위치 읽기, 누름 감지, 안내 창 그리기 | F1, F4 |
| `privacy/PrivacyMasker` | 비밀번호 칸 + 계좌·카드·주민번호 모양 숫자를 기기 안에서 검정으로 가림 | 6장 개인정보 |
| `privacy/SafetyGuard` | 송금·결제·비밀번호 단계면 안내를 멈춤 | 6장 안전 |
| `ai/LiveHelper`, `ai/Prompts` | Firebase AI Logic → Gemini Live (음성 대화, 끼어들기, 함수 호출) | F2, F3 |
| `overlay/` | 동그라미·화살표, 안내 글자, 듣는 중 판, 멈춤 화면 / AI 위치를 접근성 정보로 확인 | F4, 10장 |
| `tile/HelpTileService` | 상단 빠른 설정 '도와줘' 칸 | F5 |
| `data/UsageLog` | 사용 기록(화면·목소리·대화 내용 없음) → Firestore | 2장 지표 |

설계 메모
- 안내 동그라미는 '다른 앱 위 표시' 권한이 아니라 **접근성 서비스 창**으로 그린다. Android 12부터 다른 앱 위 창은 아래로 가는 터치를 막지만, 접근성 창은 막지 않는다. 그래서 받아야 할 권한이 하나 줄었다.
- AI는 `point_at(x, y, label, sentence)` 함수로 누를 곳을 알려 온다. 앱은 같은 글자의 단추를 화면 구조에서 찾아 위치를 바로잡는다(`TargetResolver`). 찾지 못한 안내 수는 `unverifiedSteps`로 기록해 안내 정확도 지표에 쓴다.
- 위험 단계는 AI보다 먼저 기기 안에서 잡는다. 잡히면 화면을 더 보내지 않고 AI 연결도 닫는다.

## 처음 준비

1. **Android Studio** (최신 안정판)를 설치하고 이 `android` 폴더를 연다. JDK와 Android SDK는 Studio가 함께 설치한다.
   - **경로에 한글이 있으면 빌드가 거부된다** (예: `바탕 화면`). 프로젝트를 `C:\dev\dowajwo`처럼 영문 경로로 옮기거나, 가상 드라이브로 연결해서 연다.
     ```powershell
     subst W: "C:\Users\<사용자>\OneDrive\바탕 화면\help me\android"
     ```
   - 명령줄 빌드: `W:\gradlew.bat assembleDebug` (JDK 17, `local.properties`의 `sdk.dir` 필요)
   - 단위 테스트: `W:\gradlew.bat testDebugUnitTest` (휴대폰 없이 PC에서 돈다. `app/src/test/`)
     - 위험 단계 감지(`SafetyGuardTest`), 번호 가림(`SensitiveNumberTest`), AI 위치 보정(`TargetResolverTest`), AI 규칙 문장(`PromptsTest`)
2. **Firebase 프로젝트**
   1. Firebase 콘솔에서 프로젝트를 만들고 Android 앱(`kr.dowajwo.app`)을 추가한다.
   2. 받은 `google-services.json`을 `app/` 폴더에 넣는다. 이 파일이 없으면 빌드가 실패한다.
   3. **AI Logic**에서 Gemini Developer API를 켠다.
   4. **Authentication**에서 익명 로그인을 켠다.
   5. **Firestore**를 만든다.
   6. **App Check**에 Play Integrity를 등록한다.
3. **Live 모델 이름**: `gradle.properties`의 `dowajwo.liveModel`을 AI Logic에서 쓸 수 있는 Live 모델 이름으로 맞춘다.
4. **디버그 빌드의 App Check**: 앱을 처음 실행하면 Logcat에 `DebugAppCheckProvider` 디버그 토큰이 찍힌다. 이 토큰을 콘솔 App Check > 디버그 토큰에 등록한다.

### Firestore 보안 규칙 (예시)

```
rules_version = '2';
service cloud.firestore {
  match /databases/{db}/documents {
    match /sessions/{id} {
      allow create: if request.auth != null && request.resource.data.uid == request.auth.uid;
      allow read, update, delete: if false;
    }
  }
}
```

## 어르신 휴대폰에 설치할 때 (파일럿)

- APK로 직접 설치하면 Android 13부터 접근성 켜기가 막혀 있다. 이렇게 푼다.
  1. **설정 > 애플리케이션 > 도와줘 > ⋮ > 제한된 설정 허용**을 누른다.
  2. **접근성 > 도와줘**를 켠다.
- Android 12 이하는 앱이 상단 칸을 대신 넣을 수 없다. 빠른 설정 판 편집에서 '도와줘' 칸을 **첫 줄 맨 앞**으로 옮겨 드린다.
- 화면을 손가락으로 내리는 동작은 처음 한 번 함께 해 본다.

## 아직 확인하지 못한 것

- **빌드:** `assembleDebug`는 통과했다(2026-12-06, Kotlin 2.4.21 · AGP 8.11.1 · Firebase BOM 35.2.0). 이때는 실제 Firebase 설정 대신 임시 `google-services.json`을 썼으므로, AI 연결은 아직 실제로 해 보지 않았다.
- **에뮬레이터 (2026-12-06, Android 15 / API 35):** 처음 허락 받기 4단계, 상단 '도와줘' 칸 → 허락 창, 듣는 중 판, 안내 동그라미(접근성 정보로 위치 보정)와 아래 앱으로 터치 통과, 생각 중 → 완료 판('또 물어볼래요'/'끝내기'), 위험 멈춤 화면, 도움 중 접근성이 꺼질 때 멈춤(앱 안 죽음)을 확인했다. AI 답 대신 디버그 빌드의 `debug/FakeAiReceiver`로 AI 함수 호출을 흉내 냈다.
  ```
  adb shell am broadcast -n kr.dowajwo.app/.debug.FakeAiReceiver -a fake_ai --ez on true   # AI 연결 대신 흉내
  adb shell "am broadcast -n kr.dowajwo.app/.debug.FakeAiReceiver -a point --ei x 300 --ei y 1100 --es label 연결된\ 기기 --es sentence 여기를\ 누르세요"
  adb shell am broadcast -n kr.dowajwo.app/.debug.FakeAiReceiver -a unsafe   # 또는 -a done
  ```
  - 도움 중에 `uiautomator dump`를 쓰면 시스템이 접근성 서비스를 끊는다. 이때 도움이 멈추는 것이 맞는 동작이다.
- **실제 휴대폰:** 화면 같이 보기 허락 창이 매번 뜨는지, 접근성 창이 다른 앱 터치를 막지 않는지, 사투리 인식이 되는지는 실제 휴대폰으로 확인해야 한다.
- **비용 상한:** 1회 사용 시간은 `dowajwo.maxSessionMinutes`(기본 10분)로만 막아 두었다. PRD 비용 상한이 정해지면 고친다.
