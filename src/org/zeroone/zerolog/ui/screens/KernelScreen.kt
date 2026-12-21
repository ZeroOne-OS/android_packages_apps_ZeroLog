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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.zeroone.zerolog.data.KernelLogLine
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.ui.KernelFilterMode
import org.zeroone.zerolog.ui.ZeroLogViewModel
import org.zeroone.zerolog.ui.theme.SereneTheme
import org.zeroone.zerolog.ui.theme.syslogLevelColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KernelScreen(viewModel: ZeroLogViewModel) {
    val state by viewModel.kernel.collectAsStateWithLifecycle()
    val serene = SereneTheme.palette

    var showInfoSheet by remember { mutableStateOf(false) }
    var showAudit2AllowSheet by remember { mutableStateOf(false) }

    val filtered = remember(state.lines, state.filterMode, state.searchQuery) {
        val q = state.searchQuery.trim()
        state.lines.filter { line ->
            when (state.filterMode) {
                KernelFilterMode.ALL -> true
                KernelFilterMode.WARN_ERR -> line.isErrorOrWarn
                KernelFilterMode.AVC -> line.isAvcDenial
            } && (q.isEmpty() || line.raw.contains(q, ignoreCase = true))
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(filtered.size, state.liveTail) {
        if (state.liveTail && filtered.isNotEmpty()) {
            listState.scrollToItem(filtered.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
    ) {
        Spacer(Modifier.height(8.dp))

        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Kernel & dmesg",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${filtered.size} lines · ${state.sourceLabel.ifEmpty { "Loading…" }}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CompactActionIcon(
                    icon = Icons.Rounded.Info,
                    contentDescription = "Kernel details & modules",
                    tint = MaterialTheme.colorScheme.primary,
                    container = serene.card,
                    onClick = { showInfoSheet = true },
                )
                CompactActionIcon(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Reload dmesg",
                    tint = MaterialTheme.colorScheme.onSurface,
                    container = serene.card,
                    onClick = { viewModel.refreshKernel() },
                )
                CompactActionIcon(
                    icon = Icons.Rounded.SaveAlt,
                    contentDescription = "Save dmesg",
                    tint = MaterialTheme.colorScheme.onSurface,
                    container = serene.card,
                    onClick = { viewModel.exportKernelDmesg(filtered, shareAfter = false) },
                )
                CompactActionIcon(
                    icon = Icons.Rounded.Share,
                    contentDescription = "Share dmesg",
                    tint = MaterialTheme.colorScheme.primary,
                    container = serene.card,
                    onClick = { viewModel.exportKernelDmesg(filtered, shareAfter = true) },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Compact Serene Kernel Hero Summary Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(serene.heroStart, serene.heroEnd)))
                .clickable { showInfoSheet = true }
                .padding(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val shortKernel = remember(state.info.version) {
                        state.info.version.substringBefore(" #").ifEmpty { "Linux kernel" }
                    }
                    Text(
                        text = shortKernel,
                        style = MaterialTheme.typography.titleSmall,
                        color = serene.heroOnContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = serene.heroPillBg,
                        contentColor = if (state.info.selinuxStatus == "Enforcing") serene.okGreen else serene.warnAmber,
                    ) {
                        Text(
                            text = "SELinux ${state.info.selinuxStatus}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeroMetricChip("Up ${state.info.uptimeFormatted}")
                    HeroMetricChip("RAM ${state.info.memSummary}")
                    HeroMetricChip("${state.info.modules.size} .ko")
                    HeroMetricChip(if (state.info.daemonOnline) "zerologd" else "logd")
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Search Bar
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
                            text = "Search dmesg (e.g. avc, kgsl, adsp, usb, thermal)…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::setKernelSearch,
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
                        contentDescription = "Clear",
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { viewModel.setKernelSearch("") },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Filter Chips + Live Tail
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KernelFilterMode.entries.forEach { mode ->
                FilterChipPill(
                    label = mode.label,
                    active = state.filterMode == mode,
                    activeColor = when (mode) {
                        KernelFilterMode.WARN_ERR -> serene.errRed
                        KernelFilterMode.AVC -> serene.warnAmber
                        KernelFilterMode.ALL -> MaterialTheme.colorScheme.primary
                    },
                    onClick = { viewModel.setKernelFilterMode(mode) },
                )
            }
            FilterChipPill(
                label = if (state.liveTail) "Live Tail ON" else "Live Tail",
                icon = Icons.Rounded.Sensors,
                active = state.liveTail,
                activeColor = serene.okGreen,
                onClick = { viewModel.toggleKernelLiveTail() },
            )
            FilterChipPill(
                label = "audit2allow (.te)",
                icon = Icons.Rounded.Code,
                active = false,
                activeColor = serene.warnAmber,
                onClick = { showAudit2AllowSheet = true },
            )
        }

        Spacer(Modifier.height(8.dp))

        // Kernel Ring Buffer List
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
                state.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                filtered.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No kernel log entries matching filter",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 6.dp),
                    ) {
                        items(filtered, key = { it.id }) { line ->
                            KernelLineRow(
                                line = line,
                                isDark = serene.isDark,
                                onClick = { viewModel.copyText("dmesg line", line.raw) },
                            )
                        }
                    }
                }
            }
        }
    }

    // SELinux audit2allow (.te) Generator Bottom Sheet
    if (showAudit2AllowSheet) {
        val result = remember(state.lines) { viewModel.buildAudit2Allow() }
        ModalBottomSheet(
            onDismissRequest = { showAudit2AllowSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("SELinux audit2allow", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${result.totalDenialsParsed} avc: denied parsed → ${result.groups.sumOf { it.rules.size }} deduplicated .te rules",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetActionChip("Copy .te", Icons.Rounded.ContentCopy) {
                        viewModel.copyText("audit2allow rules", result.formattedText)
                    }
                    SheetActionChip("Save .te", Icons.Rounded.SaveAlt) {
                        viewModel.exportAudit2Allow(result.formattedText, shareAfter = false)
                    }
                    SheetActionChip("Share .te", Icons.Rounded.Share) {
                        viewModel.exportAudit2Allow(result.formattedText, shareAfter = true)
                    }
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = serene.well,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        Text(
                            text = result.formattedText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 17.sp,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Kernel Info + Loaded Modules (.ko) Sheet
    if (showInfoSheet) {
        var modQuery by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = serene.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Kernel Diagnostics", style = MaterialTheme.typography.titleLarge)

                InfoBlockCard(
                    title = "Kernel Version (/proc/version)",
                    body = state.info.version.ifEmpty { "Unavailable" },
                    onCopy = { viewModel.copyText("kernel version", state.info.version) },
                )

                InfoBlockCard(
                    title = "Boot Cmdline (/proc/cmdline)",
                    body = state.info.cmdline.ifEmpty { "Unavailable" },
                    onCopy = { viewModel.copyText("cmdline", state.info.cmdline) },
                )

                if (state.info.bootconfig.isNotEmpty()) {
                    InfoBlockCard(
                        title = "Bootconfig (/proc/bootconfig)",
                        body = state.info.bootconfig,
                        onCopy = { viewModel.copyText("bootconfig", state.info.bootconfig) },
                    )
                }

                if (state.info.thermals.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = serene.well,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Thermal Zones", style = MaterialTheme.typography.titleSmall)
                            state.info.thermals.forEach { (zone, temp) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        zone,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        temp,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                // Loaded Kernel Modules (.ko)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = serene.well,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "Loaded Modules (${state.info.modules.size})",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        BasicTextField(
                            value = modQuery,
                            onValueChange = { modQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(serene.card)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            decorationBox = { inner ->
                                if (modQuery.isEmpty()) {
                                    Text(
                                        "Filter modules (e.g. gunyah, audio, wlan)…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                inner()
                            },
                        )
                        val matchingMods = remember(state.info.modules, modQuery) {
                            val q = modQuery.trim()
                            if (q.isEmpty()) state.info.modules
                            else state.info.modules.filter { it.name.contains(q, ignoreCase = true) }
                        }
                        if (matchingMods.isEmpty()) {
                            Text(
                                text = "No matching modules",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            matchingMods.take(120).forEach { m ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = m.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${SystemDiagnosticsRepository.formatFileSize(m.sizeBytes)} · ${m.state}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HeroMetricChip(text: String) {
    val serene = SereneTheme.palette
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = serene.heroPillBg,
        contentColor = serene.heroOnContent,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun KernelLineRow(
    line: KernelLogLine,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val accent = syslogLevelColor(line.syslogLevel, isDark)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (line.timestamp.isNotEmpty()) {
                Text(
                    text = "[${line.timestamp}]",
                    color = accent,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = line.message,
                color = if (line.isErrorOrWarn) accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(3.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.12f))
    }
}

@Composable
private fun InfoBlockCard(title: String, body: String, onCopy: () -> Unit) {
    val serene = SereneTheme.palette
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = serene.well,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy",
                    modifier = Modifier
                        .size(16.dp)
                        .clickable(onClick = onCopy),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 17.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
