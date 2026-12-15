package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Test

class QualityScaleTest {

    @Test
    fun wifiRssiBoundaries() {
        assertEquals(Quality.GOOD, QualityScale.wifiRssi(-40))
        assertEquals(Quality.GOOD, QualityScale.wifiRssi(-60))
        assertEquals(Quality.FAIR, QualityScale.wifiRssi(-61))
        assertEquals(Quality.FAIR, QualityScale.wifiRssi(-75))
        assertEquals(Quality.POOR, QualityScale.wifiRssi(-76))
    }

    @Test
    fun cellRsrpBoundaries() {
        assertEquals(Quality.GOOD, QualityScale.cellRsrp(-90))
        assertEquals(Quality.FAIR, QualityScale.cellRsrp(-95))
        assertEquals(Quality.POOR, QualityScale.cellRsrp(-110))
    }

    @Test
    fun latencyBoundaries() {
        assertEquals(Quality.GOOD, QualityScale.latencyMs(18.0))
        assertEquals(Quality.GOOD, QualityScale.latencyMs(50.0))
        assertEquals(Quality.FAIR, QualityScale.latencyMs(120.0))
        assertEquals(Quality.POOR, QualityScale.latencyMs(150.1))
    }

    @Test
    fun packetLossAndUtilization() {
        assertEquals(Quality.GOOD, QualityScale.packetLossPercent(0.0))
        assertEquals(Quality.FAIR, QualityScale.packetLossPercent(5.0))
        assertEquals(Quality.POOR, QualityScale.packetLossPercent(20.0))
        assertEquals(Quality.GOOD, QualityScale.channelUtilizationPercent(40.0))
        assertEquals(Quality.FAIR, QualityScale.channelUtilizationPercent(55.0))
        assertEquals(Quality.POOR, QualityScale.channelUtilizationPercent(90.0))
    }

    @Test
    fun missingOrImpossibleValuesAreUnknown() {
        assertEquals(Quality.UNKNOWN, QualityScale.wifiRssi(null))
        // Android reports Integer.MAX_VALUE when the signal is unavailable.
        assertEquals(Quality.UNKNOWN, QualityScale.cellRsrp(Int.MAX_VALUE))
        assertEquals(Quality.UNKNOWN, QualityScale.wifiRssi(5))
        assertEquals(Quality.UNKNOWN, QualityScale.latencyMs(-1.0))
        assertEquals(Quality.UNKNOWN, QualityScale.latencyMs(Double.NaN))
        assertEquals(Quality.UNKNOWN, QualityScale.packetLossPercent(101.0))
    }
}
