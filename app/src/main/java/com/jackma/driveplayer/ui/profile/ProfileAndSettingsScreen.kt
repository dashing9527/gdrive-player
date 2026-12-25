package com.jackma.driveplayer.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil.annotation.ExperimentalCoilApi
import com.jackma.driveplayer.BuildConfig
import com.jackma.driveplayer.GDrivePlayerApp
import com.jackma.driveplayer.data.model.AuthState
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.settings.AutoPrecacheNetworkPolicy
import com.jackma.driveplayer.data.settings.ThemeMode
import com.jackma.driveplayer.data.settings.VinylCoverSource
import com.jackma.driveplayer.ui.components.AppIcons
import com.jackma.driveplayer.ui.components.DriveFolderPickerDialog
import com.jackma.driveplayer.ui.components.OAuthConfigDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun ProfileTabContent(
    onOpenSettings: () -> Unit,
    onResumeLastAudio: (DriveFile, List<DriveFile>) -> Unit,
    onOpenOAuthConfig: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val authManager = GDrivePlayerApp.instance.authManager
    val historyStore = GDrivePlayerApp.instance.playbackHistoryStore
    val settingsStore = GDrivePlayerApp.instance.settingsStore

    val authState by authManager.authState.collectAsState()
    val history by historyStore.historyFlow.collectAsState()
    val lastSession by historyStore.lastAudioSessionFlow.collectAsState()
    val settings by settingsStore.settings.collectAsState()

    val email = (authState as? AuthState.SignedIn)?.email ?: "已连接 Google 云盘"
    val initialChar = email.firstOrNull()?.uppercaseChar()?.toString() ?: "G"
    var showSignOutConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Account Header Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initialChar,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Google Drive 只读直连 · 历史记录 ${history.size} 条",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Last Audio Resume Shortcut Card
        val currentAudio = lastSession?.currentFile
        if (lastSession != null && currentAudio != null) {
            Card(
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onResumeLastAudio(currentAudio, lastSession!!.queue)
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AppIcons.AudioFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "继续上次收听",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = currentAudio.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "进度 ${formatSimpleDuration(lastSession!!.positionMs)} / ${formatSimpleDuration(lastSession!!.durationMs)} · 共 ${lastSession!!.queue.size} 首",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "续播",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Menu Card
        Card(
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                ProfileMenuRow(
                    title = "播放与外观设置",
                    subtitle = "续播、倍速 ${settings.defaultPlaybackSpeed}x、快进 ${settings.skipIntervalSeconds}秒、${settings.themeMode.label}",
                    onClick = onOpenSettings
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ProfileMenuRow(
                    title = "OAuth Client ID 配置",
                    subtitle = "查看或切换 Google OAuth 客户端配置",
                    onClick = onOpenOAuthConfig
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ProfileMenuRow(
                    title = "清空播放历史记录",
                    subtitle = "当前已保存 ${history.size} 条进度记录",
                    onClick = {
                        historyStore.clearHistory()
                        onShowMessage("已清空播放历史记录")
                    }
                )
            }
        }

        // Sign Out Card
        Card(
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showSignOutConfirm = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "退出当前 Google 账号",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(modifier = Modifier.height(60.dp))
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text("退出登录") },
            text = { Text("确定要退出当前 Google 账号吗？OAuth 配置与本地播放记录会保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirm = false
                        authManager.signOut()
                    }
                ) {
                    Text("退出", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalCoilApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit
) {
    val settingsStore = GDrivePlayerApp.instance.settingsStore
    val historyStore = GDrivePlayerApp.instance.playbackHistoryStore
    val authManager = GDrivePlayerApp.instance.authManager
    val vinylRepo = GDrivePlayerApp.instance.vinylCoverRepository
    val cacheManager = GDrivePlayerApp.instance.audioCacheManager
    val settings by settingsStore.settings.collectAsState()
    val vinylStatus by vinylRepo.status.collectAsState()
    val cachedItems by cacheManager.cachedItems.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSkipDialog by remember { mutableStateOf(false) }
    var showRepeatDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showOAuthDialog by remember { mutableStateOf(false) }
    var editingDefaultViewCategory by remember { mutableStateOf<String?>(null) }
    var showRotationIntervalDialog by remember { mutableStateOf(false) }
    var showVinylSourceDialog by remember { mutableStateOf(false) }
    var showVinylFolderPicker by remember { mutableStateOf(false) }
    var showVinylRandomCountDialog by remember { mutableStateOf(false) }
    var editingSkipEdge by remember { mutableStateOf<String?>(null) }
    var showCacheManagerDialog by remember { mutableStateOf(false) }
    var showCacheLimitDialog by remember { mutableStateOf(false) }
    var showPrecacheCountDialog by remember { mutableStateOf(false) }
    var showPrecacheNetworkDialog by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                },
                title = { Text("设置") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            SettingsSectionTitle("音频与视频播放")

            SettingsSwitchRow(
                title = "自动续播上次进度",
                subtitle = "杀掉进程重开后，打开音频/视频自动跳转到上次位置",
                checked = settings.autoResumePlayback,
                onCheckedChange = { checked ->
                    settingsStore.update { it.copy(autoResumePlayback = checked) }
                }
            )

            SettingsClickRow(
                title = "默认播放倍速",
                value = "${settings.defaultPlaybackSpeed}x",
                onClick = { showSpeedDialog = true }
            )

            SettingsClickRow(
                title = "快进 / 快退步长",
                value = "${settings.skipIntervalSeconds} 秒",
                onClick = { showSkipDialog = true }
            )

            SettingsClickRow(
                title = "默认循环模式",
                value = repeatModeLabel(settings.defaultRepeatMode),
                onClick = { showRepeatDialog = true }
            )

            SettingsClickRow(
                title = "音频跳过片头",
                value = if (settings.audioSkipIntroSeconds > 0) "${settings.audioSkipIntroSeconds} 秒" else "关闭",
                onClick = { editingSkipEdge = "audio_intro" }
            )

            SettingsClickRow(
                title = "音频跳过片尾",
                value = if (settings.audioSkipOutroSeconds > 0) "${settings.audioSkipOutroSeconds} 秒" else "关闭",
                onClick = { editingSkipEdge = "audio_outro" }
            )

            SettingsClickRow(
                title = "视频跳过片头",
                value = if (settings.videoSkipIntroSeconds > 0) "${settings.videoSkipIntroSeconds} 秒" else "关闭",
                onClick = { editingSkipEdge = "video_intro" }
            )

            SettingsClickRow(
                title = "视频跳过片尾",
                value = if (settings.videoSkipOutroSeconds > 0) "${settings.videoSkipOutroSeconds} 秒" else "关闭",
                onClick = { editingSkipEdge = "video_outro" }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SettingsSectionTitle("唱片人物图与轮换")

            SettingsClickRow(
                title = "全局人物图来源",
                value = settings.vinylCoverSource.label,
                onClick = { showVinylSourceDialog = true }
            )

            if (settings.vinylCoverSource == VinylCoverSource.AUTO_FOLDER) {
                SettingsClickRow(
                    title = "自动匹配图片文件夹",
                    value = settings.vinylAutoFolderName.ifBlank { "未选择" },
                    onClick = { showVinylFolderPicker = true }
                )
                SettingsClickRow(
                    title = "未匹配到时随机张数",
                    value = if (settings.vinylAutoRandomCount <= 0) "全部" else "${settings.vinylAutoRandomCount} 张",
                    onClick = { showVinylRandomCountDialog = true }
                )
                SettingsClickRow(
                    title = "刷新图片文件夹缓存",
                    value = "刷新",
                    onClick = {
                        vinylRepo.invalidateCache()
                        scope.launch { snackbarHostState.showSnackbar("已刷新人物图文件夹缓存") }
                    }
                )
                Text(
                    text = "按文件名模糊匹配（去章节号/互为包含/分词/公共子串），未命中则稳定随机抽取；书架内也可为每本书单独配置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            } else if (settings.vinylCoverSource == VinylCoverSource.JSON) {
                SettingsClickRow(
                    title = "云盘映射配置 (DrivePlayer/vinyl.json)",
                    value = "刷新",
                    onClick = {
                        scope.launch {
                            vinylRepo.ensureLoaded(forceRefresh = true)
                            snackbarHostState.showSnackbar(vinylRepo.status.value.message)
                        }
                    }
                )
                Text(
                    text = vinylStatus.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            SettingsClickRow(
                title = "人物图轮换间隔",
                value = "${settings.coverRotationIntervalSeconds} 秒",
                onClick = { showRotationIntervalDialog = true }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SettingsSectionTitle("界面与浏览")

            SettingsClickRow(
                title = "外观主题",
                value = settings.themeMode.label,
                onClick = { showThemeDialog = true }
            )

            SettingsClickRow(
                title = "音频默认视图",
                value = if (settings.audioDefaultFolderView) "按文件夹" else "全部音频",
                onClick = { editingDefaultViewCategory = "audio" }
            )

            SettingsClickRow(
                title = "视频默认视图",
                value = if (settings.videoDefaultFolderView) "按文件夹" else "全部视频",
                onClick = { editingDefaultViewCategory = "video" }
            )

            SettingsClickRow(
                title = "图片默认视图",
                value = if (settings.imageDefaultFolderView) "按文件夹" else "全部图片",
                onClick = { editingDefaultViewCategory = "image" }
            )

            SettingsSwitchRow(
                title = "视频页显示音频文件",
                subtitle = "默认关闭，仅显示视频文件；开启后视频页将同时列出音频",
                checked = settings.showAudioInVideoTab,
                onCheckedChange = { checked ->
                    settingsStore.update { it.copy(showAudioInVideoTab = checked) }
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SettingsSectionTitle("云盘与离线缓存")

            SettingsSwitchRow(
                title = "播放时自动预缓存",
                subtitle = "后台串行预缓存下一集及后续章节，切集无缝连贯；关闭后不自动预缓存",
                checked = settings.autoPrecacheEnabled,
                onCheckedChange = { checked ->
                    settingsStore.update { it.copy(autoPrecacheEnabled = checked) }
                }
            )

            SettingsClickRow(
                title = "自动预缓存集数",
                value = if (settings.autoPrecacheCount == 0) "仅当前集 (0 集)" else "后续 ${settings.autoPrecacheCount} 集",
                onClick = { showPrecacheCountDialog = true }
            )

            SettingsClickRow(
                title = "自动预缓存网络条件",
                value = settings.autoPrecacheNetworkPolicy.label,
                onClick = { showPrecacheNetworkDialog = true }
            )

            val cacheMbText = String.format(Locale.US, "%.1f MB", cacheManager.totalCacheBytes() / (1024.0 * 1024.0))
            SettingsClickRow(
                title = "离线音频缓存管理（${cachedItems.size} 集）",
                value = cacheMbText,
                onClick = { showCacheManagerDialog = true }
            )

            SettingsClickRow(
                title = "离线缓存上限",
                value = "${settings.maxAudioCacheMb} MB",
                onClick = { showCacheLimitDialog = true }
            )

            SettingsClickRow(
                title = "OAuth Client ID 配置",
                value = "配置",
                onClick = { showOAuthDialog = true }
            )

            SettingsClickRow(
                title = "清理图片与缩略图缓存",
                value = "清理",
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            val loader = GDrivePlayerApp.instance.imageLoader
                            loader.memoryCache?.clear()
                            loader.diskCache?.clear()
                        }
                        snackbarHostState.showSnackbar("图片缓存已清理")
                    }
                }
            )

            SettingsClickRow(
                title = "清空播放历史记录",
                value = "清空",
                onClick = {
                    historyStore.clearHistory()
                    scope.launch {
                        snackbarHostState.showSnackbar("已清空所有播放进度记录")
                    }
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SettingsSectionTitle("关于")

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "GDrive Player v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "包名：${BuildConfig.APPLICATION_ID}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "手机直连 Google Drive API（仅 drive.readonly 只读权限），无任何第三方中转服务器。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        SingleChoiceDialog(
            title = "选择默认播放倍速",
            options = speeds.map { "${it}x" },
            selectedIndex = speeds.indexOfFirst { it == settings.defaultPlaybackSpeed }.coerceAtLeast(1),
            onDismiss = { showSpeedDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(defaultPlaybackSpeed = speeds[idx]) }
                showSpeedDialog = false
            }
        )
    }

    if (showSkipDialog) {
        val intervals = listOf(5, 10, 15, 30)
        SingleChoiceDialog(
            title = "选择快进/快退步长",
            options = intervals.map { "$it 秒" },
            selectedIndex = intervals.indexOfFirst { it == settings.skipIntervalSeconds }.coerceAtLeast(2),
            onDismiss = { showSkipDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(skipIntervalSeconds = intervals[idx]) }
                showSkipDialog = false
            }
        )
    }

    if (showRepeatDialog) {
        val modes = listOf(Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE, Player.REPEAT_MODE_OFF)
        SingleChoiceDialog(
            title = "默认循环模式",
            options = modes.map { repeatModeLabel(it) },
            selectedIndex = modes.indexOfFirst { it == settings.defaultRepeatMode }.coerceAtLeast(0),
            onDismiss = { showRepeatDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(defaultRepeatMode = modes[idx]) }
                showRepeatDialog = false
            }
        )
    }

    if (showThemeDialog) {
        val modes = ThemeMode.entries
        SingleChoiceDialog(
            title = "选择外观主题",
            options = modes.map { it.label },
            selectedIndex = modes.indexOf(settings.themeMode).coerceAtLeast(0),
            onDismiss = { showThemeDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(themeMode = modes[idx]) }
                showThemeDialog = false
            }
        )
    }

    if (editingDefaultViewCategory != null) {
        val cat = editingDefaultViewCategory!!
        val (title, allLabel, isFolder) = when (cat) {
            "audio" -> Triple("音频默认视图", "全部音频", settings.audioDefaultFolderView)
            "video" -> Triple("视频默认视图", "全部视频", settings.videoDefaultFolderView)
            else -> Triple("图片默认视图", "全部图片", settings.imageDefaultFolderView)
        }
        SingleChoiceDialog(
            title = title,
            options = listOf("按文件夹", allLabel),
            selectedIndex = if (isFolder) 0 else 1,
            onDismiss = { editingDefaultViewCategory = null },
            onSelect = { idx ->
                val chooseFolder = idx == 0
                settingsStore.update {
                    when (cat) {
                        "audio" -> it.copy(audioDefaultFolderView = chooseFolder)
                        "video" -> it.copy(videoDefaultFolderView = chooseFolder)
                        else -> it.copy(imageDefaultFolderView = chooseFolder)
                    }
                }
                editingDefaultViewCategory = null
            }
        )
    }

    if (showVinylSourceDialog) {
        val sources = VinylCoverSource.entries
        SingleChoiceDialog(
            title = "选择全局人物图来源",
            options = sources.map { it.label },
            selectedIndex = sources.indexOf(settings.vinylCoverSource).coerceAtLeast(0),
            onDismiss = { showVinylSourceDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(vinylCoverSource = sources[idx]) }
                vinylRepo.invalidateCache()
                showVinylSourceDialog = false
            }
        )
    }

    if (showVinylFolderPicker) {
        DriveFolderPickerDialog(
            title = "选择全局人物图文件夹",
            onDismiss = { showVinylFolderPicker = false },
            onSelectFolder = { id, name ->
                settingsStore.update {
                    it.copy(
                        vinylAutoFolderId = id,
                        vinylAutoFolderName = name
                    )
                }
                vinylRepo.invalidateCache()
                showVinylFolderPicker = false
                scope.launch { snackbarHostState.showSnackbar("已绑定图片文件夹：$name") }
            }
        )
    }

    if (showVinylRandomCountDialog) {
        val counts = listOf(1, 2, 3, 4, 6, 0)
        SingleChoiceDialog(
            title = "未匹配到时随机抽取张数",
            options = counts.map { if (it == 0) "全部" else "$it 张" },
            selectedIndex = counts.indexOfFirst { it == settings.vinylAutoRandomCount }.coerceAtLeast(2),
            onDismiss = { showVinylRandomCountDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(vinylAutoRandomCount = counts[idx]) }
                vinylRepo.invalidateCache()
                showVinylRandomCountDialog = false
            }
        )
    }

    if (showRotationIntervalDialog) {
        val intervals = listOf(5, 10, 15, 30)
        SingleChoiceDialog(
            title = "唱片人物图轮换间隔",
            options = intervals.map { "$it 秒" },
            selectedIndex = intervals.indexOfFirst { it == settings.coverRotationIntervalSeconds }.coerceAtLeast(1),
            onDismiss = { showRotationIntervalDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(coverRotationIntervalSeconds = intervals[idx]) }
                showRotationIntervalDialog = false
            }
        )
    }

    if (editingSkipEdge != null) {
        val edge = editingSkipEdge!!
        val options = listOf(0, 10, 15, 30, 45, 60, 90)
        val (title, currentSec) = when (edge) {
            "audio_intro" -> "音频跳过片头" to settings.audioSkipIntroSeconds
            "audio_outro" -> "音频跳过片尾" to settings.audioSkipOutroSeconds
            "video_intro" -> "视频跳过片头" to settings.videoSkipIntroSeconds
            else -> "视频跳过片尾" to settings.videoSkipOutroSeconds
        }
        SingleChoiceDialog(
            title = title,
            options = options.map { if (it == 0) "关闭" else "$it 秒" },
            selectedIndex = options.indexOfFirst { it == currentSec }.coerceAtLeast(0),
            onDismiss = { editingSkipEdge = null },
            onSelect = { idx ->
                val sec = options[idx]
                settingsStore.update {
                    when (edge) {
                        "audio_intro" -> it.copy(audioSkipIntroSeconds = sec)
                        "audio_outro" -> it.copy(audioSkipOutroSeconds = sec)
                        "video_intro" -> it.copy(videoSkipIntroSeconds = sec)
                        else -> it.copy(videoSkipOutroSeconds = sec)
                    }
                }
                editingSkipEdge = null
            }
        )
    }

    if (showPrecacheCountDialog) {
        val counts = (0..10).toList()
        SingleChoiceDialog(
            title = "自动预缓存后续集数",
            options = counts.map { if (it == 0) "仅当前集 (0 集)" else "后续 $it 集" },
            selectedIndex = counts.indexOfFirst { it == settings.autoPrecacheCount }.coerceAtLeast(5),
            onDismiss = { showPrecacheCountDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(autoPrecacheCount = counts[idx]) }
                showPrecacheCountDialog = false
            }
        )
    }

    if (showPrecacheNetworkDialog) {
        val policies = AutoPrecacheNetworkPolicy.entries
        SingleChoiceDialog(
            title = "自动预缓存网络条件",
            options = policies.map { it.label },
            selectedIndex = policies.indexOf(settings.autoPrecacheNetworkPolicy).coerceAtLeast(0),
            onDismiss = { showPrecacheNetworkDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(autoPrecacheNetworkPolicy = policies[idx]) }
                showPrecacheNetworkDialog = false
            }
        )
    }

    if (showCacheLimitDialog) {
        val limits = listOf(200, 500, 1024, 2048)
        SingleChoiceDialog(
            title = "离线缓存容量上限",
            options = limits.map { if (it >= 1024) "${it / 1024} GB" else "$it MB" },
            selectedIndex = limits.indexOfFirst { it == settings.maxAudioCacheMb }.coerceAtLeast(1),
            onDismiss = { showCacheLimitDialog = false },
            onSelect = { idx ->
                settingsStore.update { it.copy(maxAudioCacheMb = limits[idx]) }
                cacheManager.trimToLimit()
                showCacheLimitDialog = false
            }
        )
    }

    if (showCacheManagerDialog) {
        AlertDialog(
            onDismissRequest = { showCacheManagerDialog = false },
            title = { Text("离线音频缓存（${cachedItems.size} 集）") },
            text = {
                if (cachedItems.isEmpty()) {
                    Text(
                        text = "暂无离线缓存。可在音频播放页右上角点「缓存」下载当前集、后 5 集或整本。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        cachedItems.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { cacheManager.deleteCached(item.fileId) }) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "删除缓存",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (cachedItems.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            cacheManager.clearAllCache()
                            showCacheManagerDialog = false
                            scope.launch { snackbarHostState.showSnackbar("已清空全部离线音频缓存") }
                        }
                    ) {
                        Text("全部清空", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCacheManagerDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showOAuthDialog) {
        OAuthConfigDialog(
            initialConfig = authManager.getConfig(),
            onDismiss = { showOAuthDialog = false },
            onSave = { newConfig ->
                authManager.saveConfig(newConfig)
                showOAuthDialog = false
                scope.launch {
                    snackbarHostState.showSnackbar("OAuth 配置已保存")
                }
            }
        )
    }
}

@Composable
private fun ProfileMenuRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsClickRow(
    title: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SingleChoiceDialog(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { idx, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(idx) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = idx == selectedIndex,
                            onClick = { onSelect(idx) }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

private fun repeatModeLabel(mode: Int): String = when (mode) {
    Player.REPEAT_MODE_ONE -> "单曲循环"
    Player.REPEAT_MODE_ALL -> "列表循环"
    else -> "播完停止"
}

private fun formatSimpleDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
