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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.ViewHeadline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.zeroone.zerolog.data.LogBuffer
import org.zeroone.zerolog.data.LogEntry
import org.zeroone.zerolog.data.LogLevel
import org.zeroone.zerolog.data.RunningAppFilter
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.ui.ZeroLogViewModel
import org.zeroone.zerolog.ui.theme.SereneTheme
import org.zeroone.zerolog.ui.theme.logLevelColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogcatScreen(viewModel: ZeroLogViewModel) {
    val state by viewModel.logcat.collectAsStateWithLifecycle()
    val recStatus by viewModel.recordingStatus.collectAsStateWithLifecycle()
    val serene = SereneTheme.palette

    var inspectedEntry by remember { mutableStateOf<LogEntry?>(null) }
    var showAppPicker by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    val compiledRegex = remember(state.searchQuery, state.useRegex, state.caseSensitive) {
        if (!state.useRegex || state.searchQuery.isBlank()) {
            null
        } else {
            runCatching {
                val opts = if (state.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                Regex(state.searchQuery, opts)
            }.getOrNull()
        }
    }

    val filtered = remember(
        state.entries,
        state.minLevel,
        state.searchQuery,
        state.useRegex,
        state.caseSensitive,
        state.avcOnly,
        state.excludedTags,
        state.selectedApp,
        compiledRegex,
    ) {
        val rawQuery = state.searchQuery.trim()
        val excludeTerm = rawQuery.startsWith("-") && rawQuery.length > 1 && !state.useRegex
        val cleanQuery = if (excludeTerm) rawQuery.substring(1) else rawQuery
        val ignoreCase = !state.caseSensitive
        val selectedApp = state.selectedApp

        state.entries.filter { entry ->
            if (entry.level.rank < state.minLevel.rank) return@filter false
            if (entry.tag in state.excludedTags) return@filter false
            if (state.avcOnly) {
                val isAvc = entry.raw.contains("avc: denied", ignoreCase = true) ||
                    entry.raw.contains("avc:  denied", ignoreCase = true)
                if (!isAvc) return@filter false
            }
            if (selectedApp != null) {
                val matchPid = entry.pid in selectedApp.pids
                val matchUid = entry.uid == selectedApp.uid.toString()
                val matchPkg = entry.raw.contains(selectedApp.packageName, ignoreCase = true)
                if (!matchPid && !matchUid && !matchPkg) return@filter false
            }
            if (cleanQuery.isNotEmpty()) {
                val matches = if (state.useRegex) {
                    compiledRegex?.containsMatchIn(entry.raw) ?: true
                } else {
                    entry.tag.contains(cleanQuery, ignoreCase) ||
                        entry.message.contains(cleanQuery, ignoreCase) ||
                        entry.pid.contains(cleanQuery, ignoreCase) ||
                        entry.uid.contains(cleanQuery, ignoreCase)
                }
                if (excludeTerm) {
                    if (matches) return@filter false
                } else {
                    if (!matches) return@filter false
                }
            }
            true
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(filtered.size, state.autoScroll, state.isPaused) {
        if (state.autoScroll && !state.isPaused && filtered.isNotEmpty()) {
            listState.scrollToItem(filtered.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
    ) {
        Spacer(Modifier.height(8.dp))

        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ZeroLog",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${filtered.size} / ${state.entries.size} lines",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (recStatus.isRecording) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = serene.errRed.copy(alpha = 0.18f),
                            contentColor = serene.errRed,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(serene.errRed),
                                )
                                Text(
                                    text = "REC · ${SystemDiagnosticsRepository.formatFileSize(recStatus.bytesCaptured)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CompactActionIcon(
                    icon = if (recStatus.isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                    contentDescription = if (recStatus.isRecording) "Stop recording" else "Record logs",
                    tint = if (recStatus.isRecording) serene.errRed else serene.errRed.copy(alpha = 0.85f),
                    container = if (recStatus.isRecording) serene.errRed.copy(alpha = 0.20f) else serene.card,
                    onClick = { viewModel.toggleBackgroundRecording() },
                )
                CompactActionIcon(
                    icon = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (state.isPaused) "Resume" else "Pause",
                    tint = if (state.isPaused) serene.okGreen else MaterialTheme.colorScheme.onSurface,
                    container = serene.card,
                    onClick = { viewModel.togglePause() },
                )
                CompactActionIcon(
                    icon = Icons.Rounded.SaveAlt,
                    contentDescription = "Save filtered log",
                    tint = MaterialTheme.colorScheme.onSurface,
                    container = serene.card,
                    onClick = { viewModel.exportFilteredLogcat(filtered, shareAfter = false) },
                )
                CompactActionIcon(
                    icon = Icons.Rounded.Share,
                    contentDescription = "Share filtered log",
                    tint = MaterialTheme.colorScheme.primary,
                    container = serene.card,
                    onClick = { viewModel.exportFilteredLogcat(filtered, shareAfter = true) },
                )
                CompactActionIcon(
                    icon = Icons.Rounded.DeleteSweep,
                    contentDescription = "Clear",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    container = serene.card,
                    onClick = { showClearDialog = true },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Search Bar with Regex / Case toggles
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (state.searchQuery.isEmpty()) {
                        Text(
                            text = "Filter tag, message, PID, or -exclude…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { viewModel.setSearchQuery("") },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TinyTogglePill(
                    label = ".*",
                    active = state.useRegex,
                    onClick = viewModel::toggleRegex,
                )
                TinyTogglePill(
                    label = "Aa",
                    active = state.caseSensitive,
                    onClick = viewModel::toggleCaseSensitive,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Buffers + Quick Presets Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChipPill(
                label = "All",
                active = state.selectedBuffers.size == LogBuffer.entries.size,
                onClick = { viewModel.setAllBuffers() },
            )
            LogBuffer.entries.forEach { buf ->
                FilterChipPill(
                    label = buf.label,
                    active = buf in state.selectedBuffers,
                    onClick = { viewModel.toggleBuffer(buf) },
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Level Bar + App Filter + AVC + AutoScroll + Wrap
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogLevel.entries.forEach { lvl ->
                val selected = state.minLevel == lvl
                val badgeColor = logLevelColor(lvl, serene.isDark)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) badgeColor.copy(alpha = 0.24f) else serene.well,
                    contentColor = if (selected) badgeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    border = if (selected) BorderStroke(1.dp, badgeColor.copy(alpha = 0.6f)) else null,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { viewModel.setMinLevel(lvl) },
                ) {
                    Text(
                        text = lvl.code.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            Spacer(Modifier.width(2.dp))

            FilterChipPill(
                label = "AVC",
                icon = Icons.Rounded.Shield,
                active = state.avcOnly,
                activeColor = serene.warnAmber,
                onClick = viewModel::toggleAvcOnly,
            )

            FilterChipPill(
                label = state.selectedApp?.label ?: "App",
                icon = Icons.Rounded.Apps,
                active = state.selectedApp != null,
                onClick = {
                    viewModel.refreshRunningApps()
                    showAppPicker = true
                },
            )

            FilterChipPill(
                label = if (state.autoScroll) "Tail" else "Locked",
                icon = Icons.Rounded.VerticalAlignBottom,
                active = state.autoScroll,
                onClick = viewModel::toggleAutoScroll,
            )

            FilterChipPill(
                label = if (state.compactMode) "Compact" else "Full",
                icon = Icons.Rounded.ViewHeadline,
                active = state.compactMode,
                onClick = viewModel::toggleCompactMode,
            )

            if (state.excludedTags.isNotEmpty()) {
                FilterChipPill(
                    label = "Excluded (${state.excludedTags.size}) ×",
                    active = true,
                    activeColor = serene.errRed,
                    onClick = viewModel::clearExcludedTags,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Live Log List Surface
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(20.dp),
            color = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
        ) {
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (state.entries.isEmpty()) "Waiting for logcat stream…" else "No log lines match current filter",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 6.dp),
                ) {
                    items(filtered, key = { it.id }) { entry ->
                        LogcatRow(
                            entry = entry,
                            compact = state.compactMode,
                            isDark = serene.isDark,
                            onClick = { inspectedEntry = entry },
                        )
                    }
                }
            }
        }
    }

    // Line Inspector Bottom Sheet
    inspectedEntry?.let { entry ->
        ModalBottomSheet(
            onDismissRequest = { inspectedEntry = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val lvlColor = logLevelColor(entry.level, serene.isDark)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = lvlColor.copy(alpha = 0.2f),
                        contentColor = lvlColor,
                    ) {
                        Text(
                            text = entry.level.label.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        text = entry.tag,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = "Time ${entry.timestamp}  ·  UID ${entry.uid.ifEmpty { "—" }}  ·  PID ${entry.pid.ifEmpty { "—" }}  ·  TID ${entry.tid.ifEmpty { "—" }}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = serene.well,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Text(
                        text = entry.message,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 18.sp,
                        ),
                        modifier = Modifier.padding(12.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SheetActionChip("Copy Raw", Icons.Rounded.ContentCopy) {
                        viewModel.copyText("log line", entry.raw)
                        inspectedEntry = null
                    }
                    SheetActionChip("Filter Tag", Icons.Rounded.FilterAlt) {
                        viewModel.filterByTag(entry.tag)
                        inspectedEntry = null
                    }
                    if (entry.pid.isNotEmpty()) {
                        SheetActionChip("Filter PID ${entry.pid}", Icons.Rounded.FilterAlt) {
                            viewModel.filterByPid(entry.pid)
                            inspectedEntry = null
                        }
                    }
                    SheetActionChip("Hide Tag", Icons.Rounded.Close) {
                        viewModel.excludeTag(entry.tag)
                        inspectedEntry = null
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Running App PID Filter Bottom Sheet
    if (showAppPicker) {
        var appQuery by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showAppPicker = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Filter by Running App",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (state.selectedApp != null) {
                        TextButton(onClick = {
                            viewModel.setSelectedApp(null)
                            showAppPicker = false
                        }) {
                            Text("Clear filter")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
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
                            value = appQuery,
                            onValueChange = { appQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (appQuery.isEmpty()) {
                                    Text(
                                        "Search app or package name…",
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
                val matchingApps = remember(state.runningApps, appQuery) {
                    val q = appQuery.trim()
                    if (q.isEmpty()) state.runningApps
                    else state.runningApps.filter {
                        it.label.contains(q, ignoreCase = true) ||
                            it.packageName.contains(q, ignoreCase = true)
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(matchingApps, key = { it.packageName }) { app ->
                        AppFilterRow(
                            app = app,
                            selected = state.selectedApp?.packageName == app.packageName,
                            onClick = {
                                viewModel.setSelectedApp(app)
                                showAppPicker = false
                            },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = serene.card,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text("Clear logs") },
            text = { Text("Clear only ZeroLog's screen, or flush Android's logd ring buffer too?") },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    viewModel.clearLogcatView()
                }) {
                    Text("Clear View")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    viewModel.clearLogdRingBuffer()
                }) {
                    Text("Flush logd (-c)", color = serene.errRed)
                }
            },
        )
    }
}

@Composable
private fun LogcatRow(
    entry: LogEntry,
    compact: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val lvlColor = logLevelColor(entry.level, isDark)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = if (compact) 2.dp else 5.dp),
    ) {
        if (compact) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = entry.level.code.toString(),
                    color = lvlColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "${entry.tag}: ${entry.message}",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 18.dp, height = 16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(lvlColor.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = entry.level.code.toString(),
                        color = lvlColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Text(
                    text = entry.tag,
                    color = lvlColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (entry.pid.isNotEmpty()) {
                    Text(
                        text = "${entry.timestamp.substringAfter(' ')} · ${entry.pid}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = entry.message,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.12f))
        }
    }
}

@Composable
private fun AppFilterRow(
    app: RunningAppFilter,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val serene = SereneTheme.palette
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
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
                    text = app.label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "UID ${app.uid} · ${app.pids.size} PID",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun CompactActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    container: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
        contentColor = tint,
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(18.dp),
                tint = tint,
            )
        }
    }
}

@Composable
internal fun TinyTogglePill(label: String, active: Boolean, onClick: () -> Unit) {
    val serene = SereneTheme.palette
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) serene.tonalActive else serene.well,
        contentColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun FilterChipPill(
    label: String,
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val serene = SereneTheme.palette
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) activeColor.copy(alpha = 0.18f) else serene.well,
        contentColor = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
        border = if (active) BorderStroke(1.dp, activeColor.copy(alpha = 0.45f)) else null,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(14.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun SheetActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val serene = SereneTheme.palette
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = serene.tonalActive,
        contentColor = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, null, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}
