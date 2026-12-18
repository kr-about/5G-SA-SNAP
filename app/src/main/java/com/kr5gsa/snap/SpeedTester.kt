package com.kr5gsa.snap

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs

/**
 * Real network measurement against Cloudflare's speed endpoints.
 *  - RTT / jitter: repeated tiny downloads from https://speed.cloudflare.com/__down?bytes=0
 *  - Download: 15 MB download from https://speed.cloudflare.com/__down?bytes=15000000
 */
object SpeedTester {

    data class Result(val downloadMbps: Double, val latencyMs: Double, val jitterMs: Double)

    private const val LATENCY_URL = "https://speed.cloudflare.com/__down?bytes=0"
    private const val DOWNLOAD_BYTES = 15_000_000L
    private const val DOWNLOAD_URL = "https://speed.cloudflare.com/__down?bytes=$DOWNLOAD_BYTES"

    suspend fun run(onProgress: (Int, String) -> Unit): Result = withContext(Dispatchers.IO) {
        onProgress(0, "지연 시간(RTT) 측정 중…")

        // warm-up request (connection setup, DNS)
        runCatching { measureRtt() }

        val samples = ArrayList<Double>()
        for (i in 0 until 5) {
            samples.add(measureRtt())
            onProgress(4 + i * 3, "지연 시간(RTT) 측정 중… ${i + 1}/5")
        }
        val latency = samples.minOrNull() ?: 0.0
        var diffSum = 0.0
        for (i in 1 until samples.size) diffSum += abs(samples[i] - samples[i - 1])
        val jitter = if (samples.size > 1) diffSum / (samples.size - 1) else 0.0

        onProgress(22, "다운로드 속도 측정 중…")
        val mbps = measureDownload { frac, received, total ->
            val pct = (22 + frac * 76).toInt().coerceIn(22, 98)
            onProgress(pct, "다운로드 속도 측정 중… ${mb(received)} / ${mb(total)} MB")
        }
        onProgress(100, "측정 완료")
        Result(mbps, latency, jitter)
    }

    private fun mb(bytes: Long): String = String.format(Locale.US, "%.1f", bytes / 1_048_576.0)

    private fun measureRtt(): Double {
        val conn = (URL(LATENCY_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            val start = System.nanoTime()
            conn.connect()
            val code = conn.responseCode
            conn.inputStream.use { input ->
                val buf = ByteArray(1024)
                while (input.read(buf) >= 0) {
                    // drain
                }
            }
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return elapsedMs
        } finally {
            conn.disconnect()
        }
    }

    private fun measureDownload(onChunk: (Float, Long, Long) -> Unit): Double {
        val conn = (URL(DOWNLOAD_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 30000
            requestMethod = "GET"
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: DOWNLOAD_BYTES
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
                        onChunk((received.toFloat() / total).coerceIn(0f, 1f), received, total)
                    }
                }
            }
            val elapsedSec = (System.nanoTime() - start) / 1_000_000_000.0
            if (elapsedSec <= 0.0) return 0.0
            return received * 8.0 / 1_000_000.0 / elapsedSec
        } finally {
            conn.disconnect()
        }
    }
}
