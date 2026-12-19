package com.kr5gsa.snap

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v0.8.0: HUD 영상 모드 — 쇼츠·릴스용 9:16 영상에 5G SA 텔레메트리 HUD를 그대로 입혀 녹화합니다.
 *
 * 전체 화면 카메라([PreviewView]) 위에 [HudOverlayView]의 스토리 HUD(뱃지·안정성·DL/UL/지연/지터·
 * 위치·시각)를 겹쳐 그리고, 기존 [ScreenRecordService](MediaProjection + MediaRecorder)로 화면을
 * 녹화해 갤러리(Movies/5G-SA-SNAP/5G-SA-HUD-*.mp4)에 저장합니다.
 *
 * 흐름: 진입 → 3-2-1 카운트다운 → 화면 녹화 동의 → 녹화 시작(컨트롤·카운트다운 숨김 → 영상에 UI가
 * 찍히지 않음) → 화면을 탭하면 종료·저장 → 저장된 영상 URI를 [MainActivity]로 돌려줍니다.
 */
class HudVideoActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LOCATION = "extra_location"
        const val EXTRA_DOWNLOAD = "extra_download"
        const val EXTRA_UPLOAD = "extra_upload"
        const val EXTRA_LATENCY = "extra_latency"
        const val EXTRA_JITTER = "extra_jitter"
        const val EXTRA_TAGLINE = "extra_tagline"
        const val EXTRA_STABILITY = "extra_stability"
        const val EXTRA_RESULT_VIDEO_URI = "extra_result_video_uri"

        private const val COUNTDOWN_SEC = 3
        private const val NAME_PREFIX = "5G-SA-HUD"
        private const val REC_GOAL_SEC = 30
    }

    private lateinit var root: FrameLayout
    private lateinit var cameraPreview: PreviewView
    private lateinit var hudOverlay: HudOverlayView
    private lateinit var controls: View
    private lateinit var tvCountdown: TextView
    private lateinit var tvHint: TextView

    private var cameraProvider: ProcessCameraProvider? = null
    private var previewUseCase: Preview? = null

    private var recordingActive = false
    private var recStartedMs = 0L
    private var stopping = false
    private var countdownJob: Job? = null
    private var clockJob: Job? = null
    private var clockTick = 0

    private var badge = "5G SA 단독모드"
    private var locationText = ""
    private var tagline = DEFAULT_TAGLINE
    private var download = "0"
    private var upload = "0"
    private var latency = "0"
    private var jitter = "0"
    private var stability: StabilityLevel = StabilityLevel.UNKNOWN

    // ------------------------------------------------------------ launchers

    private val mediaProjectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                startScreenRecording(result.resultCode, data)
            } else {
                toast("화면 녹화 권한이 없어 녹화를 시작할 수 없어요")
                finish()
            }
        }

    private val legacyStoragePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) requestScreenCapture()
            else {
                toast("저장 권한이 없어 녹화를 시작할 수 없어요")
                finish()
            }
        }

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
        }

    // ------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_hud_video)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersive()
        bindViews()
        readExtras()
        hudOverlay.videoMode = true
        updateOverlay()
        root.setOnClickListener { onScreenTapped() }
        startClock()
        if (hasCameraPermission()) startCamera() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        if (savedInstanceState == null) startCountdown()
    }

    override fun onResume() {
        super.onResume()
        applyImmersive()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (recordingActive && !stopping) {
            stopRecordingAndReturn()
            return
        }
        if (!stopping) countdownJob?.cancel()
        super.onBackPressed()
    }

    override fun onStop() {
        super.onStop()
        // 화면이 내려가면(홈 버튼 등) 녹화를 안전하게 마무리해 파일이 깨지지 않게 합니다.
        if (recordingActive && !stopping) {
            stopping = true
            recordingActive = false
            ScreenRecordService.stop(this)
        }
    }

    override fun onDestroy() {
        countdownJob?.cancel()
        clockJob?.cancel()
        previewUseCase?.let { cameraProvider?.unbind(it) }
        previewUseCase = null
        cameraProvider = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ setup

    private fun bindViews() {
        root = findViewById(R.id.hudVideoRoot)
        cameraPreview = findViewById(R.id.cameraPreview)
        hudOverlay = findViewById(R.id.hudOverlay)
        controls = findViewById(R.id.hudVideoControls)
        tvCountdown = findViewById(R.id.tvHudCountdown)
        tvHint = findViewById(R.id.tvHudHint)
    }

    private fun readExtras() {
        locationText = intent.getStringExtra(EXTRA_LOCATION).orEmpty().trim()
        download = intent.getStringExtra(EXTRA_DOWNLOAD).orEmpty().trim().ifBlank { "0" }
        upload = intent.getStringExtra(EXTRA_UPLOAD).orEmpty().trim().ifBlank { "0" }
        latency = intent.getStringExtra(EXTRA_LATENCY).orEmpty().trim().ifBlank { "0" }
        jitter = intent.getStringExtra(EXTRA_JITTER).orEmpty().trim().ifBlank { "0" }
        tagline = intent.getStringExtra(EXTRA_TAGLINE).orEmpty().trim().ifBlank { DEFAULT_TAGLINE }
        stability = StabilityLevel.byLabel(intent.getStringExtra(EXTRA_STABILITY))
        badge = NetworkMonitor.snapshot(this).badge

        if (locationText.isBlank() && LocationHelper.hasPermission(this)) {
            lifecycleScope.launch {
                val place = try {
                    withContext(Dispatchers.IO) { LocationHelper.currentPlace(this@HudVideoActivity) }
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    null
                }
                if (place != null && locationText.isBlank()) {
                    locationText = place.address
                    updateOverlay()
                }
            }
        }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (isDestroyed) return@addListener
            try {
                val provider = future.get()
                cameraProvider = provider
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(cameraPreview.surfaceProvider)
                previewUseCase = preview
                // 이 화면 lifecycle에만 Preview를 바인딩합니다(MainActivity의 카메라는 그대로 유지).
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                cameraPreview.visibility = View.VISIBLE
            } catch (t: Throwable) {
                previewUseCase = null
                cameraProvider = null
                toast("카메라를 시작하지 못했습니다: ${t.message ?: "오류"}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun applyImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun startClock() {
        clockJob = lifecycleScope.launch {
            while (isActive) {
                if (clockTick % 3 == 0) {
                    badge = runCatching { NetworkMonitor.snapshot(this@HudVideoActivity).badge }
                        .getOrDefault(badge)
                }
                clockTick++
                updateOverlay()
                delay(1000L)
            }
        }
    }

    private fun nowStamp(): String =
        SimpleDateFormat("yyyy.MM.dd (E) HH:mm:ss", Locale.KOREA).format(Date())

    private fun updateOverlay() {
        hudOverlay.data = HudData(
            badge = badge,
            stability = stability,
            style = HudStyle.NRC_BOLD,
            tagline = tagline,
            download = download,
            upload = upload,
            latency = latency,
            jitter = jitter,
            location = locationText.ifBlank { "위치 미설정" },
            timestamp = nowStamp(),
            is5g = true
        )
    }

    // ------------------------------------------------------------ countdown -> screen recording

    private fun startCountdown() {
        controls.visibility = View.VISIBLE
        tvCountdown.visibility = View.VISIBLE
        tvHint.text = "HUD가 입혀진 9:16 영상이 갤러리(Movies/5G-SA-SNAP)에 저장돼요\n녹화 중 화면을 탭하면 종료"
        countdownJob = lifecycleScope.launch {
            for (n in COUNTDOWN_SEC downTo 1) {
                tvCountdown.text = n.toString()
                delay(1000L)
            }
            tvCountdown.text = "●"
            tvCountdown.visibility = View.INVISIBLE
            requestScreenCapture()
        }
    }

    private fun requestScreenCapture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
        } catch (t: Throwable) {
            toast("화면 녹화를 시작할 수 없어요: ${t.message ?: "오류"}")
            finish()
        }
    }

    private fun startScreenRecording(resultCode: Int, data: Intent) {
        try {
            val serviceIntent = Intent(this, ScreenRecordService::class.java).apply {
                action = ScreenRecordService.ACTION_START
                putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data)
                putExtra(ScreenRecordService.EXTRA_NAME_PREFIX, NAME_PREFIX)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            recordingActive = true
            recStartedMs = SystemClock.elapsedRealtime()
            // 녹화 시작과 동시에 컨트롤·카운트다운을 숨겨 영상에는 카메라 + HUD만 찍히게 합니다.
            controls.visibility = View.GONE
        } catch (t: Throwable) {
            recordingActive = false
            toast("화면 녹화를 시작하지 못했습니다: ${t.message ?: "오류"}")
            finish()
        }
    }

    private fun onScreenTapped() {
        if (recordingActive && !stopping) stopRecordingAndReturn()
    }

    private fun stopRecordingAndReturn() {
        if (stopping) return
        stopping = true
        recordingActive = false
        val elapsed = ((SystemClock.elapsedRealtime() - recStartedMs) / 1000L).toInt().coerceAtLeast(0)
        ScreenRecordService.lastSavedUri = null
        ScreenRecordService.stop(this)
        lifecycleScope.launch {
            var uri: Uri? = null
            for (i in 0 until 40) {   // 저장(finalize)까지 최대 4초 대기
                delay(100L)
                uri = ScreenRecordService.lastSavedUri
                if (uri != null) break
            }
            if (uri != null) {
                setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT_VIDEO_URI, uri.toString()))
                if (elapsed < REC_GOAL_SEC) {
                    toast("${elapsed}초 HUD 영상이 저장됐어요 · 30초 이상을 권장해요")
                } else {
                    toast("${elapsed}초 HUD 영상이 갤러리에 저장됐어요")
                }
            } else {
                toast("녹화 영상 저장을 확인하지 못했어요. 갤러리(Movies/5G-SA-SNAP)를 확인해 주세요")
            }
            finish()
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
