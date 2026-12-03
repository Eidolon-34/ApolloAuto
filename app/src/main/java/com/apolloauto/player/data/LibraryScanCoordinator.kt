package com.apolloauto.player.data

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext

/**
 * Scans all enabled music sources without blocking playback.
 * Android indexed audio and user-granted storage folders.
 */
class LibraryScanCoordinator(
    private val context: Context,
    private val sourceStore: MusicSourceStore,
    private val deviceScanner: DeviceMusicScanner,
    private val safScanner: SafLibraryScanner,
    private val libraryStore: LibraryStore,
    private val m3uService: M3uPlaylistService,
    private val playlistStore: PlaylistStore,
    private val artEnricher: AlbumArtEnricher
) {
    private val scanMutex = Mutex()

    suspend fun scanAllEnabled(autoImportDiscoveredM3u: Boolean = true) = runScan {
        scanAllLocked(autoImportDiscoveredM3u)
    }

    /** Coalesce automatic requests; unchanged indexed volumes do not need a row scan. */
    suspend fun scanDue() = withContext(Dispatchers.IO) {
        if (scanMutex.isLocked) return@withContext
        val due = sourceStore.sources.value.filter { source ->
            source.enabled && (AutoScanPolicy.isDue(source.lastScanMs, System.currentTimeMillis()) ||
                (source.kind == MusicSourceKind.PHONE_MEDIASTORE && deviceScanner.refreshNeeded()))
        }
        if (due.isNotEmpty()) runScan { scanAllLocked(true, due, forceIndex = false) }
    }

    suspend fun scanStorageChanged() = runScan {
        val sources = sourceStore.sources.value.filter { it.enabled &&
            (it.kind == MusicSourceKind.PHONE_MEDIASTORE || it.kind == MusicSourceKind.USB_SSD ||
                it.kind == MusicSourceKind.SD_CARD) }
        if (sources.isNotEmpty()) scanAllLocked(true, sources, forceIndex = false)
    }

    /**
     * Callers usually launch from Compose's Main scope. Keep catalog merges, cache writes,
     * provider access and source setup off that thread, and never let an ordinary storage
     * exception terminate the activity. Cancellation still belongs to the caller.
     */
    private suspend fun <T> runScan(action: suspend () -> T): T? = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            libraryStore.setScanning(true)
            try {
                action()
            } catch (cancelled: CancellationException) {
                libraryStore.setStatus("Scan cancelled — previous library retained")
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Library operation failed", error)
                libraryStore.setStatus(
                    "Library operation failed: ${error.message ?: "storage unavailable"}. " +
                        "Reconnect the drive or choose the folder again."
                )
                null
            } finally {
                libraryStore.setScanning(false)
            }
        }
    }

    private suspend fun scanAllLocked(
        autoImportDiscoveredM3u: Boolean,
        sources: List<MusicSource> = sourceStore.sources.value.filter { it.enabled },
        forceIndex: Boolean = true
    ) {
        if (sources.isEmpty()) {
            libraryStore.setScanning(false)
            libraryStore.setStatus("No music sources enabled — open Settings → Library")
            Log.w(TAG, "scanAllEnabled: no enabled sources")
            return
        }
        libraryStore.setScanning(true)
        libraryStore.setStatus("Scanning ${sources.size} source(s)…")
        Log.i(TAG, "scanAllEnabled: ${sources.joinToString { "${it.kind}/${it.label}" }}")
        try {
            // Indexed audio usually returns before document trees finish walking.
            for (source in sources.sortedBy { it.kind != MusicSourceKind.PHONE_MEDIASTORE }) {
                try {
                    scanOneLocked(source, autoImportDiscoveredM3u, forceIndex)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(TAG, "Source unavailable; continuing other sources", error)
                } finally {
                    sourceStore.clearScanPreview(source.id)
                }
            }
            val total = libraryStore.tracks.value.size
            if (total == 0) {
                libraryStore.setStatus(
                    "Scan finished with 0 tracks. Check indexed audio or add a folder in Settings → Library."
                )
            }
        } finally {
            libraryStore.setScanning(false)
        }
        // Folder covers only during SAF walk — fill embedded art afterward.
        enrichBounded()
    }

    companion object {
        private const val TAG = "ApolloLibScan"
    }

    suspend fun scanOne(source: MusicSource, autoImportDiscoveredM3u: Boolean = true) = runScan {
        try { scanOneLocked(source, autoImportDiscoveredM3u) }
        finally { sourceStore.clearScanPreview(source.id) }
    }

    private suspend fun scanOneLocked(
        source: MusicSource,
        autoImportDiscoveredM3u: Boolean = true,
        forceIndex: Boolean = true
    ) {
        coroutineContext.ensureActive()
        when (source.kind) {
            MusicSourceKind.PHONE_MEDIASTORE -> {
                val previous = sourceStore.tracksForSource(source.id)
                val preview = sourceStore.needsScanPreview(source.id)
                val result = try {
                    libraryStore.setStatus("Checking Android indexed audio…")
                    deviceScanner.scan(previous, forceIndex || preview, if (preview) {
                        { batch -> sourceStore.previewScan(source.id, batch) }
                    } else null)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    sourceStore.recordScanFailure(
                        source.id, error.message ?: "Android media index unavailable", connected = false
                    )
                    throw error
                }
                if (result.labels.isEmpty() && result.tracks.isEmpty() && previous.isNotEmpty()) {
                    sourceStore.recordScanFailure(
                        source.id, "Android's index returned no audio. Previous library kept.", connected = false
                    )
                    deviceScanner.recordObservation(result, keepRevisions = false)
                } else {
                    val saved = if (!preview && previous == result.tracks) {
                        sourceStore.recordUnchangedScan(source.id)
                        true
                    } else {
                        sourceStore.recordScanResult(source.id, result.tracks)
                    }
                    deviceScanner.recordObservation(result, keepRevisions = saved)
                }
            }
            MusicSourceKind.PHONE_FOLDER,
            MusicSourceKind.USB_SSD,
            MusicSourceKind.SD_CARD,
            MusicSourceKind.OTHER -> {
                val outcome = safScanner.scanSource(source)
                if (autoImportDiscoveredM3u && outcome.error == null) {
                    importDiscovered(outcome.playlists)
                }
            }
        }
    }

    /**
     * Prefer the selected device folder while preserving indexed audio as a fallback.
     */
    suspend fun addPhoneFolder(treeUri: Uri, displayName: String?): MusicSource? = runScan {
        val kind = MusicSourceStore.inferKindFromDisplayName(displayName)
        // Prefer PHONE_FOLDER when SAF root looks like internal storage.
        val resolvedKind = when (kind) {
            MusicSourceKind.USB_SSD, MusicSourceKind.SD_CARD -> kind
            else -> MusicSourceKind.PHONE_FOLDER
        }
        val source = sourceStore.upsertSafSource(
            treeUri = treeUri,
            kind = resolvedKind,
            label = displayName?.ifBlank { null } ?: MusicSourceStore.defaultLabel(resolvedKind),
            makePreferred = true
        )
        takePersistablePermission(treeUri)
        sourceStore.useExclusivePhoneFolder(source.id)
        scanOneLocked(source)
        enrichBounded()
        if (sourceStore.scanErrors.value[source.id] == null) {
            libraryStore.setStatus("Device folder active — ${source.label}.")
        }
        source
    }

    suspend fun addUsbOrExternal(treeUri: Uri, displayName: String?): MusicSource? = runScan {
        val kind = MusicSourceStore.inferKindFromDisplayName(displayName).let {
            if (it == MusicSourceKind.PHONE_FOLDER) MusicSourceKind.USB_SSD else it
        }
        val source = sourceStore.upsertSafSource(
            treeUri = treeUri,
            kind = kind,
            label = displayName?.ifBlank { null } ?: MusicSourceStore.defaultLabel(kind),
            makePreferred = false
        )
        takePersistablePermission(treeUri)
        scanOneLocked(source)
        enrichBounded()
        source
    }

    private suspend fun importDiscovered(files: List<DiscoveredPlaylistFile>) = withContext(Dispatchers.IO) {
        var previousSourceId: String? = null
        var tracks = emptyList<Track>()
        for (file in files) {
            coroutineContext.ensureActive()
            try {
                val dir = file.relativePath.substringBeforeLast('/', missingDelimiterValue = "")
                if (previousSourceId != file.sourceId) {
                    tracks = sourceStore.tracksForSource(file.sourceId)
                    previousSourceId = file.sourceId
                }
                val preview = m3uService.preview(file.uri, tracks, dir)
                m3uService.importConfirmed(preview)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Skipping unreadable playlist: ${file.name}", error)
            }
        }
    }

    suspend fun enrichCachedArtwork() = withContext(Dispatchers.IO) {
        if (!scanMutex.tryLock()) return@withContext
        try {
            enrichBounded()
        } finally {
            scanMutex.unlock()
        }
    }

    private suspend fun enrichBounded() {
        try {
            artEnricher.enrichMissing(maxTracks = 24)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "art enrich failed", error)
        }
    }

    private fun takePersistablePermission(treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }
}
