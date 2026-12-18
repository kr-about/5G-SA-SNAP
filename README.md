# 5G SA SNAP — 5G SA 인증샷

5G SA 네트워크 환경을 한 장의 사진으로 인증하는 안드로이드 앱입니다. (Kotlin · minSdk 26 · targetSdk 34)

## 기능

- **카메라 + 갤러리**: CameraX 라이브 미리보기(`PreviewView` + `ImageCapture`) 위에 HUD가 실시간으로 겹쳐 보이고, `ActivityResultContracts.GetContent`로 갤러리 사진도 불러올 수 있습니다.
- **실제 5G SA / 네트워크 감지**: `ConnectivityManager` + `TelephonyManager`로 5G SA(NR) / 5G NSA / LTE / Wi-Fi를 판별합니다. (`ACCESS_NETWORK_STATE`, `READ_PHONE_STATE` 런타임 권한을 거부해도 앱은 계속 동작)
- **실제 속도·지연 측정**: `측정하기`를 누르면 Cloudflare `speed.cloudflare.com/__down`으로 RTT(5회) → Latency/Jitter, 15MB 다운로드 → Download Mbps를 측정해 자동 입력합니다. (직접 수정도 가능)
- **실제 GPS + 한국어 주소**: `LocationManager` + `Geocoder(Locale.KOREA)`로 현재 도로명/동 주소를 자동 입력합니다.
- **나이키 런 / 스트라바 스타일 HUD**: `NRC 볼드`, `스트라바 글래스`, `SA 패스 카드`, `미니멀` 4가지 스타일과 `VIP SLICE`, `URLLC`, `eMBB`, `B2B DEDICATED` 4가지 슬라이싱 모드를 제공합니다. 1080×1350 `Bitmap`에 `Canvas`로 렌더링합니다.
- **저장 & 공유**: `MediaStore.Images.Media`로 갤러리(`Pictures/5G-SA-SNAP`)에 저장하고, `FileProvider` + `Intent.ACTION_SEND` 공유 시트로 SNS에 바로 올립니다.

## 빌드

GitHub Actions(`.github/workflows/build.yml`)가 푸시마다 `gradle assembleDebug`로 APK를 만들고 `5G-SA-SNAP-debug` 아티팩트로 업로드합니다.

로컬에서 빌드하려면 JDK 17과 Android SDK(compileSdk 34)가 필요합니다.

```bash
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```
