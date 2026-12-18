package com.bf410.goaldaylocal.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.util.TypedValue
import android.widget.RemoteViews
import com.bf410.goaldaylocal.EXTRA_START_TARGET
import com.bf410.goaldaylocal.MainActivity
import com.bf410.goaldaylocal.R
import com.bf410.goaldaylocal.START_TARGET_DIARY
import com.bf410.goaldaylocal.data.LocalStateStore
import com.tencent.mmkv.MMKV
import java.time.LocalDate

/**
 *
 * - 布局即 `R.layout.diary_add_widget`（日期 12sp #EE5C51 + 正文 12sp #4D000000 + 右下角 + 图标），
 *
 * 锁分支仅保留结构对等（`isDiaryWidgetLocked()`）。
 */
class DiaryAddWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching {
            if (WidgetRefresh.refreshForSystemTimeChange(context, intent)) return
            super.onReceive(context, intent)
        }.onFailure { Log.w("DiaryAddWidget", "组件广播处理失败：${intent.action}", it) }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { widgetId ->
            runCatching { appWidgetManager.updateAppWidget(widgetId, buildRemoteViews(context, widgetId)) }
                .onFailure { Log.w("DiaryAddWidget", "更新组件 #$widgetId 失败", it) }
        }
    }

    companion object {
        internal const val MAX_CONTENT_CHARS = 50
        internal const val WIDGET_HEIGHT_DP = 155f
        private const val DIARY_BOOK_ID = "diary"

        private val WEEKDAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

        internal fun isDiaryWidgetLocked(): Boolean = false

        internal fun diaryWidgetTitle(date: LocalDate): String {
            val weekday = WEEKDAY_NAMES.getOrElse(date.dayOfWeek.value - 1) { "" }
            return "${date.monthValue}月${date.dayOfMonth}日 $weekday"
        }

        /**
         * 否则取 `# 富文本` 分区到下一分区分界）。
         */
        internal fun diaryWidgetUserText(raw: String): String {
            if (raw.isBlank()) return ""
            if (!raw.contains("# ")) return raw
            // 标记只认行首整行：正文里写“记得# 富文本”不再被误切
            val lines = raw.lines()
            val startIdx = lines.indexOfFirst { it.trim() == "# 富文本" }
            if (startIdx < 0) return ""
            var endIdx = lines.size
            for (i in startIdx + 1 until lines.size) {
                if (lines[i].trimStart().startsWith("# ")) {
                    endIdx = i
                    break
                }
            }
            return lines.subList(startIdx + 1, endIdx).joinToString("\n").trim()
        }
        internal fun diaryWidgetContent(rawDiary: String, placeholder: String): String {
            val text = diaryWidgetUserText(rawDiary)
            if (text.isBlank()) return placeholder
            val stripped = text.replace(Regex("<img[^>]*>"), "")
            if (stripped.isBlank()) return placeholder
            // 按码点截：substring 按 Char 会把 emoji 代理对切成 �
            val codePoints = stripped.codePointCount(0, stripped.length)
            if (codePoints <= MAX_CONTENT_CHARS) return stripped
            return stripped.substring(0, stripped.offsetByCodePoints(0, MAX_CONTENT_CHARS))
        }

        fun buildRemoteViews(context: Context, widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID): RemoteViews {
            val today = LocalDate.now()
            val placeholder = context.getString(R.string.appwidget_today_want_write)
            return if (isDiaryWidgetLocked()) {
                RemoteViews(context.packageName, R.layout.unlock_diary_add_widget).apply {
                    applyFixedHeight(context)
                    setTextViewText(R.id.tv_title, diaryWidgetTitle(today))
                    setTextViewText(R.id.tv_content, placeholder)
                }
            } else {
                val store = LocalStateStore(MMKV.defaultMMKV())
                val content = diaryWidgetContent(store.diaryText(DIARY_BOOK_ID, today.toString()), placeholder)
                RemoteViews(context.packageName, R.layout.diary_add_widget).apply {
                    applyFixedHeight(context)
                    setTextViewText(R.id.tv_title, diaryWidgetTitle(today))
                    setTextViewText(R.id.tv_content, content)
                    setOnClickPendingIntent(R.id.root, openDiaryPendingIntent(context, widgetId))
                }
            }
        }

        private fun RemoteViews.applyFixedHeight(context: Context) {
            if (Build.VERSION.SDK_INT >= 31) {
                val px = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    WIDGET_HEIGHT_DP,
                    context.resources.displayMetrics,
                )
                setViewLayoutHeight(R.id.root, px, 0)
            }
        }

        private fun openDiaryPendingIntent(context: Context, widgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_START_TARGET, START_TARGET_DIARY)
            }
            return PendingIntent.getActivity(
                context,
                1000 + widgetId.coerceAtLeast(0),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
