package com.jackma.driveplayer.data.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色模式"),
    DARK("深色模式")
}

enum class VinylCoverSource(val label: String) {
    JSON("JSON 映射"),
    AUTO_FOLDER("自动匹配文件夹"),
    OFF("关闭")
}

enum class AutoPrecacheNetworkPolicy(val label: String) {
    WIFI_ONLY("仅 Wi-Fi"),
    ALWAYS("始终（Wi-Fi 与移动网络）")
}

data class AppSettings(
    val autoResumePlayback: Boolean = true,
    val defaultPlaybackSpeed: Float = 1.0f,
    val skipIntervalSeconds: Int = 15,
    val defaultRepeatMode: Int = 2, // Player.REPEAT_MODE_ALL = 2
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val audioDefaultFolderView: Boolean = true,
    val videoDefaultFolderView: Boolean = true,
    val imageDefaultFolderView: Boolean = true,
    val showAudioInVideoTab: Boolean = false,
    val coverRotationIntervalSeconds: Int = 10,
    val vinylCoverSource: VinylCoverSource = VinylCoverSource.JSON,
    val vinylAutoFolderId: String = "",
    val vinylAutoFolderName: String = "",
    val vinylAutoRandomCount: Int = 3, // 0 = all
    val audioSkipIntroSeconds: Int = 0,
    val audioSkipOutroSeconds: Int = 0,
    val videoSkipIntroSeconds: Int = 0,
    val videoSkipOutroSeconds: Int = 0,
    val maxAudioCacheMb: Int = 500,
    val autoPrecacheEnabled: Boolean = true,
    val autoPrecacheCount: Int = 5,
    val autoPrecacheNetworkPolicy: AutoPrecacheNetworkPolicy = AutoPrecacheNetworkPolicy.WIFI_ONLY
)

class AppSettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        save(updated)
    }

    private fun load(): AppSettings {
        val themeStr = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        val themeMode = ThemeMode.entries.firstOrNull { it.name == themeStr } ?: ThemeMode.SYSTEM
        val sourceStr = prefs.getString(KEY_VINYL_SOURCE, VinylCoverSource.JSON.name)
        val vinylSource = VinylCoverSource.entries.firstOrNull { it.name == sourceStr }
            ?: VinylCoverSource.JSON
        val precachePolicyStr = prefs.getString(
            KEY_AUTO_PRECACHE_NETWORK,
            AutoPrecacheNetworkPolicy.WIFI_ONLY.name
        )
        val precachePolicy = AutoPrecacheNetworkPolicy.entries
            .firstOrNull { it.name == precachePolicyStr }
            ?: AutoPrecacheNetworkPolicy.WIFI_ONLY
        return AppSettings(
            autoResumePlayback = prefs.getBoolean(KEY_AUTO_RESUME, true),
            defaultPlaybackSpeed = prefs.getFloat(KEY_DEFAULT_SPEED, 1.0f).coerceIn(0.5f, 2.5f),
            skipIntervalSeconds = prefs.getInt(KEY_SKIP_SECONDS, 15).coerceIn(5, 60),
            defaultRepeatMode = prefs.getInt(KEY_DEFAULT_REPEAT, 2),
            themeMode = themeMode,
            audioDefaultFolderView = prefs.getBoolean(KEY_AUDIO_DEFAULT_FOLDER, true),
            videoDefaultFolderView = prefs.getBoolean(KEY_VIDEO_DEFAULT_FOLDER, true),
            imageDefaultFolderView = prefs.getBoolean(KEY_IMAGE_DEFAULT_FOLDER, true),
            showAudioInVideoTab = prefs.getBoolean(KEY_SHOW_AUDIO_IN_VIDEO, false),
            coverRotationIntervalSeconds = prefs.getInt(KEY_COVER_ROTATION_SEC, 10).coerceIn(3, 120),
            vinylCoverSource = vinylSource,
            vinylAutoFolderId = prefs.getString(KEY_VINYL_AUTO_FOLDER_ID, "").orEmpty(),
            vinylAutoFolderName = prefs.getString(KEY_VINYL_AUTO_FOLDER_NAME, "").orEmpty(),
            vinylAutoRandomCount = prefs.getInt(KEY_VINYL_AUTO_RANDOM_COUNT, 3).coerceIn(0, 50),
            audioSkipIntroSeconds = prefs.getInt(KEY_AUDIO_SKIP_INTRO, 0).coerceIn(0, 300),
            audioSkipOutroSeconds = prefs.getInt(KEY_AUDIO_SKIP_OUTRO, 0).coerceIn(0, 300),
            videoSkipIntroSeconds = prefs.getInt(KEY_VIDEO_SKIP_INTRO, 0).coerceIn(0, 300),
            videoSkipOutroSeconds = prefs.getInt(KEY_VIDEO_SKIP_OUTRO, 0).coerceIn(0, 300),
            maxAudioCacheMb = prefs.getInt(KEY_MAX_AUDIO_CACHE_MB, 500).coerceIn(100, 4096),
            autoPrecacheEnabled = prefs.getBoolean(KEY_AUTO_PRECACHE_ENABLED, true),
            autoPrecacheCount = prefs.getInt(KEY_AUTO_PRECACHE_COUNT, 5).coerceIn(0, 10),
            autoPrecacheNetworkPolicy = precachePolicy
        )
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putBoolean(KEY_AUTO_RESUME, s.autoResumePlayback)
            .putFloat(KEY_DEFAULT_SPEED, s.defaultPlaybackSpeed)
            .putInt(KEY_SKIP_SECONDS, s.skipIntervalSeconds)
            .putInt(KEY_DEFAULT_REPEAT, s.defaultRepeatMode)
            .putString(KEY_THEME_MODE, s.themeMode.name)
            .putBoolean(KEY_AUDIO_DEFAULT_FOLDER, s.audioDefaultFolderView)
            .putBoolean(KEY_VIDEO_DEFAULT_FOLDER, s.videoDefaultFolderView)
            .putBoolean(KEY_IMAGE_DEFAULT_FOLDER, s.imageDefaultFolderView)
            .putBoolean(KEY_SHOW_AUDIO_IN_VIDEO, s.showAudioInVideoTab)
            .putInt(KEY_COVER_ROTATION_SEC, s.coverRotationIntervalSeconds)
            .putString(KEY_VINYL_SOURCE, s.vinylCoverSource.name)
            .putString(KEY_VINYL_AUTO_FOLDER_ID, s.vinylAutoFolderId)
            .putString(KEY_VINYL_AUTO_FOLDER_NAME, s.vinylAutoFolderName)
            .putInt(KEY_VINYL_AUTO_RANDOM_COUNT, s.vinylAutoRandomCount)
            .putInt(KEY_AUDIO_SKIP_INTRO, s.audioSkipIntroSeconds)
            .putInt(KEY_AUDIO_SKIP_OUTRO, s.audioSkipOutroSeconds)
            .putInt(KEY_VIDEO_SKIP_INTRO, s.videoSkipIntroSeconds)
            .putInt(KEY_VIDEO_SKIP_OUTRO, s.videoSkipOutroSeconds)
            .putInt(KEY_MAX_AUDIO_CACHE_MB, s.maxAudioCacheMb)
            .putBoolean(KEY_AUTO_PRECACHE_ENABLED, s.autoPrecacheEnabled)
            .putInt(KEY_AUTO_PRECACHE_COUNT, s.autoPrecacheCount)
            .putString(KEY_AUTO_PRECACHE_NETWORK, s.autoPrecacheNetworkPolicy.name)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "gdrive_player_settings"
        private const val KEY_AUTO_RESUME = "auto_resume"
        private const val KEY_DEFAULT_SPEED = "default_speed"
        private const val KEY_SKIP_SECONDS = "skip_seconds"
        private const val KEY_DEFAULT_REPEAT = "default_repeat"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AUDIO_DEFAULT_FOLDER = "audio_default_folder_v2"
        private const val KEY_VIDEO_DEFAULT_FOLDER = "video_default_folder_v2"
        private const val KEY_IMAGE_DEFAULT_FOLDER = "image_default_folder_v2"
        private const val KEY_SHOW_AUDIO_IN_VIDEO = "show_audio_in_video"
        private const val KEY_COVER_ROTATION_SEC = "cover_rotation_interval_sec"
        private const val KEY_VINYL_SOURCE = "vinyl_cover_source"
        private const val KEY_VINYL_AUTO_FOLDER_ID = "vinyl_auto_folder_id"
        private const val KEY_VINYL_AUTO_FOLDER_NAME = "vinyl_auto_folder_name"
        private const val KEY_VINYL_AUTO_RANDOM_COUNT = "vinyl_auto_random_count"
        private const val KEY_AUDIO_SKIP_INTRO = "audio_skip_intro_sec"
        private const val KEY_AUDIO_SKIP_OUTRO = "audio_skip_outro_sec"
        private const val KEY_VIDEO_SKIP_INTRO = "video_skip_intro_sec"
        private const val KEY_VIDEO_SKIP_OUTRO = "video_skip_outro_sec"
        private const val KEY_MAX_AUDIO_CACHE_MB = "max_audio_cache_mb"
        private const val KEY_AUTO_PRECACHE_ENABLED = "auto_precache_enabled"
        private const val KEY_AUTO_PRECACHE_COUNT = "auto_precache_count"
        private const val KEY_AUTO_PRECACHE_NETWORK = "auto_precache_network_policy"
    }
}
