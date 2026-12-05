package com.spitech.abbie

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpiTechHealthInsightsTest {
    @Test
    fun connectedAndFullyProcessedActivityIsReportedAsHealthy() {
        val report = SpiTechHealthInsights.build(
            connection = "connected", uptimeSeconds = 7200,
            rssBytes = 171L * 1024 * 1024, heapUsedBytes = 41L * 1024 * 1024,
            heapTotalBytes = 47L * 1024 * 1024, loadAverage = 2.07,
            cpuCores = 2, received = 56, processed = 56, sent = 46,
            failed = 0, sendFailed = 0, processingFailed = 0,
            delivered = 0, read = 0, recentEvents = emptyList()
        )
        assertTrue(report.contains("WhatsApp is connected"))
        assertTrue(report.contains("Processing has kept pace"))
        assertTrue(report.contains("No failed events"))
        assertTrue(report.contains("does not mean messages were not delivered"))
        assertTrue(report.contains("not a percentage"))
    }

    @Test
    fun failuresAreBrokenDownWithoutExposingMessageContent() {
        val report = SpiTechHealthInsights.build(
            connection = "connected", uptimeSeconds = 120,
            rssBytes = 100L * 1024 * 1024, heapUsedBytes = 80L * 1024 * 1024,
            heapTotalBytes = 100L * 1024 * 1024, loadAverage = 1.5,
            cpuCores = 1, received = 20, processed = 17, sent = 12,
            failed = 3, sendFailed = 2, processingFailed = 1,
            delivered = 0, read = 0, recentEvents = listOf("message send failed")
        )
        assertTrue(report.contains("3 total failed event(s)"))
        assertTrue(report.contains("2 outgoing send failure(s)"))
        assertTrue(report.contains("1 message-processing failure(s)"))
        assertTrue(report.contains("3 outstanding"))
        assertFalse(report.contains("private message body"))
    }

    @Test
    fun unknownConnectionIsNotMisreportedAsDisconnected() {
        val report = SpiTechHealthInsights.build(
            connection = "unknown", uptimeSeconds = 0,
            rssBytes = 0, heapUsedBytes = 0, heapTotalBytes = 0,
            loadAverage = null, cpuCores = 1,
            received = 0, processed = 0, sent = 0,
            failed = 0, sendFailed = 0, processingFailed = 0,
            delivered = 0, read = 0, recentEvents = emptyList()
        )
        assertTrue(report.contains("cannot confirm connectivity"))
        assertFalse(report.contains("WhatsApp is disconnected"))
    }
}
