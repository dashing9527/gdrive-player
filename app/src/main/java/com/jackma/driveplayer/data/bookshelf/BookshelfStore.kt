package com.jackma.driveplayer.data.bookshelf

import android.content.Context
import android.content.SharedPreferences
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.playback.ChapterUtils
import com.jackma.driveplayer.data.settings.VinylCoverSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class BookEntry(
    val folderId: String,
    val title: String,
    val coverUrl: String? = null,
    val currentFileId: String? = null,
    val currentEpisodeName: String? = null,
    val currentEpisodeIndex: Int = 0,
    val totalEpisodes: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastPlayedAt: Long = System.currentTimeMillis(),
    val episodes: List<DriveFile> = emptyList(),
    val coverSourceOverride: VinylCoverSource? = null,
    val coverFolderId: String? = null,
    val coverFolderName: String? = null,
    val coverRandomCount: Int? = null
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Manages the Audiobook Bookshelf: each Drive folder containing audio episodes is stored
 * as an independent Book with its own playback progress, cover, and naturally sorted episode list.
 */
class BookshelfStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _books = MutableStateFlow(load())
    val books: StateFlow<List<BookEntry>> = _books.asStateFlow()
    private var lastProgressPersistMs: Long = 0L

    fun upsertBook(
        folderId: String,
        title: String,
        episodes: List<DriveFile>,
        coverUrl: String? = null,
        replaceAll: Boolean = false
    ): BookEntry? {
        if (folderId.isBlank() || episodes.isEmpty()) return null
        synchronized(lock) {
            val list = _books.value.toMutableList()
            val existing = list.firstOrNull { it.folderId == folderId }
            list.removeAll { it.folderId == folderId }

            // When replaceAll=true (full folder scan/expansion), drop cloud-deleted chapters;
            // when replaceAll=false (partial page browse), merge so page 1 never shrinks a book.
            val mergedById = LinkedHashMap<String, DriveFile>()
            if (!replaceAll) {
                existing?.episodes?.forEach { mergedById[it.id] = it }
            }
            episodes.forEach { mergedById[it.id] = it }
            val sorted = ChapterUtils.sortNaturally(mergedById.values.toList())

            val keptExistingCurrent = existing?.currentFileId?.takeIf { id -> sorted.any { it.id == id } }
            val resolvedFileId = keptExistingCurrent ?: sorted.first().id
            val resolvedIndex = sorted.indexOfFirst { it.id == resolvedFileId }.coerceAtLeast(0)
            val resolvedName = sorted.getOrNull(resolvedIndex)?.name ?: existing?.currentEpisodeName
            val resetDeletedProgress = existing != null && keptExistingCurrent == null

            val updated = BookEntry(
                folderId = folderId,
                title = title.ifBlank { existing?.title ?: "未命名书籍" },
                coverUrl = coverUrl ?: existing?.coverUrl,
                currentFileId = resolvedFileId,
                currentEpisodeName = resolvedName,
                currentEpisodeIndex = resolvedIndex,
                totalEpisodes = sorted.size,
                positionMs = if (resetDeletedProgress) 0L else (existing?.positionMs ?: 0L),
                durationMs = if (resetDeletedProgress) 0L else (existing?.durationMs ?: 0L),
                lastPlayedAt = existing?.lastPlayedAt ?: System.currentTimeMillis(),
                episodes = sorted.take(MAX_EPISODES_PER_BOOK),
                coverSourceOverride = existing?.coverSourceOverride,
                coverFolderId = existing?.coverFolderId,
                coverFolderName = existing?.coverFolderName,
                coverRandomCount = existing?.coverRandomCount
            )
            list.add(0, updated)
            val ordered = list.sortedByDescending { it.lastPlayedAt }.take(MAX_BOOKS)
            persist(ordered)
            _books.value = ordered
            return updated
        }
    }

    fun updateBookProgress(
        folderId: String?,
        fileId: String,
        episodeName: String,
        positionMs: Long,
        durationMs: Long,
        coverUrl: String? = null,
        forcePersist: Boolean = true
    ) {
        if (fileId.isBlank()) return
        synchronized(lock) {
            val list = _books.value.toMutableList()
            // Never corrupt an unrelated book with a stale folderId: verify fileId belongs to
            // that book first; otherwise resolve strictly by fileId membership.
            val byFolder = if (!folderId.isNullOrBlank()) {
                list.firstOrNull { book ->
                    book.folderId == folderId &&
                        (book.currentFileId == fileId || book.episodes.any { it.id == fileId })
                }
            } else {
                null
            }
            val target = byFolder ?: list.firstOrNull { book ->
                book.currentFileId == fileId || book.episodes.any { it.id == fileId }
            } ?: return

            val episodeChanged = target.currentFileId != fileId
            list.removeAll { it.folderId == target.folderId }
            val idx = target.episodes.indexOfFirst { it.id == fileId }
                .takeIf { it >= 0 } ?: target.currentEpisodeIndex
            val updated = target.copy(
                coverUrl = coverUrl ?: target.coverUrl,
                currentFileId = fileId,
                currentEpisodeName = episodeName.ifBlank { target.currentEpisodeName },
                currentEpisodeIndex = idx,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = if (durationMs > 0L) durationMs else target.durationMs,
                lastPlayedAt = System.currentTimeMillis()
            )
            list.add(0, updated)
            _books.value = list
            val now = System.currentTimeMillis()
            if (forcePersist || episodeChanged || now - lastProgressPersistMs >= PROGRESS_PERSIST_THROTTLE_MS) {
                lastProgressPersistMs = now
                persist(list)
            }
        }
    }

    fun updateBookCoverConfig(
        folderId: String,
        sourceOverride: VinylCoverSource?,
        coverFolderId: String?,
        coverFolderName: String?,
        randomCount: Int?
    ) {
        synchronized(lock) {
            val updated = _books.value.map { book ->
                if (book.folderId == folderId) {
                    book.copy(
                        coverSourceOverride = sourceOverride,
                        coverFolderId = coverFolderId?.takeIf { it.isNotBlank() },
                        coverFolderName = coverFolderName?.takeIf { it.isNotBlank() },
                        coverRandomCount = randomCount
                    )
                } else {
                    book
                }
            }
            persist(updated)
            _books.value = updated
        }
    }

    fun removeBook(folderId: String) {
        synchronized(lock) {
            val updated = _books.value.filterNot { it.folderId == folderId }
            persist(updated)
            _books.value = updated
        }
    }

    fun findBookByFileId(fileId: String): BookEntry? {
        return _books.value.firstOrNull { book ->
            book.currentFileId == fileId || book.episodes.any { it.id == fileId }
        }
    }

    private fun persist(books: List<BookEntry>) {
        val arr = JSONArray()
        books.forEach { book ->
            val epsArr = JSONArray()
            book.episodes.forEach { ep ->
                epsArr.put(
                    JSONObject().apply {
                        put("id", ep.id)
                        put("name", ep.name)
                        put("mimeType", ep.mimeType)
                        if (ep.size != null) put("size", ep.size)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("folderId", book.folderId)
                    put("title", book.title)
                    if (!book.coverUrl.isNullOrBlank()) put("coverUrl", book.coverUrl)
                    if (!book.currentFileId.isNullOrBlank()) put("currentFileId", book.currentFileId)
                    if (!book.currentEpisodeName.isNullOrBlank()) put("currentEpisodeName", book.currentEpisodeName)
                    put("currentEpisodeIndex", book.currentEpisodeIndex)
                    put("totalEpisodes", book.totalEpisodes)
                    put("positionMs", book.positionMs)
                    put("durationMs", book.durationMs)
                    put("lastPlayedAt", book.lastPlayedAt)
                    put("episodes", epsArr)
                    if (book.coverSourceOverride != null) put("coverSourceOverride", book.coverSourceOverride.name)
                    if (!book.coverFolderId.isNullOrBlank()) put("coverFolderId", book.coverFolderId)
                    if (!book.coverFolderName.isNullOrBlank()) put("coverFolderName", book.coverFolderName)
                    if (book.coverRandomCount != null) put("coverRandomCount", book.coverRandomCount)
                }
            )
        }
        prefs.edit().putString(KEY_BOOKS, arr.toString()).apply()
    }

    private fun load(): List<BookEntry> {
        val raw = prefs.getString(KEY_BOOKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val folderId = obj.optString("folderId")
                    if (folderId.isBlank()) continue
                    val epsArr = obj.optJSONArray("episodes")
                    val episodes = buildList {
                        if (epsArr != null) {
                            for (j in 0 until epsArr.length()) {
                                val epObj = epsArr.optJSONObject(j) ?: continue
                                val id = epObj.optString("id")
                                if (id.isBlank()) continue
                                add(
                                    DriveFile(
                                        id = id,
                                        name = epObj.optString("name", id),
                                        mimeType = epObj.optString("mimeType", "audio/mpeg"),
                                        size = if (epObj.has("size")) epObj.optLong("size") else null
                                    )
                                )
                            }
                        }
                    }
                    add(
                        BookEntry(
                            folderId = folderId,
                            title = obj.optString("title", "未命名书籍"),
                            coverUrl = obj.optString("coverUrl").takeIf { it.isNotBlank() },
                            currentFileId = obj.optString("currentFileId").takeIf { it.isNotBlank() },
                            currentEpisodeName = obj.optString("currentEpisodeName").takeIf { it.isNotBlank() },
                            currentEpisodeIndex = obj.optInt("currentEpisodeIndex", 0),
                            totalEpisodes = obj.optInt("totalEpisodes", episodes.size),
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            lastPlayedAt = obj.optLong("lastPlayedAt", 0L),
                            episodes = episodes,
                            coverSourceOverride = obj.optString("coverSourceOverride")
                                .takeIf { it.isNotBlank() }
                                ?.let { raw -> VinylCoverSource.entries.firstOrNull { it.name == raw } },
                            coverFolderId = obj.optString("coverFolderId").takeIf { it.isNotBlank() },
                            coverFolderName = obj.optString("coverFolderName").takeIf { it.isNotBlank() },
                            coverRandomCount = if (obj.has("coverRandomCount")) obj.optInt("coverRandomCount") else null
                        )
                    )
                }
            }.sortedByDescending { it.lastPlayedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val PREFS_NAME = "gdrive_player_bookshelf"
        private const val KEY_BOOKS = "bookshelf_v1"
        private const val MAX_BOOKS = 50
        private const val MAX_EPISODES_PER_BOOK = 5000
        private const val PROGRESS_PERSIST_THROTTLE_MS = 10_000L
    }
}
