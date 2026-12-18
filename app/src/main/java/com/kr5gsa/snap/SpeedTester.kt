package com.kr5gsa.snap

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs

/**
 * Real network measurement.
 *  - RTT / jitter: repeated tiny requests to Google's connectivity check
 *    (https://connectivitycheck.gstatic.com/generate_204 -> HTTP 204, no WAF/403).
 *  - Download: 15 MB / 10 MB GET with a mobile Chrome User-Agent. Tries a small list of
 *    public endpoints in order and falls back to the next one on any non-200/204/206 response.
 */
object SpeedTester {

    data class Result(val downloadMbps: Double, val latencyMs: Double, val jitterMs: Double)

    private const val LATENCY_URL_PRIMARY = "https://connectivitycheck.gstatic.com/generate_204"
    private const val LATENCY_URL_FALLBACK = "https://www.google.com/generate_204"

    private const val MOBILE_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"

    private data class Endpoint(val name: String, val url: String, val bytes: Long)

    private val DOWNLOAD_ENDPOINTS = listOf(
        Endpoint("Cloudflare", "https://speed.cloudflare.com/__down?bytes=15000000", 15_000_000L),
        Endpoint("CacheFly", "https://cachefly.cachefly.net/10mb.test", 10_000_000L),
        Endpoint("OVH", "https://proof.ovh.net/files/10Mb.dat", 10_000_000L)
    )

    suspend fun run(onProgress: (Int, String) -> Unit): Result = withContext(Dispatchers.IO) {
        onProgress(0, "지연 시간(RTT) 측정 중…")

        // warm-up request (DNS / TCP / TLS setup) - ignore any error here
        runCatching { measureRtt(LATENCY_URL_PRIMARY) }

        val samples = ArrayList<Double>()
        for (i in 0 until 5) {
            samples.add(measureRttWithFallback())
            onProgress(4 + i * 3, "지연 시간(RTT) 측정 중… ${i + 1}/5")
        }
        val latency = samples.minOrNull() ?: 0.0
        var diffSum = 0.0
        for (i in 1 until samples.size) diffSum += abs(samples[i] - samples[i - 1])
        val jitter = if (samples.size > 1) diffSum / (samples.size - 1) else 0.0

        onProgress(22, "다운로드 속도 측정 중…")
        val mbps = measureDownloadWithFallback { frac, received, total, server ->
            val pct = (22 + frac * 76).toInt().coerceIn(22, 98)
            onProgress(pct, "다운로드 측정 중… ($server) ${mb(received)} / ${mb(total)} MB")
        }
        onProgress(100, "측정 완료")
        Result(mbps, latency, jitter)
    }

    private fun mb(bytes: Long): String = String.format(Locale.US, "%.1f", bytes / 1_048_576.0)

    private fun isAccepted(code: Int): Boolean =
        code == HttpURLConnection.HTTP_OK ||
            code == HttpURLConnection.HTTP_NO_CONTENT ||
            code == HttpURLConnection.HTTP_PARTIAL

    private fun measureRttWithFallback(): Double {
        var last: Throwable? = null
        for (url in listOf(LATENCY_URL_PRIMARY, LATENCY_URL_FALLBACK)) {
            try {
                return measureRtt(url)
            } catch (t: Throwable) {
                last = t
            }
        }
        throw IllegalStateException(
            "지연시간 측정 실패: ${last?.message ?: "네트워크 응답 없음"}",
            last
        )
    }

    private fun measureRtt(url: String): Double {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", MOBILE_CHROME_UA)
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Cache-Control", "no-cache, no-store")
            setRequestProperty("Pragma", "no-cache")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            val start = System.nanoTime()
            conn.connect()
            val code = conn.responseCode
            if (isAccepted(code)) {
                // drain any body (204 has none) so the connection closes cleanly
                runCatching {
                    conn.inputStream.use { input ->
                        val buf = ByteArray(1024)
                        while (input.read(buf) >= 0) {
                            // drain
                        }
                    }
                }
            }
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            if (!isAccepted(code)) throw IllegalStateException("HTTP $code")
            return elapsedMs
        } finally {
            conn.disconnect()
        }
    }

    private fun measureDownloadWithFallback(
        onChunk: (Float, Long, Long, String) -> Unit
    ): Double {
        val errors = ArrayList<String>()
        for (endpoint in DOWNLOAD_ENDPOINTS) {
            try {
                return measureDownload(endpoint, onChunk)
            } catch (t: Throwable) {
                errors.add("${endpoint.name}: ${t.message ?: "오류"}")
            }
        }
        throw IllegalStateException(
            "다운로드 측정 실패 — 모든 서버에서 응답 오류 (${errors.joinToString(" / ")})"
        )
    }

    private fun measureDownload(
        endpoint: Endpoint,
        onChunk: (Float, Long, Long, String) -> Unit
    ): Double {
        val conn = (URL(endpoint.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 30000
            requestMethod = "GET"
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", MOBILE_CHROME_UA)
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7")
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Cache-Control", "no-cache, no-store")
            setRequestProperty("Pragma", "no-cache")
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (!isAccepted(code) || code == HttpURLConnection.HTTP_NO_CONTENT) {
                throw IllegalStateException("HTTP $code")
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: endpoint.bytes
            var received = 0L
            var lastReport = 0L
            val start = System.nanoTime()
            conn.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    received += n
                    val now = System.nanoTime()
                    if (now - lastReport > 90_000_000L) {
                        lastReport = now
                        onChunk(
                            (received.toFloat() / total).coerceIn(0f, 1f),
                            received,
                            total,
                            endpoint.name
                        )
                    }
                }
            }
            val elapsedSec = (System.nanoTime() - start) / 1_000_000_000.0
            if (elapsedSec <= 0.0 || received <= 0L) throw IllegalStateException("데이터를 받지 못했습니다")
            val mbps = received * 8.0 / 1_000_000.0 / elapsedSec
            onChunk(1f, received, total, endpoint.name)
            return mbps
        } finally {
            conn.disconnect()
        }
    }
}
