/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.zeroone.zerolog.R
import org.zeroone.zerolog.service.LogRecorderService

class ZeroLogTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val recording = LogRecorderService.status.value.isRecording
        if (recording) {
            LogRecorderService.stop(this)
        } else {
            LogRecorderService.start(this)
        }
        syncTile(!recording)
    }

    private fun syncTile(forceActive: Boolean? = null) {
        val tile = qsTile ?: return
        val active = forceActive ?: LogRecorderService.status.value.isRecording
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label)
        tile.subtitle = getString(
            if (active) R.string.tile_subtitle_recording else R.string.tile_subtitle_idle
        )
        tile.updateTile()
    }
}
