/*
 * Copyright (C) 2026 XiaoTong6666
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.xiaotong6666.fusehide.ui.core.model

import androidx.compose.runtime.Immutable
import io.github.xiaotong6666.uihelper.mode.UiMode

@Immutable
data class HideConfigDiff(
    val hasDifferences: Boolean,
    val summary: String,
    val details: String,
)

@Immutable
data class HookStatusUiState(
    val infoText: String,
    val statusText: String,
    val isHooked: Boolean,
    val backend: HookBackend?,
    val hookedPackage: String?,
    val hookedPid: Int,
    val hookCheckCompleted: Boolean,
    val runtimeCapabilityMessage: Int? = null,
)

enum class HookBackend {
    Xposed,
    Zygisk,
}

@Immutable
data class ConfigUiState(
    val configStatusText: String,
    val lastAckTokenText: String,
    val lastAckResultText: String,
    val lastApplyTimeText: String,
    val draftVsAppliedDiff: HideConfigDiff,
    val appliedConfigSnapshotText: String,
    val appliedConfigQueryPending: Boolean,
    val hasAppliedConfig: Boolean,
    val highlightConfigResults: Boolean,
    val configResultsScrollToken: Int,
    val currentHideConfig: io.github.xiaotong6666.fusehide.config.HideConfig,
)

@Immutable
data class DebugUiState(
    val pathText: String,
    val pathText2: String,
    val outputText: String,
)

@Immutable
data class ConfigCallbacks(
    val onStatusClick: () -> Unit,
    val onConfigUpdate: (io.github.xiaotong6666.fusehide.config.HideConfig) -> Unit,
    val onApplyConfigClick: () -> Unit,
    val onResetConfigClick: () -> Unit,
)

@Immutable
data class DebugCallbacks(
    val onStatusClick: () -> Unit,
    val onPathChanged: (String) -> Unit,
    val onPath2Changed: (String) -> Unit,
    val onStatClick: () -> Unit,
    val onAccessClick: () -> Unit,
    val onListClick: () -> Unit,
    val onOpenClick: () -> Unit,
    val onGetConClick: () -> Unit,
    val onCreateClick: () -> Unit,
    val onMkdirClick: () -> Unit,
    val onMoveClick: () -> Unit,
    val onRmdirClick: () -> Unit,
    val onUnlinkClick: () -> Unit,
    val onAllPkgClick: () -> Unit,
    val onInsertZwjClick: () -> Unit,
    val onClearClick: () -> Unit,
    val onResetClick: () -> Unit,
    val onCopyAllClick: () -> Unit,
    val onSelfDataClick: () -> Unit,
)

enum class MainDestination {
    Home,
    Config,
    Probe,
    Settings,
}

@Immutable
data class HomeCallbacks(
    val onStatusClick: () -> Unit,
    val onConfigSyncClick: () -> Unit,
    val onRestartMediaProvider: () -> Unit,
)

@Immutable
data class SettingsUiState(
    val uiMode: UiMode,
    val enableMiuixBlur: Boolean,
    val enableMiuixFloatingBottomBar: Boolean,
    val enableDebugLogging: Boolean,
    val launcherIconHidden: Boolean,
)

@Immutable
data class SettingsCallbacks(
    val onToggleUiMode: () -> Unit,
    val onToggleMiuixBlur: () -> Unit,
    val onToggleMiuixFloatingBottomBar: () -> Unit,
    val onToggleDebugLogging: () -> Unit,
    val onToggleLauncherIcon: () -> Unit,
)
