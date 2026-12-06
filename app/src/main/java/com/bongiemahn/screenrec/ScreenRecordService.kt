package com.bongiemahn.screenrec

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScreenRecordService : Service() {

    companion object {
        const val ACTION_START = "com.bongiemahn.screenrec.START"
        const val ACTION_STOP = "com.bongiemahn.screenrec.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_AUDIO = "audio"
        const val EXTRA_SCALE = "scale"
        private const val CHANNEL = "screenrec_recording"
        private const val NOTIF_ID = 1
        private const val COUNTDOWN_MS = 3000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var pfd: ParcelFileDescriptor? = null
    private var outUri: Uri? = null
    private var beginRunnable: Runnable? = null
    private var finished = false
    private var starting = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            handler.post { stopRecording() }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording(intent)
            ACTION_STOP -> stopRecording()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopRecording()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- start

    private fun startRecording(intent: Intent) {
        if (starting || RecState.recording.value) return
        starting = true
        finished = false

        val code = intent.getIntExtra(EXTRA_CODE, 0)
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA)
        }
        val audio = intent.getBooleanExtra(EXTRA_AUDIO, false)
        val scale = intent.getFloatExtra(EXTRA_SCALE, 1f)

        ensureChannel()

        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (audio && Build.VERSION.SDK_INT >= 30) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        // Android 14 requires the foreground service to be running BEFORE getMediaProjection().
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification("Starting in 3 seconds…", null), type
        )

        if (data == null) {
            fail("Screen capture permission was not granted")
            return
        }

        try {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val p = mpm.getMediaProjection(code, data)
            p.registerCallback(projectionCallback, handler)
            projection = p
        } catch (e: Exception) {
            fail("Could not start screen capture: ${e.message}")
            return
        }

        val r = Runnable {
            try {
                beginRecording(audio, scale)
            } catch (e: Exception) {
                fail("Could not start recording: ${e.message}")
            }
        }
        beginRunnable = r
        handler.postDelayed(r, COUNTDOWN_MS)
    }

    private fun beginRecording(audio: Boolean, scale: Float) {
        val p = projection ?: return
        val (w, h, dpi) = screenSize(scale)

        val name = "ScreenRec_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ScreenRec")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create output file")
        outUri = uri
        pfd = contentResolver.openFileDescriptor(uri, "w")
            ?: throw IOException("Could not open output file")

        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        recorder = r
        if (audio) r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        if (audio) {
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128_000)
            r.setAudioSamplingRate(44_100)
        }
        r.setVideoSize(w, h)
        r.setVideoFrameRate(30)
        r.setVideoEncodingBitRate(((w.toLong() * h * 30) / 10).toInt().coerceIn(2_000_000, 20_000_000))
        r.setOutputFile(pfd!!.fileDescriptor)
        r.prepare()

        display = p.createVirtualDisplay(
            "ScreenRec", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            r.surface, null, null
        )
        r.start()

        val now = System.currentTimeMillis()
        RecState.startedAt.value = now
        RecState.recording.value = true
        starting = false
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification("Recording… tap Stop to finish", now))
    }

    // ----------------------------------------------------------------- stop

    private fun fail(message: String) {
        RecState.error.value = message
        stopRecording()
    }

    private fun stopRecording() {
        if (finished) return
        finished = true
        starting = false
        beginRunnable?.let { handler.removeCallbacks(it) }
        beginRunnable = null

        val hadRecorder = recorder != null
        var ok = hadRecorder && RecState.recording.value
        recorder?.let { r ->
            try {
                r.stop()
            } catch (e: RuntimeException) {
                ok = false
            }
            try { r.release() } catch (_: Exception) {}
        }
        recorder = null

        try { display?.release() } catch (_: Exception) {}
        display = null

        projection?.let { p ->
            try {
                p.unregisterCallback(projectionCallback)
                p.stop()
            } catch (_: Exception) {}
        }
        projection = null

        try { pfd?.close() } catch (_: IOException) {}
        pfd = null

        outUri?.also { u ->
            if (ok) {
                val v = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                contentResolver.update(u, v, null, null)
            } else {
                contentResolver.delete(u, null, null)
                if (RecState.error.value == null) {
                    RecState.error.value = "Recording was too short, nothing saved"
                }
            }
        }
        outUri = null

        RecState.recording.value = false
        RecState.savedTick.value = RecState.savedTick.value + 1

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // -------------------------------------------------------------- helpers

    private fun screenSize(scale: Float): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        val bounds: Rect = if (Build.VERSION.SDK_INT >= 30) {
            wm.maximumWindowMetrics.bounds
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            Rect(0, 0, m.widthPixels, m.heightPixels)
        }
        fun even(v: Int): Int = (((v * scale).toInt()) / 2 * 2).coerceAtLeast(2)
        return Triple(even(bounds.width()), even(bounds.height()), resources.displayMetrics.densityDpi)
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Screen recording", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(text: String, startedAt: Long?): Notification {
        val stopPi = PendingIntent.getService(
            this, 0,
            Intent(this, ScreenRecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openPi = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rec)
            .setContentTitle("ScreenRec")
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPi)
            .addAction(0, "Stop", stopPi)
        if (startedAt != null) {
            b.setUsesChronometer(true).setWhen(startedAt)
        } else {
            b.setShowWhen(false)
        }
        return b.build()
    }
}
