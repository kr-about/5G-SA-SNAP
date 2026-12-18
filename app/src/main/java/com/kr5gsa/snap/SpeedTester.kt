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
import okhttp3.Protocol
import okhttp3.Request
import java.io.IOException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Real network measurement (v0.4.0).
 *
 *  - Ping / Jitter: the fastest reachable 204/HEAD endpoint is picked among
 *    connectivitycheck.gstatic.com/generate_204, www.google.com/generate_204 and the Korean mirror HEAD
 *    responses. After 2 warm-up requests (DNS / TCP / TLS / keep-alive setup) 10 sequential keep-alive
 *    requests reuse the same connection. Latency is the lower-quartile RTT of the 10 samples (the min RTT
 *    is kept as minLatencyMs) and jitter is the mean absolute difference between consecutive samples.
 *  - Download: the Korean direct mirrors (KAIST / Kakao) are probed first and used when reachable, with
 *    automatic fallback to Cloudflare and CacheFly. 6 parallel HTTP/1.1 streams (separate TCP connections,
 *    OkHttp ConnectionPool(10, 5 min)) read with a 256 KB buffer for 10 seconds. Total bytes are sampled
 *    every 250 ms; the first 2.0 s (TCP slow-start + 5G RRC ramp-up) is discarded and the reported
 *    Download Mbps is the MAXIMUM 3-second sliding-window throughput between t = 2.0 s and t = 10.0 s.
 *  - [liveDownload] keeps the same 6-stream pool running until the coroutine is cancelled and emits a
 *    3-second sliding-window throughput sample every 250 ms for the Reels / Shorts live gauge.
 */
object SpeedTester {

    data class Result(
        val downloadMbps: Double,      // peak 3-second sliding-window throughput (Mbps)
        val latencyMs: Double,         // lower-quartile keep-alive RTT
        val jitterMs: Double,          // mean |RTT[i] - RTT[i-1]|
        val minLatencyMs: Double = latencyMs,
        val averageMbps: Double = downloadMbps,
        val endpointName: String = ""
    )

    data class LiveSample(
        val elapsedSec: Double,
        val mbps: Double,           // 3-second (or elapsed) sliding-window throughput, Mbps
        val instantMbps: Double,    // throughput of the last 250 ms, Mbps
        val totalBytes: Long
    )

    private const val PING_WARMUP = 2
    private const val PING_SAMPLES = 10

    private const val STREAM_COUNT = 6
    private const val DOWNLOAD_DURATION_SEC = 10.0
    private const val WARMUP_DISCARD_SEC = 2.0
    private const val WINDOW_SEC = 3.0
    private const val SAMPLE_INTERVAL_MS = 250L
    private const val SAMPLE_INTERVAL_SEC = 0.25
    private const val READ_BUFFER_BYTES = 256 * 1024
    private const val PROBE_TIMEOUT_MS = 2500L
    private const val LIVE_STALL_SEC = 5.0

    // Verified over HTTPS (HTTP 200, Accept-Ranges: bytes) with curl before release.
    private const val KOREAN_KAIST_ISO =
        "https://ftp.kaist.ac.kr/ubuntu-cd/24.04/ubuntu-24.04.4-desktop-amd64.iso"
    private const val KOREAN_KAKAO_ISO =
        "https://mirror.kakao.com/ubuntu-releases/24.04/ubuntu-24.04.4-desktop-amd64.iso"

    private const val MOBILE_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"

    private data class Endpoint(val name: String, val url: String, val domestic: Boolean = false)

    private data class PingEndpoint(val name: String, val url: String, val head: Boolean = false)

    /** Domestic Korean mirrors first, then global fallbacks. */
    private val DOWNLOAD_ENDPOINTS = listOf(
        Endpoint("KAIST 미러(국내)", KOREAN_KAIST_ISO, domestic = true),
        Endpoint("카카오 미러(국내)", KOREAN_KAKAO_ISO, domestic = true),
        Endpoint("Cloudflare", "https://speed.cloudflare.com/__down?bytes=50000000"),
        Endpoint("CacheFly", "https://cachefly.cachefly.net/100mb.test")
    )

    /** 204 no-content endpoints + Korean mirror HEAD responses. */
    private val PING_ENDPOINTS = listOf(
        PingEndpoint("Google 204", "https://connectivitycheck.gstatic.com/generate_204"),
        PingEndpoint("Google 204 (www)", "https://www.google.com/generate_204"),
        PingEndpoint("KAIST 미러 HEAD", KOREAN_KAIST_ISO, head = true),
        PingEndpoint("카카오 미러 HEAD", KOREAN_KAKAO_ISO, head = true)
    )

    /** 핑·프로브용: keep-alive 연결 재사용 (HTTP/2 우선) */
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** 다운로드용: HTTP/1.1로 6개 스트림이 각각 별도 TCP 연결을 쓰도록 강제 (5G 고속 구간 포화에 유리) */
    private val downloadClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    private val probeClient: OkHttpClient by lazy {
        client.newBuilder()
            .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val downloadProbeClient: OkHttpClient by lazy {
        downloadClient.newBuilder()
            .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    @Volatile
    private var livePingEndpoint: PingEndpoint? = null

    // ------------------------------------------------------------------ timed test

    suspend fun run(onProgress: (Int, String) -> Unit): Result = withContext(Dispatchers.IO) {
        // ---- 1) Ping: fastest reachable endpoint -> 2 warm-ups -> 10 keep-alive samples
        val pingEndpoint = pickFastestPingEndpoint(onProgress)
        repeat(PING_WARMUP) { i ->
            runCatching { pingOnce(pingEndpoint) }
            onProgress(2 + i * 2, "지연 시간(RTT) 측정 중… 연결 준비 ${i + 1}/$PING_WARMUP (${pingEndpoint.name})")
        }

        val samples = ArrayList<Double>(PING_SAMPLES)
        for (i in 0 until PING_SAMPLES) {
            val rtt = runCatching { pingOnce(pingEndpoint) }.getOrNull()
            if (rtt != null) samples.add(rtt)
            onProgress(6 + i * 2, "지연 시간(RTT) 측정 중… ${i + 1}/$PING_SAMPLES (keep-alive · ${pingEndpoint.name})")
        }
        if (samples.isEmpty()) {
            throw IllegalStateException("지연시간 측정 실패: 네트워크 응답 없음")
        }
        val sorted = samples.sorted()
        val lowerQuartileIndex = (ceil(sorted.size * 0.25).toInt() - 1).coerceIn(0, sorted.size - 1)
        val latency = sorted[lowerQuartileIndex]          // lower-quartile RTT
        val minLatency = sorted.first()
        var diffSum = 0.0
        for (i in 1 until samples.size) diffSum += abs(samples[i] - samples[i - 1])
        val jitter = if (samples.size > 1) diffSum / (samples.size - 1) else 0.0

        // ---- 2) Download: Korean mirrors first (quick reachability probe), 6 streams x 10 s, peak 3 s window
        onProgress(26, "국내 고속 미러 연결 확인 중…")
        val outcome = measureDownloadWithFallback(onProgress)
        onProgress(100, "측정 완료 · ${outcome.endpointName}")
        Result(
            downloadMbps = outcome.peakMbps,
            latencyMs = latency,
            jitterMs = jitter,
            minLatencyMs = minLatency,
            averageMbps = outcome.averageMbps,
            endpointName = outcome.endpointName
        )
    }

    // ------------------------------------------------------------------ ping

    private suspend fun pickFastestPingEndpoint(onProgress: (Int, String) -> Unit): PingEndpoint = coroutineScope {
        onProgress(1, "지연 시간(RTT) 측정 중… 응답 빠른 경로 확인")
        val probed = PING_ENDPOINTS.map { ep ->
            async(Dispatchers.IO) {
                val rtt = runCatching { pingOnce(ep, probeClient) }.getOrNull()
                ep to rtt
            }
        }.awaitAll()
        probed.filter { it.second != null }.minByOrNull { it.second!! }?.first
            ?: throw IllegalStateException("지연시간 측정 실패: 네트워크 응답 없음")
    }

    private fun pingOnce(ep: PingEndpoint, http: OkHttpClient = client): Double {
        val request = Request.Builder()
            .url(ep.url)
            .header("User-Agent", MOBILE_CHROME_UA)
            .header("Accept", "*/*")
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .apply { if (ep.head) head() else get() }
            .build()
        val start = System.nanoTime()
        http.newCall(request).execute().use { resp ->
            if (resp.code != 204 && resp.code != 200) throw IOException("HTTP ${resp.code}")
            if (!ep.head) resp.body?.bytes()
        }
        return (System.nanoTime() - start) / 1_000_000.0
    }

    // ------------------------------------------------------------------ download

    private class DownloadState {
        val totalBytes = AtomicLong(0L)
        @Volatile
        var aborted = false
    }

    private data class Sample(val t: Double, val bytes: Long)

    private data class DownloadOutcome(
        val peakMbps: Double,
        val averageMbps: Double,
        val endpointName: String
    )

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

    /** Quick reachability probe: Range GET bytes=0-0 -> 200 or 206 means the mirror is usable. */
    private fun probeDownloadOnce(ep: Endpoint): Boolean {
        val request = Request.Builder()
            .url(ep.url)
            .header("User-Agent", MOBILE_CHROME_UA)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-0")
            .header("Cache-Control", "no-cache, no-store")
            .get()
            .build()
        downloadProbeClient.newCall(request).execute().use { resp ->
            return resp.code == 200 || resp.code == 206
        }
    }

    private suspend fun probeDownloadEndpoints(): List<Endpoint> = coroutineScope {
        val probed = DOWNLOAD_ENDPOINTS.map { ep ->
            async(Dispatchers.IO) {
                val reachable = runCatching { probeDownloadOnce(ep) }.getOrDefault(false)
                ep to reachable
            }
        }.awaitAll()
        val reachable = probed.filter { it.second }.map { it.first }   // preserves priority order
        if (reachable.isEmpty()) {
            throw IllegalStateException("다운로드 측정 실패 — 모든 서버에 연결할 수 없습니다")
        }
        reachable
    }

    private suspend fun measureDownloadWithFallback(onProgress: (Int, String) -> Unit): DownloadOutcome {
        val reachable = probeDownloadEndpoints()
        val errors = ArrayList<String>()
        for (endpoint in reachable) {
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
    ): DownloadOutcome = coroutineScope {
        val state = DownloadState()
        val calls: MutableList<Call> = Collections.synchronizedList(ArrayList<Call>())
        val startNs = System.nanoTime()
        val samples = ArrayList<Sample>()
        samples.add(Sample(0.0, 0L))

        val streams = List(STREAM_COUNT) {
            async(Dispatchers.IO) {
                streamLoop(endpoint.url, state, startNs, calls, DOWNLOAD_DURATION_SEC, keepTrying = false)
            }
        }
        val sampler = launch {
            while (isActive) {
                delay(SAMPLE_INTERVAL_MS)
                val now = elapsedSec(startNs)
                samples.add(Sample(now, state.totalBytes.get()))
                val elapsed = now.coerceAtMost(DOWNLOAD_DURATION_SEC)
                val current = slidingWindowMbps(samples, WINDOW_SEC)
                val pct = (26 + elapsed / DOWNLOAD_DURATION_SEC * 70).toInt().coerceIn(26, 96)
                onProgress(
                    pct,
                    "측정 중... ${String.format(Locale.US, "%.1f", elapsed)}초 · 3초 창 ${current.roundToInt()} Mbps · ${endpoint.name}"
                )
            }
        }
        val killer = launch {
            delay((DOWNLOAD_DURATION_SEC * 1000).toLong())
            abortAll(state, calls)
        }
        try {
            streams.awaitAll()
        } catch (t: Throwable) {
            abortAll(state, calls)
            throw t
        } finally {
            killer.cancel()
            sampler.cancel()
        }
        sampler.join()

        val endSec = elapsedSec(startNs).coerceAtMost(DOWNLOAD_DURATION_SEC)
        val finalBytes = state.totalBytes.get()
        if (finalBytes <= 0L) throw IOException("${endpoint.name}: 수신된 데이터가 없습니다")
        samples.add(Sample(endSec, finalBytes))
        val ordered = samples.sortedBy { it.t }
        val peak = computePeakMbps(ordered)
        if (peak <= 0.0) throw IOException("${endpoint.name}: 3초 창에서 유효한 속도를 계산하지 못했습니다")
        val steadyStart = ordered.firstOrNull { it.t >= WARMUP_DISCARD_SEC - 1e-6 } ?: ordered.first()
        val average = if (endSec > steadyStart.t) {
            (finalBytes - steadyStart.bytes) * 8.0 / 1_000_000.0 / (endSec - steadyStart.t)
        } else peak
        DownloadOutcome(peakMbps = peak, averageMbps = average, endpointName = endpoint.name)
    }

    private fun abortAll(state: DownloadState, calls: MutableList<Call>) {
        state.aborted = true
        synchronized(calls) {
            calls.forEach { runCatching { it.cancel() } }
        }
    }

    /**
     * One of the 6 parallel download streams. Re-issues the GET whenever a response body ends
     * (e.g. the 50 MB Cloudflare payload is exhausted) and stops at [durationSec] (or when aborted).
     * With [keepTrying] = false a stream that has not received anything yet throws so the caller can
     * fall back to the next server; with keepTrying = true (live gauge) it retries forever.
     */
    private fun streamLoop(
        url: String,
        state: DownloadState,
        startNs: Long,
        calls: MutableList<Call>,
        durationSec: Double?,
        keepTrying: Boolean
    ): Long {
        var received = 0L
        while (!state.aborted) {
            if (durationSec != null && elapsedSec(startNs) >= durationSec) break
            val call = downloadClient.newCall(downloadRequest(url))
            calls.add(call)
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("빈 응답")
                    body.byteStream().use { input ->
                        val buf = ByteArray(READ_BUFFER_BYTES)
                        while (!state.aborted) {
                            val n = input.read(buf)
                            if (n < 0) break
                            state.totalBytes.addAndGet(n.toLong())
                            received += n
                            if (durationSec != null && elapsedSec(startNs) >= durationSec) {
                                call.cancel()
                                break
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                if (state.aborted) break
                if (durationSec != null && elapsedSec(startNs) >= durationSec) break
                if (!keepTrying && received == 0L) throw e   // nothing delivered -> let the caller try the next server
                // Transient error after data arrived (or live mode): pause briefly and continue.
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

    // ------------------------------------------------------------------ sliding window math

    private fun elapsedSec(startNs: Long): Double = (System.nanoTime() - startNs) / 1e9

    /** Throughput (Mbps) over the last [windowSec] seconds ending at the newest sample. */
    private fun slidingWindowMbps(samples: List<Sample>, windowSec: Double): Double {
        if (samples.size < 2) return 0.0
        val last = samples.last()
        val target = last.t - windowSec
        var start = samples.first()
        for (i in samples.indices.reversed()) {
            if (samples[i].t <= target) {
                start = samples[i]
                break
            }
        }
        val span = last.t - start.t
        if (span <= 0.05) return 0.0
        val db = last.bytes - start.bytes
        if (db <= 0L) return 0.0
        return db * 8.0 / 1_000_000.0 / span
    }

    /**
     * Maximum 3-second sliding-window throughput (Mbps) for window starts at t >= 2.0 s.
     * Windows whose span is shorter than ~3 s (tail of the run) are ignored.
     */
    private fun computePeakMbps(samples: List<Sample>): Double {
        if (samples.size < 2) return 0.0
        var peak = 0.0
        val n = samples.size
        for (i in 0 until n) {
            val s = samples[i]
            if (s.t < WARMUP_DISCARD_SEC - 1e-6) continue
            val target = s.t + WINDOW_SEC
            var j = i + 1
            while (j < n - 1 && samples[j].t < target) j++
            if (j >= n) break
            val span = samples[j].t - s.t
            if (span < WINDOW_SEC - SAMPLE_INTERVAL_SEC) continue
            val db = samples[j].bytes - s.bytes
            if (db <= 0L) continue
            val rate = db * 8.0 / 1_000_000.0 / span
            if (rate > peak) peak = rate
        }
        if (peak <= 0.0) {
            // Fallback: steady-state average from 2.0 s to the end.
            val first = samples.firstOrNull { it.t >= WARMUP_DISCARD_SEC } ?: samples.first()
            val last = samples.last()
            val span = last.t - first.t
            if (span > 0.05) peak = (last.bytes - first.bytes) * 8.0 / 1_000_000.0 / span
        }
        return peak.coerceAtLeast(0.0)
    }

    // ------------------------------------------------------------------ live gauge mode

    /** Pre-warms the fastest ping endpoint and returns the first keep-alive RTT (ms) for the live gauge. */
    suspend fun prepareLivePing(): Double? = withContext(Dispatchers.IO) {
        val endpoint = runCatching { pickFastestPingEndpoint { _, _ -> } }.getOrNull() ?: return@withContext null
        livePingEndpoint = endpoint
        repeat(PING_WARMUP) { runCatching { pingOnce(endpoint) } }
        runCatching { pingOnce(endpoint) }.getOrNull()
    }

    /** One keep-alive RTT sample (ms) on the endpoint chosen by [prepareLivePing]. */
    suspend fun livePing(): Double? = withContext(Dispatchers.IO) {
        val endpoint = livePingEndpoint ?: return@withContext null
        runCatching { pingOnce(endpoint) }.getOrNull()
    }

    /**
     * Continuous live download for the Reels / Shorts gauge. Emits a [LiveSample] every 250 ms until the
     * caller cancels the coroutine. [onSample] runs on the caller's dispatcher (main thread in the activity).
     */
    suspend fun liveDownload(onSample: (LiveSample) -> Unit) {
        val reachable = probeDownloadEndpoints()
        var lastError: Throwable? = null
        for (endpoint in reachable) {
            try {
                runLiveOnEndpoint(endpoint, onSample)
                return
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException("실시간 측정 실패 — 모든 서버에서 응답 오류 (${lastError?.message ?: "오류"})")
    }

    private suspend fun runLiveOnEndpoint(
        endpoint: Endpoint,
        onSample: (LiveSample) -> Unit
    ) = coroutineScope {
        val state = DownloadState()
        val calls: MutableList<Call> = Collections.synchronizedList(ArrayList<Call>())
        val startNs = System.nanoTime()
        val samples = ArrayList<Sample>()
        samples.add(Sample(0.0, 0L))
        val streams = List(STREAM_COUNT) {
            async(Dispatchers.IO) {
                streamLoop(endpoint.url, state, startNs, calls, durationSec = null, keepTrying = true)
            }
        }
        val stall = launch {
            delay(4000)
            if (state.totalBytes.get() == 0L) abortAll(state, calls)
        }
        var lastChangeT = 0.0
        var lastSeenBytes = 0L
        try {
            while (isActive) {
                delay(SAMPLE_INTERVAL_MS)
                if (state.aborted) throw IOException("${endpoint.name}: 응답 없음")
                val now = elapsedSec(startNs)
                val bytes = state.totalBytes.get()
                if (bytes > lastSeenBytes) {
                    lastSeenBytes = bytes
                    lastChangeT = now
                } else if (now - lastChangeT > LIVE_STALL_SEC) {
                    throw IOException("${endpoint.name}: 데이터 수신 중단")
                }
                val prev = samples.last()
                val dt = (now - prev.t).coerceAtLeast(0.001)
                val instant = (bytes - prev.bytes) * 8.0 / 1_000_000.0 / dt
                samples.add(Sample(now, bytes))
                val window = slidingWindowMbps(samples, WINDOW_SEC)
                onSample(
                    LiveSample(
                        elapsedSec = now,
                        mbps = window,
                        instantMbps = instant.coerceAtLeast(0.0),
                        totalBytes = bytes
                    )
                )
            }
        } finally {
            stall.cancel()
            abortAll(state, calls)
        }
    }
}
