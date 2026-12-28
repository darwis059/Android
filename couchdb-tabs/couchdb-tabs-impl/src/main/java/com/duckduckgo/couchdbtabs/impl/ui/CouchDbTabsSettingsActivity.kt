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

import android.os.Bundle
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.lifecycle.Lifecycle.State.STARTED
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.duckduckgo.codegen.annotations.ContributeToActivityStarter
import com.duckduckgo.codegen.annotations.InjectWith
import com.duckduckgo.common.ui.DuckDuckGoActivity
import com.duckduckgo.common.ui.viewbinding.viewBinding
import com.duckduckgo.common.utils.edgetoedge.EdgeToEdgeHandler
import com.duckduckgo.couchdbtabs.api.CouchDbTabsSettingsScreen
import com.duckduckgo.couchdbtabs.impl.CouchDbTabsSettings
import com.duckduckgo.couchdbtabs.impl.R
import com.duckduckgo.couchdbtabs.impl.databinding.ActivityCouchdbTabsSettingsBinding
import com.duckduckgo.couchdbtabs.impl.ui.CouchDbTabsSettingsViewModel.Command
import com.duckduckgo.couchdbtabs.impl.ui.CouchDbTabsSettingsViewModel.Form
import com.duckduckgo.couchdbtabs.impl.ui.CouchDbTabsSettingsViewModel.ViewState
import com.duckduckgo.di.scopes.ActivityScope
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

@InjectWith(ActivityScope::class)
@ContributeToActivityStarter(CouchDbTabsSettingsScreen::class)
class CouchDbTabsSettingsActivity : DuckDuckGoActivity() {

    @Inject
    lateinit var edgeToEdgeHandler: EdgeToEdgeHandler

    private val viewModel: CouchDbTabsSettingsViewModel by bindViewModel()
    private val binding: ActivityCouchdbTabsSettingsBinding by viewBinding()
    private var syncEnabled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableTransparentEdgeToEdge()
        setContentView(binding.root)
        setupToolbar(binding.includeToolbar.toolbar)
        edgeToEdgeHandler.applyHorizontalSystemBarInsets(binding.root)
        edgeToEdgeHandler.applyStatusBarInsets(binding.includeToolbar.appBarLayout)
        edgeToEdgeHandler.applyScrollableNavigationBarInsets(binding.contentScrollView)

        binding.enabledSwitch.setOnCheckedChangeListener { _, isChecked -> syncEnabled = isChecked }
        binding.saveButton.setOnClickListener { viewModel.onSaveClicked(readForm()) }
        binding.testButton.setOnClickListener { viewModel.onTestClicked(readForm()) }
        binding.removeButton.setOnClickListener { viewModel.onRemoveClicked() }

        viewModel.viewState.flowWithLifecycle(lifecycle, STARTED).onEach { render(it) }.launchIn(lifecycleScope)
        viewModel.commands.flowWithLifecycle(lifecycle, STARTED).onEach { process(it) }.launchIn(lifecycleScope)
    }

    private fun readForm() = Form(
        serverUrl = binding.serverUrl.text,
        database = binding.database.text,
        username = binding.username.text,
        password = binding.password.text,
        deviceName = binding.deviceName.text,
        enabled = syncEnabled,
    )

    private fun fillForm(settings: CouchDbTabsSettings) {
        binding.enabledSwitch.setIsChecked(settings.enabled)
        binding.deviceName.text = settings.deviceName
        binding.password.text = ""
        settings.config?.let {
            binding.serverUrl.text = it.serverUrl.toString()
            binding.database.text = it.database
            binding.username.text = it.username
            binding.password.hint = getString(R.string.couchDbTabsPasswordSaved)
        }
    }

    private fun render(state: ViewState) {
        with(binding) {
            serverUrl.error = state.errors.serverUrl.toText()
            database.error = state.errors.database.toText()
            username.error = state.errors.username.toText()
            password.error = state.errors.password.toText()
            deviceName.error = state.errors.deviceName.toText()
            saveButton.isEnabled = !state.busy
            testButton.isEnabled = !state.busy
            removeButton.isEnabled = !state.busy && state.settings?.config != null
            syncStatus.text = state.settings?.let(::statusText)
        }
    }

    private fun statusText(settings: CouchDbTabsSettings): String = when {
        settings.lastError != null -> getString(R.string.couchDbTabsLastError, getString(settings.lastError.messageRes))
        settings.lastSyncMillis != null ->
            getString(R.string.couchDbTabsLastSync, DateUtils.getRelativeTimeSpanString(settings.lastSyncMillis))
        else -> getString(R.string.couchDbTabsNeverSynced)
    }

    private fun process(command: Command) {
        when (command) {
            is Command.FillForm -> fillForm(command.settings)
            is Command.ShowMessage -> Snackbar.make(binding.root, command.messageRes, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun Int?.toText(): String? = this?.let { getString(it) }
}
