package com.kr5gsa.snap

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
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
import kotlin.math.abs

/**
 * Reels / Shorts 용 라이브 속도캠(실시간 게이지) 모드 (v0.5.0, v0.7.0 개편).
 *
 * A dark, full-screen "studio" gauge designed to be screen-recorded for 30 s+:
 *  - huge animated Mbps readout (3-second sliding-window throughput, refreshed every 250 ms)
 *  - latency / jitter, 5G SA / NSA badge, congestion level, location and live timestamp
 *  - real-time scrolling speed graph ([SpeedGraphView])
 *  - 측정 시작 / 중지 button at the bottom
 *
 * v0.6.0: 전체 화면 `PreviewView`로 후면 카메라 라이브 배경을 깔고(권한 없으면 어두운 배경 폴백),
 * 위·아래 투명 그라데이션 스크림으로 가운데 현장 장면은 열어 두면서 뱃지·Mbps·하단 파형이 또렷하게
 * 보이도록 했습니다. `SpeedGraphView`는 하단 80dp의 컴팩트한 이퀄라이저형 라이브 파형으로 바꾸고
 * LATENCY / JITTER / ELAPSED는 반투명 글래스 알약 하나로 묶었습니다.
 *
 * v0.5.0: `▶ 측정 시작`을 누르면 MediaProjection 동의를 받은 뒤 [ScreenRecordService]가 화면을 자동 녹화하고
 * `● REC 00:00` 타이머를 표시합니다(30초 달성 시 `30초+ 달성` 강조). `■ 측정 중지` 또는 onStop 시 녹화를
 * 종료해 갤러리(Movies/5G-SA-SNAP)에 MP4로 저장합니다.
 *
 * v0.7.0: 프로급 5G 텔레메트리 카메라 감성으로 정리 — 화면에 박혀 있던 해시태그 워터마크
 * (`#KT5G네트워크슬라이싱 #KT5G #KTSA`)와 하단 안내 문구를 걷어내 녹화 영상에 측정값만 깔끔하게 남습니다.
 * 해시태그는 공유할 때 [MainActivity]가 캡션과 함께 클립보드로 복사해 줍니다.
 *
 * v0.5.1: 화면에 들어오는 순간 완전 몰입형 전체 화면을 다시 적용하고 측정을 자동 시작합니다
 * (MediaProjection 동의 창 → 동의하면 녹화+측정, 취소하면 녹화 없이 측정만). 중지 후에는 `▶ 다시 시작`으로
 * 언제든 재개할 수 있고, 화면을 닫으면 측정한 피크 Mbps·지연·지터를 [MainActivity]로 돌려줍니다.
 */
class LiveGaugeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LOCATION = "extra_location"

        /** v0.8.0: 수동 혼잡도 대신 자동 판정한 안정성 라벨 (예: 초저지연 안정) */
        const val EXTRA_STABILITY = "extra_stability"

        /** v0.5.1: 종료 시 MainActivity로 돌려주는 측정 결과 키 */
        const val EXTRA_RESULT_DOWNLOAD = "extra_result_download_mbps"
        const val EXTRA_RESULT_LATENCY = "extra_result_latency_ms"
        const val EXTRA_RESULT_JITTER = "extra_result_jitter_ms"

        /** v0.8.0: 업로드 속도(한 번 측정) */
        const val EXTRA_RESULT_UPLOAD = "extra_result_upload_mbps"

        private const val PING_INTERVAL_MS = 3_000L
        private const val STOP_COLOR = 0xFFFF5A3C.toInt()
        private const val REC_COLOR = 0xFFFF5A3C.toInt()
        private const val INK = 0xFF0B0D10.toInt()
        private const val REC_GOAL_SEC = 30
    }

    private lateinit var cameraPreview: PreviewView
    private lateinit var tvLive: TextView
    private lateinit var tvGaugeBadge: TextView
    private lateinit var tvRec: TextView
    private lateinit var tvMbps: TextView
    private lateinit var tvPeak: TextView
    private lateinit var speedGraph: SpeedGraphView
    private lateinit var tvLatency: TextView
    private lateinit var tvJitter: TextView
    private lateinit var tvUpload: TextView
    private lateinit var tvElapsed: TextView
    private lateinit var tvLocation: TextView
    private lateinit var tvCongestion: TextView
    private lateinit var tvClock: TextView
    private lateinit var btnStartStop: MaterialButton

    private var running = false
    private var recordingActive = false
    private var recStartedElapsedMs = 0L
    private var downloadJob: Job? = null
    private var pingJob: Job? = null
    private var uploadJob: Job? = null
    private var clockJob: Job? = null
    private var valueAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var previewUseCase: Preview? = null
    private var shouldAutoStart = false

    private var displayedMbps = 0f
    private var peakMbps = 0f
    private var elapsedSec = 0.0
    private val recentRtts = ArrayList<Double>()
    private val recentJitters = ArrayList<Double>()
    private var prevRtt: Double? = null

    // v0.5.1: 이 화면 세션에서 측정한 결과값 (종료 시 MainActivity로 반환)
    private var resultPeakMbps = 0f
    private var resultLatencyMs: Double? = null
    private var resultJitterMs: Double? = null
    private var resultUploadMbps: Double? = null
    private var autoStartTriggered = false

    // ------------------------------------------------------------ launchers

    /** 화면 녹화(MediaProjection) 사용자 동의 결과 */
    private val mediaProjectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                startGaugeWithRecording(result.resultCode, data)
            } else {
                toast("화면 녹화 권한이 없어 측정만 진행합니다")
                startGaugeInternal(record = false)
            }
        }

    /** v0.6.0: 카메라 권한 요청 결과 — 허용되면 라이브 카메라 배경을 켜고, 거절되면 어두운 배경으로 폴백 */
    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCameraPreview()
            } else {
                cameraPreview.visibility = View.GONE
                toast("카메라 권한이 없어 어두운 배경으로 진행합니다")
            }
            if (shouldAutoStart) window.decorView.post { autoStartGauge() }
        }

    /** API 26~28에서만 필요한 WRITE_EXTERNAL_STORAGE 권한 */
    private val legacyStoragePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                requestScreenCapture()
            } else {
                toast("저장 권한이 없어 화면 녹화 없이 측정만 진행합니다")
                startGaugeInternal(record = false)
            }
        }

    // ------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_live_gauge)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersive()
        bindViews()
        applySystemBarInsets()

        showLocation(intent.getStringExtra(EXTRA_LOCATION).orEmpty().trim())
        showStability(intent.getStringExtra(EXTRA_STABILITY).orEmpty().trim())
        tvMbps.text = "0"
        tvPeak.text = "PEAK 0 Mbps"
        tvRec.visibility = View.GONE

        btnStartStop.setOnClickListener { toggleGauge() }
        findViewById<View>(R.id.btnGaugeClose).setOnClickListener { finish() }
        startClock()

        // v0.5.1: 화면에 들어오자마자 측정을 자동 시작합니다(화면 녹화 동의 → 동의하면 녹화+측정,
        // 취소하면 녹화 없이 측정만 진행). 화면 회전 등으로 재생성된 경우에는 다시 묻지 않습니다.
        // v0.6.0: 카메라 권한이 없으면 먼저 요청하고, 결과 콜백에서 이어서 자동 시작합니다.
        shouldAutoStart = savedInstanceState == null
        if (hasCameraPermission()) {
            startCameraPreview()
            if (shouldAutoStart) window.decorView.post { autoStartGauge() }
        } else if (shouldAutoStart) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            cameraPreview.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersive()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    override fun finish() {
        applyResultToCaller()
        super.finish()
    }

    override fun onStop() {
        super.onStop()
        if (running) stopGauge()
        if (recordingActive) {
            recordingActive = false
            tvRec.visibility = View.GONE
            ScreenRecordService.stop(this)
        }
    }

    override fun onDestroy() {
        running = false
        if (recordingActive) {
            recordingActive = false
            ScreenRecordService.stop(this)
        }
        downloadJob?.cancel()
        pingJob?.cancel()
        uploadJob?.cancel()
        clockJob?.cancel()
        valueAnimator?.cancel()
        pulseAnimator?.cancel()
        // 이 화면이 바인딩한 Preview만 해제합니다(전역 unbindAll은 MainActivity의 카메라까지 지워 버림).
        previewUseCase?.let { cameraProvider?.unbind(it) }
        previewUseCase = null
        cameraProvider = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ camera background

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /**
     * v0.6.0: 실시간 카메라 배경 — 후면 카메라 Preview를 전체 화면 PreviewView에 바인딩합니다.
     * 권한이 없거나 카메라를 시작하지 못하면 어두운 배경(#05070B)으로 자연스럽게 폴백합니다.
     */
    private fun startCameraPreview() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (isDestroyed) return@addListener
            try {
                val provider = future.get()
                cameraProvider = provider
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(cameraPreview.surfaceProvider)
                previewUseCase = preview
                // unbindAll()을 쓰지 않습니다 — 공유 ProcessCameraProvider라서 MainActivity의
                // 촬영 UseCase까지 풀려 버리기 때문입니다. 이 화면 lifecycle에만 새 Preview를 바인딩하면
                // 이 화면이 destroy될 때 ON_DESTROY에서 자동으로 풀리고, 돌아간 MainActivity의 카메라는 그대로 살아납니다.
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                cameraPreview.visibility = View.VISIBLE
            } catch (t: Throwable) {
                previewUseCase = null
                cameraProvider = null
                cameraPreview.visibility = View.GONE
                toast("카메라를 시작하지 못해 어두운 배경으로 진행합니다")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    // ------------------------------------------------------------ setup

    private fun bindViews() {
        cameraPreview = findViewById(R.id.cameraPreview)
        tvLive = findViewById(R.id.tvLive)
        tvGaugeBadge = findViewById(R.id.tvGaugeBadge)
        tvRec = findViewById(R.id.tvRec)
        tvMbps = findViewById(R.id.tvMbps)
        tvPeak = findViewById(R.id.tvPeak)
        speedGraph = findViewById(R.id.speedGraph)
        tvLatency = findViewById(R.id.tvLatency)
        tvJitter = findViewById(R.id.tvJitter)
        tvUpload = findViewById(R.id.tvUpload)
        tvElapsed = findViewById(R.id.tvElapsed)
        tvLocation = findViewById(R.id.tvLocation)
        tvCongestion = findViewById(R.id.tvCongestion)
        tvClock = findViewById(R.id.tvClock)
        btnStartStop = findViewById(R.id.btnGaugeStartStop)
    }

    private fun applyImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    /** v0.5.1: 화면 진입 직후 한 번만 자동으로 측정(+화면 녹화 동의) 흐름을 시작합니다. */
    private fun autoStartGauge() {
        if (autoStartTriggered || running || isFinishing || isDestroyed) return
        autoStartTriggered = true
        startGaugeFlow()
    }

    /** v0.5.1: 측정한 값(피크 다운로드 Mbps · 최신 지연 · 지터)을 MainActivity로 돌려줍니다. */
    private fun applyResultToCaller() {
        if (resultPeakMbps <= 0f && resultLatencyMs == null && resultJitterMs == null && resultUploadMbps == null) return
        val data = Intent().apply {
            if (resultPeakMbps > 0f) putExtra(EXTRA_RESULT_DOWNLOAD, resultPeakMbps.toDouble())
            resultLatencyMs?.let { putExtra(EXTRA_RESULT_LATENCY, it) }
            resultJitterMs?.let { putExtra(EXTRA_RESULT_JITTER, it) }
            resultUploadMbps?.let { putExtra(EXTRA_RESULT_UPLOAD, it) }
        }
        setResult(RESULT_OK, data)
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.gaugeContent)
        val l = root.paddingLeft
        val t = root.paddingTop
        val r = root.paddingRight
        val b = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sb = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(l + sb.left, t + sb.top, r + sb.right, b + sb.bottom)
            insets
        }
    }

    private fun showLocation(location: String) {
        if (location.isNotBlank()) {
            tvLocation.text = "📍 $location"
            return
        }
        if (!LocationHelper.hasPermission(this)) {
            tvLocation.text = "📍 위치 미확인"
            return
        }
        tvLocation.text = "📍 현재 위치 확인 중…"
        lifecycleScope.launch {
            val place = try {
                withContext(Dispatchers.IO) { LocationHelper.currentPlace(this@LiveGaugeActivity) }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                null
            }
            tvLocation.text = if (place != null) "📍 ${place.address}" else "📍 위치 미확인"
        }
    }

    /** v0.8.0: 수동 선택 대신 지연·지터로 자동 판정한 안정성 라벨을 표시합니다. */
    private fun showStability(label: String) {
        if (label.isBlank()) {
            tvCongestion.visibility = View.GONE
            return
        }
        val level = StabilityLevel.byLabel(label)
        if (level == StabilityLevel.UNKNOWN) {
            tvCongestion.visibility = View.GONE
            return
        }
        tvCongestion.text = "🛰 $label"
        tvCongestion.setTextColor(level.color)
        tvCongestion.visibility = View.VISIBLE
    }

    private fun startClock() {
        clockJob = lifecycleScope.launch {
            val clockFormat = SimpleDateFormat("yyyy.MM.dd (E) HH:mm:ss", Locale.KOREA)
            while (isActive) {
                tvClock.text = clockFormat.format(Date())
                val net = NetworkMonitor.snapshot(this@LiveGaugeActivity)
                tvGaugeBadge.text = net.badge
                tvGaugeBadge.setTextColor(
                    ContextCompat.getColor(this@LiveGaugeActivity, if (net.is5g) R.color.accent else R.color.muted)
                )
                tvElapsed.text = formatElapsed(elapsedSec)
                updateRecTimer()
                delay(500L)
            }
        }
    }

    private fun updateRecTimer() {
        if (!recordingActive) return
        val sec = ((SystemClock.elapsedRealtime() - recStartedElapsedMs) / 1000L)
            .toInt().coerceAtLeast(0)
        val mmss = formatElapsed(sec.toDouble())
        if (sec >= REC_GOAL_SEC) {
            tvRec.text = "● REC $mmss · 30초+ 달성"
            tvRec.setTextColor(ContextCompat.getColor(this, R.color.accent))
        } else {
            tvRec.text = "● REC $mmss"
            tvRec.setTextColor(REC_COLOR)
        }
    }

    // ------------------------------------------------------------ gauge start / stop

    private fun toggleGauge() {
        if (running) stopGauge() else startGaugeFlow()
    }

    /**
     * 측정 시작 → (API 26~28 저장 권한) → 화면 녹화 동의(createScreenCaptureIntent) →
     * ScreenRecordService 시작 + 게이지 시작. 동의를 취소하면 녹화 없이 측정만 진행합니다.
     */
    private fun startGaugeFlow() {
        if (running) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        requestScreenCapture()
    }

    private fun requestScreenCapture() {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            // Android 14+: 화면 녹화 세션마다 사용자 동의(createScreenCaptureIntent)가 필요합니다.
            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
        } catch (t: Throwable) {
            toast("화면 녹화를 시작할 수 없어 측정만 진행합니다")
            startGaugeInternal(record = false)
        }
    }

    private fun startGaugeWithRecording(resultCode: Int, data: Intent) {
        try {
            val serviceIntent = Intent(this, ScreenRecordService::class.java).apply {
                action = ScreenRecordService.ACTION_START
                putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            recordingActive = true
            recStartedElapsedMs = SystemClock.elapsedRealtime()
            tvRec.visibility = View.VISIBLE
            tvRec.text = "● REC 00:00"
            tvRec.setTextColor(REC_COLOR)
        } catch (t: Throwable) {
            recordingActive = false
            tvRec.visibility = View.GONE
            toast("화면 녹화를 시작하지 못해 측정만 진행합니다")
        }
        startGaugeInternal(record = true)
    }

    private fun startGaugeInternal(record: Boolean) {
        if (running) return
        running = true
        if (!record) {
            recordingActive = false
            tvRec.visibility = View.GONE
        }
        displayedMbps = 0f
        peakMbps = 0f
        elapsedSec = 0.0
        recentRtts.clear()
        recentJitters.clear()
        prevRtt = null
        speedGraph.reset()
        tvMbps.text = "0"
        tvPeak.text = "PEAK 0 Mbps"
        tvLatency.text = "… ms"
        tvJitter.text = "… ms"
        tvUpload.text = "… Mbps"
        resultUploadMbps = null
        tvElapsed.text = "00:00"
        btnStartStop.text = "■  측정 중지"
        btnStartStop.backgroundTintList = ColorStateList.valueOf(STOP_COLOR)
        btnStartStop.setTextColor(INK)
        startPulse()

        downloadJob = lifecycleScope.launch {
            try {
                SpeedTester.liveDownload { sample ->
                    if (!running) return@liveDownload
                    elapsedSec = sample.elapsedSec
                    if (sample.mbps > peakMbps) peakMbps = sample.mbps.toFloat()
                    if (peakMbps > resultPeakMbps) resultPeakMbps = peakMbps
                    speedGraph.addSample(sample.mbps.toFloat())
                    animateValue(sample.mbps)
                    tvPeak.text = String.format(Locale.US, "PEAK %.0f Mbps", peakMbps)
                    tvElapsed.text = formatElapsed(sample.elapsedSec)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Toast.makeText(
                    this@LiveGaugeActivity,
                    "실시간 측정 실패: ${t.message ?: "네트워크 오류"}",
                    Toast.LENGTH_LONG
                ).show()
                stopGauge()
            }
        }

        pingJob = lifecycleScope.launch {
            try {
                val first = SpeedTester.prepareLivePing()
                if (first != null) onRtt(first)
                while (isActive && running) {
                    delay(PING_INTERVAL_MS)
                    val rtt = SpeedTester.livePing()
                    if (rtt != null) onRtt(rtt)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // 지연시간 샘플을 못 받아도 속도 게이지는 계속 진행
            }
        }

        // v0.8.0: 업로드 속도는 시작 직후 짧게(약 2.2초) 한 번만 측정해 표시합니다(게이지 속도에 영향 최소화).
        uploadJob = lifecycleScope.launch {
            try {
                val mbps = SpeedTester.measureUploadOnce()
                if (mbps != null && mbps > 0.0) {
                    resultUploadMbps = mbps
                    tvUpload.text = formatUpload(mbps)
                } else {
                    tvUpload.text = "N/A"
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                tvUpload.text = "N/A"
            }
        }
    }

    private fun stopGauge() {
        if (!running) return
        running = false
        downloadJob?.cancel()
        pingJob?.cancel()
        uploadJob?.cancel()
        downloadJob = null
        pingJob = null
        uploadJob = null
        valueAnimator?.cancel()
        valueAnimator = null
        stopPulse()
        if (recordingActive) {
            recordingActive = false
            tvRec.visibility = View.GONE
            ScreenRecordService.stop(this)
        }
        btnStartStop.text = "▶  다시 시작"
        btnStartStop.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent))
        btnStartStop.setTextColor(INK)
    }

    // ------------------------------------------------------------ live updates

    private fun animateValue(targetMbps: Double) {
        valueAnimator?.cancel()
        val target = targetMbps.coerceAtLeast(0.0).toFloat()
        val anim = ValueAnimator.ofFloat(displayedMbps, target)
        anim.duration = 220L
        anim.addUpdateListener { a ->
            val v = a.animatedValue as Float
            displayedMbps = v
            tvMbps.text = formatMbps(v)
        }
        anim.start()
        valueAnimator = anim
    }

    private fun onRtt(rttMs: Double) {
        recentRtts.add(rttMs)
        while (recentRtts.size > 5) recentRtts.removeAt(0)
        val prev = prevRtt
        if (prev != null) {
            recentJitters.add(abs(rttMs - prev))
            while (recentJitters.size > 5) recentJitters.removeAt(0)
        }
        prevRtt = rttMs
        val sorted = recentRtts.sorted()
        val median = sorted[sorted.size / 2]
        tvLatency.text = formatMs(median)
        resultLatencyMs = median
        if (recentJitters.isNotEmpty()) {
            val jitter = recentJitters.average()
            tvJitter.text = formatMs(jitter)
            resultJitterMs = jitter
        }
    }

    private fun startPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(1f, 0.25f).apply {
            duration = 650L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { tvLive.alpha = it.animatedValue as Float }
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        tvLive.alpha = 1f
    }

    private fun formatMbps(v: Float): String =
        if (v >= 100f) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)

    private fun formatUpload(v: Double): String =
        if (v >= 100.0) String.format(Locale.US, "%.0f Mbps", v) else String.format(Locale.US, "%.1f Mbps", v)

    private fun formatMs(v: Double): String =
        if (v >= 100.0) String.format(Locale.US, "%.0f ms", v) else String.format(Locale.US, "%.1f ms", v)

    private fun formatElapsed(sec: Double): String {
        val total = sec.toInt().coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
