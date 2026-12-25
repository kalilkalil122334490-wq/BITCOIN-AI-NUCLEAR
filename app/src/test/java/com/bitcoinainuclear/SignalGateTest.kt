package com.bitcoinainuclear

import org.junit.Assert.assertEquals
import org.junit.Test

class SignalGateTest {
    private val required = listOf("1m", "5m", "15m", "30m", "1h", "4h", "1d")

    private fun frames(scores: Map<String, Double>): List<SignalFrameState> =
        required.map { SignalFrameState(it, scores[it] ?: 0.0) }

    @Test
    fun consensusCanConfirmWithFiveAlignedFramesWhenOneIsMissing() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.40, "15m" to 0.50,
            "30m" to 0.25, "1h" to 0.30, "4h" to 0.45
        )).filterNot { it.interval == "1d" }
        assertEquals("BULLISH", evaluateMultiTimeframeConsensus(states, required))
    }

    @Test
    fun consensusRequiresFiveDirectionalFramesAndOneHigherFrame() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.40, "15m" to 0.50,
            "30m" to 0.0, "1h" to 0.0, "4h" to 0.45, "1d" to 0.40
        ))
        assertEquals("BULLISH", evaluateMultiTimeframeConsensus(states, required))
    }

    @Test
    fun buyRequiresFiveFramesAndBothHigherFrames() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.40, "15m" to 0.50,
            "30m" to 0.0, "1h" to 0.0, "4h" to 0.45, "1d" to 0.40
        ))
        assertEquals("BUY", evaluateSignalGate(states, required, "15m", 0.50, 22.0, 0.62))
    }

    @Test
    fun weakSelectedTimeframeCannotTriggerSignal() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.40, "15m" to 0.10,
            "30m" to 0.0, "1h" to 0.0, "4h" to 0.45, "1d" to 0.40
        ))
        assertEquals("WAIT", evaluateSignalGate(states, required, "15m", 0.10, 22.0, 0.62))
    }

    @Test
    fun fourDirectionalFramesAreNotEnough() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.0, "15m" to 0.50,
            "30m" to 0.0, "1h" to 0.0, "4h" to 0.45, "1d" to 0.40
        ))
        assertEquals("WAIT", evaluateSignalGate(states, required, "15m", 0.50, 22.0, 0.62))
    }

    @Test
    fun fewerThanFiveAvailableFramesWait() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.40, "15m" to 0.50,
            "30m" to 0.25, "1h" to 0.30, "4h" to 0.45
        )).filter { it.interval in setOf("1m", "5m", "15m", "4h") }
        assertEquals("WAIT", evaluateSignalGate(states, required, "15m", 0.50, 22.0, 0.62))
    }

    @Test
    fun oneHigherTimeframeCanConfirmWithoutTheOther() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.40, "15m" to 0.50,
            "30m" to 0.25, "1h" to 0.30, "4h" to 0.45, "1d" to -0.40
        ))
        assertEquals("BUY", evaluateSignalGate(states, required, "15m", 0.50, 22.0, 0.62))
    }

    @Test
    fun weakAdxAbstains() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.40, "15m" to 0.50,
            "30m" to 0.25, "1h" to 0.30, "4h" to 0.45, "1d" to 0.40
        ))
        assertEquals("WAIT", evaluateSignalGate(states, required, "15m", 0.50, 12.0, 0.62))
    }

    @Test
    fun recentStopLossesRaiseTheConfirmationThreshold() {
        val states = frames(mapOf(
            "1m" to 0.35, "5m" to 0.40, "15m" to 0.50,
            "30m" to 0.25, "1h" to 0.30, "4h" to 0.45, "1d" to 0.40
        ))
        assertEquals("BUY", evaluateSignalGate(states, required, "15m", 0.50, 22.0, 0.62))
        assertEquals("WAIT", evaluateSignalGate(states, required, "15m", 0.50, 22.0, 0.55, 0.58))
    }

    @Test
    fun sellRequiresFiveFramesAndBothHigherFrames() {
        val states = frames(mapOf(
            "1m" to -0.35, "5m" to -0.40, "15m" to -0.50,
            "30m" to -0.25, "1h" to -0.30, "4h" to -0.45, "1d" to -0.40
        ))
        assertEquals("SELL", evaluateSignalGate(states, required, "15m", -0.50, 22.0, -0.62))
    }
}
