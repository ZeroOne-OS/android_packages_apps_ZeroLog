/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.zeroone.support.expressive.FieldStatement
import org.zeroone.support.expressive.FieldTone
import org.zeroone.support.expressive.LocalField
import org.zeroone.support.expressive.NAV_BAR_ROOM
import org.zeroone.support.expressive.Section
import org.zeroone.support.expressive.SectionNote
import org.zeroone.support.expressive.SectionTitle
import org.zeroone.support.expressive.ZeroMark
import org.zeroone.support.expressive.ZeroOneBarButton
import org.zeroone.support.expressive.ZeroOneChips
import org.zeroone.support.expressive.ZeroOnePage
import org.zeroone.support.expressive.ZeroOneRow
import org.zeroone.support.expressive.ZeroOneSegments
import org.zeroone.support.expressive.ZeroOneSwitchRow
import org.zeroone.support.expressive.rememberGrounds
import org.zeroone.support.expressive.rememberUndoable
import org.zeroone.zerolog.data.DiagnosticPresets
import org.zeroone.zerolog.data.DropboxCategory
import org.zeroone.zerolog.data.DropboxRecord
import org.zeroone.zerolog.data.LogLevel
import org.zeroone.zerolog.data.SavedCaptureFile
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.ui.KernelFilterMode
import org.zeroone.zerolog.ui.ZeroLogViewModel
import org.zeroone.zerolog.ui.theme.SereneTheme
import org.zeroone.zerolog.ui.theme.logLevelColor
import org.zeroone.zerolog.ui.theme.syslogLevelColor

/*
 * The four tabs. Each says in one sentence how things are and has the one or two buttons that
 * matter now; the long lists are pages of their own.
 */

private const val EVERYTHING = "everything"

/** As much as a tab shows of a log; the rest is on its page. */
private const val SHOWN_LINES = 7

/** A recording long enough for a bug report fills the mark. */
private const val FULL_RECORDING_S = 300f

@Composable
private fun TabPage(
    tone: FieldTone,
    onBack: (() -> Unit)?,
    title: String,
    text: String,
    mark: Float,
    markDescription: String,
    buttons: @Composable ColumnScope.() -> Unit = {},
    onRefresh: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) = ZeroOnePage(
    title = "ZeroLog",
    onBack = onBack,
    tone = tone,
    hero = {
        FieldStatement(title = title, text = text) {
            LocalField.current?.let {
                ZeroMark(mark, it, Modifier.width(92.dp), description = markDescription)
            }
        }
        buttons()
    },
    bottomPadding = NAV_BAR_ROOM,
    actions = {
        if (onRefresh != null) ZeroOneBarButton(Icons.Rounded.Refresh, "Refresh", onClick = onRefresh)
    },
    content = content,
)

/** The two buttons on a field: what to do now, and the other thing one may want. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldButtons(main: String, onMain: () -> Unit, second: String, onSecond: () -> Unit, busy: Boolean = false) {
    val field = LocalField.current
    FlowRow(
        modifier = Modifier.padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Button(
            onClick = onMain,
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(
                containerColor = field?.content ?: MaterialTheme.colorScheme.primary,
                contentColor = field?.container ?: MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
            }
            Text(main)
        }
        OutlinedButton(
            onClick = onSecond,
            enabled = !busy,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = field?.content ?: MaterialTheme.colorScheme.primary,
            ),
        ) { Text(second) }
    }
}

/** A few lines of a log: the level, where it comes from, and what it says. */
@Composable
private fun LogLines(lines: List<Triple<String, String, Color>>, empty: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (lines.isEmpty()) {
            Text(empty, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        lines.forEach { (from, message, color) ->
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(from) }
                    append("  ")
                    append(message)
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// --- Log ----------------------------------------------------------------------------------------

@Composable
fun LogTab(viewModel: ZeroLogViewModel, onBack: (() -> Unit)?, onOpenLog: () -> Unit) {
    val state by viewModel.logcat.collectAsStateWithLifecycle()
    val recording by viewModel.recordingStatus.collectAsStateWithLifecycle()
    val config by viewModel.automationConfig.collectAsStateWithLifecycle()
    val serene = SereneTheme.palette
    val seconds by produceState(0L, recording.isRecording, recording.startedAtMs) {
        while (recording.isRecording) {
            value = (System.currentTimeMillis() - recording.startedAtMs).coerceAtLeast(0) / 1000
            delay(1000)
        }
        value = 0
    }
    val time = DateUtils.formatElapsedTime(seconds)

    TabPage(
        tone = if (recording.isRecording) FieldTone.HOT else FieldTone.NEUTRAL,
        onBack = onBack,
        title = if (recording.isRecording) "Recording, $time" else "Ready to record",
        text = if (recording.isRecording) {
            "Now do the thing that goes wrong, then stop. " +
                SystemDiagnosticsRepository.formatFileSize(recording.bytesCaptured) + " so far."
        } else {
            "Start, make the problem happen, then stop."
        },
        mark = if (recording.isRecording) (seconds / FULL_RECORDING_S).coerceIn(0.03f, 1f) else 0f,
        markDescription = if (recording.isRecording) "Recorded $time" else "Not recording",
        buttons = {
            FieldButtons(
                main = if (recording.isRecording) "Stop and save" else "Record",
                onMain = { viewModel.toggleBackgroundRecording() },
                second = if (recording.isRecording) "Drop a marker" else "Save the last minutes",
                onSecond = {
                    if (recording.isRecording) viewModel.dropMarker("manual") else viewModel.dumpBlackboxNow()
                },
            )
        },
    ) {
        item(key = "kind") {
            Column {
                SectionTitle("What went wrong?")
                ZeroOneChips(
                    options = listOf(EVERYTHING to "Everything") + DiagnosticPresets.ALL.map { it.id to it.title },
                    selected = state.activePresetId ?: EVERYTHING,
                    ground = rememberGrounds().row,
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) { id ->
                    val preset = DiagnosticPresets.ALL.firstOrNull { it.id == id }
                    // Applying the preset in use again takes it off
                    if (preset != null) {
                        if (state.activePresetId != id) viewModel.applyDiagnosticPreset(preset)
                    } else {
                        DiagnosticPresets.ALL.firstOrNull { it.id == state.activePresetId }
                            ?.let { viewModel.applyDiagnosticPreset(it) }
                    }
                }
                SectionNote(
                    DiagnosticPresets.ALL.firstOrNull { it.id == state.activePresetId }?.subtitle
                        ?: "Records every part of the system you have picked in the full log.",
                )
            }
        }
        item(key = "live") {
            Section("Live log") {
                ZeroOneSegments(
                    options = listOf(
                        LogLevel.VERBOSE to "All",
                        LogLevel.INFO to "Info",
                        LogLevel.WARN to "Warn",
                        LogLevel.ERROR to "Error",
                    ),
                    selected = if (state.minLevel == LogLevel.DEBUG) LogLevel.VERBOSE else state.minLevel,
                    modifier = Modifier.padding(12.dp),
                ) { viewModel.setMinLevel(it) }
                val lines = remember(state.entries, state.minLevel, state.isPaused) {
                    val last = ArrayList<Triple<String, String, Color>>(SHOWN_LINES)
                    for (i in state.entries.indices.reversed()) {
                        val entry = state.entries[i]
                        if (entry.level.rank < state.minLevel.rank) continue
                        last += Triple("${entry.level.code} ${entry.tag}", entry.message, logLevelColor(entry.level, serene.isDark))
                        if (last.size == SHOWN_LINES) break
                    }
                    last.reversed()
                }
                LogLines(lines, "Waiting for the first lines")
                ZeroOneRow(
                    title = "Open the full log",
                    summary = "Search, filters, pins and single apps",
                    icon = Icons.Rounded.Subject,
                    onClick = onOpenLog,
                )
            }
        }
        if (!config.blackboxEnabled) {
            item(key = "blackbox_hint") {
                SectionNote("Turn on Blackbox under System to always have the last minutes in memory.")
            }
        }
    }
}

// --- Kernel -------------------------------------------------------------------------------------

@Composable
fun KernelTab(viewModel: ZeroLogViewModel, onBack: (() -> Unit)?, onOpenLog: () -> Unit) {
    val state by viewModel.kernel.collectAsStateWithLifecycle()
    val serene = SereneTheme.palette
    var showInfo by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    val warnings = remember(state.lines) { state.lines.count { it.isErrorOrWarn } }
    val denials = remember(state.lines) { state.lines.count { it.isAvcDenial } }
    // "Linux version 6.12.85-android16 (build@host) ..." is mostly noise
    val version = remember(state.info.version) {
        state.info.version.removePrefix("Linux version ").substringBefore(' ').substringBefore('-').ifEmpty { "Kernel" }
    }
    val enforcing = state.info.selinuxStatus == "Enforcing"

    TabPage(
        tone = if (state.info.selinuxStatus == "Permissive") FieldTone.WARM else FieldTone.NEUTRAL,
        onBack = onBack,
        title = if (version == "Kernel") "Kernel" else "Kernel $version",
        text = if (state.isLoading) {
            "Reading the kernel log."
        } else {
            "SELinux is ${state.info.selinuxStatus}. $warnings warnings and errors" +
                (if (denials > 0) ", $denials denials" else "") + " in the log."
        },
        mark = if (enforcing) 1f else 0f,
        markDescription = "SELinux ${state.info.selinuxStatus}",
        onRefresh = { viewModel.refreshKernel() },
    ) {
        item(key = "kernel_log") {
            Section("Kernel log") {
                ZeroOneSegments(
                    options = KernelFilterMode.entries.map { it to it.label },
                    selected = state.filterMode,
                    modifier = Modifier.padding(12.dp),
                ) { viewModel.setKernelFilterMode(it) }
                val lines = remember(state.lines, state.filterMode) {
                    state.lines.filter {
                        when (state.filterMode) {
                            KernelFilterMode.ALL -> true
                            KernelFilterMode.WARN_ERR -> it.isErrorOrWarn
                            KernelFilterMode.AVC -> it.isAvcDenial
                        }
                    }.takeLast(SHOWN_LINES).map {
                        Triple(it.timestamp, it.message, syslogLevelColor(it.syslogLevel, serene.isDark))
                    }
                }
                LogLines(lines, if (state.isLoading) "Reading the kernel log" else "Nothing here")
                ZeroOneRow(
                    title = "Open the full log",
                    summary = "Search and follow it live",
                    icon = Icons.Rounded.Subject,
                    onClick = onOpenLog,
                )
            }
        }
        item(key = "kernel_more") {
            Section("Kernel") {
                ZeroOneRow(
                    title = "Kernel diagnostics",
                    summary = "Command line, thermal zones and ${state.info.modules.size} modules",
                    icon = Icons.Rounded.Memory,
                    onClick = { showInfo = true },
                )
                ZeroOneRow(
                    title = "SELinux audit2allow",
                    summary = "Turns denials into rules",
                    icon = Icons.Rounded.Policy,
                    onClick = { showRules = true },
                )
                ZeroOneRow(title = "Up for", value = state.info.uptimeFormatted)
                ZeroOneRow(title = "Memory", value = state.info.memSummary)
                ZeroOneRow(title = "Read by", value = if (state.info.daemonOnline) "zerologd" else "logd")
            }
        }
    }
    if (showInfo) KernelInfoSheet(viewModel) { showInfo = false }
    if (showRules) AuditRulesSheet(viewModel) { showRules = false }
}

// --- Crashes ------------------------------------------------------------------------------------

private fun recordIcon(category: DropboxCategory): ImageVector = when (category) {
    DropboxCategory.LAST_KMSG -> Icons.Rounded.RestartAlt
    DropboxCategory.ANR -> Icons.Rounded.HourglassBottom
    DropboxCategory.AUDIT -> Icons.Rounded.Policy
    DropboxCategory.CRASH, DropboxCategory.TOMBSTONE -> Icons.Rounded.BugReport
    else -> Icons.Rounded.Description
}

@Composable
fun CrashTab(viewModel: ZeroLogViewModel, onBack: (() -> Unit)?) {
    val state by viewModel.vault.collectAsStateWithLifecycle()
    val system by viewModel.system.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf<DropboxRecord?>(null) }
    val shown = remember(state.records, state.category) {
        state.records.filter { state.category == DropboxCategory.ALL || it.category == state.category }
    }
    val count = state.records.size

    TabPage(
        tone = FieldTone.NEUTRAL,
        onBack = onBack,
        title = when {
            state.isLoading && count == 0 -> "Looking"
            count == 0 -> "No crashes"
            count == 1 -> "1 thing saved"
            else -> "$count things saved"
        },
        text = if (count == 0 && !state.isLoading) {
            "Nothing went wrong lately."
        } else {
            "Kept by Android, also from before a restart."
        },
        mark = if (count == 0) 0f else 1f,
        markDescription = "$count records",
        onRefresh = {
            viewModel.refreshVault()
            viewModel.refreshSavedExports()
        },
    ) {
        item(key = "captures") { SavedCaptures(viewModel, system.savedExports) }
        item(key = "kinds") {
            Column {
                SectionTitle("Saved by the system")
                ZeroOneChips(
                    options = DropboxCategory.entries.map { it to it.label },
                    selected = state.category,
                    ground = rememberGrounds().row,
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) { viewModel.setVaultCategory(it) }
            }
        }
        when {
            state.isLoading && count == 0 -> item(key = "loading") {
                CircularProgressIndicator(Modifier.padding(24.dp))
            }
            shown.isEmpty() -> item(key = "none") {
                SectionNote("No crashes, freezes or restarts found. That is good news.")
            }
            else -> item(key = "records") {
                Section(title = null) {
                    shown.take(MAX_RECORDS).forEach { record ->
                        ZeroOneRow(
                            title = record.tag,
                            summary = SystemDiagnosticsRepository.formatTimestamp(record.timestampMs) + "\n" +
                                record.preview.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(120),
                            icon = recordIcon(record.category),
                            onClick = { open = record },
                        )
                    }
                }
            }
        }
        if (shown.size > MAX_RECORDS) {
            item(key = "more") { SectionNote("The newest $MAX_RECORDS of ${shown.size}.") }
        }
    }
    open?.let { CrashRecordSheet(viewModel, it) { open = null } }
}

private const val MAX_RECORDS = 60

/** What ZeroLog has saved to Downloads/ZeroLog. */
@Composable
private fun SavedCaptures(viewModel: ZeroLogViewModel, files: List<SavedCaptureFile>) {
    var deleting by remember { mutableStateOf<SavedCaptureFile?>(null) }
    deleting?.let { file ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this capture?") },
            text = { Text("${file.name} is removed from Downloads/ZeroLog. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteExport(file.path)
                        deleting = null
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
        )
    }
    Column {
        SectionTitle("Saved captures")
        if (files.isEmpty()) {
            SectionNote("None yet. Start a recording, or make a bundle under System.")
            return@Column
        }
        Section(title = null) {
            files.take(MAX_RECORDS).forEach { file ->
                ZeroOneRow(
                    title = file.name,
                    summary = SystemDiagnosticsRepository.formatFileSize(file.sizeBytes) + " · " +
                        SystemDiagnosticsRepository.formatTimestamp(file.lastModifiedMs),
                    icon = Icons.Rounded.Description,
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share", tint = MaterialTheme.colorScheme.primary)
                            IconButton(onClick = { deleting = file }) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Delete ${file.name}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    onClick = { viewModel.shareExistingExport(file.path) },
                )
            }
        }
    }
}

// --- System -------------------------------------------------------------------------------------

@Composable
private fun Toggle(title: String, text: String, icon: ImageVector, on: Boolean, onChange: (Boolean) -> Unit) =
    ZeroOneSwitchRow(
        title = title,
        summary = text,
        icon = icon,
        checked = on,
        onCheckedChange = rememberUndoable(on, { "$title: " + if (it) "On" else "Off" }, onChange),
    )

@Composable
fun SystemTab(viewModel: ZeroLogViewModel, onBack: (() -> Unit)?, onOpenDumpsys: () -> Unit, onOpenProps: () -> Unit) {
    val config by viewModel.automationConfig.collectAsStateWithLifecycle()
    val runtime by viewModel.automationRuntime.collectAsStateWithLifecycle()
    val pill by viewModel.floatingOverlayVisible.collectAsStateWithLifecycle()
    val state by viewModel.system.collectAsStateWithLifecycle()
    var pickApps by remember { mutableStateOf(false) }
    val minutes = config.blackboxWindowSec / 60

    TabPage(
        tone = FieldTone.NEUTRAL,
        onBack = onBack,
        title = if (config.crashWatcherEnabled) "Watching for crashes" else "Not watching",
        text = if (config.blackboxEnabled) {
            "The last $minutes minutes are always in memory, ${runtime.blackboxBufferedLines} lines now."
        } else {
            "Turn on Blackbox to save a problem after it has happened."
        },
        mark = listOf(
            config.crashWatcherEnabled, config.callTriggerEnabled, config.appTriggerEnabled,
            config.powerThermalTriggerEnabled, config.blackboxEnabled,
        ).count { it } / 5f,
        markDescription = "How much is recorded by itself",
        buttons = {
            FieldButtons(
                main = if (state.exportingBundle) "Making the bundle" else "Share everything",
                onMain = { viewModel.generateDebugBundle(shareAfter = true) },
                second = "Save only",
                onSecond = { viewModel.generateDebugBundle(shareAfter = false) },
                busy = state.exportingBundle,
            )
        },
    ) {
        item(key = "auto") {
            Section("Records by itself") {
                Toggle(
                    "Crashes and freezes", "Saves the 60 seconds before it, with the kernel log",
                    Icons.Rounded.BugReport, config.crashWatcherEnabled, viewModel::setCrashWatcherEnabled,
                )
                Toggle(
                    "Calls", "Records while a call is running, internet calls too",
                    Icons.Rounded.Call, config.callTriggerEnabled, viewModel::setCallTriggerEnabled,
                )
                ZeroOneSwitchRow(
                    title = "When an app opens",
                    summary = when (config.appTriggerPackages.size) {
                        0 -> "No app chosen yet"
                        1 -> "1 app chosen"
                        else -> "${config.appTriggerPackages.size} apps chosen"
                    },
                    icon = Icons.Rounded.Apps,
                    checked = config.appTriggerEnabled,
                    onCheckedChange = rememberUndoable(
                        config.appTriggerEnabled,
                        { "When an app opens: " + if (it) "On" else "Off" },
                        viewModel::setAppTriggerEnabled,
                    ),
                    onOpen = {
                        viewModel.loadInstalledAppsIfNeeded()
                        pickApps = true
                    },
                )
                Toggle(
                    "Charging and severe heat", "45 seconds, with battery and thermal data",
                    Icons.Rounded.Thermostat, config.powerThermalTriggerEnabled, viewModel::setPowerThermalTriggerEnabled,
                )
                Toggle(
                    "Blackbox", "Keeps the last minutes in memory, to save after a problem",
                    Icons.Rounded.History, config.blackboxEnabled, viewModel::setBlackboxEnabled,
                )
                if (config.blackboxEnabled) {
                    ZeroOneSegments(
                        options = listOf(60 to "1 min", 120 to "2 min", 300 to "5 min"),
                        selected = config.blackboxWindowSec,
                        modifier = Modifier.padding(12.dp),
                    ) { viewModel.setBlackboxWindowSec(it) }
                }
            }
        }
        item(key = "safety") {
            Section("Safety") {
                Toggle(
                    "Keep the log through a crash",
                    if (config.crashSafeEnabled && runtime.crashSafeBytes > 0) {
                        SystemDiagnosticsRepository.formatFileSize(runtime.crashSafeBytes) +
                            " of at most 16 MB. After a sudden restart a report is in Crashes."
                    } else {
                        "Writes to the storage every second. Uses more battery, so only to catch a problem."
                    },
                    Icons.Rounded.SaveAlt, config.crashSafeEnabled, viewModel::setCrashSafeEnabled,
                )
                Toggle(
                    "Floating pill", "Record, mark and save over any app",
                    Icons.Rounded.PictureInPictureAlt, pill,
                ) { viewModel.toggleFloatingOverlay() }
                Toggle(
                    "Privacy scrubber", "Hides emails, IPs, Wi-Fi names, numbers and IMEI",
                    Icons.Rounded.PrivacyTip, config.privacyScrubEnabled, viewModel::setPrivacyScrubEnabled,
                )
            }
        }
        item(key = "report") {
            Section("For a bug report") {
                DiagnosticPresets.ALL.forEach { preset ->
                    val busy = state.exportingPresetId == preset.id
                    ZeroOneRow(
                        title = preset.title,
                        summary = if (busy) "Making the zip" else preset.subtitle,
                        icon = Icons.Rounded.Archive,
                        value = "Share",
                        enabled = state.exportingPresetId == null,
                        chevron = null,
                        onClick = { viewModel.exportPresetBundle(preset, shareAfter = true) },
                    )
                }
                ZeroOneRow(
                    title = "dumpsys",
                    summary = "What one system service knows",
                    icon = Icons.Rounded.Terminal,
                    onClick = onOpenDumpsys,
                )
                ZeroOneRow(
                    title = "getprop",
                    summary = "${state.props.size} system properties",
                    icon = Icons.Rounded.Tune,
                    onClick = onOpenProps,
                )
            }
        }
    }
    if (pickApps) WatchedAppsSheet(viewModel) { pickApps = false }
}
