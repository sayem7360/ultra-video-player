package com.ultra.player

import android.app.Application
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore.Video.Media as M
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*

data class Video(val id: Long, val name: String, val folder: String, val duration: Long, val size: Long, val added: Long) {
    val uri: Uri get() = videoUri(id)
}
fun videoUri(id: Long): Uri = ContentUris.withAppendedId(M.EXTERNAL_CONTENT_URI, id)

class VideoModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("ultra", 0)
    var videos by mutableStateOf(emptyList<Video>()); private set
    var favorites by mutableStateOf(prefs.getStringSet("fav", emptySet())!!.toSet()); private set

    var lists by mutableStateOf(readLists()); private set
    private fun readLists() = prefs.getStringSet("lists", emptySet())!!.sorted().associateWith { n ->
        prefs.getString("pl_$n", "")!!.split(",").mapNotNull { it.toLongOrNull() }
    }
    fun setList(name: String, ids: List<Long>?) {
        val names = if (ids == null) lists.keys - name else lists.keys + name
        prefs.edit().putStringSet("lists", names.toSet()).putString("pl_$name", ids?.joinToString(",") ?: "").apply()
        lists = readLists()
    }
    fun clearHistory() {
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith("pos") || it.startsWith("last") }.forEach { edit.remove(it) }
        edit.apply()
    }

    fun load() = viewModelScope.launch {
        videos = withContext(Dispatchers.IO) {
            val out = mutableListOf<Video>()
            val cols = arrayOf(M._ID, M.DISPLAY_NAME, M.BUCKET_DISPLAY_NAME, M.DURATION, M.SIZE, M.DATE_ADDED)
            getApplication<Application>().contentResolver.query(M.EXTERNAL_CONTENT_URI, cols, null, null, null)?.use {
                while (it.moveToNext()) out += Video(it.getLong(0), it.getString(1) ?: "video",
                    it.getString(2) ?: "Storage", it.getLong(3), it.getLong(4), it.getLong(5))
            }
            out
        }
    }
    fun toggleFavorite(id: Long) {
        val key = id.toString()
        favorites = if (key in favorites) favorites - key else favorites + key
        prefs.edit().putStringSet("fav", favorites).apply()
    }
    fun position(id: Long) = prefs.getLong("pos$id", 0)
    fun lastPlayed(id: Long) = prefs.getLong("last$id", 0)
}
