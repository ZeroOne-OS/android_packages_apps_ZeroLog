/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.data

import androidx.compose.runtime.Immutable

enum class LogBuffer(val cliName: String, val label: String) {
    MAIN("main", "Main"),
    SYSTEM("system", "System"),
    KERNEL("kernel", "Kernel"),
    RADIO("radio", "Radio"),
    EVENTS("events", "Events"),
    CRASH("crash", "Crash"),
}

enum class LogLevel(val code: Char, val label: String, val rank: Int) {
    VERBOSE('V', "Verbose", 0),
    DEBUG('D', "Debug", 1),
    INFO('I', "Info", 2),
    WARN('W', "Warn", 3),
    ERROR('E', "Error", 4),
    FATAL('F', "Fatal", 5);

    companion object {
        fun fromChar(c: Char): LogLevel = when (c) {
            'V' -> VERBOSE
            'D' -> DEBUG
            'I' -> INFO
            'W' -> WARN
            'E' -> ERROR
            'F', 'A', 'S' -> FATAL
            else -> INFO
        }
    }
}

@Immutable
data class LogEntry(
    val id: Long,
    val timestamp: String,
    val uid: String,
    val pid: String,
    val tid: String,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val raw: String,
)

@Immutable
data class KernelLogLine(
    val id: Long,
    val syslogLevel: Int, // 0=EMERG..7=DEBUG, -1=unknown
    val timestamp: String,
    val message: String,
    val raw: String,
) {
    val isErrorOrWarn: Boolean get() = syslogLevel in 0..4 ||
        raw.contains("error", ignoreCase = true) ||
        raw.contains("fail", ignoreCase = true) ||
        raw.contains("panic", ignoreCase = true) ||
        raw.contains("oops", ignoreCase = true) ||
        raw.contains("bug:", ignoreCase = true)

    val isAvcDenial: Boolean get() = raw.contains("avc: denied", ignoreCase = true) ||
        raw.contains("avc:  denied", ignoreCase = true)
}

@Immutable
data class KernelModuleInfo(
    val name: String,
    val sizeBytes: Long,
    val refCount: Int,
    val state: String,
)

@Immutable
data class KernelInfo(
    val version: String = "",
    val selinuxStatus: String = "Unknown",
    val uptimeFormatted: String = "",
    val loadAvg: String = "",
    val cmdline: String = "",
    val bootconfig: String = "",
    val memSummary: String = "",
    val thermals: List<Pair<String, String>> = emptyList(),
    val modules: List<KernelModuleInfo> = emptyList(),
    val daemonOnline: Boolean = false,
)

enum class DropboxCategory(val label: String) {
    ALL("All"),
    LAST_KMSG("Last Kmsg"),
    TOMBSTONE("Tombstones"),
    CRASH("Crashes"),
    ANR("ANR / Watchdog"),
    AUDIT("SELinux / Boot"),
    OTHER("Other"),
}

@Immutable
data class DropboxRecord(
    val id: String,
    val tag: String,
    val category: DropboxCategory,
    val timestampMs: Long,
    val preview: String,
    val fullText: String,
    val truncated: Boolean,
)

@Immutable
data class SysPropEntry(
    val key: String,
    val value: String,
)

@Immutable
data class RunningAppFilter(
    val packageName: String,
    val label: String,
    val uid: Int,
    val pids: Set<String>,
)

@Immutable
data class SavedCaptureFile(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)

@Immutable
data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

@Immutable
data class DiagnosticPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val buffers: Set<LogBuffer>,
    val regexFilter: String,
    val avcOnly: Boolean = false,
    val dumpsysServices: List<String>,
)

object DiagnosticPresets {
    val ALL: List<DiagnosticPreset> = listOf(
        DiagnosticPreset(
            id = "audio_call",
            title = "Audio & Call",
            subtitle = "PAL/AGM, AudioFlinger, VoIP & Telecom",
            buffers = setOf(LogBuffer.MAIN, LogBuffer.SYSTEM, LogBuffer.KERNEL, LogBuffer.RADIO),
            regexFilter = "(audio|pal|agm|adsp|voip|telecom|telephony|snd|media\\.audio|a2dp|bt_)",
            dumpsysServices = listOf("audio", "media.audio_flinger", "telecom"),
        ),
        DiagnosticPreset(
            id = "display_blur",
            title = "Display & 120Hz",
            subtitle = "SurfaceFlinger, blur, VSync & DRM/SDE",
            buffers = setOf(LogBuffer.MAIN, LogBuffer.SYSTEM, LogBuffer.KERNEL),
            regexFilter = "(SurfaceFlinger|DisplayManager|WindowManager|RenderEngine|Kawase|VSync|drm|sde|msm_drm)",
            dumpsysServices = listOf("SurfaceFlinger", "display", "window"),
        ),
        DiagnosticPreset(
            id = "battery_drain",
            title = "Battery & Idle",
            subtitle = "WakeLocks, suspend, Doze & JobScheduler",
            buffers = setOf(LogBuffer.MAIN, LogBuffer.SYSTEM, LogBuffer.KERNEL),
            regexFilter = "(Battery|PowerManager|WakeLock|JobScheduler|AlarmManager|suspend|wakeup|pm_wakeup|Doze)",
            dumpsysServices = listOf("battery", "power", "jobscheduler", "alarm"),
        ),
        DiagnosticPreset(
            id = "network_ril",
            title = "RIL & Network",
            subtitle = "Modem, IMS, Wi-Fi, DNS & Connectivity",
            buffers = setOf(LogBuffer.RADIO, LogBuffer.MAIN, LogBuffer.SYSTEM, LogBuffer.KERNEL),
            regexFilter = "(RIL|Telephony|Ims|Connectivity|Wifi|DnsResolver|Netd|qcril|wlan)",
            dumpsysServices = listOf("connectivity", "wifi", "telephony.registry"),
        ),
        DiagnosticPreset(
            id = "selinux_avc",
            title = "SELinux AVC",
            subtitle = "All avc: denied across kernel & logcat",
            buffers = setOf(LogBuffer.MAIN, LogBuffer.SYSTEM, LogBuffer.KERNEL),
            regexFilter = "",
            avcOnly = true,
            dumpsysServices = listOf("package"),
        ),
    )
}

object LogParsers {
    // threadtime,uid: "12-21 15:40:12.345  1000  1234  5678 I ActivityManager: message"
    // threadtime:     "12-21 15:40:12.345  1234  5678 I ActivityManager: message"
    private val THREADTIME_UID_REGEX = Regex(
        """^(\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3})\s+(\S+)\s+(\d+)\s+(\d+)\s+([VDIWEFAS])\s+([^:]+?)\s*:\s?(.*)$"""
    )
    private val THREADTIME_REGEX = Regex(
        """^(\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3})\s+(\d+)\s+(\d+)\s+([VDIWEFAS])\s+([^:]+?)\s*:\s?(.*)$"""
    )
    // Raw kernel dmesg: "<6>[   12.345678] [T123] message" or "[   12.345678] message"
    private val DMESG_REGEX = Regex(
        """^(?:<(\d+)>)?\[\s*([0-9.]+)\]\s*(.*)$"""
    )
    private val DMESG_PLAIN_LEVEL_REGEX = Regex(
        """^<(\d+)>(.*)$"""
    )

    fun parseLogcatLine(id: Long, line: String): LogEntry {
        THREADTIME_UID_REGEX.matchEntire(line)?.let { m ->
            return LogEntry(
                id = id,
                timestamp = m.groupValues[1],
                uid = m.groupValues[2],
                pid = m.groupValues[3],
                tid = m.groupValues[4],
                level = LogLevel.fromChar(m.groupValues[5].firstOrNull() ?: 'I'),
                tag = m.groupValues[6].trim(),
                message = m.groupValues[7],
                raw = line,
            )
        }
        THREADTIME_REGEX.matchEntire(line)?.let { m ->
            return LogEntry(
                id = id,
                timestamp = m.groupValues[1],
                uid = "",
                pid = m.groupValues[2],
                tid = m.groupValues[3],
                level = LogLevel.fromChar(m.groupValues[4].firstOrNull() ?: 'I'),
                tag = m.groupValues[5].trim(),
                message = m.groupValues[6],
                raw = line,
            )
        }
        return LogEntry(
            id = id,
            timestamp = "",
            uid = "",
            pid = "",
            tid = "",
            level = if (line.startsWith("---------")) LogLevel.INFO else LogLevel.VERBOSE,
            tag = if (line.startsWith("---------")) "buffer" else "raw",
            message = line,
            raw = line,
        )
    }

    fun parseKernelLine(id: Long, line: String): KernelLogLine {
        DMESG_REGEX.matchEntire(line)?.let { m ->
            val rawPri = m.groupValues[1].toIntOrNull()
            val level = if (rawPri != null) rawPri and 7 else -1
            return KernelLogLine(
                id = id,
                syslogLevel = level,
                timestamp = m.groupValues[2],
                message = m.groupValues[3],
                raw = line,
            )
        }
        DMESG_PLAIN_LEVEL_REGEX.matchEntire(line)?.let { m ->
            val rawPri = m.groupValues[1].toIntOrNull()
            val level = if (rawPri != null) rawPri and 7 else -1
            return KernelLogLine(
                id = id,
                syslogLevel = level,
                timestamp = "",
                message = m.groupValues[2].trimStart(),
                raw = line,
            )
        }
        // Fallback when kernel log arrives from logcat -b kernel -v threadtime
        val parsed = parseLogcatLine(id, line)
        if (parsed.timestamp.isNotEmpty()) {
            val mappedLevel = when (parsed.level) {
                LogLevel.FATAL -> 2
                LogLevel.ERROR -> 3
                LogLevel.WARN -> 4
                LogLevel.INFO -> 6
                LogLevel.DEBUG, LogLevel.VERBOSE -> 7
            }
            val msg = if (parsed.tag.isNotEmpty() && parsed.tag != "kernel") {
                "${parsed.tag}: ${parsed.message}"
            } else {
                parsed.message
            }
            return KernelLogLine(
                id = id,
                syslogLevel = mappedLevel,
                timestamp = parsed.timestamp,
                message = msg,
                raw = line,
            )
        }
        return KernelLogLine(
            id = id,
            syslogLevel = -1,
            timestamp = "",
            message = line,
            raw = line,
        )
    }

    fun classifyDropboxTag(tag: String): DropboxCategory {
        val lower = tag.lowercase()
        return when {
            lower.contains("last_kmsg") || lower.contains("pstore") || lower.contains("ramoops") ->
                DropboxCategory.LAST_KMSG
            lower.contains("tombstone") -> DropboxCategory.TOMBSTONE
            lower.contains("anr") || lower.contains("watchdog") -> DropboxCategory.ANR
            lower.contains("crash") || lower.contains("wtf") || lower.contains("strictmode") ->
                DropboxCategory.CRASH
            lower.contains("audit") || lower.contains("boot") || lower.contains("restart") ->
                DropboxCategory.AUDIT
            else -> DropboxCategory.OTHER
        }
    }
}
