package com.spitech.abbie

import java.util.Locale
import kotlin.math.roundToInt

/** Deterministic diagnostics that never guesses a provider error reason. */
internal object SpiTechHealthInsights {
    fun build(
        connection: String, uptimeSeconds: Long, rssBytes: Long,
        heapUsedBytes: Long, heapTotalBytes: Long, loadAverage: Double?,
        cpuCores: Int, received: Int, processed: Int, sent: Int,
        failed: Int, delivered: Int, read: Int, recentEvents: List<String>
    ): String {
        val findings = mutableListOf<String>()
        val connected = connection.equals("connected", ignoreCase = true)
        if (!connected) findings += "CRITICAL · WhatsApp is disconnected. Check the WhatsApp link and authentication before expecting messages to flow."
        else findings += "HEALTHY · WhatsApp is connected."

        if (received > processed) findings += "WARNING · $received messages/events arrived but only $processed were marked processed (${received - processed} outstanding). Check the processing queue and recent processing errors."
        else if (received > 0 && processed >= received) findings += "HEALTHY · Processing has kept pace with incoming activity ($processed processed for $received received)."

        if (failed > 0) {
            val context = recentEvents.take(3).joinToString("; ").ifBlank { "No recent event details are available." }
            findings += "WARNING · $failed failure(s) were recorded in the 24-hour counters. Recent event context: $context. Raw message content and exception text are not stored; check protected server logs for the exact cause."
        } else findings += "HEALTHY · No failures are currently reported by the 24-hour failure counter."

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
