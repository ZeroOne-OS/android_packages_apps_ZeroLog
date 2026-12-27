/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import org.zeroone.support.expressive.LocalZeroOneToast
import org.zeroone.support.expressive.NavPlace
import org.zeroone.support.expressive.ZeroOneFrame
import org.zeroone.support.expressive.ZeroOneNavBar
import org.zeroone.zerolog.data.SystemDiagnosticsRepository
import org.zeroone.zerolog.ui.screens.CrashTab
import org.zeroone.zerolog.ui.screens.DumpsysScreen
import org.zeroone.zerolog.ui.screens.KernelScreen
import org.zeroone.zerolog.ui.screens.KernelTab
import org.zeroone.zerolog.ui.screens.LogTab
import org.zeroone.zerolog.ui.screens.LogcatScreen
import org.zeroone.zerolog.ui.screens.PropsScreen
import org.zeroone.zerolog.ui.screens.SystemTab
import org.zeroone.zerolog.ui.theme.ZeroLogTheme

class MainActivity : ComponentActivity() {

    private val viewModel: ZeroLogViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ZeroLogTheme {
                ZeroLogRoot(
                    viewModel = viewModel,
                    // Opened from another app, the arrow leads back there
                    onLeave = if (isTaskRoot) null else ({ finish() }),
                    onShareFile = { file ->
                        val intent = SystemDiagnosticsRepository.createShareIntent(this, file)
                        startActivity(Intent.createChooser(intent, file.name))
                    },
                )
            }
        }
    }
}

private enum class Page(val tab: Page? = null) {
    LOG, KERNEL, CRASHES, SYSTEM,
    FULL_LOG(LOG), FULL_KERNEL(KERNEL), DUMPSYS(SYSTEM), PROPS(SYSTEM),
}

private val PLACES = listOf(
    NavPlace(Page.LOG.name, "Logcat", Icons.Rounded.Terminal),
    NavPlace(Page.KERNEL.name, "Kernel", Icons.Rounded.Memory),
    NavPlace(Page.CRASHES.name, "Crashes", Icons.Rounded.BugReport),
    NavPlace(Page.SYSTEM.name, "System", Icons.Rounded.SettingsSuggest),
)

@Composable
private fun ZeroLogRoot(
    viewModel: ZeroLogViewModel,
    onLeave: (() -> Unit)?,
    onShareFile: (java.io.File) -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(Page.LOG) }

    LaunchedEffect(page) {
        when (page.tab ?: page) {
            Page.KERNEL -> viewModel.ensureKernelLoaded()
            Page.CRASHES -> {
                viewModel.ensureVaultLoaded()
                viewModel.refreshSavedExports()
            }
            Page.SYSTEM -> viewModel.ensureSystemLoaded()
            else -> {}
        }
    }
    // From a long list back to its tab, from a tab back to the first one, then out
    BackHandler(enabled = page != Page.LOG) { page = page.tab ?: Page.LOG }

    val bar: (@Composable () -> Unit)? = if (page.tab == null) {
        { ZeroOneNavBar(PLACES, selected = page.name, onSelect = { page = Page.valueOf(it) }) }
    } else {
        null
    }
    ZeroOneFrame(key = page, bottomBar = bar) {
        val toast = LocalZeroOneToast.current
        LaunchedEffect(toast) {
            viewModel.events.collect { ev ->
                when (ev) {
                    is UiEvent.Toast -> toast?.show(ev.message)
                    is UiEvent.ShareFile -> onShareFile(ev.file)
                }
            }
        }
        val up: () -> Unit = { page = page.tab ?: Page.LOG }
        Crossfade(targetState = page, label = "zerolog_page") { shown ->
            when (shown) {
                Page.LOG -> LogTab(viewModel, onLeave) { page = Page.FULL_LOG }
                Page.KERNEL -> KernelTab(viewModel, onLeave) { page = Page.FULL_KERNEL }
                Page.CRASHES -> CrashTab(viewModel, onLeave)
                Page.SYSTEM -> SystemTab(
                    viewModel = viewModel,
                    onBack = onLeave,
                    onOpenDumpsys = { page = Page.DUMPSYS },
                    onOpenProps = { page = Page.PROPS },
                )
                Page.FULL_LOG -> LogcatScreen(viewModel, up)
                Page.FULL_KERNEL -> KernelScreen(viewModel, up)
                Page.DUMPSYS -> DumpsysScreen(viewModel, up)
                Page.PROPS -> PropsScreen(viewModel, up)
            }
        }
    }
}
