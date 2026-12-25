package com.bitcoinainuclear

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

data class PriceGeometry(
    val tickSize: Double,
    val rangeLow: Double,
    val rangeHigh: Double,
    val midpoint: Double,
    val fib236: Double,
    val fib382: Double,
    val fib500: Double,
    val fib618: Double,
    val fib786: Double,
    val atrUpper: Double?,
    val atrLower: Double?,
    val rangeTicks: Double
)

data class TradeCalculation(
    val entry: Double,
    val stop: Double,
    val target: Double?,
    val stopDistance: Double,
    val targetDistance: Double?,
    val stopTicks: Double,
    val rewardRisk: Double?,
    val riskCash: Double?,
    val units: Double?,
    val lots: Double?,
    val validation: String
)

object PriceMathEngine {
    fun tickSize(priceDecimals: Int): Double {
        require(priceDecimals in 0..8)
        return Math.pow(10.0, -priceDecimals.toDouble())
    }

    fun normalize(price: Double, priceDecimals: Int): Double {
        require(price.isFinite() && price > 0.0) { "السعر يجب أن يكون موجباً وصالحاً" }
        require(priceDecimals in 0..8)
        return BigDecimal.valueOf(price).setScale(priceDecimals, RoundingMode.HALF_UP).toDouble()
    }

    fun geometry(candles: List<Candle>, priceDecimals: Int, atr: Double?): PriceGeometry? {
        if (candles.size < 5) return null
        val sample = candles.takeLast(60)
        val low = sample.minOf { it.low }
        val high = sample.maxOf { it.high }
        if (!low.isFinite() || !high.isFinite() || high <= low) return null
        val span = high - low
        val tick = tickSize(priceDecimals)
        val validAtr = atr?.takeIf { it.isFinite() && it > 0.0 }
        return PriceGeometry(
            tick, low, high, (high + low) / 2.0,
            high - span * 0.236,
            high - span * 0.382,
            high - span * 0.5,
            high - span * 0.618,
            high - span * 0.786,
            validAtr?.let { sample.last().close + it },
            validAtr?.let { (sample.last().close - it).coerceAtLeast(tick) },
            span / tick
        )
    }

    /** A small, non-dominant trend-aligned bonus when price revisits a Fibonacci pullback zone. */
    fun retracementConfluence(price: Double, geometry: PriceGeometry?, atr: Double?, trendScore: Double): Double {
        if (!price.isFinite() || price <= 0.0 || geometry == null ||
            atr == null || !atr.isFinite() || atr <= 0.0 ||
            !trendScore.isFinite() || kotlin.math.abs(trendScore) < 0.15
        ) return 0.0
        val tolerance = atr * 0.25
        val distance = listOf(geometry.fib382, geometry.fib500, geometry.fib618)
            .minOf { kotlin.math.abs(price - it) }
        if (distance > tolerance) return 0.0
        val strength = (1.0 - distance / tolerance).coerceIn(0.0, 1.0)
        return kotlin.math.sign(trendScore) * 0.04 * strength
    }

    /** Returns true only when the broker minimum lot stays within the configured cash-risk budget. */
    fun minimumLotWithinRisk(
        entry: Double,
        stop: Double,
        priceDecimals: Int,
        accountBalance: Double,
        riskPercent: Double,
        contractUnitsPerLot: Double?,
        minimumLot: Double?
    ): Boolean {
        if (contractUnitsPerLot == null || minimumLot == null ||
            !contractUnitsPerLot.isFinite() || !minimumLot.isFinite() ||
            contractUnitsPerLot <= 0.0 || minimumLot <= 0.0 ||
            !accountBalance.isFinite() || accountBalance <= 0.0 ||
            !riskPercent.isFinite() || riskPercent <= 0.0 || riskPercent > 100.0
        ) return false
        val normalizedEntry = normalize(entry, priceDecimals)
        val normalizedStop = normalize(stop, priceDecimals)
        if (normalizedEntry == normalizedStop) return false
        val minimumLotRisk = abs(normalizedEntry - normalizedStop) * contractUnitsPerLot * minimumLot
        val riskBudget = accountBalance * riskPercent / 100.0
        return minimumLotRisk.isFinite() && minimumLotRisk <= riskBudget + 1e-9
    }

    fun calculate(
        entry: Double,
        stop: Double,
        target: Double?,
        priceDecimals: Int,
        accountBalance: Double?,
        riskPercent: Double?,
        contractUnitsPerLot: Double?
    ): TradeCalculation {
        val e = normalize(entry, priceDecimals)
        val s = normalize(stop, priceDecimals)
        val t = target?.let { normalize(it, priceDecimals) }
        require(e != s) { "مسافة وقف الخسارة تساوي صفراً" }
        val distance = abs(e - s)
        val targetDistance = t?.let { abs(it - e) }
        val tick = tickSize(priceDecimals)
        val rr = targetDistance?.div(distance)
        val cashRisk = if (accountBalance != null && riskPercent != null &&
            accountBalance.isFinite() && riskPercent.isFinite() &&
            accountBalance > 0.0 && riskPercent > 0.0 && riskPercent <= 100.0
        ) accountBalance * riskPercent / 100.0 else null
        val units = cashRisk?.div(distance)
        val lots = if (units != null && contractUnitsPerLot != null &&
            contractUnitsPerLot.isFinite() && contractUnitsPerLot > 0.0
        ) units / contractUnitsPerLot else null
        val targetDirectionValid = t == null || (if (e > s) t > e else t < e)
        val validation = when {
            !targetDirectionValid -> "مرفوض: الهدف في اتجاه غير صحيح بالنسبة للدخول والوقف"
            rr != null && rr < 1.0 -> "تحذير: العائد أقل من مقدار المخاطرة"
            else -> "الحسابات السعرية متسقة؛ راجع قيمة العقد والسبريد لدى الوسيط"
        }
        return TradeCalculation(e, s, t, distance, targetDistance, distance / tick, rr, cashRisk, units, lots, validation)
    }
}
