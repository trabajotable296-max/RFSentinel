package com.rfsentinel.app.ai

object Templates {
    fun explain(e: FlagEvidence) = Explanation(
        what = "Likely ${e.category} (${e.tier}, ${e.confidence}/100).",
        why = e.signals.take(3),
        action = if (e.following) "It has stayed with you. Consider moving or checking your belongings."
                 else "Note it and see whether it appears again.",
        short = e.category.take(24)
    )
}
