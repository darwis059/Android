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

package com.duckduckgo.couchdbtabs.impl.ui

import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.duckduckgo.common.ui.view.listitem.SectionHeaderListItem
import com.duckduckgo.common.ui.view.listitem.TwoLineListItem
import com.duckduckgo.couchdbtabs.impl.R
import com.duckduckgo.couchdbtabs.impl.RemoteDevice
import com.duckduckgo.couchdbtabs.impl.SyncedTab
import com.duckduckgo.couchdbtabs.impl.ui.RemoteTabsAdapter.Item

class RemoteTabsAdapter(
    private val onTabClicked: (SyncedTab) -> Unit,
) : ListAdapter<Item, RecyclerView.ViewHolder>(ItemDiff) {

    sealed interface Item {
        data class Device(
            val id: String,
            val name: String,
            val updatedAtMillis: Long?,
        ) : Item

        data class Tab(
            val deviceId: String,
            val position: Int,
            val tab: SyncedTab,
        ) : Item
    }

    private class DeviceViewHolder(val view: SectionHeaderListItem) : RecyclerView.ViewHolder(view)

    private class TabViewHolder(val view: TwoLineListItem) : RecyclerView.ViewHolder(view)

    fun submitDevices(devices: List<RemoteDevice>) {
        submitList(
            devices.flatMap { device ->
                listOf(Item.Device(device.id, device.name, device.updatedAtMillis)) +
                    device.tabs.mapIndexed { index, tab -> Item.Tab(device.id, index, tab) }
            },
        )
    }

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is Item.Device -> R.layout.item_remote_device
        is Item.Tab -> R.layout.item_remote_tab
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): RecyclerView.ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(viewType, parent, false)
        return if (viewType == R.layout.item_remote_device) {
            DeviceViewHolder(view as SectionHeaderListItem)
        } else {
            TabViewHolder(view as TwoLineListItem)
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
    ) {
        when (val item = getItem(position)) {
            is Item.Device -> (holder as DeviceViewHolder).view.primaryText = item.updatedAtMillis?.let { updatedAt ->
                holder.view.context.getString(R.string.couchDbTabsDeviceHeader, item.name, DateUtils.getRelativeTimeSpanString(updatedAt))
            } ?: item.name
            is Item.Tab -> with((holder as TabViewHolder).view) {
                setPrimaryText(item.tab.title ?: item.tab.url)
                setSecondaryText(item.tab.url)
                setClickListener { onTabClicked(item.tab) }
            }
        }
    }

    private object ItemDiff : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(
            oldItem: Item,
            newItem: Item,
        ): Boolean = when {
            oldItem is Item.Device && newItem is Item.Device -> oldItem.id == newItem.id
            oldItem is Item.Tab && newItem is Item.Tab -> oldItem.deviceId == newItem.deviceId && oldItem.position == newItem.position
            else -> false
        }

        override fun areContentsTheSame(
            oldItem: Item,
            newItem: Item,
        ): Boolean = oldItem == newItem
    }
}
