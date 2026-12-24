package com.bitcoinainuclear

/**
 * Explicit instrument catalogue. A profile is not proof that a live feed exists.
 * Non-Binance instruments remain disabled until a verified provider adapter is added.
 */
enum class MarketAssetClass { CRYPTO, INDEX_CFD, ENERGY_CFD }
enum class MarketFeed { BINANCE_SPOT, NOT_CONNECTED }

data class MarketInstrument(
    val symbol: String,
    val displayName: String,
    val assetClass: MarketAssetClass,
    val quoteCurrency: String,
    val priceDecimals: Int,
    val feed: MarketFeed,
    val feedSymbol: String? = null,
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
            session = "24/7"
        ),
        MarketInstrument(
            symbol = "US30USD",
            displayName = "US Wall St 30",
            assetClass = MarketAssetClass.INDEX_CFD,
            quoteCurrency = "USD",
            priceDecimals = 1,
            feed = MarketFeed.NOT_CONNECTED,
            session = "Weekday extended"
        ),
        MarketInstrument(
            symbol = "NAS100USD",
            displayName = "US Nas 100",
            assetClass = MarketAssetClass.INDEX_CFD,
            quoteCurrency = "USD",
            priceDecimals = 1,
            feed = MarketFeed.NOT_CONNECTED,
            session = "Weekday extended"
        ),
        MarketInstrument(
            symbol = "USOILSPOT",
            displayName = "WTI Oil Spot",
            assetClass = MarketAssetClass.ENERGY_CFD,
            quoteCurrency = "USD",
            priceDecimals = 3,
            feed = MarketFeed.NOT_CONNECTED,
            session = "Weekday extended"
        )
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
