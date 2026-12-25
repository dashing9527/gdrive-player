package com.jackma.driveplayer.ui.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.drive.DriveApiException
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.model.SortOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MainTab(val label: String) {
    BOOKSHELF("书架"),
    LIBRARY("媒体库"),
    RECENT("最近播放"),
    PROFILE("我的")
}

enum class MediaCategory(val label: String) {
    AUDIO("音频"),
    VIDEO("视频"),
    IMAGE("图片")
}

data class BreadcrumbItem(
    val id: String,
    val name: String
)

data class BrowserUiState(
    val mainTab: MainTab = MainTab.LIBRARY,
    val mediaCategory: MediaCategory = MediaCategory.AUDIO,
    val categoryFolderModes: Map<MediaCategory, Boolean> = mapOf(
        MediaCategory.AUDIO to true,
        MediaCategory.VIDEO to true,
        MediaCategory.IMAGE to true
    ),
    val breadcrumbs: List<BreadcrumbItem> = listOf(BreadcrumbItem("root", "我的云端硬盘")),
    val files: List<DriveFile> = emptyList(),
    val nextPageToken: String? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val sortOrder: SortOrder = SortOrder.MODIFIED_DESC,
    val searchQuery: String = "",
    val isSearchMode: Boolean = false,
    val errorMessage: String? = null,
    val isAuthError: Boolean = false
) {
    val libraryFolderMode: Boolean
        get() = categoryFolderModes[mediaCategory] ?: true
}

class BrowserViewModel : ViewModel() {

    private val driveRepository get() = GDrivePlayerApp.instance.driveRepository
    private val settingsStore get() = GDrivePlayerApp.instance.settingsStore

    private val _uiState = MutableStateFlow(
        run {
            val s = settingsStore.settings.value
            BrowserUiState(
                categoryFolderModes = mapOf(
                    MediaCategory.AUDIO to s.audioDefaultFolderView,
                    MediaCategory.VIDEO to s.videoDefaultFolderView,
                    MediaCategory.IMAGE to s.imageDefaultFolderView
                )
            )
        }
    )
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        refresh()

        observeCategoryDefaultView(
            category = MediaCategory.AUDIO,
            selector = { it.audioDefaultFolderView }
        )
        observeCategoryDefaultView(
            category = MediaCategory.VIDEO,
            selector = { it.videoDefaultFolderView }
        )
        observeCategoryDefaultView(
            category = MediaCategory.IMAGE,
            selector = { it.imageDefaultFolderView }
        )

        viewModelScope.launch {
            settingsStore.settings
                .map { it.showAudioInVideoTab }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    if (_uiState.value.mainTab == MainTab.LIBRARY &&
                        _uiState.value.mediaCategory == MediaCategory.VIDEO
                    ) {
                        loadFirstPage()
                    }
                }
        }
    }

    private fun observeCategoryDefaultView(
        category: MediaCategory,
        selector: (com.jackma.driveplayer.data.settings.AppSettings) -> Boolean
    ) {
        viewModelScope.launch {
            settingsStore.settings
                .map(selector)
                .distinctUntilChanged()
                .drop(1)
                .collect { preferFolder ->
                    _uiState.update { state ->
                        val updatedMap = state.categoryFolderModes.toMutableMap().apply {
                            put(category, preferFolder)
                        }
                        state.copy(
                            categoryFolderModes = updatedMap,
                            isSearchMode = false,
                            searchQuery = ""
                        )
                    }
                    if (_uiState.value.mainTab == MainTab.LIBRARY &&
                        _uiState.value.mediaCategory == category
                    ) {
                        loadFirstPage()
                    }
                }
        }
    }

    fun selectMainTab(tab: MainTab) {
        if (_uiState.value.mainTab == tab) return
        _uiState.update {
            it.copy(
                mainTab = tab,
                isSearchMode = false,
                searchQuery = "",
                errorMessage = null,
                isAuthError = false
            )
        }
        if (tab == MainTab.LIBRARY) {
            loadFirstPage()
        }
    }

    fun selectMediaCategory(category: MediaCategory) {
        if (_uiState.value.mediaCategory == category && _uiState.value.mainTab == MainTab.LIBRARY) return
        _uiState.update {
            it.copy(
                mainTab = MainTab.LIBRARY,
                mediaCategory = category,
                isSearchMode = false,
                searchQuery = ""
            )
        }
        loadFirstPage()
    }

    fun setLibraryFolderMode(folderMode: Boolean) {
        val currentCat = _uiState.value.mediaCategory
        if (_uiState.value.libraryFolderMode == folderMode) return
        _uiState.update { state ->
            val updatedMap = state.categoryFolderModes.toMutableMap().apply {
                put(currentCat, folderMode)
            }
            state.copy(
                categoryFolderModes = updatedMap,
                isSearchMode = false,
                searchQuery = ""
            )
        }
        loadFirstPage()
    }

    fun openFolder(folder: DriveFile) {
        if (!folder.isFolder) return
        _uiState.update { state ->
            val updatedBreadcrumbs = if (state.breadcrumbs.lastOrNull()?.id == folder.id) {
                state.breadcrumbs
            } else {
                state.breadcrumbs + BreadcrumbItem(folder.id, folder.name)
            }
            state.copy(
                breadcrumbs = updatedBreadcrumbs,
                isSearchMode = false,
                searchQuery = ""
            )
        }
        loadFirstPage()
    }

    fun navigateToBreadcrumb(index: Int) {
        val current = _uiState.value.breadcrumbs
        if (index < 0 || index >= current.size) return
        if (index == current.lastIndex && !_uiState.value.isSearchMode) return

        _uiState.update {
            it.copy(
                breadcrumbs = current.take(index + 1),
                isSearchMode = false,
                searchQuery = ""
            )
        }
        loadFirstPage()
    }

    fun isInFolderView(): Boolean {
        val s = _uiState.value
        return s.mainTab == MainTab.LIBRARY && s.libraryFolderMode
    }

    fun navigateUp(): Boolean {
        val state = _uiState.value
        if (state.isSearchMode) {
            clearSearch()
            return true
        }
        if (isInFolderView() && state.breadcrumbs.size > 1) {
            _uiState.update {
                it.copy(breadcrumbs = it.breadcrumbs.dropLast(1))
            }
            loadFirstPage()
            return true
        }
        return false
    }

    fun setSortOrder(order: SortOrder) {
        if (_uiState.value.sortOrder == order) return
        _uiState.update { it.copy(sortOrder = order) }
        loadFirstPage()
    }

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            clearSearch()
            return
        }
        _uiState.update {
            it.copy(
                searchQuery = trimmed,
                isSearchMode = true
            )
        }
        loadFirstPage()
    }

    fun clearSearch() {
        if (!_uiState.value.isSearchMode && _uiState.value.searchQuery.isEmpty()) return
        _uiState.update {
            it.copy(
                searchQuery = "",
                isSearchMode = false
            )
        }
        loadFirstPage()
    }

    fun refresh() {
        val tab = _uiState.value.mainTab
        if (tab == MainTab.LIBRARY) {
            loadFirstPage()
        }
    }

    fun loadMore() {
        val state = _uiState.value
        val token = state.nextPageToken ?: return
        if (state.isLoading || state.isLoadingMore) return

        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isLoadingMore = true, errorMessage = null, isAuthError = false)
            }
            try {
                val page = fetchPage(state, pageToken = token)
                val filtered = filterForState(state, page.files)
                _uiState.update { current ->
                    val existingIds = current.files.asSequence().map { it.id }.toHashSet()
                    val merged = current.files + filtered.filter { it.id !in existingIds }
                    current.copy(
                        files = merged,
                        nextPageToken = page.nextPageToken,
                        isLoadingMore = false
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val (msg, authErr) = mapError(t)
                _uiState.update {
                    it.copy(
                        isLoadingMore = false,
                        errorMessage = msg,
                        isAuthError = authErr
                    )
                }
            }
        }
    }

    private fun loadFirstPage() {
        loadJob?.cancel()
        val snapshot = _uiState.value
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isLoadingMore = false,
                    errorMessage = null,
                    isAuthError = false,
                    nextPageToken = null
                )
            }
            try {
                val firstPage = fetchPage(snapshot, pageToken = null)
                val firstFiltered = filterForState(snapshot, firstPage.files)
                var nextToken = firstPage.nextPageToken
                _uiState.update {
                    it.copy(
                        files = firstFiltered,
                        nextPageToken = nextToken,
                        isLoading = false,
                        errorMessage = null,
                        isAuthError = false
                    )
                }

                // When browsing a folder, automatically continue paginating remaining pages
                // in the background so folders with >200 files are complete without stopping at page 1.
                val shouldAutoDrainFolder = snapshot.mainTab == MainTab.LIBRARY &&
                    snapshot.libraryFolderMode &&
                    !snapshot.isSearchMode
                var extraPages = 0
                while (shouldAutoDrainFolder && !nextToken.isNullOrBlank() && extraPages < MAX_AUTO_FOLDER_PAGES) {
                    _uiState.update { it.copy(isLoadingMore = true) }
                    val nextPage = fetchPage(snapshot, pageToken = nextToken)
                    val nextFiltered = filterForState(snapshot, nextPage.files)
                    nextToken = nextPage.nextPageToken
                    extraPages++
                    _uiState.update { current ->
                        val existingIds = current.files.asSequence().map { it.id }.toHashSet()
                        val merged = current.files + nextFiltered.filter { it.id !in existingIds }
                        current.copy(
                            files = merged,
                            nextPageToken = nextToken,
                            isLoadingMore = false
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val (msg, authErr) = mapError(t)
                _uiState.update { current ->
                    // If page 1 already loaded and a background page failed, keep page 1 visible
                    if (current.files.isNotEmpty() && !current.isLoading) {
                        current.copy(
                            isLoadingMore = false,
                            errorMessage = msg,
                            isAuthError = authErr
                        )
                    } else {
                        current.copy(
                            files = emptyList(),
                            nextPageToken = null,
                            isLoading = false,
                            isLoadingMore = false,
                            errorMessage = msg,
                            isAuthError = authErr
                        )
                    }
                }
            }
        }
    }

    private suspend fun fetchPage(state: BrowserUiState, pageToken: String?) = when {
        state.isSearchMode && state.searchQuery.isNotBlank() -> {
            driveRepository.searchFiles(
                query = state.searchQuery,
                sortOrder = state.sortOrder,
                pageToken = pageToken
            )
        }
        state.mainTab == MainTab.LIBRARY && state.libraryFolderMode -> {
            val folderId = state.breadcrumbs.lastOrNull()?.id ?: "root"
            driveRepository.listFiles(
                folderId = folderId,
                sortOrder = state.sortOrder,
                pageToken = pageToken
            )
        }
        else -> {
            when (state.mediaCategory) {
                MediaCategory.AUDIO -> driveRepository.listAudioFiles(
                    sortOrder = state.sortOrder,
                    pageToken = pageToken
                )
                MediaCategory.VIDEO -> driveRepository.listVideoFiles(
                    sortOrder = state.sortOrder,
                    pageToken = pageToken,
                    includeAudio = settingsStore.settings.value.showAudioInVideoTab
                )
                MediaCategory.IMAGE -> driveRepository.listImageFiles(
                    sortOrder = state.sortOrder,
                    pageToken = pageToken
                )
            }
        }
    }

    private fun filterForState(state: BrowserUiState, files: List<DriveFile>): List<DriveFile> {
        if (state.isSearchMode || state.mainTab != MainTab.LIBRARY) return files
        val allowAudioInVideo = settingsStore.settings.value.showAudioInVideoTab
        return if (state.libraryFolderMode) {
            files.filter { file ->
                file.isFolder || matchesCategory(file, state.mediaCategory, allowAudioInVideo)
            }
        } else {
            // "All Audio / All Video / All Images" must NEVER include folders or wrong media types.
            files.filter { file ->
                !file.isFolder && matchesCategory(file, state.mediaCategory, allowAudioInVideo)
            }
        }
    }

    private fun matchesCategory(
        file: DriveFile,
        category: MediaCategory,
        allowAudioInVideo: Boolean
    ): Boolean = when (category) {
        MediaCategory.AUDIO -> file.isAudio
        MediaCategory.VIDEO -> if (allowAudioInVideo) (file.isVideo || file.isAudio) else file.isVideo
        MediaCategory.IMAGE -> file.isImage
    }

    private fun mapError(t: Throwable): Pair<String, Boolean> = when (t) {
        is DriveApiException.Unauthorized ->
            (t.message?.takeIf { it.isNotBlank() } ?: "登录凭证已过期，请重新登录") to true
        is DriveApiException.Forbidden ->
            (t.message?.takeIf { it.isNotBlank() } ?: "没有权限访问该资源 (403)") to false
        is DriveApiException.NotFound ->
            (t.message?.takeIf { it.isNotBlank() } ?: "找不到指定目录或文件 (404)") to false
        is DriveApiException.NetworkError ->
            (t.message?.takeIf { it.isNotBlank() } ?: "网络连接失败，请检查网络或代理") to false
        is DriveApiException.ApiError ->
            (t.message?.takeIf { it.isNotBlank() } ?: "Google Drive 接口异常") to false
        else ->
            (t.message?.takeIf { it.isNotBlank() } ?: "加载失败，请稍后重试") to false
    }

    companion object {
        private const val MAX_AUTO_FOLDER_PAGES = 25
    }
}
