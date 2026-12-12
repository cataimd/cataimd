package com.catnote.notes

/**
 * AI 服务商选择页：从设置里的「服务商」点进来，展示全部 OpenAI 兼容服务商，支持搜索。
 * 选好就返回设置页，草稿由 [AiSettingsDraft] 跨页面共享，最后在设置页点「保存」才写入。
 */

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator

@Composable
fun ProvidersScreen(nav: MochiNavigator, draft: AiSettingsDraft) {
    var query by rememberSaveable { mutableStateOf("") }

    // 按名称或 id 模糊匹配；不输入时展示全部（不只主流，全部 OpenAI 兼容服务商都在表里）
    val filtered = remember(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            AI_PRESETS
        } else {
            AI_PRESETS.filter { it.name.contains(q, ignoreCase = true) || it.id.contains(q, ignoreCase = true) }
        }
    }

    MochiCompactTitleScaffold(
        title = "AI 服务商",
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
                    subtitle = p.baseUrl.takeIf { it.isNotBlank() },
                    checked = draft.provider == p.id,
                    onClick = {
                        draft.provider = p.id
                        if (p.id != "custom") {
                            draft.baseUrl = p.baseUrl
                            draft.model = p.models.firstOrNull().orEmpty()
                        }
                        nav.pop()
                    },
                )
            }
        }
    }
}
