/*
 * Copyright (c) 2026 DuckDuckGo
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

package com.duckduckgo.couchdbtabs.impl.ui

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duckduckgo.codegen.annotations.ContributesViewModel
import com.duckduckgo.couchdbtabs.api.TabSyncResult
import com.duckduckgo.couchdbtabs.impl.R
import com.duckduckgo.couchdbtabs.impl.RealCouchDbTabSync
import com.duckduckgo.couchdbtabs.impl.RemoteDevice
import com.duckduckgo.di.scopes.ActivityScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@ContributesViewModel(ActivityScope::class)
class RemoteTabsViewModel @Inject constructor(
    private val tabSync: RealCouchDbTabSync,
) : ViewModel() {

    data class ViewState(
        val devices: List<RemoteDevice> = emptyList(),
        @StringRes val statusRes: Int? = null,
    )

    sealed interface Command {
        data object OpenSettings : Command
    }

    private sealed interface Progress {
        data object Loading : Progress
        data object Idle : Progress
        data class Failed(@StringRes val messageRes: Int) : Progress
    }

    private val progress = MutableStateFlow<Progress>(Progress.Loading)
    private val _commands = Channel<Command>(Channel.BUFFERED)
    val commands: Flow<Command> = _commands.receiveAsFlow()

    val viewState: StateFlow<ViewState> = combine(tabSync.remoteDevices, progress) { devices, currentProgress ->
        val status = when (currentProgress) {
            is Progress.Failed -> currentProgress.messageRes
            Progress.Loading -> R.string.couchDbTabsLoading
            Progress.Idle -> R.string.couchDbTabsEmpty.takeIf { devices.isEmpty() }
        }
        ViewState(devices = devices, statusRes = status)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ViewState())

    init {
        refresh()
    }

    fun refresh() {
        progress.value = Progress.Loading
        viewModelScope.launch {
            when (val result = tabSync.syncNow()) {
                TabSyncResult.Success -> progress.value = Progress.Idle
                TabSyncResult.NotConfigured -> _commands.send(Command.OpenSettings)
                is TabSyncResult.Failure -> progress.value = Progress.Failed(result.messageRes)
            }
        }
    }
}
