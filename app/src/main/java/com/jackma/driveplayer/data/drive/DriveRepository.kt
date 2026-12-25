package com.jackma.driveplayer.data.drive

import com.jackma.driveplayer.data.auth.AuthManager
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.model.DriveFilePage
import com.jackma.driveplayer.data.model.SortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class DriveRepository(private val authManager: AuthManager) {

    @Volatile
    private var cachedRootFolderId: String? = null

    private class AuthBridgeIOException(val apiException: DriveApiException) :
        IOException(apiException.message, apiException)

    val authorizedHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(Interceptor { chain ->
            val token = try {
                runBlocking { authManager.getValidAccessToken() }
            } catch (e: DriveApiException) {
                throw AuthBridgeIOException(e)
            }
            val request = chain.request().newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
            chain.proceed(request)
        })
        .build()

    suspend fun listFiles(
        folderId: String = "root",
        sortOrder: SortOrder = SortOrder.MODIFIED_DESC,
        pageToken: String? = null,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): DriveFilePage {
        val escapedFolderId = escapeQueryValue(folderId)
        val query = "'$escapedFolderId' in parents and trashed = false"
        return queryFiles(
            q = query,
            sortOrder = sortOrder,
            pageToken = pageToken,
            pageSize = pageSize
        )
    }

    /**
     * Paginates through ALL non-trashed items in [folderId] using Google Drive's max page size
     * (1000) until `nextPageToken` is exhausted, deduplicating by file ID.
     */
    suspend fun listAllFilesInFolder(
        folderId: String,
        sortOrder: SortOrder = SortOrder.NAME_ASC,
        maxPages: Int = MAX_FOLDER_PAGES
    ): List<DriveFile> = paginateAll(maxPages = maxPages) { token ->
        listFiles(
            folderId = folderId,
            sortOrder = sortOrder,
            pageToken = token,
            pageSize = MAX_API_PAGE_SIZE
        )
    }

    /**
     * Paginates through ALL child folders directly inside [folderId] until `nextPageToken` is
     * exhausted, so bookshelf scanning and folder picking never stop at page 1.
     */
    suspend fun listAllFoldersInFolder(
        folderId: String,
        maxPages: Int = 20
    ): List<DriveFile> {
        val escapedFolderId = escapeQueryValue(folderId)
        val query = "'$escapedFolderId' in parents and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        return paginateAll(maxPages = maxPages) { token ->
            queryFiles(
                q = query,
                sortOrder = SortOrder.NAME_ASC,
                pageToken = token,
                pageSize = MAX_API_PAGE_SIZE
            )
        }.filter { it.isFolder }
    }

    fun isKnownRootFolderId(folderId: String?): Boolean {
        val id = folderId?.trim().orEmpty()
        if (id.isBlank() || id.equals("root", ignoreCase = true)) return true
        val realRoot = cachedRootFolderId
        return realRoot != null && id == realRoot
    }

    /**
     * Resolves and caches the real opaque Drive folder ID of "My Drive" (`files.get("root")`),
     * because Drive API `parents` returns the real root ID rather than the alias `"root"`.
     */
    suspend fun getRootFolderId(): String? = withContext(Dispatchers.IO) {
        cachedRootFolderId?.let { return@withContext it }
        val meta = fetchSingleFileMetadata("root", "id") ?: return@withContext null
        val realId = meta.optString("id").takeIf { it.isNotBlank() }
        if (realId != null) {
            cachedRootFolderId = realId
        }
        realId
    }

    suspend fun isRootFolder(folderId: String?): Boolean {
        val id = folderId?.trim().orEmpty()
        if (isKnownRootFolderId(id)) return true
        val realRoot = getRootFolderId()
        return realRoot != null && id == realRoot
    }

    /**
     * Verifies that [folderId] is a real non-root subfolder (excluding both `"root"`, the real
     * Drive `rootFolderId`, and any folder whose own `parents` is empty) and returns its display
     * name. Returns `null` if [folderId] is the Drive root or inaccessible.
     */
    suspend fun resolveExpandableFolderName(folderId: String): String? = withContext(Dispatchers.IO) {
        if (isRootFolder(folderId)) return@withContext null
        val meta = fetchSingleFileMetadata(folderId, "id,name,parents") ?: return@withContext null
        val parentsArr = meta.optJSONArray("parents")
        val parentIds = buildList {
            if (parentsArr != null) {
                for (i in 0 until parentsArr.length()) {
                    parentsArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        if (!isExpandableBookFolder(folderId, parentIds, cachedRootFolderId)) {
            return@withContext null
        }
        meta.optString("name").takeIf { it.isNotBlank() } ?: "未命名书籍"
    }

    /**
     * Resolves the parent folder ID and display name of [fileId] via Drive API `files.get`.
     * Returns `null` if [fileId] sits directly in Drive's root folder ("My Drive").
     */
    suspend fun getFileParentFolder(fileId: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        if (fileId.isBlank()) return@withContext null
        val meta = fetchSingleFileMetadata(fileId, "parents") ?: return@withContext null
        val parents = meta.optJSONArray("parents") ?: return@withContext null
        val parentId = parents.optString(0).takeIf { it.isNotBlank() } ?: return@withContext null
        val folderName = resolveExpandableFolderName(parentId) ?: return@withContext null
        parentId to folderName
    }

    private fun fetchSingleFileMetadata(fileId: String, fields: String): JSONObject? {
        val url = "$FILES_ENDPOINT/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("fields", fields)
            .addQueryParameter("supportsAllDrives", "true")
            .build()
        val request = Request.Builder().url(url).get().build()
        return try {
            authorizedHttpClient.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = res.body?.string().orEmpty()
                if (body.isBlank()) null else JSONObject(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun searchFiles(
        query: String,
        sortOrder: SortOrder = SortOrder.MODIFIED_DESC,
        pageToken: String? = null,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): DriveFilePage {
        val escaped = escapeQueryValue(query.trim())
        val driveQuery = "name contains '$escaped' and trashed = false"
        return queryFiles(
            q = driveQuery,
            sortOrder = sortOrder,
            pageToken = pageToken,
            pageSize = pageSize
        )
    }

    suspend fun listAudioFiles(
        sortOrder: SortOrder = SortOrder.MODIFIED_DESC,
        pageToken: String? = null,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): DriveFilePage {
        val driveQuery =
            "mimeType != 'application/vnd.google-apps.folder' and " +
                "(mimeType contains 'audio/' or name contains '.mp3' or name contains '.flac' " +
                "or name contains '.m4a' or name contains '.wav' or name contains '.aac' " +
                "or name contains '.ogg' or name contains '.opus') and trashed = false"
        return queryFiles(
            q = driveQuery,
            sortOrder = sortOrder,
            pageToken = pageToken,
            pageSize = pageSize
        )
    }

    suspend fun listVideoFiles(
        sortOrder: SortOrder = SortOrder.MODIFIED_DESC,
        pageToken: String? = null,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        includeAudio: Boolean = false
    ): DriveFilePage {
        val typeFilter = if (includeAudio) {
            "(mimeType contains 'video/' or mimeType contains 'audio/' " +
                "or name contains '.mp4' or name contains '.mkv' or name contains '.mov' " +
                "or name contains '.webm' or name contains '.mp3' or name contains '.flac' " +
                "or name contains '.m4a' or name contains '.wav' or name contains '.aac' " +
                "or name contains '.ogg' or name contains '.opus' or name contains '.wma' " +
                "or name contains '.amr' or name contains '.mka' or name contains '.aiff')"
        } else {
            "(mimeType contains 'video/' or name contains '.mp4' or name contains '.mkv' " +
                "or name contains '.mov' or name contains '.webm')"
        }
        val driveQuery =
            "mimeType != 'application/vnd.google-apps.folder' and $typeFilter and trashed = false"
        return queryFiles(
            q = driveQuery,
            sortOrder = sortOrder,
            pageToken = pageToken,
            pageSize = pageSize
        )
    }

    suspend fun listImageFiles(
        sortOrder: SortOrder = SortOrder.MODIFIED_DESC,
        pageToken: String? = null,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): DriveFilePage {
        val driveQuery =
            "mimeType != 'application/vnd.google-apps.folder' and mimeType contains 'image/' and trashed = false"
        return queryFiles(
            q = driveQuery,
            sortOrder = sortOrder,
            pageToken = pageToken,
            pageSize = pageSize
        )
    }

    fun mediaDownloadUrl(fileId: String): String =
        "https://www.googleapis.com/drive/v3/files/$fileId?alt=media"

    suspend fun findItemInFolder(
        parentId: String,
        exactName: String,
        onlyFolder: Boolean? = null
    ): DriveFile? {
        val escapedParent = escapeQueryValue(parentId)
        val escapedName = escapeQueryValue(exactName)
        val mimeFilter = when (onlyFolder) {
            true -> " and mimeType = 'application/vnd.google-apps.folder'"
            false -> " and mimeType != 'application/vnd.google-apps.folder'"
            null -> ""
        }
        val q = "'$escapedParent' in parents and name = '$escapedName'$mimeFilter and trashed = false"
        return queryFiles(q = q, sortOrder = SortOrder.MODIFIED_DESC, pageToken = null, pageSize = 5)
            .files.firstOrNull()
    }

    suspend fun findImageByExactName(exactName: String): DriveFile? {
        val escapedName = escapeQueryValue(exactName)
        val q = "name = '$escapedName' and mimeType != 'application/vnd.google-apps.folder' and trashed = false"
        return queryFiles(q = q, sortOrder = SortOrder.MODIFIED_DESC, pageToken = null, pageSize = 5)
            .files.firstOrNull { it.isImage }
    }

    suspend fun downloadTextContent(fileId: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(mediaDownloadUrl(fileId))
            .get()
            .build()
        val response = try {
            authorizedHttpClient.newCall(request).execute()
        } catch (e: AuthBridgeIOException) {
            throw e.apiException
        } catch (e: IOException) {
            throw DriveApiException.NetworkError(cause = e)
        }
        response.use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw mapHttpError(res.code, body)
            }
            body
        }
    }

    private suspend fun queryFiles(
        q: String,
        sortOrder: SortOrder,
        pageToken: String?,
        pageSize: Int
    ): DriveFilePage = withContext(Dispatchers.IO) {
        val urlBuilder = FILES_ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fields", FILE_FIELDS)
            .addQueryParameter("orderBy", sortOrder.apiValue)
            .addQueryParameter("pageSize", pageSize.toString())
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("includeItemsFromAllDrives", "true")

        if (!pageToken.isNullOrBlank()) {
            urlBuilder.addQueryParameter("pageToken", pageToken)
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .get()
            .build()

        val response = try {
            authorizedHttpClient.newCall(request).execute()
        } catch (e: AuthBridgeIOException) {
            throw e.apiException
        } catch (e: IOException) {
            throw DriveApiException.NetworkError(cause = e)
        }

        response.use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw mapHttpError(res.code, body)
            }
            parseFilePage(body)
        }
    }

    private fun parseFilePage(body: String): DriveFilePage {
        val json = JSONObject(body)
        val nextPageToken = json.optString("nextPageToken").takeIf { it.isNotBlank() }
        val filesArray = json.optJSONArray("files")
        val files = buildList {
            if (filesArray != null) {
                for (i in 0 until filesArray.length()) {
                    val item = filesArray.optJSONObject(i) ?: continue
                    val size = item.optString("size").takeIf { it.isNotBlank() }?.toLongOrNull()
                    val parentId = item.optJSONArray("parents")
                        ?.optString(0)
                        ?.takeIf { it.isNotBlank() }
                    add(
                        DriveFile(
                            id = item.optString("id"),
                            name = item.optString("name"),
                            mimeType = item.optString("mimeType"),
                            size = size,
                            modifiedTime = item.optString("modifiedTime").takeIf { it.isNotBlank() },
                            thumbnailLink = item.optString("thumbnailLink").takeIf { it.isNotBlank() },
                            iconLink = item.optString("iconLink").takeIf { it.isNotBlank() },
                            parentId = parentId
                        )
                    )
                }
            }
        }
        return DriveFilePage(files = files, nextPageToken = nextPageToken)
    }

    private fun mapHttpError(code: Int, body: String): DriveApiException {
        return when (code) {
            401 -> DriveApiException.Unauthorized()
            403 -> DriveApiException.Forbidden()
            404 -> DriveApiException.NotFound()
            else -> {
                val detail = extractApiErrorMessage(body)
                val message = if (detail.isNotBlank()) {
                    "请求失败（HTTP $code）：$detail"
                } else {
                    "请求失败（HTTP $code）"
                }
                DriveApiException.ApiError(code = code, message = message)
            }
        }
    }

    private fun extractApiErrorMessage(body: String): String {
        return try {
            JSONObject(body)
                .optJSONObject("error")
                ?.optString("message")
                .orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun escapeQueryValue(raw: String): String {
        return raw.replace("\\", "\\\\").replace("'", "\\'")
    }

    companion object {
        private const val FILES_ENDPOINT = "https://www.googleapis.com/drive/v3/files"
        private const val FILE_FIELDS =
            "nextPageToken,files(id,name,mimeType,size,modifiedTime,thumbnailLink,iconLink,parents)"
        const val DEFAULT_PAGE_SIZE = 200
        const val MAX_API_PAGE_SIZE = 1000
        const val MAX_FOLDER_PAGES = 50

        /**
         * Pure guard determining whether [folderId] is a valid book subfolder rather than Drive's
         * root ("My Drive"). Rejects blank IDs, literal `"root"`, the real [realRootFolderId],
         * and any folder whose own [folderParents] list is empty (Drive root has no parent).
         */
        fun isExpandableBookFolder(
            folderId: String?,
            folderParents: List<String>?,
            realRootFolderId: String?
        ): Boolean {
            val id = folderId?.trim().orEmpty()
            if (id.isBlank() || id.equals("root", ignoreCase = true)) return false
            if (!realRootFolderId.isNullOrBlank() && id == realRootFolderId) return false
            if (folderParents != null && folderParents.isEmpty()) return false
            return true
        }

        /**
         * Pure pagination loop draining [fetchPage] until `nextPageToken` is null/blank or
         * [maxPages] is reached, deduplicating files by non-blank ID while preserving order.
         */
        suspend fun paginateAll(
            maxPages: Int = MAX_FOLDER_PAGES,
            fetchPage: suspend (pageToken: String?) -> DriveFilePage
        ): List<DriveFile> {
            val seen = LinkedHashMap<String, DriveFile>()
            var pageToken: String? = null
            var pages = 0
            do {
                val page = fetchPage(pageToken)
                page.files.forEach { file ->
                    if (file.id.isNotBlank()) {
                        seen[file.id] = file
                    }
                }
                pageToken = page.nextPageToken
                pages++
            } while (!pageToken.isNullOrBlank() && pages < maxPages)
            return seen.values.toList()
        }
    }
}
