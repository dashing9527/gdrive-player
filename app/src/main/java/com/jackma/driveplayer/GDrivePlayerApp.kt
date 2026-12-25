package com.jackma.driveplayer

import android.app.Application
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.jackma.driveplayer.data.auth.AuthManager
import com.jackma.driveplayer.data.bookshelf.BookshelfStore
import com.jackma.driveplayer.data.cache.AudioCacheManager
import com.jackma.driveplayer.data.drive.DriveRepository
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.playback.BookmarkStore
import com.jackma.driveplayer.data.playback.LiveAudioState
import com.jackma.driveplayer.data.playback.PlaybackHistoryStore
import com.jackma.driveplayer.data.settings.AppSettingsStore
import com.jackma.driveplayer.data.vinyl.VinylCoverRepository
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.atomic.AtomicLong

data class FolderExpansionRequest(
    val folderId: String? = null,
    val folderName: String? = null,
    val fallbackFileId: String? = null,
    val seq: Long
)

enum class SleepTimerMode {
    OFF,
    MINUTES,
    END_OF_EPISODE
}

class GDrivePlayerApp : Application() {
    lateinit var authManager: AuthManager
        private set

    lateinit var driveRepository: DriveRepository
        private set

    lateinit var imageLoader: ImageLoader
        private set

    lateinit var playbackHistoryStore: PlaybackHistoryStore
        private set

    lateinit var settingsStore: AppSettingsStore
        private set

    lateinit var vinylCoverRepository: VinylCoverRepository
        private set

    lateinit var bookshelfStore: BookshelfStore
        private set

    lateinit var bookmarkStore: BookmarkStore
        private set

    lateinit var audioCacheManager: AudioCacheManager
        private set

    val liveAudioState = MutableStateFlow(LiveAudioState())

    /** Sleep timer state managed by AudioPlaybackService so it survives leaving AudioPlayerScreen. */
    val sleepTimerMode = MutableStateFlow(SleepTimerMode.OFF)
    val sleepTimerRemainingSec = MutableStateFlow(0)

    /** Pending folder whose remaining paginated episodes should be lazily loaded & synced into ExoPlayer. */
    val pendingFolderExpansion = MutableStateFlow<FolderExpansionRequest?>(null)
    private val folderExpansionSeq = AtomicLong(0L)

    fun requestFolderExpansion(folderId: String?, folderName: String?) {
        val fid = folderId?.trim().orEmpty()
        if (fid.isBlank() || fid == "root") return
        pendingFolderExpansion.value = FolderExpansionRequest(
            folderId = fid,
            folderName = folderName?.trim()?.takeIf { it.isNotBlank() },
            fallbackFileId = null,
            seq = folderExpansionSeq.incrementAndGet()
        )
    }

    /**
     * Triggers full-folder expansion when only the playing [fileId] is known (e.g. search hit
     * on an unindexed folder, or upgraded legacy session whose book was removed from bookshelf).
     * AudioPlaybackService resolves the parent folder via Drive API `files.get?fields=parents`.
     */
    fun requestFolderExpansionByFile(fileId: String?) {
        val fid = fileId?.trim().orEmpty()
        if (fid.isBlank()) return
        pendingFolderExpansion.value = FolderExpansionRequest(
            folderId = null,
            folderName = null,
            fallbackFileId = fid,
            seq = folderExpansionSeq.incrementAndGet()
        )
    }

    var currentMediaList: List<DriveFile> = emptyList()

    @Volatile
    var currentBookFolderId: String? = null

    @Volatile
    var currentBookTitle: String? = null

    @Volatile
    var manualSeekOverrideFileId: String? = null

    fun setSleepTimerMinutes(minutes: Int) {
        if (minutes <= 0) {
            sleepTimerMode.value = SleepTimerMode.OFF
            sleepTimerRemainingSec.value = 0
        } else {
            sleepTimerMode.value = SleepTimerMode.MINUTES
            sleepTimerRemainingSec.value = minutes * 60
        }
    }

    fun setSleepTimerEndOfEpisode() {
        sleepTimerMode.value = SleepTimerMode.END_OF_EPISODE
        sleepTimerRemainingSec.value = 0
    }

    fun clearSleepTimer() {
        sleepTimerMode.value = SleepTimerMode.OFF
        sleepTimerRemainingSec.value = 0
    }

    @Volatile
    private var pendingAudioStartId: String? = null

    fun markExplicitAudioStart(fileId: String) {
        pendingAudioStartId = fileId
    }

    fun consumePendingAudioStartId(): String? {
        val value = pendingAudioStartId
        pendingAudioStartId = null
        return value
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        authManager = AuthManager(this)
        driveRepository = DriveRepository(authManager)
        playbackHistoryStore = PlaybackHistoryStore(this)
        settingsStore = AppSettingsStore(this)
        vinylCoverRepository = VinylCoverRepository(driveRepository)
        bookshelfStore = BookshelfStore(this)
        bookmarkStore = BookmarkStore(this)
        audioCacheManager = AudioCacheManager(
            context = this,
            driveRepository = driveRepository,
            maxCacheBytesProvider = { settingsStore.settings.value.maxAudioCacheMb.toLong() * 1024L * 1024L }
        )
        imageLoader = ImageLoader.Builder(this)
            .okHttpClient(driveRepository.authorizedHttpClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_image_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()
    }

    companion object {
        lateinit var instance: GDrivePlayerApp
            private set
    }
}
