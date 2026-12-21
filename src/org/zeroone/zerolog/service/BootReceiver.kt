/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.zeroone.zerolog.data.ZeroLogPrefs

/**
 * Restores ZeroLog's Blackbox rolling buffer / auto-capture watchers after reboot ONLY
 * when the user explicitly left at least one automation feature enabled.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (ZeroLogPrefs.load(context).anyBackgroundAutomationEnabled) {
            ZeroLogAutomationService.sync(context)
        }
    }
}
