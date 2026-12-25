package com.jackma.driveplayer.data.model

data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long? = null,
    val modifiedTime: String? = null,
    val thumbnailLink: String? = null,
    val iconLink: String? = null,
    val parentId: String? = null
) {
    private val extension: String
        get() = name.substringAfterLast('.', "").lowercase()

    val isFolder: Boolean
        get() = mimeType == "application/vnd.google-apps.folder"

    val isAudio: Boolean
        get() = !isFolder && (mimeType.startsWith("audio/") || extension in AUDIO_EXTENSIONS)

    val isVideo: Boolean
        get() = !isFolder && !isAudio && (mimeType.startsWith("video/") || extension in VIDEO_EXTENSIONS)

    val isImage: Boolean
        get() = !isFolder && (mimeType.startsWith("image/") || extension in IMAGE_EXTENSIONS)

    companion object {
        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "amr", "mka", "aiff"
        )
        private val VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "flv", "3gp", "wmv"
        )
        private val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif"
        )
    }
}
