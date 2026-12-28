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

package com.duckduckgo.couchdbtabs.api

import androidx.annotation.StringRes

/** Syncs the open Regular tabs of this device with the CouchDB database that the user configured. */
interface CouchDbTabSync {
    /** Publishes this device's tabs, then downloads the tabs of the user's other devices. */
    suspend fun syncNow(): TabSyncResult
}

sealed interface TabSyncResult {
    data object Success : TabSyncResult

    /** The user has not set up or has turned off tab sync. */
    data object NotConfigured : TabSyncResult

    /** @param messageRes text that explains the failure to the user. */
    data class Failure(@StringRes val messageRes: Int) : TabSyncResult
}
