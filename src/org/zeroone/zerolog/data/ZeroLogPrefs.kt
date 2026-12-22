/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.data

import android.content.Context
import androidx.compose.runtime.Immutable

@Immutable
data class AutomationConfig(
    val blackboxEnabled: Boolean = false,
    val blackboxWindowSec: Int = 120,
    val crashSafeEnabled: Boolean = false,
    val crashWatcherEnabled: Boolean = false,
    val callTriggerEnabled: Boolean = false,
    val appTriggerEnabled: Boolean = false,
    val appTriggerPackages: Set<String> = emptySet(),
    val powerThermalTriggerEnabled: Boolean = false,
    val privacyScrubEnabled: Boolean = false,
) {
    val anyBackgroundAutomationEnabled: Boolean
        get() = blackboxEnabled ||
            crashSafeEnabled ||
            crashWatcherEnabled ||
            callTriggerEnabled ||
            (appTriggerEnabled && appTriggerPackages.isNotEmpty()) ||
            powerThermalTriggerEnabled
}

object ZeroLogPrefs {
    private const val PREF_NAME = "zerolog_prefs"
    private const val KEY_BLACKBOX_ENABLED = "blackbox_enabled"
    private const val KEY_BLACKBOX_WINDOW_SEC = "blackbox_window_sec"
    private const val KEY_CRASH_SAFE = "crash_safe"
    private const val KEY_CRASH_WATCHER = "crash_watcher"
    private const val KEY_CALL_TRIGGER = "call_trigger"
    private const val KEY_APP_TRIGGER = "app_trigger"
    private const val KEY_APP_TRIGGER_PKGS = "app_trigger_pkgs"
    private const val KEY_POWER_THERMAL_TRIGGER = "power_thermal_trigger"
    private const val KEY_PRIVACY_SCRUB = "privacy_scrub"

    fun load(context: Context): AutomationConfig {
        val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return AutomationConfig(
            blackboxEnabled = sp.getBoolean(KEY_BLACKBOX_ENABLED, false),
            blackboxWindowSec = sp.getInt(KEY_BLACKBOX_WINDOW_SEC, 120).coerceIn(60, 300),
            crashSafeEnabled = sp.getBoolean(KEY_CRASH_SAFE, false),
            crashWatcherEnabled = sp.getBoolean(KEY_CRASH_WATCHER, false),
            callTriggerEnabled = sp.getBoolean(KEY_CALL_TRIGGER, false),
            appTriggerEnabled = sp.getBoolean(KEY_APP_TRIGGER, false),
            appTriggerPackages = sp.getStringSet(KEY_APP_TRIGGER_PKGS, emptySet()).orEmpty().toSet(),
            powerThermalTriggerEnabled = sp.getBoolean(KEY_POWER_THERMAL_TRIGGER, false),
            privacyScrubEnabled = sp.getBoolean(KEY_PRIVACY_SCRUB, false),
        )
    }

    fun save(context: Context, config: AutomationConfig) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_BLACKBOX_ENABLED, config.blackboxEnabled)
            .putInt(KEY_BLACKBOX_WINDOW_SEC, config.blackboxWindowSec)
            .putBoolean(KEY_CRASH_SAFE, config.crashSafeEnabled)
            .putBoolean(KEY_CRASH_WATCHER, config.crashWatcherEnabled)
            .putBoolean(KEY_CALL_TRIGGER, config.callTriggerEnabled)
            .putBoolean(KEY_APP_TRIGGER, config.appTriggerEnabled)
            .putStringSet(KEY_APP_TRIGGER_PKGS, config.appTriggerPackages)
            .putBoolean(KEY_POWER_THERMAL_TRIGGER, config.powerThermalTriggerEnabled)
            .putBoolean(KEY_PRIVACY_SCRUB, config.privacyScrubEnabled)
            .apply()
    }
}
