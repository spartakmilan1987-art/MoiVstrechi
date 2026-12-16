package ru.moi.vstrechi

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MeetingWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateOne(context, manager, it) }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, MeetingWidgetProvider::class.java)
            manager.getAppWidgetIds(component).forEach { updateOne(context, manager, it) }
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, id: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_meetings)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context, 8100 + id, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)

            val json = context.getSharedPreferences("meetings", Context.MODE_PRIVATE).getString("items", "[]")
            val upcoming = try {
                val array = JSONArray(json)
                (0 until array.length()).mapNotNull { i ->
                    val item = array.getJSONObject(i)
                    val date = item.optString("date")
                    val time = item.optString("time")
                    val millis = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                        .parse("$date $time")?.time ?: return@mapNotNull null
                    if (millis <= System.currentTimeMillis()) return@mapNotNull null
                    Triple(millis, item, time)
                }.minByOrNull { it.first }
            } catch (_: Exception) { null }

            if (upcoming == null) {
                views.setTextViewText(R.id.widget_title, "Мои встречи")
                views.setTextViewText(R.id.widget_client, "Нет предстоящих встреч")
                views.setTextViewText(R.id.widget_details, "Нажми, чтобы добавить встречу")
            } else {
                val (millis, item, time) = upcoming
                val dateText = SimpleDateFormat("d MMMM", Locale("ru")).format(Date(millis))
                val details = listOf(
                    "$dateText · $time",
                    item.optString("cemetery").takeIf { it.isNotBlank() },
                    item.optString("task").takeIf { it.isNotBlank() }
                ).filterNotNull().joinToString(" · ")
                views.setTextViewText(R.id.widget_title, "Ближайшая встреча")
                views.setTextViewText(R.id.widget_client, item.optString("client", "Встреча"))
                views.setTextViewText(R.id.widget_details, details)
            }
            manager.updateAppWidget(id, views)
        }
    }
}
