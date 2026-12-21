/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import org.zeroone.zerolog.R
import org.zeroone.zerolog.data.ZeroLogPrefs
import org.zeroone.zerolog.service.ZeroLogAutomationService

/**
 * Quick Settings tile for 1-tap Blackbox Rolling Buffer dump ("Save Last 2m").
 * If Blackbox isn't running yet, dumps the recent logcat tail + dmesg immediately anyway.
 */
class BlackboxTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val cfg = ZeroLogPrefs.load(this)
        ZeroLogAutomationService.dumpBlackboxNow(this)
        Toast.makeText(
            this,
            "ZeroLog: saving last ${cfg.blackboxWindowSec}s + dmesg…",
            Toast.LENGTH_SHORT,
        ).show()
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val cfg = ZeroLogPrefs.load(this)
        val active = cfg.blackboxEnabled && ZeroLogAutomationService.runtimeStatus.value.running
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_blackbox_label)
        tile.subtitle = if (active) {
            "Tap to save ${cfg.blackboxWindowSec}s"
        } else {
            getString(R.string.tile_blackbox_subtitle_idle)
        }
        tile.updateTile()
    }
}
