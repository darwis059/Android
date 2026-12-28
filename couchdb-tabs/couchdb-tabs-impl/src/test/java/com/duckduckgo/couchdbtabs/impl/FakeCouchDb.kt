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

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

class FakeCouchDb : Interceptor {
    val documents = linkedMapOf<String, JSONObject>()
    val requests = mutableListOf<Request>()
    var forcedStatus: Int? = null
    var forcedBody: String? = null
    var offline = false
    private var generation = 0

    val puts: Int
        get() = requests.count { it.method == "PUT" }

    val client = CouchDbClient(lazy { OkHttpClient.Builder().addInterceptor(this).build() })

    fun store(document: JSONObject) {
        document.put("_rev", nextRevision())
        documents[document.getString("_id")] = document
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        requests += request
        if (offline) throw IOException("offline")
        forcedStatus?.let { return respond(request, it, "{}") }
        forcedBody?.let { return respond(request, 200, it) }

        val id = request.url.pathSegments.getOrNull(1)
        return when {
            id == null -> respond(request, 200, """{"db_name":"tabs"}""")
            id == "_all_docs" -> {
                val rows = documents.map { (key, document) -> JSONObject().put("id", key).put("doc", document) }
                respond(request, 200, JSONObject().put("rows", JSONArray(rows)).toString())
            }
            request.method == "PUT" -> put(request, id)
            request.method == "DELETE" -> {
                documents.remove(id)
                respond(request, 200, """{"ok":true}""")
            }
            else -> documents[id]?.let { respond(request, 200, it.toString()) } ?: respond(request, 404, "{}")
        }
    }

    private fun put(
        request: Request,
        id: String,
    ): Response {
        val document = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
        val currentRevision = documents[id]?.getString("_rev").orEmpty()
        if (document.optString("_rev") != currentRevision) return respond(request, 409, "{}")
        store(document.put("_id", id))
        return respond(request, 201, JSONObject().put("ok", true).put("rev", document.getString("_rev")).toString())
    }

    private fun nextRevision() = "${++generation}-rev"

    private fun respond(
        request: Request,
        code: Int,
        body: String,
    ) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()
}
