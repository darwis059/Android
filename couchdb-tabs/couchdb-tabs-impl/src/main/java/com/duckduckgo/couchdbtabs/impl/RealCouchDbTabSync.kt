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
import com.duckduckgo.common.utils.CurrentTimeProvider
import com.duckduckgo.common.utils.DispatcherProvider
import com.duckduckgo.couchdbtabs.api.CouchDbTabSync
import com.duckduckgo.couchdbtabs.api.TabSyncResult
import com.duckduckgo.di.scopes.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject

data class CouchDbTabsSettings(
    val storageAvailable: Boolean,
    val config: CouchDbConfig?,
    val deviceName: String,
    val enabled: Boolean,
    val lastSyncMillis: Long?,
    val lastError: SyncError?,
)

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class RealCouchDbTabSync @Inject constructor(
    private val store: CouchDbSettingsStore,
    private val client: CouchDbClient,
    private val tabRepositoryProvider: BrowserModeDataProvider<TabRepository>,
    private val timeProvider: CurrentTimeProvider,
    private val dispatchers: DispatcherProvider,
) : CouchDbTabSync {

    private val mutex = Mutex()
    private val _remoteDevices = MutableStateFlow<List<RemoteDevice>>(emptyList())
    val remoteDevices: StateFlow<List<RemoteDevice>> = _remoteDevices.asStateFlow()

    override suspend fun syncNow(): TabSyncResult = locked {
        withEnabledConfig { config ->
            recordOutcome {
                currentUpload().takeUnless { it.hash == store.uploadedHash }?.let { upload(config, it) }
                _remoteDevices.value = download(config)
            }
        }
    }

    suspend fun uploadIfChanged(): TabSyncResult = locked {
        withEnabledConfig { config ->
            val upload = currentUpload()
            if (upload.hash == store.uploadedHash) {
                TabSyncResult.Success
            } else {
                recordOutcome { upload(config, upload) }
            }
        }
    }

    suspend fun testConnection(config: CouchDbConfig): SyncError? = withContext(dispatchers.io()) {
        try {
            client.checkDatabase(config)
            null
        } catch (e: CouchDbException) {
            e.error
        }
    }

    suspend fun getSettings(): CouchDbTabsSettings = withContext(dispatchers.io()) {
        CouchDbTabsSettings(
            storageAvailable = store.isAvailable,
            config = store.config,
            deviceName = store.deviceName,
            enabled = store.enabled,
            lastSyncMillis = store.lastSyncMillis,
            lastError = store.lastError,
        )
    }

    suspend fun saveSettings(
        config: CouchDbConfig,
        deviceName: String,
        enabled: Boolean,
    ) = locked {
        store.save(config, deviceName, enabled)
        _remoteDevices.value = emptyList()
    }

    /** Deletes this device's document and turns sync off. Sync stays on if the server could not be reached. */
    suspend fun removeThisDevice(): SyncError? = locked {
        val config = store.config ?: return@locked SyncError.STORAGE
        try {
            client.getRevision(config, store.documentId)?.let { client.deleteDocument(config, store.documentId, it) }
            store.enabled = false
            store.clearUploadState()
            _remoteDevices.value = emptyList()
            null
        } catch (e: CouchDbException) {
            e.error
        } catch (_: CouchDbConflictException) {
            SyncError.SERVER
        }
    }

    // Settings changes take the lock too, so a running sync cannot store the old database's revision for the new one.
    private suspend fun <T> locked(block: suspend () -> T): T = withContext(dispatchers.io()) { mutex.withLock { block() } }

    private suspend fun withEnabledConfig(block: suspend (CouchDbConfig) -> TabSyncResult): TabSyncResult {
        if (!store.isAvailable) return TabSyncResult.Failure(SyncError.STORAGE.messageRes)
        if (!store.enabled) return TabSyncResult.NotConfigured
        return block(store.config ?: return TabSyncResult.NotConfigured)
    }

    private suspend fun recordOutcome(block: suspend () -> Unit): TabSyncResult {
        val error = try {
            block()
            null
        } catch (e: CouchDbException) {
            e.error
        } catch (_: CouchDbConflictException) {
            SyncError.SERVER
        }
        store.lastError = error
        if (error != null) return TabSyncResult.Failure(error.messageRes)
        store.lastSyncMillis = timeProvider.currentTimeMillis()
        return TabSyncResult.Success
    }

    private suspend fun currentUpload(): Upload {
        val tabs = tabRepositoryProvider.forMode(BrowserMode.REGULAR).getTabs().toSyncedTabs()
        return Upload(deviceName = store.deviceName, tabs = tabs)
    }

    private fun upload(
        config: CouchDbConfig,
        upload: Upload,
    ) {
        val documentId = store.documentId
        val document = upload.toDocument()
        store.revision = try {
            client.putDocument(config, documentId, document.withRevision(store.revision))
        } catch (_: CouchDbConflictException) {
            client.putDocument(config, documentId, document.withRevision(client.getRevision(config, documentId)))
        }
        store.uploadedHash = upload.hash
    }

    private fun Upload.toDocument() = JSONObject()
        .put("type", "device-tabs")
        .put("schema", 1)
        .put("deviceName", deviceName)
        .put("updatedAt", Instant.ofEpochMilli(timeProvider.currentTimeMillis()).toString())
        .put("tabs", tabsJson)

    private fun JSONObject.withRevision(revision: String?) = apply {
        remove("_rev")
        if (revision != null) put("_rev", revision)
    }

    private fun download(config: CouchDbConfig): List<RemoteDevice> {
        val ownId = store.documentId
        return client.getDeviceDocuments(config)
            .mapNotNull { it.toRemoteDevice() }
            .filter { it.id != ownId }
            .sortedByDescending { it.updatedAtMillis ?: 0L }
    }

    private fun JSONObject.toRemoteDevice(): RemoteDevice? {
        val id = stringOrNull("_id") ?: return null
        val name = stringOrNull("deviceName") ?: return null
        val tabs = optJSONArray("tabs") ?: return null
        return RemoteDevice(
            id = id,
            name = name,
            updatedAtMillis = stringOrNull("updatedAt")?.toEpochMillis(),
            tabs = (0 until tabs.length()).mapNotNull { index ->
                val tab = tabs.optJSONObject(index)
                val url = tab?.stringOrNull("url")?.takeIf { it.isWebAddress() }
                url?.let { SyncedTab(url = it, title = tab.stringOrNull("title")) }
            },
        )
    }

    // optString returns the text "null" for a JSON null.
    private fun JSONObject.stringOrNull(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun String.toEpochMillis(): Long? = try {
        Instant.parse(this).toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }

    private class Upload(
        val deviceName: String,
        tabs: List<SyncedTab>,
    ) {
        val tabsJson = JSONArray(
            tabs.mapIndexed { index, tab ->
                JSONObject()
                    .put("position", index)
                    .put("url", tab.url)
                    .put("title", tab.title ?: JSONObject.NULL)
            },
        )

        val hash: String = MessageDigest.getInstance("SHA-256")
            .digest(JSONArray().put(deviceName).put(tabsJson).toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}

fun List<TabEntity>.toSyncedTabs(): List<SyncedTab> = mapNotNull { tab ->
    tab.url?.takeIf { it.isWebAddress() }?.let { SyncedTab(url = it, title = tab.title) }
}
