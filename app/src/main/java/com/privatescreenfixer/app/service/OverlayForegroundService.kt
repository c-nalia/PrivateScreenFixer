package com.privatescreenfixer.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.privatescreenfixer.app.R
import com.privatescreenfixer.app.config.AppDefaults
import com.privatescreenfixer.app.model.FullConfiguration
import com.privatescreenfixer.app.overlay.FloatingCalibrator
import com.privatescreenfixer.app.overlay.OverlayEngine
import com.privatescreenfixer.app.storage.ConfigRepository
import com.privatescreenfixer.app.ui.MainActivity
import kotlin.math.roundToInt

/**
 * Lightweight Foreground Service keeping the screen-protector compensation spot active
 * and listening in real time to lock/unlock events (ACTION_USER_PRESENT, SCREEN_OFF, SCREEN_ON).
 */
class OverlayForegroundService : Service(), ConfigRepository.Listener {

    private lateinit var repository: ConfigRepository
    private lateinit var engine: OverlayEngine
    private var receiverRegistered = false

    private val lockAndScreenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    engine.hideImmediately()
                }
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT,
                Intent.ACTION_CONFIGURATION_CHANGED -> {
                    engine.refreshOverlay()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = ConfigRepository.getInstance(this)
        engine = OverlayEngine.getInstance(this)
        createNotificationChannel()
        registerLockScreenReceiver()
        engine.registerSystemObservers()
        repository.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_TEMP -> {
                if (engine.isTemporarilyPaused()) {
                    engine.clearTemporaryPause()
                } else {
                    engine.pauseTemporarily(AppDefaults.DEFAULT_PAUSE_SECONDS)
                }
            }
            ACTION_NEXT_PROFILE -> {
                repository.cycleNextProfile()
            }
            ACTION_STOP_OVERLAY -> {
                FloatingCalibrator.getInstance(this).dismiss(disableCrosshair = true)
                val cfg = repository.getConfig()
                repository.updateSettings(cfg.settings.copy(overlayEnabled = false))
                engine.hideImmediately()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val notification = buildNotification(repository.getConfig())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        engine.refreshOverlay()
        return START_STICKY
    }

    override fun onConfigurationChanged(config: FullConfiguration) {
        if (!config.settings.overlayEnabled) {
            engine.hideImmediately()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(config))
    }

    override fun onDestroy() {
        repository.removeListener(this)
        unregisterLockScreenReceiver()
        engine.unregisterSystemObservers()
        engine.hideImmediately()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerLockScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            lockAndScreenReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        receiverRegistered = true
    }

    private fun unregisterLockScreenReceiver() {
        if (!receiverRegistered) return
        runCatching { unregisterReceiver(lockAndScreenReceiver) }
        receiverRegistered = false
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantém a compensação do furo da película privativa ativa após desbloquear"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(config: FullConfiguration): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, OverlayForegroundService::class.java).setAction(ACTION_PAUSE_TEMP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val profileIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, OverlayForegroundService::class.java).setAction(ACTION_NEXT_PROFILE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            103,
            Intent(this, OverlayForegroundService::class.java).setAction(ACTION_STOP_OVERLAY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val activeProfileName = config.profiles
            .firstOrNull { it.id == config.settings.activeProfileId }
            ?.name ?: "Personalizado"
        val opacityInt = config.activeStyle.opacityPercent.roundToInt()

        val paused = engine.isTemporarilyPaused()
        val title = if (paused) {
            getString(R.string.notif_title_paused)
        } else {
            "$activeProfileName • Opacidade $opacityInt%"
        }
        val subtitle = if (paused) {
            "Toque em Retomar ou aguarde para usar o leitor digital"
        } else if (config.settings.onlyWhenUnlocked) {
            "Visível somente com celular desbloqueado"
        } else {
            "Compensação ativa em tempo real"
        }

        val pauseLabel = if (paused) "Retomar" else getString(R.string.notif_action_pause)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_spot)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, pauseLabel, pauseIntent)
            .addAction(0, getString(R.string.notif_action_next_profile), profileIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "psf_overlay_control"
        private const val NOTIFICATION_ID = 4201

        const val ACTION_START_OR_SYNC = "com.privatescreenfixer.app.action.START_OR_SYNC"
        const val ACTION_PAUSE_TEMP = "com.privatescreenfixer.app.action.PAUSE_TEMP"
        const val ACTION_NEXT_PROFILE = "com.privatescreenfixer.app.action.NEXT_PROFILE"
        const val ACTION_STOP_OVERLAY = "com.privatescreenfixer.app.action.STOP_OVERLAY"

        fun syncServiceState(context: Context) {
            val appCtx = context.applicationContext
            val config = ConfigRepository.getInstance(appCtx).getConfig()
            val engine = OverlayEngine.getInstance(appCtx)
            if (config.settings.overlayEnabled && engine.canDrawOverlay()) {
                val intent = Intent(appCtx, OverlayForegroundService::class.java).apply {
                    action = ACTION_START_OR_SYNC
                }
                ContextCompat.startForegroundService(appCtx, intent)
            } else {
                engine.hideImmediately()
                appCtx.stopService(Intent(appCtx, OverlayForegroundService::class.java))
            }
        }
    }
}
