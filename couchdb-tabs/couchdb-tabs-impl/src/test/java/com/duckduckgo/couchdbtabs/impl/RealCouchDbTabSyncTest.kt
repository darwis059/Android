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

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.duckduckgo.app.tabs.model.TabEntity
import com.duckduckgo.app.tabs.model.TabRepository
import com.duckduckgo.browsermode.api.BrowserMode
import com.duckduckgo.browsermode.api.BrowserModeDataProvider
import com.duckduckgo.common.test.CoroutineTestRule
import com.duckduckgo.common.test.api.InMemorySharedPreferences
import com.duckduckgo.common.utils.CurrentTimeProvider
import com.duckduckgo.couchdbtabs.api.TabSyncResult
import com.duckduckgo.data.store.api.SharedPreferencesProvider
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
class RealCouchDbTabSyncTest {

    @get:Rule
    val coroutineTestRule = CoroutineTestRule()

    private val server = FakeCouchDb()
    private val tabRepository: TabRepository = mock()
    private val repositoryProvider: BrowserModeDataProvider<TabRepository> = mock()
    private val timeProvider: CurrentTimeProvider = mock()
    private val preferencesProvider: SharedPreferencesProvider = mock()
    private val config = CouchDbConfig(parseServerUrl("https://couch.example/")!!, "tabs", "user", "secret")
    private lateinit var store: CouchDbSettingsStore
    private lateinit var testee: RealCouchDbTabSync

    @Before
    fun setup() = runTest {
        whenever(preferencesProvider.getEncryptedSharedPreferences(any(), any())).thenReturn(InMemorySharedPreferences())
        whenever(repositoryProvider.forMode(BrowserMode.REGULAR)).thenReturn(tabRepository)
        whenever(timeProvider.currentTimeMillis()).thenReturn(1_000L)
        store = CouchDbSettingsStore(preferencesProvider)
        testee = createTestee()
        givenTabs("https://a.example/", "https://b.example/")
        testee.saveSettings(config, "Phone", enabled = true)
    }

    @Test
    fun whenFirstSyncThenPublishesTabsInOrder() = runTest {
        assertEquals(TabSyncResult.Success, testee.syncNow())

        val document = server.documents.getValue(store.documentId)
        assertEquals("device-tabs", document.getString("type"))
        assertEquals("Phone", document.getString("deviceName"))
        assertEquals("1970-01-01T00:00:01Z", document.getString("updatedAt"))
        val tabs = document.getJSONArray("tabs")
        assertEquals(2, tabs.length())
        assertEquals("https://b.example/", tabs.getJSONObject(1).getString("url"))
        assertEquals(1, tabs.getJSONObject(1).getInt("position"))
        assertEquals(Credentials.basic("user", "secret"), server.requests.first().header("Authorization"))
    }

    @Test
    fun whenTabsAreBlankOrNotWebPagesThenTheyAreNotPublished() = runTest {
        givenTabs(null, "about:blank", "https://a.example/")

        testee.syncNow()

        assertEquals(1, server.documents.getValue(store.documentId).getJSONArray("tabs").length())
    }

    @Test
    fun whenTabsAreUnchangedThenDoesNotUploadAgain() = runTest {
        testee.syncNow()
        testee.uploadIfChanged()
        testee.syncNow()

        assertEquals(1, server.puts)
    }

    @Test
    fun whenTabsChangeThenUpdatesTheSameDocument() = runTest {
        testee.syncNow()
        givenTabs()

        assertEquals(TabSyncResult.Success, testee.uploadIfChanged())

        assertEquals(1, server.documents.size)
        assertEquals(0, server.documents.getValue(store.documentId).getJSONArray("tabs").length())
    }

    @Test
    fun whenRevisionIsStaleThenRetriesWithCurrentRevision() = runTest {
        testee.syncNow()
        store.revision = "stale"
        givenTabs("https://c.example/")

        assertEquals(TabSyncResult.Success, testee.uploadIfChanged())

        assertEquals("https://c.example/", server.documents.getValue(store.documentId).getJSONArray("tabs").getJSONObject(0).getString("url"))
    }

    @Test
    fun whenDocumentWasDeletedOnServerThenCreatesItAgain() = runTest {
        testee.syncNow()
        server.documents.clear()
        givenTabs("https://c.example/")

        assertEquals(TabSyncResult.Success, testee.uploadIfChanged())

        assertTrue(server.documents.containsKey(store.documentId))
    }

    @Test
    fun whenServerRejectsRequestThenReportsReason() = runTest {
        server.forcedStatus = 401
        assertEquals(TabSyncResult.Failure(SyncError.UNAUTHORIZED.messageRes), testee.syncNow())

        server.forcedStatus = 404
        assertEquals(TabSyncResult.Failure(SyncError.DATABASE_NOT_FOUND.messageRes), testee.syncNow())

        server.forcedStatus = 302
        assertEquals(TabSyncResult.Failure(SyncError.SERVER.messageRes), testee.syncNow())
        assertEquals(SyncError.SERVER, store.lastError)
    }

    @Test
    fun whenResponseIsNotJsonThenReportsServerError() = runTest {
        server.forcedBody = "<html>"

        assertEquals(TabSyncResult.Failure(SyncError.SERVER.messageRes), testee.syncNow())
    }

    @Test
    fun whenOfflineThenChangeStaysPendingUntilNextSync() = runTest {
        server.offline = true
        assertEquals(TabSyncResult.Failure(SyncError.NETWORK.messageRes), testee.uploadIfChanged())

        server.offline = false
        assertEquals(TabSyncResult.Success, testee.uploadIfChanged())

        assertEquals(1, server.documents.size)
        assertNull(store.lastError)
    }

    @Test
    fun whenDownloadingThenListsOnlyValidDocumentsOfOtherDevices() = runTest {
        val tabs = JSONArray()
            .put(JSONObject().put("url", "https://remote.example/").put("title", JSONObject.NULL))
            .put(JSONObject().put("url", "javascript:alert(1)"))
        server.store(JSONObject().put("_id", "device:other").put("deviceName", "Tablet").put("tabs", tabs))
        server.store(JSONObject().put("_id", "device:broken").put("deviceName", "Broken"))

        testee.syncNow()

        val devices = testee.remoteDevices.value
        assertEquals(listOf("Tablet"), devices.map { it.name })
        assertEquals(listOf(SyncedTab("https://remote.example/", null)), devices.single().tabs)
        assertNull(devices.single().updatedAtMillis)
    }

    @Test
    fun whenSyncIsOffThenSendsNothing() = runTest {
        testee.saveSettings(config, "Phone", enabled = false)

        assertEquals(TabSyncResult.NotConfigured, testee.syncNow())
        assertEquals(TabSyncResult.NotConfigured, testee.uploadIfChanged())

        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun whenEncryptedStorageIsUnavailableThenReportsStorageError() = runTest {
        whenever(preferencesProvider.getEncryptedSharedPreferences(any(), any())).thenReturn(null)
        store = CouchDbSettingsStore(preferencesProvider)

        assertEquals(TabSyncResult.Failure(SyncError.STORAGE.messageRes), createTestee().syncNow())
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun whenDatabaseChangesThenUploadsToTheNewOne() = runTest {
        testee.syncNow()
        server.documents.clear()
        testee.saveSettings(config.copy(database = "other"), "Phone", enabled = true)

        testee.syncNow()

        assertEquals("other", server.requests.last { it.method == "PUT" }.url.pathSegments.first())
        assertEquals(1, server.documents.size)
    }

    @Test
    fun whenDeviceIsRemovedThenDeletesDocumentAndTurnsSyncOff() = runTest {
        testee.syncNow()

        assertNull(testee.removeThisDevice())

        assertTrue(server.documents.isEmpty())
        assertFalse(store.enabled)
    }

    @Test
    fun whenDeviceCannotBeRemovedThenSyncStaysOn() = runTest {
        testee.syncNow()
        server.offline = true

        assertEquals(SyncError.NETWORK, testee.removeThisDevice())

        assertTrue(store.enabled)
    }

    @Test
    fun whenSyncingThenNeverReadsFireTabs() = runTest {
        testee.syncNow()
        testee.uploadIfChanged()

        verify(repositoryProvider, never()).forMode(BrowserMode.FIRE)
    }

    @Test
    fun whenServerAddressIsNotPlainHttpsThenItIsRejected() {
        assertNull(parseServerUrl("http://couch.example"))
        assertNull(parseServerUrl("https://user:secret@couch.example"))
        assertNull(parseServerUrl("couch.example"))
        assertNotNull(parseServerUrl(" https://couch.example:6984/prefix "))
    }

    private fun createTestee() = RealCouchDbTabSync(
        store = store,
        client = server.client,
        tabRepositoryProvider = repositoryProvider,
        timeProvider = timeProvider,
        dispatchers = coroutineTestRule.testDispatcherProvider,
    )

    private suspend fun givenTabs(vararg urls: String?) {
        whenever(tabRepository.getTabs()).thenReturn(
            urls.mapIndexed { index, url -> TabEntity(tabId = "$index", url = url, title = "Title $index", position = index) },
        )
    }
}
