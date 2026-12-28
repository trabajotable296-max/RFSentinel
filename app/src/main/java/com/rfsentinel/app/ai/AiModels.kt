package com.rfsentinel.app.ai

data class FlagEvidence(
    val category: String,
    val tier: String,
    val confidence: Int,
    val distanceM: Int?,
    val signals: List<String>,
    val anomalies: List<String>,
    val following: Boolean
)

data class Explanation(val what: String, val why: List<String>, val action: String, val short: String)

enum class AiMode { OFF, OFFLINE_ONLY, OFFLINE_FIRST, ONLINE_FIRST }
enum class Source { LOCAL, CLOUD, TEMPLATE }
data class AiResult(val explanation: Explanation, val source: Source)
