package haze.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.LocalApp
import haze.ui.LocalPlatform
import haze.ui.Route
import haze.ui.SettingsSection
import haze.ui.Tab
import haze.ui.TrackMenu
import haze.ui.UiState
import haze.ui.components.BottomSheet
import haze.ui.components.Cover
import haze.ui.components.HText
import haze.ui.components.Hairline
import haze.ui.components.MenuRow
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.player.shareLink
import haze.ui.theme.Haze

/** What you can do with a song: long-press it, or its ⋯ button. */
@Composable
fun TrackMenuSheet(ui: UiState) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val liked by app.likedIds.collectAsState()
    val c = Haze.colors
    // Keeps the last song while the sheet slides away.
    var shown by remember { mutableStateOf<TrackMenu?>(null) }
    ui.menu?.let { shown = it }
    BottomSheet(visible = ui.menu != null, onDismiss = { ui.menu = null }) {
        val m = shown ?: return@BottomSheet
        val t = m.track
        fun close(message: String? = null) {
            ui.menu = null
            message?.let(app.player::say)
        }
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(t.imageUrl, Modifier.size(56.dp), RoundedCornerShape(Haze.shapes.small), hint = 56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                HText(t.name, Haze.type.subtitle.copy(fontSize = 16.5.sp), maxLines = 1)
                Spacer(Modifier.height(2.dp))
                HText(t.artistLine, Haze.type.bodySmall, color = c.muted, maxLines = 1)
            }
        }
        Hairline()
        Spacer(Modifier.height(6.dp))
        val isLiked = t.id in liked
        MenuRow(
            if (isLiked) Solid.Heart else Lucide.Heart, if (isLiked) "Remove from Liked Songs" else "Add to Liked Songs",
            { app.toggleLike(t); close() }, tint = if (isLiked) c.accent else c.text,
        )
        MenuRow(Lucide.ListStart, "Play next", { app.player.playNext(t); close("Playing next") })
        MenuRow(Lucide.ListEnd, "Add to queue", { app.player.addToQueue(t); close("Added to queue") })
        m.queueIndex?.let { i -> MenuRow(Lucide.Minus, "Remove from queue", { app.player.removeFromQueue(i); close() }) }
        t.albumId?.let { id -> MenuRow(Lucide.Disc3, "Go to album", { close(); ui.open(Route.AlbumPage(id)) }, detail = t.album.takeIf { it.isNotEmpty() }) }
        t.artistIds.firstOrNull()?.let { id -> MenuRow(Lucide.User, "Go to artist", { close(); ui.open(Route.ArtistPage(id)) }, detail = t.artists.firstOrNull()) }
        MenuRow(Lucide.Sparkles, "More like this", {
            close()
            if (app.djReady) {
                app.dj.start("Songs like ${t.name} by ${t.artistLine}")
                ui.select(Tab.Dj)
            } else ui.open(Route.SettingsPage(SettingsSection.Dj))
        }, detail = "Ask the DJ")
        MenuRow(Lucide.Share2, "Share", { close(); platform.share(shareLink(t)) })
    }
}
