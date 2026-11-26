package id.xau.signal

import android.app.*
import android.content.*
import android.media.*
import android.os.*
import okhttp3.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class SignalService : Service() {
    companion object {
        @Volatile var status = "Berhenti"
        @Volatile var running = false
        // Proxy order flow emas yang punya data taker buy/sell gratis. Ganti jika perlu (mis. "xauusdt").
        const val SYMBOL = "paxgusdt"
        const val CH_BG = "bg"; const val CH_ALERT = "alert"
    }
    private val strat = Strategy()
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    private val handler = Handler(Looper.getMainLooper())
    private var ws: WebSocket? = null
    private var wl: PowerManager.WakeLock? = null
    private var stopped = false
    private var lastUi = 0L
    private var alertId = 100

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (running) return START_STICKY
        running = true; stopped = false
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_BG, "Monitoring", NotificationManager.IMPORTANCE_LOW))
        val ch = NotificationChannel(CH_ALERT, "Alarm Sinyal", NotificationManager.IMPORTANCE_HIGH)
        ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        ch.enableVibration(true); ch.vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 600)
        nm.createNotificationChannel(ch)
        val n = notif("Menghubungkan…")
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, 1 shl 30) else startForeground(1, n)
        wl = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "xau:ws").also { it.acquire() }
        connect()
        return START_STICKY
    }

    private fun notif(text: String) = Notification.Builder(this, CH_BG)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("XAU Signal aktif")
        .setContentText(text).setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()

    private fun connect() {
        if (stopped) return
        val req = Request.Builder().url("wss://fstream.binance.com/ws/$SYMBOL@aggTrade").build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) { status = "Terhubung ${SYMBOL.uppercase()}" }
            override fun onMessage(w: WebSocket, text: String) {
                try {
                    val j = JSONObject(text)
                    val p = j.getString("p").toDouble()
                    val ev = strat.onTick(j.getLong("T"), p, j.getString("q").toDouble(), !j.getBoolean("m"))
                    status = "Harga %.2f | %s".format(p, strat.active?.let { (if (it.long) "BUY" else "SELL") + " aktif" } ?: "menunggu setup")
                    if (ev != null) alarm(ev)
                    val now = System.currentTimeMillis()
                    if (now - lastUi > 10_000) { lastUi = now; getSystemService(NotificationManager::class.java).notify(1, notif(status)) }
                } catch (_: Exception) {}
            }
            override fun onFailure(w: WebSocket, t: Throwable, r: Response?) = retry()
            override fun onClosed(w: WebSocket, code: Int, reason: String) = retry()
        })
    }

    private fun retry() { status = "Terputus, menyambung ulang…"; if (!stopped) handler.postDelayed({ connect() }, 5000) }

    private fun alarm(text: String) {
        val title = text.lineSequence().first()
        val n = Notification.Builder(this, CH_ALERT).setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title).setContentText(text.substringAfter("\n", ""))
            .setStyle(Notification.BigTextStyle().bigText(text)).setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()
        getSystemService(NotificationManager::class.java).notify(alertId++, n)
        handler.post {
            val r = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
            r.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            r.play(); handler.postDelayed({ r.stop() }, 8000)
        }
    }

    override fun onDestroy() {
        stopped = true; running = false; status = "Berhenti"
        ws?.close(1000, null); handler.removeCallbacksAndMessages(null)
        wl?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
