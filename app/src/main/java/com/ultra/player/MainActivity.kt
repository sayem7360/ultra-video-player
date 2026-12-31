package com.ultra.player

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ultra", 0)
        bangla = prefs.getBoolean("bangla", false)
        light = prefs.getBoolean("light", false)
        setContent {
            MaterialTheme(if (light) lightColorScheme() else darkColorScheme(primary = Color(0xFFB388FF), background = Color.Black, surface = Color.Black)) {
                Surface(Modifier.fillMaxSize()) { Home() }
            }
        }
    }
}

@Composable
fun Home(model: VideoModel = viewModel()) {
    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(context.checkSelfPermission(permission) == 0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; if (it) model.load() }
    val delete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) model.load()
    }
    var refresh by remember { mutableIntStateOf(0) }
    val player = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++; model.load() }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableIntStateOf(0) }
    var folder by remember { mutableStateOf<String?>(null) }
    var playlist by remember { mutableStateOf<String?>(null) }
    var settings by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<Pair<String, Video>?>(null) }
    BackHandler(playlist != null) { playlist = null }
    LaunchedEffect(Unit) { if (granted) model.load() else ask.launch(permission) }
    BackHandler(folder != null) { folder = null }

    if (!granted) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("Video permission is needed")
            Button({ ask.launch(permission) }) { Text("Allow") }
        }
        return
    }
    val sorts = listOf("Date", "Name", "Duration", "Size")
    val found = model.videos.filter { it.name.contains(query, true) }
    val sorted = when (sort) {
        1 -> found.sortedBy { it.name.lowercase() }
        2 -> found.sortedByDescending { it.duration }
        3 -> found.sortedByDescending { it.size }
        else -> found.sortedByDescending { it.added }
    }
    val shown = remember(sorted, tab, folder, playlist, model.lists, model.favorites, refresh) {
        when (tab) {
            1 -> sorted.filter { it.folder == folder }
            2 -> sorted.filter { it.id.toString() in model.favorites }
            3 -> sorted.filter { model.lastPlayed(it.id) > 0 }.sortedByDescending { model.lastPlayed(it.id) }
            4 -> model.lists[playlist].orEmpty().mapNotNull { id -> found.find { it.id == id } }
            else -> sorted
        }
    }
    if (settings) SettingsDialog(model) { settings = false; refresh++ }
    if (creating) NameDialog(tr("New playlist", "নতুন প্লেলিস্ট"), "", { creating = false }) {
        model.setList(it, model.lists[it].orEmpty()); creating = false
    }
    Dialogs(action, model) { action = null }
    Scaffold(bottomBar = {
        NavigationBar {
            listOf(tr("All", "সব") to Icons.Default.Home, tr("Folders", "ফোল্ডার") to Icons.Default.Menu,
                tr("Liked", "পছন্দ") to Icons.Default.Favorite, tr("Recent", "সাম্প্রতিক") to Icons.Default.PlayArrow,
                tr("Lists", "লিস্ট") to Icons.Default.Add).forEachIndexed { i, item ->
                NavigationBarItem(tab == i, { tab = i; folder = null; playlist = null }, { Icon(item.second, null) }, label = { Text(item.first) })
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(8.dp),
                placeholder = { Text(tr("Search videos", "ভিডিও খুঁজুন")) }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton({ sort = (sort + 1) % 4 }) { Text("Sort: ${sorts[sort]}") }
                Spacer(Modifier.weight(1f))
                IconButton({ model.load() }) { Icon(Icons.Default.Refresh, "Refresh") }
                IconButton({ settings = true }) { Icon(Icons.Default.Settings, "Settings") }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                if (tab == 1 && folder == null) {
                    items(found.groupBy { it.folder }.toList()) { (name, list) ->
                        ListItem({ Text(name) }, Modifier.clickable { folder = name }, supportingContent = { Text("${list.size} videos") })
                    }
                } else if (tab == 4 && playlist == null) {
                    item { TextButton({ creating = true }) { Text(tr("New playlist", "নতুন প্লেলিস্ট")) } }
                    items(model.lists.keys.toList()) { name ->
                        ListItem({ Text(name) }, Modifier.clickable { playlist = name },
                            supportingContent = { Text("${model.lists[name]?.size ?: 0}") },
                            trailingContent = { IconButton({ model.setList(name, null) }) { Icon(Icons.Default.Delete, "Delete") } })
                    }
                } else if (shown.isEmpty()) {
                    item { Text(tr("No videos here", "কোনো ভিডিও নেই"), Modifier.padding(32.dp)) }
                } else items(shown, key = { it.id }) { video ->
                    VideoRow(video, model, playlist, onAction = { kind ->
                        val name = playlist
                        if (name == null || (kind != "remove" && kind != "up")) action = kind to video
                        else {
                            val ids = model.lists[name].orEmpty().toMutableList()
                            val at = ids.indexOf(video.id)
                            if (kind == "remove") ids.removeAt(at)
                            else if (at > 0) java.util.Collections.swap(ids, at, at - 1)
                            model.setList(name, ids)
                        }
                    }, onPlay = {
                        player.launch(Intent(context, PlayerActivity::class.java)
                            .putExtra("ids", shown.map { it.id }.toLongArray()).putExtra("index", shown.indexOf(video)))
                    }, onDelete = {
                        val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(video.uri))
                        delete.launch(IntentSenderRequest.Builder(request.intentSender).build())
                    })
                }
            }
        }
    }
}

@Composable
private fun Dialogs(action: Pair<String, Video>?, model: VideoModel, close: () -> Unit) {
    val (kind, video) = action ?: return
    when (kind) {
        "rename" -> RenameDialog(video, model, close)
        "edit" -> EditDialog(video, model, close)
        "list" -> PickListDialog(video, model, close)
    }
}

@Composable
fun VideoRow(video: Video, model: VideoModel, playlist: String?, onAction: (String) -> Unit, onPlay: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val thumb by produceState<Bitmap?>(null, video.id) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(video.uri, Size(320, 180), null) }.getOrNull()
        }
    }
    val length = DateUtils.formatElapsedTime(video.duration / 1000)
    val size = Formatter.formatFileSize(context, video.size)
    val favorite = video.id.toString() in model.favorites
    Row(Modifier.clickable(onClick = onPlay).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(112.dp, 63.dp).background(Color.DarkGray)) {
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(video.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("$length • $size", style = MaterialTheme.typography.bodySmall)
        }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
            DropdownMenu(menu, { menu = false }) {
                @Composable fun entry(label: String, action: () -> Unit) =
                    DropdownMenuItem({ Text(label) }, { menu = false; action() })
                entry(tr("Play", "চালান"), onPlay)
                entry(tr("Add to playlist", "প্লেলিস্টে যোগ")) { onAction("list") }
                entry(tr("Edit", "এডিট")) { onAction("edit") }
                entry(tr("Rename", "নাম বদলান")) { onAction("rename") }
                if (playlist != null) {
                    entry(tr("Move up", "উপরে নিন")) { onAction("up") }
                    entry(tr("Remove from list", "লিস্ট থেকে সরান")) { onAction("remove") }
                }
                entry(if (favorite) tr("Unlike", "পছন্দ থেকে সরান") else tr("Like", "পছন্দ করুন")) { model.toggleFavorite(video.id) }
                entry(tr("Share", "শেয়ার")) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/*")
                        .putExtra(Intent.EXTRA_STREAM, video.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
                }
                entry(tr("Info", "তথ্য")) { info = true }
                entry(tr("Delete", "ডিলিট"), onDelete)
            }
        }
    }
    if (info) AlertDialog({ info = false }, { TextButton({ info = false }) { Text("OK") } },
        title = { Text(video.name) }, text = { Text("Folder: ${video.folder}\nDuration: $length\nSize: $size") })
}
