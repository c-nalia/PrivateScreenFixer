package com.privatescreenfixer.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.privatescreenfixer.app.overlay.OverlayEngine
import com.privatescreenfixer.app.service.OverlayForegroundService
import com.privatescreenfixer.app.storage.ConfigRepository

/**
 * Automatically restores the overlay service after device reboot if enabled by the user.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            val cfg = ConfigRepository.getInstance(context).getConfig()
            if (cfg.settings.overlayEnabled && cfg.settings.startOnBoot &&
                OverlayEngine.getInstance(context).canDrawOverlay()
            ) {
                OverlayForegroundService.syncServiceState(context)
            }
        }
    }
}
