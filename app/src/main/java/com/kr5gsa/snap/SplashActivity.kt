package com.kr5gsa.snap

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * v0.7.1: 앱 진입 시 보여 주는 다크 스튜디오 스플래시 / 인트로 화면.
 *
 * - #05070B 베이스에 라임(5G SA) · KT 레드 글로우를 얹은 몰입형 전체 화면(NoActionBar)
 * - 가운데 `5G SA` 신호 엠블럼 + 바깥으로 퍼지는 펄스 링(ObjectAnimator)
 * - `5G SA SNAP` 타이틀 · `LIVE TELEMETRY CAMERA` 서브타이틀 페이드 인
 * - 하단 얇은 로딩 바(SIGNAL LOCKING... → READY) 후 약 1.3초 뒤 [MainActivity]로 페이드 전환
 */
class SplashActivity : AppCompatActivity() {

    companion object {
        private const val SPLASH_DURATION_MS = 1_300L
        private const val STATUS_READY_AT_MS = 1_040L
        private const val PULSE_RING_DURATION_MS = 1_800L
    }

    private lateinit var root: View
    private lateinit var pulseRing1: View
    private lateinit var pulseRing2: View
    private lateinit var emblemGlow: View
    private lateinit var emblem: View
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var statusView: TextView
    private lateinit var barFill: View

    private val animators = ArrayList<Animator>()
    private var navigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_splash)
        applyImmersive()
        applyInsets()
        bindViews()
        startIntroAnimations()
        scheduleStatusReady()
        scheduleTransition()
    }

    override fun onDestroy() {
        animators.forEach { it.cancel() }
        animators.clear()
        super.onDestroy()
    }

    private fun bindViews() {
        root = findViewById(R.id.splashRoot)
        pulseRing1 = findViewById(R.id.pulseRing1)
        pulseRing2 = findViewById(R.id.pulseRing2)
        emblemGlow = findViewById(R.id.emblemGlow)
        emblem = findViewById(R.id.emblem)
        titleView = findViewById(R.id.tvSplashTitle)
        subtitleView = findViewById(R.id.tvSplashSubtitle)
        statusView = findViewById(R.id.tvSplashStatus)
        barFill = findViewById(R.id.barFill)
    }

    private fun applyImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applyInsets() {
        val content = findViewById<View>(R.id.splashContent)
        val l = content.paddingLeft
        val t = content.paddingTop
        val r = content.paddingRight
        val b = content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val sb = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(l + sb.left, t + sb.top, r + sb.right, b + sb.bottom)
            insets
        }
    }

    private fun startIntroAnimations() {
        // Initial states for a smooth fade-in on launch
        root.alpha = 0f
        emblem.alpha = 0f
        emblem.scaleX = 0.84f
        emblem.scaleY = 0.84f
        emblemGlow.alpha = 0.35f
        titleView.alpha = 0f
        titleView.translationY = 24f
        subtitleView.alpha = 0f
        subtitleView.translationY = 16f
        statusView.alpha = 0f
        barFill.pivotX = 0f
        barFill.scaleX = 0f

        val rootFade = ObjectAnimator.ofFloat(root, View.ALPHA, 0f, 1f).apply {
            duration = 420
            interpolator = DecelerateInterpolator(1.4f)
        }
        val emblemFade = ObjectAnimator.ofFloat(emblem, View.ALPHA, 0f, 1f).apply {
            duration = 520
            startDelay = 80
            interpolator = DecelerateInterpolator(1.6f)
        }
        val emblemScaleX = ObjectAnimator.ofFloat(emblem, View.SCALE_X, 0.84f, 1f).apply {
            duration = 620
            startDelay = 80
            interpolator = DecelerateInterpolator(1.8f)
        }
        val emblemScaleY = ObjectAnimator.ofFloat(emblem, View.SCALE_Y, 0.84f, 1f).apply {
            duration = 620
            startDelay = 80
            interpolator = DecelerateInterpolator(1.8f)
        }
        val titleFade = ObjectAnimator.ofFloat(titleView, View.ALPHA, 0f, 1f).apply {
            duration = 460
            startDelay = 200
            interpolator = DecelerateInterpolator(1.4f)
        }
        val titleSlide = ObjectAnimator.ofFloat(titleView, View.TRANSLATION_Y, 24f, 0f).apply {
            duration = 520
            startDelay = 180
            interpolator = DecelerateInterpolator(1.8f)
        }
        val subtitleFade = ObjectAnimator.ofFloat(subtitleView, View.ALPHA, 0f, 1f).apply {
            duration = 460
            startDelay = 320
            interpolator = DecelerateInterpolator(1.4f)
        }
        val subtitleSlide = ObjectAnimator.ofFloat(subtitleView, View.TRANSLATION_Y, 16f, 0f).apply {
            duration = 520
            startDelay = 300
            interpolator = DecelerateInterpolator(1.8f)
        }
        val statusFade = ObjectAnimator.ofFloat(statusView, View.ALPHA, 0f, 1f).apply {
            duration = 380
            startDelay = 380
            interpolator = DecelerateInterpolator(1.4f)
        }

        val intro = AnimatorSet().apply {
            playTogether(
                rootFade, emblemFade, emblemScaleX, emblemScaleY,
                titleFade, titleSlide, subtitleFade, subtitleSlide, statusFade
            )
            start()
        }
        animators.add(intro)

        // Expanding pulse rings around the 5G SA emblem
        startPulseRing(pulseRing1, 0L)
        startPulseRing(pulseRing2, 900L)

        // Subtle breathing glow behind the emblem
        val glow = ObjectAnimator.ofFloat(emblemGlow, View.ALPHA, 0.35f, 0.9f).apply {
            duration = 900
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
        animators.add(glow)

        // Sleek thin loading bar sweep
        val barAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 960
            startDelay = 120
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { barFill.scaleX = it.animatedValue as Float }
            start()
        }
        animators.add(barAnim)
    }

    private fun startPulseRing(ring: View, delayMs: Long) {
        ring.alpha = 0f
        ring.scaleX = 1f
        ring.scaleY = 1f
        val scaleX = ObjectAnimator.ofFloat(ring, View.SCALE_X, 1f, 1.78f).apply {
            duration = PULSE_RING_DURATION_MS
            startDelay = delayMs
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = DecelerateInterpolator(1.4f)
            start()
        }
        val scaleY = ObjectAnimator.ofFloat(ring, View.SCALE_Y, 1f, 1.78f).apply {
            duration = PULSE_RING_DURATION_MS
            startDelay = delayMs
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = DecelerateInterpolator(1.4f)
            start()
        }
        val fade = ObjectAnimator.ofFloat(ring, View.ALPHA, 0f, 0.6f, 0f).apply {
            duration = PULSE_RING_DURATION_MS
            startDelay = delayMs
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
        animators.add(scaleX)
        animators.add(scaleY)
        animators.add(fade)
    }

    private fun scheduleStatusReady() {
        lifecycleScope.launch {
            delay(STATUS_READY_AT_MS)
            showReady()
        }
    }

    private fun showReady() {
        if (isFinishing || isDestroyed || navigated) return
        statusView.animate()
            .alpha(0f)
            .setDuration(110)
            .withEndAction {
                if (isFinishing || isDestroyed) return@withEndAction
                statusView.text = getString(R.string.splash_ready)
                statusView.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                statusView.animate().alpha(1f).setDuration(140).start()
            }
            .start()
    }

    private fun scheduleTransition() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(SPLASH_DURATION_MS)
                openMain()
            }
        }
    }

    private fun openMain() {
        if (navigated || isFinishing || isDestroyed) return
        navigated = true
        startActivity(Intent(this, MainActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.splash_fade_in, R.anim.splash_fade_out)
        finish()
    }
}
