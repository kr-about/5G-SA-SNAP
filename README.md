# 5G SA SNAP — 5G SA 인증샷 (v0.2.0)

5G SA 네트워크 환경을 한 장의 사진으로 인증하는 안드로이드 앱입니다. (Kotlin · minSdk 26 · targetSdk 34)

## 기능

- **카메라 + 갤러리**: CameraX 라이브 미리보기(`PreviewView` + `ImageCapture`) 위에 HUD가 실시간으로 겹쳐 보이고, `ActivityResultContracts.GetContent`로 갤러리 사진도 불러올 수 있습니다.
- **실제 5G SA / 5G+ / 5G NSA / LTE / Wi-Fi 감지**: `ConnectivityManager` + `TelephonyManager` + `TelephonyDisplayInfo.overrideNetworkType`으로 판별합니다.
  - API 31+: `TelephonyCallback.DisplayInfoListener`, API 30: `PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED`
  - `NETWORK_TYPE_NR` → 5G SA, `OVERRIDE_NETWORK_TYPE_NR_ADVANCED` → 5G+ (SA/고속), `OVERRIDE_NETWORK_TYPE_NR_NSA` / `NR_NSA_MMWAVE` → 5G (NSA), `ServiceState nrState=CONNECTED`를 2차 폴백으로 사용
  - 표시 정보가 바뀌면 UI를 즉시 갱신합니다.
- **실제 속도·지연 측정**: `측정하기`를 누르면 지연(RTT 5회 → Latency/Jitter)은 `connectivitycheck.gstatic.com/generate_204`(실패 시 `www.google.com/generate_204`)로, 다운로드 Mbps는 모바일 Chrome User-Agent로 아래 공개 엔드포인트를 순서대로 시도해 측정합니다(200/204/206 허용).
  1. `https://speed.cloudflare.com/__down?bytes=15000000`
  2. `https://cachefly.cachefly.net/10mb.test`
  3. `https://proof.ovh.net/files/10Mb.dat`
  모두 실패하면 서버별 오류를 담은 메시지를 표시합니다. 측정값은 직접 수정도 가능합니다.
- **실제 GPS + 한국어 주소**: `LocationManager` + `Geocoder(Locale.KOREA)`로 현재 도로명/동 주소를 자동 입력합니다.
- **나이키 런 / 스트라바 스타일 HUD**: `NRC 볼드`, `스트라바 글래스`, `SA 패스 카드`, `미니멀` 4가지 스타일과 `VIP SLICE`, `URLLC`, `eMBB`, `B2B DEDICATED` 4가지 슬라이싱 모드를 제공합니다. 1080×1350 `Bitmap`에 `Canvas`로 렌더링합니다.
- **슬라이싱 설명 박스**: 슬라이싱 모드를 고르면 칩 아래 설명 박스가 즉시 바뀝니다.
- **사용법 안내**: 상단 `사용법` 버튼으로 언제든 열 수 있고, 첫 실행 시 "한눈에 보는 사용법" 다이얼로그를 한 번 보여줍니다(`SharedPreferences`).
- **저장 & 공유**: `MediaStore.Images.Media`로 갤러리(`Pictures/5G-SA-SNAP`)에 저장합니다. API 29+는 `RELATIVE_PATH` + `IS_PENDING 1 → 쓰기/flush → IS_PENDING 0` + `MediaScannerConnection.scanFile`/`notifyChange`, API 28 이하는 `WRITE_EXTERNAL_STORAGE` 권한 후 공용 Pictures 폴더에 쓰고 스캔합니다. 실패 시 항목을 정리하고 실제 오류를 토스트/로그로 알립니다. `FileProvider` + `Intent.ACTION_SEND` 공유 시트로 SNS에 바로 올립니다.

## 빌드

GitHub Actions(`.github/workflows/build.yml`)가 푸시마다 `gradle assembleDebug`로 APK를 만들고 `5G-SA-SNAP-debug` 아티팩트로 업로드합니다.

로컬에서 빌드하려면 JDK 17과 Android SDK(compileSdk 34)가 필요합니다.

```bash
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```
