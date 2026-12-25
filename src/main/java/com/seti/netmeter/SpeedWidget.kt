package com.seti.netmeter

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class SpeedWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, 0, 0)
    }

    companion object {
        fun update(c: Context, down: Long, up: Long) {
            val v = RemoteViews(c.packageName, R.layout.widget)
            val (r, t) = Usage.today(c)
            v.setTextViewText(R.id.speed, "↓ ${down / 1024}  ↑ ${up / 1024} KB/s")
            v.setTextViewText(R.id.today, "امروز: ${size(r + t)}")
            v.setOnClickPendingIntent(
                R.id.root,
                PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            AppWidgetManager.getInstance(c).updateAppWidget(ComponentName(c, SpeedWidget::class.java), v)
        }
    }
}
