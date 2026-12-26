package com.bitcoinainuclear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class MarketCatalogTest {
    @Test
    fun keepsTheThreeRequestedMarketsSeparate() {
        assertEquals(listOf("BTCUSDT", "US30USD", "NAS100USD"), MarketCatalog.instruments.map { it.symbol })
        assertEquals("US30_X10", MarketCatalog.find("US30USD")?.candidateSymbol)
        assertEquals("US30", MarketCatalog.find("US30USD")?.brokerSymbol)
        assertEquals("USTEC", MarketCatalog.find("NAS100USD")?.candidateSymbol)
        assertEquals("US100", MarketCatalog.find("NAS100USD")?.brokerSymbol)
        assertEquals("BTCUSD", MarketCatalog.find("BTCUSDT")?.brokerSymbol)
        assertEquals(true, MarketCatalog.find("BTCUSDT")?.providerNote?.contains("لا يطابق بالضرورة سعر BTCUSD") == true)
    }

    @Test
    fun publishedBrokerContractTermsArePresentForRiskSizing() {
        MarketCatalog.instruments.forEach { instrument ->
            assertEquals(1.0, instrument.contractUnitsPerLot!!, 0.0)
            assertEquals(0.01, instrument.minLot!!, 0.0)
            assertEquals(0.01, instrument.lotStep!!, 0.0)
            assertEquals(100.0, instrument.maxLot!!, 0.0)
        }
    }

    @Test
    fun recommendationValidityMatchesSelectedTimeframe() {
        assertEquals(15, validityMinutes("1m"))
        assertEquals(30, validityMinutes("5m"))
        assertEquals(60, validityMinutes("15m"))
        assertEquals(120, validityMinutes("30m"))
        assertEquals(240, validityMinutes("1h"))
        assertEquals(480, validityMinutes("4h"))
        assertEquals(1440, validityMinutes("1d"))
    }

    @Test
    fun onePercentRiskOnOneHundredDollarBalanceIsOneDollar() {
        val result = PriceMathEngine.calculate(
            entry = 100.0,
            stop = 90.0,
            target = 120.0,
            priceDecimals = 2,
            accountBalance = 100.0,
            riskPercent = 1.0,
            contractUnitsPerLot = 1.0
        )
        assertEquals(1.0, result.riskCash!!, 0.0)
        assertEquals(0.1, result.lots!!, 1e-9)
    }
}
