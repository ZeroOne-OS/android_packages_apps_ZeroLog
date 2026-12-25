/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.service

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.TaskStackListener
import android.app.WindowConfiguration
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Display
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.zeroone.zerolog.R
import org.zeroone.zerolog.data.AutomationConfig
import org.zeroone.zerolog.data.LogBuffer
import org.zeroone.zerolog.data.LogPrivacyScrubber
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.data.ZeroLogDaemonClient
import org.zeroone.zerolog.data.ZeroLogPrefs
import org.zeroone.zerolog.ui.MainActivity

data class AutomationRuntimeStatus(
    val running: Boolean = false,
    val blackboxBufferedLines: Int = 0,
    val blackboxWindowSec: Int = 120,
    val crashSafeBytes: Long = 0,
    val activeTriggerLabel: String = "",
    val autoCapturesCount: Int = 0,
)

/**
 * Unified background automation engine for ZeroLog. Only runs when at least one trigger
 * or the Blackbox Rolling Buffer is enabled by the user:
 * - Blackbox / Dashcam rolling ring buffer (60s / 2m / 5m) with 1-tap instant dump
 * - Recording to the storage that outlives a hang or sudden restart ([CrashSafeRecorder])
 * - Crash / ANR / Native Tombstone / Watchdog auto-capture watcher
 * - Voice Call / VoIP AudioManager mode trigger
 * - App-Launch foreground watcher trigger (TaskStackListener)
 * - Power plug/unplug & severe thermal status trigger
 */
class ZeroLogAutomationService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val streamRunning = AtomicBoolean(false)

    @Volatile
    private var config: AutomationConfig = AutomationConfig()
    @Volatile
    private var logcatProcess: Process? = null
    private var logcatThread: Thread? = null

    private val ringLock = Any()
    private val ringLines = ArrayDeque<Pair<Long, String>>(MAX_RING_LINES)

    @Volatile
    private var lastCrashDumpMs = 0L
    @Volatile
    private var lastThermalDumpMs = 0L
    @Volatile
    private var callAutoRecording = false
    @Volatile
    private var activeAppRecordingPkg: String? = null

    private var audioModeListener: AudioManager.OnModeChangedListener? = null
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var powerReceiverRegistered = false
    private var taskListenerRegistered = false

    private val crashSafe by lazy {
        CrashSafeRecorder(this) { file -> postCaptureNotification("sudden_stop", file) }
    }
    private var shutdownReceiverRegistered = false

    private val shutdownReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = crashSafe.stop(discard = false)
    }

    private val restartStreamRunnable = Runnable {
        if (config.anyBackgroundAutomationEnabled) reconcileWatchers()
    }

    private val checkForegroundRunnable = Runnable { evaluateForegroundApp() }

    private val taskStackListener = object : TaskStackListener() {
        override fun onTaskStackChanged() = scheduleForegroundCheck()
        override fun onTaskMovedToFront(taskInfo: ActivityManager.RunningTaskInfo) = scheduleForegroundCheck()
        override fun onTaskRemoved(taskId: Int) = scheduleForegroundCheck()
        override fun onTaskFocusChanged(taskId: Int, focused: Boolean) = scheduleForegroundCheck()
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!config.powerThermalTriggerEnabled) return
            val label = when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> "power_connected"
                Intent.ACTION_POWER_DISCONNECTED -> "power_disconnected"
                else -> return
            }
            dumpTriggerCaptureAsync(
                reason = label,
                windowSec = 45,
                extraDumpsys = listOf("battery", "power"),
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        config = ZeroLogPrefs.load(this)
        // Always enter foreground immediately so startForegroundService() never hits the 5s FGS timeout
        startForeground(
            NOTIF_ID_AUTOMATION,
            buildStatusNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )

        when (intent?.action) {
            ACTION_DUMP_BLACKBOX -> {
                val window = config.blackboxWindowSec
                dumpTriggerCaptureAsync(
                    reason = "blackbox_${window}s",
                    windowSec = window,
                    extraDumpsys = emptyList(),
                    fallbackTailIfCold = true,
                )
                if (!config.anyBackgroundAutomationEnabled) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            ACTION_STOP -> {
                teardownAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        if (!config.anyBackgroundAutomationEnabled) {
            teardownAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        reconcileWatchers()
        return START_STICKY
    }

    private fun reconcileWatchers() {
        val cfg = config

        // 1. Shared logcat stream for Blackbox + Crash/ANR watcher + Power/Thermal rolling context
        val needsRing = cfg.blackboxEnabled || cfg.crashSafeEnabled || cfg.crashWatcherEnabled ||
            cfg.powerThermalTriggerEnabled
        if (cfg.crashSafeEnabled) {
            if (!shutdownReceiverRegistered) {
                registerReceiver(shutdownReceiver, IntentFilter(Intent.ACTION_SHUTDOWN), RECEIVER_NOT_EXPORTED)
                shutdownReceiverRegistered = true
            }
            crashSafe.start()
        } else {
            crashSafe.stop(discard = true)
        }
        if (needsRing) {
            startSharedLogcatStream()
        } else {
            stopSharedLogcatStream()
        }

        // 2. Voice Call / VoIP trigger
        val am = getSystemService(AudioManager::class.java)
        if (cfg.callTriggerEnabled && audioModeListener == null && am != null) {
            val listener = AudioManager.OnModeChangedListener { mode ->
                handleAudioModeChanged(mode)
            }
            audioModeListener = listener
            am.addOnModeChangedListener(mainExecutor, listener)
        } else if (!cfg.callTriggerEnabled && audioModeListener != null && am != null) {
            runCatching { am.removeOnModeChangedListener(audioModeListener!!) }
            audioModeListener = null
            if (callAutoRecording) {
                callAutoRecording = false
                LogRecorderService.stop(this)
            }
        }

        // 3. App-launch foreground watcher
        val needsAppWatch = cfg.appTriggerEnabled && cfg.appTriggerPackages.isNotEmpty()
        if (needsAppWatch && !taskListenerRegistered) {
            runCatching {
                ActivityTaskManager.getService().registerTaskStackListener(taskStackListener)
                taskListenerRegistered = true
                scheduleForegroundCheck()
            }.onFailure { Log.w(TAG, "Unable to register TaskStackListener", it) }
        } else if (!needsAppWatch && taskListenerRegistered) {
            mainHandler.removeCallbacks(checkForegroundRunnable)
            runCatching {
                ActivityTaskManager.getService().unregisterTaskStackListener(taskStackListener)
            }
            taskListenerRegistered = false
            if (activeAppRecordingPkg != null) {
                activeAppRecordingPkg = null
                LogRecorderService.stop(this)
            }
        }

        // 4. Charging + Severe Thermal trigger
        val pm = getSystemService(PowerManager::class.java)
        if (cfg.powerThermalTriggerEnabled) {
            if (!powerReceiverRegistered) {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                }
                registerReceiver(powerReceiver, filter, RECEIVER_NOT_EXPORTED)
                powerReceiverRegistered = true
            }
            if (thermalListener == null && pm != null) {
                val listener = PowerManager.OnThermalStatusChangedListener { status ->
                    if (status >= PowerManager.THERMAL_STATUS_SEVERE) {
                        val now = System.currentTimeMillis()
                        if (now - lastThermalDumpMs >= 60_000L) {
                            lastThermalDumpMs = now
                            dumpTriggerCaptureAsync(
                                reason = "thermal_status_$status",
                                windowSec = 60,
                                extraDumpsys = listOf("thermalservice", "power"),
                            )
                        }
                    }
                }
                thermalListener = listener
                pm.addThermalStatusListener(mainExecutor, listener)
            }
        } else {
            if (powerReceiverRegistered) {
                runCatching { unregisterReceiver(powerReceiver) }
                powerReceiverRegistered = false
            }
            if (thermalListener != null && pm != null) {
                runCatching { pm.removeThermalStatusListener(thermalListener!!) }
                thermalListener = null
            }
        }

        updateStatusState()
        refreshNotification()
    }

    private fun startSharedLogcatStream() {
        if (!streamRunning.compareAndSet(false, true)) return
        logcatThread = Thread({
            val cmd = listOf(
                "/system/bin/logcat",
                "-v", "threadtime,uid",
                "-T", "1",
                "-b", "main",
                "-b", "system",
                "-b", "kernel",
                "-b", "radio",
                "-b", "crash",
            )
            var lastUiPush = 0L
            try {
                val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
                logcatProcess = proc
                BufferedReader(InputStreamReader(proc.inputStream), 16 * 1024).use { reader ->
                    while (streamRunning.get()) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) continue
                        val now = System.currentTimeMillis()
                        val cutoff = now - (config.blackboxWindowSec.coerceAtLeast(60) * 1000L)
                        synchronized(ringLock) {
                            while (ringLines.size >= MAX_RING_LINES ||
                                (ringLines.isNotEmpty() && ringLines.first().first < cutoff)
                            ) {
                                ringLines.removeFirst()
                            }
                            ringLines.addLast(now to line)
                        }

                        if (config.crashSafeEnabled) crashSafe.add(line)

                        if (config.crashWatcherEnabled && isCrashTriggerLine(line)) {
                            if (now - lastCrashDumpMs >= CRASH_COOLDOWN_MS) {
                                lastCrashDumpMs = now
                                // Give 1.5s for the full stacktrace/tombstone tail to flush into the ring
                                mainHandler.postDelayed({
                                    dumpTriggerCaptureAsync(
                                        reason = "crash_auto",
                                        windowSec = 60,
                                        extraDumpsys = emptyList(),
                                    )
                                }, 1500L)
                            }
                        }

                        if (now - lastUiPush >= 2000L) {
                            lastUiPush = now
                            updateStatusState()
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Shared automation logcat loop stopped", t)
            } finally {
                // Still wanted, so logcat itself ended: logd restarted, for example
                if (streamRunning.getAndSet(false)) mainHandler.postDelayed(restartStreamRunnable, 3000L)
                logcatProcess?.let { p ->
                    runCatching { p.destroy() }
                    runCatching {
                        if (!p.waitFor(300, TimeUnit.MILLISECONDS)) p.destroyForcibly()
                    }
                }
                logcatProcess = null
            }
        }, "ZeroLogBlackbox").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopSharedLogcatStream() {
        streamRunning.set(false)
        logcatProcess?.let { p -> runCatching { p.destroy() } }
        synchronized(ringLock) { ringLines.clear() }
    }

    private fun isCrashTriggerLine(line: String): Boolean {
        if (line.contains("ZeroLog")) return false
        return line.contains("FATAL EXCEPTION:") ||
            line.contains("Fatal signal ") ||
            line.contains("ANR in ") ||
            line.contains("*** *** *** *** ***") ||
            line.contains("WATCHDOG KILLING SYSTEM PROCESS")
    }

    private fun handleAudioModeChanged(mode: Int) {
        if (!config.callTriggerEnabled) return
        val inCall = mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_CALL_SCREENING
        if (inCall && !callAutoRecording) {
            callAutoRecording = true
            if (!LogRecorderService.status.value.isRecording) {
                LogRecorderService.start(
                    context = this,
                    buffers = listOf("main", "system", "kernel", "radio", "crash"),
                    sourceTag = "call_auto",
                    extraDumpsysServices = listOf("audio", "media.audio_flinger", "telecom"),
                )
            }
            updateStatusState("Recording voice call")
            refreshNotification()
        } else if (!inCall && callAutoRecording) {
            callAutoRecording = false
            LogRecorderService.stop(this)
            updateStatusState("")
            refreshNotification()
        }
    }

    private fun scheduleForegroundCheck() {
        mainHandler.removeCallbacks(checkForegroundRunnable)
        mainHandler.postDelayed(checkForegroundRunnable, 200L)
    }

    private fun evaluateForegroundApp() {
        if (!config.appTriggerEnabled || config.appTriggerPackages.isEmpty()) return
        val am = getSystemService(ActivityManager::class.java) ?: return
        val topPkg = runCatching {
            val tasks = am.getRunningTasks(8)
            val task = tasks.firstOrNull {
                it.displayId == Display.DEFAULT_DISPLAY &&
                    it.isVisible() &&
                    it.configuration.windowConfiguration.windowingMode !in FLOATING_MODES
            }
            task?.topActivity?.packageName ?: task?.baseActivity?.packageName
        }.getOrNull()

        val targets = config.appTriggerPackages
        if (topPkg != null && topPkg in targets) {
            if (activeAppRecordingPkg != topPkg) {
                activeAppRecordingPkg = topPkg
                val shortName = topPkg.substringAfterLast('.')
                if (!LogRecorderService.status.value.isRecording) {
                    LogRecorderService.start(
                        context = this,
                        buffers = listOf("main", "system", "kernel", "crash"),
                        sourceTag = "app_$shortName",
                    )
                }
                updateStatusState("Recording $shortName")
                refreshNotification()
            }
        } else if (activeAppRecordingPkg != null) {
            activeAppRecordingPkg = null
            LogRecorderService.stop(this)
            updateStatusState("")
            refreshNotification()
        }
    }

    private fun dumpTriggerCaptureAsync(
        reason: String,
        windowSec: Int,
        extraDumpsys: List<String>,
        fallbackTailIfCold: Boolean = false,
    ) {
        Thread({
            try {
                val now = System.currentTimeMillis()
                val cutoff = now - (windowSec * 1000L)
                val snapshotLines = synchronized(ringLock) {
                    ringLines.filter { it.first >= cutoff }.map { it.second }
                }

                val scrub = ZeroLogPrefs.load(this).privacyScrubEnabled
                val logBody = if (snapshotLines.isNotEmpty()) {
                    snapshotLines.joinToString("\n")
                } else if (fallbackTailIfCold) {
                    runBlocking {
                        SystemDiagnosticsRepository.dumpLogcatSince(
                            setOf(LogBuffer.MAIN, LogBuffer.SYSTEM, LogBuffer.KERNEL, LogBuffer.RADIO, LogBuffer.CRASH),
                            sinceMs = cutoff,
                        )
                    }
                } else {
                    ""
                }

                val dmesg = ZeroLogDaemonClient.readDmesgFull().orEmpty()
                val fullContent = buildString {
                    appendLine("# ZeroLog Auto-Capture · Reason: $reason")
                    appendLine("# Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
                    appendLine("# Captured: ${SystemDiagnosticsRepository.formatTimestamp(now)} · Window: ${windowSec}s")
                    appendLine("# Privacy Scrub: $scrub")
                    appendLine("================================================================")
                    appendLine(logBody)
                    extraDumpsys.forEach { svc ->
                        val out = runBlocking { SystemDiagnosticsRepository.runDumpsys(svc) }
                        if (out.isNotBlank()) {
                            appendLine()
                            appendLine("==================== DUMPSYS $svc ====================")
                            appendLine(out)
                        }
                    }
                    if (dmesg.isNotBlank()) {
                        appendLine()
                        appendLine("==================== DMESG SNAPSHOT ====================")
                        appendLine(dmesg)
                    }
                }

                val payload = if (scrub) LogPrivacyScrubber.scrub(fullContent) else fullContent
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))
                val device = Build.DEVICE.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val safeReason = reason.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(28)
                val file = File(
                    SystemDiagnosticsRepository.getExportsDir(this),
                    "zerolog_${safeReason}_${device}_${stamp}.log",
                )
                file.writeText(payload, Charsets.UTF_8)
                SystemDiagnosticsRepository.mirrorToDownloads(this, file, "text/plain")

                _runtimeStatus.value = _runtimeStatus.value.copy(
                    autoCapturesCount = _runtimeStatus.value.autoCapturesCount + 1,
                )
                postCaptureNotification(reason, file)
            } catch (t: Throwable) {
                Log.e(TAG, "Auto-capture dump failed for $reason", t)
            }
        }, "ZeroLogDump").apply {
            isDaemon = true
            start()
        }
    }

    private fun updateStatusState(activeLabel: String? = null) {
        val count = synchronized(ringLock) { ringLines.size }
        _runtimeStatus.value = _runtimeStatus.value.copy(
            running = config.anyBackgroundAutomationEnabled,
            blackboxBufferedLines = count,
            blackboxWindowSec = config.blackboxWindowSec,
            crashSafeBytes = crashSafe.storedBytes,
            activeTriggerLabel = activeLabel ?: _runtimeStatus.value.activeTriggerLabel,
        )
    }

    private fun teardownAll() {
        mainHandler.removeCallbacks(restartStreamRunnable)
        stopSharedLogcatStream()
        crashSafe.stop(discard = !ZeroLogPrefs.load(this).crashSafeEnabled)
        if (shutdownReceiverRegistered) {
            runCatching { unregisterReceiver(shutdownReceiver) }
            shutdownReceiverRegistered = false
        }
        val am = getSystemService(AudioManager::class.java)
        audioModeListener?.let { listener ->
            if (am != null) runCatching { am.removeOnModeChangedListener(listener) }
            audioModeListener = null
        }
        val pm = getSystemService(PowerManager::class.java)
        thermalListener?.let { listener ->
            if (pm != null) runCatching { pm.removeThermalStatusListener(listener) }
            thermalListener = null
        }
        if (powerReceiverRegistered) {
            runCatching { unregisterReceiver(powerReceiver) }
            powerReceiverRegistered = false
        }
        if (taskListenerRegistered) {
            mainHandler.removeCallbacks(checkForegroundRunnable)
            runCatching { ActivityTaskManager.getService().unregisterTaskStackListener(taskStackListener) }
            taskListenerRegistered = false
        }
        _runtimeStatus.value = AutomationRuntimeStatus(running = false)
    }

    override fun onDestroy() {
        teardownAll()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val statusChannel = NotificationChannel(
            CHANNEL_AUTOMATION,
            getString(R.string.notif_channel_automation),
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = getString(R.string.notif_channel_automation_desc)
            setShowBadge(false)
        }
        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS,
            getString(R.string.notif_channel_alerts),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = getString(R.string.notif_channel_alerts_desc)
        }
        nm.createNotificationChannel(statusChannel)
        nm.createNotificationChannel(alertChannel)
    }

    private fun buildStatusNotification(): Notification {
        val cfg = config
        val activeModes = buildList {
            if (cfg.blackboxEnabled) add("Blackbox ${cfg.blackboxWindowSec}s")
            if (cfg.crashSafeEnabled) add("Log on Storage")
            if (cfg.crashWatcherEnabled) add("Crash Watcher")
            if (cfg.callTriggerEnabled) add("Voice Call")
            if (cfg.appTriggerEnabled && cfg.appTriggerPackages.isNotEmpty()) {
                add("${cfg.appTriggerPackages.size} Apps")
            }
            if (cfg.powerThermalTriggerEnabled) add("Power/Thermal")
        }
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dumpIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, ZeroLogAutomationService::class.java).setAction(ACTION_DUMP_BLACKBOX),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            12,
            Intent(this, ZeroLogAutomationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_AUTOMATION)
            .setSmallIcon(R.drawable.ic_tile_zerolog)
            .setContentTitle("ZeroLog Guard active")
            .setContentText(activeModes.joinToString(" · "))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_tile_zerolog),
                    "Dump Last ${cfg.blackboxWindowSec}s",
                    dumpIntent,
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_tile_zerolog),
                    "Pause",
                    stopIntent,
                ).build()
            )
            .build()
    }

    private fun refreshNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (config.anyBackgroundAutomationEnabled) {
            nm.notify(NOTIF_ID_AUTOMATION, buildStatusNotification())
        }
    }

    private fun postCaptureNotification(reason: String, file: File) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            this,
            20,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val shareIntent = PendingIntent.getActivity(
            this,
            21 + (System.currentTimeMillis() % 1000).toInt(),
            Intent.createChooser(
                SystemDiagnosticsRepository.createShareIntent(this, file),
                file.name,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = when {
            reason == "sudden_stop" -> "The phone stopped suddenly. The log was kept"
            reason.startsWith("crash") -> "Crash auto-captured"
            reason.startsWith("blackbox") -> "Blackbox rolling log saved"
            reason.startsWith("thermal") -> "Thermal spike log captured"
            reason.startsWith("power") -> "Charging event log captured"
            else -> "ZeroLog capture saved"
        }
        val notif = Notification.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_tile_zerolog)
            .setContentTitle(title)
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
        nm.notify(NOTIF_ID_ALERT_BASE + (System.currentTimeMillis() % 50).toInt(), notif)
    }

    companion object {
        private const val TAG = "ZeroLogAutomation"
        private const val CHANNEL_AUTOMATION = "zerolog_automation"
        private const val CHANNEL_ALERTS = "zerolog_alerts"
        private const val NOTIF_ID_AUTOMATION = 9201
        private const val NOTIF_ID_ALERT_BASE = 9300

        private const val MAX_RING_LINES = 18_000
        private const val CRASH_COOLDOWN_MS = 25_000L

        private val FLOATING_MODES = setOf(
            WindowConfiguration.WINDOWING_MODE_FREEFORM,
            WindowConfiguration.WINDOWING_MODE_PINNED,
        )

        const val ACTION_SYNC = "org.zeroone.zerolog.action.SYNC_AUTOMATION"
        const val ACTION_DUMP_BLACKBOX = "org.zeroone.zerolog.action.DUMP_BLACKBOX"
        const val ACTION_STOP = "org.zeroone.zerolog.action.STOP_AUTOMATION"

        private val _runtimeStatus = MutableStateFlow(AutomationRuntimeStatus())
        val runtimeStatus: StateFlow<AutomationRuntimeStatus> = _runtimeStatus.asStateFlow()

        fun sync(context: Context) {
            val cfg = ZeroLogPrefs.load(context)
            if (cfg.anyBackgroundAutomationEnabled) {
                val intent = Intent(context, ZeroLogAutomationService::class.java).setAction(ACTION_SYNC)
                context.startForegroundService(intent)
            } else {
                val intent = Intent(context, ZeroLogAutomationService::class.java).setAction(ACTION_STOP)
                runCatching { context.stopService(intent) }
                _runtimeStatus.value = AutomationRuntimeStatus(running = false)
            }
        }

        fun dumpBlackboxNow(context: Context) {
            val intent = Intent(context, ZeroLogAutomationService::class.java).setAction(ACTION_DUMP_BLACKBOX)
            context.startForegroundService(intent)
        }
    }
}
