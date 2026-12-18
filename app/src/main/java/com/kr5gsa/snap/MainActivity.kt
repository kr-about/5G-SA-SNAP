package com.kr5gsa.snap

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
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
        private const val PREFS_NAME = "sa_snap_prefs"
        private const val KEY_GUIDE_SEEN = "usage_guide_seen_v1"
        private const val KEY_HASHTAGS = "mission_hashtags"
        private const val KEY_MENTION = "mission_mention"
        private const val DEFAULT_HASHTAGS = "#KT5G네트워크슬라이싱 #KT5G #KTSA"
        private const val DEFAULT_MENTION = "@kt.corp"

        /** KT 5G SA 네트워크 슬라이싱 체험단 지정 장소 20곳 (전단지 기준) */
        val MISSION_SPOTS = listOf(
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

        /** 채널별 미션 조건 (KT 체험단 전단지 기준) */
        const val MISSION_GUIDE =
            "체험기간 12/22(화)~2/28(일)  ·  후기 제출 ~1/15(금)\n\n" +
                "• 인스타 — 사진 3장 · 300자+ (또는 릴스 30초+) · @kt.corp 태그\n" +
                "• 블로그 — 직접 찍은 사진 8장 · 1,000자+ (공백 제외)\n" +
                "• 유튜브 — 체험 장면 촬영 · 쇼츠 또는 가로형 영상 30초+\n" +
                "• 공통 — 필수 해시태그 #KT5G네트워크슬라이싱 #KT5G #KTSA · 전체 공개 · 광고 표시"
    }

    /** SNS 바로 공유 대상: 인스타 / 블로그 / 유튜브 */
    enum class ShareChannel(val label: String, val packageName: String, val mission: String) {
        INSTAGRAM("인스타", "com.instagram.android", "사진 3장 · 300자+ (또는 릴스 30초+) · @kt.corp 태그"),
        BLOG("블로그", "com.nhn.android.blog", "직접 찍은 사진 8장 · 1,000자+ (공백 제외)"),
        YOUTUBE("유튜브", "com.google.android.youtube", "체험 장면 촬영 · 쇼츠 또는 가로형 영상 30초+")
    }

    // Views
    private lateinit var previewCard: MaterialCardView
    private lateinit var cameraPreview: PreviewView
    private lateinit var photoPreview: ImageView
    private lateinit var hudOverlay: HudOverlayView
    private lateinit var previewHint: TextView
    private lateinit var btnCapture: MaterialButton
    private lateinit var btnGallery: MaterialButton
    private lateinit var btnBackToCamera: TextView
    private lateinit var networkBadge: TextView
    private lateinit var networkStatus: TextView
    private lateinit var networkDetail: TextView
    private lateinit var btnRefreshNetwork: TextView
    private lateinit var chipGroupSlicing: ChipGroup
    private lateinit var chipGroupStyle: ChipGroup
    private lateinit var slicingDesc: TextView
    private lateinit var editTagline: EditText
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
    private lateinit var slicingExplain: TextView
    private lateinit var editHashtags: EditText
    private lateinit var editMention: EditText
    private lateinit var textSpotSummary: TextView
    private lateinit var btnPickSpot: MaterialButton
    private lateinit var btnShareInsta: MaterialButton
    private lateinit var btnShareBlog: MaterialButton
    private lateinit var btnShareYoutube: MaterialButton
    private lateinit var btnCopyTags: MaterialButton
    private lateinit var btnToggleMission: TextView
    private lateinit var missionPanel: View
    private lateinit var missionText: TextView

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

    private var compareLabel: CompareLabel = CompareLabel.SA_SLICING
    private var missionExpanded = false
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
        loadMissionSettings()

        timestamp = nowStamp()
        textTimestamp.text = "촬영 시각  ·  $timestamp"
        editTagline.setText(compareLabel.tag)
        slicingDesc.text = "${compareLabel.chip}  ·  ${compareLabel.tag}"
        slicingExplain.text = HudRenderer.COMPARE_EXPLANATION

        refreshNetwork()
        updateHud()
        requestRuntimePermissionsIfNeeded()
        window.decorView.postDelayed(timestampTicker, 30_000L)
    }

    override fun onResume() {
        super.onResume()
        refreshNetwork()
    }

    override fun onDestroy() {
        measureJob?.cancel()
        locationJob?.cancel()
        saveJob?.cancel()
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
        btnCapture = findViewById(R.id.btnCapture)
        btnGallery = findViewById(R.id.btnGallery)
        btnBackToCamera = findViewById(R.id.btnBackToCamera)
        networkBadge = findViewById(R.id.networkBadge)
        networkStatus = findViewById(R.id.networkStatus)
        networkDetail = findViewById(R.id.networkDetail)
        btnRefreshNetwork = findViewById(R.id.btnRefreshNetwork)
        chipGroupSlicing = findViewById(R.id.chipGroupSlicing)
        chipGroupStyle = findViewById(R.id.chipGroupStyle)
        slicingDesc = findViewById(R.id.slicingDesc)
        editTagline = findViewById(R.id.editTagline)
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
        slicingExplain = findViewById(R.id.slicingExplain)
        editHashtags = findViewById(R.id.editHashtags)
        editMention = findViewById(R.id.editMention)
        textSpotSummary = findViewById(R.id.textSpotSummary)
        btnPickSpot = findViewById(R.id.btnPickSpot)
        btnShareInsta = findViewById(R.id.btnShareInsta)
        btnShareBlog = findViewById(R.id.btnShareBlog)
        btnShareYoutube = findViewById(R.id.btnShareYoutube)
        btnCopyTags = findViewById(R.id.btnCopyTags)
        btnToggleMission = findViewById(R.id.btnToggleMission)
        missionPanel = findViewById(R.id.missionPanel)
        missionText = findViewById(R.id.missionText)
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
        chipGroupSlicing.setOnCheckedStateChangeListener { _, checkedIds ->
            val id: Int = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            compareLabel = when (id) {
                R.id.chipNsaCompare -> CompareLabel.NSA_COMPARE
                else -> CompareLabel.SA_SLICING
            }
            slicingDesc.text = "${compareLabel.chip}  ·  ${compareLabel.tag}"
            slicingExplain.text = HudRenderer.COMPARE_EXPLANATION
            editTagline.setText(compareLabel.tag)
            updateHud()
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
        btnCapture.setOnClickListener { capturePhoto() }
        btnGallery.setOnClickListener { galleryLauncher.launch("image/*") }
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
        btnToggleMission.setOnClickListener { toggleMission() }

        editTagline.doAfterTextChanged { updateHud() }
        editDownload.doAfterTextChanged { updateHud() }
        editLatency.doAfterTextChanged { updateHud() }
        editJitter.doAfterTextChanged { updateHud() }
        editLocation.doAfterTextChanged {
            updateSpotSummary()
            updateHud()
        }
        editHashtags.doAfterTextChanged { saveMissionSettings() }
        editMention.doAfterTextChanged { saveMissionSettings() }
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
            "1)  측정하기를 눌러 현재 5G 속도·지연시간을 측정해요. (핑 10회 keep-alive + 4개 스트림 8초 다운로드)",
            "2)  촬영·갤러리로 사진을 고르고, HUD 스타일과 '5G SA 슬라이싱 / 일반 5G (NSA) 비교' 라벨을 선택해요.",
            "3)  지정 장소 20곳 중에서 고르거나 현재 위치를 불러와요.",
            "4)  인스타·블로그·유튜브 버튼을 누르면 캡션이 복사되고 해당 앱으로 바로 공유돼요. 저장으로 갤러리에 저장할 수도 있어요."
        ).joinToString("\n\n")
        MaterialAlertDialogBuilder(this)
            .setTitle("한눈에 보는 사용법")
            .setMessage(message)
            .setPositiveButton("확인", null)
            .show()
    }

    // ------------------------------------------------------------ mission settings / SNS share

    private fun loadMissionSettings() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        editHashtags.setText(prefs.getString(KEY_HASHTAGS, DEFAULT_HASHTAGS) ?: DEFAULT_HASHTAGS)
        editMention.setText(prefs.getString(KEY_MENTION, DEFAULT_MENTION) ?: DEFAULT_MENTION)
        missionText.text = MISSION_GUIDE
        updateSpotSummary()
    }

    private fun saveMissionSettings() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putString(KEY_HASHTAGS, editHashtags.text.toString())
            .putString(KEY_MENTION, editMention.text.toString())
            .apply()
    }

    private fun updateSpotSummary() {
        val loc = editLocation.text.toString().trim()
        textSpotSummary.text = if (loc.isEmpty()) "지정 장소  ·  미선택" else "지정 장소  ·  $loc"
    }

    private fun showSpotPicker() {
        val current = editLocation.text.toString().trim()
        val checked = MISSION_SPOTS.indexOf(current)
        MaterialAlertDialogBuilder(this)
            .setTitle("지정 장소 선택 (KT 체험단 20곳)")
            .setSingleChoiceItems(MISSION_SPOTS.toTypedArray(), checked) { dialog, which ->
                editLocation.setText(MISSION_SPOTS[which])
                updateSpotSummary()
                dialog.dismiss()
                toast("지정 장소: ${MISSION_SPOTS[which]}")
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun toggleMission() {
        missionExpanded = !missionExpanded
        missionPanel.visibility = if (missionExpanded) View.VISIBLE else View.GONE
        btnToggleMission.text =
            if (missionExpanded) "▴ 채널별 미션 조건 접기" else "▾ 채널별 미션 조건 보기"
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun buildCaption(includeMention: Boolean): String {
        val loc = editLocation.text.toString().trim().ifBlank { "위치 미확인" }
        val dl = cleanValue(editDownload.text.toString())
        val lat = cleanValue(editLatency.text.toString())
        val jit = cleanValue(editJitter.text.toString())
        val tags = editHashtags.text.toString().trim().ifBlank { DEFAULT_HASHTAGS }
        val mention = editMention.text.toString().trim().ifBlank { DEFAULT_MENTION }
        return buildString {
            appendLine("${compareLabel.chip} · ${compareLabel.tag}")
            appendLine("📍 $loc")
            appendLine("⚡ 다운로드 ${dl} Mbps · 지연 ${lat} ms · 지터 ${jit} ms")
            if (includeMention && mention.isNotEmpty()) appendLine(mention)
            append(tags)
        }.trim()
    }

    private fun copyTags() {
        val tags = editHashtags.text.toString().trim().ifBlank { DEFAULT_HASHTAGS }
        val mention = editMention.text.toString().trim().ifBlank { DEFAULT_MENTION }
        val text = if (mention.isNotEmpty()) "$mention\n$tags" else tags
        copyToClipboard("5G SA SNAP 필수 태그", text)
        toast("필수 태그를 복사했어요")
    }

    private fun shareToChannel(channel: ShareChannel) {
        val bitmap = buildOutputBitmap() ?: return
        val caption = buildCaption(includeMention = channel == ShareChannel.INSTAGRAM)
        copyToClipboard("5G SA SNAP 캡션", caption)
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { writeShareFile(bitmap) }
                launchChannelShare(channel, uri, caption)
                toast("캡션을 복사했어요 · ${channel.label} 앱으로 공유합니다")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                toast("공유를 열 수 없습니다: ${t.message ?: "오류"}")
            }
        }
    }

    private fun launchChannelShare(channel: ShareChannel, uri: Uri, caption: String) {
        val base = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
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
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(cameraPreview.surfaceProvider)
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                imageCapture = capture
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                cameraReady = true
                if (photoBitmap == null) previewHint.visibility = View.GONE
            } catch (t: Throwable) {
                cameraReady = false
                previewHint.text = "카메라를 시작하지 못했습니다: ${t.message ?: "알 수 없는 오류"}"
                previewHint.visibility = View.VISIBLE
            }
        }, ContextCompat.getMainExecutor(this))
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
        label = compareLabel,
        style = hudStyle,
        tagline = editTagline.text.toString().ifBlank { compareLabel.tag },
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
        val bitmap = buildOutputBitmap() ?: return
        btnShare.isEnabled = false
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { writeShareFile(bitmap) }
                val text = buildCaption(includeMention = false)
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

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
