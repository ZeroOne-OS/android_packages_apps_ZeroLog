/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.zeroone.zerolog.data.AutomationConfig
import org.zeroone.zerolog.data.DiagnosticPreset
import org.zeroone.zerolog.data.DropboxCategory
import org.zeroone.zerolog.data.DropboxRecord
import org.zeroone.zerolog.data.InstalledAppItem
import org.zeroone.zerolog.data.KernelInfo
import org.zeroone.zerolog.data.KernelLogLine
import org.zeroone.zerolog.data.LogBuffer
import org.zeroone.zerolog.data.LogEntry
import org.zeroone.zerolog.data.LogLevel
import org.zeroone.zerolog.data.RunningAppFilter
import org.zeroone.zerolog.data.SavedCaptureFile
import org.zeroone.zerolog.data.SelinuxAudit2Allow
import org.zeroone.zerolog.data.SysPropEntry
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.data.ZeroLogPrefs
import org.zeroone.zerolog.service.FloatingTriggerController
import org.zeroone.zerolog.service.LogRecorderService
import org.zeroone.zerolog.service.ZeroLogAutomationService

enum class KernelFilterMode(val label: String) {
    ALL("All"),
    WARN_ERR("Warn / Err"),
    AVC("SELinux AVC"),
}

data class LogcatUiState(
    val entries: List<LogEntry> = emptyList(),
    val selectedBuffers: Set<LogBuffer> = setOf(
        LogBuffer.MAIN,
        LogBuffer.SYSTEM,
        LogBuffer.KERNEL,
        LogBuffer.CRASH,
    ),
    val minLevel: LogLevel = LogLevel.VERBOSE,
    val searchQuery: String = "",
    val useRegex: Boolean = false,
    val caseSensitive: Boolean = false,
    val avcOnly: Boolean = false,
    val excludedTags: Set<String> = emptySet(),
    val pinnedIds: Set<Long> = emptySet(),
    val pinnedOnly: Boolean = false,
    val activePresetId: String? = null,
    val selectedApp: RunningAppFilter? = null,
    val runningApps: List<RunningAppFilter> = emptyList(),
    val isPaused: Boolean = false,
    val autoScroll: Boolean = true,
    val compactMode: Boolean = false,
    val totalReceived: Long = 0L,
)

data class KernelUiState(
    val lines: List<KernelLogLine> = emptyList(),
    val sourceLabel: String = "",
    val isLoading: Boolean = false,
    val liveTail: Boolean = false,
    val filterMode: KernelFilterMode = KernelFilterMode.ALL,
    val searchQuery: String = "",
    val info: KernelInfo = KernelInfo(),
)

data class VaultUiState(
    val records: List<DropboxRecord> = emptyList(),
    val isLoading: Boolean = false,
    val category: DropboxCategory = DropboxCategory.ALL,
    val searchQuery: String = "",
)

data class SystemUiState(
    val allServices: List<String> = SystemDiagnosticsRepository.CURATED_DUMPSYS_SERVICES,
    val selectedService: String = "audio",
    val dumpsysArgs: String = "",
    val dumpsysOutput: String = "",
    val dumpsysLoading: Boolean = false,
    val dumpsysSearch: String = "",
    val props: List<SysPropEntry> = emptyList(),
    val propsLoading: Boolean = false,
    val propsSearch: String = "",
    val savedExports: List<SavedCaptureFile> = emptyList(),
    val exportingBundle: Boolean = false,
    val exportingPresetId: String? = null,
    val installedApps: List<InstalledAppItem> = emptyList(),
)

sealed interface UiEvent {
    data class Toast(val message: String) : UiEvent
    data class ShareFile(val file: File) : UiEvent
}

class ZeroLogViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val MAX_LOGCAT_LINES = 12_000
        private const val MAX_KERNEL_LINES = 12_000
        private const val FLUSH_INTERVAL_MS = 160L
    }

    private val ringLock = Any()
    private val ringBuffer = ArrayDeque<LogEntry>(MAX_LOGCAT_LINES)
    @Volatile
    private var ringDirty = false
    @Volatile
    private var pausedFlag = false
    @Volatile
    private var receivedCount = 0L

    private var logcatJob: Job? = null
    private var flusherJob: Job? = null
    private var kernelTailJob: Job? = null

    private val _logcat = MutableStateFlow(LogcatUiState())
    val logcat: StateFlow<LogcatUiState> = _logcat.asStateFlow()

    private val _kernel = MutableStateFlow(KernelUiState())
    val kernel: StateFlow<KernelUiState> = _kernel.asStateFlow()

    private val _vault = MutableStateFlow(VaultUiState())
    val vault: StateFlow<VaultUiState> = _vault.asStateFlow()

    private val _system = MutableStateFlow(SystemUiState())
    val system: StateFlow<SystemUiState> = _system.asStateFlow()

    private val _automationConfig = MutableStateFlow(ZeroLogPrefs.load(application))
    val automationConfig: StateFlow<AutomationConfig> = _automationConfig.asStateFlow()

    val recordingStatus = LogRecorderService.status
    val automationRuntime = ZeroLogAutomationService.runtimeStatus
    val floatingOverlayVisible = FloatingTriggerController.isVisible

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var kernelLoadedOnce = false
    private var vaultLoadedOnce = false
    private var systemLoadedOnce = false

    init {
        startLogcatStream()
        startRingFlusher()
        refreshRunningApps()
        refreshSavedExports()
        if (_automationConfig.value.anyBackgroundAutomationEnabled) {
            ZeroLogAutomationService.sync(application)
        }
    }

    // ---- Logcat Stream & Filters ----

    private fun startRingFlusher() {
        flusherJob?.cancel()
        flusherJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(FLUSH_INTERVAL_MS)
                if (!ringDirty || pausedFlag) continue
                val snapshot = synchronized(ringLock) {
                    ringDirty = false
                    ringBuffer.toList()
                }
                _logcat.update { it.copy(entries = snapshot, totalReceived = receivedCount) }
            }
        }
    }

    private fun startLogcatStream() {
        logcatJob?.cancel()
        val buffers = _logcat.value.selectedBuffers
        logcatJob = viewModelScope.launch {
            runCatching {
                SystemDiagnosticsRepository.streamLogcat(buffers).collect { entry ->
                    if (pausedFlag) return@collect
                    synchronized(ringLock) {
                        if (ringBuffer.size >= MAX_LOGCAT_LINES) {
                            ringBuffer.removeFirst()
                        }
                        ringBuffer.addLast(entry)
                        receivedCount++
                        ringDirty = true
                    }
                }
            }
        }
    }

    fun toggleBuffer(buffer: LogBuffer) {
        val current = _logcat.value.selectedBuffers
        val next = if (buffer in current) {
            if (current.size == 1) current else current - buffer
        } else {
            current + buffer
        }
        if (next == current) return
        synchronized(ringLock) {
            ringBuffer.clear()
            ringDirty = false
        }
        _logcat.update { it.copy(selectedBuffers = next, entries = emptyList(), activePresetId = null) }
        startLogcatStream()
    }

    fun setAllBuffers() {
        synchronized(ringLock) {
            ringBuffer.clear()
            ringDirty = false
        }
        _logcat.update {
            it.copy(
                selectedBuffers = LogBuffer.entries.toSet(),
                entries = emptyList(),
                activePresetId = null,
            )
        }
        startLogcatStream()
    }

    fun applyDiagnosticPreset(preset: DiagnosticPreset) {
        val current = _logcat.value
        if (current.activePresetId == preset.id) {
            // Tap active preset again to clear preset filter
            _logcat.update {
                it.copy(
                    activePresetId = null,
                    searchQuery = "",
                    useRegex = false,
                    avcOnly = false,
                )
            }
            return
        }
        val buffersChanged = current.selectedBuffers != preset.buffers
        if (buffersChanged) {
            synchronized(ringLock) {
                ringBuffer.clear()
                ringDirty = false
            }
        }
        _logcat.update {
            it.copy(
                selectedBuffers = preset.buffers,
                entries = if (buffersChanged) emptyList() else it.entries,
                searchQuery = preset.regexFilter,
                useRegex = preset.regexFilter.isNotEmpty(),
                avcOnly = preset.avcOnly,
                activePresetId = preset.id,
            )
        }
        if (buffersChanged) startLogcatStream()
        _events.tryEmit(UiEvent.Toast("Applied ${preset.title} preset"))
    }

    fun setMinLevel(level: LogLevel) {
        _logcat.update { it.copy(minLevel = level) }
    }

    fun setSearchQuery(query: String) {
        _logcat.update { it.copy(searchQuery = query, activePresetId = null) }
    }

    fun toggleRegex() {
        _logcat.update { it.copy(useRegex = !it.useRegex) }
    }

    fun toggleCaseSensitive() {
        _logcat.update { it.copy(caseSensitive = !it.caseSensitive) }
    }

    fun toggleAvcOnly() {
        _logcat.update { it.copy(avcOnly = !it.avcOnly, activePresetId = null) }
    }

    fun togglePause() {
        val nextPaused = !_logcat.value.isPaused
        pausedFlag = nextPaused
        _logcat.update { it.copy(isPaused = nextPaused) }
    }

    fun setAutoScroll(enabled: Boolean) {
        _logcat.update { it.copy(autoScroll = enabled) }
    }

    fun toggleAutoScroll() {
        _logcat.update { it.copy(autoScroll = !it.autoScroll) }
    }

    fun toggleCompactMode() {
        _logcat.update { it.copy(compactMode = !it.compactMode) }
    }

    fun togglePinEntry(id: Long) {
        _logcat.update { state ->
            val next = if (id in state.pinnedIds) state.pinnedIds - id else state.pinnedIds + id
            state.copy(
                pinnedIds = next,
                pinnedOnly = if (next.isEmpty()) false else state.pinnedOnly,
            )
        }
    }

    fun togglePinnedOnly() {
        _logcat.update { it.copy(pinnedOnly = !it.pinnedOnly) }
    }

    fun clearPins() {
        _logcat.update { it.copy(pinnedIds = emptySet(), pinnedOnly = false) }
    }

    fun copyAllPinned() {
        val state = _logcat.value
        val pinnedText = state.entries
            .filter { it.id in state.pinnedIds }
            .joinToString("\n") { it.raw }
        if (pinnedText.isNotEmpty()) {
            copyText("${state.pinnedIds.size} pinned lines", pinnedText)
        }
    }

    fun setSelectedApp(app: RunningAppFilter?) {
        _logcat.update { it.copy(selectedApp = app) }
    }

    fun filterByTag(tag: String) {
        _logcat.update { it.copy(searchQuery = tag, useRegex = false, avcOnly = false, activePresetId = null) }
    }

    fun filterByPid(pid: String) {
        _logcat.update { it.copy(searchQuery = pid, useRegex = false, avcOnly = false, activePresetId = null) }
    }

    fun excludeTag(tag: String) {
        if (tag.isBlank()) return
        _logcat.update { it.copy(excludedTags = it.excludedTags + tag) }
    }

    fun clearExcludedTags() {
        _logcat.update { it.copy(excludedTags = emptySet()) }
    }

    fun clearLogcatView() {
        synchronized(ringLock) {
            ringBuffer.clear()
            ringDirty = false
        }
        _logcat.update { it.copy(entries = emptyList(), pinnedIds = emptySet(), pinnedOnly = false) }
    }

    fun clearLogdRingBuffer() {
        viewModelScope.launch {
            val ok = SystemDiagnosticsRepository.clearLogcatBuffers(_logcat.value.selectedBuffers)
            clearLogcatView()
            startLogcatStream()
            _events.tryEmit(UiEvent.Toast(if (ok) "Cleared logd ring buffer" else "Unable to clear logd buffer"))
        }
    }

    fun refreshRunningApps() {
        viewModelScope.launch {
            val apps = SystemDiagnosticsRepository.loadRunningApps(getApplication())
            _logcat.update { it.copy(runningApps = apps) }
        }
    }

    fun toggleBackgroundRecording() {
        val ctx = getApplication<Application>()
        if (recordingStatus.value.isRecording) {
            LogRecorderService.stop(ctx)
            FloatingTriggerController.refreshRecBadge()
            viewModelScope.launch {
                delay(600)
                refreshSavedExports()
            }
        } else {
            val bufs = _logcat.value.selectedBuffers.map { it.cliName }
            LogRecorderService.start(ctx, bufs)
            FloatingTriggerController.refreshRecBadge()
            _events.tryEmit(UiEvent.Toast("Recording logs in background"))
        }
    }

    fun dropMarker(note: String = "") {
        val n = LogRecorderService.dropMarker(note)
        _events.tryEmit(UiEvent.Toast("Dropped Marker #$n in logcat"))
    }

    fun toggleFloatingOverlay() {
        FloatingTriggerController.toggle(getApplication())
    }

    fun exportFilteredLogcat(filtered: List<LogEntry>, shareAfter: Boolean = false) {
        viewModelScope.launch {
            val scrub = _automationConfig.value.privacyScrubEnabled
            val content = filtered.joinToString("\n") { it.raw }
            val file = SystemDiagnosticsRepository.saveTextExport(
                context = getApplication(),
                prefix = "zerolog_logcat",
                content = content,
                scrubPrivateData = scrub,
            )
            refreshSavedExports()
            _events.tryEmit(UiEvent.Toast("Saved ${file.name} to Downloads/ZeroLog"))
            if (shareAfter) _events.tryEmit(UiEvent.ShareFile(file))
        }
    }

    // ---- Kernel / dmesg + SELinux audit2allow ----

    fun ensureKernelLoaded() {
        if (!kernelLoadedOnce) {
            kernelLoadedOnce = true
            refreshKernel()
        }
    }

    fun refreshKernel() {
        viewModelScope.launch {
            _kernel.update { it.copy(isLoading = true) }
            val info = SystemDiagnosticsRepository.loadKernelInfo()
            val (lines, source) = SystemDiagnosticsRepository.loadDmesgSnapshot()
            val capped = if (lines.size > MAX_KERNEL_LINES) {
                lines.subList(lines.size - MAX_KERNEL_LINES, lines.size)
            } else {
                lines
            }
            _kernel.update {
                it.copy(
                    lines = capped,
                    sourceLabel = source,
                    info = info,
                    isLoading = false,
                )
            }
        }
    }

    fun toggleKernelLiveTail() {
        val next = !_kernel.value.liveTail
        _kernel.update { it.copy(liveTail = next) }
        kernelTailJob?.cancel()
        if (next) {
            kernelTailJob = viewModelScope.launch {
                runCatching {
                    SystemDiagnosticsRepository.streamKernelLive().collect { line ->
                        _kernel.update { state ->
                            val updated = (state.lines + line).let { list ->
                                if (list.size > MAX_KERNEL_LINES) list.drop(list.size - MAX_KERNEL_LINES) else list
                            }
                            state.copy(lines = updated)
                        }
                    }
                }
            }
        }
    }

    fun setKernelFilterMode(mode: KernelFilterMode) {
        _kernel.update { it.copy(filterMode = mode) }
    }

    fun setKernelSearch(query: String) {
        _kernel.update { it.copy(searchQuery = query) }
    }

    fun buildAudit2Allow(): SelinuxAudit2Allow.Audit2AllowResult {
        val combined = _kernel.value.lines.asSequence().map { it.raw } +
            _logcat.value.entries.asSequence().map { it.raw }
        return SelinuxAudit2Allow.generate(combined)
    }

    fun exportAudit2Allow(rulesText: String, shareAfter: Boolean = false) {
        viewModelScope.launch {
            val file = SystemDiagnosticsRepository.saveTextExport(
                context = getApplication(),
                prefix = "zerolog_audit2allow",
                content = rulesText,
                scrubPrivateData = false,
                extension = "te",
            )
            refreshSavedExports()
            _events.tryEmit(UiEvent.Toast("Saved ${file.name}"))
            if (shareAfter) _events.tryEmit(UiEvent.ShareFile(file))
        }
    }

    fun exportKernelDmesg(filtered: List<KernelLogLine>, shareAfter: Boolean = false) {
        viewModelScope.launch {
            val scrub = _automationConfig.value.privacyScrubEnabled
            val content = filtered.joinToString("\n") { it.raw }
            val file = SystemDiagnosticsRepository.saveTextExport(
                context = getApplication(),
                prefix = "zerolog_dmesg",
                content = content,
                scrubPrivateData = scrub,
            )
            refreshSavedExports()
            _events.tryEmit(UiEvent.Toast("Saved ${file.name} to Downloads/ZeroLog"))
            if (shareAfter) _events.tryEmit(UiEvent.ShareFile(file))
        }
    }

    // ---- Vault (DropBox crashes / tombstones / ANR / last_kmsg) ----

    fun ensureVaultLoaded() {
        if (!vaultLoadedOnce) {
            vaultLoadedOnce = true
            refreshVault()
        }
    }

    fun refreshVault() {
        viewModelScope.launch {
            _vault.update { it.copy(isLoading = true) }
            val records = SystemDiagnosticsRepository.loadDropboxEntries(getApplication())
            _vault.update { it.copy(records = records, isLoading = false) }
        }
    }

    fun setVaultCategory(category: DropboxCategory) {
        _vault.update { it.copy(category = category) }
    }

    fun setVaultSearch(query: String) {
        _vault.update { it.copy(searchQuery = query) }
    }

    fun exportDropboxRecord(record: DropboxRecord, shareAfter: Boolean = false) {
        viewModelScope.launch {
            val scrub = _automationConfig.value.privacyScrubEnabled
            val safeTag = record.tag.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val file = SystemDiagnosticsRepository.saveTextExport(
                context = getApplication(),
                prefix = "zerolog_$safeTag",
                content = record.fullText,
                scrubPrivateData = scrub,
            )
            refreshSavedExports()
            _events.tryEmit(UiEvent.Toast("Saved ${file.name}"))
            if (shareAfter) _events.tryEmit(UiEvent.ShareFile(file))
        }
    }

    // ---- Automation, Blackbox, Triggers & Privacy Scrubber ----

    private fun updateAutomation(transform: (AutomationConfig) -> AutomationConfig) {
        val ctx = getApplication<Application>()
        val updated = transform(_automationConfig.value)
        _automationConfig.value = updated
        ZeroLogPrefs.save(ctx, updated)
        ZeroLogAutomationService.sync(ctx)
    }

    fun setBlackboxEnabled(enabled: Boolean) = updateAutomation { it.copy(blackboxEnabled = enabled) }

    fun setBlackboxWindowSec(seconds: Int) = updateAutomation { it.copy(blackboxWindowSec = seconds) }

    fun setCrashSafeEnabled(enabled: Boolean) = updateAutomation { it.copy(crashSafeEnabled = enabled) }

    fun setCrashWatcherEnabled(enabled: Boolean) = updateAutomation { it.copy(crashWatcherEnabled = enabled) }

    fun setCallTriggerEnabled(enabled: Boolean) = updateAutomation { it.copy(callTriggerEnabled = enabled) }

    fun setAppTriggerEnabled(enabled: Boolean) = updateAutomation { it.copy(appTriggerEnabled = enabled) }

    fun toggleAppTriggerPackage(packageName: String) = updateAutomation { cfg ->
        val next = if (packageName in cfg.appTriggerPackages) {
            cfg.appTriggerPackages - packageName
        } else {
            cfg.appTriggerPackages + packageName
        }
        cfg.copy(appTriggerPackages = next)
    }

    fun setPowerThermalTriggerEnabled(enabled: Boolean) =
        updateAutomation { it.copy(powerThermalTriggerEnabled = enabled) }

    fun setPrivacyScrubEnabled(enabled: Boolean) {
        val ctx = getApplication<Application>()
        val updated = _automationConfig.value.copy(privacyScrubEnabled = enabled)
        _automationConfig.value = updated
        ZeroLogPrefs.save(ctx, updated)
    }

    fun dumpBlackboxNow() {
        ZeroLogAutomationService.dumpBlackboxNow(getApplication())
        _events.tryEmit(UiEvent.Toast("Saving last ${_automationConfig.value.blackboxWindowSec}s + dmesg…"))
        viewModelScope.launch {
            delay(1200)
            refreshSavedExports()
        }
    }

    fun loadInstalledAppsIfNeeded() {
        if (_system.value.installedApps.isNotEmpty()) return
        viewModelScope.launch {
            val apps = SystemDiagnosticsRepository.loadInstalledApps(getApplication())
            _system.update { it.copy(installedApps = apps) }
        }
    }

    // ---- System (dumpsys / getprop / Bundle & Preset Exports) ----

    fun ensureSystemLoaded() {
        if (!systemLoadedOnce) {
            systemLoadedOnce = true
            viewModelScope.launch {
                val services = SystemDiagnosticsRepository.listBinderServices()
                _system.update { it.copy(allServices = services) }
            }
            refreshProps()
            refreshSavedExports()
        }
    }

    fun setSelectedService(service: String) {
        _system.update { it.copy(selectedService = service) }
    }

    fun setDumpsysArgs(args: String) {
        _system.update { it.copy(dumpsysArgs = args) }
    }

    fun setDumpsysSearch(query: String) {
        _system.update { it.copy(dumpsysSearch = query) }
    }

    fun runDumpsys(service: String = _system.value.selectedService, args: String = _system.value.dumpsysArgs) {
        viewModelScope.launch {
            _system.update { it.copy(selectedService = service, dumpsysLoading = true) }
            val output = SystemDiagnosticsRepository.runDumpsys(service, args)
            _system.update { it.copy(dumpsysOutput = output, dumpsysLoading = false) }
        }
    }

    fun exportDumpsysOutput(shareAfter: Boolean = false) {
        val output = _system.value.dumpsysOutput
        if (output.isBlank()) return
        val scrub = _automationConfig.value.privacyScrubEnabled
        val svc = _system.value.selectedService.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        viewModelScope.launch {
            val file = SystemDiagnosticsRepository.saveTextExport(
                context = getApplication(),
                prefix = "zerolog_dumpsys_$svc",
                content = output,
                scrubPrivateData = scrub,
            )
            refreshSavedExports()
            _events.tryEmit(UiEvent.Toast("Saved ${file.name}"))
            if (shareAfter) _events.tryEmit(UiEvent.ShareFile(file))
        }
    }

    fun refreshProps() {
        viewModelScope.launch {
            _system.update { it.copy(propsLoading = true) }
            val props = SystemDiagnosticsRepository.loadSystemProperties()
            _system.update { it.copy(props = props, propsLoading = false) }
        }
    }

    fun setPropsSearch(query: String) {
        _system.update { it.copy(propsSearch = query) }
    }

    fun refreshSavedExports() {
        viewModelScope.launch {
            val files = SystemDiagnosticsRepository.listSavedExports(getApplication())
            _system.update { it.copy(savedExports = files) }
        }
    }

    fun generateDebugBundle(shareAfter: Boolean = true) {
        if (_system.value.exportingBundle) return
        val scrub = _automationConfig.value.privacyScrubEnabled
        viewModelScope.launch {
            _system.update { it.copy(exportingBundle = true) }
            runCatching {
                SystemDiagnosticsRepository.exportDebugBundle(getApplication(), scrubPrivateData = scrub)
            }.onSuccess { zip ->
                refreshSavedExports()
                _events.tryEmit(UiEvent.Toast("Bundle saved: ${zip.name}"))
                if (shareAfter) _events.tryEmit(UiEvent.ShareFile(zip))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.Toast("Bundle failed: ${err.message}"))
            }
            _system.update { it.copy(exportingBundle = false) }
        }
    }

    fun exportPresetBundle(preset: DiagnosticPreset, shareAfter: Boolean = true) {
        if (_system.value.exportingPresetId != null) return
        val scrub = _automationConfig.value.privacyScrubEnabled
        viewModelScope.launch {
            _system.update { it.copy(exportingPresetId = preset.id) }
            runCatching {
                SystemDiagnosticsRepository.exportPresetBundle(getApplication(), preset, scrubPrivateData = scrub)
            }.onSuccess { zip ->
                refreshSavedExports()
                _events.tryEmit(UiEvent.Toast("Saved ${preset.title} ZIP"))
                if (shareAfter) _events.tryEmit(UiEvent.ShareFile(zip))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.Toast("Preset export failed: ${err.message}"))
            }
            _system.update { it.copy(exportingPresetId = null) }
        }
    }

    fun deleteExport(path: String) {
        viewModelScope.launch {
            SystemDiagnosticsRepository.deleteSavedExport(path)
            refreshSavedExports()
        }
    }

    fun shareExistingExport(path: String) {
        val file = File(path)
        if (file.exists()) {
            _events.tryEmit(UiEvent.ShareFile(file))
        }
    }

    fun copyText(label: String, text: String) {
        val cm = getApplication<Application>().getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        _events.tryEmit(UiEvent.Toast("Copied $label"))
    }

    override fun onCleared() {
        logcatJob?.cancel()
        flusherJob?.cancel()
        kernelTailJob?.cancel()
        super.onCleared()
    }
}
