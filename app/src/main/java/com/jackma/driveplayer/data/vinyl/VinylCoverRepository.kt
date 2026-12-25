package com.jackma.driveplayer.data.vinyl

import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.drive.DriveRepository
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.model.SortOrder
import com.jackma.driveplayer.data.settings.VinylCoverSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Random
import java.util.concurrent.ConcurrentHashMap

data class VinylConfigStatus(
    val loaded: Boolean = false,
    val ruleCount: Int = 0,
    val sourcePath: String? = null,
    val message: String = "尚未加载（默认读取 DrivePlayer/vinyl.json）",
    val version: Long = 0L
)

/**
 * Resolves audio tracks -> 1 or more character portrait image URLs for the spinning vinyl disc.
 *
 * Supports two modes (configurable globally in Settings or per-book on the Bookshelf):
 * A. JSON mapping (`DrivePlayer/vinyl.json` or root `vinyl.json`)
 * B. Auto-match Drive image folder with fuzzy matching (exact / mutual containment / token overlap /
 *    longest common substring >= 2 chars) + deterministic random fallback of configurable count.
 */
class VinylCoverRepository(
    private val driveRepository: DriveRepository
) {
    private val loadMutex = Mutex()
    private val folderMutex = Mutex()

    @Volatile
    private var hasAttemptedLoad: Boolean = false

    @Volatile
    private var configBaseFolderId: String = "root"

    @Volatile
    private var rules: Map<String, List<String>> = emptyMap()

    // Caches cleared on refresh or config invalidation
    private val trackUrlCache = ConcurrentHashMap<String, List<String>>()
    private val pathToFileIdCache = ConcurrentHashMap<String, String>()
    private val missingPathCache = ConcurrentHashMap.newKeySet<String>()
    private val folderImagesCache = ConcurrentHashMap<String, List<DriveFile>>()

    private val _status = MutableStateFlow(VinylConfigStatus())
    val status: StateFlow<VinylConfigStatus> = _status.asStateFlow()

    fun invalidateCache() {
        trackUrlCache.clear()
        folderImagesCache.clear()
        val cur = _status.value
        _status.value = cur.copy(version = cur.version + 1L)
    }

    suspend fun ensureLoaded(forceRefresh: Boolean = false) {
        if (hasAttemptedLoad && !forceRefresh) return
        loadMutex.withLock {
            if (hasAttemptedLoad && !forceRefresh) return@withLock
            if (forceRefresh) {
                trackUrlCache.clear()
                pathToFileIdCache.clear()
                missingPathCache.clear()
                folderImagesCache.clear()
            }
            loadConfigInternal(forceRefresh = forceRefresh)
            // Always mark attempted for automatic loads (even on network/JSON error) so
            // version-keyed UI effects never enter an infinite retry loop.
            hasAttemptedLoad = true
        }
    }

    suspend fun resolveCoverUrlsForTrack(
        trackName: String,
        fileId: String? = null
    ): List<String> {
        if (trackName.isBlank()) return emptyList()

        val app = GDrivePlayerApp.instance
        val settings = app.settingsStore.settings.value
        val matchedBook = if (!fileId.isNullOrBlank()) {
            app.bookshelfStore.findBookByFileId(fileId)
        } else {
            null
        }

        val effectiveSource = matchedBook?.coverSourceOverride ?: settings.vinylCoverSource
        if (effectiveSource == VinylCoverSource.OFF) return emptyList()

        if (effectiveSource == VinylCoverSource.AUTO_FOLDER) {
            val folderId = matchedBook?.coverFolderId?.takeIf { it.isNotBlank() }
                ?: settings.vinylAutoFolderId.takeIf { it.isNotBlank() }
                ?: return emptyList()
            val randomCount = matchedBook?.coverRandomCount ?: settings.vinylAutoRandomCount
            val cacheKey = "auto|$folderId|$randomCount|${trackName.trim().lowercase()}"
            trackUrlCache[cacheKey]?.let { return it }

            val resolved = resolveAutoFolderImages(trackName, folderId, randomCount)
            if (resolved != null) {
                trackUrlCache[cacheKey] = resolved
                return resolved
            }
            return emptyList()
        }

        // JSON mapping mode
        ensureLoaded(forceRefresh = false)
        if (rules.isEmpty()) return emptyList()

        val cacheKey = "json|${trackName.trim().lowercase()}"
        trackUrlCache[cacheKey]?.let { return it }

        val rawRefs = matchRuleValues(trackName)
        if (rawRefs.isEmpty()) {
            trackUrlCache[cacheKey] = emptyList()
            return emptyList()
        }

        val resolvedUrls = withContext(Dispatchers.IO) {
            rawRefs.mapNotNull { ref ->
                resolveImageRefToUrl(ref)
            }.distinct()
        }
        trackUrlCache[cacheKey] = resolvedUrls
        return resolvedUrls
    }

    private suspend fun resolveAutoFolderImages(
        trackName: String,
        folderId: String,
        randomCount: Int
    ): List<String>? {
        val images = loadImagesInFolder(folderId) ?: return null
        if (images.isEmpty()) return emptyList()

        val selected = withContext(Dispatchers.Default) {
            val matched = fuzzyMatchImages(trackName, images)
            if (matched.isNotEmpty()) {
                matched
            } else {
                // Deterministic random selection per track so it stays stable while listening
                val rng = Random(trackName.trim().lowercase().hashCode().toLong())
                val shuffled = images.shuffled(rng)
                if (randomCount <= 0) shuffled else shuffled.take(randomCount.coerceAtLeast(1))
            }
        }
        return selected.map { driveRepository.mediaDownloadUrl(it.id) }.distinct()
    }

    private suspend fun loadImagesInFolder(folderId: String): List<DriveFile>? {
        folderImagesCache[folderId]?.let { return it }
        return folderMutex.withLock {
            folderImagesCache[folderId]?.let { return@withLock it }
            try {
                val collected = mutableListOf<DriveFile>()
                var pageToken: String? = null
                var pages = 0
                do {
                    val page = driveRepository.listFiles(
                        folderId = folderId,
                        sortOrder = SortOrder.NAME_ASC,
                        pageToken = pageToken,
                        pageSize = 100
                    )
                    collected += page.files.filter { it.isImage }
                    pageToken = page.nextPageToken
                    pages++
                } while (!pageToken.isNullOrBlank() && pages < 5)
                folderImagesCache[folderId] = collected
                collected
            } catch (_: Exception) {
                // Return null on transient failure so caller does NOT cache empty result permanently
                null
            }
        }
    }

    /**
     * Fuzzy matching between audio track name and image filenames in the selected folder.
     * Scoring:
     * 1. Exact stem / cleaned-title equality: 100
     * 2. Mutual containment after stripping chapter prefix & punctuation (len >= 2): 80
     * 3. Token / keyword overlap (len >= 2): 50..75
     * 4. Longest common substring >= 2 chars (great for Chinese character names): 30..49
     */
    internal fun fuzzyMatchImages(trackName: String, images: List<DriveFile>): List<DriveFile> {
        val audioStem = trackName.substringBeforeLast('.', trackName).trim().lowercase()
        val audioClean = cleanForFuzzy(audioStem)
        val audioTokens = extractTokens(audioClean)

        val scored = images.mapNotNull { img ->
            val imgStem = img.name.substringBeforeLast('.', img.name).trim().lowercase()
            val imgClean = cleanForFuzzy(imgStem)
            if (imgClean.isEmpty()) return@mapNotNull null

            val score = computeFuzzyScore(audioStem, audioClean, audioTokens, imgStem, imgClean)
            if (score >= MIN_FUZZY_SCORE) img to score else null
        }.sortedByDescending { it.second }

        return scored.take(MAX_FUZZY_MATCHES).map { it.first }
    }

    private fun computeFuzzyScore(
        audioStem: String,
        audioClean: String,
        audioTokens: Set<String>,
        imgStem: String,
        imgClean: String
    ): Int {
        // 1. Exact stem or cleaned equality
        if (imgStem == audioStem || (imgClean.isNotEmpty() && imgClean == audioClean)) {
            return 100
        }

        // 2. Mutual containment (e.g. image "韩立" inside "第051章_韩立大战南宫婉", or vice versa)
        if (imgClean.length >= 2 && audioClean.contains(imgClean)) {
            return 80 + minOf(15, imgClean.length)
        }
        if (audioClean.length >= 2 && imgClean.contains(audioClean)) {
            return 78
        }

        // 3. Token overlap (e.g. "韩立_立绘_金丹.png" -> token "韩立" appears in audio)
        val imgTokens = extractTokens(imgClean)
        var tokenHits = 0
        var hitCharLen = 0
        for (tok in imgTokens) {
            if (tok.length >= 2 && (tok in audioTokens || audioClean.contains(tok))) {
                tokenHits++
                hitCharLen += tok.length
            }
        }
        if (tokenHits > 0) {
            return (50 + tokenHits * 8 + minOf(15, hitCharLen)).coerceAtMost(75)
        }

        // 4. Longest common substring >= 2 chars (Chinese character name inside continuous title)
        val lcsLen = longestCommonSubstringLength(audioClean, imgClean)
        if (lcsLen >= 2) {
            return (30 + (lcsLen - 2) * 6).coerceAtMost(49)
        }

        return 0
    }

    private fun cleanForFuzzy(raw: String): String {
        val withoutChapter = CHAPTER_PREFIX_REGEX.replace(raw, " ")
        return PUNCT_REGEX.replace(withoutChapter, " ").trim()
    }

    private fun extractTokens(cleaned: String): Set<String> {
        return cleaned.split(' ')
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun longestCommonSubstringLength(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        val s1 = a.replace(" ", "")
        val s2 = b.replace(" ", "")
        if (s1.isEmpty() || s2.isEmpty()) return 0
        val prev = IntArray(s2.length + 1)
        val curr = IntArray(s2.length + 1)
        var best = 0
        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                if (s1[i - 1] == s2[j - 1]) {
                    curr[j] = prev[j - 1] + 1
                    if (curr[j] > best) best = curr[j]
                } else {
                    curr[j] = 0
                }
            }
            System.arraycopy(curr, 0, prev, 0, curr.size)
        }
        return best
    }

    private suspend fun loadConfigInternal(forceRefresh: Boolean) = withContext(Dispatchers.IO) {
        val currentVersion = _status.value.version
        val nextVersion = if (forceRefresh) currentVersion + 1L else currentVersion
        try {
            var configFileId: String? = null
            var baseFolderId = "root"
            var sourceLabel: String? = null

            val appFolder = driveRepository.findItemInFolder(
                parentId = "root",
                exactName = CONFIG_FOLDER_NAME,
                onlyFolder = true
            )
            if (appFolder != null) {
                val cfgFile = driveRepository.findItemInFolder(
                    parentId = appFolder.id,
                    exactName = CONFIG_FILE_NAME,
                    onlyFolder = false
                )
                if (cfgFile != null) {
                    configFileId = cfgFile.id
                    baseFolderId = appFolder.id
                    sourceLabel = "$CONFIG_FOLDER_NAME/$CONFIG_FILE_NAME"
                }
            }

            if (configFileId == null) {
                val rootCfg = driveRepository.findItemInFolder(
                    parentId = "root",
                    exactName = CONFIG_FILE_NAME,
                    onlyFolder = false
                )
                if (rootCfg != null) {
                    configFileId = rootCfg.id
                    baseFolderId = "root"
                    sourceLabel = CONFIG_FILE_NAME
                }
            }

            if (configFileId == null) {
                rules = emptyMap()
                configBaseFolderId = "root"
                _status.value = VinylConfigStatus(
                    loaded = false,
                    ruleCount = 0,
                    sourcePath = null,
                    message = "未找到 DrivePlayer/vinyl.json，使用默认黑胶唱片",
                    version = nextVersion
                )
                return@withContext
            }

            val rawJson = driveRepository.downloadTextContent(configFileId)
            val parsed = parseMappingJson(rawJson)
            rules = parsed
            configBaseFolderId = baseFolderId
            _status.value = VinylConfigStatus(
                loaded = true,
                ruleCount = parsed.size,
                sourcePath = sourceLabel,
                message = "已加载 $sourceLabel（${parsed.size} 条匹配规则）",
                version = nextVersion
            )
        } catch (e: Exception) {
            rules = emptyMap()
            _status.value = VinylConfigStatus(
                loaded = false,
                ruleCount = 0,
                sourcePath = null,
                message = "读取或解析 vinyl.json 失败，已回退默认黑胶（${e.message ?: "格式错误"}）",
                version = nextVersion
            )
        }
    }

    private fun parseMappingJson(raw: String): Map<String, List<String>> {
        val cleaned = raw.trim().removePrefix("\uFEFF")
        if (cleaned.isEmpty()) return emptyMap()
        val json = JSONObject(cleaned)
        val result = LinkedHashMap<String, List<String>>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val key = rawKey.trim()
            if (key.isEmpty() || key.startsWith("_")) continue
            val value = json.opt(rawKey) ?: continue
            val refs = when (value) {
                is String -> listOf(value.trim()).filter { it.isNotEmpty() }
                is JSONArray -> buildList {
                    for (i in 0 until value.length()) {
                        val s = value.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
                else -> emptyList()
            }
            if (refs.isNotEmpty()) {
                result[key] = refs
            }
        }
        return result
    }

    internal fun matchRuleValues(trackName: String): List<String> {
        val map = rules
        if (map.isEmpty()) return emptyList()

        val fullLower = trackName.trim().lowercase()
        val stemLower = fullLower.substringBeforeLast('.', fullLower)

        map.entries.firstOrNull { it.key.lowercase() == fullLower }?.let { return it.value }
        map.entries.firstOrNull { it.key.lowercase() == stemLower }?.let { return it.value }

        val wildcardMatch = map.entries
            .filter { (k, _) ->
                val kl = k.lowercase()
                kl != "*" && kl != "default" && (kl.contains('*') || kl.contains('?'))
            }
            .sortedByDescending { it.key.length }
            .firstOrNull { (pattern, _) ->
                val regex = wildcardToRegex(pattern.lowercase())
                regex.matches(fullLower) || regex.matches(stemLower)
            }
        if (wildcardMatch != null) return wildcardMatch.value

        val prefixMatch = map.entries
            .filter { (k, _) ->
                val kl = k.lowercase()
                kl != "*" && kl != "default" && !kl.contains('*') && !kl.contains('?')
            }
            .filter { (k, _) ->
                val kl = k.lowercase()
                fullLower.startsWith(kl) || stemLower.startsWith(kl)
            }
            .maxByOrNull { it.key.length }
        if (prefixMatch != null) return prefixMatch.value

        map.entries.firstOrNull {
            val kl = it.key.lowercase()
            kl == "default" || kl == "*"
        }?.let { return it.value }

        return emptyList()
    }

    private fun wildcardToRegex(pattern: String): Regex {
        val sb = StringBuilder("^")
        pattern.forEach { ch ->
            when (ch) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                '\\', '.', '+', '(', ')', '[', ']', '{', '}', '^', '$', '|' -> {
                    sb.append('\\').append(ch)
                }
                else -> sb.append(ch)
            }
        }
        sb.append('$')
        return Regex(sb.toString())
    }

    private suspend fun resolveImageRefToUrl(rawRef: String): String? {
        val ref = rawRef.trim()
        if (ref.isEmpty()) return null

        if (ref.startsWith("http://") || ref.startsWith("https://")) {
            return ref
        }

        val normalized = ref.replace('\\', '/')
        pathToFileIdCache[normalized]?.let { return driveRepository.mediaDownloadUrl(it) }
        if (normalized in missingPathCache) return null

        val isRootAnchored = normalized.startsWith("/")
        val segments = normalized.trim('/').split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return null

        val resolvedId: String? = try {
            var foundId: String? = null
            if (!isRootAnchored && configBaseFolderId != "root") {
                foundId = walkPathFromFolder(configBaseFolderId, segments)
            }
            if (foundId == null) {
                foundId = walkPathFromFolder("root", segments)
            }
            if (foundId == null && segments.size == 1) {
                foundId = driveRepository.findImageByExactName(segments.first())?.id
            }
            // Fall back to direct Drive fileId if no path/name matched
            if (foundId == null && !ref.contains('/') && !ref.contains('\\') && !ref.contains('.') &&
                ref.length >= 15 && DRIVE_ID_REGEX.matches(ref)
            ) {
                foundId = ref
            }
            foundId
        } catch (_: Exception) {
            null
        }

        if (resolvedId != null) {
            pathToFileIdCache[normalized] = resolvedId
            return driveRepository.mediaDownloadUrl(resolvedId)
        } else {
            missingPathCache.add(normalized)
            return null
        }
    }

    private suspend fun walkPathFromFolder(startFolderId: String, segments: List<String>): String? {
        var currentFolderId = startFolderId
        for (i in 0 until segments.size - 1) {
            val folderName = segments[i]
            val folderCacheKey = "dir:$currentFolderId/$folderName"
            val nextId = pathToFileIdCache[folderCacheKey] ?: run {
                val folder = driveRepository.findItemInFolder(
                    parentId = currentFolderId,
                    exactName = folderName,
                    onlyFolder = true
                ) ?: return null
                pathToFileIdCache[folderCacheKey] = folder.id
                folder.id
            }
            currentFolderId = nextId
        }
        val fileName = segments.last()
        val file = driveRepository.findItemInFolder(
            parentId = currentFolderId,
            exactName = fileName,
            onlyFolder = false
        ) ?: return null
        return file.id
    }

    companion object {
        const val CONFIG_FOLDER_NAME = "DrivePlayer"
        const val CONFIG_FILE_NAME = "vinyl.json"
        private const val MIN_FUZZY_SCORE = 30
        private const val MAX_FUZZY_MATCHES = 8
        private val DRIVE_ID_REGEX = Regex("^[A-Za-z0-9_-]{15,}$")
        private val CHAPTER_PREFIX_REGEX = Regex(
            "(第\\s*[\\d零一二两三四五六七八九十百千万]+\\s*[章集回节话部卷]|(?:ch|ep|chapter|episode)[\\s._-]*\\d+)",
            RegexOption.IGNORE_CASE
        )
        private val PUNCT_REGEX = Regex("[\\s_\\-—·.,，。!?！？()（）\\[\\]【】《》:：;；/\\\\]+")
    }
}
