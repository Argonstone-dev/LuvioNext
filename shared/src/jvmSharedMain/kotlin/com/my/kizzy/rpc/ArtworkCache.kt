package com.my.kizzy.rpc

internal object ArtworkCache {
    private const val MAX_ENTRIES = 128
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, String>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_ENTRIES
    }

    suspend fun getOrFetch(key: String, fetch: suspend () -> String?): String? {
        synchronized(lock) { cache[key] }?.let { return it }
        return fetch()?.also { asset ->
            synchronized(lock) { cache[key] = asset }
        }
    }

    fun clear() {
        synchronized(lock) { cache.clear() }
    }
}
