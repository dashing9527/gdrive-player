package com.jackma.driveplayer.ui.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.bookshelf.BookEntry
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.model.SortOrder
import com.jackma.driveplayer.data.playback.ChapterUtils
import com.jackma.driveplayer.data.playback.PlaybackProgress
import com.jackma.driveplayer.data.settings.VinylCoverSource
import com.jackma.driveplayer.ui.components.AppIcons
import com.jackma.driveplayer.ui.components.DriveFolderPickerDialog
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun BookshelfTabContent(
    onPlayBook: (book: BookEntry, startFile: DriveFile, episodes: List<DriveFile>) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val app = GDrivePlayerApp.instance
    val books by app.bookshelfStore.books.collectAsState()
    val progressMap by app.playbackHistoryStore.progressMapFlow.collectAsState()
    val scope = rememberCoroutineScope()

    var isScanning by remember { mutableStateOf(false) }
    var editingCoverBook by remember { mutableStateOf<BookEntry?>(null) }

    fun scanDriveForBooks() {
        if (isScanning) return
        isScanning = true
        scope.launch {
            try {
                app.vinylCoverRepository.ensureLoaded(forceRefresh = false)
                val folders = app.driveRepository.listAllFoldersInFolder("root")
                var addedCount = 0
                for (folder in folders) {
                    val allSubFiles = app.driveRepository.listAllFilesInFolder(
                        folderId = folder.id,
                        sortOrder = SortOrder.NAME_ASC
                    )

                    val audios = ChapterUtils.sortNaturally(allSubFiles.filter { it.isAudio })
                    if (audios.isNotEmpty()) {
                        val coverFromVinyl = app.vinylCoverRepository
                            .resolveCoverUrlsForTrack(folder.name)
                            .firstOrNull()
                            ?: app.vinylCoverRepository
                                .resolveCoverUrlsForTrack(audios.first().name)
                                .firstOrNull()
                        val folderImage = allSubFiles.firstOrNull { it.isImage }
                            ?.let { app.driveRepository.mediaDownloadUrl(it.id) }
                        app.bookshelfStore.upsertBook(
                            folderId = folder.id,
                            title = folder.name,
                            episodes = audios,
                            coverUrl = coverFromVinyl ?: folderImage,
                            replaceAll = true
                        )
                        addedCount++
                    }
                }
                if (addedCount > 0) {
                    onShowMessage("已从云盘扫描到 $addedCount 本有声书")
                } else {
                    onShowMessage("根目录文件夹下未发现音频，可在「媒体库」进入子目录播放后自动加入书架")
                }
            } catch (e: Exception) {
                onShowMessage("扫描书架失败：${e.message ?: "请检查网络"}")
            } finally {
                isScanning = false
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "共 ${books.size} 本书 · 独立记忆进度",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(
                onClick = { scanDriveForBooks() },
                enabled = !isScanning,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                if (isScanning) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("扫描中...")
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("扫描云盘书架")
                }
            }
        }

        if (books.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.AudioFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(52.dp)
                    )
                    Text(
                        text = "书架还是空的",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "点上方「扫描云盘书架」，或在「媒体库」进入小说文件夹播放任意一集，会自动加入书架并按章节号自然排序。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { scanDriveForBooks() },
                        enabled = !isScanning,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("立即扫描云盘")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(books, key = { it.folderId }) { book ->
                    BookCard(
                        book = book,
                        progressMap = progressMap,
                        onContinue = {
                            val episodes = ChapterUtils.sortNaturally(book.episodes)
                            if (episodes.isNotEmpty()) {
                                val target = episodes.firstOrNull { it.id == book.currentFileId }
                                    ?: episodes.first()
                                onPlayBook(book, target, episodes)
                            }
                        },
                        onPlayLatestUnfinished = {
                            val episodes = ChapterUtils.sortNaturally(book.episodes)
                            if (episodes.isNotEmpty()) {
                                val firstUnfinished = episodes.firstOrNull { ep ->
                                    progressMap[ep.id]?.isFinished != true
                                } ?: episodes.last()
                                onPlayBook(book, firstUnfinished, episodes)
                            }
                        },
                        onConfigureCover = { editingCoverBook = book },
                        onRemove = { app.bookshelfStore.removeBook(book.folderId) }
                    )
                }
            }
        }
    }

    if (editingCoverBook != null) {
        BookCoverConfigDialog(
            book = editingCoverBook!!,
            onDismiss = { editingCoverBook = null },
            onSave = { sourceOverride, folderId, folderName, randomCount ->
                val savedTitle = editingCoverBook?.title ?: "本书"
                app.bookshelfStore.updateBookCoverConfig(
                    folderId = editingCoverBook!!.folderId,
                    sourceOverride = sourceOverride,
                    coverFolderId = folderId,
                    coverFolderName = folderName,
                    randomCount = randomCount
                )
                app.vinylCoverRepository.invalidateCache()
                editingCoverBook = null
                onShowMessage("已更新「$savedTitle」人物图配置并即时生效")
            }
        )
    }
}

@Composable
private fun BookCoverConfigDialog(
    book: BookEntry,
    onDismiss: () -> Unit,
    onSave: (VinylCoverSource?, String?, String?, Int?) -> Unit
) {
    var selectedSource by remember(book) { mutableStateOf(book.coverSourceOverride) }
    var folderId by remember(book) { mutableStateOf(book.coverFolderId) }
    var folderName by remember(book) { mutableStateOf(book.coverFolderName) }
    var randomCount by remember(book) { mutableStateOf(book.coverRandomCount ?: 3) }
    var showFolderPicker by remember { mutableStateOf(false) }

    val sourceOptions: List<Pair<VinylCoverSource?, String>> = listOf(
        null to "跟随全局设置",
        VinylCoverSource.JSON to "JSON 映射 (vinyl.json)",
        VinylCoverSource.AUTO_FOLDER to "自动匹配云盘图片文件夹",
        VinylCoverSource.OFF to "关闭人物图"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "人物图设置 · ${book.title}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sourceOptions.forEach { (src, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedSource = src }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedSource == src,
                            onClick = { selectedSource = src }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                if (selectedSource == VinylCoverSource.AUTO_FOLDER) {
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { showFolderPicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (!folderName.isNullOrBlank()) {
                                "图片文件夹：$folderName"
                            } else {
                                "选择云盘图片文件夹"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = "未模糊命中时随机抽取张数：",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1, 2, 3, 4, 6, 0).forEach { cnt ->
                            val label = if (cnt == 0) "全部" else "${cnt}张"
                            val active = randomCount == cnt
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { randomCount = cnt }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        selectedSource,
                        if (selectedSource == VinylCoverSource.AUTO_FOLDER) folderId else null,
                        if (selectedSource == VinylCoverSource.AUTO_FOLDER) folderName else null,
                        if (selectedSource == VinylCoverSource.AUTO_FOLDER) randomCount else null
                    )
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showFolderPicker) {
        DriveFolderPickerDialog(
            title = "选择「${book.title}」人物图文件夹",
            onDismiss = { showFolderPicker = false },
            onSelectFolder = { id, name ->
                folderId = id
                folderName = name
                showFolderPicker = false
            }
        )
    }
}

@Composable
private fun BookCard(
    book: BookEntry,
    progressMap: Map<String, PlaybackProgress>,
    onContinue: () -> Unit,
    onPlayLatestUnfinished: () -> Unit,
    onConfigureCover: () -> Unit,
    onRemove: () -> Unit
) {
    val finishedCount = book.episodes.count { progressMap[it.id]?.isFinished == true }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onContinue)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                // Book Cover
                Box(
                    modifier = Modifier
                        .size(width = 64.dp, height = 82.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    if (!book.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = book.coverUrl,
                            imageLoader = GDrivePlayerApp.instance.imageLoader,
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = AppIcons.AudioFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onRemove,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "移出书架",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "第 ${book.currentEpisodeIndex + 1} / ${book.totalEpisodes} 集 · 已听完 $finishedCount 集",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (!book.currentEpisodeName.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = book.currentEpisodeName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val posText = if (book.durationMs > 0L) {
                        "${formatBookDuration(book.positionMs)} / ${formatBookDuration(book.durationMs)}"
                    } else {
                        formatBookDuration(book.positionMs)
                    }
                    Text(
                        text = "当前进度 $posText",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (book.durationMs > 0L) {
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { book.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onContinue,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1.2f)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("继续收听", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onPlayLatestUnfinished,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("最新未听", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onConfigureCover,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(0.85f)
                ) {
                    Text("人物图", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

private fun formatBookDuration(ms: Long): String {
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
