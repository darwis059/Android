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

package com.duckduckgo.couchdbtabs.impl

import androidx.lifecycle.LifecycleOwner
import com.duckduckgo.app.di.AppCoroutineScope
import com.duckduckgo.app.lifecycle.MainProcessLifecycleObserver
import com.duckduckgo.app.tabs.model.TabRepository
import com.duckduckgo.browsermode.api.BrowserMode
import com.duckduckgo.browsermode.api.BrowserModeDataProvider
import com.duckduckgo.common.utils.DispatcherProvider
import com.duckduckgo.di.scopes.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@SingleIn(AppScope::class)
@ContributesIntoSet(
    scope = AppScope::class,
    binding = binding<MainProcessLifecycleObserver>(),
)
class TabSyncObserver @Inject constructor(
    private val tabSync: RealCouchDbTabSync,
    private val tabRepositoryProvider: BrowserModeDataProvider<TabRepository>,
    private val dispatchers: DispatcherProvider,
    @AppCoroutineScope private val appCoroutineScope: CoroutineScope,
) : MainProcessLifecycleObserver {

    @OptIn(FlowPreview::class)
    override fun onCreate(owner: LifecycleOwner) {
        appCoroutineScope.launch(dispatchers.io()) {
            tabRepositoryProvider.forMode(BrowserMode.REGULAR).flowTabs
                // Previews and access times also update the tab rows, and neither is uploaded.
                .map { it.toSyncedTabs() }
                .distinctUntilChanged()
                .debounce(UPLOAD_DELAY_MILLIS)
                .collect { tabSync.uploadIfChanged() }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        appCoroutineScope.launch(dispatchers.io()) { tabSync.syncNow() }
    }

    override fun onStop(owner: LifecycleOwner) {
        appCoroutineScope.launch(dispatchers.io()) { tabSync.uploadIfChanged() }
    }

    companion object {
        const val UPLOAD_DELAY_MILLIS = 5_000L
    }
}
