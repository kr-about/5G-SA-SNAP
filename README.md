# 5G SA SNAP — 5G SA 인증샷 (v0.4.0)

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
- **고성능 속도·지연 측정 (OkHttp 4.12 · v0.4.0 업그레이드)**
  - **국내 고속 미러 우선 + 자동 폴백**: 시작할 때 각 서버에 `Range: bytes=0-0` 프로브를 빠르게(호출당 2.5초 제한) 보내 응답(200/206)하는 서버만 고릅니다. 우선순위는 **KAIST 미러(국내)** `https://ftp.kaist.ac.kr/ubuntu-cd/24.04/ubuntu-24.04.4-desktop-amd64.iso` → **카카오 미러(국내)** `https://mirror.kakao.com/ubuntu-releases/24.04/ubuntu-24.04.4-desktop-amd64.iso` → **Cloudflare** `https://speed.cloudflare.com/__down?bytes=50000000` → **CacheFly** `https://cachefly.cachefly.net/100mb.test` 순서입니다. (국내 미러 두 URL은 릴리스 전 `curl -sI`로 HTTPS 200 OK·`Accept-Ranges: bytes`를 확인했습니다.)
  - **6개 병렬 스트림 + 256KB 버퍼**: `ConnectionPool(10, 5, TimeUnit.MINUTES)`의 OkHttp 클라이언트를 HTTP/1.1로 고정해 6개 스트림이 각각 별도 TCP 연결을 쓰도록 한 뒤 10초 동안 동시에 다운로드합니다(읽기 버퍼 256KB).
  - **피크 3초 슬라이딩 윈도 평균**: 250ms마다 누적 수신 바이트를 샘플링하고, 앞 2.0초(TCP slow-start·5G RRC ramp-up)는 버립니다. t = 2.0s ~ 10.0s 구간에서 **최대 3초 슬라이딩 윈도 처리량(Mbps)** 을 계산해 Download Mbps로 보고합니다. (진행 표시는 `측정 중... 4.3초 · 3초 창 842 Mbps · KAIST 미러(국내)`.)
  - **Keep-Alive Ping**: `connectivitycheck.gstatic.com/generate_204`, `www.google.com/generate_204`, KAIST·카카오 미러 HEAD 중 첫 응답이 가장 빠른 경로를 고른 뒤 2회 워밍업(연결·TLS 준비) 후 같은 연결을 재사용하는 10회 순차 요청을 보냅니다. **Latency ms = 10회 RTT의 하위 25% 분위값(lower quartile, 최솟값도 함께 보관)**, **Jitter ms = 연속 표본 차이의 평균**입니다.
- **🖼️ 2장 비교 합치기 (BEFORE / AFTER)**: 갤러리에서 두 장을 차례로 고릅니다 — "첫 번째 사진 (비교 전 · 일반 5G)" → "두 번째 사진 (5G SA)". 두 사진을 1080×1350 캔버스에 위아래로 합성하고 위 사진엔 `BEFORE · 일반 5G`(짙은 알약), 아래 사진엔 `AFTER · 5G SA`(라임 알약) 뱃지, 가운데 `VS` 마커, 아래 푸터에 위치·촬영 시각·해시태그를 넣습니다. 합성 결과는 미리보기 다이얼로그에서 갤러리 저장 또는 공유할 수 있습니다.
- **체험단 미션 카운터 (SharedPreferences)**
  - **지정 장소 20곳 체크리스트**: `📍 지정 장소 선택 (20곳)` 버튼에 `완료 X/20`이 표시됩니다. 다이얼로그의 체크박스로 방문한 곳을 표시하면(체크한 곳은 현재 위치 칸에도 들어갑니다) 앱을 껐다 켜도 유지됩니다. `현재 위치만 지정` 으로 방문 체크 없이 라벨만 바꿀 수도 있습니다.
  - **오늘 찍은 인증샷 N장**: 갤러리에 저장할 때마다(메인 HUD 저장·2장 비교 합성 저장 모두) 자동으로 +1 되고, `인스타 3장 x/3`, `블로그 8장 x/8` 진행 막대와 달성 시 ✓ 표시가 함께 갱신됩니다. 날짜가 바뀌면 0장부터 다시 셉니다. `오늘 기록 초기화` 로 오늘 숫자만 0으로 되돌릴 수 있습니다(갤러리 사진은 그대로).
- **🎥 실시간 게이지 (릴스·쇼츠용)**: `🎥 실시간 게이지` 버튼으로 열리는 전용 다크 스튜디오 화면(`LiveGaugeActivity`).
  - 화면 녹화용 몰입형 전체 화면. 큰 애니메이션 Mbps 숫자(3초 슬라이딩 윈도, 250ms마다 갱신, 220ms 값 보간), `최고 N Mbps`, 현재 `5G SA/NSA` 뱃지, Latency·Jitter(3초마다 keep-alive 핑, 최근 3회 중앙값), 측정 시간(`00:12`), 현재 위치, 1초마다 갱신되는 타임스탬프, KT 해시태그 워터마크(`#KT5G네트워크슬라이싱 #KT5G #KTSA`).
  - 커스텀 뷰 `SpeedGraphView` 가 250ms 샘플마다 오른쪽 끝에 점을 추가하고 최대 15초(60점)를 옆으로 스크롤하며 라인 + 그라데이션 영역 그래프를 그립니다. y축은 자동 스케일, 우측 상단에 최고 속도 표시.
  - 맨 아래 `▶ 측정 시작` / `■ 측정 중지` 버튼. 중지는 언제든 가능하며 연속 측정이라 30초 이상 릴스·쇼츠 영상도 그대로 찍을 수 있습니다. 화면이 백그라운드로 가면 자동으로 멈춥니다.
- **체험단 미션 · SNS 바로 공유**
  - 기본 해시태그 `#KT5G네트워크슬라이싱 #KT5G #KTSA`(편집·자동 저장)와 인스타그램 멘션 `@kt.corp`를 `SharedPreferences`에 보관합니다.
  - `인스타` / `블로그` / `유튜브` 버튼: 선택한 라벨·장소·측정값·해시태그(인스타는 `@kt.corp` 포함)가 담긴 캡션을 클립보드에 복사한 뒤, HUD 이미지를 캐시에 저장해 `FileProvider` URI로 해당 앱(`com.instagram.android` / `com.nhn.android.blog` / `com.google.android.youtube`)에 `Intent.ACTION_SEND`로 바로 공유합니다. 해당 앱이 없으면 `Intent.createChooser`로 폴백합니다.
  - `필수 태그 복사` 버튼과 접이식 **채널별 미션 조건** 카드(체험기간 12/22~2/28, 후기 제출 ~1/15, 인스타·블로그·유튜브·공통 조건).
- **실제 GPS + 한국어 주소**: `LocationManager` + `Geocoder(Locale.KOREA)`로 현재 도로명/동 주소를 자동 입력합니다.
- **HUD 스타일 4종**: `NRC 볼드`, `스트라바 글래스`, `SA 패스 카드`, `미니멀`. 1080×1350 `Bitmap`에 `Canvas`로 렌더링합니다. 뱃지 알약은 글자 길이에 맞춰 넓어지고 넘치면 자동 축소됩니다.
- **저장 & 공유**: `MediaStore.Images.Media`로 갤러리(`Pictures/5G-SA-SNAP`)에 저장합니다. `FileProvider` + `Intent.ACTION_SEND` 공유 시트로 SNS에 바로 올립니다.
- **사용법 안내**: 상단 `사용법` 버튼으로 언제든 열 수 있고, v0.4.0 첫 실행 시 "한눈에 보는 사용법" 다이얼로그를 한 번 보여줍니다.

## 변경 이력

- **v0.4.0** — 국내 미러(KAIST·카카오) 우선 속도 측정 + 6스트림·256KB·10초·피크 3초 슬라이딩 윈도, keep-alive 핑(lower-quartile), 2장 비교 합치기(BEFORE/AFTER), 지정 장소 20곳 체크리스트(완료 X/20)와 오늘 찍은 인증샷 카운터(인스타 3/블로그 8), 실시간 게이지 모드(`LiveGaugeActivity` + `SpeedGraphView`)
- **v0.3.0** — 5G SA/NSA 모드 라벨, 비교 라벨 2종, keep-alive 핑 + 4스트림 8초 다운로드, SNS 바로 공유
- **v0.2.0** — 표시 정보 기반 5G SA 감지, 속도 측정 안정화, 갤러리 저장

## 빌드

GitHub Actions(`.github/workflows/build.yml`)가 푸시마다 `gradle assembleDebug`로 APK를 만들고 `5G-SA-SNAP-debug` 아티팩트로 업로드합니다.

로컬에서 빌드하려면 JDK 17과 Android SDK(compileSdk 34)가 필요합니다.

```bash
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

## 다운로드

`https://github.com/kr-about/5G-SA-SNAP/raw/apk/5G-SA-SNAP.apk`
