package com.rfsentinel.app.ai

interface AiProvider {
    val source: Source
    suspend fun isAvailable(): Boolean
    suspend fun generate(e: FlagEvidence, key: String, priority: Int): String?
}
