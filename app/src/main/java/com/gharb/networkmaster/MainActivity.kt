package com.gharb.mediaplayerpro

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView\nimport androidx.media3.ui.PlayerView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1C1E26)
private val Orange = Color(0xFFFF8A32)
private val Muted = Color(0xFF9A9DA8)

data class MediaEntry(val uri: Uri, val title: String, val artist: String, val duration: Long, val isVideo: Boolean, val folder: String)

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var permissionState by mutableStateOf(false)\n    private var controllerState by mutableStateOf<MediaController?>(null)\n    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissionState = hasMediaPermission(); loadMedia() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        connectController()
        permissionState = hasMediaPermission()\n        setContent { PlayerApp(onPlay = { item -> play(item) }, onLoad = { loadMedia() }, permissionGranted = permissionState) }
        if (!hasMediaPermission()) requestMediaPermissions() else loadMedia()
    }

    private fun connectController() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({ runCatching { mediaController = controllerFuture?.get(); controllerState = mediaController } }, ContextCompat.getMainExecutor(this))
    }

    private fun play(item: MediaEntry) {
        val c = mediaController ?: return
        val all = currentItems
        val index = all.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
        c.setMediaItems(all.map { MediaItem.fromUri(it.uri) }, index, 0L)
        c.prepare()
        c.play()
    }

    private var currentItems: List<MediaEntry> = emptyList()

    private fun hasMediaPermission(): Boolean {
        val needed = mediaPermissions()
        return needed.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun mediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun requestMediaPermissions() = requestPermissions.launch(mediaPermissions())

    private fun loadMedia() {
        if (!hasMediaPermission()) return
        val result = mutableListOf<MediaEntry>()
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.getExternalVolumeNames(this) else setOf("external")
        for (volume in volumes) {
            for ((isVideo, collection) in listOf(false to (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Audio.Media.getContentUri(volume) else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI), true to (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Video.Media.EXTERNAL_CONTENT_URI))) {
                val projection = if (isVideo) arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    else arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM)
                val sort = if (isVideo) "${MediaStore.Video.Media.DATE_ADDED} DESC" else "${MediaStore.Audio.Media.DATE_ADDED} DESC"
                runCatching {
                    contentResolver.query(collection, projection, null, null, sort)?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        val titleCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME.takeIf { isVideo } ?: MediaStore.Audio.Media.TITLE)
                        val durationCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
                        val folderCol = cursor.getColumnIndexOrThrow(if (isVideo) MediaStore.Video.Media.BUCKET_DISPLAY_NAME else MediaStore.Audio.Media.ALBUM)
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val uri = Uri.withAppendedPath(collection, id.toString())
                            result += MediaEntry(uri, cursor.getString(titleCol) ?: "بدون عنوان", "", cursor.getLong(durationCol), isVideo, cursor.getString(folderCol) ?: "ملفات أخرى")
                        }
                    }
                }
            }
        }
        currentItems = result
        runOnUiThread { /* Compose refreshes through its load callback state */ }
        mediaState = result
    }

    private var mediaState by mutableStateOf<List<MediaEntry>>(emptyList())
    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }

    @Composable
    private fun PlayerApp(onPlay: (MediaEntry) -> Unit, onLoad: () -> Unit, permissionGranted: Boolean) {
        var tab by remember { mutableStateOf("الكل") }
        var query by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf<MediaEntry?>(null) }
        var refresh by remember { mutableIntStateOf(0) }
        val itemsNow = mediaState\n        val activeController = controllerState
        val filtered = itemsNow.filter {
            (tab == "الكل" || (tab == "الفيديو" && it.isVideo) || (tab == "الموسيقى" && !it.isVideo)) &&
                (query.isBlank() || it.title.contains(query, true) || it.folder.contains(query, true))
        }
        MaterialTheme(colorScheme = darkColorScheme(primary = Orange, background = Ink, surface = Panel)) {
            Column(Modifier.fillMaxSize().background(Ink).padding(horizontal = 18.dp)) {
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("MEDIA PLAYER", color = Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        Text("مشغل الوسائط", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    IconButton(onClick = { onLoad(); refresh++ }) { Icon(Icons.Default.Refresh, null, tint = Color.White) }
                }
                Spacer(Modifier.height(16.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.LibraryMusic, null, tint = Orange, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("مكتبتك بين يديك", color = Color.White, fontWeight = FontWeight.Bold)
                                Text("${itemsNow.count { it.isVideo }} فيديو • ${itemsNow.count { !it.isVideo }} ملف صوتي", color = Muted, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("ابحث عن ملف أو مجلد…", color = Muted) }, leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Orange, unfocusedBorderColor = Color.DarkGray))
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("الكل", "الفيديو", "الموسيقى").forEach { name ->
                        FilterChip(selected = tab == name, onClick = { tab = name }, label = { Text(name) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Orange, selectedLabelColor = Color.Black, labelColor = Color.White))
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (!permissionGranted) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.FolderOpen, null, tint = Orange, modifier = Modifier.size(48.dp))
                            Text("اسمح بالوصول إلى ملفات الوسائط لعرض مكتبتك", color = Color.White)
                            Button(onClick = { requestMediaPermissions() }, colors = ButtonDefaults.buttonColors(containerColor = Orange)) { Text("منح الإذن", color = Color.Black) }
                        }
                    }
                } else if (filtered.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.VideoLibrary, null, tint = Muted, modifier = Modifier.size(48.dp))
                            Text(if (itemsNow.isEmpty()) "لم يتم العثور على ملفات وسائط" else "لا توجد نتائج مطابقة", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("ضع ملفات الصوت والفيديو في جهازك ثم حدّث المكتبة", color = Muted, fontSize = 12.sp)
                            TextButton(onClick = { onLoad(); refresh++ }) { Text("تحديث المكتبة", color = Orange) }
                        }
                    }
                } else {
                    Text("ملفاتك (${filtered.size})", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it.uri.toString() }) { entry ->
                            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).clickable { selected = entry; onPlay(entry) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(48.dp).background(Color(0xFF292B35), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                    Icon(if (entry.isVideo) Icons.Default.PlayCircle else Icons.Default.MusicNote, null, tint = Orange, modifier = Modifier.size(26.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(entry.folder, color = Muted, fontSize = 12.sp)
                                }
                                IconButton(onClick = { selected = entry; onPlay(entry) }) { Icon(Icons.Default.PlayArrow, null, tint = Orange) }
                            }
                        }
                    }
                }
                selected?.let { entry ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF282A32)), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.GraphicEq, null, tint = Orange)
                            Spacer(Modifier.width(8.dp))
                            Text(entry.title, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { activeController?.playWhenReady = !(activeController?.isPlaying ?: false) }) { Icon(if (activeController?.isPlaying == true) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Orange) }
                            IconButton(onClick = { activeController?.seekToNextMediaItem() }) { Icon(Icons.Default.SkipNext, null, tint = Color.White) }
                            IconButton(onClick = { selected = null }) { Icon(Icons.Default.Close, null, tint = Muted) }
                        }
                    }
                }
            }
        }
    }
}
