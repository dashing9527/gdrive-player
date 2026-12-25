package com.jackma.driveplayer.ui.browser

import android.content.ComponentName
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.model.SortOrder
import com.jackma.driveplayer.data.playback.ChapterUtils
import com.jackma.driveplayer.data.playback.LastAudioSession
import com.jackma.driveplayer.data.playback.LiveAudioState
import com.jackma.driveplayer.data.playback.PlaybackProgress
import com.jackma.driveplayer.player.AudioPlaybackService
import com.jackma.driveplayer.ui.bookshelf.BookshelfTabContent
import com.jackma.driveplayer.ui.components.AppIcons
import com.jackma.driveplayer.ui.components.ErrorStateView
import com.jackma.driveplayer.ui.components.MiniVinylBadge
import com.jackma.driveplayer.ui.components.OAuthConfigDialog
import com.jackma.driveplayer.ui.components.PlayingEqualizerBars
import com.jackma.driveplayer.ui.components.rememberVinylCoverState
import com.jackma.driveplayer.ui.profile.ProfileTabContent
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    onOpenVideo: (DriveFile) -> Unit,
    onOpenImage: (DriveFile) -> Unit,
    onOpenAudio: (DriveFile) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: BrowserViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val authManager = GDrivePlayerApp.instance.authManager
    val historyStore = GDrivePlayerApp.instance.playbackHistoryStore
    val progressMap by historyStore.progressMapFlow.collectAsState()
    val historyList by historyStore.historyFlow.collectAsState()
    val lastAudioSession by historyStore.lastAudioSessionFlow.collectAsState()
    val liveAudioState by GDrivePlayerApp.instance.liveAudioState.collectAsState()
    val settings by GDrivePlayerApp.instance.settingsStore.settings.collectAsState()

    val miniTrackName = if (liveAudioState.isServiceActive) {
        liveAudioState.currentTitle.ifBlank { lastAudioSession?.currentFile?.name.orEmpty() }
    } else {
        lastAudioSession?.currentFile?.name.orEmpty()
    }
    val miniFileId = if (liveAudioState.isServiceActive) {
        liveAudioState.currentFileId.takeIf { it.isNotBlank() }
    } else {
        lastAudioSession?.currentFile?.id
    }
    val (miniCoverUrl, _) = rememberVinylCoverState(
        trackName = miniTrackName,
        isPlaying = liveAudioState.isServiceActive && liveAudioState.isPlaying,
        intervalSeconds = settings.coverRotationIntervalSeconds,
        fileId = miniFileId
    )

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var searchInputOpen by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showConfigDialog by remember { mutableStateOf(false) }

    // Connect lightweight MediaController for direct Play/Pause on the Floating Mini Player
    var miniController by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(context) {
        val token = SessionToken(context, ComponentName(context, AudioPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            {
                try {
                    miniController = future.get()
                } catch (_: Exception) {
                    // Service not active yet; mini bar falls back to saved session
                }
            },
            ContextCompat.getMainExecutor(context)
        )
        onDispose {
            MediaController.releaseFuture(future)
            miniController = null
        }
    }

    val inFolderView = viewModel.isInFolderView()
    val showDriveControls = uiState.mainTab == MainTab.LIBRARY

    BackHandler(
        enabled = searchInputOpen || uiState.isSearchMode || (inFolderView && uiState.breadcrumbs.size > 1)
    ) {
        if (searchInputOpen && !uiState.isSearchMode) {
            searchInputOpen = false
            searchText = ""
        } else {
            val handled = viewModel.navigateUp()
            if (handled && !viewModel.uiState.value.isSearchMode) {
                searchInputOpen = false
                searchText = ""
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    if (showDriveControls && (searchInputOpen || uiState.isSearchMode)) {
                        IconButton(
                            onClick = {
                                searchInputOpen = false
                                searchText = ""
                                viewModel.clearSearch()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "关闭搜索"
                            )
                        }
                    } else if (inFolderView && uiState.breadcrumbs.size > 1) {
                        IconButton(onClick = { viewModel.navigateUp() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回上级"
                            )
                        }
                    }
                },
                title = {
                    if (showDriveControls && (searchInputOpen || uiState.isSearchMode)) {
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            placeholder = { Text("搜索云盘文件...") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { viewModel.search(searchText) }
                            ),
                            trailingIcon = {
                                if (searchText.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            searchText = ""
                                            if (uiState.isSearchMode) {
                                                viewModel.clearSearch()
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "清除"
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 4.dp)
                        )
                    } else {
                        val topTitle = when (uiState.mainTab) {
                            MainTab.BOOKSHELF -> "我的书架"
                            MainTab.LIBRARY -> "GDrive Player"
                            MainTab.RECENT -> "最近播放"
                            MainTab.PROFILE -> "我的"
                        }
                        Text(
                            text = topTitle,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (showDriveControls) {
                        IconButton(
                            onClick = {
                                if (searchInputOpen || uiState.isSearchMode) {
                                    viewModel.search(searchText)
                                } else {
                                    searchInputOpen = true
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "搜索"
                            )
                        }
                        IconButton(onClick = { viewModel.refresh() }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "刷新"
                            )
                        }
                        Box {
                            IconButton(onClick = { sortMenuExpanded = true }) {
                                Icon(
                                    imageVector = AppIcons.Sort,
                                    contentDescription = "排序"
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false }
                            ) {
                                SortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text(order.label) },
                                        trailingIcon = if (uiState.sortOrder == order) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            sortMenuExpanded = false
                                            viewModel.setSortOrder(order)
                                        }
                                    )
                                }
                            }
                        }
                    } else if (uiState.mainTab == MainTab.RECENT && historyList.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                historyStore.clearHistory()
                                scope.launch {
                                    snackbarHostState.showSnackbar("已清空最近播放记录")
                                }
                            }
                        ) {
                            Text("清空")
                        }
                    } else if (uiState.mainTab == MainTab.PROFILE) {
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "设置"
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
            ) {
                val hasActiveMini = liveAudioState.isServiceActive ||
                    (lastAudioSession != null && lastAudioSession!!.currentFile != null)
                if (hasActiveMini) {
                    FloatingMiniAudioPlayer(
                        liveState = liveAudioState,
                        savedSession = lastAudioSession,
                        coverImageUrl = miniCoverUrl,
                        onTogglePlayPause = {
                            val mc = miniController
                            if (liveAudioState.isServiceActive && mc != null && mc.mediaItemCount > 0) {
                                if (mc.isPlaying) mc.pause() else mc.play()
                            } else {
                                // Cold start after process kill: prefer full book queue if track belongs to a book
                                val session = lastAudioSession ?: return@FloatingMiniAudioPlayer
                                val target = session.currentFile ?: return@FloatingMiniAudioPlayer
                                val matchedBook = GDrivePlayerApp.instance.bookshelfStore.findBookByFileId(target.id)
                                val fullQueue = if (matchedBook != null && matchedBook.episodes.isNotEmpty()) {
                                    ChapterUtils.sortNaturally(matchedBook.episodes)
                                } else {
                                    session.queue
                                }
                                GDrivePlayerApp.instance.currentBookFolderId =
                                    matchedBook?.folderId ?: session.folderId ?: target.parentId
                                GDrivePlayerApp.instance.currentBookTitle =
                                    matchedBook?.title ?: session.folderName
                                GDrivePlayerApp.instance.currentMediaList = fullQueue
                                GDrivePlayerApp.instance.markExplicitAudioStart(target.id)
                                onOpenAudio(target)
                            }
                        },
                        onOpenPlayer = {
                            if (liveAudioState.isServiceActive) {
                                val currentId = liveAudioState.currentFileId
                                val savedQueue = lastAudioSession?.queue.orEmpty()
                                if (GDrivePlayerApp.instance.currentMediaList.isEmpty() && savedQueue.isNotEmpty()) {
                                    GDrivePlayerApp.instance.currentMediaList = savedQueue
                                }
                                val target = GDrivePlayerApp.instance.currentMediaList
                                    .firstOrNull { it.id == currentId }
                                    ?: DriveFile(
                                        id = currentId,
                                        name = liveAudioState.currentTitle.ifBlank { currentId },
                                        mimeType = "audio/mpeg"
                                    )
                                // Do NOT mark explicit start: keep live service playback untouched!
                                onOpenAudio(target)
                            } else {
                                val session = lastAudioSession ?: return@FloatingMiniAudioPlayer
                                val target = session.currentFile ?: return@FloatingMiniAudioPlayer
                                val matchedBook = GDrivePlayerApp.instance.bookshelfStore.findBookByFileId(target.id)
                                val fullQueue = if (matchedBook != null && matchedBook.episodes.isNotEmpty()) {
                                    ChapterUtils.sortNaturally(matchedBook.episodes)
                                } else {
                                    session.queue
                                }
                                GDrivePlayerApp.instance.currentBookFolderId =
                                    matchedBook?.folderId ?: session.folderId ?: target.parentId
                                GDrivePlayerApp.instance.currentBookTitle =
                                    matchedBook?.title ?: session.folderName
                                GDrivePlayerApp.instance.currentMediaList = fullQueue
                                GDrivePlayerApp.instance.markExplicitAudioStart(target.id)
                                onOpenAudio(target)
                            }
                        }
                    )
                }

                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    NavigationBarItem(
                        selected = uiState.mainTab == MainTab.BOOKSHELF,
                        onClick = {
                            searchInputOpen = false
                            searchText = ""
                            viewModel.selectMainTab(MainTab.BOOKSHELF)
                        },
                        icon = { Icon(imageVector = AppIcons.Folder, contentDescription = null) },
                        label = { Text(MainTab.BOOKSHELF.label) }
                    )
                    NavigationBarItem(
                        selected = uiState.mainTab == MainTab.LIBRARY,
                        onClick = {
                            searchInputOpen = false
                            searchText = ""
                            viewModel.selectMainTab(MainTab.LIBRARY)
                        },
                        icon = { Icon(imageVector = AppIcons.AudioFile, contentDescription = null) },
                        label = { Text(MainTab.LIBRARY.label) }
                    )
                    NavigationBarItem(
                        selected = uiState.mainTab == MainTab.RECENT,
                        onClick = {
                            searchInputOpen = false
                            searchText = ""
                            viewModel.selectMainTab(MainTab.RECENT)
                        },
                        icon = { Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null) },
                        label = { Text(MainTab.RECENT.label) }
                    )
                    NavigationBarItem(
                        selected = uiState.mainTab == MainTab.PROFILE,
                        onClick = {
                            searchInputOpen = false
                            searchText = ""
                            viewModel.selectMainTab(MainTab.PROFILE)
                        },
                        icon = { Icon(imageVector = Icons.Default.Person, contentDescription = null) },
                        label = { Text(MainTab.PROFILE.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        when (uiState.mainTab) {
            MainTab.BOOKSHELF -> {
                BookshelfTabContent(
                    onPlayBook = { book, startFile, episodes ->
                        GDrivePlayerApp.instance.currentBookFolderId = book.folderId
                        GDrivePlayerApp.instance.currentBookTitle = book.title
                        GDrivePlayerApp.instance.currentMediaList = episodes
                        GDrivePlayerApp.instance.markExplicitAudioStart(startFile.id)
                        onOpenAudio(startFile)
                    },
                    onShowMessage = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    modifier = Modifier.padding(innerPadding)
                )
            }

            MainTab.PROFILE -> {
                ProfileTabContent(
                    onOpenSettings = onOpenSettings,
                    onResumeLastAudio = { file, queue ->
                        val matchedBook = GDrivePlayerApp.instance.bookshelfStore.findBookByFileId(file.id)
                        val fullQueue = if (matchedBook != null && matchedBook.episodes.isNotEmpty()) {
                            ChapterUtils.sortNaturally(matchedBook.episodes)
                        } else {
                            queue
                        }
                        GDrivePlayerApp.instance.currentBookFolderId =
                            matchedBook?.folderId ?: lastAudioSession?.folderId ?: file.parentId
                        GDrivePlayerApp.instance.currentBookTitle =
                            matchedBook?.title ?: lastAudioSession?.folderName
                        GDrivePlayerApp.instance.currentMediaList = fullQueue
                        GDrivePlayerApp.instance.markExplicitAudioStart(file.id)
                        onOpenAudio(file)
                    },
                    onOpenOAuthConfig = { showConfigDialog = true },
                    onShowMessage = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    modifier = Modifier.padding(innerPadding)
                )
            }

            MainTab.RECENT -> {
                RecentPlaybackTab(
                    history = historyList,
                    liveAudioState = liveAudioState,
                    activeCoverUrl = miniCoverUrl,
                    onOpenProgress = { item ->
                        val file = item.toDriveFile()
                        if (item.isVideo) {
                            onOpenVideo(file)
                        } else {
                            val matchedBook = GDrivePlayerApp.instance.bookshelfStore.findBookByFileId(file.id)
                            val savedSession = lastAudioSession
                            GDrivePlayerApp.instance.currentMediaList = when {
                                matchedBook != null && matchedBook.episodes.isNotEmpty() ->
                                    ChapterUtils.sortNaturally(matchedBook.episodes)
                                savedSession != null && savedSession.queue.any { it.id == file.id } ->
                                    savedSession.queue
                                else ->
                                    historyList.filter { it.isAudio }.map { it.toDriveFile() }
                                        .ifEmpty { listOf(file) }
                            }
                            GDrivePlayerApp.instance.currentBookFolderId =
                                matchedBook?.folderId
                                    ?: savedSession?.takeIf { it.queue.any { q -> q.id == file.id } }?.folderId
                                    ?: file.parentId
                            GDrivePlayerApp.instance.currentBookTitle =
                                matchedBook?.title
                                    ?: savedSession?.takeIf { it.queue.any { q -> q.id == file.id } }?.folderName
                            GDrivePlayerApp.instance.markExplicitAudioStart(file.id)
                            onOpenAudio(file)
                        }
                    },
                    onDeleteProgress = { fileId -> historyStore.removeHistoryItem(fileId) },
                    modifier = Modifier.padding(innerPadding)
                )
            }

            MainTab.LIBRARY -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    // Studio Segmented Category Bar: 音频 | 视频 | 图片
                    if (uiState.mainTab == MainTab.LIBRARY && !uiState.isSearchMode) {
                        StudioCategorySegmentedBar(
                            selected = uiState.mediaCategory,
                            onSelect = { viewModel.selectMediaCategory(it) }
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = uiState.libraryFolderMode,
                                    onClick = { viewModel.setLibraryFolderMode(true) },
                                    label = { Text("按文件夹", maxLines = 1, softWrap = false) }
                                )
                                FilterChip(
                                    selected = !uiState.libraryFolderMode,
                                    onClick = { viewModel.setLibraryFolderMode(false) },
                                    label = { Text("全部${uiState.mediaCategory.label}", maxLines = 1, softWrap = false) }
                                )
                            }

                            val audioFiles = uiState.files.filter { it.isAudio }
                            if (uiState.mediaCategory == MediaCategory.AUDIO && audioFiles.isNotEmpty()) {
                                FilledTonalButton(
                                    onClick = {
                                        val sorted = ChapterUtils.sortNaturally(audioFiles)
                                        val currentFolder = uiState.breadcrumbs.lastOrNull()
                                        val queueToPlay = if (inFolderView && currentFolder != null && currentFolder.id != "root") {
                                            GDrivePlayerApp.instance.currentBookFolderId = currentFolder.id
                                            GDrivePlayerApp.instance.currentBookTitle = currentFolder.name
                                            val mergedBook = GDrivePlayerApp.instance.bookshelfStore.upsertBook(
                                                folderId = currentFolder.id,
                                                title = currentFolder.name,
                                                episodes = sorted
                                            )
                                            mergedBook?.episodes?.takeIf { it.isNotEmpty() } ?: sorted
                                        } else {
                                            val matchedBook = GDrivePlayerApp.instance.bookshelfStore.findBookByFileId(sorted.first().id)
                                            GDrivePlayerApp.instance.currentBookFolderId = matchedBook?.folderId
                                            GDrivePlayerApp.instance.currentBookTitle = matchedBook?.title
                                            matchedBook?.episodes?.takeIf { it.isNotEmpty() }
                                                ?.let { ChapterUtils.sortNaturally(it) }
                                                ?: sorted
                                        }
                                        GDrivePlayerApp.instance.currentMediaList = queueToPlay
                                        GDrivePlayerApp.instance.markExplicitAudioStart(queueToPlay.first().id)
                                        onOpenAudio(queueToPlay.first())
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("连播整本", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }

                    if (inFolderView && !uiState.isSearchMode) {
                        BreadcrumbBar(
                            breadcrumbs = uiState.breadcrumbs,
                            onClickBreadcrumb = { index -> viewModel.navigateToBreadcrumb(index) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        when {
                            uiState.isLoading && uiState.files.isEmpty() -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }

                            uiState.errorMessage != null && uiState.files.isEmpty() -> {
                                ErrorStateView(
                                    message = uiState.errorMessage.orEmpty(),
                                    isAuthError = uiState.isAuthError,
                                    onRetry = { viewModel.refresh() },
                                    onReLogin = { authManager.signOut() },
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }

                            uiState.files.isEmpty() -> {
                                Text(
                                    text = when {
                                        uiState.isSearchMode -> "云盘里没找到匹配的文件"
                                        uiState.mainTab == MainTab.LIBRARY && !uiState.libraryFolderMode ->
                                            "云盘里还没有${uiState.mediaCategory.label}文件"
                                        else -> "这个文件夹是空的"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }

                            // 2-column Photo Grid when browsing All Images (Content is Hero)
                            uiState.mainTab == MainTab.LIBRARY &&
                                uiState.mediaCategory == MediaCategory.IMAGE &&
                                !uiState.libraryFolderMode &&
                                !uiState.isSearchMode -> {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(2),
                                    contentPadding = PaddingValues(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(
                                        items = uiState.files,
                                        key = { it.id }
                                    ) { file ->
                                        ImageGridCard(
                                            file = file,
                                            onClick = {
                                                GDrivePlayerApp.instance.currentMediaList =
                                                    uiState.files.filter { it.isImage }
                                                onOpenImage(file)
                                            }
                                        )
                                    }
                                    if (uiState.nextPageToken != null) {
                                        item(
                                            key = "grid_load_more",
                                            span = { GridItemSpan(2) }
                                        ) {
                                            LaunchedEffect(uiState.nextPageToken) {
                                                viewModel.loadMore()
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(16.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (uiState.isLoadingMore) {
                                                    CircularProgressIndicator(modifier = Modifier.size(26.dp))
                                                } else {
                                                    TextButton(onClick = { viewModel.loadMore() }) {
                                                        Text("加载更多")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            else -> {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(
                                        items = uiState.files,
                                        key = { it.id }
                                    ) { file ->
                                        val isCurrentlyPlaying = liveAudioState.isServiceActive &&
                                            liveAudioState.currentFileId == file.id
                                        DriveFileRow(
                                            file = file,
                                            progress = progressMap[file.id],
                                            isActivePlaying = isCurrentlyPlaying,
                                            isActivelySpinning = isCurrentlyPlaying && liveAudioState.isPlaying,
                                            activeCoverUrl = if (isCurrentlyPlaying) miniCoverUrl else null,
                                            livePositionMs = if (isCurrentlyPlaying) liveAudioState.positionMs else null,
                                            liveDurationMs = if (isCurrentlyPlaying) liveAudioState.durationMs else null,
                                            onClick = {
                                                when {
                                                    file.isFolder -> {
                                                        searchInputOpen = false
                                                        searchText = ""
                                                        viewModel.openFolder(file)
                                                    }
                                                    file.isVideo -> onOpenVideo(file)
                                                    file.isImage -> {
                                                        GDrivePlayerApp.instance.currentMediaList =
                                                            uiState.files.filter { it.isImage }
                                                        onOpenImage(file)
                                                    }
                                                    file.isAudio -> {
                                                        val currentFolder = uiState.breadcrumbs.lastOrNull()
                                                        val matchedBook = GDrivePlayerApp.instance.bookshelfStore.findBookByFileId(file.id)
                                                        val pageAudios = ChapterUtils.sortNaturally(
                                                            uiState.files.filter { it.isAudio }
                                                        )
                                                        val queueToPlay = if (inFolderView && !uiState.isSearchMode && currentFolder != null && currentFolder.id != "root") {
                                                            GDrivePlayerApp.instance.currentBookFolderId = currentFolder.id
                                                            GDrivePlayerApp.instance.currentBookTitle = currentFolder.name
                                                            val folderImg = uiState.files.firstOrNull { it.isImage }
                                                                ?.let { GDrivePlayerApp.instance.driveRepository.mediaDownloadUrl(it.id) }
                                                            val mergedBook = GDrivePlayerApp.instance.bookshelfStore.upsertBook(
                                                                folderId = currentFolder.id,
                                                                title = currentFolder.name,
                                                                episodes = pageAudios,
                                                                coverUrl = folderImg
                                                            )
                                                            mergedBook?.episodes?.takeIf { it.isNotEmpty() } ?: pageAudios
                                                        } else if (matchedBook != null && matchedBook.episodes.isNotEmpty()) {
                                                            // Search or All Audio hit belonging to a book: use full book queue
                                                            GDrivePlayerApp.instance.currentBookFolderId = matchedBook.folderId
                                                            GDrivePlayerApp.instance.currentBookTitle = matchedBook.title
                                                            ChapterUtils.sortNaturally(matchedBook.episodes)
                                                        } else {
                                                            // Search / All Audio hit not yet in bookshelf: preserve Drive parentId
                                                            // (unless it is already known to be Drive root) so Service validates & expands.
                                                            val candidateParent = file.parentId?.takeIf {
                                                                !GDrivePlayerApp.instance.driveRepository.isKnownRootFolderId(it)
                                                            }
                                                            GDrivePlayerApp.instance.currentBookFolderId = candidateParent
                                                            GDrivePlayerApp.instance.currentBookTitle = null
                                                            pageAudios
                                                        }
                                                        GDrivePlayerApp.instance.currentMediaList = queueToPlay
                                                        GDrivePlayerApp.instance.markExplicitAudioStart(file.id)
                                                        onOpenAudio(file)
                                                    }
                                                    else -> {
                                                        scope.launch {
                                                            snackbarHostState.showSnackbar("暂不支持预览此文件类型")
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }

                                    if (uiState.nextPageToken != null) {
                                        item(key = "load_more_footer") {
                                            LaunchedEffect(uiState.nextPageToken) {
                                                viewModel.loadMore()
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(16.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (uiState.isLoadingMore) {
                                                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                                } else {
                                                    TextButton(onClick = { viewModel.loadMore() }) {
                                                        Text("加载更多")
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (uiState.errorMessage != null && uiState.files.isNotEmpty()) {
                                        item(key = "inline_error") {
                                            ErrorStateView(
                                                message = uiState.errorMessage.orEmpty(),
                                                isAuthError = uiState.isAuthError,
                                                onRetry = { viewModel.loadMore() },
                                                onReLogin = { authManager.signOut() }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConfigDialog) {
        OAuthConfigDialog(
            initialConfig = authManager.getConfig(),
            onDismiss = { showConfigDialog = false },
            onSave = { newConfig ->
                authManager.saveConfig(newConfig)
                showConfigDialog = false
                scope.launch {
                    snackbarHostState.showSnackbar("OAuth 配置已保存")
                }
            }
        )
    }
}

@Composable
private fun StudioCategorySegmentedBar(
    selected: MediaCategory,
    onSelect: (MediaCategory) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MediaCategory.entries.forEach { category ->
                val isSelected = category == selected
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
                    shadowElevation = if (isSelected) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .clickable { onSelect(category) }
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingMiniAudioPlayer(
    liveState: LiveAudioState,
    savedSession: LastAudioSession?,
    coverImageUrl: String?,
    onTogglePlayPause: () -> Unit,
    onOpenPlayer: () -> Unit
) {
    val isLive = liveState.isServiceActive
    val title = if (isLive) {
        liveState.currentTitle.ifBlank { savedSession?.currentFile?.name ?: "音频播放" }
    } else {
        savedSession?.currentFile?.name ?: return
    }
    val posMs = if (isLive) liveState.positionMs else (savedSession?.positionMs ?: 0L)
    val durMs = if (isLive) liveState.durationMs else (savedSession?.durationMs ?: 0L)
    val isPlaying = isLive && liveState.isPlaying
    val queueCount = if (isLive && liveState.mediaItemCount > 0) {
        liveState.mediaItemCount
    } else {
        savedSession?.queue?.size ?: 1
    }
    val progress = if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenPlayer)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MiniVinylBadge(
                    isPlaying = isPlaying,
                    size = 38.dp,
                    coverImageUrl = coverImageUrl
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isPlaying) {
                            PlayingEqualizerBars(
                                isPlaying = true,
                                width = 14.dp,
                                height = 12.dp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    val prefix = if (isLive) {
                        if (isPlaying) "播放中" else "已暂停"
                    } else {
                        "上次听到"
                    }
                    Text(
                        text = "$prefix ${formatProgressDuration(posMs)}" +
                            (if (durMs > 0L) " / ${formatProgressDuration(durMs)}" else "") +
                            " · ${queueCount}首",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (isPlaying) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) AppIcons.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            if (progress > 0f) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            }
        }
    }
}

@Composable
private fun ImageGridCard(
    file: DriveFile,
    onClick: () -> Unit
) {
    val thumbUrl = file.thumbnailLink?.takeIf { it.isNotBlank() }
        ?: GDrivePlayerApp.instance.driveRepository.mediaDownloadUrl(file.id)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = thumbUrl,
                imageLoader = GDrivePlayerApp.instance.imageLoader,
                contentDescription = file.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f))
                        )
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecentPlaybackTab(
    history: List<PlaybackProgress>,
    liveAudioState: LiveAudioState,
    activeCoverUrl: String?,
    onOpenProgress: (PlaybackProgress) -> Unit,
    onDeleteProgress: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (history.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "还没有播放记录\n播过的音频和视频会自动记在这里",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(history, key = { it.fileId }) { item ->
            val isLiveCurrent = liveAudioState.isServiceActive && liveAudioState.currentFileId == item.fileId
            val displayPos = if (isLiveCurrent) liveAudioState.positionMs else item.positionMs
            val displayDur = if (isLiveCurrent && liveAudioState.durationMs > 0L) {
                liveAudioState.durationMs
            } else {
                item.durationMs
            }
            val frac = if (displayDur > 0L) (displayPos.toFloat() / displayDur.toFloat()).coerceIn(0f, 1f) else 0f

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenProgress(item) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isVideo = item.isVideo
                    if (isLiveCurrent && !isVideo) {
                        MiniVinylBadge(
                            isPlaying = liveAudioState.isPlaying,
                            size = 44.dp,
                            coverImageUrl = activeCoverUrl
                        )
                    } else {
                        val icon = if (isVideo) AppIcons.VideoFile else AppIcons.AudioFile
                        val bgTint = if (isLiveCurrent) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                        val iconTint = if (isLiveCurrent) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(bgTint),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isLiveCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = (if (isLiveCurrent && liveAudioState.isPlaying) "正在播放 " else "已播 ") +
                                formatProgressDuration(displayPos) +
                                if (displayDur > 0L) " / ${formatProgressDuration(displayDur)}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (displayDur > 0L) {
                            Spacer(modifier = Modifier.height(5.dp))
                            LinearProgressIndicator(
                                progress = { frac },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                            )
                        }
                    }
                    if (isLiveCurrent) {
                        Spacer(modifier = Modifier.width(8.dp))
                        PlayingEqualizerBars(isPlaying = liveAudioState.isPlaying)
                    }
                    IconButton(onClick = { onDeleteProgress(item.fileId) }) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "删除记录",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BreadcrumbBar(
    breadcrumbs: List<BreadcrumbItem>,
    onClickBreadcrumb: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(breadcrumbs.size) {
        if (breadcrumbs.isNotEmpty()) {
            listState.animateScrollToItem(breadcrumbs.lastIndex)
        }
    }

    LazyRow(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(breadcrumbs) { index, item ->
            val isLast = index == breadcrumbs.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isLast) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = !isLast) { onClickBreadcrumb(index) }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
                if (!isLast) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DriveFileRow(
    file: DriveFile,
    progress: PlaybackProgress?,
    isActivePlaying: Boolean,
    isActivelySpinning: Boolean,
    activeCoverUrl: String?,
    livePositionMs: Long?,
    liveDurationMs: Long?,
    onClick: () -> Unit
) {
    val posMs = livePositionMs ?: progress?.positionMs ?: 0L
    val durMs = (liveDurationMs?.takeIf { it > 0L }) ?: progress?.durationMs ?: 0L
    val frac = if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isActivePlaying) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileThumbnail(
                    file = file,
                    isActivePlaying = isActivePlaying,
                    isActivelySpinning = isActivelySpinning,
                    activeCoverUrl = activeCoverUrl
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isActivePlaying) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isActivePlaying) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val subtitle = remember(file.id, file.size, file.modifiedTime, file.isFolder, posMs, durMs, isActivePlaying) {
                        buildFileSubtitle(file, posMs, durMs, isActivePlaying)
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = if (posMs > 0L) FontFamily.Monospace else FontFamily.Default,
                            color = if (posMs > 0L || isActivePlaying) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isActivePlaying) {
                    Spacer(modifier = Modifier.width(8.dp))
                    PlayingEqualizerBars(isPlaying = isActivelySpinning)
                }
            }
            if (durMs > 0L && posMs > 0L) {
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            }
        }
    }
}

@Composable
private fun FileThumbnail(
    file: DriveFile,
    isActivePlaying: Boolean,
    isActivelySpinning: Boolean,
    activeCoverUrl: String?
) {
    if (isActivePlaying && file.isAudio) {
        MiniVinylBadge(
            isPlaying = isActivelySpinning,
            size = 46.dp,
            coverImageUrl = activeCoverUrl
        )
        return
    }

    val thumbUrl = file.thumbnailLink?.takeIf { it.isNotBlank() }
    val shape = RoundedCornerShape(10.dp)

    if (!file.isFolder && thumbUrl != null) {
        AsyncImage(
            model = thumbUrl,
            imageLoader = GDrivePlayerApp.instance.imageLoader,
            contentDescription = file.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(46.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
    } else {
        val icon = when {
            file.isFolder -> AppIcons.Folder
            file.isVideo -> AppIcons.VideoFile
            file.isImage -> AppIcons.ImageFile
            file.isAudio -> AppIcons.AudioFile
            else -> AppIcons.GenericFile
        }
        val bgColor = if (isActivePlaying) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
        val tint = if (isActivePlaying) {
            MaterialTheme.colorScheme.onPrimary
        } else if (file.isAudio || file.isVideo) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(shape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

private fun buildFileSubtitle(
    file: DriveFile,
    posMs: Long,
    durMs: Long,
    isActivePlaying: Boolean
): String {
    val parts = mutableListOf<String>()
    if (isActivePlaying) {
        val progStr = if (durMs > 0L) {
            "当前 ${formatProgressDuration(posMs)} / ${formatProgressDuration(durMs)}"
        } else {
            "当前 ${formatProgressDuration(posMs)}"
        }
        parts += progStr
    } else if (posMs > 0L) {
        val progStr = if (durMs > 0L) {
            "已播 ${formatProgressDuration(posMs)} / ${formatProgressDuration(durMs)}"
        } else {
            "已播 ${formatProgressDuration(posMs)}"
        }
        parts += progStr
    }
    val fileSize: Long? = file.size
    if (!file.isFolder && fileSize != null && fileSize > 0L) {
        parts += formatFileSize(fileSize)
    }
    val modTime: String? = file.modifiedTime
    if (!modTime.isNullOrBlank() && posMs == 0L) {
        parts += formatModifiedTime(modTime)
    }
    return parts.joinToString(" · ")
}

private fun formatProgressDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

private fun formatModifiedTime(iso: String): String {
    val cleaned = iso.replace('T', ' ')
    return if (cleaned.length >= 16) cleaned.substring(0, 16) else cleaned
}
