/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.zeroone.zerolog.R
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.data.ZeroLogDaemonClient
import org.zeroone.zerolog.ui.MainActivity

data class RecordingStatus(
    val isRecording: Boolean = false,
    val fileName: String = "",
    val linesCaptured: Long = 0L,
    val bytesCaptured: Long = 0L,
    val startedAtMs: Long = 0L,
    val lastSavedPath: String? = null,
)

class LogRecorderService : Service() {

    private val running = AtomicBoolean(false)
    @Volatile
    private var logcatProcess: Process? = null
    private var workerThread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRecordingAndFinish()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                if (running.compareAndSet(false, true)) {
                    ensureChannel()
                    val buffers = intent?.getStringArrayListExtra(EXTRA_BUFFERS)
                        ?.takeIf { it.isNotEmpty() }
                        ?: arrayListOf("main", "system", "kernel", "radio", "events", "crash")
                    startRecording(buffers)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startRecording(buffers: List<String>) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val device = Build.DEVICE.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val outFile = File(
            SystemDiagnosticsRepository.getExportsDir(this),
            "zerolog_rec_${device}_${stamp}.log",
        )
        val startedMs = System.currentTimeMillis()
        _status.value = RecordingStatus(
            isRecording = true,
            fileName = outFile.name,
            linesCaptured = 0L,
            bytesCaptured = 0L,
            startedAtMs = startedMs,
            lastSavedPath = _status.value.lastSavedPath,
        )

        startForeground(
            NOTIF_ID_RECORDING,
            buildRecordingNotification(outFile.name, 0L, 0L),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )

        workerThread = Thread({
            var lineCount = 0L
            var byteCount = 0L
            var lastUiUpdate = 0L
            val cmd = mutableListOf("/system/bin/logcat", "-v", "threadtime,uid")
            buffers.forEach { b ->
                cmd.add("-b")
                cmd.add(b)
            }
            try {
                BufferedWriter(FileWriter(outFile, false), 32 * 1024).use { writer ->
                    val header = buildString {
                        appendLine("# ZeroLog Capture · ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
                        appendLine("# Started: ${SystemDiagnosticsRepository.formatTimestamp(startedMs)}")
                        appendLine("# Buffers: ${buffers.joinToString(", ")}")
                        appendLine("================================================================")
                    }
                    writer.write(header)
                    byteCount += header.length

                    val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
                    logcatProcess = proc
                    BufferedReader(InputStreamReader(proc.inputStream), 16 * 1024).use { reader ->
                        while (running.get()) {
                            val line = reader.readLine() ?: break
                            writer.write(line)
                            writer.newLine()
                            lineCount++
                            byteCount += line.length + 1
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdate >= 1000L) {
                                lastUiUpdate = now
                                writer.flush()
                                _status.value = _status.value.copy(
                                    linesCaptured = lineCount,
                                    bytesCaptured = byteCount,
                                )
                                updateRecordingNotification(outFile.name, lineCount, byteCount)
                            }
                        }
                    }

                    // Append a fresh kernel dmesg snapshot at the end of the recording
                    val dmesg = ZeroLogDaemonClient.readDmesgFull()
                    if (!dmesg.isNullOrBlank()) {
                        writer.newLine()
                        writer.write("==================== DMESG SNAPSHOT ====================\n")
                        writer.write(dmesg)
                        writer.newLine()
                    }
                    writer.flush()
                }
                SystemDiagnosticsRepository.mirrorToDownloads(this, outFile, "text/plain")
                _status.value = RecordingStatus(
                    isRecording = false,
                    fileName = outFile.name,
                    linesCaptured = lineCount,
                    bytesCaptured = outFile.length(),
                    startedAtMs = startedMs,
                    lastSavedPath = outFile.absolutePath,
                )
                postSavedNotification(outFile)
            } catch (t: Throwable) {
                Log.e(TAG, "Recording loop ended with error", t)
                _status.value = _status.value.copy(isRecording = false)
            } finally {
                running.set(false)
                logcatProcess?.let { p ->
                    runCatching { p.destroy() }
                    runCatching {
                        if (!p.waitFor(300, TimeUnit.MILLISECONDS)) p.destroyForcibly()
                    }
                }
                logcatProcess = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }, "ZeroLogRecorder").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopRecordingAndFinish() {
        running.set(false)
        logcatProcess?.let { p ->
            runCatching { p.destroy() }
        }
    }

    override fun onDestroy() {
        stopRecordingAndFinish()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_recording),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notif_channel_recording_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildRecordingNotification(fileName: String, lines: Long, bytes: Long): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LogRecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val sizeStr = SystemDiagnosticsRepository.formatFileSize(bytes)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_zerolog)
            .setContentTitle(getString(R.string.notif_recording_title))
            .setContentText("$lines lines · $sizeStr · $fileName")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_tile_zerolog),
                    getString(R.string.notif_recording_stop),
                    stopIntent,
                ).build()
            )
            .build()
    }

    private fun updateRecordingNotification(fileName: String, lines: Long, bytes: Long) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID_RECORDING, buildRecordingNotification(fileName, lines, bytes))
    }

    private fun postSavedNotification(file: File) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val shareIntent = PendingIntent.getActivity(
            this,
            3,
            Intent.createChooser(
                SystemDiagnosticsRepository.createShareIntent(this, file),
                file.name,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_zerolog)
            .setContentTitle(getString(R.string.notif_saved_title))
            .setContentText("${file.name} (${SystemDiagnosticsRepository.formatFileSize(file.length())}) · Downloads/ZeroLog")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_tile_zerolog),
                    "Share",
                    shareIntent,
                ).build()
            )
            .build()
        nm.notify(NOTIF_ID_SAVED, notif)
    }

    companion object {
        private const val TAG = "LogRecorderService"
        private const val CHANNEL_ID = "zerolog_recording"
        private const val NOTIF_ID_RECORDING = 9101
        private const val NOTIF_ID_SAVED = 9102

        const val ACTION_START = "org.zeroone.zerolog.action.START_RECORDING"
        const val ACTION_STOP = "org.zeroone.zerolog.action.STOP_RECORDING"
        const val EXTRA_BUFFERS = "buffers"

        private val _status = MutableStateFlow(RecordingStatus())
        val status: StateFlow<RecordingStatus> = _status.asStateFlow()

        fun start(context: Context, buffers: List<String> = emptyList()) {
            val intent = Intent(context, LogRecorderService::class.java).apply {
                action = ACTION_START
                if (buffers.isNotEmpty()) {
                    putStringArrayListExtra(EXTRA_BUFFERS, ArrayList(buffers))
                }
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LogRecorderService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
