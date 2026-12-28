package com.rfsentinel.app.ai

object Scrub {
    private val serial = Regex("\\d{4,}")
    private val mac = Regex("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}")

    fun forCloud(e: FlagEvidence) = e.copy(
        distanceM = e.distanceM?.let { (it / 25) * 25 },
        signals = e.signals.map { clean(it) },
        anomalies = if (e.anomalies.isEmpty()) emptyList() else listOf("seen repeatedly")
    )

    private fun clean(s: String) = mac.replace(serial.replace(s) { "#".repeat(it.value.length) }, "<addr>")
}
