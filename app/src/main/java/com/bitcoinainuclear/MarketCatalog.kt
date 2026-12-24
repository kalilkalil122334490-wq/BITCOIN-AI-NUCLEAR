package com.bitcoinainuclear

/**
 * Explicit instrument catalogue. Provider candidates are discovery metadata only;
 * a candidate does not enable quotes or imply that the adapter is connected.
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
    val providerNote: String? = null,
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
            feed = MarketFeed.BIQUOTE_MT5,
            feedSymbol = "US30",
            candidateProvider = "biquote",
            candidateSymbol = "US30",
            providerNote = "Symbol listed by provider; adapter and quote validation pending",
            session = "Weekday extended"
        ),
        MarketInstrument(
            symbol = "NAS100USD",
            displayName = "US Nas 100",
            assetClass = MarketAssetClass.INDEX_CFD,
            quoteCurrency = "USD",
            priceDecimals = 1,
            feed = MarketFeed.BIQUOTE_MT5,
            feedSymbol = "USTEC",
            candidateProvider = "biquote",
            candidateSymbol = "USTEC",
            providerNote = "Provider labels Nasdaq 100 as USTEC; adapter and quote validation pending",
            session = "Weekday extended"
        ),
        MarketInstrument(
            symbol = "USOILSPOT",
            displayName = "WTI Oil Spot",
            assetClass = MarketAssetClass.ENERGY_CFD,
            quoteCurrency = "USD",
            priceDecimals = 3,
            feed = MarketFeed.BIQUOTE_MT5,
            feedSymbol = "USOIL",
            candidateProvider = "biquote",
            candidateSymbol = "USOIL",
            providerNote = "Provider currently lists USOIL as closed; do not treat its last price as live",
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
