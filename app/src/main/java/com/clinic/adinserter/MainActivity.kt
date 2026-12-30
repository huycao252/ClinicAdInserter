package com.clinic.adinserter

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var urlInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#121826"))
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(70, 40, 70, 40)
        }

        val title = TextView(this).apply {
            text = "CLINIC AD INSERTER (V1.3 - FULL CLIP)"
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        }

        statusText = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#A0C4FF"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }

        val urlLabel = TextView(this).apply {
            text = "Link file danh sách quảng cáo (ads.json):"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        urlInput = EditText(this).apply {
            setText(AdSyncManager.getSyncUrl(this@MainActivity))
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(20, 16, 20, 16)
            textSize = 15f
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 8, 0, 16)
            }
        }

        val btnSyncNow = createButton("1. LƯU LINK & ĐỒNG BỘ CLIP NGAY") {
            AdSyncManager.setSyncUrl(this, urlInput.text.toString())
            Toast.makeText(this, "Đang tải danh sách clip quảng cáo...", Toast.LENGTH_SHORT).show()
            AdSyncManager.syncAsync(this) { msg ->
                runOnUiThread {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    updateStatus()
                }
            }
        }

        val btnOverlay = createButton("2. Cấp quyền hiển thị đè lên SmartTube") {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Đã bật quyền hiển thị trên ứng dụng khác!", Toast.LENGTH_SHORT).show()
            }
        }

        val btnNotif = createButton("3. Cấp quyền thông báo (Android 13+)") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            } else {
                Toast.makeText(this, "Phiên bản TV này không cần cấp thêm quyền thông báo.", Toast.LENGTH_SHORT).show()
            }
        }

        val btnStart = createButton("4. BẮT ĐẦU CHẠY NGẦM (Mỗi 3 phút phát hết 1 QC ngẫu nhiên)") {
            AdSyncManager.setSyncUrl(this, urlInput.text.toString())
            val intent = Intent(this, AdSchedulerService::class.java).apply {
                action = AdSchedulerService.ACTION_START
            }
            startForegroundService(intent)
            Toast.makeText(this, "Đã bật! Hãy mở SmartTube phát playlist chính.", Toast.LENGTH_LONG).show()
            updateStatus()
        }

        val btnTest = createButton("5. Chạy thử 1 clip ngẫu nhiên NGAY") {
            val testIntent = Intent(this, AdPlayerActivity::class.java).apply {
                putExtra(AdPlayerActivity.EXTRA_IS_TEST, true)
            }
            startActivity(testIntent)
        }

        val btnStop = createButton("6. DỪNG CHẠY NGẦM") {
            val intent = Intent(this, AdSchedulerService::class.java).apply {
                action = AdSchedulerService.ACTION_STOP
            }
            startService(intent)
            Toast.makeText(this, "Đã dừng dịch vụ chèn quảng cáo.", Toast.LENGTH_SHORT).show()
            updateStatus()
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(urlLabel)
        layout.addView(urlInput)
        layout.addView(btnSyncNow)
        layout.addView(btnOverlay)
        layout.addView(btnNotif)
        layout.addView(btnStart)
        layout.addView(btnTest)
        layout.addView(btnStop)

        scrollView.addView(layout)
        setContentView(scrollView)
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun createButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 16f
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 8, 0, 8)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun updateStatus() {
        val adDir = AdSyncManager.getAdDirectory(this)
        val count = adDir.listFiles { f -> f.isFile && f.extension.equals("mp4", ignoreCase = true) }?.size ?: 0
        val overlayOk = if (Settings.canDrawOverlays(this)) "ĐÃ BẬT" else "CHƯA BẬT"
        val lastSync = AdSyncManager.getLastSyncStatus(this)

        statusText.text = "Số clip đã tải trên TV: $count file MP4 | Quyền hiển thị đè: $overlayOk\n" +
                "Phát hết trọn vẹn từng clip (mọi độ dài) | Đồng bộ: $lastSync"
    }
}
