package com.rfsentinel.app.ai

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeEngine(
    var reply: String? = "WHAT: ok",
    var fail: Boolean = false,
    var delayMs: Long = 0,
) : LlmEngine {
    var calls = 0
    var lastPath: String? = null
    var lastPrompt: String? = null
    override suspend fun generate(modelPath: String, prompt: String): String? {
        calls++
        lastPath = modelPath
        lastPrompt = prompt
        if (delayMs > 0) delay(delayMs)
        if (fail) throw IllegalStateException("boom")
        return reply
    }
    override fun close() {}
}

class LocalProviderTest {
    private val ev = FlagEvidence(
        category = "Body camera", tier = "strong", confidence = 85, distanceM = 40,
        signals = listOf("Company ID 0x034D (Axon)"), anomalies = emptyList(), following = false
    )

    @Test fun sourceIsLocal() {
        assertEquals(Source.LOCAL, LocalProvider(FakeEngine(), { "/m" }).source)
    }

    @Test fun unavailable_withoutModel() = runTest {
        assertFalse(LocalProvider(FakeEngine(), { null }).isAvailable())
    }

    @Test fun available_withModel() = runTest {
        assertTrue(LocalProvider(FakeEngine(), { "/m" }).isAvailable())
    }

    @Test fun noModel_returnsNull_andNeverCallsEngine() = runTest {
        val engine = FakeEngine()
        assertNull(LocalProvider(engine, { null }).generate(ev, "k", 0))
        assertEquals(0, engine.calls)
    }

    @Test fun passesModelPath_andGroundedPrompt() = runTest {
        val engine = FakeEngine(reply = "WHAT: hello")
        val out = LocalProvider(engine, { "/models/g.litertlm" }).generate(ev, "k", 0)
        assertEquals("WHAT: hello", out)
        assertEquals("/models/g.litertlm", engine.lastPath)
        assertTrue(engine.lastPrompt!!.contains("Body camera"))
        assertTrue(engine.lastPrompt!!.contains("85/100"))
    }

    @Test fun engineError_returnsNull() = runTest {
        assertNull(LocalProvider(FakeEngine(fail = true), { "/m" }).generate(ev, "k", 0))
    }

    @Test fun slowEngine_timesOut_returnsNull() = runTest {
        val engine = FakeEngine(delayMs = 5_000)
        assertNull(LocalProvider(engine, { "/m" }, timeoutMs = 1_000).generate(ev, "k", 0))
        assertEquals(1, engine.calls)
    }

    @Test fun callerCancellation_isNotSwallowed() = runTest {
        val engine = FakeEngine(delayMs = 1_000_000)
        val provider = LocalProvider(engine, { "/m" }, timeoutMs = 2_000_000)
        val job = launch { provider.generate(ev, "k", 0) }
        runCurrent()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }
}
