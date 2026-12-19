package com.catnote.notes

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal const val EXTRA_WIDGET_ACTION = "com.catnote.notes.extra.WIDGET_ACTION"
internal const val WIDGET_ACTION_NEW = "new"
internal const val WIDGET_ACTION_VOICE = "voice"
internal const val WIDGET_ACTION_TODO = "todo"

internal data class WidgetRequest(val id: Long, val action: String)

internal object WidgetRequestState {
    var current by mutableStateOf<WidgetRequest?>(null)
        private set
    private var nextId = 0L

    /** 当前在编辑页时，小组件跳转前先让编辑页保存一次；失败则不关闭编辑页。 */
    @Volatile var leaveSave: Pair<Any, () -> Boolean>? = null

    fun submit(action: String?) {
        if (action != WIDGET_ACTION_NEW && action != WIDGET_ACTION_VOICE && action != WIDGET_ACTION_TODO) return
        current = WidgetRequest(++nextId, action)
    }

    fun clear() {
        current = null
    }
}

/** 桌面「快捷记录」小组件：打开新笔记，或打开新笔记并直接弹出语音面板。 */
class CatNoteWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.catnote_widget_quick)
            views.setOnClickPendingIntent(R.id.widget_root, launchIntent(context, WIDGET_ACTION_NEW, 100))
            views.setOnClickPendingIntent(R.id.widget_new, launchIntent(context, WIDGET_ACTION_NEW, 101))
            views.setOnClickPendingIntent(R.id.widget_todo, launchIntent(context, WIDGET_ACTION_TODO, 103))
            views.setOnClickPendingIntent(R.id.widget_voice, launchIntent(context, WIDGET_ACTION_VOICE, 102))
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    private fun launchIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = "com.catnote.notes.action.QUICK_CAPTURE"
            putExtra(EXTRA_WIDGET_ACTION, action)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
