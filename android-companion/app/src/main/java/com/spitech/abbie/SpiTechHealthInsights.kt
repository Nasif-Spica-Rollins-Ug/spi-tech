package com.spitech.abbie

import java.util.Locale
import kotlin.math.roundToInt

/** Deterministic diagnostics that never guesses a provider error reason. */
internal object SpiTechHealthInsights {
    fun build(
        connection: String, uptimeSeconds: Long, rssBytes: Long,
        heapUsedBytes: Long, heapTotalBytes: Long, loadAverage: Double?,
        cpuCores: Int, received: Int, processed: Int, sent: Int,
        failed: Int, sendFailed: Int, processingFailed: Int,
        delivered: Int, read: Int, recentEvents: List<String>
    ): String {
        val findings = mutableListOf<String>()
        when (connection.lowercase(Locale.ROOT)) {
            "connected" -> findings += "HEALTHY · WhatsApp is connected."
            "disconnected" -> findings += "CRITICAL · WhatsApp is disconnected. Check the WhatsApp link and authentication before expecting messages to flow."
            "connecting" -> findings += "WARNING · WhatsApp is still connecting. Wait for the connection handshake to finish before treating the service as ready."
            else -> findings += "UNKNOWN · WhatsApp connection state was not supplied by the monitoring API; Abbie cannot confirm connectivity."
        }

        if (received > processed) findings += "WARNING · $received messages/events arrived but only $processed were marked processed (${received - processed} outstanding). Check the processing queue and recent processing errors."
        else if (received > 0 && processed >= received) findings += "HEALTHY · Processing has kept pace with incoming activity ($processed processed for $received received)."

        if (failed > 0) {
            val breakdown = buildList {
                if (sendFailed > 0) add("$sendFailed outgoing send failure(s)")
                if (processingFailed > 0) add("$processingFailed message-processing failure(s)")
            }.joinToString(", ").ifBlank { "Other runtime or command failures may be included" }
            val context = recentEvents.take(3).joinToString("; ").ifBlank { "No recent failure event details are available." }
            findings += "WARNING · $failed total failed event(s) were recorded in 24 hours; $breakdown. Recent failure context: $context. Raw message content and exception text are not stored; check protected server logs for exact causes."
        } else findings += "HEALTHY · No failed events are currently reported by the 24-hour counter."

        if (sent > 0 && delivered == 0 && read == 0) findings += "INFO · No delivery/read receipt events are recorded. This does not mean messages were not delivered; receipt telemetry may be unavailable or not yet observed."
        else if (delivered > 0) findings += "INFO · WhatsApp has reported $delivered delivery receipt(s) and $read read receipt(s) in the current window."

        if (heapTotalBytes > 0L) {
            val percent = (heapUsedBytes.toDouble() / heapTotalBytes.toDouble() * 100.0).coerceIn(0.0, 100.0)
            findings += "MEMORY · JavaScript heap is ${percent.roundToInt()}% of currently allocated heap (${formatMb(heapUsedBytes)} / ${formatMb(heapTotalBytes)}). This is not the Node.js heap limit; compare repeated samples to detect growth."
        }
        if (rssBytes > 0L) findings += "MEMORY · Server process RSS is ${formatMb(rssBytes)}; this includes JavaScript heap plus native/runtime memory."

        if (loadAverage != null && cpuCores > 0) {
            val perCore = loadAverage / cpuCores.toDouble()
            val label = when { perCore >= 1.5 -> "elevated"; perCore >= 0.8 -> "moderate"; else -> "low" }
            findings += "CPU · 1-minute system load is ${String.format(Locale.ROOT, "%.2f", loadAverage)} across $cpuCores available core(s) ($label relative to core count). This is a load average, not a percentage."
        }
        if (uptimeSeconds in 1L..3599L) findings += "INFO · The process has been running for less than an hour. A recent restart or deployment may explain the low uptime."
        findings += "NEXT · Refresh after a few minutes and compare memory, processing, failures and connection status. Abbie reports observed facts separately from possible explanations."
        return findings.joinToString("\n\n")
    }

    private fun formatMb(bytes: Long): String =
        String.format(Locale.ROOT, "%.1f MB", bytes.coerceAtLeast(0L) / 1048576.0)
}
