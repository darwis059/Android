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

import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit
import com.duckduckgo.data.store.api.SharedPreferencesProvider
import com.duckduckgo.di.scopes.AppScope
import dev.zacsweers.metro.SingleIn
import java.util.UUID
import javax.inject.Inject

/** Opening the encrypted preferences reads from disk, so access this only from an IO thread. */
@SingleIn(AppScope::class)
class CouchDbSettingsStore @Inject constructor(
    private val sharedPreferencesProvider: SharedPreferencesProvider,
) {
    private val preferences: SharedPreferences? by lazy { sharedPreferencesProvider.getEncryptedSharedPreferences(FILENAME) }

    val isAvailable: Boolean
        get() = preferences != null

    val config: CouchDbConfig?
        get() {
            val serverUrl = getString(KEY_SERVER_URL)?.let(::parseServerUrl) ?: return null
            return CouchDbConfig(
                serverUrl = serverUrl,
                database = getString(KEY_DATABASE) ?: return null,
                username = getString(KEY_USERNAME) ?: return null,
                password = getString(KEY_PASSWORD) ?: return null,
            )
        }

    val deviceName: String
        get() = getString(KEY_DEVICE_NAME) ?: Build.MODEL.orEmpty()

    var enabled: Boolean
        get() = preferences?.getBoolean(KEY_ENABLED, false) ?: false
        set(value) {
            preferences?.edit { putBoolean(KEY_ENABLED, value) }
        }

    val documentId: String
        get() {
            val uuid = getString(KEY_DEVICE_ID) ?: UUID.randomUUID().toString().also { putString(KEY_DEVICE_ID, it) }
            return "$DOCUMENT_ID_PREFIX$uuid"
        }

    var revision: String?
        get() = getString(KEY_REVISION)
        set(value) = putString(KEY_REVISION, value)

    var uploadedHash: String?
        get() = getString(KEY_UPLOADED_HASH)
        set(value) = putString(KEY_UPLOADED_HASH, value)

    var lastSyncMillis: Long?
        get() = preferences?.getLong(KEY_LAST_SYNC, 0L)?.takeIf { it > 0 }
        set(value) {
            preferences?.edit { putLong(KEY_LAST_SYNC, value ?: 0L) }
        }

    var lastError: SyncError?
        get() = getString(KEY_LAST_ERROR)?.let { name -> SyncError.entries.firstOrNull { it.name == name } }
        set(value) = putString(KEY_LAST_ERROR, value?.name)

    fun save(
        config: CouchDbConfig,
        deviceName: String,
        enabled: Boolean,
    ) {
        val databaseChanged = this.config?.let { it.serverUrl != config.serverUrl || it.database != config.database } ?: true
        preferences?.edit {
            putString(KEY_SERVER_URL, config.serverUrl.toString())
            putString(KEY_DATABASE, config.database)
            putString(KEY_USERNAME, config.username)
            putString(KEY_PASSWORD, config.password)
            putString(KEY_DEVICE_NAME, deviceName)
            putBoolean(KEY_ENABLED, enabled)
        }
        if (databaseChanged) clearUploadState()
    }

    fun clearUploadState() {
        preferences?.edit {
            remove(KEY_REVISION)
            remove(KEY_UPLOADED_HASH)
            remove(KEY_LAST_SYNC)
            remove(KEY_LAST_ERROR)
        }
    }

    private fun getString(key: String): String? = preferences?.getString(key, null)

    private fun putString(
        key: String,
        value: String?,
    ) {
        preferences?.edit { putString(key, value) }
    }

    companion object {
        const val DOCUMENT_ID_PREFIX = "device:"
        private const val FILENAME = "com.duckduckgo.couchdbtabs.settings"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_DATABASE = "database"
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_REVISION = "revision"
        private const val KEY_UPLOADED_HASH = "uploaded_hash"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LAST_ERROR = "last_error"
    }
}
