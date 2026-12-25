package com.seti.netmeter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.telephony.TelephonyManager
import java.time.LocalDate
import java.time.LocalTime

fun size(b: Long): String =
    if (b >= 1L shl 30) "%.2f GB".format(b / 1073741824.0) else "%.1f MB".format(b / 1048576.0)

fun channel(c: Context, id: String, importance: Int) {
    c.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(id, id, importance))
}

class Sampler {
    private var rx = TrafficStats.getTotalRxBytes()
    private var tx = TrafficStats.getTotalTxBytes()
    private var time = SystemClock.elapsedRealtime()

    fun next(): Pair<Long, Long> {
        val r = TrafficStats.getTotalRxBytes()
        val t = TrafficStats.getTotalTxBytes()
        val now = SystemClock.elapsedRealtime()
        val ms = (now - time).coerceAtLeast(1)
        val result = Pair((r - rx).coerceAtLeast(0) * 1000 / ms, (t - tx).coerceAtLeast(0) * 1000 / ms)
        rx = r
        tx = t
        time = now
        return result
    }
}

object Usage {
    private val startRx = TrafficStats.getTotalRxBytes()
    private val startTx = TrafficStats.getTotalTxBytes()

    fun prefs(c: Context) = c.getSharedPreferences("seti", Context.MODE_PRIVATE)
    fun session() = Pair(TrafficStats.getTotalRxBytes() - startRx, TrafficStats.getTotalTxBytes() - startTx)
    fun today(c: Context) = Pair(prefs(c).getLong("dayRx", 0), prefs(c).getLong("dayTx", 0))

    @Synchronized
    fun tick(c: Context, down: Long) {
        val p = prefs(c)
        val e = p.edit()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val day = LocalDate.now().toString()
        val newDay = p.getString("day", "") != day
        var dr = 0L
        var dt = 0L
        if (newDay) {
            for (h in 0..23) e.remove("h$h")
            e.putString("day", day).putBoolean("alerted", false)
        } else {
            val lr = p.getLong("lastRx", rx)
            val lt = p.getLong("lastTx", tx)
            dr = p.getLong("dayRx", 0) + if (rx >= lr) rx - lr else rx
            dt = p.getLong("dayTx", 0) + if (tx >= lt) tx - lt else tx
        }
        e.putLong("dayRx", dr).putLong("dayTx", dt).putLong("lastRx", rx).putLong("lastTx", tx)
        val key = "h" + LocalTime.now().hour
        val peak = if (newDay) 0L else p.getLong(key, 0)
        e.putLong(key, maxOf(peak, down))
        val limit = p.getLong("limit", 0)
        if (limit > 0 && dr + dt > limit && !p.getBoolean("alerted", false)) {
            e.putBoolean("alerted", true)
            channel(c, "alert", NotificationManager.IMPORTANCE_HIGH)
            val n = Notification.Builder(c, "alert").setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("هشدار مصرف").setContentText("مصرف امروز از حد تعیین‌شده گذشت").build()
            c.getSystemService(NotificationManager::class.java).notify(2, n)
        }
        e.apply()
    }
}

@Suppress("DEPRECATION")
fun netInfo(c: Context): Triple<String, String, Int?> {
    val tm = c.getSystemService(TelephonyManager::class.java)
    val cm = c.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    val operator = tm.simOperatorName.ifBlank { "بدون سیم‌کارت" }
    if (caps == null) return Triple(operator, "قطع", null)
    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
        val rssi = c.applicationContext.getSystemService(WifiManager::class.java).connectionInfo.rssi
        return Triple(operator, "WiFi", WifiManager.calculateSignalLevel(rssi, 101))
    }
    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return Triple(operator, "سایر", null)
    // NR (20) covers standalone 5G; non-standalone 5G is reported as 4G.
    val type = try {
        when (tm.dataNetworkType) {
            20 -> "5G"
            13 -> "4G"
            3, 5, 6, 8, 9, 10, 12, 14, 15, 17 -> "3G"
            1, 2, 4, 7, 11, 16 -> "2G"
            else -> "موبایل"
        }
    } catch (e: SecurityException) {
        "موبایل"
    }
    val signal = if (Build.VERSION.SDK_INT >= 28) tm.signalStrength?.level?.times(25) else null
    return Triple(operator, type, signal)
}
