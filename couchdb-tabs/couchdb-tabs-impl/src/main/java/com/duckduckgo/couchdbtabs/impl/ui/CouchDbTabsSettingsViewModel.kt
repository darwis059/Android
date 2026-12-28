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
import com.duckduckgo.couchdbtabs.impl.CouchDbConfig
import com.duckduckgo.couchdbtabs.impl.CouchDbTabsSettings
import com.duckduckgo.couchdbtabs.impl.R
import com.duckduckgo.couchdbtabs.impl.RealCouchDbTabSync
import com.duckduckgo.couchdbtabs.impl.SyncError
import com.duckduckgo.couchdbtabs.impl.parseServerUrl
import com.duckduckgo.di.scopes.ActivityScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@ContributesViewModel(ActivityScope::class)
class CouchDbTabsSettingsViewModel @Inject constructor(
    private val tabSync: RealCouchDbTabSync,
) : ViewModel() {

    data class Form(
        val serverUrl: String,
        val database: String,
        val username: String,
        val password: String,
        val deviceName: String,
        val enabled: Boolean,
    ) {
        override fun toString(): String = "Form"
    }

    data class FormErrors(
        @StringRes val serverUrl: Int? = null,
        @StringRes val database: Int? = null,
        @StringRes val username: Int? = null,
        @StringRes val password: Int? = null,
        @StringRes val deviceName: Int? = null,
    )

    data class ViewState(
        val settings: CouchDbTabsSettings? = null,
        val busy: Boolean = false,
        val errors: FormErrors = FormErrors(),
    )

    sealed interface Command {
        data class FillForm(val settings: CouchDbTabsSettings) : Command
        data class ShowMessage(@StringRes val messageRes: Int) : Command
    }

    private val _viewState = MutableStateFlow(ViewState())
    val viewState: StateFlow<ViewState> = _viewState.asStateFlow()

    private val _commands = Channel<Command>(Channel.BUFFERED)
    val commands: Flow<Command> = _commands.receiveAsFlow()

    init {
        runBusy {
            val settings = tabSync.getSettings()
            _commands.send(Command.FillForm(settings))
            if (!settings.storageAvailable) showMessage(SyncError.STORAGE.messageRes)
        }
    }

    fun onSaveClicked(form: Form) = runBusy {
        val config = validate(form) ?: return@runBusy
        if (!tabSync.getSettings().storageAvailable) {
            showMessage(SyncError.STORAGE.messageRes)
            return@runBusy
        }
        tabSync.saveSettings(config, form.deviceName.trim(), form.enabled)
        when (val result = tabSync.syncNow()) {
            TabSyncResult.Success -> showMessage(R.string.couchDbTabsSynced)
            TabSyncResult.NotConfigured -> showMessage(R.string.couchDbTabsSaved)
            is TabSyncResult.Failure -> showMessage(result.messageRes)
        }
        _commands.send(Command.FillForm(tabSync.getSettings()))
    }

    fun onTestClicked(form: Form) = runBusy {
        val config = validate(form) ?: return@runBusy
        showMessage(tabSync.testConnection(config)?.messageRes ?: R.string.couchDbTabsTestPassed)
    }

    fun onRemoveClicked() = runBusy {
        val error = tabSync.removeThisDevice()
        showMessage(error?.messageRes ?: R.string.couchDbTabsRemoved)
        if (error == null) _commands.send(Command.FillForm(tabSync.getSettings()))
    }

    private suspend fun validate(form: Form): CouchDbConfig? {
        val saved = tabSync.getSettings().config
        val serverUrl = parseServerUrl(form.serverUrl)
        val database = form.database.trim()
        val username = form.username.trim()
        // A saved password is only reused for the server it was entered for.
        val password = form.password.ifEmpty { saved?.password?.takeIf { saved.serverUrl == serverUrl }.orEmpty() }
        val required = R.string.couchDbTabsFieldRequired
        val errors = FormErrors(
            serverUrl = R.string.couchDbTabsFieldServerInvalid.takeIf { serverUrl == null },
            database = required.takeIf { database.isEmpty() },
            username = required.takeIf { username.isEmpty() },
            password = when {
                password.isNotEmpty() -> null
                saved != null && serverUrl != null -> R.string.couchDbTabsFieldPasswordNewServer
                else -> required
            },
            deviceName = required.takeIf { form.deviceName.isBlank() },
        )
        _viewState.update { it.copy(errors = errors) }
        if (serverUrl == null || errors != FormErrors()) return null
        return CouchDbConfig(serverUrl = serverUrl, database = database, username = username, password = password)
    }

    private suspend fun showMessage(@StringRes messageRes: Int) = _commands.send(Command.ShowMessage(messageRes))

    private fun runBusy(block: suspend () -> Unit) {
        if (_viewState.value.busy) return
        _viewState.update { it.copy(busy = true) }
        viewModelScope.launch {
            block()
            val settings = tabSync.getSettings()
            _viewState.update { it.copy(settings = settings, busy = false) }
        }
    }
}
