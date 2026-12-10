package st.monochrome.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import st.monochrome.app.AppContainer
import st.monochrome.app.data.Track
import st.monochrome.app.playback.PlayerConnection
import st.monochrome.app.ui.account.AccountScreen
import st.monochrome.app.ui.account.LoginScreen
import st.monochrome.app.ui.album.AlbumScreen
import st.monochrome.app.ui.artist.ArtistScreen
import st.monochrome.app.ui.components.TrackMenuSheet
import st.monochrome.app.ui.home.HomeScreen
import st.monochrome.app.ui.library.CollectionScreen
import st.monochrome.app.ui.library.LibraryScreen
import st.monochrome.app.ui.player.FullPlayer
import st.monochrome.app.ui.player.MiniPlayer
import st.monochrome.app.ui.playlist.AddToPlaylistSheet
import st.monochrome.app.ui.playlist.PlaylistScreen
import st.monochrome.app.ui.search.SearchScreen
import st.monochrome.app.ui.settings.SettingsScreen
import st.monochrome.app.ui.theme.LocalAccent
import st.monochrome.app.ui.theme.Mono
import st.monochrome.app.ui.theme.rememberAccent
import st.monochrome.core.AuthEvent

private enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home("Home", Icons.Outlined.Home, Icons.Rounded.Home),
    Search("Search", Icons.Rounded.Search, Icons.Rounded.Search),
    Library("Library", Icons.Outlined.LibraryMusic, Icons.Rounded.LibraryMusic),
}

@Composable
fun MonoRoot(container: AppContainer, player: PlayerConnection, openPlayer: MutableStateFlow<Boolean>) {
    val nav = rememberNavController()
    val playerState by player.state.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var addTracks by remember { mutableStateOf<List<Track>?>(null) }
    var toast by remember { mutableStateOf<Pair<String, Long>?>(null) }
    val accent by rememberAccent(playerState.current?.artwork)
    val requestedOpen by openPlayer.collectAsStateWithLifecycle()

    LaunchedEffect(requestedOpen) {
        if (requestedOpen) {
            if (playerState.active) expanded = true
            openPlayer.value = false
        }
    }
    LaunchedEffect(playerState.active) { if (!playerState.active) expanded = false }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1800)
            toast = null
        }
    }

    fun selectTab(t: Tab) {
        if (t == tab) {
            nav.popBackStack(nav.graph.findStartDestination().id, inclusive = false)
            if (t != Tab.Home) nav.navigate(if (t == Tab.Search) SearchRoute() else LibraryRoute) { launchSingleTop = true }
            return
        }
        tab = t
        val route: Any = when (t) {
            Tab.Home -> HomeRoute
            Tab.Search -> SearchRoute()
            Tab.Library -> LibraryRoute
        }
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val context = LocalContext.current
    var askedNotify by rememberSaveable { mutableStateOf(false) }
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    val actions = remember(container, player, nav) {
        MonoActions(
            container = container,
            player = player,
            openAlbum = { expanded = false; nav.navigate(AlbumRoute(it)) },
            openArtist = { expanded = false; nav.navigate(ArtistRoute(it)) },
            openCollection = { nav.navigate(CollectionRoute(it)) },
            openSearch = { q -> if (q == null) selectTab(Tab.Search) else nav.navigate(SearchRoute(q)) },
            openSettings = { nav.navigate(SettingsRoute) { launchSingleTop = true } },
            back = { nav.popBackStack() },
            showTrackMenu = { menuTrack = it },
            toast = { toast = it to System.nanoTime() },
            openPlaylist = { expanded = false; nav.navigate(PlaylistRoute(it)) },
            openLogin = { nav.navigate(LoginRoute) { launchSingleTop = true } },
            openAccount = { nav.navigate(AccountRoute) { launchSingleTop = true } },
            addToPlaylist = { addTracks = it },
            download = { tracks ->
                if (Build.VERSION.SDK_INT >= 33 && !askedNotify &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    askedNotify = true
                    notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                container.downloads.download(tracks)
                toast = (if (tracks.size == 1) "Downloading" else "Downloading ${tracks.size} songs") to System.nanoTime()
            },
        )
    }

    val linkedPlaylist by container.openPlaylist.collectAsStateWithLifecycle()
    LaunchedEffect(linkedPlaylist) {
        linkedPlaylist?.let {
            actions.openPlaylist(it)
            container.openPlaylist.value = null
        }
    }
    LaunchedEffect(container.account) {
        container.account.messages.collect { actions.toast(it) }
    }
    LaunchedEffect(container.account) {
        container.account.events.collect { e ->
            val here = nav.currentDestination
            when (e) {
                is AuthEvent.SignedIn -> if (!e.restored && here?.hasRoute<LoginRoute>() == true) {
                    actions.toast("Signed in")
                    nav.popBackStack()
                }
                is AuthEvent.SignedOut -> {
                    if (e.expired) actions.toast("Session expired. Please sign in again")
                    if (here?.hasRoute<AccountRoute>() == true) nav.popBackStack()
                }
                is AuthEvent.ProfileUpdated -> {}
            }
        }
    }

    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPad = navInset + 64.dp + if (playerState.active) 76.dp else 24.dp
    val contentPadding = PaddingValues(bottom = bottomPad)

    CompositionLocalProvider(LocalMono provides actions, LocalAccent provides accent) {
        Box(Modifier.fillMaxSize().background(Mono.Black)) {
            NavHost(
                nav,
                startDestination = HomeRoute,
                enterTransition = { fadeIn(tween(220)) },
                exitTransition = { fadeOut(tween(180)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(180)) },
            ) {
                composable<HomeRoute> { HomeScreen(contentPadding) }
                composable<SearchRoute> { SearchScreen(it.toRoute<SearchRoute>().query, contentPadding) }
                composable<LibraryRoute> { LibraryScreen(contentPadding) }
                composable<AlbumRoute> { AlbumScreen(it.toRoute<AlbumRoute>().id, contentPadding) }
                composable<ArtistRoute> { ArtistScreen(it.toRoute<ArtistRoute>().id, contentPadding) }
                composable<CollectionRoute> { CollectionScreen(it.toRoute<CollectionRoute>().kind, contentPadding) }
                composable<SettingsRoute> { SettingsScreen(contentPadding) }
                composable<LoginRoute> { LoginScreen(contentPadding) }
                composable<AccountRoute> { AccountScreen(contentPadding) }
                composable<PlaylistRoute> { PlaylistScreen(it.toRoute<PlaylistRoute>().id, contentPadding) }
            }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                toast?.let { (msg, _) ->
                    Text(
                        msg,
                        style = MaterialTheme.typography.labelLarge,
                        color = Mono.Black,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(10.dp)).background(Mono.Text).padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                Column(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.fillMaxWidth().background(
                            Brush.verticalGradient(listOf(Color.Transparent, Mono.Black.copy(alpha = 0.85f))),
                        ),
                    ) {
                        if (playerState.active) MiniPlayer(onExpand = { expanded = true }, modifier = Modifier.padding(top = 8.dp))
                        else Spacer(Modifier.fillMaxWidth().height(24.dp))
                    }
                    Box(Modifier.fillMaxWidth().background(Mono.Black).navigationBarsPadding()) {
                        BottomBar(tab, ::selectTab)
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded && playerState.active,
                enter = slideInVertically(tween(320)) { it } + fadeIn(tween(200)),
                exit = slideOutVertically(tween(280)) { it } + fadeOut(tween(280)),
            ) {
                FullPlayer(onCollapse = { expanded = false })
            }

            ChallengeHost(
                container.session,
                onRetried = { player.toggle() },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(bottom = if (expanded) navInset + 140.dp else bottomPad + 8.dp),
            )

            menuTrack?.let { TrackMenuSheet(it) { menuTrack = null } }
            addTracks?.let { AddToPlaylistSheet(it) { addTracks = null } }
        }
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Tab.entries.forEach { t ->
            val selected = t == current
            Column(
                Modifier.weight(1f).fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onSelect(t) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Icon(
                    if (selected) t.selectedIcon else t.icon,
                    t.label,
                    tint = if (selected) Mono.Text else Mono.Muted,
                    modifier = Modifier.size(26.dp),
                )
                Text(
                    t.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) Mono.Text else Mono.Muted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}
