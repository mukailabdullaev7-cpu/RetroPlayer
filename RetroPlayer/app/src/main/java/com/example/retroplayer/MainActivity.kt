package com.example.retroplayer

import android.Manifest
import android.content.ComponentName
import android.graphics.BitmapFactory
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors

private val Ink = Color(0xFF090D0B)
private val Panel = Color(0xFF151C17)
private val Panel2 = Color(0xFF202923)
private val Lime = Color(0xFFB8F28A)
private val Muted = Color(0xFF879487)
private val Chrome = Color(0xFFC7CECA)

 data class Track(val id: Long, val title: String, val artist: String, val album: String, val albumId: Long, val uri: Uri)

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var tracks by mutableStateOf<List<Track>>(emptyList())
    private var currentIndex by mutableIntStateOf(-1)
    private var isPlaying by mutableStateOf(false)

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, MusicService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        future.addListener({
            runCatching { future.get() }.onSuccess { player ->
                controller = player
                player.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        currentIndex = player.currentMediaItemIndex
                    }
                })
            }
        }, MoreExecutors.directExecutor())
    }

    override fun onStop() {
        controller?.release(); controller = null
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
            var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) }
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
            LaunchedEffect(granted) { if (granted) tracks = loadTracks() }
            RetroApp(
                tracks = tracks, granted = granted, currentIndex = currentIndex, playing = isPlaying,
                onRequestPermission = { launcher.launch(permission) },
                onPlay = { index ->
                    controller?.let { player ->
                        player.setMediaItems(tracks.map { MediaItem.fromUri(it.uri) }, index, 0L)
                        player.prepare(); player.play(); currentIndex = index
                    }
                },
                onToggle = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                onNext = { controller?.seekToNextMediaItem() },
                onPrevious = { controller?.seekToPreviousMediaItem() }
            )
        }
    }

    private fun loadTracks(): List<Track> {
        val result = mutableListOf<Track>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID)
        contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            while (c.moveToNext()) {
                val songId = c.getLong(id)
                result += Track(songId, c.getString(title) ?: "Unknown track", c.getString(artist) ?: "Unknown artist", c.getString(album) ?: "Unknown album", c.getLong(albumId), ContentUris.withAppendedId(collection, songId))
            }
        }
        return result
    }
}

@Composable
private fun RetroApp(tracks: List<Track>, granted: Boolean, currentIndex: Int, playing: Boolean, onRequestPermission: () -> Unit, onPlay: (Int) -> Unit, onToggle: () -> Unit, onNext: () -> Unit, onPrevious: () -> Unit) {
    var tab by remember { mutableStateOf("HOME") }
    var showPlayer by remember { mutableStateOf(false) }
    val current = tracks.getOrNull(currentIndex)
    MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Panel, primary = Lime)) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 17.dp)) {
                Header()
                Spacer(Modifier.height(17.dp))
                if (showPlayer) {
                    PlayerScreen(current, playing, onToggle, onNext, onPrevious, onBack = { showPlayer = false })
                } else {
                    when (tab) {
                        "HOME" -> HomeScreen(tracks.size, onTab = { tab = it })
                        "MUSIC" -> LibraryScreen("ALL TRACKS", tracks, granted, onRequestPermission, onPlay)
                        "ALBUMS" -> AlbumScreen(tracks, onPlay)
                        "ARTISTS" -> ArtistScreen(tracks)
                        "PLAYLISTS" -> EmptySection("PLAYLISTS", "Your playlists will appear here")
                        "FOLDERS" -> EmptySection("FOLDERS", "Browse music stored on your device")
                        "EQUALIZER" -> EqualizerScreen()
                        else -> EmptySection("SETTINGS", "Playback and appearance settings")
                    }
                }
                Spacer(Modifier.weight(1f))
                if (current != null && !showPlayer) MiniPlayer(current, playing, onToggle) { showPlayer = true }
                BottomNav(tab) { tab = it; showPlayer = false }
                Spacer(Modifier.height(7.dp))
            }
        }
    }
}

@Composable private fun Header() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text("SONORA", color = Lime, fontSize = 23.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
            Text("MUSIC PLAYER", color = Muted, fontSize = 9.sp, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.border(1.dp, Color(0xFF647067), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 7.dp)) {
            Icon(Icons.Default.GraphicEq, null, tint = Lime, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp)); Text("LOCAL", color = Chrome, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable private fun HomeScreen(count: Int, onTab: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        ChromePanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("YOUR MUSIC", color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(5.dp))
                    Text("Library", color = Color.White, fontSize = 26.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text("$count TRACKS ON DEVICE", color = Lime, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
                Box(Modifier.size(76.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFF344A35), Color(0xFF111A13)))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Album, null, tint = Lime, modifier = Modifier.size(43.dp))
                }
            }
        }
        Spacer(Modifier.height(19.dp))
        Text("COLLECTION", color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
        Spacer(Modifier.height(10.dp))
        val items = listOf(Triple("MUSIC", "♫", "All tracks"), Triple("ALBUMS", "▣", "Records"), Triple("ARTISTS", "♟", "Performers"), Triple("PLAYLISTS", "☷", "Mixtapes"), Triple("FOLDERS", "▤", "Storage"), Triple("EQUALIZER", "≋", "Sound"))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (key, glyph, caption) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(Brush.verticalGradient(listOf(Color(0xFF28312B), Panel))).border(1.dp, Color(0xFF59665B), RoundedCornerShape(13.dp)).clickable { onTab(key) }.padding(vertical = 17.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(glyph, color = Lime, fontSize = 29.sp, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.height(7.dp)); Text(key, color = Chrome, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        Text(caption, color = Muted, fontSize = 9.sp)
                    }
                }
            } }
        }
        Spacer(Modifier.height(17.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("RECENTLY ADDED", color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp)
            Text("OPEN MUSIC  ›", color = Lime, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable { onTab("MUSIC") })
        }
    }
}

@Composable private fun ChromePanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(17.dp)).background(Brush.verticalGradient(listOf(Color(0xFF354039), Color(0xFF171E19)))).border(1.dp, Color(0xFF9AA69D), RoundedCornerShape(17.dp)).padding(16.dp), content = content)
}

@Composable private fun LibraryScreen(title: String, tracks: List<Track>, granted: Boolean, onRequestPermission: () -> Unit, onPlay: (Int) -> Unit) {
    Text(title, color = Lime, fontSize = 13.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(10.dp))
    if (!granted) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("ALLOW MUSIC ACCESS", color = Chrome, fontFamily = FontFamily.Monospace); Spacer(Modifier.height(12.dp)); Button(onClick = onRequestPermission) { Text("ALLOW") } } }
    else if (tracks.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("NO MUSIC FOUND", color = Muted, fontFamily = FontFamily.Monospace) }
    else LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) { itemsIndexed(tracks) { index, track -> TrackRow(track, index + 1, onClick = { onPlay(index) }) } }
}

@Composable private fun AlbumArt(albumId: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, albumId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse("content://media/external/audio/albumart/$albumId")
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(bitmap!!.asImageBitmap(), contentDescription = "Album cover", modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF405440), Color(0xFF172019)))), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Album, null, tint = Lime, modifier = Modifier.size(29.dp))
        }
    }
}

@Composable private fun TrackRow(track: Track, number: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(Panel).clickable(onClick = onClick).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(43.dp).clip(RoundedCornerShape(7.dp)).background(Brush.linearGradient(listOf(Color(0xFF405440), Color(0xFF172019)))), contentAlignment = Alignment.Center) { Text("♫", color = Lime, fontSize = 23.sp) }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) { Text(track.title, color = Color(0xFFE7ECE7), fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(track.artist, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Text("▶", color = Lime, fontSize = 13.sp)
    }
}

@Composable private fun AlbumScreen(tracks: List<Track>, onPlay: (Int) -> Unit) {
    val albums = tracks.distinctBy { it.albumId }
    Text("ALBUMS  ·  ${albums.size}", color = Lime, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
    Spacer(Modifier.height(12.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(albums) { _, t ->
        Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp)).clickable { onPlay(tracks.indexOfFirst { it.albumId == t.albumId }.coerceAtLeast(0)) }.padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
            AlbumArt(t.albumId, Modifier.size(52.dp).clip(RoundedCornerShape(7.dp)))
            Spacer(Modifier.width(12.dp)); Column { Text(t.album, color = Chrome, fontSize = 12.sp, fontFamily = FontFamily.Monospace); Text(t.artist, color = Muted, fontSize = 10.sp) }
        }
    } }
}

@Composable private fun ArtistScreen(tracks: List<Track>) {
    val artists = tracks.map { it.artist }.distinct().sorted()
    Text("ARTISTS  ·  ${artists.size}", color = Lime, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
    Spacer(Modifier.height(10.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) { itemsIndexed(artists) { _, artist -> Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp)).padding(13.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Person, null, tint = Lime); Spacer(Modifier.width(12.dp)); Text(artist, color = Chrome, fontSize = 12.sp, fontFamily = FontFamily.Monospace) } } }
}

@Composable private fun EmptySection(title: String, subtitle: String) { Text(title, color = Lime, fontSize = 13.sp, fontFamily = FontFamily.Monospace); Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(subtitle, color = Muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace) } }

@Composable private fun EqualizerScreen() {
    Text("EQUALIZER", color = Lime, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
    Spacer(Modifier.height(20.dp))
    ChromePanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
            val heights = listOf(35, 65, 48, 92, 72, 112, 80, 52, 98, 60, 38)
            heights.forEach { h -> Box(Modifier.width(13.dp).height(h.dp).clip(RoundedCornerShape(3.dp)).background(Brush.verticalGradient(listOf(Lime, Color(0xFF526C46))))) }
        }
        Spacer(Modifier.height(20.dp)); Text("PRESET", color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Text("NORMAL   ▾", color = Chrome, fontSize = 16.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 8.dp))
        Text("Equalizer controls will be connected in the next audio update.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable private fun PlayerScreen(track: Track?, playing: Boolean, onToggle: () -> Unit, onNext: () -> Unit, onPrevious: () -> Unit, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("‹ LIBRARY", color = Lime, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable { onBack() }); Text("NOW PLAYING", color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
    Spacer(Modifier.height(25.dp))
    Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(horizontal = 20.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xFF526C50), Color(0xFF18221A), Color(0xFF303C34)))).border(1.dp, Color(0xFF9AA99B), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
        if (track != null) AlbumArt(track.albumId, Modifier.fillMaxSize()) else Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Default.Album, null, tint = Lime, modifier = Modifier.size(110.dp)); Text("SONORA", color = Chrome, fontSize = 17.sp, fontFamily = FontFamily.Monospace, letterSpacing = 3.sp) }
    }
    Spacer(Modifier.height(24.dp))
    Text(track?.title ?: "NOTHING PLAYING", color = Color.White, fontSize = 17.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(track?.artist ?: "Choose a track from your library", color = Muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    Spacer(Modifier.height(22.dp)); LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(5.dp)), color = Lime, trackColor = Panel2)
    Spacer(Modifier.height(20.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, null, tint = Chrome, modifier = Modifier.size(34.dp)) }
        Spacer(Modifier.width(20.dp))
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(17.dp)).background(Brush.verticalGradient(listOf(Color(0xFFE0E5E1), Color(0xFF87938A)))).clickable { onToggle() }, contentAlignment = Alignment.Center) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Ink, modifier = Modifier.size(38.dp)) }
        Spacer(Modifier.width(20.dp))
        IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, null, tint = Chrome, modifier = Modifier.size(34.dp)) }
    }
}

@Composable private fun MiniPlayer(track: Track, playing: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Panel2).clickable { onOpen() }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Album, null, tint = Lime, modifier = Modifier.size(30.dp)); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { Text(track.title, color = Chrome, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1); Text(track.artist, color = Muted, fontSize = 9.sp) }
        IconButton(onClick = onToggle) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Lime) }
    }
}

@Composable private fun BottomNav(selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFF171E19)).border(1.dp, Color(0xFF455247), RoundedCornerShape(13.dp)).padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf("HOME" to Icons.Default.Home, "MUSIC" to Icons.Default.MusicNote, "ALBUMS" to Icons.Default.Album, "SETTINGS" to Icons.Default.Settings).forEach { (name, icon) ->
            Column(Modifier.clickable { onSelect(if (name == "SETTINGS") "SETTINGS" else name) }.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, null, tint = if (selected == name) Lime else Muted, modifier = Modifier.size(20.dp)); Text(name, color = if (selected == name) Lime else Muted, fontSize = 8.sp, fontFamily = FontFamily.Monospace) }
        }
    }
}
