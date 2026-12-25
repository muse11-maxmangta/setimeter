package com.seti.netmeter

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var sampler = Sampler()
    private var accent = 0
    private var seconds = 0
    @Volatile private var quality = -1
    private lateinit var root: LinearLayout
    private lateinit var info: TextView
    private lateinit var usage: TextView
    private lateinit var speed: TextView
    private lateinit var test: TextView
    private lateinit var gauge: GaugeView
    private lateinit var chart: ChartView
    private lateinit var serviceButton: Button

    private val loop = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Usage.prefs(this)
        val pink = p.getBoolean("pink", false)
        accent = Color.parseColor(if (pink) "#FF4DB8" else "#00E5FF")
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(32, 32, 32, 32)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor(if (pink) "#1A0714" else "#050B18"))
            addView(root)
        })

        info = card("وضعیت شبکه")
        gauge = GaugeView(this, accent)
        gauge.max = p.getInt("max", 100).toFloat()
        root.addView(gauge, LinearLayout.LayoutParams(-1, 700))
        button("سقف عقربه: ${gauge.max.toInt()} MB/s") {
            val next = when (gauge.max.toInt()) { 100 -> 10; 10 -> 50; else -> 100 }
            gauge.max = next.toFloat()
            p.edit().putInt("max", next).apply()
            it.text = "سقف عقربه: $next MB/s"
        }
        speed = card("سرعت لحظه‌ای")
        usage = card("مصرف")
        serviceButton = button("") { toggleService() }
        button("مصرف برنامه‌ها") { showApps() }
        card("بیشترین سرعت دانلود در ساعت‌های امروز")
        chart = ChartView(this, accent)
        root.addView(chart, LinearLayout.LayoutParams(-1, 360))
        test = card("تست سرعت")
        button("شروع تست") { speedTest(it) }
        button("تنظیم هشدار مصرف روزانه") { setLimit() }
        button(if (pink) "تم آبی" else "تم صورتی") {
            p.edit().putBoolean("pink", !pink).apply()
            recreate()
        }

        val wanted = mutableListOf(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    private fun background() = GradientDrawable().apply {
        setColor(Color.parseColor("#141C30"))
        cornerRadius = 40f
        setStroke(2, accent)
    }

    private fun params() = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 12, 0, 12) }

    private fun card(title: String): TextView {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 28, 36, 28)
            this.background = background()
        }
        box.addView(TextView(this).apply { text = title; setTextColor(accent); textSize = 16f })
        val body = TextView(this).apply { setTextColor(Color.WHITE); textSize = 15f }
        box.addView(body)
        root.addView(box, params())
        return body
    }

    private fun button(label: String, action: (Button) -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.setTextColor(accent)
        b.background = background()
        b.setOnClickListener { action(b) }
        root.addView(b, params())
        return b
    }

    override fun onResume() {
        super.onResume()
        sampler = Sampler()
        handler.post(loop)
    }

    override fun onPause() {
        handler.removeCallbacks(loop)
        super.onPause()
    }

    private fun ping(): Long = try {
        val start = System.nanoTime()
        Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 3000) }
        (System.nanoTime() - start) / 1_000_000
    } catch (e: Exception) {
        -1L
    }

    private fun refresh() {
        val (down, up) = sampler.next()
        Usage.tick(this, down)
        if (seconds++ % 10 == 0) thread {
            val ms = ping()
            quality = if (ms < 0) 0 else (100 - (ms - 40) / 4).toInt().coerceIn(0, 100)
        }
        val (operator, type, signal) = netInfo(this)
        info.text = "اپراتور: $operator\nنوع شبکه: $type\nآنتن: ${signal?.let { "$it٪" } ?: "نامشخص"}\n" +
            "کیفیت اینترنت: ${if (quality < 0) "..." else "$quality٪"}"
        speed.text = "دانلود: ${down / 1024} KB/s\nآپلود: ${up / 1024} KB/s"
        gauge.setSpeed(down / 1048576f)
        val (r, t) = Usage.today(this)
        val (sr, st) = Usage.session()
        usage.text = "امروز: دانلود ${size(r)}  آپلود ${size(t)}\nجلسه: دانلود ${size(sr)}  آپلود ${size(st)}"
        serviceButton.text = if (SpeedService.running) "توقف نمایش در اعلان" else "شروع نمایش در اعلان"
        chart.invalidate()
    }

    private fun toggleService() {
        val intent = Intent(this, SpeedService::class.java)
        if (SpeedService.running) stopService(intent) else startForegroundService(intent)
    }

    @Suppress("DEPRECATION")
    private fun showApps() {
        val ops = getSystemService(AppOpsManager::class.java)
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        if (mode != AppOpsManager.MODE_ALLOWED) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            return
        }
        thread {
            val manager = getSystemService(NetworkStatsManager::class.java)
            val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val totals = HashMap<Int, Long>()
            for (type in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
                try {
                    val stats = manager.querySummary(type, null, start, System.currentTimeMillis())
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        totals[bucket.uid] = (totals[bucket.uid] ?: 0L) + bucket.rxBytes + bucket.txBytes
                    }
                    stats.close()
                } catch (e: Exception) {
                    // Mobile stats may be unavailable before Android 10.
                }
            }
            val rows = totals.entries.sortedByDescending { it.value }.take(30).map { entry ->
                val pkg = packageManager.getPackagesForUid(entry.key)?.firstOrNull()
                val name = try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg!!, 0)).toString()
                } catch (e: Exception) {
                    "سیستم / سایر (${entry.key})"
                }
                "$name: ${size(entry.value)}"
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) AlertDialog.Builder(this)
                    .setTitle("مصرف امروز برنامه‌ها")
                    .setItems(rows.ifEmpty { listOf("داده‌ای نیست") }.toTypedArray(), null)
                    .setPositiveButton("بستن", null).show()
            }
        }
    }

    private fun speedTest(button: Button) {
        button.isEnabled = false
        test.text = "در حال تست..."
        thread {
            val result = try {
                val latency = ping()
                var start = System.nanoTime()
                var total = 0L
                val d = URL("https://speed.cloudflare.com/__down?bytes=10000000").openConnection() as HttpURLConnection
                d.connectTimeout = 10000
                d.readTimeout = 15000
                d.inputStream.use { stream ->
                    val buffer = ByteArray(16384)
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        total += n
                    }
                }
                val down = total * 8000.0 / (System.nanoTime() - start)
                val data = ByteArray(2_000_000)
                val u = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
                u.connectTimeout = 10000
                u.readTimeout = 15000
                u.doOutput = true
                u.setFixedLengthStreamingMode(data.size)
                start = System.nanoTime()
                u.outputStream.use { it.write(data) }
                check(u.responseCode == 200)
                val up = data.size * 8000.0 / (System.nanoTime() - start)
                "پینگ: $latency ms\nدانلود: ${"%.1f".format(down)} Mbps\nآپلود: ${"%.1f".format(up)} Mbps"
            } catch (e: Exception) {
                "تست ناموفق بود؛ اتصال را بررسی کنید"
            }
            runOnUiThread {
                test.text = result
                button.isEnabled = true
            }
        }
    }

    private fun setLimit() {
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_NUMBER
        input.hint = "مگابایت (۰ = خاموش)"
        input.setText((Usage.prefs(this).getLong("limit", 0) / 1048576).toString())
        AlertDialog.Builder(this).setTitle("حد مصرف روزانه (MB)").setView(input)
            .setPositiveButton("ذخیره") { _, _ ->
                val mb = input.text.toString().toLongOrNull() ?: 0L
                Usage.prefs(this).edit().putLong("limit", mb * 1048576).putBoolean("alerted", false).apply()
            }
            .setNegativeButton("لغو", null).show()
    }
}
