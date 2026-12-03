package com.apolloauto.player.data

/** Keep the completed library visible until a successful final scan reconciles removals. */
internal fun <T, K> mergeScanPreview(previous: List<T>, discovered: List<T>, key: (T) -> K): List<T> =
    LinkedHashMap<K, T>(maxOf(previous.size, discovered.size)).apply {
        previous.forEach { put(key(it), it) }
        discovered.forEach { put(key(it), it) }
    }.values.toList()

/** Show an early result, then require both elapsed time and meaningful catalog growth. */
internal class ScanProgressPolicy {
    private var lastSize = 0
    private var lastMs = 0L

    fun shouldPublish(size: Int, nowMs: Long): Boolean {
        val due = when {
            lastSize == 0 -> size >= 64
            lastSize < 500 -> size >= 500
            else -> size - lastSize >= 500 && nowMs - lastMs >= 2_000
        }
        if (due) {
            lastSize = size
            lastMs = nowMs
        }
        return due
    }
}

/** Bound first-scan disk churn and never replace a more complete checkpoint. */
internal fun checkpointDue(size: Int, savedSize: Int, lastWriteMs: Long?, nowMs: Long): Boolean =
    size - savedSize >= 500 && (lastWriteMs == null || nowMs - lastWriteMs >= 20_000L)
