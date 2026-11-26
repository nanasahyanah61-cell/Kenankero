package id.xau.signal

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var tv: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48) }
        tv = TextView(this).apply { textSize = 18f }
        val start = Button(this).apply { text = "START monitoring XAU"; setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            startForegroundService(Intent(this@MainActivity, SignalService::class.java)) } }
        val stop = Button(this).apply { text = "STOP"; setOnClickListener { stopService(Intent(this@MainActivity, SignalService::class.java)) } }
        val batt = Button(this).apply { text = "Izinkan jalan di background (baterai)"; setOnClickListener {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } }
        listOf(tv, start, stop, batt).forEach { l.addView(it) }
        setContentView(l)
        h.post(object : Runnable { override fun run() { tv.text = "Status: ${SignalService.status}"; h.postDelayed(this, 1000) } })
    }
}
