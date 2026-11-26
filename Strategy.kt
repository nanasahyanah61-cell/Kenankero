package id.xau.signal

import kotlin.math.max

data class Candle(val t: Long, var o: Double, var h: Double, var l: Double, var c: Double, var buy: Double = 0.0, var sell: Double = 0.0) {
    val delta get() = buy - sell
    val total get() = buy + sell
}
data class Trade(val long: Boolean, val entry: Double, val sl: Double, val tp: Double)

/**
 * SMC + Order Flow (sesuai video):
 * 1. Liquidity sweep: harga menembus low/high 30 candle terakhir lalu close kembali ke dalam range.
 * 2. Konfirmasi order flow: delta candle searah (agresor buyer/seller dominan, rasio >= MIN_DELTA).
 * 3. SL di luar ekor sweep (+0.3 ATR), TP = RR 1:2.
 */
class Strategy(private val tfMs: Long = 5 * 60_000L) {
    companion object { const val MIN_DELTA = 0.15; const val RR = 2.0; const val LOOKBACK = 30 }
    private val candles = ArrayList<Candle>()
    var active: Trade? = null
    private var lastSignalT = 0L

    /** Return teks event (sinyal / TP / SL) atau null. buyerAggressive=true bila taker membeli. */
    fun onTick(ts: Long, price: Double, qty: Double, buyerAggressive: Boolean): String? {
        val bucket = ts / tfMs * tfMs
        var signal: String? = null
        val cur = candles.lastOrNull()
        if (cur == null || cur.t != bucket) {
            if (cur != null) signal = onClose(cur)
            candles.add(Candle(bucket, price, price, price, price))
            if (candles.size > 200) candles.removeAt(0)
        }
        val c = candles.last()
        c.h = max(c.h, price); c.l = minOf(c.l, price); c.c = price
        if (buyerAggressive) c.buy += qty else c.sell += qty
        val exit = checkExit(price)
        return listOfNotNull(exit, signal).joinToString("\n").ifEmpty { null }
    }

    private fun checkExit(p: Double): String? {
        val a = active ?: return null
        val tpHit = if (a.long) p >= a.tp else p <= a.tp
        val slHit = if (a.long) p <= a.sl else p >= a.sl
        if (!tpHit && !slHit) return null
        active = null
        return (if (tpHit) "TP TERCAPAI" else "SL TERSENTUH") + " (${if (a.long) "BUY" else "SELL"} @ ${"%.2f".format(a.entry)})"
    }

    private fun onClose(c: Candle): String? {
        val n = candles.size
        if (n < LOOKBACK + 2 || active != null || c.t - lastSignalT < 3 * tfMs || c.total <= 0.0) return null
        val atr = candles.takeLast(14).map { it.h - it.l }.average()
        val prior = candles.subList(n - 1 - LOOKBACK, n - 1)
        val lo = prior.minOf { it.l }; val hi = prior.maxOf { it.h }
        val dr = c.delta / c.total
        val t: Trade? = when {
            c.l < lo && c.c > lo && c.c > c.o && dr >= MIN_DELTA -> {
                val sl = c.l - 0.3 * atr; Trade(true, c.c, sl, c.c + RR * (c.c - sl))
            }
            c.h > hi && c.c < hi && c.c < c.o && dr <= -MIN_DELTA -> {
                val sl = c.h + 0.3 * atr; Trade(false, c.c, sl, c.c - RR * (sl - c.c))
            }
            else -> null
        }
        if (t == null || t.entry == t.sl) return null
        active = t; lastSignalT = c.t
        return "${if (t.long) "BUY" else "SELL"} XAU @ ${"%.2f".format(t.entry)}\nSL ${"%.2f".format(t.sl)} | TP ${"%.2f".format(t.tp)}\nDelta ${"%.0f".format(dr * 100)}%"
    }
}
