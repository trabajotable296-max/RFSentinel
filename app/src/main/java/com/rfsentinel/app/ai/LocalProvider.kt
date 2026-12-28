package com.rfsentinel.app.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * The offline provider: builds the grounded prompt and asks the on-device [engine]. It never
 * throws for model problems (missing file, runtime error, timeout): it returns null so the router
 * counts a failure and falls back. Cancellation by the caller is rethrown untouched.
 *
 * [modelPath] returns the model file's path, or null when no model is installed.
 */
class LocalProvider(
    private val engine: LlmEngine,
    private val modelPath: () -> String?,
    private val timeoutMs: Long = 45_000L,
) : AiProvider {
    override val source: Source = Source.LOCAL

    override suspend fun isAvailable(): Boolean = modelPath() != null

    override suspend fun generate(e: FlagEvidence, key: String, priority: Int): String? {
        val path = modelPath() ?: return null
        return try {
            withTimeout(timeoutMs) { engine.generate(path, FlagPrompt.build(e)) }
        } catch (t: TimeoutCancellationException) {
            null
        } catch (c: CancellationException) {
            throw c
        } catch (ex: Exception) {
            null
        }
    }
}
