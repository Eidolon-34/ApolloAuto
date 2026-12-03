package com.apolloauto.player.data

import android.content.ContentUris
import android.content.Context
import android.database.sqlite.SQLiteException
import android.os.Build
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.coroutineContext

class DeviceMusicScanner(private val context: Context) {
    private val prefs = context.getSharedPreferences("indexed_audio_sync", Context.MODE_PRIVATE)
    private val _volumes = MutableStateFlow<Map<String, String>>(emptyMap())
    val volumes = _volumes.asStateFlow()
    @Volatile private var lastMounted: Set<String>? = null
    @Volatile private var fallbackRevisions: Map<String, IndexedVolumeRevision>? = null

    internal fun refreshNeeded(): Boolean {
        val mounted = mountedVolumes()
        if (lastMounted != mounted) return true
        val current = revisions(mounted)
        return fallbackRevisions?.let { current != it }
            ?: current.any { (name, revision) -> revision != savedRevision(name) }
    }

    internal suspend fun scan(
        cached: List<Track>,
        force: Boolean,
        onProgress: ((List<Track>) -> Unit)?
    ): IndexedScan {
        val mounted = mountedVolumes()
        val volumes = describeVolumes(mounted)
        val before = revisions(mounted)
        val saved = mounted.mapNotNull { name -> savedRevision(name)?.let { name to it } }.toMap()
        val hasScopedCatalog = cached.isNotEmpty() && cached.all { it.indexedVolume != null }
        val changed = changedIndexedVolumes(mounted, before, saved, force || !hasScopedCatalog)
        val needsMergedQuery = mounted.isEmpty() || !hasScopedCatalog || changed == mounted
        val tracks = try {
            val found = when {
                needsMergedQuery -> readRows(volumes, null, includeVolume = mounted.isNotEmpty(), onProgress)
                changed.isEmpty() -> emptyList()
                else -> readRows(volumes, changed, includeVolume = true, onProgress)
            }
            // OEM catalogs may expose audio through a single index without row-level volume data.
            if (found.any { it.indexedVolume == null }) {
                require(needsMergedQuery) { "Android returned unclassified audio for a volume query" }
                IndexedScan(found, emptyMap(), mounted, emptyMap())
            } else {
                val retained = retainIndexedRows(cached, mounted, changed, Track::indexedVolume) { track, available ->
                    val removable = volumes[track.indexedVolume]?.removable ?: track.indexedRemovable
                    if (track.available == available && track.indexedRemovable == removable) track
                    else track.copy(available = available, indexedRemovable = removable)
                }
                val all = if (retained.isEmpty()) found else if (found.isEmpty()) retained
                    else mergeScanPreview(retained, found, Track::id)
                val after = revisions(mounted)
                // If Android indexed more rows during the query, leave the preceding revision
                // so the next poll refreshes it again.
                val stable = before.filter { (name, revision) -> revision == after[name] }
                IndexedScan(all, stable, mounted, volumes.mapValues { it.value.label })
            }
        } catch (unsupported: IllegalArgumentException) {
            if (mounted.isEmpty()) throw unsupported
            mergedFallback(volumes, mounted, onProgress)
        } catch (unsupported: SQLiteException) {
            if (mounted.isEmpty()) throw unsupported
            mergedFallback(volumes, mounted, onProgress)
        }
        check(mounted == mountedVolumes()) { "Storage changed during the scan; retrying on the next check" }
        return tracks
    }

    private suspend fun mergedFallback(
        volumes: Map<String, IndexedVolume>,
        mounted: Set<String>,
        onProgress: ((List<Track>) -> Unit)?
    ): IndexedScan = IndexedScan(
        readRows(volumes, null, includeVolume = false, onProgress),
        emptyMap(), mounted, emptyMap()
    )

    internal fun recordObservation(scan: IndexedScan, keepRevisions: Boolean) {
        lastMounted = scan.mounted
        _volumes.value = scan.labels
        fallbackRevisions = if (scan.labels.isEmpty()) revisions(scan.mounted) else null
        if (!keepRevisions || scan.revisions.isEmpty()) return
        val edit = prefs.edit()
        for ((volume, revision) in scan.revisions) {
            edit.putString(volume, JSONObject()
                .put("version", revision.version)
                .put("generation", revision.generation)
                .toString())
        }
        edit.apply()
    }

    private fun savedRevision(name: String): IndexedVolumeRevision? {
        val raw = prefs.getString(name, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            IndexedVolumeRevision(json.getString("version"), json.getLong("generation"))
        }.getOrNull()
    }

    private fun mountedVolumes(): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptySet()
        return runCatching { MediaStore.getExternalVolumeNames(context) }
            .onFailure { Log.w(TAG, "Could not enumerate Android media volumes", it) }
            .getOrDefault(emptySet())
    }

    private fun revisions(mounted: Set<String>): Map<String, IndexedVolumeRevision> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyMap()
        return mounted.mapNotNull { name ->
            runCatching {
                val version: String? = MediaStore.getVersion(context, name)
                if (version == null) return@runCatching null
                name to IndexedVolumeRevision(version, MediaStore.getGeneration(context, name))
            }.getOrNull()
        }.toMap()
    }

    private fun describeVolumes(mounted: Set<String>): Map<String, IndexedVolume> {
        if (mounted.isEmpty()) return emptyMap()
        val storage = runCatching { context.getSystemService(StorageManager::class.java)?.storageVolumes }
            .getOrNull().orEmpty()
        return mounted.sorted().associateWith { name ->
            val device = storage.firstOrNull {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) it.mediaStoreVolumeName == name
                else if (it.isPrimary) name == MediaStore.VOLUME_EXTERNAL_PRIMARY
                else it.uuid?.lowercase(Locale.ROOT) == name
            }
            val removable = device?.isRemovable == true
            val label = when {
                removable -> device?.getDescription(context)?.takeIf { it.isNotBlank() } ?: "Removable storage"
                name == MediaStore.VOLUME_EXTERNAL_PRIMARY -> "Primary shared storage"
                else -> device?.getDescription(context)?.takeIf { it.isNotBlank() } ?: "Shared volume ${name}"
            }
            IndexedVolume(label, removable)
        }
    }

    private suspend fun readRows(
        volumes: Map<String, IndexedVolume>,
        onlyVolumes: Set<String>?,
        includeVolume: Boolean,
        onProgress: ((List<Track>) -> Unit)?
    ): List<Track> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_ADDED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection += MediaStore.Audio.Media.RELATIVE_PATH
            if (includeVolume) projection += MediaStore.Audio.Media.VOLUME_NAME
        }
        val selection = buildString {
            append("${MediaStore.Audio.Media.IS_MUSIC}!=0")
            append(" AND ${MediaStore.Audio.Media.IS_RINGTONE}==0")
            append(" AND ${MediaStore.Audio.Media.IS_NOTIFICATION}==0")
            append(" AND ${MediaStore.Audio.Media.IS_ALARM}==0")
            if (onlyVolumes != null) {
                append(" AND ${MediaStore.Audio.Media.VOLUME_NAME} IN (")
                append(onlyVolumes.joinToString(",") { "?" })
                append(")")
            }
        }
        val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        val found = ArrayList<Track>(256)
        val publish = ScanProgressPolicy()
        val cursor = context.contentResolver.query(
            collection, projection.toTypedArray(), selection, onlyVolumes?.toTypedArray(), sort
        ) ?: error("Android media index unavailable")
        cursor.use {
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val displayCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val relCol = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
            val volumeCol = cursor.getColumnIndex(MediaStore.Audio.Media.VOLUME_NAME)

            while (cursor.moveToNext()) {
                coroutineContext.ensureActive()
                val id = cursor.getLong(idCol)
                val rawTitle = cursor.getString(titleCol)
                val rawArtist = cursor.getString(artistCol)
                val rawAlbum = cursor.getString(albumCol)?.takeIf { it.isNotBlank() }
                val displayName = cursor.getString(displayCol)
                val duration = cursor.getLong(durationCol).coerceAtLeast(0L)
                val dateAddedMs = if (dateCol < 0) 0L else cursor.getLong(dateCol).coerceAtLeast(0L) * 1000L
                val relBase = if (relCol < 0) "" else cursor.getString(relCol)?.trimEnd('/').orEmpty()
                val volume = if (volumeCol < 0) null else cursor.getString(volumeCol)?.takeIf { it in volumes }
                require(onlyVolumes == null || volume in onlyVolumes) { "Android ignored the requested indexed volume" }
                val folder = relBase.substringAfterLast('/').ifBlank { "Indexed audio" }
                val relPath = if (relBase.isBlank()) displayName.orEmpty() else "$relBase/${displayName.orEmpty()}"
                if (!MediaStoreMusicFilter.isLikelyMusic(
                        relativePath = relBase.ifBlank { relPath },
                        bucketDisplayName = folder,
                        displayName = displayName,
                        title = rawTitle,
                        durationMs = duration
                    )
                ) continue

                val (title, artist, albumFromName) = FilenameMetadataParser.resolve(
                    embeddedTitle = rawTitle,
                    embeddedArtist = rawArtist,
                    displayName = displayName,
                    folderFallback = rawAlbum ?: folder
                )
                found += Track(
                    // Keep v109's aggregate URI and key so saved queues and playlists still resolve.
                    id = "phone:$id",
                    title = title,
                    artist = artist,
                    album = rawAlbum?.takeUnless { it.equals(rawTitle, ignoreCase = true) } ?: albumFromName,
                    uri = ContentUris.withAppendedId(collection, id),
                    folder = folder,
                    durationMs = duration,
                    albumId = cursor.getLong(albumIdCol),
                    relativePath = relPath,
                    dateAddedMs = dateAddedMs,
                    indexedVolume = volume,
                    indexedRemovable = volumes[volume]?.removable == true
                )
                if (onProgress != null && publish.shouldPublish(found.size, SystemClock.elapsedRealtime())) {
                    onProgress(found)
                }
            }
        }
        Log.i(TAG, "Android media index read ${found.size} rows")
        return found
    }

    private data class IndexedVolume(val label: String, val removable: Boolean)

    companion object {
        private const val TAG = "ApolloMediaIndex"
    }
}

internal data class IndexedScan(
    val tracks: List<Track>,
    val revisions: Map<String, IndexedVolumeRevision>,
    val mounted: Set<String>,
    val labels: Map<String, String>
)
