package haze.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import haze.model.Album
import haze.model.Artist
import haze.model.Playlist
import haze.model.Source
import haze.model.Track
import haze.ui.icons.Lucide

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Lucide.House),
    Search("Search", Lucide.Search),
    Library("Library", Lucide.Library),
    Dj("DJ", Lucide.Sparkles),
}

/** The sections of Settings, each its own page. */
enum class SettingsSection(val label: String, val blurb: String, val icon: ImageVector) {
    Appearance("Appearance", "Theme, accent colour, glass and corners", Lucide.Palette),
    Player("Now Playing", "Cover shape, visualizer, buttons and seek bar", Lucide.Disc3),
    Lyrics("Lyrics", "Where lyrics come from and how they look", Lucide.MicVocal),
    Playback("Playback", "Sound quality, gapless and autoplay", Lucide.Headphones),
    Dj("DJ", "The AI that picks songs and talks between them", Lucide.Sparkles),
    Library("Library and Home", "What your library and home page show", Lucide.LayoutGrid),
    Account("Account", "Your Spotify account", Lucide.CircleUser),
    About("About", "Version, guide and credits", Lucide.Info),
}

/** A page inside a tab. [key] identifies it for remembering its scroll position. */
@Immutable
sealed interface Route {
    val key: String

    data object Home : Route { override val key get() = "home" }
    data object Search : Route { override val key get() = "search" }
    data object Library : Route { override val key get() = "library" }
    data object Dj : Route { override val key get() = "dj" }

    data class PlaylistPage(val playlist: Playlist) : Route {
        override val key get() = "playlist:${playlist.id}"
    }

    data object LikedPage : Route { override val key get() = "liked" }

    data class AlbumPage(val id: String, val album: Album? = null) : Route {
        override val key get() = "album:$id"
    }

    data class ArtistPage(val id: String, val artist: Artist? = null) : Route {
        override val key get() = "artist:$id"
    }

    data class SettingsPage(val section: SettingsSection? = null) : Route {
        override val key get() = "settings:${section?.name ?: ""}"
    }
}

fun Tab.root(): Route = when (this) {
    Tab.Home -> Route.Home
    Tab.Search -> Route.Search
    Tab.Library -> Route.Library
    Tab.Dj -> Route.Dj
}

/** What Now Playing shows: the player, the lyrics or what's up next. */
enum class PlayerPage { Main, Lyrics, Queue }

/** The song menu (long-press a song, or the ⋯ button). */
@Immutable
data class TrackMenu(val track: Track, val source: Source? = null, val queueIndex: Int? = null)

/** Where you are in the app: the tab, each tab's pages, and what's open on top. */
@Stable
class UiState(startTab: Tab = Tab.Home) {
    var tab by mutableStateOf(startTab)
        private set
    private val stacks = mutableStateMapOf<Tab, List<Route>>()

    /** Whether the last move went deeper (pages slide in from the right) or back. */
    var forward by mutableStateOf(true)
        private set

    var playerOpen by mutableStateOf(false)
    var playerPage by mutableStateOf(PlayerPage.Main)
    var menu by mutableStateOf<TrackMenu?>(null)

    /** Which step of the first-run setup is showing. */
    var setupStep by mutableIntStateOf(0)

    /** Whether the sign-in page shows how to make your own Spotify app. */
    var spotifyAppPage by mutableStateOf(false)

    /** What's typed on the Search page; kept while you look at other tabs. */
    var searchQuery by mutableStateOf("")

    /** Bumped when you tap the tab you're already on, so its page scrolls back to the top. */
    var scrollToTop by mutableIntStateOf(0)
        private set

    var toast by mutableStateOf<String?>(null)
    var toastId by mutableIntStateOf(0)
        private set

    fun stack(tab: Tab): List<Route> = stacks[tab] ?: listOf(tab.root())

    val route: Route get() = stack(tab).last()

    fun open(route: Route) {
        menu = null
        playerOpen = false
        forward = true
        if (stack(tab).last() != route) stacks[tab] = stack(tab) + route
    }

    fun select(target: Tab) {
        if (target == tab) {
            if (stack(target).size > 1) {
                forward = false
                stacks[target] = listOf(target.root())
            } else scrollToTop++
        } else {
            forward = true
            tab = target
        }
    }

    fun openPlayer(page: PlayerPage = PlayerPage.Main) {
        playerPage = page
        playerOpen = true
    }

    /** The back gesture: closes what's on top, else goes up a page. False when there's nowhere to go. */
    fun back(): Boolean {
        when {
            menu != null -> menu = null
            playerOpen && playerPage != PlayerPage.Main -> playerPage = PlayerPage.Main
            playerOpen -> playerOpen = false
            stack(tab).size > 1 -> {
                forward = false
                stacks[tab] = stack(tab).dropLast(1)
            }
            tab != Tab.Home -> {
                forward = false
                tab = Tab.Home
            }
            else -> return false
        }
        return true
    }

    val canGoBack: Boolean get() = menu != null || playerOpen || stack(tab).size > 1 || tab != Tab.Home

    fun say(message: String) {
        toast = message
        toastId++
    }
}
