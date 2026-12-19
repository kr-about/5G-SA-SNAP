package com.kr5gsa.snap

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.MediaScannerConnection
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * LiveGaugeActivity 자동 화면 녹화 서비스 (v0.5.0).
 *
 * Android 14(API 34) MediaProjection 규칙을 지켜요.
 *  1. LiveGaugeActivity가 먼저 `createScreenCaptureIntent()`로 사용자 동의를 받고
 *  2. `startForegroundService()`로 이 서비스를 시작하면, `onStartCommand()`에서
 *  3. `startForeground(NOTIF_ID, notification, FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)`을 호출한 **뒤에**
 *  4. `MediaProjectionManager.getMediaProjection(resultCode, data)` → `MediaProjection.Callback` 등록
 *     → `MediaRecorder` + `VirtualDisplay` 순서로 화면을 녹화합니다.
 *
 * 오디오는 녹음하지 않고 `MediaRecorder.VideoSource.SURFACE` 비디오만 MP4로 저장합니다.
 * 결과 파일은 MediaStore.Video.Media `Movies/5G-SA-SNAP/5G-SA-Live-yyyyMMdd-HHmmss.mp4`에 저장되며,
 * API 29+는 `IS_PENDING` 1 → 0, 완료 후 `MediaScannerConnection.scanFile()`로 갤러리에 즉시 보이게 합니다.
 */
class ScreenRecordService : Service() {

    companion object {
        private const val TAG = "5GSASnapRec"
        const val ACTION_START = "com.kr5gsa.snap.action.START_SCREEN_RECORD"
        const val ACTION_STOP = "com.kr5gsa.snap.action.STOP_SCREEN_RECORD"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        /** v0.8.0: 저장 파일 이름 접두사 (기본 5G-SA-Live, HUD 영상 모드는 5G-SA-HUD) */
        const val EXTRA_NAME_PREFIX = "extra_name_prefix"

        private const val DEFAULT_NAME_PREFIX = "5G-SA-Live"

        private const val CHANNEL_ID = "screen_record"
        private const val NOTIF_ID = 5105
        private const val VIDEO_BITRATE = 8_000_000
        private const val VIDEO_FRAME_RATE = 30
        private const val ALBUM_DIR = "5G-SA-SNAP"
        private const val SAVED_TOAST = "녹화 영상이 갤러리(Movies/5G-SA-SNAP)에 저장됐어요!"

        @Volatile
        private var instance: ScreenRecordService? = null

        /** v0.8.0: 마지막으로 갤러리에 저장된 녹화 영상 URI (같은 프로세스의 HudVideoActivity가 읽습니다). */
        @Volatile
        var lastSavedUri: Uri? = null

        /** Activity에서 측정 중지를 누르거나 onStop이 호출될 때 녹화를 정리합니다. */
        fun stop(context: Context) {
            val svc = instance
            if (svc != null) {
                svc.handler.post { svc.stopRecordingAndFinalize() }
            } else {
                runCatching {
                    context.startService(
                        Intent(context, ScreenRecordService::class.java).setAction(ACTION_STOP)
                    )
                }
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var mediaRecorder: MediaRecorder? = null
    private var outputPfd: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null
    private var outputPath: String? = null
    private var recordingStarted = false
    private var stopping = false
    private var namePrefix: String = DEFAULT_NAME_PREFIX

    // ------------------------------------------------------------ lifecycle

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // Android 12+는 startForegroundService() 후 5초 안에 startForeground()를 호출해야 하고,
                // Android 14는 getMediaProjection() 전에 mediaProjection 타입으로 startForeground()를 호출해야 합니다.
                startForegroundCompat()

                if (mediaRecorder != null || mediaProjection != null) {
                    // 이미 녹화 중이면 새 요청을 무시합니다.
                    return START_NOT_STICKY
                }
                instance = this
                stopping = false
                namePrefix = intent.getStringExtra(EXTRA_NAME_PREFIX)?.takeIf { it.isNotBlank() } ?: DEFAULT_NAME_PREFIX

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultData == null || !startRecording(resultCode, resultData)) {
                    abortStart()
                }
            }
            ACTION_STOP -> stopRecordingAndFinalize()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (!stopping && (mediaRecorder != null || mediaProjection != null)) {
            stopRecordingAndFinalize()
        }
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ foreground notification

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "화면 녹화",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "라이브 속도캠 화면 녹화 상태"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
        val openIntent = Intent(this, LiveGaugeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rec)
            .setContentTitle("5G SA SNAP 화면 녹화 중")
            .setContentText("라이브 속도캠 측정 화면을 녹화하고 있어요")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    // ------------------------------------------------------------ recording start

    private fun startRecording(resultCode: Int, data: Intent): Boolean {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            // startForeground(mediaProjection) 이후에 호출합니다 (Android 14 요구).
            val projection = mpm.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("MediaProjection을 가져오지 못했습니다")
            mediaProjection = projection

            // Android 14: createVirtualDisplay() 전에 MediaProjection.Callback 등록 필수.
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    // 시스템 UI(상태 표시줄의 중지)에서 화면 공유를 끈 경우.
                    handler.post { stopRecordingAndFinalize(fromProjectionCallback = true) }
                }
            }, handler)

            val metrics = screenMetrics()
            val width = metrics.first and 0x7FFFFFFE   // 짝수 픽셀 (인코더 호환)
            val height = metrics.second and 0x7FFFFFFE
            val dpi = metrics.third

            val uri = createOutputUri() ?: throw IOException("갤러리 DB에 영상 항목을 만들지 못했습니다")
            outputUri = uri

            @Suppress("DEPRECATION")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                MediaRecorder()
            }
            mediaRecorder = recorder
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            recorder.setVideoSize(width, height)
            recorder.setVideoFrameRate(VIDEO_FRAME_RATE)
            recorder.setVideoEncodingBitRate(VIDEO_BITRATE)

            val pfd = contentResolver.openFileDescriptor(uri, "w")
                ?: throw IOException("출력 파일을 열지 못했습니다")
            outputPfd = pfd
            recorder.setOutputFile(pfd.fileDescriptor)
            recorder.prepare()

            val display = projection.createVirtualDisplay(
                "5GSASnapLive",
                width,
                height,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.surface,
                null,
                handler
            )
            virtualDisplay = display
            recorder.start()
            recordingStarted = true
            return true
        } catch (t: Throwable) {
            Log.e(TAG, "화면 녹화 시작 실패", t)
            return false
        }
    }

    private fun screenMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), resources.configuration.densityDpi)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Triple(dm.widthPixels, dm.heightPixels, dm.densityDpi)
        }
    }

    private fun createOutputUri(): Uri? {
        val resolver = contentResolver
        val name = namePrefix + "-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".mp4"
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            ALBUM_DIR
        )
        val fullPath = File(dir, name).absolutePath
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.DATE_ADDED, now / 1000)
            put(MediaStore.MediaColumns.DATE_MODIFIED, now / 1000)
        }
        val collection: Uri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(
                MediaStore.Video.Media.RELATIVE_PATH,
                Environment.DIRECTORY_MOVIES + "/" + ALBUM_DIR
            )
            values.put(MediaStore.Video.Media.IS_PENDING, 1)
            collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            if (!dir.exists() && !dir.mkdirs()) {
                throw IOException("영상 폴더를 만들지 못했습니다: ${dir.absolutePath}")
            }
            @Suppress("DEPRECATION")
            values.put(MediaStore.Video.Media.DATA, fullPath)
            @Suppress("DEPRECATION")
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val uri = resolver.insert(collection, values) ?: return null
        outputPath = fullPath
        return uri
    }

    /** 시작 도중 실패했을 때 자원을 정리하고 서비스를 내립니다. */
    private fun abortStart() {
        stopping = true
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null
        runCatching { outputPfd?.close() }
        outputPfd = null
        val uri = outputUri
        outputUri = null
        if (uri != null) runCatching { contentResolver.delete(uri, null, null) }
        val projection = mediaProjection
        mediaProjection = null
        runCatching { projection?.stop() }
        instance = null
        stopForegroundCompat()
        stopSelf()
    }

    // ------------------------------------------------------------ recording stop / finalize

    private fun stopRecordingAndFinalize(fromProjectionCallback: Boolean = false) {
        if (stopping) return
        stopping = true

        val hadRecording = recordingStarted
        var stopFailed = false

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        if (hadRecording) {
            runCatching { mediaRecorder?.stop() }.onFailure {
                Log.e(TAG, "MediaRecorder.stop 실패", it)
                stopFailed = true
            }
        }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null
        runCatching { outputPfd?.close() }
        outputPfd = null

        val projection = mediaProjection
        mediaProjection = null
        if (!fromProjectionCallback) {
            runCatching { projection?.stop() }
        }

        val uri = outputUri
        val path = outputPath
        outputUri = null
        outputPath = null
        recordingStarted = false

        if (uri != null) {
            if (hadRecording && !stopFailed) {
                finalizeOutput(uri, path)
                toast(SAVED_TOAST)
            } else {
                runCatching { contentResolver.delete(uri, null, null) }
                if (hadRecording) toast("녹화 영상을 저장하지 못했어요")
            }
        }

        instance = null
        stopForegroundCompat()
        stopSelf()
    }

    /** IS_PENDING=0 + MediaScannerConnection.scanFile 로 갤러리에 최종 저장합니다. */
    private fun finalizeOutput(uri: Uri, path: String?) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                contentResolver.update(uri, done, null, null)
            }
            val scanPath = path ?: File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                ALBUM_DIR
            ).absolutePath
            runCatching {
                MediaScannerConnection.scanFile(
                    applicationContext,
                    arrayOf(scanPath),
                    arrayOf("video/mp4"),
                    null
                )
            }
            runCatching { contentResolver.notifyChange(uri, null) }
            lastSavedUri = uri
        } catch (t: Throwable) {
            Log.e(TAG, "녹화 영상 최종 저장 실패", t)
        }
    }

    private fun stopForegroundCompat() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    private fun toast(message: String) {
        handler.post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        }
    }
}
