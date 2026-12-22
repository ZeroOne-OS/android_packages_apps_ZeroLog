/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.zeroone.zerolog.data.DiagnosticPresets
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.ui.ZeroLogViewModel
import org.zeroone.zerolog.ui.theme.SereneTheme

@Composable
fun SystemScreen(viewModel: ZeroLogViewModel) {
    val serene = SereneTheme.palette
    var subTab by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
    ) {
        Spacer(Modifier.height(8.dp))

        Text(
            text = "Tools & Automation",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(Modifier.height(10.dp))

        // 4-way Segmented Mode Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("Auto", "dumpsys", "getprop", "Exports").forEachIndexed { idx, label ->
                    val selected = subTab == idx
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { subTab = idx },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) serene.tonalActive else Color.Transparent,
                        contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        when (subTab) {
            0 -> AutomationPane(viewModel = viewModel)
            1 -> DumpsysPane(viewModel = viewModel)
            2 -> PropsPane(viewModel = viewModel)
            else -> ExportsPane(viewModel = viewModel)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutomationPane(viewModel: ZeroLogViewModel) {
    val cfg by viewModel.automationConfig.collectAsStateWithLifecycle()
    val runtime by viewModel.automationRuntime.collectAsStateWithLifecycle()
    val overlayVisible by viewModel.floatingOverlayVisible.collectAsStateWithLifecycle()
    val sysState by viewModel.system.collectAsStateWithLifecycle()
    val serene = SereneTheme.palette

    var showTargetAppsSheet by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Blackbox / Dashcam Rolling Buffer Hero Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(serene.heroStart, serene.heroEnd)))
                .padding(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.History, null, tint = serene.heroOnContent)
                        Column {
                            Text(
                                text = "Blackbox Rolling Buffer",
                                style = MaterialTheme.typography.titleMedium,
                                color = serene.heroOnContent,
                            )
                            Text(
                                text = if (cfg.blackboxEnabled) {
                                    "Buffering ${runtime.blackboxBufferedLines} lines (${cfg.blackboxWindowSec}s window)"
                                } else {
                                    "Dashcam-style RAM ring buffer — save bugs after they happen"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = serene.heroOnContent.copy(alpha = 0.82f),
                            )
                        }
                    }
                    Switch(
                        checked = cfg.blackboxEnabled,
                        onCheckedChange = viewModel::setBlackboxEnabled,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(60 to "1 min", 120 to "2 min", 300 to "5 min").forEach { (sec, label) ->
                            val selected = cfg.blackboxWindowSec == sec
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else serene.heroPillBg,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else serene.heroOnContent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { viewModel.setBlackboxWindowSec(sec) },
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    Button(onClick = { viewModel.dumpBlackboxNow() }) {
                        Icon(Icons.Rounded.SaveAlt, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Dump Now")
                    }
                }
            }
        }

        // Survives a hang or a sudden restart, unlike the buffer above
        AutomationSwitchCard(
            icon = Icons.Rounded.SaveAlt,
            title = "Keep the Log Through a Crash",
            subtitle = if (cfg.crashSafeEnabled && runtime.crashSafeBytes > 0) {
                "Recording to the storage, ${SystemDiagnosticsRepository.formatFileSize(runtime.crashSafeBytes)} of at most 16 MB. " +
                    "After a hang or sudden restart, a report shows up in Exports."
            } else {
                "Writes the log to the storage every second. After a hang or sudden restart, " +
                    "a report shows up in Exports. Uses more battery, so turn it on only to catch a problem."
            },
            checked = cfg.crashSafeEnabled,
            onCheckedChange = viewModel::setCrashSafeEnabled,
        )

        // 2. Floating Mini Trigger Pill Card
        AutomationSwitchCard(
            icon = Icons.Rounded.PictureInPictureAlt,
            title = "Floating Mini Trigger Pill",
            subtitle = "Draggable overlay with ● Rec, ★ Drop Marker, and ⏱ Dump over any app or game",
            checked = overlayVisible,
            onCheckedChange = { viewModel.toggleFloatingOverlay() },
        )

        // 3. Event-Driven Auto-Capture Triggers
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Event-Driven Auto-Capture",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )

                TriggerToggleRow(
                    icon = Icons.Rounded.BugReport,
                    title = "Crash / ANR / Tombstone Watcher",
                    subtitle = "Auto-saves 60s logcat + stacktrace + dmesg on Force Close, SIGSEGV, ANR or Watchdog",
                    checked = cfg.crashWatcherEnabled,
                    onCheckedChange = viewModel::setCrashWatcherEnabled,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f))

                TriggerToggleRow(
                    icon = Icons.Rounded.Call,
                    title = "Voice Call & VoIP Auto-Record",
                    subtitle = "Starts recording audio/radio/kernel + dumpsys audio when a call begins, stops on hangup",
                    checked = cfg.callTriggerEnabled,
                    onCheckedChange = viewModel::setCallTriggerEnabled,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f))

                TriggerToggleRow(
                    icon = Icons.Rounded.Apps,
                    title = "App-Launch Auto-Record",
                    subtitle = if (cfg.appTriggerPackages.isEmpty()) {
                        "Pick target apps to automatically record whenever they open"
                    } else {
                        "Watching ${cfg.appTriggerPackages.size} selected app(s) on foreground entry"
                    },
                    checked = cfg.appTriggerEnabled,
                    onCheckedChange = viewModel::setAppTriggerEnabled,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    SheetActionChip(
                        label = "Select Apps (${cfg.appTriggerPackages.size})",
                        icon = Icons.Rounded.Apps,
                    ) {
                        viewModel.loadInstalledAppsIfNeeded()
                        showTargetAppsSheet = true
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f))

                TriggerToggleRow(
                    icon = Icons.Rounded.Thermostat,
                    title = "Charging & Severe Thermal Trigger",
                    subtitle = "Captures 45s log + battery/thermal dumpsys on plug/unplug or severe heat throttling",
                    checked = cfg.powerThermalTriggerEnabled,
                    onCheckedChange = viewModel::setPowerThermalTriggerEnabled,
                )
            }
        }

        // 4. Privacy Scrubber Card
        AutomationSwitchCard(
            icon = Icons.Rounded.PrivacyTip,
            title = "Privacy Scrubber on Export",
            subtitle = "Automatically redacts emails, IPs, MACs, SSIDs, phone numbers, IMEI/serials & tokens before saving or sharing",
            checked = cfg.privacyScrubEnabled,
            onCheckedChange = viewModel::setPrivacyScrubEnabled,
        )

        Spacer(Modifier.height(12.dp))
    }

    // Multi-Select Target Apps Sheet
    if (showTargetAppsSheet) {
        var query by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showTargetAppsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
            ) {
                Text("Auto-Record Target Apps", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "ZeroLog automatically starts recording when any selected app enters foreground.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = serene.well,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp))
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (query.isEmpty()) {
                                    Text(
                                        "Search installed apps…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                inner()
                            },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                val matching = remember(sysState.installedApps, query) {
                    val q = query.trim()
                    if (q.isEmpty()) sysState.installedApps
                    else sysState.installedApps.filter {
                        it.label.contains(q, ignoreCase = true) ||
                            it.packageName.contains(q, ignoreCase = true)
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(matching, key = { it.packageName }) { app ->
                        val selected = app.packageName in cfg.appTriggerPackages
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { viewModel.toggleAppTriggerPackage(app.packageName) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) serene.tonalActive else serene.well,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        app.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        app.packageName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun AutomationSwitchCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val serene = SereneTheme.palette
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = serene.card,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
    ) {
        Box(modifier = Modifier.padding(14.dp)) {
            TriggerToggleRow(
                icon = icon,
                title = title,
                subtitle = subtitle,
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
private fun TriggerToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DumpsysPane(viewModel: ZeroLogViewModel) {
    val state by viewModel.system.collectAsStateWithLifecycle()
    val serene = SereneTheme.palette

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SystemDiagnosticsRepository.CURATED_DUMPSYS_SERVICES.forEach { svc ->
                FilterChipPill(
                    label = svc,
                    active = state.selectedService == svc,
                    onClick = { viewModel.runDumpsys(svc, state.dumpsysArgs) },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.weight(1.2f),
                shape = RoundedCornerShape(14.dp),
                color = serene.card,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
            ) {
                BasicTextField(
                    value = state.selectedService,
                    onValueChange = viewModel::setSelectedService,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    decorationBox = { inner ->
                        if (state.selectedService.isEmpty()) {
                            Text("service", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        inner()
                    },
                )
            }
            Surface(
                modifier = Modifier.weight(0.9f),
                shape = RoundedCornerShape(14.dp),
                color = serene.card,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
            ) {
                BasicTextField(
                    value = state.dumpsysArgs,
                    onValueChange = viewModel::setDumpsysArgs,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    decorationBox = { inner ->
                        if (state.dumpsysArgs.isEmpty()) {
                            Text("args (opt)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        inner()
                    },
                )
            }
            CompactActionIcon(
                icon = Icons.Rounded.PlayArrow,
                contentDescription = "Run dumpsys",
                tint = MaterialTheme.colorScheme.onPrimary,
                container = MaterialTheme.colorScheme.primary,
                onClick = { viewModel.runDumpsys() },
            )
            if (state.dumpsysOutput.isNotBlank()) {
                CompactActionIcon(
                    icon = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy",
                    tint = MaterialTheme.colorScheme.onSurface,
                    container = serene.card,
                    onClick = { viewModel.copyText("dumpsys ${state.selectedService}", state.dumpsysOutput) },
                )
                CompactActionIcon(
                    icon = Icons.Rounded.Share,
                    contentDescription = "Share",
                    tint = MaterialTheme.colorScheme.primary,
                    container = serene.card,
                    onClick = { viewModel.exportDumpsysOutput(shareAfter = true) },
                )
            }
        }

        if (state.dumpsysOutput.isNotBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = serene.card,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Search, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(
                        value = state.dumpsysSearch,
                        onValueChange = viewModel::setDumpsysSearch,
                        singleLine = true,
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (state.dumpsysSearch.isEmpty()) {
                                Text("Filter output lines…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            inner()
                        },
                    )
                    if (state.dumpsysSearch.isNotEmpty()) {
                        Icon(
                            Icons.Rounded.Close,
                            "Clear",
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { viewModel.setDumpsysSearch("") },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(20.dp),
            color = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
        ) {
            when {
                state.dumpsysLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.dumpsysOutput.isBlank() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Tap a service chip or press Run to inspect live Binder dump",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    val displayed = remember(state.dumpsysOutput, state.dumpsysSearch) {
                        val q = state.dumpsysSearch.trim()
                        if (q.isEmpty()) state.dumpsysOutput
                        else state.dumpsysOutput.lineSequence()
                            .filter { it.contains(q, ignoreCase = true) }
                            .joinToString("\n")
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        Text(
                            text = displayed.ifEmpty { "(No lines matched \"${state.dumpsysSearch}\")" },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PropsPane(viewModel: ZeroLogViewModel) {
    val state by viewModel.system.collectAsStateWithLifecycle()
    val serene = SereneTheme.palette

    val filtered = remember(state.props, state.propsSearch) {
        val q = state.propsSearch.trim()
        if (q.isEmpty()) state.props
        else state.props.filter {
            it.key.contains(q, ignoreCase = true) || it.value.contains(q, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                color = serene.card,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(
                        value = state.propsSearch,
                        onValueChange = viewModel::setPropsSearch,
                        singleLine = true,
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 13.5.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (state.propsSearch.isEmpty()) {
                                Text("Search ${state.props.size} properties (ro., persist., sys.)…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            inner()
                        },
                    )
                    if (state.propsSearch.isNotEmpty()) {
                        Icon(
                            Icons.Rounded.Close,
                            "Clear",
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { viewModel.setPropsSearch("") },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            CompactActionIcon(
                icon = Icons.Rounded.Refresh,
                contentDescription = "Reload properties",
                tint = MaterialTheme.colorScheme.onSurface,
                container = serene.card,
                onClick = { viewModel.refreshProps() },
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(20.dp),
            color = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
        ) {
            if (state.propsLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 6.dp),
                ) {
                    items(filtered, key = { it.key }) { prop ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.copyText(prop.key, "${prop.key}=${prop.value}") }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = prop.key,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = prop.value.ifEmpty { "(empty)" },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.14f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportsPane(viewModel: ZeroLogViewModel) {
    val state by viewModel.system.collectAsStateWithLifecycle()
    val serene = SereneTheme.palette

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // One-Tap Full Debug Bundle Hero Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(serene.heroStart, serene.heroEnd)))
                .padding(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Archive, null, tint = serene.heroOnContent)
                    Text(
                        text = "Full Diagnostic Bundle (.zip)",
                        style = MaterialTheme.typography.titleMedium,
                        color = serene.heroOnContent,
                    )
                }
                Text(
                    text = "dmesg, all logcat buffers, kernel log, AVC denials + audit2allow.te, getprop, .ko modules & recent DropBox crashes/ANRs/last_kmsg.",
                    style = MaterialTheme.typography.bodySmall,
                    color = serene.heroOnContent.copy(alpha = 0.85f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.generateDebugBundle(shareAfter = true) },
                        enabled = !state.exportingBundle,
                    ) {
                        if (state.exportingBundle) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.size(6.dp))
                        Text(if (state.exportingBundle) "Building…" else "Create & Share")
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = serene.heroPillBg,
                        contentColor = serene.heroOnContent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !state.exportingBundle) {
                                viewModel.generateDebugBundle(shareAfter = false)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.SaveAlt, null, modifier = Modifier.size(16.dp))
                            Text("Save Only", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // One-Tap Diagnostic Preset ZIPs
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "1-Tap Preset Snapshots (.zip)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DiagnosticPresets.ALL.forEach { preset ->
                    val busy = state.exportingPresetId == preset.id
                    FilterChipPill(
                        label = if (busy) "Exporting…" else preset.title,
                        icon = Icons.Rounded.Archive,
                        active = busy,
                        onClick = { viewModel.exportPresetBundle(preset, shareAfter = true) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Saved Captures (${state.savedExports.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            CompactActionIcon(
                icon = Icons.Rounded.Refresh,
                contentDescription = "Refresh exports",
                tint = MaterialTheme.colorScheme.onSurface,
                container = serene.card,
                onClick = { viewModel.refreshSavedExports() },
            )
        }

        if (state.savedExports.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No saved captures yet — start a recording or create a bundle above",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                items(state.savedExports, key = { it.path }) { file ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = serene.card,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${SystemDiagnosticsRepository.formatFileSize(file.sizeBytes)} · ${SystemDiagnosticsRepository.formatTimestamp(file.lastModifiedMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                CompactActionIcon(
                                    icon = Icons.Rounded.Share,
                                    contentDescription = "Share",
                                    tint = MaterialTheme.colorScheme.primary,
                                    container = serene.well,
                                    onClick = { viewModel.shareExistingExport(file.path) },
                                )
                                CompactActionIcon(
                                    icon = Icons.Rounded.Delete,
                                    contentDescription = "Delete",
                                    tint = serene.errRed,
                                    container = serene.well,
                                    onClick = { viewModel.deleteExport(file.path) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
