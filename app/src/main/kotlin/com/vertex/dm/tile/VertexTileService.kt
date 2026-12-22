package com.vertex.dm.tile

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.service.download.DownloadService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Quick Settings tile: toggles Pause All / Resume All with a label that
 * reflects whether downloads are running. Enabled only while downloads exist.
 *
 * The engine progress map is a synchronous StateFlow snapshot — no blocking
 * call is ever made on the main thread here.
 */
@AndroidEntryPoint
class VertexTileService : TileService() {

    @Inject lateinit var engine: DownloadEngine

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val anyActive = engine.progress.value.values.any { it.status.isActive }
        val intent = DownloadService.startIntent(this).setAction(
            if (anyActive) {
                com.vertex.dm.service.download.DownloadServiceCommands.ACTION_PAUSE_ALL
            } else {
                com.vertex.dm.service.download.DownloadServiceCommands.ACTION_RESUME_ALL
            },
        )
        runCatching { startForegroundService(intent) }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val snapshot = engine.progress.value
        val anyActive = snapshot.values.any { it.status.isActive }
        tile.state = if (snapshot.isEmpty()) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        // Tile subtitle requires API 29+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (anyActive) {
                getString(com.vertex.dm.service.download.R.string.tile_action_pause_all)
            } else {
                getString(com.vertex.dm.service.download.R.string.tile_action_resume_all)
            }
        }
        tile.updateTile()
    }
}
