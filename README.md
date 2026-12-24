# 5G SA SNAP — 5G SA 텔레메트리 카메라 (v0.9.0)

5G SA 네트워크 환경의 속도·지연·혼잡을 프로급 텔레메트리 카메라처럼 한 장의 사진(또는 영상)에 담는 안드로이드 앱입니다. (Kotlin · minSdk 26 · targetSdk 34)

## 기능

- **스플래시 / 인트로 랜딩 화면 (v0.7.1)**: 앱을 켜면 `#05070B` 다크 스튜디오 배경(라임·KT 레드 글로우) 위에 `5G SA` 신호 엠블럼과 퍼지는 펄스 링, `5G SA SNAP` 타이틀, `LIVE TELEMETRY CAMERA` 서브타이틀, 하단 얇은 로딩 바(`SIGNAL LOCKING...` → `READY`)가 페이드 인으로 나타난 뒤 약 1.3초 후 메인 화면으로 페이드 전환됩니다(`SplashActivity`, 런처 진입점 · `Theme.SaSnap.Splash`로 콜드 스타트 흰 화면 깜빡임 없음).
- **하단 2탭 (📷 카메라 | 🗺 스팟 맵) + 방문 스팟 맵 (v0.9.0)**: 화면 맨 아래 상시 탭 바에서 카메라 화면과 `🗺 스팟 맵`(osmdroid 6.1.18 · OpenStreetMap 타일, API 키 불필요)을 오가요. 탭을 바꿔도 촬영 사진·측정값·장소 태그·카메라 상태는 그대로이고, 카메라 탭으로 돌아오면 미리보기를 다시 바인딩해요. 맵 화면에는 `공식 X/20 완료 · 총 N회 방문 · 내 장소 M곳` 요약, 범례(파랑 미방문 · 민트 1회 · 골드 재방문 2+ · 보라 인기 · 주황 내 장소), 필터 칩(`전체`/`공식 20`/`방문 완료`/`재방문 2+`/`인기 15`/`내 장소`), 이동 칩(`서울`/`전국`/`📍 내 위치`/`＋ 현재 위치에 장소 추가`)이 있어요. 마커를 탭하면 하단 상세 카드에서 `🏷 태그로 쓰기` · `+1 방문` · `−1` · `삭제`(내 장소만)와 방문 횟수·최근 방문 시각·현재 위치에서의 거리를 보여 줘요. 마커는 방문 상태에 따라 색이 바뀌고 재방문 2회 이상은 숫자(2, 3…)가 찍히며, 인기 장소는 보라 테두리, 내 장소는 주황 테두리로 구분돼요.
- **✏️ 장소명 직접 입력 · 내 장소 저장 (v0.9.0)**: 주소 대신 호텔·건물·가게 이름을 직접 적어 HUD·사진에 표시할 수 있어요. `🏷 현재 장소 태그 선택` 목록의 `✏️ 직접 입력` 버튼, 또는 `수치 · 위치 직접 입력` 패널의 `💾 이름 저장` 버튼(또는 장소 요약줄을 탭)으로 열리는 다이얼로그에서 이름을 적고 `내 장소 목록에 저장(지도 표시)`를 체크하면(기본 체크) `custom_spots_v1`에 저장돼요. 현재 위치 좌표가 있으면 함께 저장해 스팟 맵에 주황 마커로 표시돼요.
- **✅ 방문 횟수 · 재방문 추적 (v0.9.0)**: `visit_records_v1`에 장소별 `{count, lastVisitedAt}`을 저장해 공식 20곳·인기 15곳·내 장소 모두 방문 횟수를 쌓아요(예전 `visited_spots_v1` 체크는 처음 읽을 때 count=1로 자동 이관하고 계속 미러링). `공식 20곳 방문 기록` 목록은 방문한 곳도 숨기지 않고 스팟마다 `미방문` / `1회 방문 · MM/DD` / `재방문 2회 · MM/DD`와 `−` · `+1 방문` 버튼을 보여 주고, 장소 요약줄에는 `서울 명동 일대 [공식 · 2회 방문]`처럼 분류와 방문 횟수가 표시돼요. 패널의 `➕ +1 방문` 버튼으로 현재 장소 태그의 방문을 바로 기록할 수 있어요.
- **카메라 + 갤러리**: CameraX 라이브 미리보기(`PreviewView` + `ImageCapture`) 위에 HUD가 실시간으로 겹쳐 보이고, `ActivityResultContracts.GetContent`로 갤러리 사진도 불러올 수 있습니다. 촬영·녹화 결과가 있으면 `🔄 다시 찍기` 버튼이 나타나 누르는 즉시 라이브 카메라로 돌아가 다시 찍을 수 있습니다(v0.8.1 — 카메라 재바인딩 포함).
- **📷 사진 모드 | 🎬 동영상 모드 전환**: 미리보기 바로 아래 칩으로 촬영 모드를 바꿉니다.
  - **동영상 모드**는 CameraX `VideoCapture` + `Recorder`(`camera-video` 1.3.4)로 카메라 MP4를 직접 촬영합니다. `🎬 녹화 시작`을 누르면 갤러리(`Movies/5G-SA-SNAP/5G-SA-SNAP_yyyyMMdd_HHmmss.mp4`)에 `MediaStoreOutputOptions`로 저장하고, 미리보기 위에 `● REC 00:00 / 30초 권장` 배지가 실시간으로 갱신됩니다(30초 달성 시 `30초 달성 ✓` 강조). 마이크(`RECORD_AUDIO`) 권한이 있으면 소리를 함께 녹음하고, 거절하면 무음으로 녹화합니다. `■ 녹화 중지`로 마치면 오늘 영상 카운터가 +1 되고, `유튜브`·`인스타` 버튼이 녹화한 MP4를 `Intent.ACTION_SEND`(`video/mp4`)로 공유합니다.
- **5G SA(단독모드) vs 5G NSA(범용모드) 구분**: `ConnectivityManager` + `TelephonyManager` + `TelephonyDisplayInfo.overrideNetworkType`으로 판별합니다.
  - API 31+: `TelephonyCallback.DisplayInfoListener`, API 30: `PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED`
  - `NETWORK_TYPE_NR` / `OVERRIDE_NETWORK_TYPE_NR_ADVANCED` → **5G SA (단독모드)** · HUD 뱃지 `5G SA 단독모드`
  - `OVERRIDE_NETWORK_TYPE_NR_NSA` / `NR_NSA_MMWAVE` / `ServiceState nrState=CONNECTED` → **5G NSA (범용모드 · LTE 겸용)** · HUD 뱃지 `5G NSA 범용모드`
  - `LTE` → `LTE`, `Wi-Fi` → `Wi-Fi (5G 측정을 위해 Wi-Fi를 꺼주세요)`
  - 표시 정보가 바뀌면 UI를 즉시 갱신합니다.
- **군집도 · 혼잡도 칩 4종**: `여유` · `보통` · `혼잡` · `초혼잡`을 한 번에 누르면 HUD와 캡션에 `군집도: 여유`처럼 표시됩니다. HUD 4가지 스타일 모두에서 선택한 군집도가 색상 배지/컬러 라인으로 강조되고, 라이브 속도캠 화면과 공유 캡션에도 함께 표시됩니다. 기본 태그라인은 `KT 5G SA`이며 태그라인 영역에서 자유롭게 고칠 수 있습니다.
- **고성능 속도·지연 측정 (OkHttp 4.12 · v0.4.0 업그레이드)**
  - **국내 고속 미러 우선 + 자동 폴백**: 시작할 때 각 서버에 `Range: bytes=0-0` 프로브를 빠르게(호출당 2.5초 제한) 보내 응답(200/206)하는 서버만 고릅니다. 우선순위는 **KAIST 미러(국내)** `https://ftp.kaist.ac.kr/ubuntu-cd/24.04/ubuntu-24.04.4-desktop-amd64.iso` → **카카오 미러(국내)** `https://mirror.kakao.com/ubuntu-releases/24.04/ubuntu-24.04.4-desktop-amd64.iso` → **Cloudflare** `https://speed.cloudflare.com/__down?bytes=50000000` → **CacheFly** `https://cachefly.cachefly.net/100mb.test` 순서입니다. (국내 미러 두 URL은 릴리스 전 `curl -sI`로 HTTPS 200 OK·`Accept-Ranges: bytes`를 확인했습니다.)
  - **6개 병렬 스트림 + 256KB 버퍼**: `ConnectionPool(10, 5, TimeUnit.MINUTES)`의 OkHttp 클라이언트를 HTTP/1.1로 고정해 6개 스트림이 각각 별도 TCP 연결을 쓰도록 한 뒤 10초 동안 동시에 다운로드합니다(읽기 버퍼 256KB).
  - **피크 3초 슬라이딩 윈도 평균**: 250ms마다 누적 수신 바이트를 샘플링하고, 앞 2.0초(TCP slow-start·5G RRC ramp-up)는 버립니다. t = 2.0s ~ 10.0s 구간에서 **최대 3초 슬라이딩 윈도 처리량(Mbps)** 을 계산해 Download Mbps로 보고합니다. (진행 표시는 `측정 중... 4.3초 · 3초 창 842 Mbps · KAIST 미러(국내)`.)
  - **Keep-Alive Ping**: `connectivitycheck.gstatic.com/generate_204`, `www.google.com/generate_204`, KAIST·카카오 미러 HEAD 중 첫 응답이 가장 빠른 경로를 고른 뒤 2회 워밍업(연결·TLS 준비) 후 같은 연결을 재사용하는 10회 순차 요청을 보냅니다. **Latency ms = 10회 RTT의 하위 25% 분위값(lower quartile, 최솟값도 함께 보관)**, **Jitter ms = 연속 표본 차이의 평균**입니다.
- **오늘의 기록 카운터 (SharedPreferences)**
  - **장소 태그 · 직접 입력 · 방문 기록 (v0.9.0)**: `🏷 현재 장소 태그 선택 (공식 20곳 + 인기 15곳 + 내 장소)` 버튼은 지금 사진·HUD에 표시할 이름만 바꾸고 방문 기록은 바꾸지 않습니다. 각 항목은 `[공식] 서울 명동 일대 · 2회` / `[공식] 서울 광화문광장` / `[인기] 서울 동대문 DDP · 1회` / `[내 장소] 롯데호텔 서울`처럼 분류와 방문 횟수를 보여 줘요. 다이얼로그의 `✏️ 직접 입력` 으로 장소명을 바로 적어 내 장소로 저장할 수 있어요. `✅ 공식 20곳 방문 기록 · 완료 X/20 (총 N회)` 버튼은 지정 스팟 20곳 방문 기록만 관리하고 현재 위치 태그는 건드리지 않으며, 방문한 곳을 숨기지 않고 모든 스팟에 `+1 방문`/`−`를 제공합니다. 두 버튼 모두 접힌 `해시태그 · 멘션 · 스팟 · 채널별 팁` 패널에 있고, `수치 · 위치 직접 입력` 패널에도 `🏷 장소 선택` · `💾 이름 저장` 버튼이 있습니다.
  - **오늘의 기록 (사진 N장 · 영상 M편)**: 사진을 갤러리에 저장하거나 동영상 녹화를 마칠 때마다 자동으로 +1 되고, `인스타 3장 x/3`, `블로그 8장 x/8` 진행 막대와 달성 시 ✓ 표시가 함께 갱신됩니다. 날짜가 바뀌면 0부터 다시 셉니다. `오늘 기록 초기화` 로 오늘 숫자만 0으로 되돌릴 수 있습니다(갤러리 사진·영상은 그대로).
- **🎥 라이브 속도캠 (릴스·쇼츠용)**: `🎥 라이브 속도캠` 버튼으로 열리는 전용 다크 스튜디오 화면(`LiveGaugeActivity`).
  - 화면 녹화용 몰입형 전체 화면. `SPEED TELEMETRY` 헤더, 큰 애니메이션 Mbps 숫자(auto-size 36sp~84sp, `Mbps`는 숫자 아래 별도 줄이라 좁은 화면에서도 잘리지 않음 · 3초 슬라이딩 윈도, 250ms마다 갱신, 220ms 값 보간), `PEAK N Mbps`, 현재 `5G SA/NSA` 뱃지, 군집도(`👥 혼잡`), Latency·Jitter(3초마다 keep-alive 핑, 최근 3회 중앙값), ELAPSED(`00:12`), 현재 위치, 1초마다 갱신되는 타임스탬프. **v0.7.0에서 해시태그 워터마크와 하단 안내 문구를 걷어내 녹화 영상에는 측정값만 깔끔하게 남습니다** (해시태그 `#KT5G네트워크슬라이싱 #KT5G #KTSA`는 공유할 때 캡션과 함께 클립보드로 자동 복사).
  - **자동 화면 녹화 (v0.5.0)**: `▶ 측정 시작`을 누르면 `MediaProjectionManager.createScreenCaptureIntent()`로 화면 녹화 동의를 받은 뒤 Android 14 규격의 포그라운드 서비스 `ScreenRecordService`(`foregroundServiceType="mediaProjection"`, `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PROJECTION` 권한)가 자동으로 화면을 녹화합니다. 서비스는 `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)`을 먼저 호출한 뒤에만 `getMediaProjection()`을 호출하고, `MediaProjection.Callback` 등록 → `MediaRecorder`(`VideoSource.SURFACE`, 비디오 전용 H.264 MP4) + `VirtualDisplay` 순서로 녹화합니다. 화면에는 `● REC 00:00` 타이머가 표시되고 30초를 넘기면 `● REC 00:30 · 30초+ 달성`이 강조됩니다. `■ 측정 중지`(또는 화면 이탈 시 `onStop`)를 누르면 `MediaRecorder`·`VirtualDisplay`를 정리하고 API 29+ `IS_PENDING` 1 → 0, `MediaScannerConnection.scanFile()` 후 `"녹화 영상이 갤러리(Movies/5G-SA-SNAP)에 저장됐어요!"` 토스트를 보여줍니다. 화면 녹화 동의를 취소하면 녹화 없이 속도 게이지만 진행합니다.
  - **실시간 카메라 배경 + 하단 파형 (v0.6.0)**: 전체 화면 `PreviewView`(`scaleType=fillCenter`)에 후면 카메라 라이브 미리보기를 깔고(카메라 권한이 없으면 요청 후 거절 시 어두운 배경으로 폴백), 위·아래 투명 그라데이션 스크림(`#88000000 → #18000000 → #B0000000`)으로 가운데 현장 장면은 열어 두면서 뱃지·Mbps·하단 파형이 또렷하게 보입니다. 큰 Mbps 숫자·`Mbps`·`PEAK` 속도에는 텍스트 그림자(`#AA000000`, radius 8)를 넣었고, LATENCY / JITTER / ELAPSED는 반투명 글래스 알약 하나로 압축했습니다. `SpeedGraphView`는 하단 80dp의 컴팩트한 이퀄라이저형 라이브 파형(둥근 세로 바 60개, 위→아래 그라데이션, 피크 바·머리 점 하이라이트, `PEAK N Mbps` 라벨)으로 새로 그립니다.
  - 커스텀 뷰 `SpeedGraphView` 가 250ms 샘플마다 오른쪽 끝에 점을 추가하고 최대 15초(60점)를 옆으로 스크롤하며 라인 + 그라데이션 영역 그래프를 그립니다. y축은 자동 스케일, 우측 상단에 최고 속도 표시.
  - **자동 시작·결과 반영 (v0.5.1)**: 화면에 들어오는 순간 몰입형 전체 화면을 적용하고 측정을 자동으로 시작합니다(화면 녹화 동의 체크 → 동의하면 녹화+측정, 취소하면 녹화 없이 측정만). 화면을 닫으면(✕ 또는 뒤로 가기) 세션 중 기록한 피크 다운로드 Mbps·최신 지연·지터를 `setResult(RESULT_OK)`로 돌려주고, 메인 화면의 HUD 속도·지연·지터 칸과 미리보기 HUD가 자동으로 갱신됩니다.
  - 맨 아래 `■ 측정 중지` / `▶ 다시 시작` 버튼. 중지는 언제든 가능하며 연속 측정이라 30초 이상 릴스·쇼츠 영상도 그대로 찍을 수 있습니다. 화면이 백그라운드로 가면 자동으로 멈춥니다.
- **현장 스팟 · SNS 바로 공유**
  - 기본 해시태그 `#광고 #KT5G네트워크슬라이싱 #KT5G #KTSA`(편집·자동 저장, 예전 기본값으로 저장된 값은 `#광고`를 자동으로 붙여 마이그레이션)와 인스타그램 멘션 `@kt.corp`를 `SharedPreferences`에 보관합니다. 블로그로 공유할 때만 캡션 끝에 `KT로부터 5G 네트워크 슬라이싱 서비스 체험 기회를 제공받아 작성한 후기입니다.` 문구가 함께 복사됩니다(인스타·유튜브에는 넣지 않음).
  - `인스타` / `블로그` / `유튜브` 버튼: 장소·군집도·측정값과 해시태그(인스타는 `@kt.corp` 포함)가 담긴 캡션을 클립보드에 복사한 뒤, 사진 모드에서는 HUD 이미지를 캐시에 저장해 `FileProvider` URI로, 동영상 모드에서는 방금 녹화한 MP4 `MediaStore` URI로 해당 앱(`com.instagram.android` / `com.nhn.android.blog` / `com.google.android.youtube`)에 `Intent.ACTION_SEND`(`image/jpeg` 또는 `video/mp4`)로 바로 공유합니다. 해당 앱이 없으면 `Intent.createChooser`로 폴백합니다.
  - `해시태그 복사` 버튼과 접이식 **채널별 업로드 팁** 카드(업로드 기간 12/22~2/28, 후기 제출 ~1/15, 인스타·블로그·유튜브·공통 조건).
- **실제 GPS + 한국어 주소**: `LocationManager` + `Geocoder(Locale.KOREA)`로 현재 도로명/동 주소를 자동 입력합니다.
- **HUD 스타일 4종 (v0.5.1: 미리보기 바로 위 배치)**: 카메라 미리보기 카드 바로 위에 `NRC 볼드`, `스트라바 글래스`, `SA 패스 카드`, `미니멀` 칩이 있어 칩을 누르면 스크롤 없이 아래 미리보기 HUD가 바로 바뀝니다. 1080×1350 `Bitmap`에 `Canvas`로 렌더링합니다. 뱃지 알약은 글자 길이에 맞춰 넓어지고 넘치면 자동 축소됩니다.
- **저장 & 공유**: `MediaStore.Images.Media`로 갤러리(`Pictures/5G-SA-SNAP`)에 저장합니다. `FileProvider` + `Intent.ACTION_SEND` 공유 시트로 SNS에 바로 올립니다.
- **사용법 안내**: 상단 `사용법` 버튼으로 언제든 열 수 있고, v0.5.0 첫 실행 시 "한눈에 보는 사용법" 다이얼로그를 한 번 보여줍니다.

## 변경 이력

- **v0.9.0** — 하단 2탭(`📷 카메라` | `🗺 스팟 맵`) + osmdroid OpenStreetMap 스팟 맵(마커 색·재방문 숫자, 범례, 필터 칩 6종, 서울/전국/내 위치/현재 위치에 장소 추가, 마커 상세 카드에서 🏷 태그로 쓰기·+1 방문·−1·삭제) · 장소명 직접 입력(`✏️ 직접 입력` / `💾 이름 저장` / 요약줄 탭)과 내 장소(`custom_spots_v1`, 좌표 함께 저장해 지도 표시) · 방문 횟수 기록(`visit_records_v1`, `visited_spots_v1` 자동 이관)과 재방문 카운트(방문 기록 목록은 방문한 곳도 숨기지 않고 `+1 방문`/`−`, 요약줄 `[공식 · 2회 방문]`, 패널 `➕ +1 방문` 버튼) · `osmdroid-android:6.1.18` 의존성 추가
- **v0.8.2** — 장소 태그와 방문 기록 분리: 태그 전용 단일 선택 다이얼로그 `🏷 현재 장소 태그 선택`(공식 20곳 + 인기 15곳, 방문 기록 미변경, 이미 기록한 공식 스팟에 ✓ 표시, 1.5km 내 가까운 추천·가까운 추천 적용 버튼)과 방문 기록 전용 체크리스트 `✅ 공식 20곳 방문 기록 · 완료 X/20`(현재 사진 위치 태그 미변경)로 나눔. 국내 인기·유명 장소 15곳 추가(을지로·힙지로, 시청·덕수궁 돌담길, 익선동, 성수동 카페거리, 홍대입구·연남동, 강남역, 삼성역 코엑스, 더현대 서울, 용산 아이파크몰, 서울역, 남산 N서울타워, 동대문 DDP, 한강공원 반포지구, 인천국제공항 제1여객터미널, 부산역). GPS `현재 위치` 제안도 35곳 중 가장 가까운 곳을 찾고 방문 기록은 자동으로 체크하지 않음. `수치 · 위치 직접 입력` 패널에 `🏷 장소 선택` 바로가기 추가
- **v0.8.1** — 촬영 결과 화면의 큰 `🔄 다시 찍기` 버튼 추가(사진·동영상 모드 공통, 누르면 카메라를 새로 바인딩해 앱 재시작 없이 몇 번이고 연속 재촬영) · `PreviewView`를 `INVISIBLE`로 숨기지 않고 사진을 위에 덮는 방식으로 바꿔 재촬영 시 미리보기 검게 멈추는 원인 제거 · `HudVideoActivity`·`LiveGaugeActivity` 진입 전 카메라 바인딩 해제 + `onResume` 재바인딩으로 동영상 녹화·라이브 속도캠 후에도 미리보기 복구 · 촬영 오류 시 카메라 자동 재바인딩 · 필수 태그(`#광고 #KT5G네트워크슬라이싱 #KT5G #KTSA`)·멘션(`@kt.corp`)을 `ShareTags`로 항상 보정해 공유하기(범용)·인스타·블로그·유튜브 모든 캡션에 자동 포함, 저장값이 비어 있거나 구버전이어도 로드 시 보정·저장, 공유 시 캡션을 클립보드에 자동 복사 + 토스트, 화면에 `🏷 자동 태그 ON` 안내 표시
- **v0.8.0** — 상단 동선 압축·접기 패널, 자동 안정성 라벨, 업로드(UL) 속도 측정, 동영상 모드 HUD(9:16 스토리) 녹화(`HudVideoActivity`), GPS 스팟 자동 매칭, 채널별 후기 초안(`ReviewDrafts`)
- **v0.7.1** — 다크 스튜디오 스플래시 / 인트로 화면(`SplashActivity` + `activity_splash.xml`) 추가: `5G SA` 신호 엠블럼·펄스 링·글로우, `5G SA SNAP` 타이틀, `LIVE TELEMETRY CAMERA` 서브타이틀, 하단 로딩 바(`SIGNAL LOCKING...` → `READY`), 약 1.3초 후 메인 화면 페이드 전환. 런처 진입점을 `SplashActivity`로 이동(`MainActivity`는 `exported=false`)하고 `Theme.SaSnap.Splash`(#05070B) 적용. 기본 해시태그 `#광고` 추가(기존 기본값 자동 마이그레이션) 및 블로그 공유 캡션에 체험 후기 문구 자동 첨부
- **v0.7.0** — 프로급 5G 텔레메트리 카메라 감성 개편: HUD 4종 스타일 오른쪽 위 `5G SA 인증샷` 워터마크 제거, 라이브 속도캠의 KT 해시태그 워터마크·하단 안내 문구 제거(해시태그는 공유 시 클립보드로 계속 자동 복사), 메인 화면 문구를 `현장 스팟 · SNS 공유` / `오늘의 기록` / `주요 스팟 선택` / `라이브 속도캠` / `채널별 업로드 팁`으로 정리, 앱 이름 `5G SA SNAP`, 라이브 속도캠 헤더 `SPEED TELEMETRY` · `PEAK` · `ELAPSED` 표기
- **v0.6.0** — 실시간 게이지에 전체 화면 라이브 카메라 배경(CameraX `PreviewView`, 후면 카메라, 권한 거절 시 어두운 배경 폴백)과 위·아래 투명 그라데이션 스크림 추가, Mbps 텍스트 그림자·반투명 글래스 통계 알약, 하단 80dp 이퀄라이저형 라이브 파형 그래프로 개편
- **v0.5.2** — HUD 기본 태그라인을 `KT 5G SA`로 정리하고, 공유 본문에서 `네트워크 슬라이싱 체험단` 문구를 빼 장소·군집도·측정값·필수 해시태그(`@kt.corp`)만 남김
- **v0.5.1** — HUD 스타일 4칩을 카메라 미리보기 바로 위로 이동(칩을 누르면 아래 미리보기 HUD가 즉시 바뀜), 실시간 게이지 화면 진입 시 완전 몰입형 전체 화면 유지 + 측정 자동 시작(중지 후 `▶ 다시 시작`), 화면을 닫으면 피크 다운로드 Mbps·지연·지터를 메인 HUD 통계 칸에 자동 반영
- **v0.5.0** — 2장 비교 합치기·비교 라벨 칩 제거, 군집도(여유·보통·혼잡·초혼잡) 칩과 HUD 4종 표시, 실시간 게이지 `Mbps` 잘림 수정 및 측정 시작 시 자동 화면 녹화(`ScreenRecordService`, MediaProjection, Movies/5G-SA-SNAP MP4 저장, REC 타이머·30초+ 달성), 유튜브용 카메라 동영상 모드(`VideoCapture` + `Recorder`, REC 배지, 갤러리 저장, 유튜브·인스타 `video/mp4` 공유)
- **v0.4.0** — 국내 미러(KAIST·카카오) 우선 속도 측정 + 6스트림·256KB·10초·피크 3초 슬라이딩 윈도, keep-alive 핑(lower-quartile), 2장 비교 합치기(BEFORE/AFTER), 지정 장소 20곳 체크리스트(완료 X/20)와 오늘 찍은 인증샷 카운터(인스타 3/블로그 8), 실시간 게이지 모드(`LiveGaugeActivity` + `SpeedGraphView`)
- **v0.3.0** — 5G SA/NSA 모드 라벨, 비교 라벨 2종, keep-alive 핑 + 4스트림 8초 다운로드, SNS 바로 공유
- **v0.2.0** — 표시 정보 기반 5G SA 감지, 속도 측정 안정화, 갤러리 저장

## 빌드

GitHub Actions(`.github/workflows/build.yml`)가 푸시마다 `gradle assembleDebug`로 APK를 만들고 `5G-SA-SNAP-debug` 아티팩트로 업로드합니다. v0.9.0부터 스팟 맵용 `org.osmdroid:osmdroid-android:6.1.18`(Maven Central)을 사용합니다.

로컬에서 빌드하려면 JDK 17과 Android SDK(compileSdk 34)가 필요합니다.

```bash
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

## 다운로드

`https://github.com/kr-about/5G-SA-SNAP/raw/apk/5G-SA-SNAP.apk`
