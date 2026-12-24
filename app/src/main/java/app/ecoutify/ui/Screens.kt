package app.ecoutify.ui

import app.ecoutify.suite.AboutSettings
import app.ecoutify.suite.ConfirmDialog
import app.ecoutify.suite.SuiteBanner
import app.ecoutify.suite.SuiteTopBar
import app.ecoutify.suite.SectionTitle
import app.ecoutify.suite.SettingsCard
import app.ecoutify.suite.SettingsHint
import app.ecoutify.suite.SyncSettings
import app.ecoutify.suite.Tone
import app.ecoutify.suite.UpdateBanner
import app.ecoutify.suite.UpdateSettings
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings as SettingsIcon
import androidx.compose.material.icons.filled.Sync
import androidx.compose.foundation.verticalScroll
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ecoutify.data.Playlist
import app.ecoutify.data.Track
import app.ecoutify.data.formatDuration
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Pour toi", Icons.Default.AutoAwesome),
    Search("Recherche", Icons.Default.Search),
    Library("Bibliothèque", Icons.Default.LibraryMusic),
}

private fun formatTime(ms: Long): String = formatDuration(ms / 1000)

/** The window is too short for stacked bars (a phone or a folded phone held sideways): screens drop their big title. */
internal val LocalShortWindow = compositionLocalOf { false }
private val SHORT_WINDOW = 500.dp

/** Lists get a second column once the window fits two rows of this width (unfolded screens). */
internal val LIST_COLUMN = 340.dp

private val barInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

@Composable
fun EcoutifyScreen(vm: MainViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var openList by rememberSaveable { mutableStateOf<String?>(null) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            vm.message = null
        }
    }
    LaunchedEffect(vm.shareRequest) {
        if (vm.shareRequest > 0) {
            tab = if (vm.importDialog != null) Tab.Library else Tab.Search
            showPlayer = false
        }
    }
    BackHandler(enabled = showPlayer) { showPlayer = false }
    BackHandler(enabled = showSettings && !showPlayer) { showSettings = false }
    BackHandler(enabled = !showPlayer && tab == Tab.Library && openList != null) { openList = null }
    BackHandler(enabled = !showPlayer && !showSettings && tab == Tab.Search && vm.searchMode == MainViewModel.SearchMode.CHANNELS && vm.openChannel != null) {
        vm.closeChannel()
    }
    fun select(target: Tab) {
        if (tab == target && target == Tab.Library) openList = null
        tab = target
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // The layout follows the real window, never the device: folded, unfolded, sideways, split screen.
        val short = maxHeight < SHORT_WINDOW && maxWidth > maxHeight
        CompositionLocalProvider(LocalShortWindow provides short) {
            Row(Modifier.fillMaxSize()) {
                if (short) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        windowInsets = barInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
                    ) {
                        Spacer(Modifier.weight(1f))
                        Tab.entries.forEach {
                            NavigationRailItem(
                                selected = tab == it, onClick = { select(it) },
                                icon = { Icon(it.icon, it.label) }, label = { Text(it.label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    containerColor = Color.Transparent,
                    contentWindowInsets = if (short) barInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.End) else barInsets,
                    snackbarHost = { SnackbarHost(snackbar) },
                    bottomBar = {
                        if (short) {
                            MiniPlayer(vm, barInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.End), onOpen = { showPlayer = true })
                        } else Column {
                            MiniPlayer(vm, onOpen = { showPlayer = true })
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                                Tab.entries.forEach {
                                    NavigationBarItem(
                                        selected = tab == it, onClick = { select(it) },
                                        icon = { Icon(it.icon, it.label) }, label = { Text(it.label) },
                                    )
                                }
                            }
                        }
                    },
                ) { padding ->
                    Column(Modifier.padding(padding).fillMaxSize()) {
                        if (!vm.storageOk) StorageBanner()
                        if (!vm.online) SuiteBanner("Seuls les titres téléchargés sont lisibles.", title = "Hors ligne", icon = Icons.Default.WifiOff)
                        if (vm.syncing) SuiteBanner("Playlists en lecture seule le temps de la synchro.", title = "Synchronisation", icon = Icons.Default.Sync, progress = -1f)
                        UpdateBanner(vm.updates)
                        when (tab) {
                            Tab.Home -> HomeScreen(vm)
                            Tab.Search -> SearchScreen(vm)
                            Tab.Library -> LibraryScreen(vm, openList, onSettings = { showSettings = true }) { openList = it }
                        }
                    }
                }
            }
        }
        vm.importDialog?.let { initial ->
            ImportDialog(vm, initial) { vm.importDialog = null }
        }
        if (showSettings) SettingsScreen(vm, onBack = { showSettings = false })
        if (showPlayer) PlayerScreen(vm, onClose = { showPlayer = false })
    }
}

@Composable
private fun StorageBanner() {
    val context = LocalContext.current
    SuiteBanner(
        "Autorise l'accès aux fichiers pour garder tes musiques dans le dossier Ecoutify, même après désinstallation.",
        tone = Tone.Accent, icon = Icons.Default.Folder,
    ) {
        TextButton(onClick = {
            if (Build.VERSION.SDK_INT >= 30) {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                runCatching { context.startActivity(intent) }.onFailure {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            } else {
                (context as? Activity)?.requestPermissions(
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 2,
                )
            }
        }) { Text("Autoriser") }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
private fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit) {
    Scaffold(topBar = { SuiteTopBar("Paramètres", onBack = onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SyncSettings(vm.syncFolder)
            if (vm.legacyFound) {
                SectionTitle("Bibliothèque")
                SettingsCard {
                    Text("Ancien dossier trouvé", fontWeight = FontWeight.SemiBold)
                    SettingsHint(vm.legacyPath)
                    SettingsHint(
                        "Ecoutify range désormais sa bibliothèque dans Documents/Ecoutify, comme les autres applications. " +
                            "Déplace-y la musique, les pochettes et les playlists de l'ancien dossier (rien n'est écrasé). " +
                            "Pense ensuite à pointer la synchro Synchrotron sur le nouveau dossier.",
                    )
                    Button(onClick = vm::importLegacy) { Text("Déplacer dans Documents/Ecoutify") }
                }
            }
            UpdateSettings(vm.updates)
            AboutSettings(
                "Ecoutify",
                "La musique de YouTube, téléchargée pour l'écoute hors ligne, sans compte ni publicité.",
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
internal fun ScreenTitle(title: String, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val short = LocalShortWindow.current
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = if (short) 4.dp else 20.dp, bottom = if (short) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        actions()
    }
}

// ---------------------------------------------------------------- For you

@Composable
private fun HomeScreen(vm: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        ScreenTitle(
            "Pour toi",
            if (vm.downloaded.isEmpty()) "Télécharge des titres pour affiner les suggestions" else "D'après tes titres téléchargés et tes playlists",
        ) {
            IconButton(onClick = vm::refreshRecommendations, enabled = vm.online) {
                Icon(Icons.Default.Refresh, "Actualiser")
            }
        }
        if (vm.loadingRecs) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (vm.recommendations.isEmpty() && !vm.loadingRecs) {
            EmptyHint(if (vm.online) "Aucune suggestion pour l'instant." else "Les suggestions reviendront avec la connexion.")
        }
        TrackList(vm, vm.recommendations)
    }
}

// ---------------------------------------------------------------- Library

@Composable
private fun LibraryScreen(vm: MainViewModel, openList: String?, onSettings: () -> Unit, setOpen: (String?) -> Unit) {
    val playlist = vm.playlists.firstOrNull { it.id == openList }
    when {
        playlist != null -> ListDetail(vm, playlist.name, playlist.tracks, playlist, setOpen)
        else -> LibraryHome(vm, onSettings, setOpen)
    }
}

@Composable
private fun LibraryHome(vm: MainViewModel, onSettings: () -> Unit, setOpen: (String?) -> Unit) {
    var creating by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Playlist?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Bibliothèque") {
            IconButton(onClick = { vm.importDialog = "" }) { Icon(Icons.Default.Link, "Importer une playlist YouTube") }
            IconButton(onClick = { creating = true }) { Icon(Icons.Default.Add, "Nouvelle playlist") }
            IconButton(onClick = onSettings) { Icon(Icons.Default.SettingsIcon, "Paramètres") }
        }
        if (vm.importing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            EmptyHint("Import de la playlist en cours…")
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(vm.playlists, key = { it.id }) { p ->
                LibraryRow(
                    icon = Icons.Default.LibraryMusic, tint = MaterialTheme.colorScheme.primary,
                    title = p.name,
                    subtitle = "${p.tracks.count(vm::isDownloaded)}/${p.tracks.size} hors ligne",
                    onClick = { setOpen(p.id) },
                    onLongClick = { toDelete = p },
                )
            }
            if (vm.playlists.isEmpty()) {
                item { EmptyHint("Crée une playlist avec +, ajoute-y des titres (menu ⋮), puis télécharge-les.") }
            }
        }
    }
    if (creating) NameDialog("Nouvelle playlist", onDismiss = { creating = false }) { vm.createPlaylist(it) }
    toDelete?.let { p ->
        ConfirmDialog(
            "Supprimer « ${p.name} » ?", "Les titres téléchargés restent sur le téléphone.", "Supprimer",
            onConfirm = { vm.deletePlaylist(p) }, onDismiss = { toDelete = null }, destructive = true,
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LibraryRow(
    icon: ImageVector, tint: Color, title: String, subtitle: String,
    onClick: () -> Unit, onLongClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = tint) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ListDetail(vm: MainViewModel, title: String, tracks: List<Track>, playlist: Playlist, setOpen: (String?) -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { setOpen(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${tracks.count(vm::isDownloaded)}/${tracks.size} hors ligne",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { renaming = true }) { Icon(Icons.Default.Edit, "Renommer la playlist") }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Playback is always shuffled: start from a random track of the playlist.
            Button(onClick = { vm.playShuffled(tracks) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Lecture")
            }
            IconButton(onClick = { vm.downloadAll(tracks) }, enabled = tracks.any { !vm.isDownloaded(it) }) {
                Icon(Icons.Default.Download, "Tout télécharger")
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Garder hors ligne", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Télécharge tous les titres automatiquement, en Wi-Fi",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = playlist.keepOffline, onCheckedChange = { vm.setKeepOffline(playlist, it) })
        }
        if (tracks.isEmpty()) EmptyHint("Playlist vide. Ajoute des titres depuis le menu ⋮ d'un titre.")
        TrackList(vm, tracks, playlist = playlist)
    }
    if (renaming) NameDialog("Renommer la playlist", onDismiss = { renaming = false }, initial = playlist.name, confirmLabel = "Renommer") {
        vm.renamePlaylist(playlist, it)
    }
}

// ---------------------------------------------------------------- Track list

/** Square cover with a music-note placeholder underneath while the image loads (or when there is none). */
@Composable
private fun Cover(model: String?, modifier: Modifier, corner: Dp = 8.dp) {
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.MusicNote, null, Modifier.fillMaxSize(0.5f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (model != null) {
            AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun EmptyHint(text: String) {
    Text(text, Modifier.padding(horizontal = 20.dp, vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun TrackList(vm: MainViewModel, tracks: List<Track>, playlist: Playlist? = null) {
    LazyVerticalGrid(GridCells.Adaptive(LIST_COLUMN), Modifier.fillMaxSize()) {
        itemsIndexed(tracks, key = { i, t -> "${t.url}#$i" }) { index, track ->
            TrackRow(vm, track, tracks, index, playlist)
        }
    }
}

/** One track. With [published] (videos of a channel) the row has a wide thumbnail, a two-line title and the date instead of the artist. */
@Composable
internal fun TrackRow(vm: MainViewModel, track: Track, queue: List<Track>, index: Int, playlist: Playlist?, published: String? = null) {
    val video = published != null
    val downloaded = vm.isDownloaded(track)
    val progress = vm.downloading[track.url]
    val playing = vm.player.current?.url == track.url
    val unavailable = !vm.online && !downloaded
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth()
            .alpha(if (unavailable) 0.4f else 1f)
            .clickable { vm.play(queue, index) }
            .padding(start = 20.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(if (video) Modifier.size(112.dp, 63.dp) else Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            Cover(vm.coverModel(track), Modifier.fillMaxSize())
            if (playing) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.GraphicEq, "En lecture", tint = Color.White)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title, maxLines = if (video) 2 else 1, overflow = TextOverflow.Ellipsis,
                style = if (video) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                listOf(published ?: track.artist, if (track.durationSec > 0) formatTime(track.durationSec * 1000) else "")
                    .filter { it.isNotBlank() }.joinToString(" · "),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            progress != null -> CircularProgressIndicator(
                progress = { progress / 100f }, modifier = Modifier.size(20.dp), strokeWidth = 2.dp,
            )
            downloaded -> Icon(Icons.Default.DownloadDone, "Téléchargé", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Ajouter à une playlist") }, onClick = { menu = false; picking = true })
                // Downloads are only possible for tracks that are in a playlist.
                if (playlist != null) {
                    if (downloaded) {
                        DropdownMenuItem(text = { Text("Supprimer le téléchargement") }, onClick = { menu = false; vm.deleteDownload(track) })
                    } else {
                        DropdownMenuItem(text = { Text("Télécharger") }, onClick = { menu = false; vm.download(track) })
                    }
                    DropdownMenuItem(text = { Text("Retirer de la playlist") }, onClick = { menu = false; vm.removeFromPlaylist(playlist, track) })
                }
            }
        }
    }
    if (picking) PlaylistPicker(vm, track) { picking = false }
}

@Composable
private fun PlaylistPicker(vm: MainViewModel, track: Track, onDismiss: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        NameDialog("Nouvelle playlist", onDismiss = onDismiss) { vm.createPlaylist(it, thenAdd = track) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter à…") },
        text = {
            Column {
                vm.playlists.forEach { p ->
                    TextButton(onClick = { vm.addToPlaylist(p, track); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                        Text(p.name, modifier = Modifier.fillMaxWidth())
                    }
                }
                TextButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp))
                    Text("Nouvelle playlist", modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun ImportDialog(vm: MainViewModel, initial: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var link by remember {
        mutableStateOf(initial.ifEmpty { clipboard.getText()?.text?.takeIf { "list=" in it && "youtu" in it }.orEmpty() })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Importer une playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Colle le lien d'une playlist YouTube ou YouTube Music (publique ou non répertoriée). Elle devient une playlist d'Ecoutify.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(link, { link = it }, singleLine = true, placeholder = { Text("https://…/playlist?list=…") })
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.importPlaylist(link); onDismiss() }, enabled = "list=" in link && !vm.importing) { Text("Importer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun NameDialog(title: String, onDismiss: () -> Unit, initial: String = "", confirmLabel: String = "Créer", onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("Nom") }) },
        confirmButton = {
            TextButton(onClick = { onConfirm(name); onDismiss() }, enabled = name.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

// ---------------------------------------------------------------- Player

@Composable
private fun rememberProgress(vm: MainViewModel): State<Pair<Long, Long>> {
    val state = remember { mutableStateOf(0L to 0L) }
    val track = vm.player.current
    LaunchedEffect(track, vm.player.isPlaying) {
        while (true) {
            state.value = vm.player.positionMs to vm.player.durationMs
            delay(500)
        }
    }
    return state
}

@Composable
private fun MiniPlayer(vm: MainViewModel, insets: WindowInsets = WindowInsets(0), onOpen: () -> Unit) {
    val player = vm.player
    val track = player.current ?: return
    val (pos, dur) = rememberProgress(vm).value
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.clickable(onClick = onOpen)) {
        Column(Modifier.windowInsetsPadding(insets)) {
            LinearProgressIndicator(
                progress = { if (dur > 0) pos.toFloat() / dur else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(vm.coverModel(track), Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = player::togglePlay) {
                    Icon(if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Lecture/pause", Modifier.size(30.dp))
                }
                IconButton(onClick = player::next) { Icon(Icons.Default.SkipNext, "Suivant") }
            }
        }
    }
}

@Composable
private fun PlayerScreen(vm: MainViewModel, onClose: () -> Unit) {
    val player = vm.player
    val track = player.current
    val (pos, dur) = rememberProgress(vm).value
    var dragging by remember { mutableStateOf<Float?>(null) }
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurfaceVariant

    val controls: @Composable ColumnScope.(Boolean) -> Unit = { short ->
        Text(
            track?.title ?: "Rien en lecture", style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold, maxLines = if (short) 2 else 3, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(track?.artist.orEmpty(), style = MaterialTheme.typography.titleMedium, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(if (short) 8.dp else 28.dp))
        Slider(
            value = dragging ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { player.seekTo((it * dur).toLong()) }; dragging = null },
            enabled = dur > 0,
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime(dragging?.let { (it * dur).toLong() } ?: pos), style = MaterialTheme.typography.bodySmall, color = dim)
            Spacer(Modifier.weight(1f))
            Text(formatTime(dur), style = MaterialTheme.typography.bodySmall, color = dim)
        }
        Spacer(Modifier.height(if (short) 4.dp else 16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = player::previous, Modifier.size(56.dp)) {
                Icon(Icons.Default.SkipPrevious, "Précédent", Modifier.size(36.dp))
            }
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(accent).clickable(onClick = player::togglePlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Lecture/pause",
                    Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
            IconButton(onClick = player::next, Modifier.size(56.dp)) {
                Icon(Icons.Default.SkipNext, "Suivant", Modifier.size(36.dp))
            }
        }
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.background)))
            // taps must not reach the screen underneath
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(barInsets)
            .padding(horizontal = 24.dp),
    ) {
        val short = maxHeight < SHORT_WINDOW
        if (maxWidth > maxHeight) {
            // Sideways or unfolded in landscape: the cover on the left, the controls on the right.
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.fillMaxHeight()) { CloseButton(onClose) }
                Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                    Cover(track?.let { vm.coverModel(it) }, Modifier.aspectRatio(1f), corner = 20.dp)
                }
                Column(Modifier.weight(1.2f)) { controls(short) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                CloseButton(onClose)
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Cover(track?.let { vm.coverModel(it) }, Modifier.aspectRatio(1f), corner = 20.dp)
                }
                Spacer(Modifier.height(16.dp))
                controls(false)
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

@Composable
private fun CloseButton(onClose: () -> Unit) {
    IconButton(onClick = onClose, Modifier.padding(top = 8.dp)) {
        Icon(Icons.Default.KeyboardArrowDown, "Fermer", Modifier.size(32.dp))
    }
}
