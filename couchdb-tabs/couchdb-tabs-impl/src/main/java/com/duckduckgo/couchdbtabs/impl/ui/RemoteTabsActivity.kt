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
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle.State.STARTED
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.duckduckgo.app.tabs.BrowserNav
import com.duckduckgo.browsermode.api.BrowserMode
import com.duckduckgo.codegen.annotations.ContributeToActivityStarter
import com.duckduckgo.codegen.annotations.InjectWith
import com.duckduckgo.common.ui.DuckDuckGoActivity
import com.duckduckgo.common.ui.viewbinding.viewBinding
import com.duckduckgo.common.utils.edgetoedge.EdgeToEdgeHandler
import com.duckduckgo.couchdbtabs.api.CouchDbTabsSettingsScreen
import com.duckduckgo.couchdbtabs.api.RemoteTabsScreen
import com.duckduckgo.couchdbtabs.impl.R
import com.duckduckgo.couchdbtabs.impl.SyncedTab
import com.duckduckgo.couchdbtabs.impl.databinding.ActivityRemoteTabsBinding
import com.duckduckgo.couchdbtabs.impl.ui.RemoteTabsViewModel.Command
import com.duckduckgo.couchdbtabs.impl.ui.RemoteTabsViewModel.ViewState
import com.duckduckgo.di.scopes.ActivityScope
import com.duckduckgo.navigation.api.GlobalActivityStarter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

@InjectWith(ActivityScope::class)
@ContributeToActivityStarter(RemoteTabsScreen::class)
class RemoteTabsActivity : DuckDuckGoActivity() {

    @Inject
    lateinit var globalActivityStarter: GlobalActivityStarter

    @Inject
    lateinit var browserNav: BrowserNav

    @Inject
    lateinit var edgeToEdgeHandler: EdgeToEdgeHandler

    private val viewModel: RemoteTabsViewModel by bindViewModel()
    private val binding: ActivityRemoteTabsBinding by viewBinding()
    private val adapter = RemoteTabsAdapter(::openTab)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableTransparentEdgeToEdge()
        setContentView(binding.root)
        setupToolbar(binding.includeToolbar.toolbar)
        edgeToEdgeHandler.applyHorizontalSystemBarInsets(binding.root)
        edgeToEdgeHandler.applyStatusBarInsets(binding.includeToolbar.appBarLayout)
        edgeToEdgeHandler.applyScrollableNavigationBarInsets(binding.remoteTabs)

        binding.remoteTabs.layoutManager = LinearLayoutManager(this)
        binding.remoteTabs.adapter = adapter

        viewModel.viewState.flowWithLifecycle(lifecycle, STARTED).onEach { render(it) }.launchIn(lifecycleScope)
        viewModel.commands.flowWithLifecycle(lifecycle, STARTED).onEach { process(it) }.launchIn(lifecycleScope)
    }

    override fun onStop() {
        super.onStop()
        // The PIN screen covers only the browser, so this list must not be what the user returns to.
        if (!isChangingConfigurations) finish()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_remote_tabs, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.refreshRemoteTabs -> {
            viewModel.refresh()
            true
        }
        R.id.openCouchDbTabsSettings -> {
            openSettings()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun render(state: ViewState) {
        adapter.submitDevices(state.devices)
        binding.statusText.isVisible = state.statusRes != null
        state.statusRes?.let { binding.statusText.setText(it) }
    }

    private fun process(command: Command) {
        when (command) {
            Command.OpenSettings -> openSettings()
        }
    }

    private fun openSettings() {
        globalActivityStarter.start(this, CouchDbTabsSettingsScreen)
        finish()
    }

    private fun openTab(tab: SyncedTab) {
        startActivity(browserNav.openInNewTab(this, tab.url, mode = BrowserMode.REGULAR))
        finish()
    }
}
