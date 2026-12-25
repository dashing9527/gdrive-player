package com.jackma.driveplayer.data.playback

import android.content.Context
import android.content.SharedPreferences
import com.jackma.driveplayer.data.model.DriveFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class PlaybackProgress(
    val fileId: String,
    val name: String,
    val mimeType: String,
    val size: Long? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastPlayedAt: Long = System.currentTimeMillis()
) {
    val isAudio: Boolean
        get() = DriveFile(fileId, name, mimeType, size).isAudio

    val isVideo: Boolean
        get() = DriveFile(fileId, name, mimeType, size).isVideo

    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val isFinished: Boolean
        get() {
            if (durationMs <= 0L) return false
            val outroMs = try {
                com.jackma.driveplayer.GDrivePlayerApp.instance.settingsStore.settings.value.audioSkipOutroSeconds * 1000L
            } catch (_: Exception) {
                0L
            }
            val threshold = (durationMs - (10_000L + outroMs)).coerceAtLeast((durationMs * 0.90).toLong())
            return positionMs >= threshold
        }

    fun toDriveFile(): DriveFile = DriveFile(
        id = fileId,
        name = name,
        mimeType = mimeType,
        size = size
    )
}

data class LastAudioSession(
    val fileId: String,
    val queue: List<DriveFile>,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: Int = 0,
    val shuffleEnabled: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val folderId: String? = null,
    val folderName: String? = null
) {
    val currentFile: DriveFile?
        get() = queue.firstOrNull { it.id == fileId } ?: queue.firstOrNull()
}

class PlaybackHistoryStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()

    private val _historyFlow = MutableStateFlow<List<PlaybackProgress>>(loadHistory())
    val historyFlow: StateFlow<List<PlaybackProgress>> = _historyFlow.asStateFlow()

    private val _progressMapFlow = MutableStateFlow<Map<String, PlaybackProgress>>(
        _historyFlow.value.associateBy { it.fileId }
    )
    val progressMapFlow: StateFlow<Map<String, PlaybackProgress>> = _progressMapFlow.asStateFlow()

    private val _lastAudioSessionFlow = MutableStateFlow<LastAudioSession?>(loadLastAudioSession())
    val lastAudioSessionFlow: StateFlow<LastAudioSession?> = _lastAudioSessionFlow.asStateFlow()

    fun getResumePosition(fileId: String): Long {
        val entry = _progressMapFlow.value[fileId] ?: return 0L
        if (entry.positionMs < MIN_RESUME_MS) return 0L
        if (entry.durationMs > 0L && entry.positionMs >= entry.durationMs - END_THRESHOLD_MS) {
            return 0L
        }
        return entry.positionMs
    }

    fun saveProgress(
        file: DriveFile,
        positionMs: Long,
        durationMs: Long
    ) {
        if (file.id.isBlank()) return
        val safePos = positionMs.coerceAtLeast(0L)
        val safeDur = durationMs.coerceAtLeast(0L)
        synchronized(lock) {
            val currentList = _historyFlow.value.toMutableList()
            val existing = currentList.firstOrNull { it.fileId == file.id }
            val resolvedDur = if (safeDur > 0L) safeDur else (existing?.durationMs ?: 0L)
            currentList.removeAll { it.fileId == file.id }
            val updated = PlaybackProgress(
                fileId = file.id,
                name = file.name.ifBlank { existing?.name ?: file.id },
                mimeType = file.mimeType.ifBlank { existing?.mimeType ?: "audio/mpeg" },
                size = file.size ?: existing?.size,
                positionMs = safePos,
                durationMs = resolvedDur,
                lastPlayedAt = System.currentTimeMillis()
            )
            currentList.add(0, updated)
            val trimmed = currentList.take(MAX_HISTORY_ITEMS)
            persistHistory(trimmed)
            _historyFlow.value = trimmed
            _progressMapFlow.value = trimmed.associateBy { it.fileId }
        }
    }

    fun updateCurrentAudioProgress(
        fileId: String,
        title: String?,
        positionMs: Long,
        durationMs: Long,
        repeatMode: Int? = null,
        shuffleEnabled: Boolean? = null,
        playbackSpeed: Float? = null
    ) {
        if (fileId.isBlank()) return
        synchronized(lock) {
            val currentSession = _lastAudioSessionFlow.value
            val matchedFile = currentSession?.queue?.firstOrNull { it.id == fileId }
                ?: DriveFile(
                    id = fileId,
                    name = title?.takeIf { it.isNotBlank() } ?: fileId,
                    mimeType = "audio/mpeg"
                )
            saveProgress(matchedFile, positionMs, durationMs)

            if (currentSession != null) {
                val updatedSession = currentSession.copy(
                    fileId = fileId,
                    positionMs = positionMs.coerceAtLeast(0L),
                    durationMs = if (durationMs > 0L) durationMs else currentSession.durationMs,
                    repeatMode = repeatMode ?: currentSession.repeatMode,
                    shuffleEnabled = shuffleEnabled ?: currentSession.shuffleEnabled,
                    playbackSpeed = playbackSpeed ?: currentSession.playbackSpeed
                )
                persistLastAudioSession(updatedSession)
                _lastAudioSessionFlow.value = updatedSession
            }
        }
    }

    fun saveLastAudioSession(
        fileId: String,
        queue: List<DriveFile>,
        positionMs: Long,
        durationMs: Long,
        repeatMode: Int,
        shuffleEnabled: Boolean,
        playbackSpeed: Float,
        folderId: String? = null,
        folderName: String? = null
    ) {
        if (fileId.isBlank() || queue.isEmpty()) return
        synchronized(lock) {
            val prev = _lastAudioSessionFlow.value
            val resolvedFolderId = folderId?.takeIf { it.isNotBlank() && it != "root" }
                ?: prev?.takeIf { it.fileId == fileId }?.folderId
            val resolvedFolderName = folderName?.takeIf { it.isNotBlank() }
                ?: prev?.takeIf { it.fileId == fileId }?.folderName
            val cappedQueue = capQueueAroundCurrent(queue, fileId, MAX_QUEUE_ITEMS)
            val session = LastAudioSession(
                fileId = fileId,
                queue = cappedQueue,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                repeatMode = repeatMode,
                shuffleEnabled = shuffleEnabled,
                playbackSpeed = playbackSpeed,
                folderId = resolvedFolderId,
                folderName = resolvedFolderName
            )
            persistLastAudioSession(session)
            _lastAudioSessionFlow.value = session

            val currentFile = cappedQueue.firstOrNull { it.id == fileId } ?: cappedQueue.first()
            saveProgress(currentFile, positionMs, durationMs)
        }
    }

    fun removeHistoryItem(fileId: String) {
        synchronized(lock) {
            val updated = _historyFlow.value.filterNot { it.fileId == fileId }
            persistHistory(updated)
            _historyFlow.value = updated
            _progressMapFlow.value = updated.associateBy { it.fileId }
        }
    }

    fun clearHistory() {
        synchronized(lock) {
            prefs.edit()
                .remove(KEY_HISTORY)
                .remove(KEY_LAST_AUDIO_SESSION)
                .apply()
            _historyFlow.value = emptyList()
            _progressMapFlow.value = emptyMap()
            _lastAudioSessionFlow.value = null
        }
    }

    private fun capQueueAroundCurrent(
        queue: List<DriveFile>,
        currentId: String,
        maxItems: Int
    ): List<DriveFile> {
        if (queue.size <= maxItems) return queue
        val idx = queue.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        val half = maxItems / 2
        val start = (idx - half).coerceIn(0, (queue.size - maxItems).coerceAtLeast(0))
        return queue.subList(start, (start + maxItems).coerceAtMost(queue.size))
    }

    private fun persistHistory(items: List<PlaybackProgress>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("fileId", item.fileId)
                    put("name", item.name)
                    put("mimeType", item.mimeType)
                    if (item.size != null) put("size", item.size)
                    put("positionMs", item.positionMs)
                    put("durationMs", item.durationMs)
                    put("lastPlayedAt", item.lastPlayedAt)
                }
            )
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    private fun loadHistory(): List<PlaybackProgress> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("fileId")
                    if (id.isBlank()) continue
                    add(
                        PlaybackProgress(
                            fileId = id,
                            name = obj.optString("name", id),
                            mimeType = obj.optString("mimeType", ""),
                            size = if (obj.has("size")) obj.optLong("size") else null,
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            lastPlayedAt = obj.optLong("lastPlayedAt", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.lastPlayedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistLastAudioSession(session: LastAudioSession) {
        val queueArr = JSONArray()
        session.queue.forEach { file ->
            queueArr.put(
                JSONObject().apply {
                    put("id", file.id)
                    put("name", file.name)
                    put("mimeType", file.mimeType)
                    if (file.size != null) put("size", file.size)
                    if (file.modifiedTime != null) put("modifiedTime", file.modifiedTime)
                    if (!file.parentId.isNullOrBlank()) put("parentId", file.parentId)
                }
            )
        }
        val obj = JSONObject().apply {
            put("fileId", session.fileId)
            put("positionMs", session.positionMs)
            put("durationMs", session.durationMs)
            put("repeatMode", session.repeatMode)
            put("shuffleEnabled", session.shuffleEnabled)
            put("playbackSpeed", session.playbackSpeed.toDouble())
            if (!session.folderId.isNullOrBlank()) put("folderId", session.folderId)
            if (!session.folderName.isNullOrBlank()) put("folderName", session.folderName)
            put("queue", queueArr)
        }
        prefs.edit().putString(KEY_LAST_AUDIO_SESSION, obj.toString()).apply()
    }

    private fun loadLastAudioSession(): LastAudioSession? {
        val raw = prefs.getString(KEY_LAST_AUDIO_SESSION, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val fileId = obj.optString("fileId")
            val queueArr = obj.optJSONArray("queue") ?: return null
            val queue = buildList {
                for (i in 0 until queueArr.length()) {
                    val item = queueArr.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    if (id.isBlank()) continue
                    add(
                        DriveFile(
                            id = id,
                            name = item.optString("name", id),
                            mimeType = item.optString("mimeType", "audio/mpeg"),
                            size = if (item.has("size")) item.optLong("size") else null,
                            modifiedTime = item.optString("modifiedTime").takeIf { it.isNotBlank() },
                            parentId = item.optString("parentId").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            if (fileId.isBlank() || queue.isEmpty()) return null
            LastAudioSession(
                fileId = fileId,
                queue = queue,
                positionMs = obj.optLong("positionMs", 0L),
                durationMs = obj.optLong("durationMs", 0L),
                repeatMode = obj.optInt("repeatMode", 0),
                shuffleEnabled = obj.optBoolean("shuffleEnabled", false),
                playbackSpeed = obj.optDouble("playbackSpeed", 1.0).toFloat().coerceIn(0.5f, 3.0f),
                folderId = obj.optString("folderId").takeIf { it.isNotBlank() },
                folderName = obj.optString("folderName").takeIf { it.isNotBlank() }
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "gdrive_player_history"
        private const val KEY_HISTORY = "playback_history_v1"
        private const val KEY_LAST_AUDIO_SESSION = "last_audio_session_v1"
        private const val MAX_HISTORY_ITEMS = 100
        private const val MAX_QUEUE_ITEMS = 5000
        private const val MIN_RESUME_MS = 2_000L
        private const val END_THRESHOLD_MS = 5_000L
    }
}
