package com.rfsentinel.app.ai

/**
 * Runs one prompt through an on-device language model. Implementations own the model's memory:
 * they load it on first use and release it in [close]. Kept as an interface so the provider and
 * router are testable without native code, and so the runtime (LiteRT-LM today) can be swapped.
 */
interface LlmEngine {
    /** Returns the model's raw text, or null when it produced none. May throw on runtime errors. */
    suspend fun generate(modelPath: String, prompt: String): String?

    /** Frees the loaded model. Safe to call more than once. */
    fun close()
}
