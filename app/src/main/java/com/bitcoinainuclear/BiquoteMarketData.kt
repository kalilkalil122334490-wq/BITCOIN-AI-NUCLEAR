package com.bitcoinainuclear

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * Read-only biquote adapter for non-Binance CFDs.
 * It keeps a recent last quote visible when the market is closed, marks it non-live,
 * and the analysis engine rejects it until a fresh open-market quote arrives.
 * This adapter is not a trading/execution API.
 */
data class ProviderQuote(
    val symbol: String,
    val bid: Double,
    val ask: Double,
    val mid: Double,
    val timestampMillis: Long,
    val source: String,
    val isLive: Boolean,
    val marketState: String
)

object BiquoteMarketData {
    private const val BASE_URL = "https://biquote.io/api"
    private const val MAX_QUOTE_AGE_MS = 15_000L
    private const val MAX_DISPLAY_QUOTE_AGE_MS = 604_800_000L
    private val supportedIntervals = setOf("1m", "5m", "15m", "30m", "1h", "4h", "1d")

    fun fetchQuote(instrument: MarketInstrument): ProviderQuote {
        require(instrument.candidateProvider == "biquote")
        val providerSymbol = requireNotNull(instrument.candidateSymbol)
        val json = getJson("$BASE_URL/$providerSymbol?allowStale=true")
        require(json.optString("symbol").equals(providerSymbol, ignoreCase = true)) { "Provider returned a different instrument" }
        val marketState = json.optString("marketState", "")
        val stale = json.optBoolean("stale", true)

        val bid = json.getDouble("bid")
        val ask = json.getDouble("ask")
        val mid = json.getDouble("mid")
        val timestamp = Instant.parse(json.getString("timestamp")).toEpochMilli()
        val now = System.currentTimeMillis()
        require(bid.isFinite() && ask.isFinite() && mid.isFinite() && bid > 0.0 && ask >= bid)
        require(mid in bid..ask) { "Provider mid is outside bid/ask" }
        require(timestamp > 0L && timestamp <= now && now - timestamp <= MAX_DISPLAY_QUOTE_AGE_MS) {
            "آخر سعر معروف لـ ${instrument.displayName} أقدم من سبعة أيام"
        }
        val isLive = marketState.equals("open", ignoreCase = true) &&
            !stale && now - timestamp <= MAX_QUOTE_AGE_MS
        val source = json.optString("source").takeIf { it.isNotBlank() } ?: "biquote"
        return ProviderQuote(providerSymbol, bid, ask, mid, timestamp, source, isLive, marketState)
    }

    /** Chart-only series includes the current forming bar; never pass it to analysis. */
    fun fetchChartCandles(instrument: MarketInstrument, interval: String): List<Candle> {
        require(instrument.candidateProvider == "biquote")
        require(interval in supportedIntervals)
        val providerSymbol = requireNotNull(instrument.candidateSymbol)
        val json = getJson("$BASE_URL/$providerSymbol/ohlc?interval=$interval&limit=250")
        require(json.optString("symbol").equals(providerSymbol, ignoreCase = true)) {
            "Provider returned a different candle instrument"
        }
        val bars = json.getJSONArray("bars")
        val result = ArrayList<Candle>(bars.length())
        for (i in 0 until bars.length()) {
            val bar = bars.getJSONObject(i)
            val time = Instant.parse(bar.getString("openTime")).toEpochMilli()
            val open = bar.getDouble("open")
            val high = bar.getDouble("high")
            val low = bar.getDouble("low")
            val close = bar.getDouble("close")
            val volume = maxOf(bar.optDouble("tickVolume", 0.0), bar.optDouble("volume", 0.0))
            require(listOf(open, high, low, close, volume).all { it.isFinite() })
            require(
                open > 0.0 && close > 0.0 && low > 0.0 &&
                    low <= minOf(open, close) && high >= maxOf(open, close)
            ) { "Invalid OHLC candle range" }
            result.add(Candle(time, open, high, low, close, volume, bar.optBoolean("isOpen", false)))
        }
        val chronological = result.distinctBy { it.time }.sortedBy { it.time }
        require(chronological.size >= 2) { "لا توجد شموع كافية لرسم ${instrument.displayName}" }
        return chronological
    }

    fun fetchClosedCandles(instrument: MarketInstrument, interval: String): List<Candle> {
        require(instrument.candidateProvider == "biquote")
        require(interval in supportedIntervals) { "Unsupported timeframe: $interval" }
        val providerSymbol = requireNotNull(instrument.candidateSymbol)
        val json = getJson("$BASE_URL/$providerSymbol/ohlc?interval=$interval&limit=250")
        require(json.optString("symbol").equals(providerSymbol, ignoreCase = true)) {
            "Provider returned a different analysis instrument"
        }
        val bars = json.getJSONArray("bars")
        val result = ArrayList<Candle>(bars.length())
        for (i in 0 until bars.length()) {
            val bar = bars.getJSONObject(i)
            if (bar.optBoolean("isOpen", true)) continue
            val time = Instant.parse(bar.getString("openTime")).toEpochMilli()
            val open = bar.getDouble("open")
            val high = bar.getDouble("high")
            val low = bar.getDouble("low")
            val close = bar.getDouble("close")
            // CFD feeds commonly report real volume as zero; tickVolume is the usable activity proxy.
            val volume = when {
                bar.optDouble("tickVolume", 0.0) > 0.0 -> bar.getDouble("tickVolume")
                bar.optDouble("volume", 0.0) > 0.0 -> bar.getDouble("volume")
                else -> 0.0
            }
            require(listOf(open, high, low, close, volume).all { it.isFinite() })
            require(
                open > 0.0 && close > 0.0 && low > 0.0 &&
                    low <= minOf(open, close) && high >= maxOf(open, close)
            ) { "Invalid OHLC candle range" }
            result.add(Candle(time, open, high, low, close, volume))
        }
        val chronological = result.distinctBy { it.time }.sortedBy { it.time }
        require(chronological.zipWithNext().all { (a, b) -> b.time > a.time }) {
            "Provider candle timestamps are not strictly increasing"
        }
        require(chronological.size >= 60) {
            "شموع ${instrument.displayName} غير كافية: ${chronological.size}/60"
        }
        return chronological
    }

    private fun getJson(url: String): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "BitcoinAINuclear-Android")
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                throw IllegalStateException("biquote HTTP $status: ${body.take(160)}")
            }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }
}
