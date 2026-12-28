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

import com.duckduckgo.couchdbtabs.impl.CouchDbSettingsStore.Companion.DOCUMENT_ID_PREFIX
import com.duckduckgo.di.scopes.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit.SECONDS
import javax.inject.Inject
import javax.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class CouchDbHttpClient

@ContributesTo(AppScope::class)
@BindingContainer
class CouchDbNetworkModule {
    /** The app's shared clients attach DuckDuckGo interceptors, which must not see requests to the user's own server. */
    @Provides
    @SingleIn(AppScope::class)
    @CouchDbHttpClient
    fun provideCouchDbHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(TIMEOUT_SECONDS, SECONDS)
        .readTimeout(TIMEOUT_SECONDS, SECONDS)
        .writeTimeout(TIMEOUT_SECONDS, SECONDS)
        .build()

    private companion object {
        const val TIMEOUT_SECONDS = 15L
    }
}

/** Every call blocks and throws [CouchDbException] on failure. */
class CouchDbClient @Inject constructor(
    @CouchDbHttpClient private val httpClient: Lazy<OkHttpClient>,
) {
    fun checkDatabase(config: CouchDbConfig) {
        execute(config, Request.Builder().url(config.databaseUrl().build()).get())
    }

    /** Returns the current revision, or null if the document does not exist. */
    fun getRevision(
        config: CouchDbConfig,
        documentId: String,
    ): String? {
        val request = Request.Builder().url(config.documentUrl(documentId).build()).get()
        return execute(config, request, missingIsNull = true)?.revision("_rev")
    }

    /** Returns the new revision. Throws [CouchDbConflictException] if the revision in [document] is not the current one. */
    fun putDocument(
        config: CouchDbConfig,
        documentId: String,
        document: JSONObject,
    ): String {
        val request = Request.Builder()
            .url(config.documentUrl(documentId).build())
            .put(document.toString().toRequestBody(JSON_MEDIA_TYPE))
        return requireNotNull(execute(config, request)).revision("rev")
    }

    fun deleteDocument(
        config: CouchDbConfig,
        documentId: String,
        revision: String,
    ) {
        val url = config.documentUrl(documentId).addQueryParameter("rev", revision).build()
        execute(config, Request.Builder().url(url).delete(), missingIsNull = true)
    }

    fun getDeviceDocuments(config: CouchDbConfig): List<JSONObject> {
        val url = config.databaseUrl()
            .addPathSegment("_all_docs")
            .addQueryParameter("include_docs", "true")
            .addQueryParameter("startkey", "\"$DOCUMENT_ID_PREFIX\"")
            .addQueryParameter("endkey", "\"$DOCUMENT_ID_PREFIX\ufff0\"")
            .build()
        val rows = requireNotNull(execute(config, Request.Builder().url(url).get())).optJSONArray("rows")
            ?: throw CouchDbException(SyncError.SERVER)
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.optJSONObject("doc") }
    }

    private fun execute(
        config: CouchDbConfig,
        request: Request.Builder,
        missingIsNull: Boolean = false,
    ): JSONObject? {
        val authorized = request
            .header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))
            .header("Accept", "application/json")
            .build()
        try {
            httpClient.value.newCall(authorized).execute().use { response ->
                return when {
                    response.isSuccessful -> JSONObject(response.body?.string().orEmpty())
                    response.code == 401 || response.code == 403 -> throw CouchDbException(SyncError.UNAUTHORIZED)
                    response.code == 404 && missingIsNull -> null
                    response.code == 404 -> throw CouchDbException(SyncError.DATABASE_NOT_FOUND)
                    response.code == 409 -> throw CouchDbConflictException()
                    else -> throw CouchDbException(SyncError.SERVER)
                }
            }
        } catch (e: CouchDbException) {
            throw e
        } catch (e: CouchDbConflictException) {
            throw e
        } catch (_: JSONException) {
            throw CouchDbException(SyncError.SERVER)
        } catch (_: IOException) {
            throw CouchDbException(SyncError.NETWORK)
        }
    }

    private fun JSONObject.revision(key: String): String =
        optString(key).takeIf { it.isNotEmpty() } ?: throw CouchDbException(SyncError.SERVER)

    private fun CouchDbConfig.databaseUrl(): HttpUrl.Builder = serverUrl.newBuilder().addPathSegment(database)

    private fun CouchDbConfig.documentUrl(documentId: String): HttpUrl.Builder = databaseUrl().addPathSegment(documentId)

    private companion object {
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
