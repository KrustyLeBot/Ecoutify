package app.ecoutify.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.ecoutify.data.Channel
import app.ecoutify.data.formatSubscribers
import app.ecoutify.ui.MainViewModel.SearchMode
import coil3.compose.AsyncImage

/** From this width the channels stay visible next to the videos of the open one. */
private val TWO_PANES = 600.dp

/** Search: songs of YouTube Music, or any YouTube channel and its videos. */
@Composable
internal fun SearchScreen(vm: MainViewModel) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPanes = maxWidth >= TWO_PANES
        val channel = vm.openChannel?.takeIf { vm.searchMode == SearchMode.CHANNELS }
        if (channel != null && !twoPanes) {
            ChannelScreen(vm, channel) // takes the whole screen
            return@BoxWithConstraints
        }
        Column(Modifier.fillMaxSize()) {
            SearchHeader(vm, oneLine = twoPanes || LocalShortWindow.current)
            if (!vm.online) EmptyHint("La recherche nécessite une connexion.")
            when {
                vm.searchMode == SearchMode.MUSIC -> MusicResults(vm)
                channel == null -> ChannelResults(vm)
                else -> Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(0.38f)) { ChannelResults(vm) }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.weight(0.62f)) { ChannelScreen(vm, channel) }
                }
            }
        }
    }
}

/** Title, search field and the music / channels switch; [oneLine] (wide or short window) leaves more room to the results. */
@Composable
private fun SearchHeader(vm: MainViewModel, oneLine: Boolean) {
    if (oneLine) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchField(vm, Modifier.weight(1f))
            ModeSwitch(vm, Modifier.width(230.dp))
            if (vm.searchMode == SearchMode.MUSIC) MicButton(vm)
        }
    } else {
        ScreenTitle("Recherche") { if (vm.searchMode == SearchMode.MUSIC) MicButton(vm) else Spacer(Modifier.height(48.dp)) }
        SearchField(vm, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        ModeSwitch(vm, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 480.dp).fillMaxWidth())
    }
}

@Composable
private fun MicButton(vm: MainViewModel) {
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.recognize()
    }
    IconButton(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }) {
        if (vm.listening != null) Icon(Icons.Default.Stop, "Arrêter l'écoute")
        else Icon(Icons.Default.Mic, "Quel est ce morceau ?")
    }
}

@Composable
private fun SearchField(vm: MainViewModel, modifier: Modifier) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = vm.query,
        onValueChange = { vm.query = it },
        modifier = modifier,
        placeholder = {
            Text(
                if (vm.searchMode == SearchMode.MUSIC) "Titre, artiste ou lien YouTube" else "Nom d'une chaîne YouTube",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (vm.query.isNotEmpty()) {
                IconButton(onClick = { vm.query = "" }) { Icon(Icons.Default.Close, "Effacer") }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            // The keyboard would hide the results.
            focus.clearFocus()
            keyboard?.hide()
            vm.search()
        }),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSwitch(vm: MainViewModel, modifier: Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        SearchMode.entries.forEachIndexed { i, mode ->
            SegmentedButton(
                selected = vm.searchMode == mode,
                onClick = { vm.selectSearchMode(mode) },
                shape = SegmentedButtonDefaults.itemShape(i, SearchMode.entries.size),
            ) { Text(if (mode == SearchMode.MUSIC) "Musique" else "Chaînes", maxLines = 1) }
        }
    }
}

@Composable
private fun MusicResults(vm: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        when (vm.listening) {
            MainViewModel.Listening.RECORDING -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                EmptyHint("Écoute en cours… approche le téléphone de la musique.")
            }
            MainViewModel.Listening.IDENTIFYING -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                EmptyHint("Identification…")
            }
            null -> Unit
        }
        if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        TrackList(vm, vm.results)
    }
}

// ---------------------------------------------------------------- Channels

@Composable
private fun ChannelResults(vm: MainViewModel) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        if (vm.searchingChannels) LinearProgressIndicator(Modifier.fillMaxWidth())
        val channels = vm.channels
        when {
            channels == null -> if (!vm.searchingChannels) EmptyHint("Podcasts, émissions, vidéos… cherche une chaîne par son nom.")
            channels.isEmpty() -> if (!vm.searchingChannels) EmptyHint("Aucune chaîne trouvée.")
            else -> LazyVerticalGrid(GridCells.Adaptive(LIST_COLUMN), Modifier.fillMaxSize()) {
                items(channels, key = { it.url }) { channel ->
                    ChannelRow(channel, selected = channel == vm.openChannel) {
                        focus.clearFocus() // the search field stays on screen next to the videos: close its keyboard
                        vm.openChannel(channel)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(channel: Channel, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(channel, 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            ChannelName(channel, MaterialTheme.typography.bodyLarge)
            val subscribers = formatSubscribers(channel.subscribers)
            if (subscribers.isNotEmpty()) Dim(subscribers)
            if (channel.description.isNotEmpty()) Dim(channel.description)
        }
    }
}

@Composable
private fun ChannelName(channel: Channel, style: TextStyle) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(channel.name, Modifier.weight(1f, fill = false), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (channel.verified) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.Verified, "Chaîne vérifiée", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Dim(text: String) {
    Text(
        text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Avatar(channel: Channel, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        AsyncImage(model = channel.avatar, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** The videos of a channel, newest first; older ones load while scrolling. */
@Composable
private fun ChannelScreen(vm: MainViewModel, channel: Channel) {
    val videos = vm.channelVideos
    val queue = remember(videos) { videos.map { it.track } }
    val grid = vm.channelGrid
    val nearEnd by remember(grid) {
        derivedStateOf {
            val info = grid.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 8
        }
    }
    LaunchedEffect(nearEnd, videos.size, vm.loadingVideos) {
        if (nearEnd && vm.moreVideos && !vm.loadingVideos && !vm.videosFailed) vm.loadMoreVideos()
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = if (LocalShortWindow.current) 2.dp else 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = vm::closeChannel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour aux chaînes") }
            Avatar(channel, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                ChannelName(channel, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                Dim(listOf(formatSubscribers(channel.subscribers), "plus récentes d'abord").filter { it.isNotEmpty() }.joinToString(" · "))
            }
        }
        if (vm.loadingVideos && videos.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyVerticalGrid(GridCells.Adaptive(LIST_COLUMN), Modifier.fillMaxSize(), state = grid) {
            itemsIndexed(videos, key = { _, v -> v.track.url }) { index, video ->
                TrackRow(vm, video.track, queue, index, playlist = null, published = video.published.orEmpty())
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                when {
                    vm.videosFailed -> TextButton(onClick = vm::loadMoreVideos) { Text("Réessayer") }
                    vm.loadingVideos && videos.isNotEmpty() -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                    videos.isEmpty() && !vm.loadingVideos && !vm.moreVideos -> EmptyHint("Aucune vidéo sur cette chaîne.")
                }
            }
        }
    }
}
