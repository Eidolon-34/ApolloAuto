package com.apolloauto.player.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONObject
import java.io.File

/**
 * Persists per-source track catalogs so the library survives process death.
 * Sources alone are not enough — [MusicSourceStore] keeps tracks in memory unless cached here.
 */
class LibraryCatalogCache(context: Context) {
    private val dir = File(context.filesDir, "library_cache").also { it.mkdirs() }

    fun loadAll(sourceIds: Collection<String>): Map<String, List<Track>> {
        val out = LinkedHashMap<String, List<Track>>()
        for (id in sourceIds) {
            val tracks = load(id)
            if (tracks.isNotEmpty()) out[id] = tracks
        }
        return out
    }

    fun load(sourceId: String): List<Track> = read(fileFor(sourceId))

    fun loadCheckpoint(sourceId: String): List<Track> = read(checkpointFor(sourceId))

    private fun read(file: File): List<Track> {
        return runCatching {
            JsonReader(AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8)).use { reader ->
                reader.beginArray()
                buildList {
                    while (reader.hasNext()) {
                        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                            reader.skipValue()
                            continue
                        }
                        val row = JSONObject()
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val name = reader.nextName()
                            when (reader.peek()) {
                                JsonToken.STRING -> row.put(name, reader.nextString())
                                JsonToken.NUMBER -> {
                                    val number = reader.nextString()
                                    row.put(name, number.toLongOrNull() ?: number)
                                }
                                JsonToken.BOOLEAN -> row.put(name, reader.nextBoolean())
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        parseTrack(row)?.let(::add)
                    }
                    reader.endArray()
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(sourceId: String, tracks: List<Track>): Boolean = write(fileFor(sourceId), tracks)

    fun saveCheckpoint(sourceId: String, tracks: List<Track>): Boolean = write(checkpointFor(sourceId), tracks)

    private fun write(file: File, tracks: List<Track>): Boolean {
        val atomic = AtomicFile(file)
        val stream = try { atomic.startWrite() } catch (_: Exception) { return false }
        return try {
            val writer = stream.bufferedWriter()
            writer.write("[")
            tracks.forEachIndexed { index, track ->
                if (index != 0) writer.write(",")
                writer.write(toJson(track).toString())
            }
            writer.write("]")
            writer.flush()
            atomic.finishWrite(stream)
            true
        } catch (_: Exception) {
            atomic.failWrite(stream)
            false
        }
    }

    fun clearCheckpoint(sourceId: String) {
        AtomicFile(checkpointFor(sourceId)).delete()
    }

    fun remove(sourceId: String) {
        AtomicFile(fileFor(sourceId)).delete()
        clearCheckpoint(sourceId)
    }

    private fun checkpointFor(sourceId: String): File =
        File(dir, fileFor(sourceId).name + ".partial")

    private fun fileFor(sourceId: String): File {
        val safe = sourceId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(dir, "$safe.json")
    }

    private fun toJson(t: Track): JSONObject = JSONObject()
        .put("id", t.id)
        .put("title", t.title)
        .put("artist", t.artist)
        .put("album", t.album)
        .put("uri", t.uri.toString())
        .put("folder", t.folder)
        .put("durationMs", t.durationMs)
        .put("artworkUri", t.artworkUri?.toString())
        .put("lyricsUri", t.lyricsUri?.toString())
        .put("albumId", t.albumId)
        .put("sourceId", t.sourceId)
        .put("sourceKind", t.sourceKind.name)
        .put("relativePath", t.relativePath)
        .put("available", t.available)
        .put("dateAddedMs", t.dateAddedMs)
        .put("indexedVolume", t.indexedVolume)
        .put("indexedRemovable", t.indexedRemovable)

    private fun parseTrack(o: JSONObject): Track? = runCatching {
        val uriStr = o.getString("uri")
        Track(
            id = o.getString("id"),
            title = o.optString("title", "Unknown"),
            artist = o.optString("artist", "Unknown"),
            album = o.optString("album", ""),
            uri = Uri.parse(uriStr),
            folder = o.optString("folder", "Library"),
            durationMs = o.optLong("durationMs", 0L),
            artworkUri = o.optString("artworkUri").takeIf { it.isNotBlank() && it != "null" }?.let(Uri::parse),
            lyricsUri = o.optString("lyricsUri").takeIf { it.isNotBlank() && it != "null" }?.let(Uri::parse),
            albumId = o.optLong("albumId", -1L),
            sourceId = o.optString("sourceId", MusicSourceStore.PHONE_MEDIASTORE_ID),
            sourceKind = runCatching {
                MusicSourceKind.valueOf(o.optString("sourceKind", MusicSourceKind.PHONE_MEDIASTORE.name))
            }.getOrDefault(MusicSourceKind.PHONE_MEDIASTORE),
            relativePath = o.optString("relativePath", ""),
            available = o.optBoolean("available", true),
            dateAddedMs = o.optLong("dateAddedMs", 0L),
            indexedVolume = o.optString("indexedVolume").takeIf { it.isNotBlank() && it != "null" },
            indexedRemovable = o.optBoolean("indexedRemovable")
        )
    }.getOrNull()
}
