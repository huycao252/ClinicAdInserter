package com.clinic.adinserter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

class AdSchedulerService : Service() {

    companion object {
        const val ACTION_START = "ACTION_START"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_AD_FINISHED = "ACTION_AD_FINISHED"
        const val ACTION_UPDATE_INTERVAL = "ACTION_UPDATE_INTERVAL"

        private const val PREFS_TIMER = "clinic_ad_timer_prefs"
        private const val KEY_INTERVAL_SECONDS = "interval_seconds"
        const val DEFAULT_INTERVAL_SECONDS = 180
        const val MIN_INTERVAL_SECONDS = 10

        // Tự động kiểm tra và đồng bộ clip mới mỗi 30 phút
        private const val SYNC_INTERVAL_MS = 30 * 60 * 1000L

        private const val CHANNEL_ID = "clinic_ad_channel"
        private const val NOTIF_ID = 1001

        @Volatile
        var isServiceRunning: Boolean = false

        fun getIntervalSeconds(context: Context): Int {
            val prefs = context.getSharedPreferences(PREFS_TIMER, Context.MODE_PRIVATE)
            return prefs.getInt(KEY_INTERVAL_SECONDS, DEFAULT_INTERVAL_SECONDS)
                .coerceAtLeast(MIN_INTERVAL_SECONDS)
        }

        fun saveIntervalSeconds(context: Context, seconds: Int): Int {
            val safeSeconds = seconds.coerceAtLeast(MIN_INTERVAL_SECONDS)
            context.getSharedPreferences(PREFS_TIMER, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_INTERVAL_SECONDS, safeSeconds)
                .apply()
            return safeSeconds
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false
    private var isAdPlaying = false
    private var resumeRunnable: Runnable? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private val triggerAdRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!isRunning || isAdPlaying) return

            isAdPlaying = true
            cancelResumeRetry()
            handler.removeCallbacks(this)

            // 1. Mượn tạm quyền âm thanh và tạm dừng SmartTube
            requestTransientAudioFocus()
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)

            // 2. Mở màn hình phát 1 clip quảng cáo ở task độc lập
            val adIntent = Intent(this@AdSchedulerService, AdPlayerActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(adIntent)
        }
    }

    private val periodicSyncRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            if (!isAdPlaying) {
                AdSyncManager.syncAsync(this@AdSchedulerService)
            }
            handler.postDelayed(this, SYNC_INTERVAL_MS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                isRunning = false
                isServiceRunning = false
                isAdPlaying = false
                cancelResumeRetry()
                abandonTransientAudioFocus()
                handler.removeCallbacksAndMessages(null)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_UPDATE_INTERVAL -> {
                if (isRunning) {
                    startForegroundSafe()
                    if (!isAdPlaying) {
                        scheduleNextAd()
                    }
                } else {
                    stopSelf()
                    return START_NOT_STICKY
                }
            }

            ACTION_AD_FINISHED -> {
                isAdPlaying = false
                if (isRunning) {
                    // Đợi SmartTube quay lại hoàn toàn, trả quyền âm thanh và tự kiểm tra gửi lại PLAY nếu bị hụt
                    resumeSmartTubeWithRetry(1)
                }
            }

            else -> {
                startForegroundSafe()
                if (!isRunning) {
                    isRunning = true
                    isServiceRunning = true
                    isAdPlaying = false
                    scheduleNextAd()
                    handler.removeCallbacks(periodicSyncRunnable)
                    handler.post(periodicSyncRunnable)
                }
            }
        }
        return START_STICKY
    }

    private fun resumeSmartTubeWithRetry(attempt: Int) {
        if (!isRunning || isAdPlaying) return
        val delayMs = if (attempt == 1) 1000L else 1500L

        val task = Runnable {
            if (!isRunning || isAdPlaying) return@Runnable
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

            if (attempt == 1) {
                abandonTransientAudioFocus()
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                scheduleNextAd()
                resumeSmartTubeWithRetry(2)
            } else if (!audioManager.isMusicActive) {
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                if (attempt < 3) {
                    resumeSmartTubeWithRetry(attempt + 1)
                }
            }
        }

        cancelResumeRetry()
        resumeRunnable = task
        handler.postDelayed(task, delayMs)
    }

    private fun cancelResumeRetry() {
        resumeRunnable?.let { handler.removeCallbacks(it) }
        resumeRunnable = null
    }

    private fun scheduleNextAd() {
        if (isAdPlaying) return
        val intervalMs = getIntervalSeconds(this) * 1000L
        handler.removeCallbacks(triggerAdRunnable)
        handler.postDelayed(triggerAdRunnable, intervalMs)
    }

    private fun requestTransientAudioFocus() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .build()
            audioFocusRequest = focusReq
            audioManager.requestAudioFocus(focusReq)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            )
        }
    }

    private fun abandonTransientAudioFocus() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun startForegroundSafe() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Clinic Ad Scheduler",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)

        val intervalSeconds = getIntervalSeconds(this)
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Clinic Ad Inserter đang chạy")
            .setContentText("Mỗi $intervalSeconds giây phát hết 1 clip QC ngẫu nhiên")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    override fun onDestroy() {
        isRunning = false
        isServiceRunning = false
        isAdPlaying = false
        cancelResumeRetry()
        abandonTransientAudioFocus()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
