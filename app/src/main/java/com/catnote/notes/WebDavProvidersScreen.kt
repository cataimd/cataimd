package com.catnote.notes

/**
 * 云盘服务商选择页：从设置里的「云盘服务商」点进来，展示所有支持 WebDAV 的网盘。
 * 选好就自动填好服务器地址（地址专属的网盘需要自己去官网复制），返回设置页填用户名和密码即可。
 */

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator

@Composable
fun WebDavProvidersScreen(nav: MochiNavigator) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val current = Prefs.getWebDavProvider(context)

    val filtered = remember(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            WEBDAV_PRESETS
        } else {
            WEBDAV_PRESETS.filter { it.name.contains(q, ignoreCase = true) || it.note.contains(q) }
        }
    }

    MochiCompactTitleScaffold(
        title = "云盘服务商",
        searchBar = {
            MochiSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索服务商",
            )
        },
    ) {
        MochiListSection {
            filtered.forEach { p ->
                MochiListRow(
                    title = p.name,
                    subtitle = if (p.url.isNotBlank()) {
                        "${p.note} · ${p.url}"
                    } else {
                        if (p.id == "custom") p.note else "${p.note}（选中后请去官网复制专属地址）"
                    },
                    checked = current == p.id,
                    onClick = {
                        Prefs.setWebDavProvider(context, p.id)
                        // 地址固定的自动填；地址专属的（123 云盘 / TeraCloud / 自定义）清空，让用户去官网复制粘贴
                        Prefs.setWebDavUrl(context, if (p.url.isNotBlank()) p.url else "")
                        nav.pop()
                    },
                )
            }
        }
    }
}
