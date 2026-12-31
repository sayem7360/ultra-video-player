package com.ultra.player

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.*
import androidx.media3.transformer.Composition
import kotlinx.coroutines.delay
import java.io.File

var bangla by mutableStateOf(false)
var light by mutableStateOf(false)
fun tr(en: String, bn: String) = if (bangla) bn else en

@Composable
fun Choice(label: String, on: Boolean, change: (Boolean) -> Unit) {
    Row { Checkbox(on, change); Text(label, Modifier.padding(top = 12.dp)) }
}

@Composable
fun SettingsDialog(model: VideoModel, close: () -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("ultra", 0)
    var resume by remember { mutableStateOf(prefs.getBoolean("resume", true)) }
    var speed by remember { mutableFloatStateOf(prefs.getFloat("speed", 1f)) }
    AlertDialog(close, { TextButton(close) { Text("OK") } }, title = { Text(tr("Settings", "সেটিংস")) }, text = {
        Column {
            Choice("বাংলা", bangla) { bangla = it; prefs.edit().putBoolean("bangla", it).apply() }
            Choice(tr("Light theme", "লাইট থিম"), light) { light = it; prefs.edit().putBoolean("light", it).apply() }
            Choice(tr("Auto resume", "আগের জায়গা থেকে চালু"), resume) { resume = it; prefs.edit().putBoolean("resume", it).apply() }
            TextButton({
                speed = if (speed >= 2f) 0.5f else speed + 0.25f
                prefs.edit().putFloat("speed", speed).apply()
            }) { Text(tr("Default speed", "ডিফল্ট স্পিড") + ": ${speed}x") }
            TextButton({ model.clearHistory() }) { Text(tr("Clear history", "হিস্ট্রি মুছুন")) }
            Text("Ultra Video Player 2.0. " + tr("Works offline; no data leaves your phone.", "অফলাইনে চলে; কোনো তথ্য বাইরে যায় না।"))
        }
    })
}

@Composable
fun NameDialog(title: String, initial: String, close: () -> Unit, save: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(close, { TextButton({ if (name.isNotBlank()) save(name.trim()) }) { Text("OK") } },
        title = { Text(title) }, text = { OutlinedTextField(name, { name = it }, singleLine = true) })
}

@Composable
fun RenameDialog(video: Video, model: VideoModel, close: () -> Unit) {
    val context = LocalContext.current
    var target by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) runCatching {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, target) }
            context.contentResolver.update(video.uri, values, null, null)
            model.load()
        }
        close()
    }
    NameDialog(tr("Rename", "নাম বদলান"), video.name, close) {
        target = if ('.' in it) it else it + "." + video.name.substringAfterLast('.', "mp4")
        val request = MediaStore.createWriteRequest(context.contentResolver, listOf(video.uri))
        launcher.launch(IntentSenderRequest.Builder(request.intentSender).build())
    }
}

private fun publish(context: Context, file: File, audio: Boolean) {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
        put(MediaStore.MediaColumns.MIME_TYPE, if (audio) "audio/mp4" else "video/mp4")
        put(MediaStore.MediaColumns.RELATIVE_PATH, (if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/UltraPlayer")
    }
    val base = if (audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    val uri = context.contentResolver.insert(base, values)!!
    context.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
}

@Composable
fun EditDialog(video: Video, model: VideoModel, close: () -> Unit) {
    val context = LocalContext.current
    var start by remember { mutableStateOf("0") }
    var end by remember { mutableStateOf("${video.duration / 1000}") }
    var rotate by remember { mutableStateOf(false) }
    var flip by remember { mutableStateOf(false) }
    var audio by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Transformer?>(null) }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    LaunchedEffect(job) {
        val holder = ProgressHolder()
        while (true) {
            val running = job ?: break
            if (running.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) status = "${holder.progress}%"
            delay(300)
        }
    }
    fun export() {
        val from = (start.toLongOrNull() ?: 0) * 1000
        val to = minOf((end.toLongOrNull() ?: 0) * 1000, video.duration)
        if (from < 0 || to <= from) { status = tr("Check the times", "সময় ঠিক করুন"); return }
        val file = File(context.cacheDir, "edit_${System.currentTimeMillis()}." + if (audio) "m4a" else "mp4")
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(to).build()
        val item = EditedMediaItem.Builder(MediaItem.Builder().setUri(video.uri).setClippingConfiguration(clip).build())
        if (audio) item.setRemoveVideo(true)
        else if (rotate || flip) item.setEffects(Effects(emptyList(), listOf(ScaleAndRotateTransformation.Builder()
            .setRotationDegrees(if (rotate) 270f else 0f).setScale(if (flip) -1f else 1f, 1f).build())))
        val transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                job = null
                status = if (runCatching { publish(context, file, audio) }.isSuccess)
                    tr("Saved as a new file", "নতুন ফাইল হিসেবে সেভ হয়েছে") else tr("Save failed", "সেভ হয়নি")
                file.delete()
                model.load()
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                job = null
                status = exportException.errorCodeName
                file.delete()
            }
        }).build()
        job = transformer
        status = "0%"
        transformer.start(item.build(), file.path)
    }
    AlertDialog({ if (job == null) close() },
        { TextButton({ export() }, enabled = job == null) { Text(tr("Save", "সেভ")) } },
        dismissButton = { TextButton(close) { Text(tr("Close", "বন্ধ")) } },
        title = { Text(tr("Edit video", "ভিডিও এডিট")) }, text = {
            Column {
                OutlinedTextField(start, { start = it }, label = { Text(tr("Start (seconds)", "শুরু (সেকেন্ড)")) })
                OutlinedTextField(end, { end = it }, label = { Text(tr("End (seconds)", "শেষ (সেকেন্ড)")) })
                Choice(tr("Rotate 90°", "৯০° ঘোরান"), rotate) { rotate = it }
                Choice(tr("Flip", "উল্টান"), flip) { flip = it }
                Choice(tr("Audio only", "শুধু অডিও"), audio) { audio = it }
                Text(status)
            }
        })
}

@Composable
fun PickListDialog(video: Video, model: VideoModel, close: () -> Unit) {
    AlertDialog(close, { TextButton(close) { Text(tr("Close", "বন্ধ")) } },
        title = { Text(tr("Add to playlist", "প্লেলিস্টে যোগ করুন")) }, text = {
            Column {
                if (model.lists.isEmpty()) Text(tr("Create one in the Lists tab first", "আগে লিস্ট ট্যাবে একটি বানান"))
                model.lists.keys.forEach { name ->
                    ListItem({ Text(name) }, Modifier.clickable {
                        model.setList(name, (model.lists.getValue(name) - video.id) + video.id); close()
                    })
                }
            }
        })
}
