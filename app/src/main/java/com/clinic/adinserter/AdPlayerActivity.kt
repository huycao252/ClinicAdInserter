package com.clinic.adinserter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class AdPlayerActivity : Activity() {

    companion object {
        const val EXTRA_IS_TEST = "extra_is_test"
        private const val PREF_NAME = "clinic_ad_prefs"
        private const val KEY_LAST_FILE = "last_played_ad_file"

        // Nếu file bị lỗi không thể nạp (prepare) trong 15 giây thì tự thoát về SmartTube
        private const val PREPARE_TIMEOUT_MS = 15_000L
        // Cộng thêm 15 giây dự phòng vào độ dài thực tế của video để chống treo vô hạn mà KHÔNG BAO GIỜ cắt sớm
        private const val WATCHDOG_EXTRA_BUFFER_MS = 15_000L
    }

    private var player: ExoPlayer? = null
    private var hasFinished = false
    private var isTestMode = false
    private val watchdogHandler = Handler(Looper.getMainLooper())

    private val safetyTimeoutRunnable = Runnable {
        // Chỉ kích hoạt nếu trình phát bị treo bất thường vượt quá độ dài thực tế của clip
        finishAndNotifyService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isTestMode = intent.getBooleanExtra(EXTRA_IS_TEST, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val playerView = PlayerView(this).apply {
            useController = false
            setBackgroundColor(Color.BLACK)
        }
        setContentView(playerView)

        val adDir = AdSyncManager.getAdDirectory(this)
        val adFiles = adDir.listFiles { file ->
            file.isFile && file.extension.equals("mp4", ignoreCase = true) && file.length() > 0L
        }?.toList()

        if (adFiles.isNullOrEmpty()) {
            finishAndNotifyService()
            return
        }

        // Chọn ngẫu nhiên 1 clip (tránh lặp lại đúng clip vừa phát ở lần trước nếu có >= 2 clip)
        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val lastFileName = prefs.getString(KEY_LAST_FILE, null)
        val candidates = if (adFiles.size > 1 && lastFileName != null) {
            adFiles.filter { it.name != lastFileName }.ifEmpty { adFiles }
        } else {
            adFiles
        }

        val selectedFile = candidates.random()
        prefs.edit().putString(KEY_LAST_FILE, selectedFile.name).apply()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        // Đặt giới hạn chờ nạp video ban đầu (15 giây)
        watchdogHandler.postDelayed(safetyTimeoutRunnable, PREPARE_TIMEOUT_MS)

        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(audioAttributes, true)
            repeatMode = Player.REPEAT_MODE_OFF
            setMediaItem(MediaItem.fromUri(Uri.fromFile(selectedFile)))

            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    when (state) {
                        Player.STATE_READY -> {
                            // Đọc độ dài THỰC TẾ của clip vừa chọn (dù 10 giây, 45 giây hay 5 phút)
                            val realDurationMs = duration
                            watchdogHandler.removeCallbacks(safetyTimeoutRunnable)
                            if (realDurationMs != C.TIME_UNSET && realDurationMs > 0L) {
                                // Chỉ đặt bảo vệ chống treo = đúng độ dài thật của clip + 15 giây dự phòng
                                watchdogHandler.postDelayed(
                                    safetyTimeoutRunnable,
                                    realDurationMs + WATCHDOG_EXTRA_BUFFER_MS
                                )
                            }
                        }

                        Player.STATE_ENDED -> {
                            // Clip đã phát hết trọn vẹn khung hình cuối cùng -> lập tức quay về SmartTube
                            finishAndNotifyService()
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    // Nếu 1 file MP4 bị lỗi codec hoặc tải lỗi -> bỏ qua ngay, quay về SmartTube không bị kẹt màn đen
                    finishAndNotifyService()
                }
            })

            playerView.player = this
            prepare()
            play()
        }
    }

    private fun finishAndNotifyService() {
        if (hasFinished) return
        hasFinished = true

        watchdogHandler.removeCallbacksAndMessages(null)
        player?.release()
        player = null

        if (!isTestMode) {
            val serviceIntent = Intent(this, AdSchedulerService::class.java).apply {
                action = AdSchedulerService.ACTION_AD_FINISHED
            }
            startService(serviceIntent)
        }
        finishAndRemoveTask()
    }

    override fun onDestroy() {
        // Đảm bảo kể cả khi người dùng bấm nút Back trên remote để bỏ qua QC,
        // SmartTube vẫn được phát tiếp và bộ đếm 3 phút vẫn chạy lại bình thường
        if (!hasFinished) {
            finishAndNotifyService()
        }
        super.onDestroy()
    }
}
