package com.rfsentinel.app.ai

object FlagPrompt {
    private const val SYSTEM = """
You explain wireless-device alerts for a privacy app.
Rules:
- Use ONLY the facts under EVIDENCE. Never add devices, brands, or intentions.
- A match is a guess from radio signals, not proof. Say "likely" or "may be".
- If tier is weak, say it is uncertain.
- Plain language, no jargon. Do not give legal advice.
- Reply in exactly this format and nothing else:
WHAT: <one sentence>
WHY: <up to 3 short bullets, each starting with "- ">
ACTION: <one sentence>
SHORT: <under 8 words, for a voice alert>
"""

    fun build(e: FlagEvidence): String = buildString {
        append(SYSTEM.trim()).append("\n\nEVIDENCE\n")
        append("category: ${e.category}\n")
        append("tier: ${e.tier} (${e.confidence}/100)\n")
        append("distance: ${e.distanceM?.let { "about $it m" } ?: "unknown"}\n")
        append("following_you: ${e.following}\n")
        append("signals:\n")
        e.signals.take(5).forEach { append("- $it\n") }
        if (e.anomalies.isNotEmpty()) {
            append("unusual_because:\n")
            e.anomalies.take(3).forEach { append("- $it\n") }
        }
        append("\nANSWER:\n")
    }
}
