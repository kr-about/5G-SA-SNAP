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
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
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
        const val DEFAULT_HASHTAGS = ShareTags.DEFAULT_HASHTAGS
        const val BLOG_DISCLOSURE = "KT로부터 5G 네트워크 슬라이싱 서비스 체험 기회를 제공받아 작성한 후기입니다."
        private const val KEY_PHOTO_DATE = "photo_count_date"
        private const val KEY_PHOTO_COUNT = "photo_count"
        private const val KEY_VIDEO_DATE = "video_count_date"
        private const val KEY_VIDEO_COUNT = "video_count"
        private const val INSTA_PHOTO_GOAL = 3
        private const val BLOG_PHOTO_GOAL = 8
        private const val CAMERA_REBIND_DELAY_MS = 250L

        /** 5G SA 현장 스팟 20곳 (전단지 기준) — 좌표는 [Spots]에 정의됩니다 (v0.8.0 GPS 자동 매칭) */
        val SPOTS: List<Spot> = Spots.ALL
        val SPOT_NAMES: List<String> = Spots.NAMES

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
    private lateinit var btnCapture: MaterialButton
    private lateinit var btnGallery: MaterialButton
    private lateinit var btnRetake: MaterialButton
    private lateinit var textAutoTags: TextView
    private lateinit var textVideoModeHint: TextView
    private lateinit var chipGroupCaptureMode: ChipGroup
    private lateinit var networkBadge: TextView
    private lateinit var networkStatus: TextView
    private lateinit var networkDetail: TextView
    private lateinit var btnRefreshNetwork: TextView
    private lateinit var chipGroupStyle: ChipGroup
    private lateinit var editTagline: EditText
    private lateinit var saveHint: TextView
    private lateinit var btnMeasure: MaterialButton
    private lateinit var measureProgress: ProgressBar
    private lateinit var measureStatus: TextView
    private lateinit var textStability: TextView
    private lateinit var editDownload: EditText
    private lateinit var editUpload: EditText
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
    private lateinit var btnTagLocation: MaterialButton
    private lateinit var btnTagLocationQuick: MaterialButton
    private lateinit var btnSpotChecklist: MaterialButton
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
    // v0.8.0: 접었다 펴는 보조 패널들
    private lateinit var btnToggleNetwork: TextView
    private lateinit var panelNetwork: View
    private lateinit var btnToggleMetrics: TextView
    private lateinit var panelMetrics: View
    private lateinit var btnToggleShare: TextView
    private lateinit var panelShare: View
    // v0.9.0: 하단 탭 · 스팟 맵 · 내 장소/방문 기록 저장소
    private lateinit var cameraScroll: ScrollView
    private lateinit var spotMapContainer: View
    private lateinit var bottomTabCamera: TextView
    private lateinit var bottomTabMap: TextView
    private lateinit var btnSavePlaceName: MaterialButton
    private lateinit var btnLogVisit: MaterialButton
    private lateinit var spotStore: SpotStore
    private lateinit var spotMapController: SpotMapController
    private var activeTab: BottomTab = BottomTab.CAMERA

    private enum class BottomTab { CAMERA, MAP }

    // State
    private var cameraProvider: ProcessCameraProvider? = null
    private var previewUseCase: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var photoBitmap: Bitmap? = null
    private var cameraReady = false
    private var cameraStarting = false
    private var loadingShareSettings = false
    private var measuring = false
    private var measureJob: Job? = null
    private var locationJob: Job? = null
    private var saveJob: Job? = null
    private var pendingSaveAfterPermission = false

    // v0.8.0: 동영상 모드는 HUD가 입혀진 9:16 영상(HudVideoActivity + ScreenRecordService)으로 녹화합니다.
    private var captureMode: CaptureMode = CaptureMode.PHOTO
    private var recordedVideoUri: Uri? = null

    private var tipsExpanded = false
    private var networkExpanded = false
    private var metricsExpanded = false
    private var shareExpanded = false
    private var lastFix: LocationHelper.Place? = null
    private var hudStyle: HudStyle = HudStyle.NRC_BOLD
    private var network: NetworkMonitor.Snapshot =
        NetworkMonitor.Snapshot("5G SA", "네트워크 감지 중", "잠시만 기다려 주세요.", true, true, true)
    private var timestamp: String = ""

    /**
     * v0.8.1: HudVideoActivity·LiveGaugeActivity·SNS 공유 시트 등에서 돌아오면 라이브 카메라를 다시 바인딩합니다.
     * (다른 화면이 카메라를 쓰고 돌아온 뒤 미리보기가 검게 멈추는 문제를 막기 위함)
     */
    private val resumeCameraRebind = Runnable {
        if (isFinishing || isDestroyed) return@Runnable
        if (hasCameraPermission()) rebindCamera(showHintOnError = false)
    }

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
        }

    /** v0.8.0: HUD 영상 모드가 저장한 영상 URI를 돌려받으면 공유 버튼과 오늘 기록에 바로 반영합니다. */
    private val hudVideoLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val uriText = result.data?.getStringExtra(HudVideoActivity.EXTRA_RESULT_VIDEO_URI) ?: return@registerForActivityResult
            recordedVideoUri = Uri.parse(uriText)
            incrementVideoCount()
            updateRetakeUi()
            Toast.makeText(
                this,
                "HUD 영상이 갤러리(Movies/5G-SA-SNAP)에 저장됐어요! '🔄 다시 찍기'로 다시 녹화하거나 '동영상 공유하기'로 공유해 보세요.",
                Toast.LENGTH_LONG
            ).show()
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
        // v0.9.0: MapView 인플레이트 전에 osmdroid User-Agent·타일 캐시 경로를 먼저 잡습니다.
        SpotMapController.configureOsmdroid(this)
        setContentView(R.layout.activity_main)
        bindViews()
        spotStore = SpotStore(this)
        setupSpotMap()
        setupPreviewSize()
        setupChips()
        setupListeners()
        setupBottomTabs()
        loadShareSettings()
        updatePhotoCounterUi()

        timestamp = nowStamp()
        textTimestamp.text = "촬영 시각  ·  $timestamp"
        editTagline.setText(DEFAULT_TAGLINE)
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
        updateAutoTagHint()
        updateRetakeUi()
        if (::spotMapController.isInitialized) spotMapController.onResume()
        // v0.8.1: 돌아오자마자 1회 다시 바인딩(자식 화면이 완전히 내려간 뒤가 되도록 짧게 늦춤)
        window.decorView.removeCallbacks(resumeCameraRebind)
        window.decorView.postDelayed(resumeCameraRebind, CAMERA_REBIND_DELAY_MS)
    }

    override fun onPause() {
        window.decorView.removeCallbacks(resumeCameraRebind)
        if (::spotMapController.isInitialized) spotMapController.onPause()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
    }

    override fun onDestroy() {
        measureJob?.cancel()
        locationJob?.cancel()
        saveJob?.cancel()
        window.decorView.removeCallbacks(timestampTicker)
        window.decorView.removeCallbacks(resumeCameraRebind)
        if (::spotMapController.isInitialized) spotMapController.onDestroy()
        releaseCamera()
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
        btnCapture = findViewById(R.id.btnCapture)
        btnGallery = findViewById(R.id.btnGallery)
        btnRetake = findViewById(R.id.btnRetake)
        textAutoTags = findViewById(R.id.textAutoTags)
        textVideoModeHint = findViewById(R.id.textVideoModeHint)
        chipGroupCaptureMode = findViewById(R.id.chipGroupCaptureMode)
        networkBadge = findViewById(R.id.networkBadge)
        networkStatus = findViewById(R.id.networkStatus)
        networkDetail = findViewById(R.id.networkDetail)
        btnRefreshNetwork = findViewById(R.id.btnRefreshNetwork)
        chipGroupStyle = findViewById(R.id.chipGroupStyle)
        editTagline = findViewById(R.id.editTagline)
        saveHint = findViewById(R.id.saveHint)
        btnMeasure = findViewById(R.id.btnMeasure)
        measureProgress = findViewById(R.id.measureProgress)
        measureStatus = findViewById(R.id.measureStatus)
        textStability = findViewById(R.id.textStability)
        editDownload = findViewById(R.id.editDownload)
        editUpload = findViewById(R.id.editUpload)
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
        btnTagLocation = findViewById(R.id.btnTagLocation)
        btnTagLocationQuick = findViewById(R.id.btnTagLocationQuick)
        btnSpotChecklist = findViewById(R.id.btnSpotChecklist)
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
        btnToggleNetwork = findViewById(R.id.btnToggleNetwork)
        panelNetwork = findViewById(R.id.panelNetwork)
        btnToggleMetrics = findViewById(R.id.btnToggleMetrics)
        panelMetrics = findViewById(R.id.panelMetrics)
        btnToggleShare = findViewById(R.id.btnToggleShare)
        panelShare = findViewById(R.id.panelShare)
        cameraScroll = findViewById(R.id.cameraScroll)
        spotMapContainer = findViewById(R.id.spotMapContainer)
        bottomTabCamera = findViewById(R.id.bottomTabCamera)
        bottomTabMap = findViewById(R.id.bottomTabMap)
        btnSavePlaceName = findViewById(R.id.btnSavePlaceName)
        btnLogVisit = findViewById(R.id.btnLogVisit)
    }

    /** v0.9.0: 하단 '🗺 스팟 맵' 탭 컨트롤러 (osmdroid) */
    private fun setupSpotMap() {
        spotMapController = SpotMapController(
            activity = this,
            root = spotMapContainer,
            store = spotStore,
            officialNames = SPOT_NAMES,
            currentFix = { lastFix },
            onPickTag = { name ->
                applyLocationTag(name)
                selectTab(BottomTab.CAMERA)
            },
            onAddCurrentPlace = {
                openCustomPlaceDialog(prefill = null) { name -> spotMapController.focusPlace(name) }
            },
            onRequestLocation = { onMapZoomMeRequested() },
            onDataChanged = {
                updateSpotButton()
                updateSpotSummary()
            }
        )
    }

    private fun setupBottomTabs() {
        bottomTabCamera.setOnClickListener { selectTab(BottomTab.CAMERA) }
        bottomTabMap.setOnClickListener { selectTab(BottomTab.MAP) }
        selectTab(BottomTab.CAMERA)
    }

    /** 탭 전환 — ScrollView/지도 컨테이너의 표시만 바꿔 카메라·측정값·태그 상태는 그대로 유지합니다. */
    private fun selectTab(tab: BottomTab) {
        activeTab = tab
        cameraScroll.visibility = if (tab == BottomTab.CAMERA) View.VISIBLE else View.GONE
        spotMapContainer.visibility = if (tab == BottomTab.MAP) View.VISIBLE else View.GONE
        styleBottomTab(bottomTabCamera, tab == BottomTab.CAMERA)
        styleBottomTab(bottomTabMap, tab == BottomTab.MAP)
        if (!::spotMapController.isInitialized) return
        if (tab == BottomTab.MAP) {
            spotMapController.onShown()
        } else {
            spotMapController.onHidden()
            // 다른 화면/탭에 다녀와도 미리보기가 검게 멈추지 않게 다시 바인딩합니다.
            window.decorView.removeCallbacks(resumeCameraRebind)
            window.decorView.postDelayed(resumeCameraRebind, CAMERA_REBIND_DELAY_MS)
        }
    }

    private fun styleBottomTab(view: TextView, selected: Boolean) {
        view.setTextColor(ContextCompat.getColor(this, if (selected) R.color.accent else R.color.muted))
        view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
    }

    /** 스팟 맵의 '📍 내 위치' — 좌표가 없으면 위치를 조회하고, 도착하면 onFixUpdated 가 지도 중심을 옮깁니다. */
    private fun onMapZoomMeRequested() {
        if (!LocationHelper.hasPermission(this)) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }
        toast("현재 위치를 확인하고 있어요…")
        fetchLocation(silent = true, autoFillTag = false)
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
        chipGroupCaptureMode.setOnCheckedStateChangeListener { _, checkedIds ->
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

    private fun setupListeners() {
        btnCapture.setOnClickListener { onCaptureClicked() }
        btnGallery.setOnClickListener {
            if (captureMode == CaptureMode.PHOTO) galleryLauncher.launch("image/*")
        }
        btnRetake.setOnClickListener { backToLiveCamera() }
        btnRefreshNetwork.setOnClickListener {
            refreshNetwork()
            toast("네트워크를 다시 감지했습니다")
        }
        btnMeasure.setOnClickListener { runSpeedTest() }
        btnLocate.setOnClickListener { onLocateClicked() }
        btnSave.setOnClickListener { saveCurrent() }
        btnShare.setOnClickListener { shareCurrent() }
        btnGuide.setOnClickListener { showUsageGuide() }

        // v0.8.2: 장소 태그(사진·HUD 표시)와 공식 20곳 방문 기록을 분리
        btnTagLocation.setOnClickListener { showLocationTagPicker() }
        btnTagLocationQuick.setOnClickListener { showLocationTagPicker() }
        btnSpotChecklist.setOnClickListener { showOfficialSpotChecklist() }
        btnShareInsta.setOnClickListener { shareToChannel(ShareChannel.INSTAGRAM) }
        btnShareBlog.setOnClickListener { shareToChannel(ShareChannel.BLOG) }
        btnShareYoutube.setOnClickListener { shareToChannel(ShareChannel.YOUTUBE) }
        btnCopyTags.setOnClickListener { copyTags() }
        btnToggleTips.setOnClickListener { toggleTips() }
        btnResetPhotoCount.setOnClickListener { confirmResetPhotoCount() }
        btnLiveGauge.setOnClickListener { openLiveGauge() }
        // v0.9.0: 직접 적은 장소명 저장 · 현재 장소 +1 방문 · 요약줄 탭으로 이름 저장
        btnSavePlaceName.setOnClickListener { saveCurrentLocationName() }
        btnLogVisit.setOnClickListener { logVisitForCurrentLocation() }
        textSpotSummary.setOnClickListener {
            openCustomPlaceDialog(prefill = editLocation.text.toString().trim().ifEmpty { null })
        }

        // v0.8.0: 접었다 펴는 보조 패널 토글
        btnToggleNetwork.setOnClickListener { toggleSection(Section.NETWORK) }
        btnToggleMetrics.setOnClickListener { toggleSection(Section.METRICS) }
        btnToggleShare.setOnClickListener { toggleSection(Section.SHARE) }

        editTagline.doAfterTextChanged { updateHud() }
        editDownload.doAfterTextChanged { updateHud() }
        editUpload.doAfterTextChanged { updateHud() }
        editLatency.doAfterTextChanged { updateHud() }
        editJitter.doAfterTextChanged { updateHud() }
        editLocation.doAfterTextChanged {
            updateSpotSummary()
            updateHud()
        }
        editHashtags.doAfterTextChanged {
            if (!loadingShareSettings) {
                saveShareSettings()
                updateAutoTagHint()
            }
        }
        editMention.doAfterTextChanged {
            if (!loadingShareSettings) {
                saveShareSettings()
                updateAutoTagHint()
            }
        }
    }

    private enum class Section { NETWORK, METRICS, SHARE }

    /** v0.8.0: 보조 패널은 기본 접힘 — 토글로 펼쳐서 스크롤을 줄입니다. */
    private fun toggleSection(section: Section) {
        when (section) {
            Section.NETWORK -> {
                networkExpanded = !networkExpanded
                panelNetwork.visibility = if (networkExpanded) View.VISIBLE else View.GONE
                btnToggleNetwork.text = if (networkExpanded) "▴ 네트워크 상세 접기" else "▸ 네트워크 상세 보기"
            }
            Section.METRICS -> {
                metricsExpanded = !metricsExpanded
                panelMetrics.visibility = if (metricsExpanded) View.VISIBLE else View.GONE
                btnToggleMetrics.text = if (metricsExpanded) "▴ 수치 · 위치 직접 입력 접기" else "▸ 수치 · 위치 직접 입력 (태그라인)"
            }
            Section.SHARE -> {
                shareExpanded = !shareExpanded
                panelShare.visibility = if (shareExpanded) View.VISIBLE else View.GONE
                btnToggleShare.text = if (shareExpanded) "▴ 해시태그 · 멘션 · 스팟 · 채널별 팁 접기" else "▸ 해시태그 · 멘션 · 스팟 · 채널별 팁"
            }
        }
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
        if (LocationHelper.hasPermission(this) && (editLocation.text.isNullOrBlank() || activeTab == BottomTab.MAP)) {
            fetchLocation(silent = true, autoFillTag = editLocation.text.isNullOrBlank())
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
            "1)  ⚡ 측정하기 — 핑 10회 keep-alive + 국내 미러(KAIST·카카오) 우선 6개 스트림 10초 다운로드, 이어서 Cloudflare 업로드 6초 측정. 앞 구간을 버리고 피크 구간 속도를 보여줘요. 지연·지터로 안정성(초저지연 안정 ~ 고부하 구간)은 자동 판정돼요.",
            "2)  📷 사진 모드 — 촬영·갤러리로 사진을 고르고 HUD 스타일 칩을 고르면 미리보기에 바로 반영돼요. 촬영 후 '🔄 다시 찍기'를 누르면 바로 라이브 카메라로 돌아가 몇 번이고 다시 찍을 수 있고, '갤러리에 저장'을 누르면 앨범(Pictures/5G-SA-SNAP)에 저장돼요.",
            "3)  🎬 동영상 모드 — '🎬 HUD 영상 녹화'를 누르면 카운트다운 뒤 HUD(5G SA·속도·위치·시각)가 입혀진 9:16 영상이 녹화되고, 화면을 탭하면 갤러리(Movies/5G-SA-SNAP)에 저장돼요. 녹화 후에도 '🔄 다시 찍기'로 바로 다시 녹화할 수 있고, 유튜브·인스타 버튼으로 바로 공유할 수 있어요.",
            "4)  🏷 장소 태그 · ✏️ 직접 입력 — '현재 장소 태그 선택'은 지금 사진·HUD에 표시할 이름만 바꿔요(공식 20곳 + 인기 15곳 + 내 장소). 호텔·건물 이름은 '✏️ 직접 입력'으로 적거나, 위치칸에 적고 '💾 이름 저장'을 누르면 내 장소로 저장돼요. '현재 위치'를 누르면 GPS로 1.5km 안의 가까운 장소를 찾아 원탭으로 태그할 수 있어요.",
            "5)  ✅ 방문 기록 · 재방문 — '공식 20곳 방문 기록' 목록은 방문한 곳도 숨기지 않고 모두 보여 줘요. 스팟 이름을 탭하거나 '+1 방문'을 누르면 방문 횟수가 쌓이고(재방문 2회·3회…), '−'로 되돌릴 수 있어요. 현재 장소는 '➕ +1 방문' 버튼으로 바로 기록할 수 있어요.",
            "6)  🗺 스팟 맵 — 맨 아래 '🗺 스팟 맵' 탭에서 공식·인기·내 장소를 지도 마커로 보고 방문 횟수를 색(파랑 미방문 · 민트 1회 · 골드 재방문 2+, 숫자 표시)으로 구분해요. 마커를 탭하면 🏷 태그로 쓰기 · +1 방문 · −1 · 삭제(내 장소)를 할 수 있어요.",
            "7)  🎥 라이브 속도캠 — '측정 시작'을 누르면 화면 녹화 권한 확인 뒤 자동으로 화면 녹화가 시작되고(● REC 타이머, 30초 달성 시 강조), '측정 중지'를 누르면 갤러리(Movies/5G-SA-SNAP)에 MP4로 저장돼요.",
            "8)  ▸ 접힌 패널 — '네트워크 상세' '수치·위치 직접 입력' '해시태그·멘션·스팟·채널별 팁'은 필요할 때만 펼쳐서 써요.",
            "9)  🏷 자동 태그 — 필수 해시태그 #광고 #KT5G네트워크슬라이싱 #KT5G #KTSA와 @kt.corp가 저장·공유할 때마다 캡션에 자동으로 붙고 클립보드에도 복사돼요."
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
        // v0.7.1: 예전 기본값(#광고 없음) → #광고 추가.
        // v0.8.1: 저장값이 비어 있거나 필수 해시태그·멘션이 빠져 있어도 여기서 바로잡아 저장합니다.
        val savedTags = prefs.getString(KEY_HASHTAGS, null)
        val savedMention = prefs.getString(KEY_MENTION, null)
        val tags = ShareTags.normalizeHashtags(savedTags)
        val mention = ShareTags.normalizeMention(savedMention)
        if (savedTags != tags || savedMention != mention) {
            prefs.edit()
                .putString(KEY_HASHTAGS, tags)
                .putString(KEY_MENTION, mention)
                .apply()
        }
        loadingShareSettings = true
        editHashtags.setText(tags)
        editMention.setText(mention)
        loadingShareSettings = false
        updateAutoTagHint()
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

    /** v0.8.1: 지금 공유 캡션에 자동으로 붙는 필수 해시태그·멘션을 잠금 없이 화면에 보여 줍니다. */
    private fun updateAutoTagHint() {
        if (!::textAutoTags.isInitialized || !::editHashtags.isInitialized) return
        val tags = ShareTags.normalizeHashtags(editHashtags.text.toString())
        val mention = ShareTags.normalizeMention(editMention.text.toString())
        textAutoTags.text = "🏷 자동 태그 ON  ·  $tags  ·  $mention"
    }

    // ------------------------------------------------------------ spots · custom places · visit records (v0.9.0)

    private fun allPlaceItems(): List<PlaceItem> {
        val list = ArrayList<PlaceItem>(Spots.ALL_PLACES.size + 4)
        Spots.ALL.forEach { list.add(PlaceItem(it.name, it.lat, it.lng, PlaceKind.OFFICIAL)) }
        Spots.POPULAR.forEach { list.add(PlaceItem(it.name, it.lat, it.lng, PlaceKind.POPULAR)) }
        spotStore.getCustomSpots().forEach { list.add(PlaceItem(it.name, it.lat, it.lng, PlaceKind.CUSTOM)) }
        return list
    }

    /** 공식 20곳 + 인기 15곳 + 내 장소(좌표 있는 곳) 중 현재 위치에서 가장 가까운 장소. */
    private fun nearestPlace(lat: Double, lng: Double, maxMeters: Double = Spots.MATCH_RADIUS_METERS): Pair<PlaceItem, Double>? {
        var best: Pair<PlaceItem, Double>? = null
        for (p in allPlaceItems()) {
            val plat = p.lat ?: continue
            val plng = p.lng ?: continue
            val d = Spots.distanceMeters(lat, lng, plat, plng)
            if (best == null || d < best.second) best = p to d
        }
        return best?.takeIf { it.second <= maxMeters }
    }

    private fun refreshSpotUi() {
        updateSpotButton()
        updateSpotSummary()
        if (::spotMapController.isInitialized) spotMapController.refresh()
    }

    private fun updateSpotSummary() {
        val loc = editLocation.text.toString().trim()
        val item = allPlaceItems().firstOrNull { it.name == loc }
        val record = spotStore.getRecord(loc)
        val count = record?.count ?: 0
        val visitSuffix = if (count > 0) " · ${count}회 방문" else " · 미방문"
        val status = when {
            loc.isEmpty() -> "미선택"
            item != null -> "$loc [${item.kind.label}$visitSuffix]"
            else -> "$loc [직접 입력$visitSuffix]"
        }
        val fix = lastFix
        val hints = ArrayList<String>()
        if (fix != null) {
            nearestPlace(fix.latitude, fix.longitude)?.let {
                hints.add("가까운 ${it.first.kind.label} ${it.first.name} (${Spots.formatDistance(it.second)})")
            }
        }
        val done = spotStore.officialCompletedCount(SPOT_NAMES)
        val totalOfficial = spotStore.totalOfficialVisitCount(SPOT_NAMES)
        val customCount = spotStore.getCustomSpots().size
        val sb = StringBuilder("현장 스팟  ·  $status")
        if (hints.isNotEmpty()) sb.append("\n· ").append(hints.joinToString("\n· "))
        sb.append("\n· 공식 20곳 방문 기록  ·  완료 ${done}/20" + if (totalOfficial > done) " (총 ${totalOfficial}회)" else "")
        sb.append("  ·  내 장소 ${customCount}곳")
        textSpotSummary.text = sb.toString()
    }

    /** 목록에 보여 줄 라벨. 방문 횟수가 있으면 '· N회'를 붙입니다. */
    private fun placeLabel(item: PlaceItem, records: Map<String, VisitRecord>): String {
        val count = records[item.name]?.count ?: 0
        return if (count > 0) "[${item.kind.label}] ${item.name} · ${count}회" else "[${item.kind.label}] ${item.name}"
    }

    /**
     * v0.9.0: 지금 사진·HUD에 표시할 '장소 태그'만 고르는 단일 선택 목록
     * (공식 20곳 + 인기 15곳 + 내 장소). 방문 기록은 바뀌지 않습니다.
     * '✏️ 직접 입력'으로 호텔·건물 이름을 직접 적어 내 장소로 저장할 수 있습니다.
     */
    private fun showLocationTagPicker() {
        val records = spotStore.allRecords()
        val items = allPlaceItems()
        val labels = items.map { placeLabel(it, records) }.toTypedArray()
        val currentName = editLocation.text.toString().trim()
        val checked = items.indexOfFirst { it.name == currentName }
        val near = lastFix?.let { nearestPlace(it.latitude, it.longitude) }
        val customCount = items.count { it.kind == PlaceKind.CUSTOM }
        val title = buildString {
            append("🏷 현재 장소 태그 선택\n공식 20곳 + 인기 15곳 + 내 장소 ${customCount}곳 · 방문 기록은 바뀌지 않아요")
            if (near != null) {
                append("\n가까운 추천: ${placeLabel(near.first, records)} (${Spots.formatDistance(near.second)})")
            }
        }
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                applyLocationTag(items[which].name)
                dialog.dismiss()
            }
            .setNegativeButton("닫기", null)
            .setPositiveButton("✏️ 직접 입력") { _, _ ->
                openCustomPlaceDialog(prefill = currentName.ifEmpty { null })
            }
        if (near != null) {
            builder.setNeutralButton("가까운 추천 적용") { _, _ -> applyLocationTag(near.first.name) }
        }
        builder.show()
    }

    /** 장소 태그만 바꿉니다. 방문 기록은 건드리지 않습니다. */
    private fun applyLocationTag(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        editLocation.setText(clean)
        updateSpotSummary()
        updateHud()
        val item = allPlaceItems().firstOrNull { it.name == clean }
        val rec = spotStore.getRecord(clean)
        val kind = item?.let { "[${it.kind.label}] " } ?: ""
        val visit = if (rec != null && rec.count > 0) " · ${rec.count}회 방문 기록" else ""
        toast("장소 태그: $kind$clean$visit")
    }

    /**
     * v0.9.0: 장소명 직접 입력 다이얼로그.
     * 주소 대신 호텔·건물·가게 이름을 그대로 적어 HUD에 표시하고, 체크하면 '내 장소'로 저장합니다.
     * 현재 위치 좌표(lastFix)가 있으면 함께 저장해 스팟 맵에 마커로 표시됩니다.
     */
    private fun openCustomPlaceDialog(prefill: String? = null, onSaved: ((String) -> Unit)? = null) {
        val dp = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (4 * dp).toInt(), (20 * dp).toInt(), 0)
        }
        val note = TextView(this).apply {
            text = "주소 대신 호텔·건물·가게 이름을 적으면 그 이름이 HUD와 사진에 그대로 표시돼요."
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
        }
        val edit = EditText(this).apply {
            hint = "예) 르메르디앙 서울 명동, 스타벅스 을지로점"
            setText(prefill ?: "")
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_input)
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
        }
        val check = CheckBox(this).apply {
            text = "내 장소 목록에 저장(지도 표시)"
            isChecked = true
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            textSize = 13f
        }
        val fix = lastFix
        val coordNote = TextView(this).apply {
            text = if (fix != null) "📍 현재 좌표가 함께 저장돼 스팟 맵에 표시돼요."
            else "📍 지금은 좌표가 없어 목록에만 저장돼요. '현재 위치'를 누른 뒤 저장하면 지도에도 표시돼요."
            textSize = 11f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
        }
        container.addView(note)
        container.addView(
            edit,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * dp).toInt()
            }
        )
        container.addView(
            check,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (6 * dp).toInt()
            }
        )
        container.addView(
            coordNote,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (2 * dp).toInt()
            }
        )

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("✏️ 장소명 직접 입력")
            .setView(container)
            .setPositiveButton("적용", null)
            .setNegativeButton("취소", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = edit.text.toString().trim()
                if (name.isEmpty()) {
                    edit.error = "장소명을 입력해 주세요"
                    toast("장소명을 먼저 입력해 주세요")
                    return@setOnClickListener
                }
                applyLocationTag(name)
                var message = "장소 태그: $name"
                if (check.isChecked) {
                    if (Spots.ALL_PLACES.any { it.name == name }) {
                        message = "장소 태그: $name (이미 공식·인기 장소 목록에 있어요)"
                    } else {
                        val curFix = lastFix
                        spotStore.addOrUpdateCustomSpot(name, curFix?.latitude, curFix?.longitude)
                        message = if (curFix != null) "장소 태그: $name · 내 장소에 저장(지도 표시)"
                        else "장소 태그: $name · 내 장소에 저장(좌표 없음)"
                        refreshSpotUi()
                        onSaved?.invoke(name)
                    }
                } else {
                    refreshSpotUi()
                }
                toast(message)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    /** 수치 패널의 '💾 이름 저장' — editLocation 에 적은 이름을 내 장소로 저장합니다. */
    private fun saveCurrentLocationName() {
        val loc = editLocation.text.toString().trim()
        if (loc.isEmpty()) {
            toast("먼저 장소명을 입력하거나 '현재 위치'를 눌러 주세요")
            return
        }
        if (Spots.ALL_PLACES.any { it.name == loc }) {
            toast("이미 공식·인기 장소 목록에 있는 이름이에요")
            updateSpotSummary()
            return
        }
        val fix = lastFix
        spotStore.addOrUpdateCustomSpot(loc, fix?.latitude, fix?.longitude)
        refreshSpotUi()
        toast(if (fix != null) "내 장소에 저장했습니다: $loc (지도 표시)" else "내 장소에 저장했습니다: $loc (좌표 없음)")
    }

    /** 수치 패널의 '➕ +1 방문' — 지금 장소 태그(editLocation)의 방문 횟수를 +1 합니다. */
    private fun logVisitForCurrentLocation() {
        val loc = editLocation.text.toString().trim()
        if (loc.isEmpty()) {
            toast("방문 기록을 남길 장소가 없어요. '🏷 장소 선택'이나 '✏️ 직접 입력'으로 먼저 정해 주세요")
            return
        }
        val rec = spotStore.incrementVisit(loc)
        refreshSpotUi()
        val item = allPlaceItems().firstOrNull { it.name == loc }
        val label = if (item != null) "[${item.kind.label}] $loc" else loc
        toast("$label 방문 기록 +1 · 총 ${rec?.count ?: 1}회")
    }

    /**
     * v0.9.0: 공식 20곳 '방문 기록' 목록. 방문한 곳도 숨기지 않고 모두 보여 주며,
     * 각 줄에서 +1 방문(재방문 횟수 쌓기) · −(되돌리기)를 할 수 있습니다.
     * 사진·HUD의 현재 장소 태그(editLocation)는 바꾸지 않습니다.
     */
    private fun showOfficialSpotChecklist() {
        val dp = resources.displayMetrics.density
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((6 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt(), (2 * dp).toInt())
        }
        scroll.addView(list)
        scroll.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.58f).toInt()
        )

        var dialog: AlertDialog? = null
        fun titleText(): String {
            val done = spotStore.officialCompletedCount(SPOT_NAMES)
            val total = spotStore.totalOfficialVisitCount(SPOT_NAMES)
            return "✅ 공식 20곳 방문 기록 · 완료 ${done}/20" + if (total > done) " (총 ${total}회)" else ""
        }
        fun render() {
            list.removeAllViews()
            val records = spotStore.allRecords()
            val hint = TextView(this).apply {
                text = "이름을 탭하거나 '+1 방문'으로 재방문을 쌓고, '−'로 되돌려요. 현재 사진 위치 태그는 바뀌지 않아요."
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
                setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt())
            }
            list.addView(hint)
            for (name in SPOT_NAMES) {
                val rec = records[name]
                val count = rec?.count ?: 0
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((6 * dp).toInt(), (5 * dp).toInt(), 0, (5 * dp).toInt())
                }
                val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val tvName = TextView(this).apply {
                    text = name
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                    setTypeface(null, Typeface.BOLD)
                }
                val tvStatus = TextView(this).apply {
                    text = SpotStore.formatVisitShort(rec)
                    textSize = 11f
                    setTextColor(
                        when {
                            count >= 2 -> 0xFFFFB020.toInt()
                            count == 1 -> 0xFF2BD98A.toInt()
                            else -> ContextCompat.getColor(this@MainActivity, R.color.muted)
                        }
                    )
                }
                texts.addView(tvName)
                texts.addView(tvStatus)
                texts.setOnClickListener {
                    spotStore.incrementVisit(name)
                    refreshSpotUi()
                    dialog?.setTitle(titleText())
                    render()
                }

                val btnMinus = TextView(this).apply {
                    text = "−"
                    gravity = Gravity.CENTER
                    textSize = 17f
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                    background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_input)
                    alpha = if (count >= 1) 1f else 0.35f
                    isEnabled = count >= 1
                    layoutParams = LinearLayout.LayoutParams((38 * dp).toInt(), (38 * dp).toInt()).apply {
                        marginStart = (4 * dp).toInt()
                    }
                    setOnClickListener {
                        spotStore.decrementVisit(name)
                        refreshSpotUi()
                        dialog?.setTitle(titleText())
                        render()
                    }
                }
                val btnPlus = TextView(this).apply {
                    text = "+1 방문"
                    gravity = Gravity.CENTER
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent))
                    background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_input)
                    setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (38 * dp).toInt()).apply {
                        marginStart = (6 * dp).toInt()
                    }
                    setOnClickListener {
                        spotStore.incrementVisit(name)
                        refreshSpotUi()
                        dialog?.setTitle(titleText())
                        render()
                    }
                }
                row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(btnMinus)
                row.addView(btnPlus)
                list.addView(row)
                list.addView(
                    View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                        setBackgroundColor(0xFF1E2635.toInt())
                    }
                )
            }
        }
        render()

        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(titleText())
            .setView(scroll)
            .setPositiveButton("닫기", null)
            .create()
        dialog.show()
    }

    private fun updateSpotButton() {
        val done = spotStore.officialCompletedCount(SPOT_NAMES)
        val total = spotStore.totalOfficialVisitCount(SPOT_NAMES)
        btnSpotChecklist.text = if (total > done) {
            "✅ 공식 20곳 방문 기록 · 완료 ${done}/20 (총 ${total}회)"
        } else {
            "✅ 공식 20곳 방문 기록 · 완료 ${done}/20"
        }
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
        val ul = cleanValue(editUpload.text.toString())
        val lat = cleanValue(editLatency.text.toString())
        val jit = cleanValue(editJitter.text.toString())
        val tags = ShareTags.normalizeHashtags(editHashtags.text.toString())
        val mention = ShareTags.normalizeMention(editMention.text.toString())
        return ReviewDrafts.build(
            channel,
            ReviewDrafts.Params(
                location = loc,
                badge = network.badge,
                stability = StabilityLevel.from(parseNum(editLatency.text.toString()), parseNum(editJitter.text.toString())),
                download = dl,
                upload = ul,
                latency = lat,
                jitter = jit,
                timestamp = if (timestamp.isBlank()) nowStamp() else timestamp,
                tags = tags,
                mention = mention
            )
        )
    }

    private fun parseNum(raw: String): Double? = raw.trim().toDoubleOrNull()

    private fun copyTags() {
        val text = ShareTags.captionFooter(editHashtags.text.toString(), editMention.text.toString())
        copyToClipboard("5G SA SNAP 해시태그", text)
        toast("필수 태그를 복사했어요")
    }

    private fun shareToChannel(channel: ShareChannel) {
        if (captureMode == CaptureMode.VIDEO) {
            val videoUri = recordedVideoUri
            if (videoUri == null) {
                toast("먼저 🎬 동영상 모드에서 HUD 영상 녹화를 해 주세요")
                return
            }
            val caption = buildCaption(channel)
            copyToClipboard("5G SA SNAP 캡션", caption)
            launchChannelShare(channel, videoUri, caption, "video/mp4")
            toast("태그 포함 캡션을 복사했어요 · ${channel.label}에서 붙여넣기 하세요")
            return
        }
        val bitmap = buildOutputBitmap() ?: return
        val caption = buildCaption(channel)
        copyToClipboard("5G SA SNAP 캡션", caption)
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { writeShareFile(bitmap) }
                launchChannelShare(channel, uri, caption, "image/jpeg")
                toast("태그 포함 캡션을 복사했어요 · ${channel.label}에서 붙여넣기 하세요")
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
            cameraReady = false
            previewHint.text = "카메라 권한이 없어 갤러리로만 사진을 고를 수 있습니다"
            previewHint.visibility = View.VISIBLE
            return
        }
        if (cameraStarting) return
        cameraStarting = true
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            cameraStarting = false
            if (isFinishing || isDestroyed) return@addListener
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

    /**
     * v0.8.1: 라이브 카메라(Preview + ImageCapture)를 새로 바인딩합니다.
     * '🔄 다시 찍기'나 HudVideoActivity·LiveGaugeActivity·SNS 공유를 다녀온 뒤에도
     * 미리보기가 검게 멈추지 않도록 항상 이 함수로 다시 잡습니다.
     */
    private fun rebindCamera(showHintOnError: Boolean = true) {
        if (!hasCameraPermission()) {
            cameraReady = false
            previewHint.text = "카메라 권한이 없어 갤러리로만 사진을 고를 수 있습니다"
            previewHint.visibility = View.VISIBLE
            return
        }
        val provider = cameraProvider
        if (provider == null) {
            startCamera()
            return
        }
        try {
            bindCameraUseCases(provider)
        } catch (t: Throwable) {
            cameraReady = false
            imageCapture = null
            previewUseCase = null
            cameraProvider = null
            if (showHintOnError) toast("카메라를 다시 시작하지 못했습니다: ${t.message ?: "알 수 없는 오류"}")
            // 다음 시도에서 ProcessCameraProvider를 새로 받아 다시 잡을 수 있게 합니다.
            startCamera()
        }
    }

    /** Binds Preview + ImageCapture — 사진 모드 카메라 (v0.8.0: 동영상은 [HudVideoActivity]가 담당) */
    private fun bindCameraUseCases(provider: ProcessCameraProvider) {
        // 이 화면이 바인딩한 UseCase만 해제합니다(unbindAll은 다른 화면의 바인딩까지 끊을 수 있음).
        unbindOwnUseCases(provider)
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(cameraPreview.surfaceProvider)
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        previewUseCase = preview
        imageCapture = capture
        cameraReady = true
        cameraPreview.visibility = View.VISIBLE
        if (photoBitmap == null) previewHint.visibility = View.GONE
    }

    private fun unbindOwnUseCases(provider: ProcessCameraProvider) {
        val cases = listOfNotNull(previewUseCase, imageCapture)
        if (cases.isNotEmpty()) runCatching { provider.unbind(*cases.toTypedArray()) }
        previewUseCase = null
        imageCapture = null
        cameraReady = false
    }

    /** v0.8.1: HudVideoActivity·LiveGaugeActivity에 카메라를 넘기기 전에 이 화면 바인딩을 풀어 둡니다. */
    private fun releaseCamera() {
        val provider = cameraProvider ?: return
        unbindOwnUseCases(provider)
    }

    private fun switchCaptureMode(mode: CaptureMode) {
        captureMode = mode
        photoBitmap = null
        photoPreview.setImageDrawable(null)
        photoPreview.visibility = View.GONE
        cameraPreview.visibility = View.VISIBLE
        updateCaptureModeUi()
        if (hasCameraPermission()) {
            rebindCamera(showHintOnError = true)
        }
    }

    private fun updateCaptureModeUi() {
        val isVideo = captureMode == CaptureMode.VIDEO
        // v0.8.0: 동영상 모드에서도 HUD가 미리보기에 보이고 그대로 영상에 입혀집니다.
        hudOverlay.visibility = View.VISIBLE
        btnCapture.text = if (isVideo) "🎬  HUD 영상 녹화" else "📷  촬영"
        btnCapture.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent))
        btnCapture.setTextColor(0xFF0B0D10.toInt())
        btnGallery.visibility = if (isVideo) View.GONE else View.VISIBLE
        textVideoModeHint.visibility = if (isVideo) View.VISIBLE else View.GONE
        btnSave.visibility = if (isVideo) View.GONE else View.VISIBLE
        btnShare.text = if (isVideo) "동영상 공유하기" else "공유하기"
        updateRetakeUi()
    }

    /** v0.8.1: 촬영·녹화 결과가 있으면 '🔄 다시 찍기' 버튼을 보여 주고 안내 문구를 맞춥니다. */
    private fun updateRetakeUi() {
        val resultPhoto = photoBitmap != null
        val resultVideo = captureMode == CaptureMode.VIDEO && recordedVideoUri != null
        val show = resultPhoto || resultVideo
        btnRetake.visibility = if (show) View.VISIBLE else View.GONE
        if (captureMode == CaptureMode.VIDEO) {
            btnRetake.text = "🔄  다시 찍기 · 다시 녹화"
            saveHint.text = if (resultVideo) {
                "💡 '🔄 다시 찍기'를 누른 뒤 '🎬 HUD 영상 녹화'로 바로 다시 녹화할 수 있어요."
            } else {
                "💡 동영상 모드는 HUD가 입혀진 9:16 영상으로 갤러리(Movies/5G-SA-SNAP)에 저장돼요."
            }
        } else {
            btnRetake.text = "🔄  다시 찍기"
            saveHint.text = if (resultPhoto) {
                "💡 '🔄 다시 찍기'로 재촬영하거나 '💾 갤러리에 저장'. 방문 기록은 '➕ +1 방문' 버튼이나 🗺 스팟 맵에서 남겨요."
            } else {
                "💡 촬영·선택한 사진은 '갤러리에 저장'을 누르면 앨범(Pictures/5G-SA-SNAP)에 저장돼요."
            }
        }
    }

    // ------------------------------------------------------------ capture (photo) / record (video)

    private fun onCaptureClicked() {
        if (captureMode == CaptureMode.PHOTO) {
            capturePhoto()
            return
        }
        startHudVideo()
    }

    /**
     * v0.8.0: 동영상 모드 — HUD가 입혀진 9:16 영상을 [HudVideoActivity]에서 녹화합니다.
     * 카운트다운 → 화면 녹화 동의 → 녹화(카메라 + 스토리 HUD) → 화면 탭으로 종료·저장.
     */
    private fun startHudVideo() {
        if (captureMode != CaptureMode.VIDEO) return
        val data = currentData()
        val intent = Intent(this, HudVideoActivity::class.java).apply {
            putExtra(HudVideoActivity.EXTRA_LOCATION, editLocation.text.toString().trim())
            putExtra(HudVideoActivity.EXTRA_DOWNLOAD, data.download)
            putExtra(HudVideoActivity.EXTRA_UPLOAD, data.upload)
            putExtra(HudVideoActivity.EXTRA_LATENCY, data.latency)
            putExtra(HudVideoActivity.EXTRA_JITTER, data.jitter)
            putExtra(HudVideoActivity.EXTRA_TAGLINE, data.tagline)
            putExtra(
                HudVideoActivity.EXTRA_STABILITY,
                if (data.stability == StabilityLevel.UNKNOWN) "" else data.stability.label
            )
        }
        // v0.8.1: HUD 영상 화면이 카메라를 깨끗하게 잡도록 이 화면 바인딩을 먼저 풀어 둡니다.
        releaseCamera()
        hudVideoLauncher.launch(intent)
    }

    private fun capturePhoto() {
        val capture = imageCapture
        if (capture == null || !cameraReady) {
            // v0.8.1: 카메라가 풀린 상태면 바로 다시 잡아 재촬영이 막히지 않게 합니다.
            rebindCamera(showHintOnError = false)
            toast("카메라를 다시 준비하고 있어요. 잠시 후 다시 눌러 주세요")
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
                            toast("촬영 완료! '🔄 다시 찍기'로 재촬영하거나 '갤러리에 저장'을 누르세요")
                        } else {
                            toast("사진을 불러오지 못했습니다")
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    btnCapture.isEnabled = true
                    toast("촬영 실패: ${exception.message ?: "오류"} — 카메라를 다시 준비했어요")
                    // v0.8.1: 실패 후 카메라가 닫힌 상태로 남지 않게 다시 바인딩합니다.
                    rebindCamera(showHintOnError = false)
                }
            }
        )
    }

    private fun showPhoto(bitmap: Bitmap) {
        photoBitmap = bitmap
        photoPreview.setImageBitmap(bitmap)
        photoPreview.visibility = View.VISIBLE
        // v0.8.1: cameraPreview를 INVISIBLE로 숨기지 않습니다. PreviewView(SurfaceView)의 표면이
        // 사라지면 '다시 찍기'로 돌아와도 미리보기가 검게 멈추는 원인이 됐습니다. photoPreview가 위에 덮습니다.
        previewHint.visibility = View.GONE
        updateRetakeUi()
        updateHud()
    }

    /** v0.8.1: 결과 화면(사진 미리보기·녹화 영상)에서 라이브 카메라로 즉시 복귀해 몇 번이고 다시 찍을 수 있게 합니다. */
    private fun backToLiveCamera() {
        photoBitmap = null
        photoPreview.setImageDrawable(null)
        photoPreview.visibility = View.GONE
        if (captureMode == CaptureMode.VIDEO) recordedVideoUri = null
        cameraPreview.visibility = View.VISIBLE
        previewHint.visibility = View.GONE
        // 카메라를 항상 새로 바인딩해(재촬영을 여러 번 해도) 미리보기가 바로 살아나게 합니다.
        rebindCamera(showHintOnError = false)
        timestamp = nowStamp()
        textTimestamp.text = "촬영 시각  ·  $timestamp"
        updateRetakeUi()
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
                val ul = String.format(Locale.US, "%.1f", result.uploadMbps)
                val lat = String.format(Locale.US, "%.0f", result.latencyMs)
                val jit = String.format(Locale.US, "%.0f", result.jitterMs)
                editDownload.setText(dl)
                if (result.uploadMbps > 0.0) editUpload.setText(ul)
                editLatency.setText(lat)
                editJitter.setText(jit)
                measureProgress.progress = 100
                measureStatus.text = if (result.uploadMbps > 0.0) {
                    "완료 · DL ${dl} · UL ${ul} Mbps / ${lat} ms / 지터 ${jit} ms"
                } else {
                    "완료 · DL ${dl} Mbps / ${lat} ms / 지터 ${jit} ms · 업로드 미측정"
                }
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

    private fun fetchLocation(silent: Boolean, autoFillTag: Boolean = true) {
        if (!LocationHelper.hasPermission(this)) return
        locationJob?.cancel()
        btnLocate.isEnabled = false
        btnLocate.text = "찾는 중…"
        locationJob = lifecycleScope.launch {
            try {
                val place = LocationHelper.currentPlace(this@MainActivity)
                if (place != null) {
                    lastFix = place
                    updateSpotSummary()
                    if (::spotMapController.isInitialized) spotMapController.onFixUpdated(place.latitude, place.longitude)
                    if (autoFillTag) {
                        // v0.9.0: 공식 20곳 + 인기 15곳 + 내 장소 중 가장 가까운 '장소 태그' 후보
                        val match = nearestPlace(place.latitude, place.longitude)
                        if (match != null) {
                            // GPS 자동 매칭 — 1.5km 안에 가까운 곳이 있으면 제안/자동 적용 (태그만, 방문 기록은 안 바꿈)
                            if (silent) {
                                if (editLocation.text.isNullOrBlank()) {
                                    editLocation.setText(match.first.name)
                                    updateSpotSummary()
                                    updateHud()
                                }
                            } else {
                                showNearbySpotDialog(place, match)
                            }
                        } else {
                            editLocation.setText(place.address)
                            updateSpotSummary()
                            updateHud()
                            if (!silent) toast("현재 위치를 입력했습니다")
                        }
                    }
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

    /** v0.9.0: 현재 위치 1.5km 안에 공식·인기·내 장소가 있으면 '장소 태그' 설정만 제안합니다. 방문 기록은 체크리스트·지도·+1 방문 버튼에서 따로 남겨요. */
    private fun showNearbySpotDialog(place: LocationHelper.Place, match: Pair<PlaceItem, Double>) {
        val (item, dist) = match
        val distText = Spots.formatDistance(dist)
        val kind = when (item.kind) {
            PlaceKind.OFFICIAL -> "지정 스팟"
            PlaceKind.POPULAR -> "인기 장소"
            PlaceKind.CUSTOM -> "내 장소"
        }
        val rec = spotStore.getRecord(item.name)
        val recordLine = if (rec != null && rec.count > 0) {
            "\n(방문 기록 ${rec.count}회 · ${SpotStore.formatVisitShort(rec)})"
        } else ""
        MaterialAlertDialogBuilder(this)
            .setTitle("📍 ${kind} 근처예요")
            .setMessage(
                "현재 위치가 ${kind} '${item.name}'에서 약 ${distText} 떨어져 있어요.$recordLine\n\n" +
                    "• 장소 태그로 설정 → HUD에 '${item.name}' 표시 (방문 기록은 그대로)\n" +
                    "• 주소 그대로 → GPS 주소 '${place.address}' 표시\n\n" +
                    "방문 기록은 '✅ 공식 20곳 방문 기록' 목록이나 '➕ +1 방문' 버튼, 🗺 스팟 맵에서 남겨요."
            )
            .setPositiveButton("장소 태그로 설정") { _, _ ->
                applyLocationTag(item.name)
            }
            .setNegativeButton("주소 그대로") { _, _ ->
                editLocation.setText(place.address)
                updateSpotSummary()
                updateHud()
            }
            .show()
    }

    // ------------------------------------------------------------ HUD data

    private fun updateHud() {
        val data = currentData()
        hudOverlay.data = data
        // v0.8.0: 자동 안정성 라벨 — 측정 전(UNKNOWN)에는 숨겨서 화면을 깔끔하게 유지
        val st = data.stability
        if (st == StabilityLevel.UNKNOWN) {
            textStability.visibility = View.GONE
        } else {
            textStability.text = "🛰 ${st.label}"
            textStability.setTextColor(st.color)
            textStability.visibility = View.VISIBLE
        }
    }

    private fun currentData(): HudData = HudData(
        badge = network.badge,
        stability = StabilityLevel.from(parseNum(editLatency.text.toString()), parseNum(editJitter.text.toString())),
        style = hudStyle,
        tagline = editTagline.text.toString().ifBlank { DEFAULT_TAGLINE },
        download = cleanValue(editDownload.text.toString()),
        upload = cleanValue(editUpload.text.toString()),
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
                toast("먼저 🎬 동영상 모드에서 HUD 영상 녹화를 해 주세요")
                return
            }
            val text = buildCaption()
            // v0.8.1: 외부 앱이 EXTRA_TEXT를 무시해도 태그가 들어가도록 캡션을 클립보드에 먼저 복사합니다.
            copyToClipboard("5G SA SNAP 캡션", text)
            toast("태그 포함 캡션을 복사했어요 · 공유 화면에서 붙여넣기 하세요")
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
        val text = buildCaption()
        // v0.8.1: 공유하기(범용)에도 멘션·필수 해시태그가 붙은 캡션을 클립보드에 자동으로 복사합니다.
        copyToClipboard("5G SA SNAP 캡션", text)
        toast("태그 포함 캡션을 복사했어요 · 공유 화면에서 붙여넣기 하세요")
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { writeShareFile(bitmap) }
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
        val st = StabilityLevel.from(parseNum(editLatency.text.toString()), parseNum(editJitter.text.toString()))
        val intent = Intent(this, LiveGaugeActivity::class.java).apply {
            putExtra(LiveGaugeActivity.EXTRA_LOCATION, editLocation.text.toString().trim())
            putExtra(LiveGaugeActivity.EXTRA_STABILITY, if (st == StabilityLevel.UNKNOWN) "" else st.label)
        }
        // v0.8.1: 라이브 속도캠이 카메라를 잡을 수 있게 이 화면 바인딩을 풀고, 돌아오면 onResume에서 다시 바인딩합니다.
        releaseCamera()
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
        if (data.hasExtra(LiveGaugeActivity.EXTRA_RESULT_UPLOAD)) {
            val ul = data.getDoubleExtra(LiveGaugeActivity.EXTRA_RESULT_UPLOAD, 0.0)
            if (ul > 0.0) {
                val text = String.format(Locale.US, "%.1f", ul)
                editUpload.setText(text)
                parts.add("UL ${text} Mbps")
            }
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
