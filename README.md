# 5G SA SNAP — 5G SA 인증샷 (v0.3.0)

5G SA 네트워크 환경을 한 장의 사진으로 인증하는 안드로이드 앱입니다. (Kotlin · minSdk 26 · targetSdk 34)

## 기능

- **카메라 + 갤러리**: CameraX 라이브 미리보기(`PreviewView` + `ImageCapture`) 위에 HUD가 실시간으로 겹쳐 보이고, `ActivityResultContracts.GetContent`로 갤러리 사진도 불러올 수 있습니다.
- **5G SA(단독모드) vs 5G NSA(범용모드) 구분**: `ConnectivityManager` + `TelephonyManager` + `TelephonyDisplayInfo.overrideNetworkType`으로 판별합니다.
  - API 31+: `TelephonyCallback.DisplayInfoListener`, API 30: `PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED`
  - `NETWORK_TYPE_NR` / `OVERRIDE_NETWORK_TYPE_NR_ADVANCED` → **5G SA (단독모드)** · HUD 뱃지 `5G SA 단독모드`
  - `OVERRIDE_NETWORK_TYPE_NR_NSA` / `NR_NSA_MMWAVE` / `ServiceState nrState=CONNECTED` → **5G NSA (범용모드 · LTE 겸용)** · HUD 뱃지 `5G NSA 범용모드`
  - `LTE` → `LTE`, `Wi-Fi` → `Wi-Fi (5G 측정을 위해 Wi-Fi를 꺼주세요)`
  - 표시 정보가 바뀌면 UI를 즉시 갱신합니다.
- **인증샷 비교 라벨 2종**: 실제 망 제어가 아닌 인증샷 표기용 라벨입니다.
  - `5G SA 슬라이싱` — 태그 `KT 5G SA 네트워크 슬라이싱 체험단`
  - `일반 5G (NSA) 비교` — 태그 `KT 5G 일반망(NSA) 비교 측정`
  - 라벨 아래에 "실제 망 슬라이싱은 12/22~2/28 지정 장소에서 KT 기지국이 적용하며, 여기서는 인증샷 표기 라벨만 선택합니다." 안내를 항상 표시합니다.
- **정밀 속도·지연 측정 (OkHttp 4.12)**
  - **Ping / Jitter**: `https://www.google.com/generate_204`로 2회 워밍업(연결 풀·HTTP/2 keep-alive 준비) 후, 같은 연결을 재사용해 10회 순차 GET. 핸드셰이크가 표본에 섞이지 않아 실제 RTT가 나옵니다. 표시값은 10회의 중앙값(median), 지터는 연속 표본 차이의 평균입니다.
  - **다운로드**: `https://speed.cloudflare.com/__down?bytes=50000000`(모바일 Chrome User-Agent)을 4개 병렬 스트림으로 8초간 내려받습니다. 응답이 non-200이거나 실패하면 `https://cachefly.cachefly.net/100mb.test` → `https://proof.ovh.net/files/100Mb.dat` 순서로 폴백합니다. 앞 1.5초(TCP slow-start·5G RRC ramp-up)는 버리고 **1.5초~8.0초 정상 구간에서 받은 바이트로 Mbps**를 계산합니다. 진행 표시는 `측정 중... 6.2초 · 842 Mbps`.
- **체험단 미션 · SNS 바로 공유**
  - 기본 해시태그 `#KT5G네트워크슬라이싱 #KT5G #KTSA`(편집·자동 저장)와 인스타그램 멘션 `@kt.corp`를 `SharedPreferences`에 보관합니다.
  - `📍 지정 장소 선택 (20곳)` — KT 체험단 지정 장소 20곳 목록에서 고르면 위치 칸에 들어갑니다.
  - `인스타` / `블로그` / `유튜브` 버튼: 선택한 라벨·장소·측정값·해시태그(인스타는 `@kt.corp` 포함)가 담긴 캡션을 클립보드에 복사한 뒤, HUD 이미지를 캐시에 저장해 `FileProvider` URI로 해당 앱(`com.instagram.android` / `com.nhn.android.blog` / `com.google.android.youtube`)에 `Intent.ACTION_SEND`로 바로 공유합니다. 해당 앱이 없으면 `Intent.createChooser`로 폴백합니다.
  - `필수 태그 복사` 버튼과 접이식 **채널별 미션 조건** 카드(체험기간 12/22~2/28, 후기 제출 ~1/15, 인스타·블로그·유튜브·공통 조건).
- **실제 GPS + 한국어 주소**: `LocationManager` + `Geocoder(Locale.KOREA)`로 현재 도로명/동 주소를 자동 입력합니다.
- **HUD 스타일 4종**: `NRC 볼드`, `스트라바 글래스`, `SA 패스 카드`, `미니멀`. 1080×1350 `Bitmap`에 `Canvas`로 렌더링합니다. 뱃지 알약은 글자 길이에 맞춰 넓어지고 넘치면 자동 축소됩니다.
- **저장 & 공유**: `MediaStore.Images.Media`로 갤러리(`Pictures/5G-SA-SNAP`)에 저장합니다. `FileProvider` + `Intent.ACTION_SEND` 공유 시트로 SNS에 바로 올립니다.
- **사용법 안내**: 상단 `사용법` 버튼으로 언제든 열 수 있고, 첫 실행 시 "한눈에 보는 사용법" 다이얼로그를 한 번 보여줍니다.

## 빌드

GitHub Actions(`.github/workflows/build.yml`)가 푸시마다 `gradle assembleDebug`로 APK를 만들고 `5G-SA-SNAP-debug` 아티팩트로 업로드합니다.

로컬에서 빌드하려면 JDK 17과 Android SDK(compileSdk 34)가 필요합니다.

```bash
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

## 다운로드

`https://github.com/kr-about/5G-SA-SNAP/raw/apk/5G-SA-SNAP.apk`
