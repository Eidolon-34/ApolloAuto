package com.apolloauto.player.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.apolloauto.player.ApolloApp
import com.apolloauto.player.data.LibraryFilter
import com.apolloauto.player.data.LibraryFilterState
import com.apolloauto.player.data.M3uImportPreview
import com.apolloauto.player.data.Playlist
import com.apolloauto.player.data.PlaylistStore
import com.apolloauto.player.data.SmartPlaylistQueries
import com.apolloauto.player.data.FolderIdentity
import com.apolloauto.player.data.folderIdentity
import com.apolloauto.player.data.Track
import com.apolloauto.player.data.displayArtist
import com.apolloauto.player.data.displaySecondary
import com.apolloauto.player.data.displayTitle
import com.apolloauto.player.media.PlayerController
import com.apolloauto.player.theme.ApolloCyberTheme
import com.apolloauto.player.theme.ApolloSpace
import com.apolloauto.player.theme.ApolloTypeScale
import com.apolloauto.player.theme.LocalBodyFont
import com.apolloauto.player.theme.LocalHudFont
import com.apolloauto.player.theme.LocalHudPalette
import com.apolloauto.player.ui.components.ArtworkThumb
import com.apolloauto.player.ui.home.ApolloBottomNav
import com.apolloauto.player.ui.home.CompactApolloHeader
import com.apolloauto.player.ui.home.HomeDestination
import com.apolloauto.player.ui.home.LibraryCategory
import com.apolloauto.player.ui.home.LibraryFilterChips
import com.apolloauto.player.ui.home.RadioHome
import com.apolloauto.player.ui.hud.ApolloHudButton
import com.apolloauto.player.ui.hud.useKenneyChrome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ApolloCyberTheme {
                ApolloHomeScreen()
            }
        }
    }
}

@Composable
private fun ApolloHomeScreen() {
    val context = LocalContext.current
    val app = ApolloApp.instance
    val p = LocalHudPalette.current
    val body = LocalBodyFont.current
    val hud = LocalHudFont.current
    val scope = rememberCoroutineScope()
    val tracks by app.libraryStore.tracks.collectAsState()
    val query by app.libraryStore.query.collectAsState()
    val source by app.libraryStore.source.collectAsState()
    val scanning by app.libraryStore.scanning.collectAsState()
    val status by app.libraryStore.status.collectAsState()
    val playlists by app.playlistStore.playlists.collectAsState()
    val themeId by app.themeStore.themeId.collectAsState()
    val interfaceStyle by app.themeStore.interfaceStyle.collectAsState()
    val sleep by app.sleepTimerController.state.collectAsState()
    val controller = remember { PlayerController(context.applicationContext) }
    val playback by controller.state.collectAsState()

    var destination by remember { mutableStateOf(HomeDestination.HOME) }
    var libraryCategory by remember { mutableStateOf(LibraryCategory.FOLDERS) }
    var selectedFolder by remember { mutableStateOf<FolderIdentity?>(null) }
    var includeSubfolders by remember { mutableStateOf(false) }
    val librarySources by app.musicSourceStore.sources.collectAsState()
    BackHandler(enabled = destination == HomeDestination.LIBRARY && selectedFolder != null) {
        selectedFolder = null
    }
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var addTrackId by remember { mutableStateOf<String?>(null) }
    var addTrackTitle by remember { mutableStateOf("") }
    var m3uPreview by remember { mutableStateOf<M3uImportPreview?>(null) }
    var importBusy by remember { mutableStateOf(false) }
    fun previewPlaylist(uri: Uri) {
        if (importBusy) return
        importBusy = true
        scope.launch {
            try {
                runLibraryAction(
                    action = {
                        val catalog = app.libraryStore.tracks.value
                        m3uPreview = withContext(Dispatchers.IO) {
                            app.m3uPlaylistService.preview(uri, catalog)
                        }
                    },
                    onFailure = {
                        Toast.makeText(context, "Could not open this M3U playlist.", Toast.LENGTH_LONG).show()
                    },
                    onCancelled = {}
                )
            } finally { importBusy = false }
        }
    }
    val playStats by app.playHistoryStore.stats.collectAsState()
    val firstSeen by app.trackFirstSeenStore.map.collectAsState()
    val kenney = useKenneyChrome(interfaceStyle)

    val libFilter by app.musicSourceStore.filter.collectAsState()
    val filtered = remember(tracks, query, libFilter, destination) {
        if (destination != HomeDestination.LIBRARY) return@remember emptyList()
        val base = app.musicSourceStore.filteredTracks()
        val q = query.trim()
        if (q.isEmpty()) base
        else {
            val needle = q.lowercase()
            base.filter {
                it.title.lowercase().contains(needle) ||
                    it.artist.lowercase().contains(needle) ||
                    it.album.lowercase().contains(needle) ||
                    it.folder.lowercase().contains(needle) ||
                    it.relativePath.lowercase().contains(needle)
            }
        }
    }
    val carTracks = remember(tracks, playlists, query, destination, libraryCategory) {
        val showsCarFavorites = destination == HomeDestination.CAR ||
            (destination == HomeDestination.LIBRARY && libraryCategory == LibraryCategory.CAR)
        if (!showsCarFavorites) return@remember emptyList()
        filterList(app.playlistStore.resolveById(PlaylistStore.CAR_FAVORITES_ID, tracks), query)
    }
    val selectedPlaylistTracks = remember(tracks, playlists, selectedPlaylistId, query) {
        val id = selectedPlaylistId ?: return@remember emptyList()
        filterList(app.playlistStore.resolveById(id, tracks), query)
    }
    val newTracks = remember(tracks, firstSeen, query, destination, libraryCategory) {
        if (destination != HomeDestination.LIBRARY || libraryCategory != LibraryCategory.NEW) return@remember emptyList()
        filterList(SmartPlaylistQueries.recentlyAdded(tracks, firstSeen), query)
    }
    val unplayedTracks = remember(tracks, playStats, query, destination, libraryCategory) {
        if (destination != HomeDestination.LIBRARY || libraryCategory != LibraryCategory.UNPLAYED) return@remember emptyList()
        filterList(SmartPlaylistQueries.unplayed(tracks, playStats), query)
    }

    val exportM3u = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val pl = playlists.find { it.id == selectedPlaylistId } ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                app.m3uPlaylistService.exportM3u8(pl, app.libraryStore.tracks.value, uri)
                app.libraryStore.setStatus("Exported ${pl.name}.m3u8")
            }.onFailure {
                app.libraryStore.setStatus("M3U export failed: ${it.message ?: "error"}")
            }
        }
    }

    DisposableEffect(Unit) {
        app.playlistStore.ensureCarFavorites()
        controller.connect()
        onDispose { controller.release() }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            controller.pollPosition()
            delay(400)
        }
    }

    fun scanLibrary(force: Boolean = true) {
        app.appScope.launch {
            if (force) app.libraryScanCoordinator.scanAllEnabled()
            else app.libraryScanCoordinator.scanDue()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) scanLibrary()
        else app.libraryStore.setStatus("Audio permission denied — enable in Settings")
    }

    fun requestLibraryScan(force: Boolean = true) {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) scanLibrary(force) else permissionLauncher.launch(permission)
    }

    LaunchedEffect(Unit) {
        requestLibraryScan(force = false)
    }

    fun openSettings() {
        context.startActivity(Intent(context, SettingsActivity::class.java))
    }

    fun openCarMode() {
        context.startActivity(Intent(context, CarModeActivity::class.java))
    }

    CyberBackground {
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = ApolloSpace.screenPadding)
                        .padding(top = ApolloSpace.space8)
                ) {
                    val companionLine by app.themeStore.companionLine.collectAsState()
                    CompactApolloHeader(
                        themeLabel = themeId.label.take(14),
                        sourceLabel = if (source == com.apolloauto.player.data.LibrarySource.USB) "USB" else "DEVICE",
                        playing = playback.playing,
                        sleepLabel = if (sleep.running) "SLEEP ${sleep.remainingMs / 60000}m" else null,
                        companionLine = companionLine,
                        onSettings = ::openSettings
                    )

                    when (destination) {
                        HomeDestination.HOME -> {
                            RadioHome(
                                title = playback.title,
                                artist = playback.artist,
                                artwork = playback.artworkUri,
                                status = if (scanning) "Indexing music · " + status else status,
                                playing = playback.playing,
                                progress = progressOf(playback.positionMs, playback.durationMs),
                                onPrevious = controller::skipPrevious,
                                onPlayPause = controller::togglePlayPause,
                                onNext = controller::skipNext,
                                onLibrary = {
                                    libraryCategory = LibraryCategory.FOLDERS
                                    selectedFolder = null
                                    destination = HomeDestination.LIBRARY
                                },
                                onPlaylists = {
                                    selectedPlaylistId = null
                                    destination = HomeDestination.PLAYLISTS
                                },
                                onCarMode = ::openCarMode
                            )
                        }

                        HomeDestination.LIBRARY -> {
                            SearchField(query) { app.libraryStore.setQuery(it) }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("All" to LibraryFilter.ALL, "Device" to LibraryFilter.PHONE, "Removable" to LibraryFilter.USB)
                                    .forEach { (label, filter) ->
                                        ApolloHudButton(
                                            if (libFilter.mode == filter) "$label ✓" else label,
                                            { app.musicSourceStore.setFilter(LibraryFilterState(filter)) },
                                            Modifier.weight(1f), height = 48.dp
                                        )
                                    }
                            }
                            Spacer(Modifier.height(ApolloSpace.space8))
                            LibraryFilterChips(
                                selected = libraryCategory,
                                interfaceStyle = interfaceStyle,
                                onSelect = {
                                    libraryCategory = it
                                    selectedFolder = null
                                    selectedPlaylistId = null
                                }
                            )
                            Spacer(Modifier.height(ApolloSpace.space8))
                            val recentTracks = remember(tracks, playStats, libraryCategory) {
                                if (libraryCategory == LibraryCategory.RECENT) app.playHistoryStore.recentlyPlayed(tracks)
                                else emptyList()
                            }
                            val topTracks = remember(tracks, playStats, libraryCategory) {
                                if (libraryCategory == LibraryCategory.TOP) app.playHistoryStore.mostPlayed(tracks)
                                else emptyList()
                            }
                            Text(
                                when (libraryCategory) {
                                    LibraryCategory.FOLDERS -> "FOLDERS"
                                    LibraryCategory.TRACKS -> "LIBRARY // ${filtered.size}"
                                    LibraryCategory.CAR -> "CAR FAVORITES // ${carTracks.size}"
                                    LibraryCategory.PLAYLISTS -> "PLAYLISTS // ${playlists.size}"
                                    LibraryCategory.NEW -> "RECENTLY ADDED // ${newTracks.size}"
                                    LibraryCategory.UNPLAYED -> "UNPLAYED // ${unplayedTracks.size}"
                                    LibraryCategory.RECENT -> "RECENT // ${recentTracks.size}"
                                    LibraryCategory.TOP -> "MOST PLAYED // ${topTracks.size}"
                                    LibraryCategory.ARTISTS -> "ARTISTS"
                                    LibraryCategory.ALBUMS -> "ALBUMS"
                                },
                                color = p.primary,
                                fontFamily = hud,
                                fontSize = ApolloTypeScale.sectionSp.sp,
                                letterSpacing = 1.sp
                            )
                            Spacer(Modifier.height(ApolloSpace.space8))
                            when (libraryCategory) {
                                LibraryCategory.FOLDERS -> {
                                    val indexedLabels by app.deviceScanner.volumes.collectAsState()
                                    val grouped = remember(filtered) { filtered.groupBy { it.folderIdentity() } }
                                    val folderKeys = remember(grouped) {
                                        grouped.keys.flatMap { it.ancestors() }.distinct()
                                            .sortedWith(compareBy({ it.sourceId }, { it.indexedVolume }, { it.path }))
                                    }
                                    val folder = selectedFolder
                                    if (folder == null) {
                                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(folderKeys) { key ->
                                                val label = key.indexedVolume?.let { volume ->
                                                    indexedLabels[volume] ?: "Indexed storage"
                                                } ?: librarySources.find { it.id == key.sourceId }?.label ?: "Music source"
                                                Text(
                                                    "$label / ${key.path.ifEmpty { "Root files" }} · ${grouped[key]?.size ?: 0}",
                                                    color = p.soft, fontFamily = body,
                                                    modifier = Modifier.fillMaxWidth().clickable {
                                                        selectedFolder = key
                                                        includeSubfolders = grouped[key].isNullOrEmpty()
                                                    }.padding(vertical = 16.dp, horizontal = 12.dp)
                                                )
                                            }
                                            if (grouped.isEmpty()) item { Text("No folders yet. Check Settings → Library.", color = p.dim) }
                                        }
                                    } else {
                                        val folderTracks = remember(filtered, folder, includeSubfolders) {
                                            filtered.filter { folder.contains(it.folderIdentity(), includeSubfolders) }
                                        }
                                        Text(folder.path.ifEmpty { "Root files" }, color = p.soft, fontFamily = body, maxLines = 2)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            CompactChip("BACK", false, Modifier.weight(1f)) { selectedFolder = null }
                                            CompactChip("SUBFOLDERS", includeSubfolders, Modifier.weight(1f)) { includeSubfolders = !includeSubfolders }
                                            CompactChip("PLAY FOLDER", false, Modifier.weight(1f)) {
                                                if (folderTracks.isNotEmpty()) controller.playTracks(folderTracks, 0)
                                            }
                                        }
                                        TrackList(
                                            tracks = folderTracks, playingId = playback.mediaId,
                                            playlistStore = app.playlistStore, modifier = Modifier.weight(1f),
                                            onPlay = { list, index -> controller.playTracks(list, index) },
                                            onAdd = { track -> addTrackId = track.id; addTrackTitle = track.title },
                                            onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                        )
                                    }
                                }

                                LibraryCategory.TRACKS -> TrackList(
                                    tracks = filtered,
                                    playingId = playback.mediaId,
                                    playlistStore = app.playlistStore,
                                    emptyText = "No tracks yet. Check Settings → Library.",
                                    modifier = Modifier.weight(1f),
                                    onPlay = { list, index -> controller.playTracks(list, index) },
                                    onAdd = { track ->
                                        addTrackId = track.id
                                        addTrackTitle = track.title
                                    },
                                    onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                )

                                LibraryCategory.CAR -> TrackList(
                                    tracks = carTracks,
                                    playingId = playback.mediaId,
                                    playlistStore = app.playlistStore,
                                    emptyText = "No Car Favorites yet. Save a track to add it here.",
                                    modifier = Modifier.weight(1f),
                                    onPlay = { list, index -> controller.playTracks(list, index) },
                                    onAdd = { track ->
                                        addTrackId = track.id
                                        addTrackTitle = track.title
                                    },
                                    onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                )

                                LibraryCategory.NEW -> TrackList(
                                    tracks = newTracks,
                                    playingId = playback.mediaId,
                                    playlistStore = app.playlistStore,
                                    emptyText = "No recently added tracks yet. Scan a folder or USB drive.",
                                    modifier = Modifier.weight(1f),
                                    onPlay = { list, index -> controller.playTracks(list, index) },
                                    onAdd = { track ->
                                        addTrackId = track.id
                                        addTrackTitle = track.title
                                    },
                                    onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                )

                                LibraryCategory.UNPLAYED -> TrackList(
                                    tracks = unplayedTracks,
                                    playingId = playback.mediaId,
                                    playlistStore = app.playlistStore,
                                    emptyText = "Everything has been played. Respect.",
                                    modifier = Modifier.weight(1f),
                                    onPlay = { list, index -> controller.playTracks(list, index) },
                                    onAdd = { track ->
                                        addTrackId = track.id
                                        addTrackTitle = track.title
                                    },
                                    onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                )

                                LibraryCategory.RECENT -> TrackList(
                                    tracks = recentTracks,
                                    playingId = playback.mediaId,
                                    playlistStore = app.playlistStore,
                                    emptyText = "Nothing played yet. The void is patient.",
                                    modifier = Modifier.weight(1f),
                                    onPlay = { list, index -> controller.playTracks(list, index) },
                                    onAdd = { track ->
                                        addTrackId = track.id
                                        addTrackTitle = track.title
                                    },
                                    onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                )

                                LibraryCategory.TOP -> TrackList(
                                    tracks = topTracks,
                                    playingId = playback.mediaId,
                                    playlistStore = app.playlistStore,
                                    emptyText = "No habits formed. Concerning.",
                                    modifier = Modifier.weight(1f),
                                    onPlay = { list, index -> controller.playTracks(list, index) },
                                    onAdd = { track ->
                                        addTrackId = track.id
                                        addTrackTitle = track.title
                                    },
                                    onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                )

                                LibraryCategory.ARTISTS -> {
                                    val artists = remember(filtered) {
                                        filtered.map { it.artist.ifBlank { "Unknown" } }.distinct().sorted()
                                    }
                                    LazyColumn(
                                        Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(ApolloSpace.space8)
                                    ) {
                                        items(artists, key = { it }) { artist ->
                                            val artistTracks = filtered.filter {
                                                it.artist.ifBlank { "Unknown" } == artist
                                            }
                                            Text(
                                                "$artist · ${artistTracks.size}",
                                                color = p.soft,
                                                fontFamily = body,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .border(1.dp, p.primary.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                                                    .clickable {
                                                        controller.playTracks(artistTracks, 0)
                                                    }
                                                    .padding(12.dp)
                                            )
                                        }
                                    }
                                }

                                LibraryCategory.ALBUMS -> {
                                    val albums = remember(filtered) {
                                        filtered.map { it.album.ifBlank { "Unknown Album" } }.distinct().sorted()
                                    }
                                    LazyColumn(
                                        Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(ApolloSpace.space8)
                                    ) {
                                        items(albums, key = { it }) { album ->
                                            val albumTracks = filtered.filter {
                                                it.album.ifBlank { "Unknown Album" } == album
                                            }
                                            Text(
                                                "$album · ${albumTracks.size}",
                                                color = p.soft,
                                                fontFamily = body,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .border(1.dp, p.primary.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                                                    .clickable {
                                                        controller.playTracks(albumTracks, 0)
                                                    }
                                                    .padding(12.dp)
                                            )
                                        }
                                    }
                                }

                                LibraryCategory.PLAYLISTS -> {
                                    if (selectedPlaylistId == null) {
                                        PlaylistBrowser(
                                            playlists = playlists,
                                            modifier = Modifier.weight(1f),
                                            onOpen = { selectedPlaylistId = it },
                                            onCreate = {
                                                val created = app.playlistStore.create("Deck ${playlists.size}")
                                                selectedPlaylistId = created.id
                                            },
                                            onImportM3u = ::previewPlaylist,
                                    importBusy = importBusy,
                                            onDelete = { id -> app.playlistStore.delete(id) },
                                            kenney = kenney
                                        )
                                    } else {
                                        val pl = playlists.find { it.id == selectedPlaylistId }
                                        Column(Modifier.weight(1f)) {
                                            PlaylistDetailHeader(
                                                name = pl?.name ?: "Playlist",
                                                kenney = kenney,
                                                onBack = { selectedPlaylistId = null },
                                                onPlayAll = {
                                                    if (selectedPlaylistTracks.isNotEmpty()) {
                                                        controller.playTracks(selectedPlaylistTracks, 0)
                                                    }
                                                },
                                                onExport = {
                                                    val safe = (pl?.name ?: "playlist")
                                                        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                                    exportM3u.launch("$safe.m3u8")
                                                }
                                            )
                                            TrackList(
                                                tracks = selectedPlaylistTracks,
                                                playingId = playback.mediaId,
                                                playlistStore = app.playlistStore,
                                                emptyText = "Add songs from Library via the overflow menu.",
                                                modifier = Modifier.weight(1f),
                                                onPlay = { list, index -> controller.playTracks(list, index) },
                                                onAdd = { track ->
                                                    addTrackId = track.id
                                                    addTrackTitle = track.title
                                                },
                                                onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HomeDestination.PLAYLISTS -> {
                            if (selectedPlaylistId == null) {
                                PlaylistBrowser(
                                    playlists = playlists,
                                    modifier = Modifier.fillMaxSize(),
                                    onOpen = { selectedPlaylistId = it },
                                    onCreate = {
                                        val created = app.playlistStore.create("Deck ${playlists.size}")
                                        selectedPlaylistId = created.id
                                    },
                                    onImportM3u = ::previewPlaylist,
                                    importBusy = importBusy,
                                    onDelete = { id -> app.playlistStore.delete(id) },
                                    kenney = kenney
                                )
                            } else {
                                val pl = playlists.find { it.id == selectedPlaylistId }
                                Column(Modifier.fillMaxSize()) {
                                    PlaylistDetailHeader(
                                        name = pl?.name ?: "Playlist",
                                        kenney = kenney,
                                        onBack = { selectedPlaylistId = null },
                                        onPlayAll = {
                                            if (selectedPlaylistTracks.isNotEmpty()) {
                                                controller.playTracks(selectedPlaylistTracks, 0)
                                            }
                                        },
                                        onExport = {
                                            val safe = (pl?.name ?: "playlist")
                                                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                            exportM3u.launch("$safe.m3u8")
                                        }
                                    )
                                    TrackList(
                                        tracks = selectedPlaylistTracks,
                                        playingId = playback.mediaId,
                                        playlistStore = app.playlistStore,
                                        emptyText = "Add songs from Library via the overflow menu.",
                                        modifier = Modifier.weight(1f),
                                        onPlay = { list, index -> controller.playTracks(list, index) },
                                        onAdd = { track ->
                                            addTrackId = track.id
                                            addTrackTitle = track.title
                                        },
                                        onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                                    )
                                }
                            }
                        }

                        HomeDestination.CAR -> {
                            Text(
                                "CAR MODE",
                                color = p.primary,
                                fontFamily = hud,
                                fontSize = ApolloTypeScale.screenHeadingSp.sp,
                                letterSpacing = 2.sp
                            )
                            Spacer(Modifier.height(ApolloSpace.space8))
                            Text(
                                "Landscape deck for driving. Car Favorites stay locked and sync with Android Auto.",
                                color = p.dim,
                                fontFamily = body,
                                fontSize = ApolloTypeScale.bodySp.sp
                            )
                            Spacer(Modifier.height(ApolloSpace.space16))
                            Text(
                                "Open Car Mode",
                                color = p.voidBlack,
                                fontFamily = body,
                                fontSize = ApolloTypeScale.buttonSp.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(ApolloSpace.corner))
                                    .background(p.primary)
                                    .clickable(onClick = ::openCarMode)
                                    .padding(vertical = 14.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(ApolloSpace.space16))
                            Text(
                                "CAR FAVORITES // ${carTracks.size}",
                                color = p.secondary,
                                fontFamily = hud,
                                fontSize = ApolloTypeScale.sectionSp.sp
                            )
                            Spacer(Modifier.height(ApolloSpace.space8))
                            TrackList(
                                tracks = carTracks,
                                playingId = playback.mediaId,
                                playlistStore = app.playlistStore,
                                emptyText = "No Car Favorites yet. Save a track to add it here.",
                                modifier = Modifier.weight(1f),
                                onPlay = { list, index -> controller.playTracks(list, index) },
                                onAdd = { track ->
                                    addTrackId = track.id
                                    addTrackTitle = track.title
                                },
                                onToggleCar = { app.playlistStore.toggleCarFavorite(it.id) }
                            )
                        }

                        HomeDestination.SETTINGS -> {
                            LaunchedEffect(Unit) {
                                openSettings()
                                destination = HomeDestination.HOME
                            }
                        }
                    }
                }

                if (destination != HomeDestination.HOME) ApolloBottomNav(
                    current = when (destination) {
                        HomeDestination.SETTINGS -> HomeDestination.HOME
                        else -> destination
                    },
                    onSelect = { dest ->
                        when (dest) {
                            HomeDestination.SETTINGS -> openSettings()
                            HomeDestination.CAR -> {
                                // Keep in-app Car hub; long-press style: also available via open button
                                destination = HomeDestination.CAR
                            }
                            HomeDestination.PLAYLISTS -> {
                                destination = HomeDestination.PLAYLISTS
                                libraryCategory = LibraryCategory.PLAYLISTS
                                selectedPlaylistId = null
                            }
                            HomeDestination.LIBRARY -> {
                                destination = HomeDestination.LIBRARY
                                selectedPlaylistId = null
                            }
                            HomeDestination.HOME -> destination = HomeDestination.HOME
                        }
                    }
                )
            }

            val sheetTrackId = addTrackId
            if (sheetTrackId != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(p.voidBlack.copy(alpha = 0.55f))
                        .clickable { addTrackId = null },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(Modifier.clickable(enabled = false) {}) {
                        AddToPlaylistSheet(
                            trackId = sheetTrackId,
                            trackTitle = addTrackTitle,
                            playlists = playlists,
                            playlistStore = app.playlistStore,
                            interfaceStyle = interfaceStyle,
                            onDismiss = { addTrackId = null }
                        )
                    }
                }
            }

            m3uPreview?.let { preview ->
                M3uImportConfirmDialog(
                    preview = preview,
                    onDismiss = { m3uPreview = null },
                    onConfirm = {
                        scope.launch {
                            runCatching {
                                val pl = app.m3uPlaylistService.importConfirmed(preview)
                                app.libraryStore.setStatus(
                                    "Imported ${pl.name}: ${preview.resolved}/${preview.totalEntries} resolved"
                                )
                                selectedPlaylistId = pl.id
                            }.onFailure {
                                app.libraryStore.setStatus(
                                    "M3U import failed: ${it.message ?: "error"}"
                                )
                            }
                            m3uPreview = null
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PlaylistDetailHeader(
    name: String,
    kenney: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onExport: () -> Unit
) {
    val p = LocalHudPalette.current
    val body = LocalBodyFont.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "← $name",
            color = p.primary,
            fontFamily = body,
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onBack)
                .padding(vertical = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (kenney) {
                ApolloHudButton("EXPORT", onClick = onExport, height = 36.dp, fontSize = 11.sp)
                ApolloHudButton("PLAY ALL", onClick = onPlayAll, height = 36.dp, fontSize = 11.sp)
            } else {
                Text(
                    "EXPORT",
                    color = p.soft,
                    fontFamily = body,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, p.accent.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                        .clickable(onClick = onExport)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    fontSize = 11.sp
                )
                Text(
                    "PLAY ALL",
                    color = p.voidBlack,
                    fontFamily = body,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(p.accent)
                        .clickable(onClick = onPlayAll)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun CompactChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalHudPalette.current
    val body = LocalBodyFont.current
    Text(
        label,
        color = if (selected) p.soft else p.dim,
        fontFamily = body,
        fontSize = ApolloTypeScale.metaSp.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(ApolloSpace.cornerTight))
            .border(
                1.dp,
                if (selected) p.accent else p.primary.copy(alpha = 0.3f),
                RoundedCornerShape(ApolloSpace.cornerTight)
            )
            .background(if (selected) p.accent.copy(alpha = 0.14f) else p.panel.copy(alpha = 0.7f))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    )
}

@Composable
private fun TrackList(
    tracks: List<Track>,
    playingId: String,
    playlistStore: PlaylistStore,
    emptyText: String = "No tracks yet.",
    modifier: Modifier = Modifier,
    onPlay: (List<Track>, Int) -> Unit,
    onAdd: (Track) -> Unit,
    onToggleCar: (Track) -> Unit
) {
    val p = LocalHudPalette.current
    val body = LocalBodyFont.current
    if (tracks.isEmpty()) {
        Box(
            modifier
                .fillMaxWidth()
                .padding(ApolloSpace.space16),
            contentAlignment = Alignment.TopStart
        ) {
            Column {
                Text(emptyText, color = p.dim, fontFamily = body, fontSize = ApolloTypeScale.bodySp.sp)
            }
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(bottom = ApolloSpace.space16),
            verticalArrangement = Arrangement.spacedBy(ApolloSpace.space8),
            modifier = modifier.fillMaxSize()
        ) {
            itemsIndexed(tracks, key = { index, t -> "$index:${t.id}" }) { index, track ->
                TrackRow(
                    track = track,
                    playing = track.id == playingId,
                    inCar = playlistStore.isInCarFavorites(track.id),
                    onPlay = { onPlay(tracks, index) },
                    onAdd = { onAdd(track) },
                    onToggleCar = { onToggleCar(track) }
                )
            }
        }
    }
}

@Composable
private fun TrackRow(
    track: Track,
    playing: Boolean,
    inCar: Boolean,
    onPlay: () -> Unit,
    onAdd: () -> Unit,
    onToggleCar: () -> Unit
) {
    val p = LocalHudPalette.current
    val body = LocalBodyFont.current
    val interfaceStyle by ApolloApp.instance.themeStore.interfaceStyle.collectAsState()
    val kenney = useKenneyChrome(interfaceStyle)
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (kenney) 2.dp else ApolloSpace.cornerTight)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(ApolloSpace.rowHeight)
            .clip(shape)
            .border(
                1.dp,
                if (playing) p.accent.copy(alpha = 0.85f)
                else p.primary.copy(alpha = if (kenney) 0.4f else 0.22f),
                shape
            )
            .background(
                if (playing) p.accent.copy(alpha = if (kenney) 0.12f else 0.08f)
                else p.panel.copy(alpha = if (kenney) 0.82f else 0.65f)
            )
            .clickable(enabled = track.available, onClick = onPlay)
            .padding(horizontal = ApolloSpace.space8),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkThumb(artworkUri = track.artworkUri, size = ApolloSpace.thumbArt)
        Spacer(Modifier.width(ApolloSpace.space12))
        Column(Modifier.weight(1f)) {
            Text(
                track.displayTitle(),
                color = if (playing) p.accent else p.soft,
                fontFamily = body,
                fontSize = ApolloTypeScale.bodySp.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (track.available) track.displayArtist() else "Storage offline",
                color = p.dim,
                fontFamily = body,
                fontSize = ApolloTypeScale.metaSp.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val secondary = track.displaySecondary()
            if (secondary != null) {
                Text(
                    secondary,
                    color = p.dim.copy(alpha = 0.8f),
                    fontFamily = body,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (inCar) {
            Icon(
                Icons.Default.DirectionsCar,
                contentDescription = "In Car Favorites",
                tint = p.secondary,
                modifier = Modifier.size(16.dp)
            )
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(ApolloSpace.touchMin)) {
                Icon(Icons.Default.MoreVert, "Track actions", tint = p.primary)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Add to playlist") },
                    onClick = { menu = false; onAdd() },
                    leadingIcon = { Icon(Icons.Default.PlaylistAdd, null) }
                )
                DropdownMenuItem(
                    text = { Text(if (inCar) "Remove Car Favorite" else "Save to Car Favorites") },
                    onClick = { menu = false; onToggleCar() },
                    leadingIcon = { Icon(Icons.Default.DirectionsCar, null) }
                )
            }
        }
    }
}

@Composable
private fun PlaylistBrowser(
    playlists: List<Playlist>,
    onOpen: (String) -> Unit,
    onCreate: () -> Unit,
    onImportM3u: (Uri) -> Unit,
    importBusy: Boolean,
    onDelete: (String) -> Unit,
    kenney: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = LocalHudPalette.current
    val body = LocalBodyFont.current
    val hud = LocalHudFont.current
    val context = LocalContext.current
    val importM3u = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        onImportM3u(uri)
    }
    fun launchImport() {
        if (importBusy) return
        launchLibraryFolderPicker({ importM3u.launch(arrayOf("*/*")) }) {
            Toast.makeText(
                context,
                "This radio could not open Android’s file picker. Playback and your library are unchanged.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "PLAYLIST ARCHIVE // ${playlists.size}",
                color = p.primary,
                fontFamily = hud,
                letterSpacing = 1.sp,
                fontSize = ApolloTypeScale.sectionSp.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (kenney) {
                    ApolloHudButton("IMPORT", onClick = { launchImport() }, height = 36.dp, fontSize = 11.sp)
                    ApolloHudButton("+ NEW", onClick = onCreate, height = 36.dp, fontSize = 11.sp)
                } else {
                    Text(
                        "IMPORT M3U",
                        color = p.soft,
                        fontFamily = body,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .border(1.dp, p.accent.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .clickable { launchImport() }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        fontSize = 11.sp
                    )
                    Text(
                        "+ NEW",
                        color = p.voidBlack,
                        fontFamily = body,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(p.primary)
                            .clickable(onClick = onCreate)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        fontSize = 12.sp
                    )
                }
            }
        }
        Spacer(Modifier.height(ApolloSpace.space8))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(ApolloSpace.space8)) {
            items(playlists, key = { it.id }) { pl ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(if (kenney) 2.dp else ApolloSpace.cornerTight))
                        .border(
                            1.dp,
                            if (pl.id == PlaylistStore.CAR_FAVORITES_ID) p.secondary.copy(alpha = 0.7f)
                            else p.primary.copy(alpha = if (kenney) 0.45f else 0.3f),
                            RoundedCornerShape(if (kenney) 2.dp else ApolloSpace.cornerTight)
                        )
                        .background(p.panel.copy(alpha = if (kenney) 0.85f else 0.7f))
                        .clickable { onOpen(pl.id) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(pl.name, color = p.soft, fontFamily = body, fontSize = ApolloTypeScale.bodySp.sp)
                        val originTag = when (pl.origin) {
                            com.apolloauto.player.data.PlaylistOrigin.IMPORTED_M3U -> " · M3U"
                            com.apolloauto.player.data.PlaylistOrigin.SMART -> " · SMART"
                            else -> ""
                        }
                        val unresolved = if (pl.unresolvedCount > 0) " · ${pl.unresolvedCount} missing" else ""
                        Text(
                            "${pl.trackIds.size} tracks$originTag$unresolved",
                            color = p.dim,
                            fontFamily = body,
                            fontSize = ApolloTypeScale.metaSp.sp
                        )
                    }
                    if (!pl.locked) {
                        IconButton(onClick = { onDelete(pl.id) }) {
                            Icon(Icons.Default.Delete, "Delete playlist", tint = p.danger)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit) {
    val p = LocalHudPalette.current
    val body = LocalBodyFont.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        cursorBrush = SolidColor(p.primary),
        textStyle = androidx.compose.ui.text.TextStyle(
            color = p.soft,
            fontSize = 15.sp,
            fontFamily = body
        ),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, p.primary.copy(alpha = 0.4f), RoundedCornerShape(ApolloSpace.cornerTight))
            .background(p.panel.copy(alpha = 0.85f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) {
                Text(
                    "Search songs, artists, albums, folders…",
                    color = p.dim,
                    fontFamily = body,
                    fontSize = 14.sp
                )
            }
            inner()
        }
    )
}

private fun filterList(list: List<Track>, query: String): List<Track> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return list
    return list.filter {
        it.title.lowercase().contains(q) ||
            it.artist.lowercase().contains(q) ||
            it.album.lowercase().contains(q) ||
            it.folder.lowercase().contains(q)
    }
}

private fun progressOf(position: Long, duration: Long): Float {
    if (duration <= 0L) return 0f
    return (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
}

private fun fmtMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val total = ms / 1000
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}
