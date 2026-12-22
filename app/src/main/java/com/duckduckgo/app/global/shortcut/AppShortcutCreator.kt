/*
 * Copyright (c) 2018 DuckDuckGo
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

package com.duckduckgo.app.global.shortcut

import android.content.ComponentName
import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import androidx.annotation.UiThread
import androidx.lifecycle.LifecycleOwner
import com.duckduckgo.app.di.AppCoroutineScope
import com.duckduckgo.app.lifecycle.MainProcessLifecycleObserver
import com.duckduckgo.common.utils.DispatcherProvider
import com.duckduckgo.di.scopes.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import logcat.LogPriority.INFO
import logcat.logcat
import javax.inject.Inject

@BindingContainer
@ContributesTo(AppScope::class)
class AppShortcutCreatorModule {
    @Provides
    @IntoSet
    fun provideAppShortcutCreatorObserver(
        appShortcutCreator: AppShortcutCreator,
    ): MainProcessLifecycleObserver {
        return AppShortcutCreatorLifecycleObserver(appShortcutCreator)
    }
}

class AppShortcutCreatorLifecycleObserver(
    private val appShortcutCreator: AppShortcutCreator,
) : MainProcessLifecycleObserver {
    @UiThread
    override fun onStart(owner: LifecycleOwner) {
        logcat(INFO) { "Remove dynamic app shortcuts" }
        appShortcutCreator.removeDynamicShortcuts()
    }
}

@SingleIn(AppScope::class)
class AppShortcutCreator @Inject constructor(
    private val context: Context,
    @AppCoroutineScope private val appCoroutineScope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
) {

    fun removeDynamicShortcuts() {
        appCoroutineScope.launch(dispatchers.io()) {
            runCatching { context.getSystemService(ShortcutManager::class.java)?.removeAllDynamicShortcuts() }
        }
    }

    fun refreshPinnedShortcuts(activeLauncherComponent: String) {
        appCoroutineScope.launch(dispatchers.io()) {
            val shortcutManager = context.getSystemService(ShortcutManager::class.java)
            kotlin.runCatching {
                val updatedShortcuts = shortcutManager.pinnedShortcuts.map {
                    ShortcutInfo.Builder(context, it.id)
                        .setActivity(ComponentName(context, activeLauncherComponent))
                        .build()
                }
                shortcutManager.updateShortcuts(updatedShortcuts)
            }
        }
    }
}
