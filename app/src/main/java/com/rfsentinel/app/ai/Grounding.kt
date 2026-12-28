package com.rfsentinel.app.ai

object Grounding {
    private val banned = listOf("guaranteed", "definitely", "certainly", "arrest", "illegal")

    fun ok(x: Explanation, e: FlagEvidence): Boolean {
        val allowed = (e.signals + e.anomalies + e.category + e.tier).joinToString(" ").lowercase()
        val text = (x.what + " " + x.why.joinToString(" ") + " " + x.action).lowercase()
        val numbersOk = Regex("\\d+").findAll(text).all {
            it.value in allowed || it.value == e.confidence.toString() || it.value == "100"
        }
        return numbersOk && banned.none { it in text } && x.short.length <= 40
    }
}
