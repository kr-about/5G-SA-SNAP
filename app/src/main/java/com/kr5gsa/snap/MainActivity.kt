package com.kr5gsa.snap

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.widget.doAfterTextChanged
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "5GSASnap"
        const val PREFS_NAME = "sa_snap_prefs"
        private const val KEY_GUIDE_SEEN = "usage_guide_seen_v3"
        // 저장 키 이름은 v0.6.0까지 쓰던 값을 그대로 유지합니다(사용자가 저장해 둔 해시태그·멘션이 끊기지 않도록).
        const val KEY_HASHTAGS = "mission_hashtags"
        private const val KEY_MENTION = "mission_mention"
        const val DEFAULT_HASHTAGS = "#광고 #KT5G네트워크슬라이싱 #KT5G #KTSA"
        private const val LEGACY_DEFAULT_HASHTAGS = "#KT5G네트워크슬라이싱 #KT5G #KTSA"
        const val BLOG_DISCLOSURE = "KT로부터 5G 네트워크 슬라이싱 서비스 체험 기회를 제공받아 작성한 후기입니다."
        private const val DEFAULT_MENTION = "@kt.corp"
        private const val KEY_VISITED_SPOTS = "visited_spots_v1"
        private const val KEY_PHOTO_DATE = "photo_count_date"
        private const val KEY_PHOTO_COUNT = "photo_count"
        private const val KEY_VIDEO_DATE = "video_count_date"
        private const val KEY_VIDEO_COUNT = "video_count"
        private const val KEY_CONGESTION = "congestion_level"
        private const val INSTA_PHOTO_GOAL = 3
        private const val BLOG_PHOTO_GOAL = 8
        private const val REC_COLOR = 0xFFFF5A3C.toInt()
        private const val REC_GOAL_SEC = 30

        /** 5G SA 현장 스팟 20곳 (전단지 기준) */
        val SPOTS = listOf(
            "서울 명동 일대",
            "서울 광화문광장",
            "서울 잠실 롯데월드타워",
            "용인 에버랜드",
            "대전 엑스포과학공원 한빛탑",
            "광주 국립아시아문화전당",
            "대구 이월드",
            "부산 영화의 전당",
            "서울 고척 스카이돔",
            "서울 올림픽공원 KSPO DOME",
            "인천 인스파이어 아레나",
            "서울 여의도 한강공원 눈썰매장",
            "서울 뚝섬 한강공원 눈썰매장",
            "서울광장 스케이트장",
            "서울 보신각 일대",
            "인천 정서진",
            "대구 국채보상운동 기념공원",
            "울산 간절곶",
            "부산 광안리 해수욕장",
            "부산 해운대 해수욕장"
        )

        /** 채널별 업로드 팁 (KT 5G SA 전단지 기준) */
        const val UPLOAD_TIPS =
            "업로드 기간 12/22(화)~2/28(일)  ·  후기 제출 ~1/15(금)\n\n" +
                "• 인스타 — 사진 3장 · 300자+ (또는 릴스 30초+) · @kt.corp 태그\n" +
                "• 블로그 — 직접 찍은 사진 8장 · 1,000자+ (공백 제외)\n" +
                "• 유튜브 — 현장 영상 30초+ (쇼츠 또는 가로형)\n" +
                "• 공통 — 해시태그 #광고 #KT5G네트워크슬라이싱 #KT5G #KTSA · 전체 공개 · 광고 표시"
    }

    /** SNS 바로 공유 대상: 인스타 / 블로그 / 유튜브 */
    enum class ShareChannel(val label: String, val packageName: String) {
        INSTAGRAM("인스타", "com.instagram.android"),
        BLOG("블로그", "com.nhn.android.blog"),
        YOUTUBE("유튜브", "com.google.android.youtube")
    }

    private enum class CaptureMode { PHOTO, VIDEO }

    // Views
    private lateinit var previewCard: MaterialCardView
    private lateinit var cameraPreview: PreviewView
    private lateinit var photoPreview: ImageView
    private lateinit var hudOverlay: HudOverlayView
    private lateinit var previewHint: TextView
    private lateinit var videoRecBadge: TextView
    private lateinit var btnCapture: MaterialButton
    private lateinit var btnGallery: MaterialButton
    private lateinit var btnBackToCamera: TextView
    private lateinit var textVideoModeHint: TextView
    private lateinit var chipGroupCaptureMode: ChipGroup
    private lateinit var networkBadge: TextView
    private lateinit var networkStatus: TextView
    private lateinit var networkDetail: TextView
    private lateinit var btnRefreshNetwork: TextView
    private lateinit var chipGroupCongestion: ChipGroup
    private lateinit var textCongestionDesc: TextView
    private lateinit var chipGroupStyle: ChipGroup
    private lateinit var editTagline: EditText
    private lateinit var saveHint: TextView
    private lateinit var btnMeasure: MaterialButton
    private lateinit var measureProgress: ProgressBar
    private lateinit var measureStatus: TextView
    private lateinit var editDownload: EditText
    private lateinit var editLatency: EditText
    private lateinit var editJitter: EditText
    private lateinit var editLocation: EditText
    private lateinit var btnLocate: MaterialButton
    private lateinit var textTimestamp: TextView
    private lateinit var btnSave: MaterialButton
    private lateinit var btnShare: MaterialButton
    private lateinit var btnGuide: TextView
    private lateinit var editHashtags: EditText
    private lateinit var editMention: EditText
    private lateinit var textSpotSummary: TextView
    private lateinit var btnPickSpot: MaterialButton
    private lateinit var btnShareInsta: MaterialButton
    private lateinit var btnShareBlog: MaterialButton
    private lateinit var btnShareYoutube: MaterialButton
    private lateinit var btnCopyTags: MaterialButton
    private lateinit var btnToggleTips: TextView
    private lateinit var tipsPanel: View
    private lateinit var tipsText: TextView
    private lateinit var btnLiveGauge: MaterialButton
    private lateinit var textPhotoCount: TextView
    private lateinit var btnResetPhotoCount: TextView
    private lateinit var progressInsta: ProgressBar
    private lateinit var progressBlog: ProgressBar
    private lateinit var textProgressInsta: TextView
    private lateinit var textProgressBlog: TextView

    // State
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var photoBitmap: Bitmap? = null
    private var cameraReady = false
    private var measuring = false
    private var measureJob: Job? = null
    private var locationJob: Job? = null
    private var saveJob: Job? = null
    private var pendingSaveAfterPermission = false
    private var pendingRecordAfterStoragePermission = false
    private var pendingStartAfterAudioPermission = false

    // CameraX video recording (YouTube / Reels mode)
    private var captureMode: CaptureMode = CaptureMode.PHOTO
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var videoRecStartedMs = 0L
    private var videoTimerJob: Job? = null
    private var recordedVideoUri: Uri? = null

    private var congestion: CongestionLevel = CongestionLevel.QUIET
    private var tipsExpanded = false
    private var hudStyle: HudStyle = HudStyle.NRC_BOLD
    private var network: NetworkMonitor.Snapshot =
        NetworkMonitor.Snapshot("5G SA", "네트워크 감지 중", "잠시만 기다려 주세요.", true, true, true)
    private var timestamp: String = ""

    // ------------------------------------------------------------ launchers

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            onPermissionsReady()
            refreshNetwork()
        }

    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) loadGalleryImage(uri)
        }

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (pendingSaveAfterPermission) {
                pendingSaveAfterPermission = false
                if (granted) saveCurrent() else toast("저장 권한이 없어 갤러리에 저장할 수 없습니다")
            }
            if (pendingRecordAfterStoragePermission) {
                pendingRecordAfterStoragePermission = false
                if (granted) startVideoRecordingFlow() else toast("저장 권한이 없어 동영상을 저장할 수 없어요")
            }
        }

    private val audioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            if (pendingStartAfterAudioPermission) {
                pendingStartAfterAudioPermission = false
                startVideoRecording()
            }
        }

    /** v0.5.1: 라이브 속도캠 화면이 측정값을 돌려주면 HUD 입력칸에 자동 반영합니다. */
    private val liveGaugeLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            applyLiveGaugeResult(data)
        }

    private val timestampTicker = object : Runnable {
        override fun run() {
            if (photoBitmap == null) {
                timestamp = nowStamp()
                textTimestamp.text = "촬영 시각  ·  $timestamp"
                updateHud()
            }
            window.decorView.postDelayed(this, 30_000L)
        }
    }

    // ------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        setupPreviewSize()
        setupChips()
        setupListeners()
        loadShareSettings()
        updatePhotoCounterUi()

        timestamp = nowStamp()
        textTimestamp.text = "촬영 시각  ·  $timestamp"
        editTagline.setText(DEFAULT_TAGLINE)
        updateCongestionDesc()
        updateCaptureModeUi()

        refreshNetwork()
        updateHud()
        requestRuntimePermissionsIfNeeded()
        window.decorView.postDelayed(timestampTicker, 30_000L)
    }

    override fun onResume() {
        super.onResume()
        refreshNetwork()
        updatePhotoCounterUi()
        updateSpotButton()
    }

    override fun onStop() {
        super.onStop()
        if (recording != null) stopVideoRecording()
    }

    override fun onDestroy() {
        measureJob?.cancel()
        locationJob?.cancel()
        saveJob?.cancel()
        videoTimerJob?.cancel()
        recording?.stop()
        recording = null
        window.decorView.removeCallbacks(timestampTicker)
        cameraProvider?.unbindAll()
        NetworkMonitor.stop()
        super.onDestroy()
    }

    // ------------------------------------------------------------ setup

    private fun bindViews() {
        previewCard = findViewById(R.id.previewCard)
        cameraPreview = findViewById(R.id.cameraPreview)
        photoPreview = findViewById(R.id.photoPreview)
        hudOverlay = findViewById(R.id.hudOverlay)
        previewHint = findViewById(R.id.previewHint)
        videoRecBadge = findViewById(R.id.videoRecBadge)
        btnCapture = findViewById(R.id.btnCapture)
        btnGallery = findViewById(R.id.btnGallery)
        btnBackToCamera = findViewById(R.id.btnBackToCamera)
        textVideoModeHint = findViewById(R.id.textVideoModeHint)
        chipGroupCaptureMode = findViewById(R.id.chipGroupCaptureMode)
        networkBadge = findViewById(R.id.networkBadge)
        networkStatus = findViewById(R.id.networkStatus)
        networkDetail = findViewById(R.id.networkDetail)
        btnRefreshNetwork = findViewById(R.id.btnRefreshNetwork)
        chipGroupCongestion = findViewById(R.id.chipGroupCongestion)
        textCongestionDesc = findViewById(R.id.textCongestionDesc)
        chipGroupStyle = findViewById(R.id.chipGroupStyle)
        editTagline = findViewById(R.id.editTagline)
        saveHint = findViewById(R.id.saveHint)
        btnMeasure = findViewById(R.id.btnMeasure)
        measureProgress = findViewById(R.id.measureProgress)
        measureStatus = findViewById(R.id.measureStatus)
        editDownload = findViewById(R.id.editDownload)
        editLatency = findViewById(R.id.editLatency)
        editJitter = findViewById(R.id.editJitter)
        editLocation = findViewById(R.id.editLocation)
        btnLocate = findViewById(R.id.btnLocate)
        textTimestamp = findViewById(R.id.textTimestamp)
        btnSave = findViewById(R.id.btnSave)
        btnShare = findViewById(R.id.btnShare)
        btnGuide = findViewById(R.id.btnGuide)
        editHashtags = findViewById(R.id.editHashtags)
        editMention = findViewById(R.id.editMention)
        textSpotSummary = findViewById(R.id.textSpotSummary)
        btnPickSpot = findViewById(R.id.btnPickSpot)
        btnShareInsta = findViewById(R.id.btnShareInsta)
        btnShareBlog = findViewById(R.id.btnShareBlog)
        btnShareYoutube = findViewById(R.id.btnShareYoutube)
        btnCopyTags = findViewById(R.id.btnCopyTags)
        btnToggleTips = findViewById(R.id.btnToggleTips)
        tipsPanel = findViewById(R.id.tipsPanel)
        tipsText = findViewById(R.id.tipsText)
        btnLiveGauge = findViewById(R.id.btnLiveGauge)
        textPhotoCount = findViewById(R.id.textPhotoCount)
        btnResetPhotoCount = findViewById(R.id.btnResetPhotoCount)
        progressInsta = findViewById(R.id.progressInsta)
        progressBlog = findViewById(R.id.progressBlog)
        textProgressInsta = findViewById(R.id.textProgressInsta)
        textProgressBlog = findViewById(R.id.textProgressBlog)
    }

    /** Makes the preview card exactly 4:5 (same aspect as the exported 1080x1350 image). */
    private fun setupPreviewSize() {
        previewCard.post {
            val w = previewCard.width
            if (w > 0) {
                val lp = previewCard.layoutParams
                lp.height = w * 5 / 4
                previewCard.layoutParams = lp
            }
        }
    }

    private fun setupChips() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        congestion = runCatching {
            CongestionLevel.valueOf(
                prefs.getString(KEY_CONGESTION, CongestionLevel.QUIET.name) ?: CongestionLevel.QUIET.name
            )
        }.getOrDefault(CongestionLevel.QUIET)
        chipGroupCongestion.check(congestionChipId(congestion))
        chipGroupCongestion.setOnCheckedStateChangeListener { _, checkedIds ->
            val id: Int = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            congestion = when (id) {
                R.id.chipCongestionNormal -> CongestionLevel.NORMAL
                R.id.chipCongestionBusy -> CongestionLevel.BUSY
                R.id.chipCongestionVeryBusy -> CongestionLevel.VERY_BUSY
                else -> CongestionLevel.QUIET
            }
            prefs.edit().putString(KEY_CONGESTION, congestion.name).apply()
            updateCongestionDesc()
            updateHud()
        }

        chipGroupCaptureMode.setOnCheckedStateChangeListener { _, checkedIds ->
            if (recording != null) return@setOnCheckedStateChangeListener
            val id: Int = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val mode = if (id == R.id.chipModeVideo) CaptureMode.VIDEO else CaptureMode.PHOTO
            if (mode != captureMode) switchCaptureMode(mode)
        }

        chipGroupStyle.setOnCheckedStateChangeListener { _, checkedIds ->
            val id: Int = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            hudStyle = when (id) {
                R.id.chipStyleStrava -> HudStyle.STRAVA_GLASS
                R.id.chipStylePass -> HudStyle.SA_PASS
                R.id.chipStyleMinimal -> HudStyle.MINIMAL
                else -> HudStyle.NRC_BOLD
            }
            updateHud()
        }
    }

    private fun congestionChipId(level: CongestionLevel): Int = when (level) {
        CongestionLevel.QUIET -> R.id.chipCongestionQuiet
        CongestionLevel.NORMAL -> R.id.chipCongestionNormal
        CongestionLevel.BUSY -> R.id.chipCongestionBusy
        CongestionLevel.VERY_BUSY -> R.id.chipCongestionVeryBusy
    }

    private fun updateCongestionDesc() {
        textCongestionDesc.text =
            "선택: ${congestion.label}  ·  칩을 누르면 HUD와 캡션에 바로 표시돼요."
    }

    private fun setupListeners() {
        btnCapture.setOnClickListener { onCaptureClicked() }
        btnGallery.setOnClickListener {
            if (captureMode == CaptureMode.PHOTO) galleryLauncher.launch("image/*")
        }
        btnBackToCamera.setOnClickListener { backToLiveCamera() }
        btnRefreshNetwork.setOnClickListener {
            refreshNetwork()
            toast("네트워크를 다시 감지했습니다")
        }
        btnMeasure.setOnClickListener { runSpeedTest() }
        btnLocate.setOnClickListener { onLocateClicked() }
        btnSave.setOnClickListener { saveCurrent() }
        btnShare.setOnClickListener { shareCurrent() }
        btnGuide.setOnClickListener { showUsageGuide() }

        btnPickSpot.setOnClickListener { showSpotPicker() }
        btnShareInsta.setOnClickListener { shareToChannel(ShareChannel.INSTAGRAM) }
        btnShareBlog.setOnClickListener { shareToChannel(ShareChannel.BLOG) }
        btnShareYoutube.setOnClickListener { shareToChannel(ShareChannel.YOUTUBE) }
        btnCopyTags.setOnClickListener { copyTags() }
        btnToggleTips.setOnClickListener { toggleTips() }
        btnResetPhotoCount.setOnClickListener { confirmResetPhotoCount() }
        btnLiveGauge.setOnClickListener { openLiveGauge() }

        editTagline.doAfterTextChanged { updateHud() }
        editDownload.doAfterTextChanged { updateHud() }
        editLatency.doAfterTextChanged { updateHud() }
        editJitter.doAfterTextChanged { updateHud() }
        editLocation.doAfterTextChanged {
            updateSpotSummary()
            updateHud()
        }
        editHashtags.doAfterTextChanged { saveShareSettings() }
        editMention.doAfterTextChanged { saveShareSettings() }
    }

    // ------------------------------------------------------------ permissions + network

    private fun requestRuntimePermissionsIfNeeded() {
        val needed = ArrayList<String>()
        if (!hasCameraPermission()) needed.add(Manifest.permission.CAMERA)
        if (!LocationHelper.hasPermission(this)) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_PHONE_STATE)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            onPermissionsReady()
        }
    }

    private fun onPermissionsReady() {
        // Capture TelephonyDisplayInfo.overrideNetworkType so 5G NSA/SA is detected on API 30+.
        NetworkMonitor.start(this) { runOnUiThread { refreshNetwork() } }
        startCamera()
        if (LocationHelper.hasPermission(this) && editLocation.text.isNullOrBlank()) {
            fetchLocation(silent = true)
        }
        window.decorView.post { maybeShowGuideOnFirstLaunch() }
    }

    // ------------------------------------------------------------ usage guide

    private fun maybeShowGuideOnFirstLaunch() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_GUIDE_SEEN, false)) {
            prefs.edit().putBoolean(KEY_GUIDE_SEEN, true).apply()
            showUsageGuide()
        }
    }

    private fun showUsageGuide() {
        val message = listOf(
            "1)  ⚡ 측정하기 — 핑 10회 keep-alive + 국내 미러(KAIST·카카오) 우선 6개 스트림 10초 다운로드. 앞 2초를 버리고 최고 3초 구간 속도(피크)를 보여줘요.",
            "2)  📷 사진 모드 — 촬영·갤러리로 사진을 고르고 HUD 스타일과 군집도(여유·보통·혼잡·초혼잡) 칩을 선택하면 HUD와 캡션에 바로 표시돼요. 태그라인도 바꿀 수 있어요.",
            "3)  🎬 동영상 모드 — 위의 [📷 사진 모드 | 🎬 동영상 모드]에서 동영상 모드로 바꾸고 '🎬 녹화 시작'을 누르면 30초+ 카메라 영상이 갤러리(Movies/5G-SA-SNAP)에 자동 저장되고 유튜브·인스타 버튼으로 바로 공유할 수 있어요.",
            "4)  📍 주요 스팟 선택 — 20곳 체크리스트에서 방문한 곳을 체크하면 버튼에 '완료 X/20'이 쌓이고, 사진·영상을 갤러리에 저장할 때마다 오늘의 기록이 +1 돼요.",
            "5)  🎥 라이브 속도캠 — '측정 시작'을 누르면 화면 녹화 권한 확인 뒤 자동으로 화면 녹화가 시작되고(● REC 타이머, 30초 달성 시 강조), '측정 중지'를 누르면 갤러리(Movies/5G-SA-SNAP)에 MP4로 저장돼요."
        ).joinToString("\n\n")
        MaterialAlertDialogBuilder(this)
            .setTitle("한눈에 보는 사용법")
            .setMessage(message)
            .setPositiveButton("확인", null)
            .show()
    }

    // ------------------------------------------------------------ share settings / SNS share

    private fun loadShareSettings() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        // v0.7.1: 예전 기본값 그대로 저장된 해시태그에는 #광고를 자동으로 붙여 마이그레이션합니다.
        var savedTags = prefs.getString(KEY_HASHTAGS, null)
        if (savedTags != null && savedTags.trim() == LEGACY_DEFAULT_HASHTAGS) {
            savedTags = DEFAULT_HASHTAGS
            prefs.edit().putString(KEY_HASHTAGS, DEFAULT_HASHTAGS).apply()
        }
        editHashtags.setText(savedTags ?: DEFAULT_HASHTAGS)
        editMention.setText(prefs.getString(KEY_MENTION, DEFAULT_MENTION) ?: DEFAULT_MENTION)
        tipsText.text = UPLOAD_TIPS
        updateSpotSummary()
        updateSpotButton()
    }

    private fun saveShareSettings() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putString(KEY_HASHTAGS, editHashtags.text.toString())
            .putString(KEY_MENTION, editMention.text.toString())
            .apply()
    }

    private fun updateSpotSummary() {
        val loc = editLocation.text.toString().trim()
        textSpotSummary.text = if (loc.isEmpty()) "현장 스팟  ·  미선택" else "현장 스팟  ·  $loc"
    }

    /**
     * 20-spot checklist: checkboxes mark visited spots (완료 X/20 on the button). Checking a spot also
     * sets it as the current location for the photo label; the neutral button opens the location-only picker.
     */
    private fun showSpotPicker() {
        val visited = visitedSpots()
        val checked = BooleanArray(SPOTS.size) { SPOTS[it] in visited }
        val working = visited.toMutableSet()
        var openLocationPicker = false

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("주요 스팟 체크리스트 (20곳) · 완료 ${visited.count { it in SPOTS }}/20")
            .setMultiChoiceItems(SPOTS.toTypedArray(), checked) { _, which, isChecked ->
                val spot = SPOTS[which]
                if (isChecked) {
                    working.add(spot)
                    editLocation.setText(spot)
                    updateSpotSummary()
                    updateHud()
                } else {
                    working.remove(spot)
                }
            }
            .setPositiveButton("저장", null)
            .setNeutralButton("현재 위치만 지정", null)
            .setNegativeButton("닫기", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                openLocationPicker = true
                dialog.dismiss()
            }
        }
        dialog.setOnDismissListener {
            saveVisitedSpots(working)
            if (openLocationPicker) showLocationOnlyPicker()
        }
        dialog.show()
    }

    /** 방문 체크 없이 사진에 표시할 현재 장소만 고르는 단일 선택 목록 */
    private fun showLocationOnlyPicker() {
        val current = editLocation.text.toString().trim()
        val checked = SPOTS.indexOf(current)
        MaterialAlertDialogBuilder(this)
            .setTitle("현재 위치로 지정할 스팟 (20곳)")
            .setSingleChoiceItems(SPOTS.toTypedArray(), checked) { dialog, which ->
                editLocation.setText(SPOTS[which])
                updateSpotSummary()
                updateHud()
                dialog.dismiss()
                toast("현장 스팟: ${SPOTS[which]}")
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun visitedSpots(): MutableSet<String> {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        return (prefs.getStringSet(KEY_VISITED_SPOTS, emptySet()) ?: emptySet()).toMutableSet()
    }

    private fun saveVisitedSpots(spots: Set<String>) {
        val valid = HashSet(spots.filter { it in SPOTS })
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putStringSet(KEY_VISITED_SPOTS, valid)
            .apply()
        updateSpotButton()
    }

    private fun updateSpotButton() {
        val done = visitedSpots().count { it in SPOTS }
        btnPickSpot.text = "📍 주요 스팟 선택 (20곳) · 완료 ${done}/20"
    }

    private fun toggleTips() {
        tipsExpanded = !tipsExpanded
        tipsPanel.visibility = if (tipsExpanded) View.VISIBLE else View.GONE
        btnToggleTips.text =
            if (tipsExpanded) "▴ 채널별 업로드 팁 접기" else "▾ 채널별 업로드 팁 보기"
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun buildCaption(channel: ShareChannel? = null): String {
        val loc = editLocation.text.toString().trim().ifBlank { "위치 미확인" }
        val dl = cleanValue(editDownload.text.toString())
        val lat = cleanValue(editLatency.text.toString())
        val jit = cleanValue(editJitter.text.toString())
        val tags = editHashtags.text.toString().trim().ifBlank { DEFAULT_HASHTAGS }
        val mention = editMention.text.toString().trim().ifBlank { DEFAULT_MENTION }
        val includeMention = channel == ShareChannel.INSTAGRAM
        return buildString {
            appendLine("📍 $loc")
            appendLine("👥 ${congestion.label}")
            appendLine("⚡ 다운로드 ${dl} Mbps · 지연 ${lat} ms · 지터 ${jit} ms")
            appendLine()
            if (includeMention && mention.isNotEmpty()) appendLine(mention)
            append(tags)
            if (channel == ShareChannel.BLOG) {
                appendLine()
                appendLine()
                append(BLOG_DISCLOSURE)
            }
        }.trim()
    }

    private fun copyTags() {
        val tags = editHashtags.text.toString().trim().ifBlank { DEFAULT_HASHTAGS }
        val mention = editMention.text.toString().trim().ifBlank { DEFAULT_MENTION }
        val text = if (mention.isNotEmpty()) "$mention\n$tags" else tags
        copyToClipboard("5G SA SNAP 해시태그", text)
        toast("해시태그를 복사했어요")
    }

    private fun shareToChannel(channel: ShareChannel) {
        if (captureMode == CaptureMode.VIDEO) {
            val videoUri = recordedVideoUri
            if (videoUri == null) {
                toast("먼저 🎬 녹화 시작으로 동영상을 녹화해 주세요")
                return
            }
            val caption = buildCaption(channel)
            copyToClipboard("5G SA SNAP 캡션", caption)
            launchChannelShare(channel, videoUri, caption, "video/mp4")
            toast("캡션을 복사했어요 · ${channel.label} 앱으로 동영상을 공유합니다")
            return
        }
        val bitmap = buildOutputBitmap() ?: return
        val caption = buildCaption(channel)
        copyToClipboard("5G SA SNAP 캡션", caption)
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { writeShareFile(bitmap) }
                launchChannelShare(channel, uri, caption, "image/jpeg")
                toast("캡션을 복사했어요 · ${channel.label} 앱으로 공유합니다")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                toast("공유를 열 수 없습니다: ${t.message ?: "오류"}")
            }
        }
    }

    private fun launchChannelShare(channel: ShareChannel, uri: Uri, caption: String, mimeType: String) {
        val base = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, "5G SA SNAP", uri)
        }
        val targeted = Intent(base).setPackage(channel.packageName)
        val hasTarget = runCatching { targeted.resolveActivity(packageManager) != null }.getOrDefault(false)
        if (hasTarget) {
            try {
                startActivity(targeted)
                return
            } catch (e: ActivityNotFoundException) {
                // fall through to the generic chooser
            }
        }
        runCatching { startActivity(Intent.createChooser(base, "${channel.label}에 공유")) }
            .onFailure { toast("공유할 수 있는 앱을 찾지 못했습니다") }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun refreshNetwork() {
        network = NetworkMonitor.snapshot(this)
        networkBadge.text = network.badge
        networkStatus.text = network.title
        networkDetail.text = network.detail
        networkBadge.setTextColor(
            ContextCompat.getColor(this, if (network.is5g) R.color.accent else R.color.muted)
        )
        updateHud()
    }

    // ------------------------------------------------------------ camera

    private fun startCamera() {
        if (!hasCameraPermission()) {
            previewHint.text = "카메라 권한이 없어 갤러리로만 사진을 고를 수 있습니다"
            previewHint.visibility = View.VISIBLE
            return
        }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                bindCameraUseCases(provider)
            } catch (t: Throwable) {
                cameraReady = false
                previewHint.text = "카메라를 시작하지 못했습니다: ${t.message ?: "알 수 없는 오류"}"
                previewHint.visibility = View.VISIBLE
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Binds Preview + ImageCapture in photo mode, or Preview + VideoCapture(Recorder) in video mode. */
    private fun bindCameraUseCases(provider: ProcessCameraProvider) {
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(cameraPreview.surfaceProvider)
        provider.unbindAll()
        if (captureMode == CaptureMode.VIDEO) {
            val recorder = Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.from(
                        Quality.FHD,
                        FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                    )
                )
                .build()
            val capture = VideoCapture.withOutput(recorder)
            videoCapture = capture
            imageCapture = null
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        } else {
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            imageCapture = capture
            videoCapture = null
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        }
        cameraReady = true
        if (photoBitmap == null) previewHint.visibility = View.GONE
    }

    private fun switchCaptureMode(mode: CaptureMode) {
        if (recording != null) return
        captureMode = mode
        photoBitmap = null
        photoPreview.setImageDrawable(null)
        photoPreview.visibility = View.GONE
        cameraPreview.visibility = View.VISIBLE
        updateCaptureModeUi()
        val provider = cameraProvider
        if (provider != null && hasCameraPermission()) {
            try {
                bindCameraUseCases(provider)
            } catch (t: Throwable) {
                cameraReady = false
                previewHint.text = "카메라를 전환하지 못했습니다: ${t.message ?: "알 수 없는 오류"}"
                previewHint.visibility = View.VISIBLE
            }
        } else if (hasCameraPermission()) {
            startCamera()
        }
    }

    private fun updateCaptureModeUi() {
        val isVideo = captureMode == CaptureMode.VIDEO
        hudOverlay.visibility = if (isVideo) View.GONE else View.VISIBLE
        btnCapture.text = if (isVideo) "🎬  녹화 시작" else "📷  촬영"
        btnCapture.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent))
        btnCapture.setTextColor(0xFF0B0D10.toInt())
        btnGallery.visibility = if (isVideo) View.GONE else View.VISIBLE
        textVideoModeHint.visibility = if (isVideo) View.VISIBLE else View.GONE
        videoRecBadge.visibility = View.GONE
        btnBackToCamera.visibility = View.GONE
        saveHint.text = if (isVideo) {
            "💡 동영상 모드는 녹화를 마치면 갤러리(Movies/5G-SA-SNAP)에 자동 저장돼요. 오른쪽 '동영상 공유하기'로 공유할 수 있어요."
        } else {
            "💡 촬영·선택한 사진은 아래 '갤러리에 저장'을 눌러야 앨범(Pictures/5G-SA-SNAP)에 저장돼요."
        }
        btnSave.visibility = if (isVideo) View.GONE else View.VISIBLE
        btnShare.text = if (isVideo) "동영상 공유하기" else "공유하기"
    }

    // ------------------------------------------------------------ capture (photo) / record (video)

    private fun onCaptureClicked() {
        if (captureMode == CaptureMode.PHOTO) {
            capturePhoto()
            return
        }
        if (recording != null) {
            stopVideoRecording()
        } else {
            startVideoRecordingFlow()
        }
    }

    private fun startVideoRecordingFlow() {
        if (recording != null) return
        if (captureMode != CaptureMode.VIDEO) return
        if (videoCapture == null || !cameraReady) {
            toast("카메라가 아직 준비되지 않았습니다")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingRecordAfterStoragePermission = true
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        // 마이크 권한을 아직 안 받았다면 한 번 요청하고, 거절되면 무음(무음원)으로 녹화합니다.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingStartAfterAudioPermission = true
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startVideoRecording()
    }

    private fun startVideoRecording() {
        val capture = videoCapture ?: return
        if (recording != null || captureMode != CaptureMode.VIDEO) return
        val name = "5G-SA-SNAP_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.DATE_ADDED, now / 1000)
            put(MediaStore.MediaColumns.DATE_MODIFIED, now / 1000)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(
                MediaStore.Video.Media.RELATIVE_PATH,
                Environment.DIRECTORY_MOVIES + "/5G-SA-SNAP"
            )
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "5G-SA-SNAP"
            )
            if (!dir.exists()) dir.mkdirs()
            @Suppress("DEPRECATION")
            values.put(MediaStore.Video.Media.DATA, File(dir, name).absolutePath)
        }
        val options = MediaStoreOutputOptions.Builder(
            contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()

        val hasAudio = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        try {
            val pending = capture.output.prepareRecording(this, options)
            val started = if (hasAudio) {
                pending.withAudioEnabled().start(ContextCompat.getMainExecutor(this)) { event ->
                    onVideoRecordEvent(event)
                }
            } else {
                pending.start(ContextCompat.getMainExecutor(this)) { event ->
                    onVideoRecordEvent(event)
                }
            }
            recording = started
            videoRecStartedMs = SystemClock.elapsedRealtime()
            showVideoRecordingUi(true)
            if (!hasAudio) toast("마이크 권한이 없어 무음으로 녹화합니다")
            else toast("녹화를 시작했습니다 · 30초 이상 찍어 보세요")
        } catch (t: Throwable) {
            Log.e(TAG, "동영상 녹화 시작 실패", t)
            recording = null
            showVideoRecordingUi(false)
            toast("동영상 녹화를 시작하지 못했습니다: ${t.message ?: "오류"}")
        }
    }

    private fun onVideoRecordEvent(event: VideoRecordEvent) {
        when (event) {
            is VideoRecordEvent.Finalize -> {
                val uri: Uri? = event.outputResults.outputUri
                val savedUri: Uri? = if (!event.hasError() && uri != null && uri != Uri.EMPTY) uri else null
                recording = null
                stopVideoTimer()
                showVideoRecordingUi(false)
                if (savedUri != null) {
                    recordedVideoUri = savedUri
                    incrementVideoCount()
                    Toast.makeText(
                        this,
                        "동영상이 갤러리(Movies/5G-SA-SNAP)에 저장됐어요! 유튜브·인스타 버튼으로 공유해 보세요.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    toast("동영상 녹화가 저장되지 못했습니다 (오류 ${event.error})")
                }
            }
            is VideoRecordEvent.Status -> {
                // REC 타이머는 활동 자체 시계로 갱신합니다.
            }
            else -> { }
        }
    }

    private fun showVideoRecordingUi(isRecording: Boolean) {
        if (isRecording) {
            videoRecBadge.visibility = View.VISIBLE
            videoRecBadge.setTextColor(REC_COLOR)
            videoRecBadge.text = "● REC 00:00 / 30초 권장"
            btnCapture.isEnabled = true
            btnCapture.text = "■  녹화 중지"
            btnCapture.backgroundTintList = ColorStateList.valueOf(REC_COLOR)
            btnCapture.setTextColor(0xFF0B0D10.toInt())
            setCaptureModeChipsEnabled(false)
            startVideoTimer()
        } else {
            videoRecBadge.visibility = View.GONE
            stopVideoTimer()
            btnCapture.isEnabled = true
            btnCapture.text = if (captureMode == CaptureMode.VIDEO) "🎬  녹화 시작" else "📷  촬영"
            btnCapture.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent))
            btnCapture.setTextColor(0xFF0B0D10.toInt())
            setCaptureModeChipsEnabled(true)
        }
    }

    private fun setCaptureModeChipsEnabled(enabled: Boolean) {
        for (i in 0 until chipGroupCaptureMode.childCount) {
            chipGroupCaptureMode.getChildAt(i).isEnabled = enabled
        }
        btnGallery.isEnabled = enabled
    }

    private fun stopVideoRecording() {
        val current = recording ?: return
        btnCapture.isEnabled = false
        current.stop()
    }

    private fun startVideoTimer() {
        videoTimerJob?.cancel()
        videoTimerJob = lifecycleScope.launch {
            while (isActive) {
                val sec = ((SystemClock.elapsedRealtime() - videoRecStartedMs) / 1000L)
                    .toInt().coerceAtLeast(0)
                val mmss = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
                if (sec >= REC_GOAL_SEC) {
                    videoRecBadge.text = "● REC $mmss / 30초 달성 ✓"
                    videoRecBadge.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent))
                } else {
                    videoRecBadge.text = "● REC $mmss / 30초 권장"
                    videoRecBadge.setTextColor(REC_COLOR)
                }
                delay(250L)
            }
        }
    }

    private fun stopVideoTimer() {
        videoTimerJob?.cancel()
        videoTimerJob = null
    }

    private fun capturePhoto() {
        val capture = imageCapture
        if (capture == null || !cameraReady) {
            toast("카메라가 아직 준비되지 않았습니다. 갤러리에서 사진을 고를 수 있습니다.")
            return
        }
        btnCapture.isEnabled = false
        val file = File(cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    lifecycleScope.launch {
                        val bmp = withContext(Dispatchers.IO) { decodeFileOriented(file) }
                        file.delete()
                        btnCapture.isEnabled = true
                        if (bmp != null) {
                            timestamp = nowStamp()
                            textTimestamp.text = "촬영 시각  ·  $timestamp"
                            showPhoto(bmp)
                            toast("촬영 완료! 아래 '저장'을 누르면 갤러리에 저장돼요")
                        } else {
                            toast("사진을 불러오지 못했습니다")
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    btnCapture.isEnabled = true
                    toast("촬영 실패: ${exception.message ?: "오류"}")
                }
            }
        )
    }

    private fun showPhoto(bitmap: Bitmap) {
        photoBitmap = bitmap
        photoPreview.setImageBitmap(bitmap)
        photoPreview.visibility = View.VISIBLE
        cameraPreview.visibility = View.INVISIBLE
        previewHint.visibility = View.GONE
        btnBackToCamera.visibility = View.VISIBLE
        updateHud()
    }

    private fun backToLiveCamera() {
        photoBitmap = null
        photoPreview.setImageDrawable(null)
        photoPreview.visibility = View.GONE
        cameraPreview.visibility = View.VISIBLE
        btnBackToCamera.visibility = View.GONE
        if (!cameraReady) startCamera()
        timestamp = nowStamp()
        textTimestamp.text = "촬영 시각  ·  $timestamp"
        updateHud()
    }

    // ------------------------------------------------------------ gallery

    private fun loadGalleryImage(uri: Uri) {
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { decodeUriOriented(uri) }
            if (bmp != null) {
                timestamp = nowStamp()
                textTimestamp.text = "촬영 시각  ·  $timestamp"
                showPhoto(bmp)
                toast("갤러리 사진을 불러왔습니다")
            } else {
                toast("사진을 불러오지 못했습니다")
            }
        }
    }

    private fun decodeFileOriented(file: File): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2600) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val orientation = try {
                ExifInterface(file.absolutePath)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } catch (t: Throwable) {
                ExifInterface.ORIENTATION_NORMAL
            }
            applyOrientation(bmp, orientation)
        } catch (t: Throwable) {
            null
        }
    }

    private fun decodeUriOriented(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2600) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            val orientation = try {
                contentResolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (t: Throwable) {
                ExifInterface.ORIENTATION_NORMAL
            }
            applyOrientation(bmp, orientation)
        } catch (t: Throwable) {
            null
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        } catch (t: Throwable) {
            bitmap
        }
    }

    // ------------------------------------------------------------ speed test

    private fun runSpeedTest() {
        if (measuring) return
        measuring = true
        btnMeasure.isEnabled = false
        btnMeasure.text = "측정 중…"
        measureProgress.progress = 0
        measureStatus.text = "준비 중…"
        measureJob = lifecycleScope.launch {
            try {
                val result = SpeedTester.run { percent, message ->
                    runOnUiThread {
                        measureProgress.progress = percent
                        measureStatus.text = message
                    }
                }
                val dl = String.format(Locale.US, "%.1f", result.downloadMbps)
                val lat = String.format(Locale.US, "%.0f", result.latencyMs)
                val jit = String.format(Locale.US, "%.0f", result.jitterMs)
                editDownload.setText(dl)
                editLatency.setText(lat)
                editJitter.setText(jit)
                measureProgress.progress = 100
                measureStatus.text = "완료 · ${dl} Mbps / ${lat} ms / 지터 ${jit} ms"
                toast("속도 측정 완료")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                measureStatus.text = "측정 실패: ${t.message ?: "네트워크 오류"}"
                toast("속도 측정 실패: ${t.message ?: "네트워크 오류"}")
            } finally {
                measuring = false
                btnMeasure.isEnabled = true
                btnMeasure.text = "⚡ 측정하기"
            }
        }
    }

    // ------------------------------------------------------------ location

    private fun onLocateClicked() {
        if (!LocationHelper.hasPermission(this)) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }
        fetchLocation(silent = false)
    }

    private fun fetchLocation(silent: Boolean) {
        if (!LocationHelper.hasPermission(this)) return
        locationJob?.cancel()
        btnLocate.isEnabled = false
        btnLocate.text = "찾는 중…"
        locationJob = lifecycleScope.launch {
            try {
                val place = LocationHelper.currentPlace(this@MainActivity)
                if (place != null) {
                    editLocation.setText(place.address)
                    if (!silent) toast("현재 위치를 입력했습니다")
                } else if (!silent) {
                    toast("위치를 확인하지 못했습니다. 위치 서비스를 켜 주세요")
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (!silent) toast("위치 조회 실패: ${t.message ?: "오류"}")
            } finally {
                btnLocate.isEnabled = true
                btnLocate.text = "현재 위치"
            }
        }
    }

    // ------------------------------------------------------------ HUD data

    private fun updateHud() {
        hudOverlay.data = currentData()
    }

    private fun currentData(): HudData = HudData(
        badge = network.badge,
        congestion = congestion,
        style = hudStyle,
        tagline = editTagline.text.toString().ifBlank { DEFAULT_TAGLINE },
        download = cleanValue(editDownload.text.toString()),
        latency = cleanValue(editLatency.text.toString()),
        jitter = cleanValue(editJitter.text.toString()),
        location = editLocation.text.toString().ifBlank { "위치 미설정" },
        timestamp = if (timestamp.isBlank()) nowStamp() else timestamp,
        is5g = network.is5g
    )

    private fun cleanValue(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return "0"
        return t.take(8)
    }

    private fun nowStamp(): String =
        SimpleDateFormat("yyyy.MM.dd (E) HH:mm", Locale.KOREA).format(Date())

    // ------------------------------------------------------------ render / save / share

    private fun buildOutputBitmap(): Bitmap? {
        val base = photoBitmap ?: cameraPreview.bitmap
        if (base == null) {
            toast("먼저 촬영하거나 갤러리에서 사진을 골라 주세요")
            return null
        }
        return HudRenderer.render(base, currentData())
    }

    private data class GalleryResult(val uri: Uri, val displayPath: String)

    private fun saveCurrent() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingSaveAfterPermission = true
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        val bitmap = buildOutputBitmap() ?: return
        btnSave.isEnabled = false
        btnSave.text = "저장 중…"
        saveJob = lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { writeToGallery(bitmap) }
                incrementPhotoCount()
                Toast.makeText(
                    this@MainActivity,
                    "갤러리에 저장했습니다 · ${result.displayPath}",
                    Toast.LENGTH_LONG
                ).show()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e(TAG, "갤러리 저장 실패", t)
                toast("저장에 실패했습니다: ${t.message ?: "오류"}")
            } finally {
                btnSave.isEnabled = true
                btnSave.text = "💾 갤러리에 저장"
            }
        }
    }

    /**
     * Writes the rendered 1080x1350 JPEG into MediaStore (Pictures/5G-SA-SNAP).
     * API 29+ uses RELATIVE_PATH + IS_PENDING 1 -> write -> flush -> IS_PENDING 0, then asks the
     * media scanner to pick it up so galleries show it immediately. API <= 28 writes to the public
     * Pictures folder and scans the file. Any failure deletes the pending row and rethrows so the
     * UI can show the real reason instead of failing silently.
     */
    private fun writeToGallery(bitmap: Bitmap): GalleryResult {
        val resolver = contentResolver
        val name = "5GSA_SNAP_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val now = System.currentTimeMillis()
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "5G-SA-SNAP")
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.DATE_ADDED, now / 1000)
            put(MediaStore.MediaColumns.DATE_MODIFIED, now / 1000)
        }
        val collection: Uri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/5G-SA-SNAP")
            values.put(MediaStore.Images.Media.IS_PENDING, 1)
            collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            if (!dir.exists() && !dir.mkdirs()) {
                throw IOException("사진 폴더를 만들 수 없습니다: ${dir.absolutePath}")
            }
            @Suppress("DEPRECATION")
            values.put(MediaStore.Images.Media.DATA, File(dir, name).absolutePath)
            @Suppress("DEPRECATION")
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val uri = resolver.insert(collection, values)
            ?: throw IOException("갤러리 DB에 사진 항목을 만들지 못했습니다")
        try {
            val written = resolver.openOutputStream(uri, "w")?.use { out ->
                val compressed = bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                out.flush()
                compressed
            } ?: false
            if (!written) throw IOException("이미지 데이터를 쓰지 못했습니다")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }

            // Some OEM galleries only refresh after an explicit media scan.
            runCatching {
                MediaScannerConnection.scanFile(
                    applicationContext,
                    arrayOf(File(dir, name).absolutePath),
                    arrayOf("image/jpeg"),
                    null
                )
            }
            runCatching { resolver.notifyChange(uri, null) }
            return GalleryResult(uri, "Pictures/5G-SA-SNAP/$name")
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun writeShareFile(bitmap: Bitmap): Uri {
        val dir = File(cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "5G-SA-SNAP.jpg")
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out) }
        return FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    }

    private fun shareCurrent() {
        if (captureMode == CaptureMode.VIDEO) {
            val videoUri = recordedVideoUri
            if (videoUri == null) {
                toast("먼저 🎬 녹화 시작으로 동영상을 녹화해 주세요")
                return
            }
            val text = buildCaption()
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, videoUri)
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newUri(contentResolver, "5G SA SNAP 동영상", videoUri)
            }
            runCatching { startActivity(Intent.createChooser(intent, "동영상 공유하기")) }
                .onFailure { toast("공유를 열 수 없습니다: ${it.message ?: "오류"}") }
            return
        }
        val bitmap = buildOutputBitmap() ?: return
        btnShare.isEnabled = false
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { writeShareFile(bitmap) }
                val text = buildCaption()
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, text)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = ClipData.newUri(contentResolver, "5G SA SNAP", uri)
                }
                startActivity(Intent.createChooser(intent, "공유하기"))
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                toast("공유를 열 수 없습니다: ${t.message ?: "오류"}")
            } finally {
                btnShare.isEnabled = true
            }
        }
    }

    // ------------------------------------------------------------ live speed cam (Reels / Shorts)

    private fun openLiveGauge() {
        val intent = Intent(this, LiveGaugeActivity::class.java).apply {
            putExtra(LiveGaugeActivity.EXTRA_LOCATION, editLocation.text.toString().trim())
            putExtra(LiveGaugeActivity.EXTRA_CONGESTION, congestion.label)
        }
        liveGaugeLauncher.launch(intent)
    }

    /** v0.7.0: 라이브 속도캠 화면에서 돌아온 측정값(피크 Mbps·지연·지터)을 HUD 입력칸에 자동 반영 */
    private fun applyLiveGaugeResult(data: Intent) {
        val parts = ArrayList<String>()
        if (data.hasExtra(LiveGaugeActivity.EXTRA_RESULT_DOWNLOAD)) {
            val dl = data.getDoubleExtra(LiveGaugeActivity.EXTRA_RESULT_DOWNLOAD, 0.0)
            if (dl > 0.0) {
                val text = String.format(Locale.US, "%.1f", dl)
                editDownload.setText(text)
                parts.add("${text} Mbps")
            }
        }
        if (data.hasExtra(LiveGaugeActivity.EXTRA_RESULT_LATENCY)) {
            val lat = data.getDoubleExtra(LiveGaugeActivity.EXTRA_RESULT_LATENCY, 0.0)
            if (lat > 0.0) {
                val text = String.format(Locale.US, "%.0f", lat)
                editLatency.setText(text)
                parts.add("${text} ms")
            }
        }
        if (data.hasExtra(LiveGaugeActivity.EXTRA_RESULT_JITTER)) {
            val jit = data.getDoubleExtra(LiveGaugeActivity.EXTRA_RESULT_JITTER, 0.0)
            val text = String.format(Locale.US, "%.0f", jit)
            editJitter.setText(text)
            parts.add("지터 ${text} ms")
        }
        if (parts.isEmpty()) return
        measureProgress.progress = 100
        measureStatus.text = "라이브 속도캠 측정 반영 · " + parts.joinToString(" / ")
        updateHud()
        toast("라이브 속도캠 측정값을 HUD에 반영했습니다")
    }

    // ------------------------------------------------------------ today's photo counter

    private fun todayKey(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    private fun photoCountToday(): Int {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getString(KEY_PHOTO_DATE, "") != todayKey()) return 0
        return prefs.getInt(KEY_PHOTO_COUNT, 0)
    }

    private fun setPhotoCountToday(count: Int) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putString(KEY_PHOTO_DATE, todayKey())
            .putInt(KEY_PHOTO_COUNT, count.coerceAtLeast(0))
            .apply()
        updatePhotoCounterUi()
    }

    private fun incrementPhotoCount() = setPhotoCountToday(photoCountToday() + 1)

    private fun videoCountToday(): Int {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getString(KEY_VIDEO_DATE, "") != todayKey()) return 0
        return prefs.getInt(KEY_VIDEO_COUNT, 0)
    }

    private fun setVideoCountToday(count: Int) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putString(KEY_VIDEO_DATE, todayKey())
            .putInt(KEY_VIDEO_COUNT, count.coerceAtLeast(0))
            .apply()
        updatePhotoCounterUi()
    }

    private fun incrementVideoCount() = setVideoCountToday(videoCountToday() + 1)

    private fun updatePhotoCounterUi() {
        val n = photoCountToday()
        val v = videoCountToday()
        textPhotoCount.text = "오늘의 기록  ·  사진 ${n}장 · 영상 ${v}편"
        val insta = n.coerceAtMost(INSTA_PHOTO_GOAL)
        val blog = n.coerceAtMost(BLOG_PHOTO_GOAL)
        progressInsta.max = INSTA_PHOTO_GOAL
        progressInsta.progress = insta
        progressBlog.max = BLOG_PHOTO_GOAL
        progressBlog.progress = blog
        textProgressInsta.text =
            "인스타 ${INSTA_PHOTO_GOAL}장  ${insta}/${INSTA_PHOTO_GOAL}" + if (n >= INSTA_PHOTO_GOAL) "  ✓" else ""
        textProgressBlog.text =
            "블로그 ${BLOG_PHOTO_GOAL}장  ${blog}/${BLOG_PHOTO_GOAL}" + if (n >= BLOG_PHOTO_GOAL) "  ✓" else ""
        textProgressInsta.setTextColor(
            ContextCompat.getColor(this, if (n >= INSTA_PHOTO_GOAL) R.color.accent else R.color.muted)
        )
        textProgressBlog.setTextColor(
            ContextCompat.getColor(this, if (n >= BLOG_PHOTO_GOAL) R.color.accent else R.color.muted)
        )
    }

    private fun confirmResetPhotoCount() {
        MaterialAlertDialogBuilder(this)
            .setTitle("오늘의 기록 초기화")
            .setMessage("오늘 저장한 사진·영상 숫자를 0으로 되돌릴까요? 갤러리에 저장된 사진과 영상은 지워지지 않습니다.")
            .setPositiveButton("초기화") { _, _ ->
                setPhotoCountToday(0)
                setVideoCountToday(0)
                toast("오늘의 기록을 초기화했습니다")
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
