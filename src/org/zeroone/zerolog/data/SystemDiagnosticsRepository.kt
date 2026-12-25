/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.data

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.DropBoxManager
import android.os.ParcelFileDescriptor
import android.os.ServiceManager
import android.os.SystemProperties
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

object SystemDiagnosticsRepository {
    private const val TAG = "ZeroLogRepo"
    private const val EXPORTS_DIR = "exports"
    private const val MAX_DUMPSYS_BYTES = 2 * 1024 * 1024
    private const val MAX_DROPBOX_ENTRY_BYTES = 256 * 1024

    private val entryIdGen = AtomicLong(1L)
    private val kernelIdGen = AtomicLong(1L)

    val CURATED_DUMPSYS_SERVICES = listOf(
        "audio",
        "media.audio_flinger",
        "SurfaceFlinger",
        "display",
        "power",
        "battery",
        "thermalservice",
        "activity",
        "window",
        "meminfo",
        "cpuinfo",
        "input",
        "connectivity",
        "wifi",
        "bluetooth_manager",
        "package",
        "sensorservice",
        "jobscheduler",
    )

    fun streamLogcat(buffers: Set<LogBuffer>): Flow<LogEntry> = flow {
        val activeBuffers = buffers.ifEmpty { setOf(LogBuffer.MAIN, LogBuffer.SYSTEM, LogBuffer.CRASH) }
        val args = mutableListOf("/system/bin/logcat", "-v", "threadtime,uid")
        activeBuffers.forEach { buf ->
            args.add("-b")
            args.add(buf.cliName)
        }
        val process = ProcessBuilder(args)
            .redirectErrorStream(true)
            .start()
        try {
            BufferedReader(InputStreamReader(process.inputStream), 16 * 1024).use { reader ->
                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) continue
                    emit(LogParsers.parseLogcatLine(entryIdGen.getAndIncrement(), line))
                }
            }
        } finally {
            runCatching { process.destroy() }
            runCatching {
                if (!process.waitFor(300, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun clearLogcatBuffers(buffers: Set<LogBuffer>): Boolean = withContext(Dispatchers.IO) {
        val activeBuffers = buffers.ifEmpty { LogBuffer.entries.toSet() }
        val args = mutableListOf("/system/bin/logcat", "-c")
        activeBuffers.forEach { buf ->
            args.add("-b")
            args.add(buf.cliName)
        }
        runCatching {
            val p = ProcessBuilder(args).redirectErrorStream(true).start()
            p.waitFor(3, TimeUnit.SECONDS)
        }.getOrDefault(false)
    }

    suspend fun dumpLogcatOnce(buffers: Set<LogBuffer>, tailLines: Int = 8000): String =
        withContext(Dispatchers.IO) {
            val args = mutableListOf("/system/bin/logcat", "-d", "-t", tailLines.toString(), "-v", "threadtime,uid")
            buffers.forEach { buf ->
                args.add("-b")
                args.add(buf.cliName)
            }
            runCommandCapture(args, timeoutSec = 8, maxBytes = 6 * 1024 * 1024)
        }

    /**
     * Everything logged since [sinceMs], as far back as logd still has it. A line count cannot
     * promise a time: one chatty tag can write thousands of lines in a second and push the crash
     * from a few seconds earlier out of the capture.
     */
    suspend fun dumpLogcatSince(buffers: Set<LogBuffer>, sinceMs: Long): String =
        withContext(Dispatchers.IO) {
            val since = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(sinceMs))
            val args = mutableListOf("/system/bin/logcat", "-d", "-t", since, "-v", "threadtime,uid")
            buffers.forEach { buf ->
                args.add("-b")
                args.add(buf.cliName)
            }
            runCommandCapture(args, timeoutSec = 12, maxBytes = 16 * 1024 * 1024)
        }

    suspend fun loadDmesgSnapshot(): Pair<List<KernelLogLine>, String> = withContext(Dispatchers.IO) {
        val daemonRaw = ZeroLogDaemonClient.readDmesgFull()
        val (rawText, sourceLabel) = if (!daemonRaw.isNullOrBlank()) {
            daemonRaw to "dmesg (zerologd)"
        } else {
            val logdKernel = runCommandCapture(
                listOf("/system/bin/logcat", "-d", "-b", "kernel", "-v", "threadtime"),
                timeoutSec = 6,
                maxBytes = 4 * 1024 * 1024,
            )
            logdKernel to "logcat -b kernel"
        }
        val lines = rawText.lineSequence()
            .filter { it.isNotEmpty() }
            .map { LogParsers.parseKernelLine(kernelIdGen.getAndIncrement(), it) }
            .toList()
        lines to sourceLabel
    }

    fun streamKernelLive(): Flow<KernelLogLine> = flow {
        val process = ProcessBuilder("/system/bin/logcat", "-b", "kernel", "-T", "1", "-v", "threadtime")
            .redirectErrorStream(true)
            .start()
        try {
            BufferedReader(InputStreamReader(process.inputStream), 8 * 1024).use { reader ->
                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty() || line.startsWith("---------")) continue
                    emit(LogParsers.parseKernelLine(kernelIdGen.getAndIncrement(), line))
                }
            }
        } finally {
            runCatching { process.destroy() }
            runCatching {
                if (!process.waitFor(300, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun loadKernelInfo(): KernelInfo = withContext(Dispatchers.IO) {
        val daemonOnline = ZeroLogDaemonClient.isAvailable()
        val version = ZeroLogDaemonClient.readKernelNode("version").trim()
        val selinuxRaw = ZeroLogDaemonClient.readKernelNode("selinux").trim()
        val selinuxStatus = when (selinuxRaw) {
            "1" -> "Enforcing"
            "0" -> "Permissive"
            else -> "Unknown"
        }
        val uptimeSec = ZeroLogDaemonClient.readKernelNode("uptime")
            .trim()
            .substringBefore(' ')
            .toDoubleOrNull()
            ?.toLong()
        val uptimeFormatted = if (uptimeSec != null) formatUptime(uptimeSec) else "—"
        val loadAvg = ZeroLogDaemonClient.readKernelNode("loadavg")
            .trim()
            .split(Regex("\\s+"))
            .take(3)
            .joinToString("  ")
        val cmdline = ZeroLogDaemonClient.readKernelNode("cmdline").trim()
        val bootconfig = ZeroLogDaemonClient.readKernelNode("bootconfig").trim()
        val memInfoRaw = ZeroLogDaemonClient.readKernelNode("meminfo")
        val memSummary = parseMemSummary(memInfoRaw)
        val modules = parseModules(ZeroLogDaemonClient.readKernelNode("modules"))
        val thermals = readThermalZones()
        KernelInfo(
            version = version,
            selinuxStatus = selinuxStatus,
            uptimeFormatted = uptimeFormatted,
            loadAvg = loadAvg,
            cmdline = cmdline,
            bootconfig = bootconfig,
            memSummary = memSummary,
            thermals = thermals,
            modules = modules,
            daemonOnline = daemonOnline,
        )
    }

    suspend fun loadDropboxEntries(context: Context, maxEntries: Int = 120): List<DropboxRecord> =
        withContext(Dispatchers.IO) {
            val dbm = context.getSystemService(DropBoxManager::class.java) ?: return@withContext emptyList()
            val results = mutableListOf<DropboxRecord>()
            // Scan last 14 days so recent crashes, tombstones, ANRs and last_kmsg are surfaced fast
            var cursorMs = (System.currentTimeMillis() - TimeUnit.DAYS.toMillis(14)).coerceAtLeast(0L)
            var safetyCount = 0
            while (safetyCount < 600) {
                safetyCount++
                val entry = runCatching { dbm.getNextEntry(null, cursorMs) }.getOrNull() ?: break
                try {
                    val ts = entry.timeMillis
                    cursorMs = ts
                    val tag = entry.tag ?: "unknown"
                    val isText = (entry.flags and DropBoxManager.IS_TEXT) != 0
                    val text = if (isText) {
                        readDropboxEntryText(entry)
                    } else {
                        "[Binary entry: $tag · ${formatTimestamp(ts)}]"
                    }
                    val truncated = text.length >= MAX_DROPBOX_ENTRY_BYTES
                    val preview = text.lineSequence()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .take(3)
                        .joinToString(" · ")
                        .take(220)
                    results.add(
                        DropboxRecord(
                            id = "${ts}_${tag}_$safetyCount",
                            tag = tag,
                            category = LogParsers.classifyDropboxTag(tag),
                            timestampMs = ts,
                            preview = preview.ifEmpty { "(empty entry)" },
                            fullText = text,
                            truncated = truncated,
                        )
                    )
                } finally {
                    runCatching { entry.close() }
                }
            }
            results.sortedByDescending { it.timestampMs }.take(maxEntries)
        }

    suspend fun listBinderServices(): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            ServiceManager.listServices()?.sorted() ?: CURATED_DUMPSYS_SERVICES
        }.getOrDefault(CURATED_DUMPSYS_SERVICES)
    }

    suspend fun runDumpsys(serviceName: String, rawArgs: String = ""): String =
        withContext(Dispatchers.IO) {
            val trimmed = serviceName.trim()
            if (trimmed.isEmpty()) return@withContext "Enter a service name."
            val args = rawArgs.trim()
                .takeIf { it.isNotEmpty() }
                ?.split(Regex("\\s+"))
                ?.toTypedArray()
                ?: emptyArray()

            val binder = runCatching { ServiceManager.getService(trimmed) }.getOrNull()
                ?: return@withContext "Service \"$trimmed\" not found."

            val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull()
                ?: return@withContext "Unable to create pipe for dumpsys."
            val readPfd = pipe[0]
            val writePfd = pipe[1]

            val readerOut = ByteArrayOutputStream()
            val readerThread = Thread {
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(readPfd).use { input ->
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (total < MAX_DUMPSYS_BYTES) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            val toWrite = n.coerceAtMost(MAX_DUMPSYS_BYTES - total)
                            readerOut.write(buf, 0, toWrite)
                            total += toWrite
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }

            try {
                binder.dump(writePfd.fileDescriptor, args)
            } catch (t: Throwable) {
                runCatching { writePfd.close() }
                readerThread.join(1000)
                return@withContext "dumpsys $trimmed failed: ${t.message}"
            } finally {
                runCatching { writePfd.close() }
            }

            readerThread.join(8000)
            val result = readerOut.toString(Charsets.UTF_8.name())
            if (result.length >= MAX_DUMPSYS_BYTES) {
                "$result\n\n[Output truncated at 2 MB]"
            } else {
                result.ifBlank { "(Service \"$trimmed\" returned empty dump)" }
            }
        }

    suspend fun loadSystemProperties(): List<SysPropEntry> = withContext(Dispatchers.IO) {
        val raw = runCommandCapture(listOf("/system/bin/getprop"), timeoutSec = 5, maxBytes = 2 * 1024 * 1024)
        val regex = Regex("""^\[([^\]]+)\]: \[(.*)]$""")
        raw.lineSequence()
            .mapNotNull { line ->
                regex.matchEntire(line)?.let { m ->
                    SysPropEntry(m.groupValues[1], m.groupValues[2])
                }
            }
            .sortedBy { it.key }
            .toList()
    }

    suspend fun loadRunningApps(context: Context): List<RunningAppFilter> = withContext(Dispatchers.IO) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return@withContext emptyList()
        val pm = context.packageManager
        val byPkg = LinkedHashMap<String, Pair<Int, MutableSet<String>>>()
        runCatching {
            am.runningAppProcesses.orEmpty().forEach { proc ->
                val pkgs = proc.pkgList?.takeIf { it.isNotEmpty() } ?: arrayOf(proc.processName)
                pkgs.forEach { pkg ->
                    val entry = byPkg.getOrPut(pkg) { proc.uid to LinkedHashSet() }
                    entry.second.add(proc.pid.toString())
                }
            }
        }
        byPkg.entries.map { (pkg, pair) ->
            val label = runCatching {
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(ai).toString()
            }.getOrDefault(pkg)
            RunningAppFilter(
                packageName = pkg,
                label = label,
                uid = pair.first,
                pids = pair.second,
            )
        }.sortedBy { it.label.lowercase() }
    }

    suspend fun loadInstalledApps(context: Context): List<InstalledAppItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        runCatching {
            pm.getInstalledApplications(0)
                .filter { it.packageName != context.packageName }
                .map { ai ->
                    val isSys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName)
                    InstalledAppItem(
                        packageName = ai.packageName,
                        label = label,
                        isSystem = isSys,
                    )
                }
                .sortedWith(compareBy<InstalledAppItem> { it.isSystem }.thenBy { it.label.lowercase() })
        }.getOrDefault(emptyList())
    }

    fun getExportsDir(context: Context): File =
        File(context.filesDir, EXPORTS_DIR).apply { mkdirs() }

    suspend fun listSavedExports(context: Context): List<SavedCaptureFile> = withContext(Dispatchers.IO) {
        getExportsDir(context)
            .listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.map {
                SavedCaptureFile(
                    name = it.name,
                    path = it.absolutePath,
                    sizeBytes = it.length(),
                    lastModifiedMs = it.lastModified(),
                )
            }
            ?: emptyList()
    }

    suspend fun deleteSavedExport(path: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { File(path).delete() }.getOrDefault(false)
    }

    suspend fun saveTextExport(
        context: Context,
        prefix: String,
        content: String,
        scrubPrivateData: Boolean = false,
        extension: String = "txt",
    ): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val device = Build.DEVICE.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val fileName = "${prefix}_${device}_${stamp}.$extension"
        val file = File(getExportsDir(context), fileName)
        val payload = if (scrubPrivateData) LogPrivacyScrubber.scrub(content) else content
        file.writeText(payload, Charsets.UTF_8)
        mirrorToDownloads(context, file, "text/plain")
        file
    }

    /**
     * Generates a comprehensive developer diagnostic ZIP containing device info, logcat,
     * kernel logcat, full dmesg, extracted SELinux AVC denials, generated audit2allow rules,
     * getprop, and recent crashes.
     */
    suspend fun exportDebugBundle(
        context: Context,
        scrubPrivateData: Boolean = false,
    ): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val device = Build.DEVICE.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val fileName = "zerolog_bundle_${device}_${stamp}.zip"
        val outFile = File(getExportsDir(context), fileName)

        val kernelInfo = loadKernelInfo()
        val logcatAll = dumpLogcatOnce(
            setOf(LogBuffer.MAIN, LogBuffer.SYSTEM, LogBuffer.RADIO, LogBuffer.EVENTS, LogBuffer.CRASH),
            tailLines = 12000,
        )
        val logcatKernel = dumpLogcatOnce(setOf(LogBuffer.KERNEL), tailLines = 8000)
        val (dmesgLines, dmesgSource) = loadDmesgSnapshot()
        val dmesgText = dmesgLines.joinToString("\n") { it.raw }
        val propsRaw = runCommandCapture(listOf("/system/bin/getprop"), timeoutSec = 5, maxBytes = 2 * 1024 * 1024)
        val dropbox = loadDropboxEntries(context, maxEntries = 20)

        val avcSequence = (dmesgLines.asSequence().map { it.raw } +
            logcatKernel.lineSequence() +
            logcatAll.lineSequence())
            .filter { it.contains("avc: denied", ignoreCase = true) || it.contains("avc:  denied", ignoreCase = true) }
            .distinct()
            .toList()
        val avcLines = buildString {
            appendLine("# SELinux AVC Denials extracted from dmesg & logcat (${avcSequence.size} lines)")
            avcSequence.forEach { appendLine(it) }
        }
        val audit2Allow = SelinuxAudit2Allow.generate(avcSequence.asSequence()).formattedText

        val deviceSummary = buildString {
            appendLine("ZeroLog Diagnostic Bundle")
            appendLine("Captured: ${formatTimestamp(System.currentTimeMillis())}")
            appendLine("Privacy Scrubbed: $scrubPrivateData")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("Build: ${Build.DISPLAY} (${Build.FINGERPRINT})")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("ZeroOne Version: ${SystemProperties.get("ro.zeroone.display.version", SystemProperties.get("ro.zeroone.version", "unknown"))}")
            appendLine("SELinux: ${kernelInfo.selinuxStatus}")
            appendLine("Uptime: ${kernelInfo.uptimeFormatted} | Load: ${kernelInfo.loadAvg}")
            appendLine("Memory: ${kernelInfo.memSummary}")
            appendLine("Kernel Source: $dmesgSource (zerologd=${kernelInfo.daemonOnline})")
            appendLine("Kernel Version: ${kernelInfo.version}")
            appendLine()
            appendLine("=== Kernel Cmdline ===")
            appendLine(kernelInfo.cmdline)
            if (kernelInfo.bootconfig.isNotEmpty()) {
                appendLine()
                appendLine("=== Bootconfig ===")
                appendLine(kernelInfo.bootconfig)
            }
            if (kernelInfo.modules.isNotEmpty()) {
                appendLine()
                appendLine("=== Loaded Kernel Modules (${kernelInfo.modules.size}) ===")
                kernelInfo.modules.forEach { m ->
                    appendLine("${m.name} ${m.sizeBytes} ${m.refCount} ${m.state}")
                }
            }
        }

        val crashesSummary = buildString {
            if (dropbox.isEmpty()) {
                appendLine("No recent DropBox crash/ANR/tombstone/last_kmsg records.")
            } else {
                dropbox.forEach { rec ->
                    appendLine("========================================")
                    appendLine("[${rec.category.label}] ${rec.tag} @ ${formatTimestamp(rec.timestampMs)}")
                    appendLine("========================================")
                    appendLine(rec.fullText)
                    appendLine()
                }
            }
        }

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            fun putText(name: String, text: String) {
                val payload = if (scrubPrivateData) LogPrivacyScrubber.scrub(text) else text
                zip.putNextEntry(ZipEntry(name))
                zip.write(payload.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            putText("device_info.txt", deviceSummary)
            putText("dmesg.txt", dmesgText)
            putText("logcat_all.txt", logcatAll)
            putText("logcat_kernel.txt", logcatKernel)
            putText("avc_denials.txt", avcLines)
            putText("audit2allow_rules.te", audit2Allow)
            putText("getprop.txt", propsRaw)
            putText("recent_crashes_dropbox.txt", crashesSummary)
        }

        mirrorToDownloads(context, outFile, "application/zip")
        outFile
    }

    /**
     * One-tap diagnostic preset snapshot: captures logcat for the preset's buffers,
     * full dmesg, and live Binder dumpsys output for every service in the preset.
     */
    suspend fun exportPresetBundle(
        context: Context,
        preset: DiagnosticPreset,
        scrubPrivateData: Boolean = false,
    ): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val device = Build.DEVICE.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val fileName = "zerolog_${preset.id}_${device}_${stamp}.zip"
        val outFile = File(getExportsDir(context), fileName)

        val logcatRaw = dumpLogcatOnce(preset.buffers, tailLines = 12000)
        val (dmesgLines, _) = loadDmesgSnapshot()
        val dmesgRaw = dmesgLines.joinToString("\n") { it.raw }
        val dumps = preset.dumpsysServices.associateWith { svc -> runDumpsys(svc) }

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            fun putText(name: String, text: String) {
                val payload = if (scrubPrivateData) LogPrivacyScrubber.scrub(text) else text
                zip.putNextEntry(ZipEntry(name))
                zip.write(payload.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            putText(
                "preset_info.txt",
                "Preset: ${preset.title} (${preset.subtitle})\n" +
                    "Device: ${Build.MODEL} (${Build.DEVICE})\n" +
                    "Captured: ${formatTimestamp(System.currentTimeMillis())}\n" +
                    "Buffers: ${preset.buffers.joinToString { it.cliName }}\n" +
                    "Services: ${preset.dumpsysServices.joinToString()}\n" +
                    "Privacy Scrubbed: $scrubPrivateData\n",
            )
            putText("logcat.txt", logcatRaw)
            putText("dmesg.txt", dmesgRaw)
            if (preset.avcOnly) {
                val avc = (dmesgLines.asSequence().map { it.raw } + logcatRaw.lineSequence())
                    .filter { it.contains("avc:", ignoreCase = true) && it.contains("denied", ignoreCase = true) }
                    .distinct()
                    .toList()
                putText("audit2allow_rules.te", SelinuxAudit2Allow.generate(avc.asSequence()).formattedText)
            }
            dumps.forEach { (svc, out) ->
                val safe = svc.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                putText("dumpsys_$safe.txt", out)
            }
        }

        mirrorToDownloads(context, outFile, "application/zip")
        outFile
    }

    fun mirrorToDownloads(context: Context, file: File, mimeType: String) {
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/ZeroLog")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }.onFailure {
            Log.w(TAG, "Unable to mirror ${file.name} to Downloads/ZeroLog", it)
        }
    }

    fun createShareIntent(context: Context, file: File): Intent {
        val mime = if (file.name.endsWith(".zip", ignoreCase = true)) "application/zip" else "text/plain"
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "org.zeroone.zerolog.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun formatTimestamp(ms: Long): String =
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(ms))

    fun formatFileSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }

    private fun readDropboxEntryText(entry: DropBoxManager.Entry): String {
        val input = entry.inputStream ?: return entry.getText(64 * 1024) ?: ""
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (total < MAX_DROPBOX_ENTRY_BYTES) {
                val n = stream.read(buf)
                if (n <= 0) break
                val take = n.coerceAtMost(MAX_DROPBOX_ENTRY_BYTES - total)
                out.write(buf, 0, take)
                total += take
            }
            out.toString(Charsets.UTF_8.name())
        }
    }

    private fun runCommandCapture(cmd: List<String>, timeoutSec: Long, maxBytes: Int): String {
        return runCatching {
            val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = ByteArrayOutputStream()
            val readerThread = Thread {
                try {
                    process.inputStream.use { input ->
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (total < maxBytes) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            val take = n.coerceAtMost(maxBytes - total)
                            out.write(buf, 0, take)
                            total += take
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }
            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
            }
            readerThread.join(1000)
            out.toString(Charsets.UTF_8.name())
        }.getOrDefault("")
    }

    private fun parseMemSummary(meminfo: String): String {
        var totalKb = 0L
        var availKb = 0L
        meminfo.lineSequence().forEach { line ->
            when {
                line.startsWith("MemTotal:") ->
                    totalKb = line.filter { it.isDigit() }.toLongOrNull() ?: 0L
                line.startsWith("MemAvailable:") ->
                    availKb = line.filter { it.isDigit() }.toLongOrNull() ?: 0L
            }
        }
        if (totalKb <= 0L) return "—"
        val usedGb = (totalKb - availKb).coerceAtLeast(0L) / (1024.0 * 1024.0)
        val totalGb = totalKb / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f / %.1f GB", usedGb, totalGb)
    }

    private fun parseModules(raw: String): List<KernelModuleInfo> {
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"))
                if (parts.size < 4) return@mapNotNull null
                KernelModuleInfo(
                    name = parts[0],
                    sizeBytes = parts[1].toLongOrNull() ?: 0L,
                    refCount = parts[2].toIntOrNull() ?: 0,
                    state = parts.getOrNull(4) ?: parts[3],
                )
            }
            .sortedBy { it.name }
            .toList()
    }

    private fun readThermalZones(): List<Pair<String, String>> {
        val dir = File("/sys/class/thermal")
        val zones = dir.listFiles { f -> f.name.startsWith("thermal_zone") } ?: return emptyList()
        return zones.mapNotNull { z ->
            runCatching {
                val type = File(z, "type").readText().trim()
                val rawTemp = File(z, "temp").readText().trim().toIntOrNull() ?: return@runCatching null
                val c = if (rawTemp > 1000) rawTemp / 1000.0 else rawTemp.toDouble()
                if (c < -20.0 || c > 150.0) return@runCatching null
                type to String.format(Locale.US, "%.1f°C", c)
            }.getOrNull()
        }.sortedBy { it.first }.take(12)
    }

    private fun formatUptime(sec: Long): String {
        val days = sec / 86400
        val hours = (sec % 86400) / 3600
        val mins = (sec % 3600) / 60
        return when {
            days > 0 -> "${days}d ${hours}h ${mins}m"
            hours > 0 -> "${hours}h ${mins}m"
            else -> "${mins}m ${sec % 60}s"
        }
    }
}
