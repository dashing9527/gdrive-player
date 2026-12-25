package com.jackma.driveplayer.data.playback

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AudioBookmark(
    val id: String,
    val fileId: String,
    val fileName: String,
    val bookId: String? = null,
    val positionMs: Long,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

class BookmarkStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _bookmarks = MutableStateFlow(load())
    val bookmarks: StateFlow<List<AudioBookmark>> = _bookmarks.asStateFlow()

    fun addBookmark(
        fileId: String,
        fileName: String,
        bookId: String?,
        positionMs: Long,
        note: String
    ): AudioBookmark {
        val entry = AudioBookmark(
            id = UUID.randomUUID().toString(),
            fileId = fileId,
            fileName = fileName,
            bookId = bookId,
            positionMs = positionMs.coerceAtLeast(0L),
            note = note.trim(),
            createdAt = System.currentTimeMillis()
        )
        synchronized(lock) {
            val updated = (listOf(entry) + _bookmarks.value).take(MAX_BOOKMARKS)
            persist(updated)
            _bookmarks.value = updated
        }
        return entry
    }

    fun deleteBookmark(id: String) {
        synchronized(lock) {
            val updated = _bookmarks.value.filterNot { it.id == id }
            persist(updated)
            _bookmarks.value = updated
        }
    }

    private fun persist(list: List<AudioBookmark>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("fileId", item.fileId)
                    put("fileName", item.fileName)
                    if (!item.bookId.isNullOrBlank()) put("bookId", item.bookId)
                    put("positionMs", item.positionMs)
                    put("note", item.note)
                    put("createdAt", item.createdAt)
                }
            )
        }
        prefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    private fun load(): List<AudioBookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val fileId = obj.optString("fileId")
                    if (id.isBlank() || fileId.isBlank()) continue
                    add(
                        AudioBookmark(
                            id = id,
                            fileId = fileId,
                            fileName = obj.optString("fileName", fileId),
                            bookId = obj.optString("bookId").takeIf { it.isNotBlank() },
                            positionMs = obj.optLong("positionMs", 0L),
                            note = obj.optString("note", ""),
                            createdAt = obj.optLong("createdAt", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.createdAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val PREFS_NAME = "gdrive_player_bookmarks"
        private const val KEY_BOOKMARKS = "bookmarks_v1"
        private const val MAX_BOOKMARKS = 300
    }
}
