package com.apolloauto.player.data

internal data class IndexedVolumeRevision(val version: String, val generation: Long)

internal fun changedIndexedVolumes(
    mounted: Set<String>,
    current: Map<String, IndexedVolumeRevision>,
    saved: Map<String, IndexedVolumeRevision>,
    force: Boolean
): Set<String> = mounted.filterTo(linkedSetOf()) { volume ->
    val revision = current[volume]
    force || revision == null || revision != saved[volume]
}

/** Keep cached rows from unmounted volumes. Only a successful query reconciles deletions. */
internal fun <T> retainIndexedRows(
    cached: List<T>,
    mounted: Set<String>,
    rescanned: Set<String>,
    volumeOf: (T) -> String?,
    withAvailability: (T, Boolean) -> T
): List<T> = buildList {
    cached.forEach { row ->
        val volume = volumeOf(row)
        if (volume != null && volume !in rescanned) {
            add(withAvailability(row, volume in mounted))
        }
    }
}
