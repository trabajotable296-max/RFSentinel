package com.rfsentinel.app.ai

import kotlin.coroutines.cancellation.CancellationException

class AiRouter(
    private val local: AiProvider,
    private val cloud: AiProvider,
    private val clock: () -> Long = System::currentTimeMillis,
    private val cloudPerHour: Int = 30,
    private val failLimit: Int = 3,
    private val cooldownMs: Long = 60_000L,
    private val cacheMax: Int = 200,
) {
    private val cache = LinkedHashMap<String, AiResult>()
    private val failures = HashMap<Source, Int>()
    private val blockedUntil = HashMap<Source, Long>()
    private val cloudCalls = ArrayDeque<Long>()

    fun cacheKey(mac: String, e: FlagEvidence, mode: AiMode) =
        "$mac|$mode|${e.confidence}|${e.signals.hashCode()}|${e.anomalies.hashCode()}|${e.following}"

    fun peek(mac: String, e: FlagEvidence, mode: AiMode): AiResult =
        cache[cacheKey(mac, e, mode)] ?: AiResult(Templates.explain(e), Source.TEMPLATE)

    suspend fun explain(mac: String, e: FlagEvidence, mode: AiMode, priority: Int = 2): AiResult {
        val key = cacheKey(mac, e, mode)
        cache[key]?.let { return it }
        for (p in order(mode)) {
            if (clock() < (blockedUntil[p.source] ?: 0L) || !p.isAvailable()) continue
            if (p.source == Source.CLOUD && !takeCloudToken()) continue
            val raw = try {
                p.generate(e, "$mac|${p.source}", priority)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                null
            }
            val parsed = raw?.let(::parse)?.takeIf { Grounding.ok(it, e) }
            if (parsed == null) { fail(p.source); continue }
            failures[p.source] = 0; blockedUntil.remove(p.source)
            return AiResult(parsed, p.source).also { remember(key, it) }
        }
        return AiResult(Templates.explain(e), Source.TEMPLATE)
    }

    fun clearCache() = cache.clear()

    private fun remember(key: String, r: AiResult) {
        cache[key] = r
        val it = cache.keys.iterator()
        while (cache.size > cacheMax && it.hasNext()) { it.next(); it.remove() }
    }

    private fun order(m: AiMode) = when (m) {
        AiMode.OFF -> emptyList()
        AiMode.OFFLINE_ONLY -> listOf(local)
        AiMode.OFFLINE_FIRST -> listOf(local, cloud)
        AiMode.ONLINE_FIRST -> listOf(cloud, local)
    }

    private fun fail(s: Source) {
        val n = (failures[s] ?: 0) + 1
        if (n >= failLimit) { blockedUntil[s] = clock() + cooldownMs; failures[s] = 0 } else failures[s] = n
    }

    private fun takeCloudToken(): Boolean {
        val now = clock()
        while (cloudCalls.isNotEmpty() && now - cloudCalls.first() > 3_600_000L) cloudCalls.removeFirst()
        if (cloudCalls.size >= cloudPerHour) return false
        cloudCalls.addLast(now); return true
    }
}
