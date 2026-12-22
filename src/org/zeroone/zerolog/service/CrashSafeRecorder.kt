/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.service

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemProperties
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.zeroone.zerolog.data.LogPrivacyScrubber
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.data.ZeroLogDaemonClient
import org.zeroone.zerolog.data.ZeroLogPrefs

/**
 * Keeps the running log on the storage, so that it outlives a hang or a sudden restart. A log in
 * memory is gone then, and holding Power also wipes what the kernel had kept.
 *
 * Lines are written and synced every second, every five while the screen is off. [SEGMENTS] files
 * of [SEGMENT_BYTES] are kept, the oldest goes first. A normal shutdown leaves a mark. When the
 * phone starts again and the mark is missing, the last part becomes a report among the exports.
 */
class CrashSafeRecorder(
    private val context: Context,
    private val onRecovered: (File) -> Unit,
) {
    private val dir = File(context.filesDir, "crash_safe")
    private val sessionFile = File(dir, "session")
    private val cleanMark = File(dir, "clean")

    private val lock = Object()
    private var pending = StringBuilder()
    private var dropped = 0
    private var running = false
    private var thread: Thread? = null

    @Volatile
    var storedBytes = 0L
        private set

    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
            pending = StringBuilder()
            dropped = 0
        }
        thread = Thread(::run, "ZeroLogCrashSafe").apply {
            isDaemon = true
            start()
        }
    }

    fun add(line: String) {
        synchronized(lock) {
            if (!running) return
            if (pending.length > MAX_PENDING_CHARS) {
                dropped++
                return
            }
            pending.append(line).append('\n')
        }
    }

    /** Ends the recording in an orderly way, so the next start does not take it for a crash. */
    fun stop(discard: Boolean) {
        val worker = synchronized(lock) {
            val wasRunning = running
            running = false
            lock.notifyAll()
            if (wasRunning) thread else null
        }
        runCatching { worker?.join(2000) }
        thread = null
        if (discard) {
            dir.deleteRecursively()
        } else if (dir.isDirectory) {
            runCatching { writeSynced(cleanMark, "") }
        }
        storedBytes = 0
    }

    private fun run() {
        var out: FileOutputStream? = null
        try {
            val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
            val before = runCatching { sessionFile.readText().trim().toInt() }.getOrNull()
            if (before != null && before != boot) {
                // Whatever goes wrong with the report, the new recording has to start.
                if (!cleanMark.exists()) {
                    runCatching { report() }.onFailure { Log.e(TAG, "No report of the last stop", it) }
                }
                dir.deleteRecursively()
            }
            dir.mkdirs()
            cleanMark.delete()
            writeSynced(sessionFile, boot.toString())

            var number = (segments().lastOrNull()?.name?.removePrefix(PREFIX)?.toIntOrNull() ?: 0) + 1
            var size = 0L
            val power = context.getSystemService(PowerManager::class.java)
            while (true) {
                val (text, last) = synchronized(lock) {
                    if (running) {
                        lock.wait(if (power?.isInteractive != false) INTERVAL_MS else INTERVAL_IDLE_MS)
                    }
                    val taken = pending
                    pending = StringBuilder()
                    if (dropped > 0) taken.append("--- $dropped lines did not fit ---\n")
                    dropped = 0
                    taken to !running
                }
                if (text.isNotEmpty() && dir.usableSpace > MIN_FREE_BYTES) {
                    val stream = out ?: FileOutputStream(File(dir, PREFIX + "%06d".format(Locale.US, number)))
                        .also { out = it }
                    val bytes = text.toString().toByteArray(Charsets.UTF_8)
                    stream.write(bytes)
                    stream.fd.sync()
                    size += bytes.size
                    if (size >= SEGMENT_BYTES) {
                        stream.close()
                        out = null
                        size = 0
                        number++
                        segments().dropLast(SEGMENTS - 1).forEach { it.delete() }
                    }
                    storedBytes = segments().sumOf { it.length() }
                }
                if (last) break
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Recording to the storage stopped", t)
        } finally {
            runCatching { out?.close() }
            synchronized(lock) { running = false }
        }
    }

    private fun segments(): List<File> =
        dir.listFiles { f -> f.name.startsWith(PREFIX) }?.sortedBy { it.name }.orEmpty()

    private fun writeSynced(file: File, text: String) {
        FileOutputStream(file).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
    }

    /** Turns what is left of the last recording into a report. */
    private fun report() {
        val files = segments()
        if (files.isEmpty()) return
        val lastWrite = files.maxOf { it.lastModified() }

        var room = REPORT_BYTES
        val parts = ArrayDeque<ByteArray>()
        for (file in files.asReversed()) {
            if (room <= 0) break
            val take = minOf(file.length(), room).toInt()
            val bytes = ByteArray(take)
            RandomAccessFile(file, "r").use {
                it.seek(it.length() - take)
                it.readFully(bytes)
            }
            parts.addFirst(bytes)
            room -= take
        }

        val scrub = ZeroLogPrefs.load(context).privacyScrubEnabled
        val text = buildString {
            appendLine("# ZeroLog · The phone stopped without shutting down")
            appendLine("# Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) · ${Build.DISPLAY}")
            appendLine("# Last line stored: ${SystemDiagnosticsRepository.formatTimestamp(lastWrite)}")
            appendLine("# Start reason: ${SystemProperties.get("ro.boot.bootreason")} / ${SystemProperties.get("sys.boot.reason")}")
            appendLine("# Privacy Scrub: $scrub")
            val power = powerLines()
            if (power.isNotEmpty()) {
                appendLine("# What the power chip noted, over several starts:")
                power.forEach { appendLine("#   $it") }
            }
            appendLine("================================================================")
            parts.forEach { append(String(it, Charsets.UTF_8)) }
        }

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(lastWrite))
        val device = Build.DEVICE.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(SystemDiagnosticsRepository.getExportsDir(context), "zerolog_sudden_stop_${device}_$stamp.log")
        writeSynced(file, if (scrub) LogPrivacyScrubber.scrub(text) else text)
        SystemDiagnosticsRepository.mirrorToDownloads(context, file, "text/plain")
        onRecovered(file)
    }

    /** Qualcomm phones log why the power went off or on early in the start. */
    private fun powerLines(): List<String> {
        fun pick(lines: Sequence<String>) = lines.filter { POWER_LOG in it }
            .map { it.substringAfter(POWER_LOG).trim(' ', ':') }.take(40).toList()

        val fromKernel = pick(ZeroLogDaemonClient.readDmesgFull().orEmpty().lineSequence())
        if (fromKernel.isNotEmpty()) return fromKernel
        // The kernel's own buffer may have moved on already
        return runCatching {
            val process = ProcessBuilder("/system/bin/logcat", "-d", "-b", "kernel", "-e", POWER_LOG)
                .redirectErrorStream(true).start()
            val lines = process.inputStream.bufferedReader().use { pick(it.lineSequence()) }
            process.waitFor(2, TimeUnit.SECONDS)
            lines
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val TAG = "ZeroLogCrashSafe"
        const val PREFIX = "log_"
        const val POWER_LOG = "PMIC PON log"
        const val INTERVAL_MS = 1000L
        const val INTERVAL_IDLE_MS = 5000L
        const val SEGMENTS = 4
        const val SEGMENT_BYTES = 4L * 1024 * 1024
        const val REPORT_BYTES = 6L * 1024 * 1024
        const val MAX_PENDING_CHARS = 2 * 1024 * 1024
        const val MIN_FREE_BYTES = 500L * 1024 * 1024
    }
}
