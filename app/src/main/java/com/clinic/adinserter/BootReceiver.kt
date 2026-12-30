package com.clinic.adinserter

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val serviceIntent = Intent(context, AdSchedulerService::class.java).apply {
                action = AdSchedulerService.ACTION_START
            }
            context.startForegroundService(serviceIntent)
        }
    }
}
