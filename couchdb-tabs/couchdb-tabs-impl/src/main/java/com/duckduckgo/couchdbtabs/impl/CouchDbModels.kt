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

import androidx.annotation.StringRes
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

data class CouchDbConfig(
    val serverUrl: HttpUrl,
    val database: String,
    val username: String,
    val password: String,
) {
    // The generated toString would put the password in any log or crash report that includes this object.
    override fun toString(): String = "CouchDbConfig"
}

data class SyncedTab(
    val url: String,
    val title: String?,
)

data class RemoteDevice(
    val id: String,
    val name: String,
    val updatedAtMillis: Long?,
    val tabs: List<SyncedTab>,
)

enum class SyncError(@StringRes val messageRes: Int) {
    STORAGE(R.string.couchDbTabsErrorStorage),
    UNAUTHORIZED(R.string.couchDbTabsErrorUnauthorized),
    DATABASE_NOT_FOUND(R.string.couchDbTabsErrorDatabaseNotFound),
    NETWORK(R.string.couchDbTabsErrorNetwork),
    SERVER(R.string.couchDbTabsErrorServer),
}

class CouchDbException(val error: SyncError) : IOException()

class CouchDbConflictException : IOException()

/** Returns null unless [input] is an HTTPS address without embedded credentials. */
fun parseServerUrl(input: String): HttpUrl? = input.trim().toHttpUrlOrNull()
    ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
    ?.newBuilder()
    ?.query(null)
    ?.fragment(null)
    ?.build()

fun String.isWebAddress(): Boolean = startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)
