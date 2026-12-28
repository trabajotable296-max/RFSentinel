package com.rfsentinel.app.ai

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One time the device was heard. Location is optional (no GPS fix). */
data class Sighting(val timeMs: Long, val rssi: Int, val lat: Double? = null, val lon: Double? = null)

/** [reasons] are plain facts, ready for FlagEvidence.anomalies. */
data class AnomalyResult(val score: Int, val following: Boolean, val reasons: List<String>)

/**
 * Offline, deterministic anomaly scorer. No model, no network, no Android types, so it is
 * cheap to run on every flag and easy to unit-test. Three independent signals:
 *  - following: the same device seen in several separate places over time;
 *  - signal jump: much stronger than this device's own usual level;
 *  - close and persistent: repeatedly very strong in a short window.
 */
object AnomalyScorer {
    const val PLACE_RADIUS_M = 300.0
    const val MIN_FOLLOW_SPAN_MS = 10 * 60_000L
    const val FAR_PAIR_M = 1000.0
    const val MIN_RSSI_SAMPLES = 5
    const val RSSI_Z = 2.5
    const val MIN_STD = 4.0
    const val CLOSE_RSSI = -50
    const val CLOSE_WINDOW_MS = 10 * 60_000L
    const val CLOSE_MIN_SIGHTINGS = 3

    fun score(history: List<Sighting>, latest: Sighting): AnomalyResult {
        val all = (history + latest).sortedBy { it.timeMs }
        var score = 0
        var following = false
        val reasons = mutableListOf<String>()

        val located = all.filter { it.lat != null && it.lon != null }
        if (located.size >= 2 && located.last().timeMs - located.first().timeMs >= MIN_FOLLOW_SPAN_MS) {
            val centers = mutableListOf<Pair<Double, Double>>()
            for (s in located) {
                val p = s.lat!! to s.lon!!
                if (centers.none { distanceM(it, p) < PLACE_RADIUS_M }) centers += p
            }
            var maxD = 0.0
            for (i in centers.indices) for (j in i + 1 until centers.size) {
                maxD = max(maxD, distanceM(centers[i], centers[j]))
            }
            val minutes = ((located.last().timeMs - located.first().timeMs) / 60_000L).toInt()
            if (centers.size >= 3) {
                score += 45
                following = true
                reasons += "Seen in ${centers.size} separate places over $minutes minutes"
            } else if (centers.size == 2 && maxD >= FAR_PAIR_M) {
                score += 25
                reasons += "Seen in 2 places about ${maxD.roundToInt()} m apart over $minutes minutes"
            }
        }

        if (history.size >= MIN_RSSI_SAMPLES) {
            val mean = history.map { it.rssi.toDouble() }.average()
            val variance = history.map { (it.rssi - mean) * (it.rssi - mean) }.average()
            val std = sqrt(variance).coerceAtLeast(MIN_STD)
            if ((latest.rssi - mean) / std >= RSSI_Z) {
                score += 20
                reasons += "Signal is ${latest.rssi} dBm, much stronger than its usual ${mean.roundToInt()} dBm"
            }
        }

        val close = all.count { it.timeMs >= latest.timeMs - CLOSE_WINDOW_MS && it.rssi >= CLOSE_RSSI }
        if (close >= CLOSE_MIN_SIGHTINGS) {
            score += 15
            reasons += "Stayed very close (at least $CLOSE_RSSI dBm) for $close sightings within 10 minutes"
        }

        return AnomalyResult(score.coerceIn(0, 100), following, reasons)
    }

    private fun distanceM(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(a.first)
        val p2 = Math.toRadians(b.first)
        val dp = p2 - p1
        val dl = Math.toRadians(b.second - a.second)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * asin(sqrt(h))
    }
}
