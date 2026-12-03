package com.apolloauto.player.ui.home

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apolloauto.player.theme.LocalBodyFont
import com.apolloauto.player.theme.LocalHudPalette
import com.apolloauto.player.ui.components.ArtworkThumb
import com.apolloauto.player.ui.hud.ApolloHudButton

/** Playback first. Source management belongs in Library Settings, not beside transport. */
@Composable
fun RadioHome(
    title: String,
    artist: String,
    artwork: Uri?,
    status: String,
    playing: Boolean,
    progress: Float,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onLibrary: () -> Unit,
    onPlaylists: () -> Unit,
    onCarMode: () -> Unit
) {
    val palette = LocalHudPalette.current
    val body = LocalBodyFont.current
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ApolloHudButton("Previous", onPrevious, Modifier.weight(1f), height = 64.dp, fontSize = 15.sp)
            ApolloHudButton(if (playing) "Pause" else "Play", onPlayPause, Modifier.weight(1.25f), height = 64.dp, fontSize = 18.sp)
            ApolloHudButton("Next", onNext, Modifier.weight(1f), height = 64.dp, fontSize = 15.sp)
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ArtworkThumb(artworkUri = artwork, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(title.ifBlank { "Nothing playing" }, color = palette.soft, fontFamily = body,
                    fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (artist.isNotBlank()) Text(artist, color = palette.dim, fontFamily = body,
                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = palette.secondary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ApolloHudButton("Library", onLibrary, Modifier.weight(1f), height = 54.dp)
            ApolloHudButton("Playlists", onPlaylists, Modifier.weight(1f), height = 54.dp)
            ApolloHudButton("Car mode", onCarMode, Modifier.weight(1f), height = 54.dp)
        }
        Text(status, color = palette.dim, fontFamily = body, fontSize = 12.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
    }
}
