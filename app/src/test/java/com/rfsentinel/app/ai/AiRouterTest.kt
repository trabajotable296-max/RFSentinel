package com.rfsentinel.app.ai

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeProvider(
    override val source: Source,
    var available: Boolean = true,
    var reply: String? = GOOD,
    var hang: Boolean = false,
) : AiProvider {
    var calls = 0
    override suspend fun isAvailable() = available
    override suspend fun generate(e: FlagEvidence, key: String, priority: Int): String? {
        calls++
        if (hang) awaitCancellation()
        return reply
    }
    companion object {
        const val GOOD = "WHAT: Likely Body camera (strong, 85/100).\n" +
            "WHY:\n- Company ID 0x034D (Axon)\nACTION: Note it.\nSHORT: Body cam"
        const val INVENTED = "WHAT: Likely Body camera (strong, 85/100) seen 7 times.\n" +
            "WHY:\n- Company ID 0x034D (Axon)\nACTION: Note it.\nSHORT: Body cam"
        const val GARBAGE = "sorry, I can't help with that"
    }
}

class AiRouterTest {
    private var now = 1_000_000L
    private val ev = FlagEvidence(
        category = "Body camera", tier = "strong", confidence = 85, distanceM = 40,
        signals = listOf("Company ID 0x034D (Axon)"), anomalies = emptyList(), following = false
    )
    private val local = FakeProvider(Source.LOCAL)
    private val cloud = FakeProvider(Source.CLOUD)

    private fun router(perHour: Int = 30) =
        AiRouter(local, cloud, clock = { now }, cloudPerHour = perHour)

    @Test fun offlineFirst_usesLocal_andNeverTouchesCloud() = runTest {
        val r = router().explain("m1", ev, AiMode.OFFLINE_FIRST)
        assertEquals(Source.LOCAL, r.source)
        assertEquals(1, local.calls); assertEquals(0, cloud.calls)
    }

    @Test fun offlineFirst_localUnavailable_fallsToCloud() = runTest {
        local.available = false
        val r = router().explain("m1", ev, AiMode.OFFLINE_FIRST)
        assertEquals(Source.CLOUD, r.source)
        assertEquals(0, local.calls); assertEquals(1, cloud.calls)
    }

    @Test fun offlineFirst_localGarbage_fallsToCloud() = runTest {
        local.reply = FakeProvider.GARBAGE
        val r = router().explain("m1", ev, AiMode.OFFLINE_FIRST)
        assertEquals(Source.CLOUD, r.source)
        assertEquals(1, local.calls); assertEquals(1, cloud.calls)
    }

    @Test fun inventedNumber_isRejected_andFallsThrough() = runTest {
        local.reply = FakeProvider.INVENTED
        val r = router().explain("m1", ev, AiMode.OFFLINE_FIRST)
        assertEquals(Source.CLOUD, r.source)
    }

    @Test fun bothFail_returnsTemplate() = runTest {
        local.reply = null; cloud.reply = FakeProvider.GARBAGE
        val r = router().explain("m1", ev, AiMode.OFFLINE_FIRST)
        assertEquals(Source.TEMPLATE, r.source)
        assertTrue(r.explanation.what.contains("Body camera"))
    }

    @Test fun onlineFirst_triesCloudBeforeLocal() = runTest {
        val r = router().explain("m1", ev, AiMode.ONLINE_FIRST)
        assertEquals(Source.CLOUD, r.source)
        assertEquals(0, local.calls)
    }

    @Test fun onlineFirst_cloudDown_fallsToLocal() = runTest {
        cloud.available = false
        assertEquals(Source.LOCAL, router().explain("m1", ev, AiMode.ONLINE_FIRST).source)
    }

    @Test fun offlineOnly_neverCallsCloud_evenWhenLocalFails() = runTest {
        local.reply = null
        val r = router().explain("m1", ev, AiMode.OFFLINE_ONLY)
        assertEquals(Source.TEMPLATE, r.source); assertEquals(0, cloud.calls)
    }

    @Test fun off_callsNothing() = runTest {
        val r = router().explain("m1", ev, AiMode.OFF)
        assertEquals(Source.TEMPLATE, r.source)
        assertEquals(0, local.calls + cloud.calls)
    }

    @Test fun secondCall_isServedFromCache() = runTest {
        val rt = router()
        rt.explain("m1", ev, AiMode.OFFLINE_FIRST); rt.explain("m1", ev, AiMode.OFFLINE_FIRST)
        assertEquals(1, local.calls)
    }

    @Test fun differentMode_doesNotReuseCache() = runTest {
        val rt = router()
        rt.explain("m1", ev, AiMode.OFFLINE_ONLY)
        assertEquals(Source.CLOUD, rt.explain("m1", ev, AiMode.ONLINE_FIRST).source)
    }

    @Test fun threeFailures_blockProvider_thenRecoverAfterCooldown() = runTest {
        local.reply = FakeProvider.GARBAGE
        val rt = router()
        repeat(3) { rt.explain("m$it", ev, AiMode.OFFLINE_ONLY) }
        assertEquals(3, local.calls)
        rt.explain("m9", ev, AiMode.OFFLINE_ONLY)
        assertEquals("blocked: no new call", 3, local.calls)
        now += 60_001; local.reply = FakeProvider.GOOD
        assertEquals(Source.LOCAL, rt.explain("m10", ev, AiMode.OFFLINE_ONLY).source)
        assertEquals(4, local.calls)
    }

    @Test fun success_resetsFailureCount() = runTest {
        val rt = router()
        local.reply = FakeProvider.GARBAGE
        repeat(2) { rt.explain("a$it", ev, AiMode.OFFLINE_ONLY) }
        local.reply = FakeProvider.GOOD; rt.explain("ok", ev, AiMode.OFFLINE_ONLY)
        local.reply = FakeProvider.GARBAGE
        repeat(2) { rt.explain("b$it", ev, AiMode.OFFLINE_ONLY) }
        local.reply = FakeProvider.GOOD
        assertEquals(Source.LOCAL, rt.explain("c", ev, AiMode.OFFLINE_ONLY).source)
    }

    @Test fun cloudRateLimit_blocksAfterLimit() = runTest {
        local.available = false
        val rt = router(perHour = 5)
        repeat(5) { assertEquals(Source.CLOUD, rt.explain("m$it", ev, AiMode.OFFLINE_FIRST).source) }
        assertEquals(Source.TEMPLATE, rt.explain("m5", ev, AiMode.OFFLINE_FIRST).source)
        assertEquals(5, cloud.calls)
    }

    @Test fun cloudRateLimit_windowSlides() = runTest {
        local.available = false
        val rt = router(perHour = 2)
        rt.explain("a", ev, AiMode.OFFLINE_FIRST); now += 1_000
        rt.explain("b", ev, AiMode.OFFLINE_FIRST)
        assertEquals(Source.TEMPLATE, rt.explain("c", ev, AiMode.OFFLINE_FIRST).source)
        now += 3_600_000L
        assertEquals(Source.CLOUD, rt.explain("d", ev, AiMode.OFFLINE_FIRST).source)
    }

    @Test fun rateLimit_doesNotAffectLocal() = runTest {
        val rt = router(perHour = 0)
        assertEquals(Source.LOCAL, rt.explain("m1", ev, AiMode.OFFLINE_FIRST).source)
    }

    @Test fun cachedCloudAnswers_dontConsumeTokens() = runTest {
        local.available = false
        val rt = router(perHour = 1)
        rt.explain("same", ev, AiMode.OFFLINE_FIRST); rt.explain("same", ev, AiMode.OFFLINE_FIRST)
        assertEquals(1, cloud.calls)
    }

    @Test fun peek_returnsTemplate_whenCacheIsEmpty() = runTest {
        val r = router().peek("m1", ev, AiMode.OFFLINE_FIRST)
        assertEquals(Source.TEMPLATE, r.source)
        assertEquals(0, local.calls + cloud.calls)
    }

    @Test fun peek_returnsModelAnswer_afterExplain() = runTest {
        val rt = router()
        rt.explain("m1", ev, AiMode.OFFLINE_FIRST)
        val r = rt.peek("m1", ev, AiMode.OFFLINE_FIRST)
        assertEquals(Source.LOCAL, r.source)
        assertEquals(1, local.calls)
    }

    @Test fun cancelledRequest_isNotCountedAsFailure() = runTest {
        local.hang = true
        val rt = router()
        repeat(3) { i ->
            val job = launch { rt.explain("c$i", ev, AiMode.OFFLINE_ONLY) }
            runCurrent()
            job.cancelAndJoin()
        }
        assertEquals(3, local.calls)
        local.hang = false
        val r = rt.explain("after", ev, AiMode.OFFLINE_ONLY)
        assertEquals("provider must not be in cooldown", Source.LOCAL, r.source)
        assertEquals(4, local.calls)
    }
}
