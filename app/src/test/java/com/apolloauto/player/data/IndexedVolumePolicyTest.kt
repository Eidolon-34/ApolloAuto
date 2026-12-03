package com.apolloauto.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexedVolumePolicyTest {
    private val primary = "external_primary"
    private val usb = "cafe-1234"
    private val same = IndexedVolumeRevision("index1", 9)

    @Test
    fun refreshSkipsStableVolumesAndReadsAChangedOrUnversionedVolume() {
        val mounted = setOf(primary, usb)
        val previous = mapOf(primary to same, usb to same)
        assertEquals(emptySet<String>(), changedIndexedVolumes(mounted, previous, previous, false))
        assertEquals(setOf(usb), changedIndexedVolumes(mounted, mapOf(primary to same), previous, false))
        assertEquals(setOf(usb), changedIndexedVolumes(mounted,
            previous + (usb to same.copy(generation = 10)), previous, false))
        assertEquals(setOf(usb), changedIndexedVolumes(mounted,
            previous + (usb to same.copy(version = "index2")), previous, false))
        assertEquals(mounted, changedIndexedVolumes(mounted, previous, previous, true))
    }

    @Test
    fun detachAndUnchangedReconnectKeepAllTenThousandKeys() {
        val known = Row("phone:1", primary)
        val usbTracks = (2..10001).map { Row("phone:$it", usb) }
        val catalog = listOf(known) + usbTracks

        fun retain(cached: List<Row>, mounted: Set<String>, rescanned: Set<String> = emptySet()): List<Row> =
            retainIndexedRows(cached, mounted, rescanned, Row::volume) { row, available ->
                if (row.available == available) row else row.copy(available = available)
            }

        val detached = retain(catalog, setOf(primary))
        assertEquals(listOf(known), detached.filter { it.available })
        assertEquals(catalog.map { it.id }, detached.map { it.id })
        assertEquals(catalog, retain(detached, setOf(primary, usb)))
        assertEquals(listOf(known), retain(catalog, setOf(primary, usb), setOf(usb)))
    }

    @Test
    fun firstScanPublishesEarlyAndLimitsCatalogCopies() {
        val policy = ScanProgressPolicy()
        val snapshots = (1..10000).filter { policy.shouldPublish(it, it.toLong()) }

        assertEquals(64, snapshots.first())
        assertEquals(500, snapshots[1])
        assertEquals(6, snapshots.size)
        assertTrue(snapshots.drop(1).zipWithNext().all { (old, new) -> new - old >= 2000 })
        assertFalse(checkpointDue(64, 0, null, 64))
        assertTrue(checkpointDue(snapshots[1], 0, null, snapshots[1].toLong()))
    }

    private data class Row(val id: String, val volume: String, val available: Boolean = true)
}
