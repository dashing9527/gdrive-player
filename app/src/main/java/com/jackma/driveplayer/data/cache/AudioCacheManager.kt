package com.jackma.driveplayer.data.cache

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.drive.DriveRepository
import com.jackma.driveplayer.data.model.DriveFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

data class CachedAudioItem(
    val fileId: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val cachedAt: Long
)

/**
 * Local offline cache for Google Drive audio episodes.
 * Stored in app-private `filesDir/audio_cache` (no external storage permissions needed).
 * Supports single-episode, next-N, full-book manual caching and cooperative cancellable
 * background auto-precaching with deduplication and automatic LRU eviction.
 */
class AudioCacheManager(
    context: Context,
    private val driveRepository: DriveRepository,
    private val maxCacheBytesProvider: () -> Long
) {
    private val cacheDir = File(context.applicationContext.filesDir, "audio_cache").apply {
        if (!exists()) mkdirs()
    }
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val inFlightIds = mutableSetOf<String>()

    private val _cachedItems = MutableStateFlow(loadMetadata())
    val cachedItems: StateFlow<List<CachedAudioItem>> = _cachedItems.asStateFlow()

    // fileId -> progress [0f..1f]
    private val _activeDownloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, Float>> = _activeDownloads.asStateFlow()

    init {
        cleanupOrphanedTempFiles()
    }

    private fun cleanupOrphanedTempFiles() {
        try {
            cacheDir.listFiles { _, name -> name.endsWith(".tmp") }?.forEach { it.delete() }
        } catch (_: Exception) {
            // Best-effort startup cleanup
        }
    }

    fun isCached(fileId: String): Boolean {
        return getCachedFile(fileId) != null
    }

    fun getCachedFile(fileId: String): File? {
        if (fileId.isBlank()) return null
        val f = fileForId(fileId)
        return if (f.exists() && f.length() > 0L) f else null
    }

    fun getPlaybackUri(fileId: String): Uri {
        val local = getCachedFile(fileId)
        return if (local != null) {
            Uri.fromFile(local)
        } else {
            Uri.parse(driveRepository.mediaDownloadUrl(fileId))
        }
    }

    fun trimToLimit(protectFileId: String = "") {
        enforceSizeLimit(if (protectFileId.isBlank()) emptySet() else setOf(protectFileId))
    }

    fun totalCacheBytes(): Long {
        return _cachedItems.value.sumOf { it.sizeBytes }
    }

    fun cacheTrack(file: DriveFile) {
        if (file.id.isBlank() || isCached(file.id)) return
        scope.launch {
            downloadFileInternal(file, protectIds = setOf(file.id))
        }
    }

    fun cacheTracks(files: List<DriveFile>) {
        val targets = files.filter { it.id.isNotBlank() && !isCached(it.id) }
        if (targets.isEmpty()) return
        scope.launch {
            targets.forEach { file ->
                if (!isCached(file.id)) {
                    downloadFileInternal(file, protectIds = setOf(file.id))
                }
            }
        }
    }

    /**
     * Suspends on Dispatchers.IO to cache a single episode cooperatively.
     * Supports immediate cancellation (via coroutine cancellation or [shouldContinue] returning
     * false, e.g. Wi-Fi dropped), skips already-cached or in-flight files without duplicating
     * downloads, and protects [protectFileId] from LRU eviction.
     *
     * @return true if the file is now cached (or already cached/in-flight), false on transient failure.
     */
    suspend fun precacheTrackSuspending(
        file: DriveFile,
        protectFileId: String = "",
        shouldContinue: () -> Boolean = { true }
    ): Boolean = withContext(Dispatchers.IO) {
        if (file.id.isBlank()) return@withContext false
        if (isCached(file.id)) return@withContext true
        if (!shouldContinue() || !currentCoroutineContext().isActive) return@withContext false
        val protectIds = buildSet {
            add(file.id)
            if (protectFileId.isNotBlank()) add(protectFileId)
        }
        downloadFileInternal(
            file = file,
            protectIds = protectIds,
            shouldContinue = shouldContinue
        )
    }

    fun deleteCached(fileId: String) {
        synchronized(lock) {
            fileForId(fileId).delete()
            val updated = _cachedItems.value.filterNot { it.fileId == fileId }
            persistMetadata(updated)
            _cachedItems.value = updated
        }
    }

    fun clearAllCache() {
        synchronized(lock) {
            cacheDir.listFiles()?.forEach { it.delete() }
            prefs.edit().remove(KEY_ITEMS).apply()
            _cachedItems.value = emptyList()
        }
    }

    private suspend fun downloadFileInternal(
        file: DriveFile,
        protectIds: Set<String> = setOf(file.id),
        shouldContinue: () -> Boolean = { true }
    ): Boolean {
        if (isCached(file.id)) return true
        synchronized(lock) {
            if (file.id in inFlightIds) return true
            inFlightIds.add(file.id)
        }

        val targetFile = fileForId(file.id)
        val tempFile = File(cacheDir, "${safeName(file.id)}.tmp")
        _activeDownloads.update { it + (file.id to 0f) }

        val call = driveRepository.authorizedHttpClient.newCall(
            Request.Builder()
                .url(driveRepository.mediaDownloadUrl(file.id))
                .get()
                .build()
        )
        val finished = AtomicBoolean(false)
        val ctx = currentCoroutineContext()

        return try {
            if (!ctx.isActive || !shouldContinue()) return false
            coroutineScope {
                // Child coroutine suspends on awaitCancellation(); when parent is cancelled
                // during DNS/connect/headers OR body read, call.cancel() fires immediately.
                val cancelWatcher = launch(Dispatchers.Default) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (!finished.get()) {
                            call.cancel()
                        }
                    }
                }
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            tempFile.delete()
                            return@coroutineScope false
                        }
                        val body = response.body ?: return@coroutineScope false
                        val totalLength = body.contentLength().takeIf { it > 0L } ?: (file.size ?: -1L)
                        var copied = 0L
                        var bytesSinceCheck = 0L
                        val buffer = ByteArray(16 * 1024)
                        body.byteStream().use { input ->
                            FileOutputStream(tempFile).use { output ->
                                while (true) {
                                    if (!ctx.isActive) {
                                        call.cancel()
                                        tempFile.delete()
                                        return@coroutineScope false
                                    }
                                    if (bytesSinceCheck >= NETWORK_CHECK_INTERVAL_BYTES) {
                                        bytesSinceCheck = 0L
                                        if (!shouldContinue()) {
                                            call.cancel()
                                            tempFile.delete()
                                            return@coroutineScope false
                                        }
                                    }
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    copied += read
                                    bytesSinceCheck += read
                                    if (totalLength > 0L) {
                                        val pct = (copied.toFloat() / totalLength.toFloat()).coerceIn(0f, 0.99f)
                                        _activeDownloads.update { it + (file.id to pct) }
                                    }
                                }
                                output.flush()
                            }
                        }
                        val isComplete = copied > 0L && (totalLength <= 0L || copied >= totalLength)
                        if (isComplete && ctx.isActive && shouldContinue()) {
                            if (targetFile.exists()) targetFile.delete()
                            if (tempFile.renameTo(targetFile)) {
                                recordCachedItem(
                                    CachedAudioItem(
                                        fileId = file.id,
                                        name = file.name,
                                        mimeType = file.mimeType.ifBlank { "audio/mpeg" },
                                        sizeBytes = targetFile.length(),
                                        cachedAt = System.currentTimeMillis()
                                    )
                                )
                                enforceSizeLimit(protectedIds = protectIds)
                                true
                            } else {
                                tempFile.delete()
                                false
                            }
                        } else {
                            tempFile.delete()
                            false
                        }
                    }
                } finally {
                    finished.set(true)
                    cancelWatcher.cancel()
                }
            }
        } catch (ce: CancellationException) {
            finished.set(true)
            call.cancel()
            tempFile.delete()
            throw ce
        } catch (_: Exception) {
            tempFile.delete()
            false
        } finally {
            finished.set(true)
            synchronized(lock) {
                inFlightIds.remove(file.id)
            }
            _activeDownloads.update { it - file.id }
        }
    }

    private fun recordCachedItem(item: CachedAudioItem) {
        synchronized(lock) {
            val list = _cachedItems.value.filterNot { it.fileId == item.fileId }.toMutableList()
            list.add(0, item)
            persistMetadata(list)
            _cachedItems.value = list
        }
    }

    private fun enforceSizeLimit(protectedIds: Set<String>) {
        val maxBytes = maxCacheBytesProvider().coerceAtLeast(100L * 1024L * 1024L)
        val activePlayingId = try {
            GDrivePlayerApp.instance.liveAudioState.value.currentFileId
        } catch (_: Exception) {
            ""
        }
        val effectiveProtected = if (activePlayingId.isNotBlank()) {
            protectedIds + activePlayingId
        } else {
            protectedIds
        }
        synchronized(lock) {
            var currentTotal = _cachedItems.value.sumOf { it.sizeBytes }
            if (currentTotal <= maxBytes) return
            // Evict oldest items first while keeping protected active/just-cached items
            val mutable = _cachedItems.value.toMutableList()
            val byOldest = mutable.sortedBy { it.cachedAt }
            for (candidate in byOldest) {
                if (currentTotal <= maxBytes) break
                if (candidate.fileId in effectiveProtected) continue
                fileForId(candidate.fileId).delete()
                mutable.removeAll { it.fileId == candidate.fileId }
                currentTotal -= candidate.sizeBytes
            }
            persistMetadata(mutable)
            _cachedItems.value = mutable
        }
    }

    private fun fileForId(fileId: String): File = File(cacheDir, "${safeName(fileId)}.cache")

    private fun safeName(fileId: String): String =
        fileId.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun persistMetadata(items: List<CachedAudioItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("fileId", item.fileId)
                    put("name", item.name)
                    put("mimeType", item.mimeType)
                    put("sizeBytes", item.sizeBytes)
                    put("cachedAt", item.cachedAt)
                }
            )
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    private fun loadMetadata(): List<CachedAudioItem> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("fileId")
                    if (id.isBlank()) continue
                    val localFile = fileForId(id)
                    if (!localFile.exists() || localFile.length() <= 0L) continue
                    add(
                        CachedAudioItem(
                            fileId = id,
                            name = obj.optString("name", id),
                            mimeType = obj.optString("mimeType", "audio/mpeg"),
                            sizeBytes = localFile.length(),
                            cachedAt = obj.optLong("cachedAt", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.cachedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val PREFS_NAME = "gdrive_player_audio_cache"
        private const val KEY_ITEMS = "cached_audio_items_v1"
        private const val NETWORK_CHECK_INTERVAL_BYTES = 256L * 1024L
    }
}
