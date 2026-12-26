package com.bitcoinainuclear

/**
 * Explicit market catalogue. CFD data is indicative provider data, not broker-executable quotes.
 */
enum class MarketAssetClass { CRYPTO, INDEX_CFD, ENERGY_CFD }
enum class MarketFeed { BINANCE_SPOT, BIQUOTE_MT5, NOT_CONNECTED }

data class MarketInstrument(
    val symbol: String,
    val displayName: String,
    val assetClass: MarketAssetClass,
    val quoteCurrency: String,
    val priceDecimals: Int,
    val feed: MarketFeed,
    val feedSymbol: String? = null,
    val candidateProvider: String? = null,
    val candidateSymbol: String? = null,
    val brokerSymbol: String? = null,
    val providerNote: String? = null,
    val contractUnitsPerLot: Double? = null,
    val minLot: Double? = null,
    val lotStep: Double? = null,
    val maxLot: Double? = null,
    val session: String
) {
    val isLiveEnabled: Boolean
        get() = feed != MarketFeed.NOT_CONNECTED && !feedSymbol.isNullOrBlank()
}

object MarketCatalog {
    val instruments: List<MarketInstrument> = listOf(
        MarketInstrument(
            symbol = "BTCUSDT",
            displayName = "Bitcoin / USDT",
            assetClass = MarketAssetClass.CRYPTO,
            quoteCurrency = "USDT",
            priceDecimals = 2,
            feed = MarketFeed.BINANCE_SPOT,
            feedSymbol = "BTCUSDT",
            brokerSymbol = "BTCUSD",
            providerNote = "سعر BTCUSDT من Binance Spot استرشادي فقط؛ لا يطابق بالضرورة سعر BTCUSD أو السبريد لدى JustMarkets، ولا يُستخدم كسعر تنفيذ للوسيط.",
            contractUnitsPerLot = 1.0,
            minLot = 0.01,
            lotStep = 0.01,
            maxLot = 100.0,
            session = "24/7"
        ),
        MarketInstrument(
            symbol = "US30USD",
            displayName = "US Wall St 30",
            assetClass = MarketAssetClass.INDEX_CFD,
            quoteCurrency = "USD",
            priceDecimals = 2,
            feed = MarketFeed.BIQUOTE_MT5,
            feedSymbol = "US30_X10",
            brokerSymbol = "US30",
            candidateProvider = "biquote",
            candidateSymbol = "US30_X10",
            providerNote = "Independent indicative index feed; not a JustMarkets executable quote",
            contractUnitsPerLot = 1.0,
            minLot = 0.01,
            lotStep = 0.01,
            maxLot = 100.0,
            session = "Weekday extended"
        ),
        MarketInstrument(
            symbol = "NAS100USD",
            displayName = "US Nas 100",
            assetClass = MarketAssetClass.INDEX_CFD,
            quoteCurrency = "USD",
            priceDecimals = 2,
            feed = MarketFeed.BIQUOTE_MT5,
            feedSymbol = "USTEC",
            brokerSymbol = "US100",
            candidateProvider = "biquote",
            candidateSymbol = "USTEC",
            providerNote = "Independent indicative USTEC index feed; JustMarkets equivalent contract reference: US100",
            contractUnitsPerLot = 1.0,
            minLot = 0.01,
            lotStep = 0.01,
            maxLot = 100.0,
            session = "Weekday extended"
        ),
    )

    fun find(symbol: String): MarketInstrument? =
        instruments.firstOrNull { it.symbol == symbol.trim().uppercase() }

    fun requireLiveInstrument(symbol: String): MarketInstrument {
        val instrument = find(symbol)
            ?: throw IllegalArgumentException("Unsupported market: $symbol")
        check(instrument.isLiveEnabled) {
            "Live data provider is not connected for ${instrument.symbol}"
        }
        return instrument
    }

    fun validateQuote(
        symbol: String,
        bid: Double,
        ask: Double,
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        maxAgeMillis: Long = 15_000L
    ) {
        requireLiveInstrument(symbol)
        require(bid.isFinite() && ask.isFinite() && bid > 0.0 && ask >= bid) {
            "Invalid bid/ask quote"
        }
        require(timestampMillis > 0L && timestampMillis <= nowMillis) {
            "Invalid quote timestamp"
        }
        require(maxAgeMillis > 0L && nowMillis - timestampMillis <= maxAgeMillis) {
            "Quote is stale"
        }
    }
}
