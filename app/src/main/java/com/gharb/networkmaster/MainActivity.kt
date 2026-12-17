package com.gharb.mediaplayerpro

import android.Manifest
import android.app.PictureInPictureParams
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1C1E26)
private val Orange = Color(0xFFFF8A32)
private val Muted = Color(0xFF9A9DA8)

data class MediaEntry(val uri: Uri, val title: String, val artist: String, val duration: Long, val isVideo: Boolean, val folder: String, val isImage: Boolean = false)

@Composable
private fun GalleryPreview(uri: Uri) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = withContext(Dispatchers.IO) {
            try { context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } }
            catch (_: Exception) { null }
        }
    }
    if (bitmap != null) Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = "معاينة الصورة", modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp))
    else Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { Icon(Icons.Default.Image, null, tint = Orange, modifier = Modifier.size(52.dp)) }
}

@Composable
private fun GalleryThumbnail(uri: Uri) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = withContext(Dispatchers.IO) {
            try { context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } }
            catch (_: Exception) { null }
        }
    }
    if (bitmap != null) Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = "صورة", modifier = Modifier.size(54.dp))
    else Icon(Icons.Default.Image, null, tint = Orange, modifier = Modifier.size(42.dp))
}

@Composable
private fun VideoThumbnail(uri: Uri) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    retriever.setDataSource(descriptor.fileDescriptor)
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
    if (bitmap != null) {
        Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = "معاينة الفيديو",
            modifier = Modifier.size(width = 76.dp, height = 54.dp))
    } else {
        Box(Modifier.size(width = 76.dp, height = 54.dp).background(Color(0xFF292B35), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayCircle, null, tint = Orange, modifier = Modifier.size(28.dp))
        }
    }
}

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var controllerState by mutableStateOf<MediaController?>(null)
    private var mediaState by mutableStateOf<List<MediaEntry>>(emptyList())
    private var permissionState by mutableStateOf(false)
    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionState = hasMediaPermission()
        loadMedia()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionState = hasMediaPermission()
        connectController()
        setContent {
            PlayerApp(
                items = mediaState,
                controller = controllerState,
                permissionGranted = permissionState,
                videoPermissionGranted = canReadVideo(),
                onPlay = { play(it) },
                onLoad = { loadMedia() },
                onPermission = { requestMediaPermissions() },
                onPip = { enterVideoPip() }
            )
        }
        if (!permissionState) requestMediaPermissions() else loadMedia()
    }

    private fun connectController() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            runCatching {
                mediaController = controllerFuture?.get()
                controllerState = mediaController
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun play(item: MediaEntry) {
        val c = mediaController ?: return
        val all = mediaState
        val index = all.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
        c.setMediaItems(all.map { MediaItem.fromUri(it.uri) }, index, 0L)
        c.prepare()
        c.play()
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun canReadAudio(): Boolean =
        if (Build.VERSION.SDK_INT < 33) granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        else granted(Manifest.permission.READ_MEDIA_AUDIO)

    private fun canReadImages(): Boolean = when {
        Build.VERSION.SDK_INT < 33 -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        Build.VERSION.SDK_INT >= 34 -> granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        else -> granted(Manifest.permission.READ_MEDIA_IMAGES)
    }

    private fun canReadVideo(): Boolean = when {
        Build.VERSION.SDK_INT < 33 -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        Build.VERSION.SDK_INT >= 34 -> granted(Manifest.permission.READ_MEDIA_VIDEO) || granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        else -> granted(Manifest.permission.READ_MEDIA_VIDEO)
    }

    private fun hasMediaPermission(): Boolean = canReadAudio() || canReadVideo() || canReadImages()

    private fun mediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun requestMediaPermissions() { requestPermissions.launch(mediaPermissions()) }

    private fun loadMedia() {
        val readAudio = canReadAudio()
        val readVideo = canReadVideo()
        val readImages = canReadImages()
        if (!readAudio && !readVideo && !readImages) {
            mediaState = emptyList()
            return
        }
        val result = mutableListOf<MediaEntry>()
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.getExternalVolumeNames(this) else setOf("external")
        for (volume in volumes) {
            val sources = buildList {
                if (readAudio) add(Triple(false, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Audio.Media.getContentUri(volume) else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM)))
                if (readVideo) add(Triple(true, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.BUCKET_DISPLAY_NAME)))
            }
            for ((isVideo, collection, projection) in sources) {
                val sort = if (isVideo) "${MediaStore.Video.Media.DATE_ADDED} DESC" else "${MediaStore.Audio.Media.DATE_ADDED} DESC"
                runCatching {
                    contentResolver.query(collection, projection, null, null, sort)?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        val titleName = if (isVideo) MediaStore.Video.Media.DISPLAY_NAME else MediaStore.Audio.Media.TITLE
                        val titleCol = cursor.getColumnIndexOrThrow(titleName)
                        val durationCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
                        val folderName = if (isVideo) MediaStore.Video.Media.BUCKET_DISPLAY_NAME else MediaStore.Audio.Media.ALBUM
                        val folderCol = cursor.getColumnIndex(folderName)
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val uri = Uri.withAppendedPath(collection, id.toString())
                            result += MediaEntry(uri, cursor.getString(titleCol) ?: "بدون عنوان", "", cursor.getLong(durationCol), isVideo,
                                if (folderCol >= 0) cursor.getString(folderCol) ?: "ملفات أخرى" else "ملفات أخرى")
                        }
                    }
                }
            }
        }
        if (readImages) {
            val images = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            runCatching {
                contentResolver.query(images, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.BUCKET_DISPLAY_NAME), null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                    val folderCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val uri = Uri.withAppendedPath(images, cursor.getLong(idCol).toString())
                        result += MediaEntry(uri, cursor.getString(titleCol) ?: "صورة", "", 0L, false, cursor.getString(folderCol) ?: "الصور", true)
                    }
                }
            }
        }
        mediaState = result.sortedByDescending { it.duration }
    }

    private fun enterVideoPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mediaController?.isPlaying == true && mediaController?.currentMediaItem != null) enterVideoPip()
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }

    @Composable
    private fun PlayerApp(
        items: List<MediaEntry>,
        controller: MediaController?,
        permissionGranted: Boolean,
        videoPermissionGranted: Boolean,
        onPlay: (MediaEntry) -> Unit,
        onLoad: () -> Unit,
        onPermission: () -> Unit,
        onPip: () -> Unit
    ) {
        var tab by remember { mutableStateOf("الكل") }
        var query by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf<MediaEntry?>(null) }
        var position by remember { mutableLongStateOf(0L) }
        var duration by remember { mutableLongStateOf(0L) }
        var dragging by remember { mutableStateOf(false) }
        var seekValue by remember { mutableFloatStateOf(0f) }
        var speed by remember { mutableFloatStateOf(1f) }
        var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
        var rotated by remember { mutableStateOf(false) }
        var hd by remember { mutableStateOf(false) }
        var showPlayer by remember { mutableStateOf(false) }
        var fullScreen by remember { mutableStateOf(false) }
        var landscape by remember { mutableStateOf(false) }
        var autoRotate by remember { mutableStateOf(false) }
        val context = LocalContext.current

        LaunchedEffect(controller) {
            while (true) {
                controller?.let {
                    if (!dragging) position = it.currentPosition.coerceAtLeast(0L)
                    duration = it.duration.takeIf { d -> d > 0 } ?: 0L
                    selected = items.firstOrNull { e -> e.uri.toString() == it.currentMediaItem?.localConfiguration?.uri?.toString() } ?: selected
                }
                delay(400)
            }
        }

        MaterialTheme(colorScheme = darkColorScheme(primary = Orange, background = Ink, surface = Panel)) {
            Column(Modifier.fillMaxSize().background(Ink).padding(horizontal = 14.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("MEDIA PLAYER PRO", color = Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                        Text("مشغل الوسائط", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    IconButton(onClick = onLoad) { Icon(Icons.Default.Refresh, "تحديث", tint = Color.White) }
                }

                if (showPlayer && selected?.isVideo == true && controller != null) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.Black), modifier = Modifier.fillMaxWidth().then(if (fullScreen) Modifier.weight(1f) else Modifier)) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().then(if (fullScreen) Modifier.heightIn(min = 260.dp).fillMaxHeight() else Modifier.height(220.dp)),
                            factory = { ctx -> PlayerView(ctx).apply {
                                player = controller
                                useController = false
                                resizeMode = resizeMode
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                                keepScreenOn = true
                            } },
                            update = { view ->
                                view.player = controller
                                view.resizeMode = resizeMode
                                view.rotation = 0f
                            }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(selected?.title ?: "الفيديو", color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = onPip) { Icon(Icons.Default.PictureInPictureAlt, "نافذة عائمة", tint = Orange) }
                        IconButton(onClick = { fullScreen = !fullScreen; applyImmersive(fullScreen) }) { Icon(if (fullScreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, "ملء الشاشة", tint = Orange) }
                        IconButton(onClick = { landscape = !landscape; requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }) { Icon(Icons.Default.ScreenRotation, "تدوير الشاشة", tint = Color.White) }
                        IconButton(onClick = { showPlayer = false; fullScreen = false; applyImmersive(false) }) { Icon(Icons.Default.Close, "إغلاق", tint = Muted) }
                    }
                    Slider(
                        value = if (dragging) seekValue else if (duration > 0) position.toFloat().coerceIn(0f, duration.toFloat()) else 0f,
                        onValueChange = { dragging = true; seekValue = it },
                        onValueChangeFinished = { controller.seekTo(seekValue.toLong()); dragging = false },
                        valueRange = 0f..(duration.coerceAtLeast(1L).toFloat()),
                        colors = SliderDefaults.colors(thumbColor = Orange, activeTrackColor = Orange)
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(timeText(position), color = Muted, fontSize = 11.sp)
                        Text(timeText(duration), color = Muted, fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { controller.seekTo((controller.currentPosition - 10000).coerceAtLeast(0)) }) { Icon(Icons.Default.Replay10, "رجوع 10 ثوان", tint = Color.White) }
                        IconButton(onClick = { if (controller.isPlaying) controller.pause() else controller.play() }) {
                            Icon(if (controller.isPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle, "تشغيل وإيقاف", tint = Orange, modifier = Modifier.size(42.dp))
                        }
                        IconButton(onClick = { controller.seekTo((controller.currentPosition + 10000).coerceAtMost(duration)) }) { Icon(Icons.Default.Forward10, "تقديم 10 ثوان", tint = Color.White) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            speed = when (speed) { 0.5f -> 0.75f; 0.75f -> 1f; 1f -> 1.25f; 1.25f -> 1.5f; 1.5f -> 2f; else -> 0.5f }
                            controller.setPlaybackSpeed(speed)
                        }) { Text("السرعة ${speed}x", color = Orange) }
                        TextButton(onClick = {
                            resizeMode = when (resizeMode) {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        }) { Text(if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT) "ملاءمة" else if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) "قص/تكبير" else "ملء", color = Color.White) }
                        TextButton(onClick = {
                            autoRotate = !autoRotate
                            requestedOrientation = if (autoRotate) ActivityInfo.SCREEN_ORIENTATION_SENSOR else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        }) { Text(if (autoRotate) "التدوير التلقائي: يعمل" else "التدوير التلقائي: متوقف", color = if (autoRotate) Orange else Color.White) }
                        TextButton(onClick = {
                            hd = !hd
                            val builder = controller.trackSelectionParameters.buildUpon()
                            if (hd) builder.setMaxVideoSize(3840, 2160) else builder.setMaxVideoSizeSd()
                            controller.trackSelectionParameters = builder.build()
                        }) { Text(if (hd) "HD: تشغيل" else "HD", color = Orange) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { fullScreen = !fullScreen; applyImmersive(fullScreen) }) { Text("تكبير الشاشة", color = Color.White) }
                        TextButton(onClick = { resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT }) { Text("إظهار كامل الإطار", color = Color.White) }
                        TextButton(onClick = onPip) { Text("نافذة عائمة", color = Orange) }
                    }
                }

                if (!fullScreen) Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(13.dp)) {
                        Text("مكتبة الوسائط", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("${items.count { it.isVideo }} فيديو • ${items.count { !it.isVideo && !it.isImage }} صوت • ${items.count { it.isImage }} صورة", color = Muted, fontSize = 12.sp)
                        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("ابحث عن ملف أو مجلد…") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(12.dp))
                    }
                }
                if (!fullScreen && Build.VERSION.SDK_INT >= 33 && !videoPermissionGranted) {
                    Row(Modifier.fillMaxWidth().background(Color(0xFF39291E), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("إذن الفيديو غير مفعّل؛ قد لا تظهر مقاطعك.", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = onPermission) { Text("السماح بالفيديو", color = Orange) }
                    }
                }
                if (!fullScreen) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    listOf("الكل", "الفيديو", "الموسيقى", "الصور").forEach { name ->
                        FilterChip(selected = tab == name, onClick = { tab = name }, label = { Text(name) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Orange, selectedLabelColor = Color.Black, labelColor = Color.White))
                    }
                }
                val filtered = items.filter { (tab == "الكل" || (tab == "الفيديو" && it.isVideo) || (tab == "الموسيقى" && !it.isVideo && !it.isImage) || (tab == "الصور" && it.isImage)) && (query.isBlank() || it.title.contains(query, true) || it.folder.contains(query, true)) }
                if (fullScreen) {
                    Spacer(Modifier.height(4.dp))
                } else if (!permissionGranted) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("اسمح بالوصول إلى ملفات الصوت والفيديو", color = Color.White)
                            Button(onClick = onPermission) { Text("منح الإذن") }
                        }
                    }
                } else if (filtered.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.VideoLibrary, null, tint = Orange, modifier = Modifier.size(42.dp))
                            Text("لا توجد ملفات في هذا التصنيف", color = Color.White)
                            TextButton(onClick = onLoad) { Text("تحديث المكتبة", color = Orange) }
                        }
                    }
                } else {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(filtered, key = { it.uri.toString() }) { entry ->
                            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(13.dp)).clickable {
                                selected = entry
                                if (!entry.isImage) onPlay(entry)
                                if (entry.isVideo) showPlayer = true
                            }.padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (entry.isVideo) {
                                    VideoThumbnail(entry.uri)
                                } else if (entry.isImage) {
                                    GalleryThumbnail(entry.uri)
                                } else {
                                    Icon(Icons.Default.MusicNote, null, tint = Orange, modifier = Modifier.size(42.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(entry.folder, color = Muted, fontSize = 11.sp)
                                }
                                Text(timeText(entry.duration), color = Muted, fontSize = 11.sp)
                                if (!entry.isImage) IconButton(onClick = { selected = entry; onPlay(entry); if (entry.isVideo) showPlayer = true }) { Icon(Icons.Default.PlayArrow, null, tint = Orange) }
                            }
                        }
                    }
                }
                if (selected?.isImage == true && !fullScreen) {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            GalleryPreview(selected!!.uri)
                            Text(selected!!.title, color = Color.White, modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else if (selected != null && (!showPlayer || selected?.isVideo != true)) {
                    Row(Modifier.fillMaxWidth().background(Color(0xFF292B35), RoundedCornerShape(12.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.GraphicEq, null, tint = Orange)
                        Text(selected?.title ?: "", color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { if (controller?.isPlaying == true) controller.pause() else controller?.play() }) { Icon(if (controller?.isPlaying == true) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Orange) }
                        IconButton(onClick = { controller?.seekToNextMediaItem() }) { Icon(Icons.Default.SkipNext, null, tint = Color.White) }
                    }
                }
            }
        }
    }

    private fun applyImmersive(enabled: Boolean) {
        WindowCompat.setDecorFitsSystemWindows(window, !enabled)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (enabled) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun timeText(ms: Long): String {
        if (ms <= 0) return "00:00"
        val total = ms / 1000
        return "%02d:%02d".format(total / 60, total % 60)
    }
}
