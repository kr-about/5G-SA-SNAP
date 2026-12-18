package com.kr5gsa.snap

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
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
 * Reels / Shorts 용 실시간 게이지 모드 (v0.4.0).
 *
 * A dark, full-screen "studio" gauge designed to be screen-recorded for 30 s+:
 *  - huge animated Mbps readout (3-second sliding-window throughput, refreshed every 250 ms)
 *  - latency / jitter, 5G SA / NSA badge, current location, live timestamp and KT hashtag watermark
 *  - real-time scrolling speed graph ([SpeedGraphView])
 *  - 측정 시작 / 중지 button at the bottom.
 */
class LiveGaugeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LOCATION = "extra_location"
        const val EXTRA_HASHTAGS = "extra_hashtags"

        private const val PING_INTERVAL_MS = 3_000L
        private const val STOP_COLOR = 0xFFFF5A3C.toInt()
        private const val INK = 0xFF0B0D10.toInt()
    }

    private lateinit var tvLive: TextView
    private lateinit var tvGaugeBadge: TextView
    private lateinit var tvMbps: TextView
    private lateinit var tvPeak: TextView
    private lateinit var speedGraph: SpeedGraphView
    private lateinit var tvLatency: TextView
    private lateinit var tvJitter: TextView
    private lateinit var tvElapsed: TextView
    private lateinit var tvLocation: TextView
    private lateinit var tvClock: TextView
    private lateinit var tvWatermark: TextView
    private lateinit var btnStartStop: MaterialButton

    private var running = false
    private var downloadJob: Job? = null
    private var pingJob: Job? = null
    private var clockJob: Job? = null
    private var valueAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null

    private var displayedMbps = 0f
    private var peakMbps = 0f
    private var elapsedSec = 0.0
    private val recentRtts = ArrayList<Double>()
    private val recentJitters = ArrayList<Double>()
    private var prevRtt: Double? = null

    // ------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_live_gauge)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersive()
        bindViews()
        applySystemBarInsets()

        tvWatermark.text = hashtagsText()
        showLocation(intent.getStringExtra(EXTRA_LOCATION).orEmpty().trim())
        tvMbps.text = "0"
        tvPeak.text = " · 최고 0 Mbps"

        btnStartStop.setOnClickListener { toggleGauge() }
        findViewById<View>(R.id.btnGaugeClose).setOnClickListener { finish() }
        startClock()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    override fun onStop() {
        super.onStop()
        if (running) stopGauge()
    }

    override fun onDestroy() {
        running = false
        downloadJob?.cancel()
        pingJob?.cancel()
        clockJob?.cancel()
        valueAnimator?.cancel()
        pulseAnimator?.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------ setup

    private fun bindViews() {
        tvLive = findViewById(R.id.tvLive)
        tvGaugeBadge = findViewById(R.id.tvGaugeBadge)
        tvMbps = findViewById(R.id.tvMbps)
        tvPeak = findViewById(R.id.tvPeak)
        speedGraph = findViewById(R.id.speedGraph)
        tvLatency = findViewById(R.id.tvLatency)
        tvJitter = findViewById(R.id.tvJitter)
        tvElapsed = findViewById(R.id.tvElapsed)
        tvLocation = findViewById(R.id.tvLocation)
        tvClock = findViewById(R.id.tvClock)
        tvWatermark = findViewById(R.id.tvWatermark)
        btnStartStop = findViewById(R.id.btnGaugeStartStop)
    }

    private fun applyImmersive() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.gaugeRoot)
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

    private fun hashtagsText(): String {
        val fromIntent = intent.getStringExtra(EXTRA_HASHTAGS).orEmpty().trim()
        if (fromIntent.isNotEmpty()) return fromIntent
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE)
        return prefs.getString(MainActivity.KEY_HASHTAGS, MainActivity.DEFAULT_HASHTAGS).orEmpty().trim()
            .ifEmpty { MainActivity.DEFAULT_HASHTAGS }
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
                delay(500L)
            }
        }
    }

    // ------------------------------------------------------------ gauge start / stop

    private fun toggleGauge() {
        if (running) stopGauge() else startGauge()
    }

    private fun startGauge() {
        if (running) return
        running = true
        displayedMbps = 0f
        peakMbps = 0f
        elapsedSec = 0.0
        recentRtts.clear()
        recentJitters.clear()
        prevRtt = null
        speedGraph.reset()
        tvMbps.text = "0"
        tvPeak.text = " · 최고 0 Mbps"
        tvLatency.text = "… ms"
        tvJitter.text = "… ms"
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
                    speedGraph.addSample(sample.mbps.toFloat())
                    animateValue(sample.mbps)
                    tvPeak.text = String.format(Locale.US, " · 최고 %.0f Mbps", peakMbps)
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
    }

    private fun stopGauge() {
        if (!running) return
        running = false
        downloadJob?.cancel()
        pingJob?.cancel()
        downloadJob = null
        pingJob = null
        valueAnimator?.cancel()
        valueAnimator = null
        stopPulse()
        btnStartStop.text = "▶  측정 시작"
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
        tvLatency.text = formatMs(sorted[sorted.size / 2])
        if (recentJitters.isNotEmpty()) {
            tvJitter.text = formatMs(recentJitters.average())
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

    private fun formatMs(v: Double): String =
        if (v >= 100.0) String.format(Locale.US, "%.0f ms", v) else String.format(Locale.US, "%.1f ms", v)

    private fun formatElapsed(sec: Double): String {
        val total = sec.toInt().coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }
}
