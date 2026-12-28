package com.rfsentinel.app.ai

fun parse(raw: String): Explanation? {
    fun line(k: String) = Regex("^$k:\\s*(.+)$", RegexOption.MULTILINE).find(raw)?.groupValues?.get(1)?.trim()
    val what = line("WHAT") ?: return null
    val action = line("ACTION") ?: return null
    val short = line("SHORT") ?: what.take(40)
    val why = Regex("^- (.+)$", RegexOption.MULTILINE).findAll(raw).map { it.groupValues[1].trim() }.take(3).toList()
    return Explanation(what, why, action, short)
}
