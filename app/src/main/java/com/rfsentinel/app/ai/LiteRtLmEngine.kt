package com.rfsentinel.app.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [LlmEngine] on LiteRT-LM (CPU backend). Loading a model can take several seconds, so everything
 * runs off the main thread. The model is loaded on first use, reused for later flags, and released
 * after [idleUnloadMs] without a request so it does not hold hundreds of MB while the app idles.
 *
 * One request at a time (the mutex), each in a fresh conversation, so no flag's text leaks into
 * another's answer. [cacheDir] must be writable (use Context.cacheDir.path). [maxNumTokens] caps
 * prompt plus answer and sizes the model's memory; 1024 is ample for a short explanation.
 *
 * Not unit-tested in CI (it needs the native library and a model file): check it on a device.
 */
class LiteRtLmEngine(
    private val cacheDir: String,
    private val maxNumTokens: Int = 1024,
    private val idleUnloadMs: Long = 60_000L,
) : LlmEngine {
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: Engine? = null
    private var loadedPath: String? = null
    private var idleJob: Job? = null

    @Volatile private var closeRequested = false

    override suspend fun generate(modelPath: String, prompt: String): String? = mutex.withLock {
        idleJob?.cancel()
        closeRequested = false
        try {
            withContext(Dispatchers.Default) { runOnce(modelPath, prompt) }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            dropEngine()
            if (t is Exception) throw t
            throw IllegalStateException("LiteRT-LM failed: ${t.javaClass.simpleName}", t)
        } finally {
            if (closeRequested) dropEngine() else scheduleUnload()
        }
    }

    override fun close() {
        closeRequested = true
        idleJob?.cancel()
        if (mutex.tryLock()) {
            try {
                dropEngine()
            } finally {
                mutex.unlock()
            }
        }
    }

    private fun runOnce(modelPath: String, prompt: String): String? {
        val e = loaded(modelPath)
        val text = e.createConversation().use { it.sendMessage(prompt).toString() }
        return text.takeIf { it.isNotBlank() }
    }

    private fun loaded(path: String): Engine {
        engine?.let { if (loadedPath == path) return it }
        dropEngine()
        val e = Engine(
            EngineConfig(
                modelPath = path,
                backend = Backend.CPU(),
                maxNumTokens = maxNumTokens,
                cacheDir = cacheDir,
            )
        )
        try {
            e.initialize()
        } catch (t: Throwable) {
            runCatching { e.close() }
            throw t
        }
        engine = e
        loadedPath = path
        return e
    }

    private fun dropEngine() {
        runCatching { engine?.close() }
        engine = null
        loadedPath = null
    }

    private fun scheduleUnload() {
        idleJob = scope.launch {
            delay(idleUnloadMs)
            mutex.withLock { dropEngine() }
        }
    }
}
