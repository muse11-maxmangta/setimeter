package com.seti.netmeter

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

class SpeedService : Service() {
    companion object { var running = false }

    private val handler = Handler(Looper.getMainLooper())
    private val sampler = Sampler()
    private val loop = object : Runnable {
        override fun run() {
            val (down, up) = sampler.next()
            Usage.tick(this@SpeedService, down)
            getSystemService(NotificationManager::class.java).notify(1, build(down, up))
            SpeedWidget.update(this@SpeedService, down, up)
            handler.postDelayed(this, 1000)
        }
    }

    private fun build(down: Long, up: Long): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "speed").setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("ستی‌متر")
            .setContentText("دانلود ${down / 1024} KB/s  |  آپلود ${up / 1024} KB/s")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channel(this, "speed", NotificationManager.IMPORTANCE_LOW)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, build(0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, build(0, 0))
        }
        running = true
        handler.removeCallbacks(loop)
        handler.post(loop)
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(loop)
        SpeedWidget.update(this, 0, 0)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
