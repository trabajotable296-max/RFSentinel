package com.rfsentinel.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnomalyScorerTest {
    private val min = 60_000L
    private val hour = 3_600_000L

    @Test fun noHistory_scoresZero() {
        val r = AnomalyScorer.score(emptyList(), Sighting(0, -70))
        assertEquals(0, r.score)
        assertFalse(r.following)
        assertTrue(r.reasons.isEmpty())
    }

    @Test fun threePlacesOverTime_isFollowing() {
        val history = listOf(Sighting(0, -70, 0.0, 0.0), Sighting(6 * min, -70, 0.01, 0.0))
        val r = AnomalyScorer.score(history, Sighting(12 * min, -70, 0.02, 0.0))
        assertTrue(r.following)
        assertEquals(45, r.score)
        assertTrue(r.reasons.single().contains("3 separate places"))
    }

    @Test fun threePlacesTooQuickly_isNotFollowing() {
        val history = listOf(Sighting(0, -70, 0.0, 0.0), Sighting(2 * min, -70, 0.01, 0.0))
        val r = AnomalyScorer.score(history, Sighting(5 * min, -70, 0.02, 0.0))
        assertFalse(r.following)
        assertEquals(0, r.score)
    }

    @Test fun staysInOnePlace_isNotFollowing() {
        val history = listOf(Sighting(0, -70, 0.0, 0.0), Sighting(6 * min, -70, 0.001, 0.0))
        val r = AnomalyScorer.score(history, Sighting(12 * min, -70, 0.0005, 0.0))
        assertFalse(r.following)
        assertEquals(0, r.score)
    }

    @Test fun twoFarPlaces_scoresLower_andIsNotFollowing() {
        val r = AnomalyScorer.score(listOf(Sighting(0, -70, 0.0, 0.0)), Sighting(12 * min, -70, 0.02, 0.0))
        assertFalse(r.following)
        assertEquals(25, r.score)
    }

    @Test fun sightingsWithoutLocation_areIgnoredForFollowing() {
        val r = AnomalyScorer.score(listOf(Sighting(0, -70)), Sighting(20 * min, -70))
        assertEquals(0, r.score)
    }

    private fun steadyHistory() = listOf(-80, -78, -82, -80, -79, -81).mapIndexed { i, v -> Sighting(i * hour, v) }

    @Test fun strongJumpOverUsualLevel_isFlagged() {
        val r = AnomalyScorer.score(steadyHistory(), Sighting(10 * hour, -50))
        assertEquals(20, r.score)
        assertTrue(r.reasons.single().contains("much stronger"))
    }

    @Test fun normalSignal_isNotFlagged() {
        assertEquals(0, AnomalyScorer.score(steadyHistory(), Sighting(10 * hour, -79)).score)
    }

    @Test fun tooFewSamples_skipsSignalCheck() {
        val history = listOf(Sighting(0, -80), Sighting(hour, -80))
        assertEquals(0, AnomalyScorer.score(history, Sighting(2 * hour, -60)).score)
    }

    @Test fun repeatedVeryCloseSightings_areFlagged() {
        val history = listOf(Sighting(0, -45), Sighting(2 * min, -45))
        val r = AnomalyScorer.score(history, Sighting(4 * min, -45))
        assertEquals(15, r.score)
        assertTrue(r.reasons.single().contains("very close"))
    }

    @Test fun closeSightingsOutsideWindow_dontCount() {
        val history = listOf(Sighting(0, -45), Sighting(2 * min, -45))
        assertEquals(0, AnomalyScorer.score(history, Sighting(30 * min, -45)).score)
    }

    @Test fun signalsAdd_andStayWithinZeroToHundred() {
        val history = listOf(
            Sighting(0, -80, 0.0, 0.0), Sighting(1 * min, -80, 0.0, 0.0),
            Sighting(2 * min, -81, 0.0, 0.0), Sighting(3 * min, -79, 0.0, 0.0),
            Sighting(4 * min, -80, 0.01, 0.0), Sighting(5 * min, -80, 0.01, 0.0)
        )
        val r = AnomalyScorer.score(history, Sighting(12 * min, -45, 0.02, 0.0))
        assertTrue(r.following)
        assertTrue(r.score in 45..100)
        assertTrue(r.reasons.size >= 2)
    }
}
