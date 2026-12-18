package com.kr5gsa.snap

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Real network measurement (v0.3.0).
 *
 *  - Ping / Jitter: OkHttp connection pool (HTTP/2 keep-alive) is warmed up with 2 requests to
 *    https://www.google.com/generate_204, then 10 sequential GETs reuse the same connection.
 *    Because DNS / TCP / TLS handshake is no longer inside every sample, the RTT reflects the
 *    actual network latency instead of a ~50 ms TLS handshake. We report the median RTT (min/median
 *    are both computed) and the mean absolute difference between consecutive samples as jitter.
 *  - Download: 4 parallel streams (OkHttp async calls, multiplexed over the pooled HTTP/2
 *    connection) download https://speed.cloudflare.com/__down?bytes=50000000 for 8 seconds.
 *    Fallback servers (CacheFly 100 MB / OVH 100 Mb) are tried when the primary returns non-200
 *    or fails. The first 1.5 s (TCP slow-start + 5G RRC ramp-up) is discarded and Mbps is
 *    computed from the bytes received during the steady-state window 1.5 s – 8.0 s.
 */
object SpeedTester {

    data class Result(
        val downloadMbps: Double,
        val latencyMs: Double,     // median RTT over keep-alive samples
        val jitterMs: Double,      // mean |RTT[i] - RTT[i-1]|
        val minLatencyMs: Double = latencyMs
    )

    private const val PING_URL = "https://www.google.com/generate_204"
    private const val PING_WARMUP = 2
    private const val PING_SAMPLES = 10

    private const val STREAM_COUNT = 4
    private const val DOWNLOAD_DURATION_SEC = 8.0
    private const val WARMUP_DISCARD_SEC = 1.5
    private const val DOWNLOAD_BYTES = 50_000_000L

    private const val MOBILE_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"

    private data class Endpoint(val name: String, val url: String)

    private val DOWNLOAD_ENDPOINTS = listOf(
        Endpoint("Cloudflare", "https://speed.cloudflare.com/__down?bytes=$DOWNLOAD_BYTES"),
        Endpoint("CacheFly", "https://cachefly.cachefly.net/100mb.test"),
        Endpoint("OVH", "https://proof.ovh.net/files/100Mb.dat")
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    suspend fun run(onProgress: (Int, String) -> Unit): Result = withContext(Dispatchers.IO) {
        // ---- 1) Ping: 2 warm-ups (DNS / TCP / TLS / HTTP/2 setup) + 10 keep-alive samples
        onProgress(0, "지연 시간(RTT) 측정 중… 연결 준비")
        repeat(PING_WARMUP) { i ->
            runCatching { pingOnce() }
            onProgress(2 + i * 2, "지연 시간(RTT) 측정 중… 연결 준비 ${i + 1}/$PING_WARMUP")
        }

        val samples = ArrayList<Double>(PING_SAMPLES)
        for (i in 0 until PING_SAMPLES) {
            val rtt = runCatching { pingOnce() }.getOrNull()
            if (rtt != null) samples.add(rtt)
            onProgress(6 + i * 2, "지연 시간(RTT) 측정 중… ${i + 1}/$PING_SAMPLES (keep-alive)")
        }
        if (samples.isEmpty()) {
            throw IllegalStateException("지연시간 측정 실패: 네트워크 응답 없음")
        }
        val sorted = samples.sorted()
        val median = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        var diffSum = 0.0
        for (i in 1 until samples.size) diffSum += abs(samples[i] - samples[i - 1])
        val jitter = if (samples.size > 1) diffSum / (samples.size - 1) else 0.0

        // ---- 2) Download: 4 parallel streams for 8 s, steady-state Mbps from 1.5 s – 8.0 s
        onProgress(26, "다운로드 측정 준비 중… (4개 스트림 · 8초)")
        val mbps = measureDownloadWithFallback(onProgress)
        onProgress(100, "측정 완료")
        Result(
            downloadMbps = mbps,
            latencyMs = median,
            jitterMs = jitter,
            minLatencyMs = sorted.first()
        )
    }

    // ------------------------------------------------------------------ ping

    private fun pingOnce(): Double {
        val request = Request.Builder()
            .url(PING_URL)
            .header("User-Agent", MOBILE_CHROME_UA)
            .header("Accept", "*/*")
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .get()
            .build()
        val start = System.nanoTime()
        client.newCall(request).execute().use { resp ->
            if (resp.code != 204 && resp.code != 200) throw IOException("HTTP ${resp.code}")
            resp.body?.bytes()
        }
        return (System.nanoTime() - start) / 1_000_000.0
    }

    // -------------------------------------------------------------- download

    private class DownloadState {
        val steadyBytes = AtomicLong(0L)   // bytes received in the steady-state window (>= 1.5 s)
        val totalBytes = AtomicLong(0L)
        @Volatile var aborted = false
    }

    private suspend fun measureDownloadWithFallback(onProgress: (Int, String) -> Unit): Double {
        val errors = ArrayList<String>()
        for (endpoint in DOWNLOAD_ENDPOINTS) {
            try {
                return measureDownload(endpoint, onProgress)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                errors.add("${endpoint.name}: ${t.message ?: "오류"}")
            }
        }
        throw IllegalStateException(
            "다운로드 측정 실패 — 모든 서버에서 응답 오류 (${errors.joinToString(" / ")})"
        )
    }

    private suspend fun measureDownload(
        endpoint: Endpoint,
        onProgress: (Int, String) -> Unit
    ): Double = coroutineScope {
        val state = DownloadState()
        val calls: MutableList<Call> = Collections.synchronizedList(ArrayList<Call>())
        val startNs = System.nanoTime()

        val streams = List(STREAM_COUNT) {
            async(Dispatchers.IO) { streamLoop(endpoint.url, state, startNs, calls) }
        }
        val progress = launch {
            while (isActive) {
                val elapsed = ((System.nanoTime() - startNs) / 1e9).coerceAtMost(DOWNLOAD_DURATION_SEC)
                val steadyElapsed = (elapsed - WARMUP_DISCARD_SEC).coerceAtLeast(0.0)
                val rate = if (steadyElapsed > 0.0) {
                    state.steadyBytes.get() * 8.0 / 1_000_000.0 / steadyElapsed
                } else 0.0
                val pct = (26 + elapsed / DOWNLOAD_DURATION_SEC * 70).toInt().coerceIn(26, 96)
                onProgress(
                    pct,
                    "측정 중... ${String.format(Locale.US, "%.1f", elapsed)}초 · ${rate.roundToInt()} Mbps"
                )
                delay(100)
            }
        }
        val killer = launch {
            delay(((DOWNLOAD_DURATION_SEC + 1.0) * 1000).toLong())
            abortAll(state, calls)
        }
        try {
            streams.awaitAll()
        } catch (t: Throwable) {
            abortAll(state, calls)
            throw t
        } finally {
            progress.cancel()
            killer.cancel()
        }

        val endSec = ((System.nanoTime() - startNs) / 1e9).coerceAtMost(DOWNLOAD_DURATION_SEC)
        val steadyWindow = endSec - WARMUP_DISCARD_SEC
        val steady = state.steadyBytes.get()
        if (steady <= 0L || steadyWindow <= 0.2) {
            throw IOException("steady-state 구간에서 수신된 데이터가 없습니다")
        }
        steady * 8.0 / 1_000_000.0 / steadyWindow
    }

    private fun abortAll(state: DownloadState, calls: MutableList<Call>) {
        state.aborted = true
        synchronized(calls) {
            calls.forEach { runCatching { it.cancel() } }
        }
    }

    private fun downloadRequest(url: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", MOBILE_CHROME_UA)
        .header("Accept", "*/*")
        .header("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7")
        .header("Accept-Encoding", "identity")
        .header("Cache-Control", "no-cache, no-store")
        .header("Pragma", "no-cache")
        .get()
        .build()

    /**
     * One of the 4 parallel download streams. Re-issues the GET whenever a response body ends
     * (e.g. the 50 MB Cloudflare payload is exhausted) and stops at DOWNLOAD_DURATION_SEC.
     * Throws when the server returns a non-2xx response or sends nothing at all, so the caller
     * can fall back to the next endpoint.
     */
    private fun streamLoop(
        url: String,
        state: DownloadState,
        startNs: Long,
        calls: MutableList<Call>
    ): Long {
        var received = 0L
        while (!state.aborted) {
            if (elapsedSec(startNs) >= DOWNLOAD_DURATION_SEC) break
            val call = client.newCall(downloadRequest(url))
            calls.add(call)
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("빈 응답")
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            val t = elapsedSec(startNs)
                            state.totalBytes.addAndGet(n.toLong())
                            if (t >= WARMUP_DISCARD_SEC) state.steadyBytes.addAndGet(n.toLong())
                            received += n
                            if (t >= DOWNLOAD_DURATION_SEC) {
                                call.cancel()
                                break
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                if (state.aborted) break
                if (elapsedSec(startNs) >= DOWNLOAD_DURATION_SEC) break
                if (received == 0L) throw e   // nothing delivered -> let the caller try the next server
                // Transient error after data arrived: pause briefly and continue the rest of the window.
                try {
                    Thread.sleep(100)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        return received
    }

    private fun elapsedSec(startNs: Long): Double = (System.nanoTime() - startNs) / 1e9
}
