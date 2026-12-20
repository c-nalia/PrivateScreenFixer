package com.privatescreenfixer.app.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.privatescreenfixer.app.overlay.OverlayEngine
import com.privatescreenfixer.app.storage.ConfigRepository

/**
 * Quick Settings Tile in the Android pull-down notification shade for 1-tap toggle.
 */
class QuickToggleTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val repo = ConfigRepository.getInstance(this)
        val engine = OverlayEngine.getInstance(this)
        if (!engine.canDrawOverlay()) {
            refreshTileState()
            return
        }

        val current = repo.getConfig()
        val nextEnabled = !current.settings.overlayEnabled
        repo.updateSettings(current.settings.copy(overlayEnabled = nextEnabled))
        OverlayForegroundService.syncServiceState(this)
        refreshTileState()
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val repo = ConfigRepository.getInstance(this)
        val engine = OverlayEngine.getInstance(this)
        val enabled = repo.getConfig().settings.overlayEnabled && engine.canDrawOverlay()
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
