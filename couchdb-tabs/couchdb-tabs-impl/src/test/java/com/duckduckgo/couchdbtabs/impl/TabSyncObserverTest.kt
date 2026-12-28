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

import com.duckduckgo.app.tabs.model.TabEntity
import com.duckduckgo.app.tabs.model.TabRepository
import com.duckduckgo.browsermode.api.BrowserMode
import com.duckduckgo.browsermode.api.BrowserModeDataProvider
import com.duckduckgo.common.test.CoroutineTestRule
import com.duckduckgo.couchdbtabs.impl.TabSyncObserver.Companion.UPLOAD_DELAY_MILLIS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class TabSyncObserverTest {

    @get:Rule
    val coroutineTestRule = CoroutineTestRule()

    private val tabSync: RealCouchDbTabSync = mock()
    private val tabs = MutableStateFlow(listOf(TabEntity(tabId = "1", url = "https://a.example/")))
    private val tabRepository: TabRepository = mock { whenever(it.flowTabs).thenReturn(tabs) }
    private val repositoryProvider: BrowserModeDataProvider<TabRepository> = mock {
        whenever(it.forMode(BrowserMode.REGULAR)).thenReturn(tabRepository)
    }

    @Test
    fun whenTabsChangeQuicklyThenUploadsOnceAfterDelay() = coroutineTestRule.testScope.runTest {
        createTestee().onCreate(mock())
        advanceTimeBy(UPLOAD_DELAY_MILLIS - 1)
        tabs.value = listOf(TabEntity(tabId = "1", url = "https://b.example/"))
        advanceTimeBy(UPLOAD_DELAY_MILLIS - 1)
        verify(tabSync, never()).uploadIfChanged()

        advanceTimeBy(1)
        runCurrent()

        verify(tabSync, times(1)).uploadIfChanged()
    }

    @Test
    fun whenOnlyPreviewChangesThenDoesNotUploadAgain() = coroutineTestRule.testScope.runTest {
        createTestee().onCreate(mock())
        advanceTimeBy(UPLOAD_DELAY_MILLIS + 1)

        tabs.value = tabs.value.map { it.copy(tabPreviewFile = "preview.jpg") }
        advanceTimeBy(UPLOAD_DELAY_MILLIS + 1)

        verify(tabSync, times(1)).uploadIfChanged()
    }

    @Test
    fun whenAppOpensThenSyncsAndWhenItClosesThenUploads() = coroutineTestRule.testScope.runTest {
        val testee = createTestee()

        testee.onStart(mock())
        runCurrent()
        verify(tabSync).syncNow()

        testee.onStop(mock())
        runCurrent()
        verify(tabSync).uploadIfChanged()
    }

    private fun TestScope.createTestee() = TabSyncObserver(
        tabSync = tabSync,
        tabRepositoryProvider = repositoryProvider,
        dispatchers = coroutineTestRule.testDispatcherProvider,
        appCoroutineScope = backgroundScope,
    )
}
