package com.clinic.adinserter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.KeyEvent

class AdSchedulerService : Service() {

    companion object {
        const val ACTION_START = "ACTION_START"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_AD_FINISHED = "ACTION_AD_FINISHED"

        // Thời gian chờ giữa các lần chèn quảng cáo: 3 phút (chỉ bắt đầu đếm SAU KHI clip QC trước phát xong hoàn toàn)
        private const val INTERVAL_MS = 3 * 60 * 1000L

        // Tự động kiểm tra và đồng bộ clip mới mỗi 30 phút
        private const val SYNC_INTERVAL_MS = 30 * 60 * 1000L

        private const val CHANNEL_ID = "clinic_ad_channel"
        private const val NOTIF_ID = 1001
    }

    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false

    // Cờ khóa trạng thái: đảm bảo KHÔNG BAO GIỜ chèn đè hoặc cắt ngang khi một clip quảng cáo đang phát
    private var isAdPlaying = false

    private val triggerAdRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!isRunning || isAdPlaying) return

            isAdPlaying = true
            // Hủy mọi lịch đếm cũ trong lúc đang phát quảng cáo
            handler.removeCallbacks(this)

            // 1. Tạm dừng SmartTube
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)

            // 2. Mở màn hình phát 1 clip quảng cáo ngẫu nhiên (phát trọn vẹn đến hết file)
            val adIntent = Intent(this@AdSchedulerService, AdPlayerActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            startActivity(adIntent)
        }
    }

    private val periodicSyncRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            // Chỉ đồng bộ khi không có clip nào đang phát để tránh xung đột file đang đọc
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
                isAdPlaying = false
                handler.removeCallbacksAndMessages(null)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_AD_FINISHED -> {
                isAdPlaying = false
                if (isRunning) {
                    // Đợi 600ms để SmartTube quay lại tiêu điểm rồi bấm PLAY tiếp đúng giây đang dừng
                    handler.postDelayed({
                        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                        // Chỉ bắt đầu đếm lại 3 phút MỚI sau khi SmartTube đã chạy tiếp
                        scheduleNextAd()
                    }, 600L)
                }
            }

            else -> {
                startForegroundSafe()
                if (!isRunning) {
                    isRunning = true
                    isAdPlaying = false
                    scheduleNextAd()
                    handler.removeCallbacks(periodicSyncRunnable)
                    handler.post(periodicSyncRunnable)
                }
            }
        }
        return START_STICKY
    }

    private fun scheduleNextAd() {
        if (isAdPlaying) return
        handler.removeCallbacks(triggerAdRunnable)
        handler.postDelayed(triggerAdRunnable, INTERVAL_MS)
    }

    private fun sendMediaKey(keyCode: Int) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun startForegroundSafe() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Clinic Ad Scheduler",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Clinic Ad Inserter đang chạy")
            .setContentText("Mỗi 3 phút phát hết 1 clip QC ngẫu nhiên")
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
        isAdPlaying = false
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
