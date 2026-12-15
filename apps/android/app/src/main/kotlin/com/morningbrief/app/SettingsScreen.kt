package com.morningbrief.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.data.MORNING_OFFLINE_KEEP_DAY_OPTIONS
import com.morningbrief.core.datastore.AppSettings
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MBCapsuleNav
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MBSectionHeader
import com.morningbrief.core.designsystem.MBSettingRow
import com.morningbrief.core.designsystem.MBShortArrow
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing
import kotlinx.coroutines.launch
import com.morningbrief.core.designsystem.MBIconAction

@Composable
fun SettingsScreen(
    container: AppDataContainer,
    guestMode: Boolean,
    offline: Boolean,
    onBack: () -> Unit,
    onPairing: () -> Unit,
    onFeedback: () -> Unit,
    onLegal: (String) -> Unit,
    onUpdate: () -> Unit,
    onCrashLogs: () -> Unit,
    onDownloadManager: () -> Unit,
    focus: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messenger = com.morningbrief.core.designsystem.LocalMBMessenger.current
    val persistSetting: (suspend () -> Unit) -> Unit = { block ->
        scope.launch {
            runCatching { block() }.onFailure {
                // 写入失败时 DataStore 不会发出新值，开关自然回到操作前状态；这里只负责提示。
                messenger?.showError("SETTINGS_SAVE", "设置保存失败，已恢复原状态")
            }
        }
    }
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val downloads by container.contentRepository.downloads().collectAsStateWithLifecycle(initialValue = emptyList())
    val usedBytes = remember(downloads) {
        downloads.sumOf { it.bytes }
    }
    var showClearCache by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showHomeLayout by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var effectiveServerUrl by remember { mutableStateOf(container.currentServerBaseUrl) }
    var remoteStats by remember { mutableStateOf<com.morningbrief.core.network.UserStatsDto?>(null) }
    // T06372：账号行同步状态以服务端统计可达为准，避免数据已上行却仍显示“未同步”。
    LaunchedEffect(guestMode, offline) {
        remoteStats = if (guestMode || offline) null else container.fetchUserStats()
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        persistSetting { container.settingsRepository.setNotificationsAsked(granted) }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(focus) {
        if (focus == "playback") {
            listState.animateScrollToItem(index = 3)
        }
    }

    val colors = LocalMorningBriefColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .testTag("settings-screen"),
    ) {
        MBCapsuleNav(
            title = "设置",
            leading = {
                MBIconButton(
                    icon = MBIcon.Back,
                    contentDescription = "返回",
                    onClick = onBack,
                )
            },
            trailing = {
                Box {
                    MBIconButton(
                        icon = MBIcon.More,
                        contentDescription = "更多设置操作",
                        onClick = { showMore = true },
                    )
                    DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                        DropdownMenuItem(
                            text = { Text("下载管理") },
                            onClick = {
                                showMore = false
                                onDownloadManager()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("隐私政策") },
                            onClick = {
                                showMore = false
                                onLegal("privacy")
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("检查更新") },
                            enabled = !offline,
                            onClick = {
                                showMore = false
                                onUpdate()
                            },
                        )
                    }
                }
            },
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings-list"),
            state = listState,
            contentPadding = PaddingValues(top = MorningBriefSpacing.md, bottom = MorningBriefSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
        ) {
            item {
                AccountCard(
                    settings = settings,
                    guestMode = guestMode,
                    offline = offline,
                    synced = remoteStats != null,
                    onClick = { if (!offline) onPairing() },
                )
            }

            item { SettingsSectionHeader("外观") }
            item {
                SettingsGroup(Modifier.testTag("settings-group-appearance")) {
                    MBSettingRow(
                        title = "主题模式",
                        subtitle = "亮色、深色或跟随系统",
                        modifier = Modifier.testTag("setting-theme-mode"),
                        trailing = {
                            ThemeModeSelector(
                                selected = settings?.themeMode ?: "system",
                                onSelect = { value ->
                                    persistSetting { container.settingsRepository.setThemeMode(value) }
                                },
                            )
                        },
                    )
                    GroupDivider()
                    SwitchRow(
                        title = "动态取色（演示）",
                        subtitle = "普通控件跟随取色，品牌 Hero 保持不变",
                        checked = settings?.dynamicColor == true,
                        modifier = Modifier.testTag("setting-dynamic-color"),
                        onChange = { value ->
                            persistSetting { container.settingsRepository.setDynamicColor(value) }
                        },
                    )
                    GroupDivider()
                    MBSettingRow(
                        title = "首页布局",
                        subtitle = settings?.homeHiddenModules?.let { hidden ->
                            if (hidden.isEmpty()) "全部模块展示中" else "已隐藏 ${hidden.size} 个模块"
                        } ?: "全部模块展示中",
                        modifier = Modifier.testTag("setting-home-layout"),
                        onClick = { showHomeLayout = true },
                        trailing = {
                            Text("调整", style = MaterialTheme.typography.labelLarge, color = colors.brand)
                        },
                    )
                }
            }

            item { SettingsSectionHeader("播放") }
            item {
                SettingsGroup(Modifier.testTag("settings-group-playback")) {
                    SwitchRow(
                        title = "自动连播",
                        subtitle = "播完当前节目后继续下一条",
                        checked = settings?.autoPlayNext == true,
                        modifier = Modifier.testTag("setting-auto-next"),
                        onChange = { value -> persistSetting { container.settingsRepository.setAutoPlayNext(value) } },
                    )
                    GroupDivider()
                    SwitchRow(
                        title = "仅 Wi-Fi 自动播放",
                        subtitle = "非 Wi-Fi 网络下只加入队列，不自动消耗流量",
                        checked = settings?.wifiOnlyAutoplay == true,
                        modifier = Modifier.testTag("setting-wifi-autoplay"),
                        onChange = { value -> persistSetting { container.settingsRepository.setWifiOnlyAutoplay(value) } },
                    )
                    GroupDivider()
                    SwitchRow(
                        title = "跳过静音",
                        subtitle = "自动跳过音频中的空白片段",
                        checked = settings?.skipSilence == true,
                        modifier = Modifier.testTag("setting-skip-silence"),
                        onChange = { value -> persistSetting { container.settingsRepository.setSkipSilence(value) } },
                    )
                    GroupDivider()
                    SwitchRow(
                        title = "音量增强",
                        subtitle = "提升人声清晰度，可能增加耗电",
                        checked = settings?.volumeBoost == true,
                        modifier = Modifier.testTag("setting-volume-boost"),
                        onChange = { value -> persistSetting { container.settingsRepository.setVolumeBoost(value) } },
                    )
                }
            }

            item { SettingsSectionHeader("下载与存储") }
            item {
                SettingsGroup(Modifier.testTag("settings-group-download")) {
                    SwitchRow(
                        title = "仅 Wi-Fi 下载",
                        subtitle = "避免移动网络下的大流量下载",
                        checked = settings?.wifiOnlyDownload == true,
                        modifier = Modifier.testTag("setting-wifi-download"),
                        onChange = { value -> persistSetting { container.settingsRepository.setWifiOnlyDownload(value) } },
                    )
                    GroupDivider()
                    SwitchRow(
                        title = "自动下载新节目",
                        subtitle = "订阅频道更新时自动准备离线内容",
                        checked = settings?.autoDownloadNew == true,
                        modifier = Modifier.testTag("setting-auto-download"),
                        onChange = { value -> persistSetting { container.settingsRepository.setAutoDownloadNew(value) } },
                    )
                    GroupDivider()
                    SwitchRow(
                        title = "晨间离线包（R2）",
                        subtitle = "每日 06:30 · Wi-Fi + 充电 · 可用空间 >500MB",
                        checked = settings?.morningOfflineEnabled == true,
                        modifier = Modifier.testTag("setting-morning-offline"),
                        switchTag = "setting-morning-offline-toggle",
                        onChange = { value ->
                            persistSetting { container.settingsRepository.setMorningOfflineEnabled(value) }
                            MorningOfflineScheduler.sync(context, value)
                        },
                    )
                    settings?.takeIf { it.morningOfflineEnabled }?.let { current ->
                        GroupDivider()
                        MBSettingRow(
                            title = "保留天数",
                            subtitle = "超过保留期的离线包会在每日检查时清理",
                            modifier = Modifier.testTag("setting-morning-offline-keep"),
                            trailing = {
                                MorningOfflineKeepDaysSelector(
                                    selected = current.morningOfflineKeepDays,
                                    onSelect = { days ->
                                        persistSetting { container.settingsRepository.setMorningOfflineKeepDays(days) }
                                    },
                                )
                            },
                        )
                    }
                    settings?.takeIf { it.morningOfflineLastResult.isNotBlank() }?.let { current ->
                        GroupDivider()
                        MBSettingRow(
                            title = "最近一次",
                            subtitle = "${formatMorningOfflineRun(current.morningOfflineLastRunAt)} · ${current.morningOfflineLastResult}",
                            modifier = Modifier.testTag("setting-morning-offline-result"),
                            trailing = {
                                Text(
                                    if (current.morningOfflineLastSuccess) "成功" else "失败",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (current.morningOfflineLastSuccess) colors.greenInk else colors.danger,
                                )
                            },
                        )
                    }
                    GroupDivider()
                    StorageSummary(
                        usedBytes = usedBytes,
                        quotaBytes = settings?.downloadLimitBytes ?: 0L,
                        onClick = onDownloadManager,
                    )
                }
            }

            item { SettingsSectionHeader("通知与隐私") }
            item {
                SettingsGroup(Modifier.testTag("settings-group-privacy")) {
                    SwitchRow(
                        title = "播放通知",
                        subtitle = "在通知栏显示播放控制与进度",
                        checked = settings?.notificationsAsked == true,
                        modifier = Modifier.testTag("setting-notifications"),
                        onChange = { value ->
                            val needsRuntimeGrant = value &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            if (needsRuntimeGrant) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                persistSetting { container.settingsRepository.setNotificationsAsked(value) }
                            }
                        },
                    )
                    GroupDivider()
                    MBSettingRow(
                        title = "崩溃记录（最多 3 份）",
                        subtitle = "仅本地脱敏保存，便于问题排查",
                        modifier = Modifier.testTag("setting-crash-logs"),
                        onClick = onCrashLogs,
                        trailing = { MBShortArrow() },
                    )
                    GroupDivider()
                    MBSettingRow(
                        title = "隐私政策",
                        subtitle = "查看数据使用与权限说明",
                        modifier = Modifier.testTag("setting-privacy"),
                        onClick = { onLegal("privacy") },
                        trailing = { MBShortArrow() },
                    )
                    GroupDivider()
                    MBSettingRow(
                        title = "用户协议",
                        subtitle = "服务条款与内容版权说明",
                        modifier = Modifier.testTag("setting-terms"),
                        onClick = { onLegal("terms") },
                        trailing = { MBShortArrow() },
                    )
                }
            }

            if (BuildConfig.DEBUG) {
                item { SettingsSectionHeader("开发者选项") }
                item {
                    SettingsGroup(Modifier.testTag("settings-group-server")) {
                        MBSettingRow(
                            title = "服务器地址",
                            subtitle = buildServerAddressSubtitle(
                                manual = settings?.manualBaseUrl,
                                effective = effectiveServerUrl,
                            ),
                            modifier = Modifier.testTag("setting-server-address"),
                            onClick = { showServerDialog = true },
                            trailing = { MBShortArrow() },
                        )
                        GroupDivider()
                        MBSettingRow(
                            title = "最近一次同步",
                            subtitle = buildServerSyncSubtitle(settings),
                            modifier = Modifier.testTag("setting-server-sync"),
                            trailing = {
                                if ((settings?.serverLastSyncAt ?: 0L) > 0L) {
                                    Text(
                                        if (settings?.serverLastSyncSuccess == true) "成功" else "失败",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (settings?.serverLastSyncSuccess == true) colors.greenInk else colors.danger,
                                    )
                                }
                            },
                        )
                    }
                }
            }

            item { SettingsSectionHeader("关于") }
            item {
                SettingsGroup(Modifier.testTag("settings-group-about")) {
                    MBSettingRow(
                        title = "检查更新",
                        subtitle = if (offline) {
                            "离线不可用"
                        } else {
                            // T08889：同时给出可读版本名与构建号，便于反馈问题时定位具体包。
                            "当前版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）"
                        },
                        modifier = Modifier.testTag("setting-update"),
                        onClick = if (offline) null else onUpdate,
                        trailing = { MBShortArrow() },
                    )
                    GroupDivider()
                    MBSettingRow(
                        title = "意见反馈",
                        subtitle = if (offline) "离线不可用，联网后可提交" else "帮助我们把早晨做得更好",
                        modifier = Modifier.testTag("setting-feedback"),
                        onClick = if (offline) null else onFeedback,
                        trailing = { MBShortArrow() },
                    )
                }
            }

            item {
                SettingsGroup(Modifier.testTag("settings-group-danger")) {
                    MBSettingRow(
                        title = "清除缓存",
                        subtitle = "仅清除临时文件，不影响下载与收藏",
                        modifier = Modifier.testTag("setting-clear-cache"),
                        danger = true,
                        onClick = { showClearCache = true },
                    )
                }
            }
            item {
                Text(
                    "MorningBrief Android ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）\nUI V2 Final · 示例数据",
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }

    if (showHomeLayout) {
        val hidden = settings?.homeHiddenModules.orEmpty()
        val order = com.morningbrief.feature.home.HomeModuleIds.normalized(settings?.homeModuleOrder.orEmpty())
        // 对话框内用本地草稿乐观更新；写入期间禁用操作，失败回滚到本次操作前的快照。
        var draftOrder by remember(showHomeLayout) { mutableStateOf(order) }
        var draftHidden by remember(showHomeLayout) { mutableStateOf(hidden) }
        var savingLayout by remember(showHomeLayout) { mutableStateOf(false) }
        fun saveLayout(nextOrder: List<String>, nextHidden: Set<String>) {
            if (savingLayout) return
            val previousOrder = draftOrder
            val previousHidden = draftHidden
            draftOrder = nextOrder
            draftHidden = nextHidden
            savingLayout = true
            scope.launch {
                runCatching { container.settingsRepository.setHomeModules(nextOrder, nextHidden) }
                    .onFailure {
                        draftOrder = previousOrder
                        draftHidden = previousHidden
                        messenger?.showError("SETTINGS_SAVE", "首页布局保存失败，已恢复原状态")
                    }
                savingLayout = false
            }
        }
        AlertDialog(
            onDismissRequest = { showHomeLayout = false },
            title = { Text("首页布局") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
                    Text(
                        "关闭后首页不再展示该模块；用上下箭头调整顺序，随时可以恢复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    draftOrder.forEachIndexed { index, id ->
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = com.morningbrief.feature.home.HomeModuleIds.label(id),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            MBIconAction(
                                icon = MBIcon.ArrowUp,
                                contentDescription = "上移",
                                onClick = {
                                    saveLayout(
                                        draftOrder.toMutableList().apply { add(index - 1, removeAt(index)) },
                                        draftHidden,
                                    )
                                },
                                enabled = !savingLayout && index > 0,
                                testTagName = "home-module-up-$id",
                            )
                            MBIconAction(
                                icon = MBIcon.ArrowDown,
                                contentDescription = "下移",
                                onClick = {
                                    saveLayout(
                                        draftOrder.toMutableList().apply { add(index + 1, removeAt(index)) },
                                        draftHidden,
                                    )
                                },
                                enabled = !savingLayout && index < draftOrder.lastIndex,
                                testTagName = "home-module-down-$id",
                            )
                            Switch(
                                checked = id !in draftHidden,
                                enabled = !savingLayout,
                                modifier = Modifier.testTag("home-module-$id"),
                                onCheckedChange = { visible ->
                                    saveLayout(
                                        draftOrder,
                                        if (visible) draftHidden - id else draftHidden + id,
                                    )
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHomeLayout = false }) { Text("完成") }
            },
        )
    }
    if (showClearCache) {
        AlertDialog(
            onDismissRequest = { showClearCache = false },
            title = { Text("清除缓存？") },
            text = { Text("将删除临时缓存文件，不会删除已下载节目、收藏或收听记录。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCache = false
                        context.cacheDir.deleteRecursively()
                        context.externalCacheDir?.deleteRecursively()
                        messenger?.show("缓存已清除")
                    },
                ) { Text("清除", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showClearCache = false }) { Text("取消") }
            },
        )
    }
    if (showServerDialog) {
        ServerAddressDialog(
            initial = settings?.manualBaseUrl.orEmpty(),
            effective = effectiveServerUrl,
            onDismiss = { showServerDialog = false },
            validate = { input -> input.isBlank() || container.discovery.normalize(input) != null },
            onSave = { input ->
                scope.launch {
                    val result = container.updateManualServerUrl(input)
                    if (result == null) {
                        messenger?.showError("SERVER_URL_INVALID", "地址格式无效，请检查协议、主机或端口")
                    } else {
                        effectiveServerUrl = result.effectiveBaseUrl
                        showServerDialog = false
                        messenger?.show(
                            when {
                                result.normalizedBaseUrl == null ->
                                    "已恢复自动发现：${result.effectiveBaseUrl}"
                                result.effectiveBaseUrl == result.normalizedBaseUrl ->
                                    "已保存并切换：${result.effectiveBaseUrl}"
                                else ->
                                    "手动地址不可达，已回退：${result.effectiveBaseUrl}"
                            },
                            long = true,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun ServerAddressDialog(
    initial: String,
    effective: String,
    onDismiss: () -> Unit,
    validate: (String) -> Boolean,
    onSave: (String) -> Unit,
) {
    var input by remember(initial) { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("服务器地址") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
                Text(
                    "支持 192.168.1.65、host:8000 或完整 http(s) 地址；自动补端口与 /api/v1。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalMorningBriefColors.current.textSecondary,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setting-server-address-input"),
                    label = { Text("地址") },
                    placeholder = { Text("192.168.1.65:8000") },
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                )
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalMorningBriefColors.current.danger,
                    )
                }
                Text(
                    "当前生效：$effective\n留空保存表示恢复自动发现。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalMorningBriefColors.current.textSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (!validate(input)) {
                        // 表单内联错误同样带统一错误码，便于用户报障与埋点检索。
                        error = "地址格式无效，请检查协议、主机或端口（SERVER_URL_INVALID）"
                    } else {
                        onSave(input)
                    }
                },
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun buildServerAddressSubtitle(manual: String?, effective: String): String =
    "当前 $effective · ${if (manual.isNullOrBlank()) "自动发现" else "手动配置"}"

private fun buildServerSyncSubtitle(settings: AppSettings?): String {
    val at = settings?.serverLastSyncAt ?: 0L
    if (at <= 0L) return "尚无同步记录"
    val result = if (settings?.serverLastSyncSuccess == true) "成功" else "失败"
    val message = settings?.serverLastSyncMessage.orEmpty()
    return listOf(formatSettingsDate(at), result)
        .plus(message.takeIf { it.isNotBlank() }.orEmpty())
        .joinToString(" · ")
}

@Composable
private fun AccountCard(
    settings: AppSettings?,
    guestMode: Boolean,
    offline: Boolean,
    synced: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .testTag("settings-account")
            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
            .clickable(enabled = !offline, onClick = onClick),
        color = colors.card,
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Row(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(colors.brandSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "M",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.brand,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (guestMode) "游客" else "早安听众",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    buildAccountSubtitle(settings, guestMode, offline, synced),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            SyncBadge(settings, guestMode, offline, synced)
            MBShortArrow()
        }
    }
}

@Composable
private fun SyncBadge(settings: AppSettings?, guestMode: Boolean, offline: Boolean, synced: Boolean) {
    val colors = LocalMorningBriefColors.current
    val label = when {
        offline -> "离线"
        guestMode -> "本地"
        synced || settings?.lastSyncAt?.let { it > 0L } == true -> "已同步"
        else -> "未同步"
    }
    Surface(
        shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
        color = if (label == "已同步") colors.greenSoft else colors.brandSoft,
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = MorningBriefSpacing.compact, vertical = MorningBriefSpacing.xxs),
            style = MaterialTheme.typography.labelSmall,
            color = if (label == "已同步") colors.greenInk else colors.brand,
        )
    }
}

@Composable
private fun ThemeModeSelector(selected: String, onSelect: (String) -> Unit) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
            .background(colors.page)
            .padding(MorningBriefSpacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
    ) {
        listOf("light" to "亮", "dark" to "暗", "system" to "系统").forEach { (value, label) ->
            val isSelected = selected == value
            SettingSegment(
                label = label,
                selected = isSelected,
                onClick = { onSelect(value) },
                testTag = "setting-theme-$value",
            )
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    modifier: Modifier = Modifier,
    switchTag: String? = null,
    onChange: (Boolean) -> Unit,
) {
    MBSettingRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier,
        trailing = {
            Switch(
                checked = checked,
                modifier = Modifier
                    .height(48.dp)
                    .then(if (switchTag != null) Modifier.testTag(switchTag) else Modifier),
                onCheckedChange = onChange,
            )
        },
    )
}

@Composable
private fun MorningOfflineKeepDaysSelector(selected: Int, onSelect: (Int) -> Unit) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
            .background(colors.page)
            .padding(MorningBriefSpacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
    ) {
        MORNING_OFFLINE_KEEP_DAY_OPTIONS.forEach { days ->
            val isSelected = selected == days
            SettingSegment(
                label = "${days}天",
                selected = isSelected,
                onClick = { onSelect(days) },
                testTag = "setting-morning-offline-days-$days",
            )
        }
    }
}

@Composable
private fun SettingSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = LocalMorningBriefColors.current
    Box(
        modifier = Modifier
            .heightIn(min = MorningBriefDimensions.capsuleTouch)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            modifier = Modifier
                .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                .background(if (selected) colors.brand else Color.Transparent)
                .padding(horizontal = MorningBriefSpacing.compact, vertical = MorningBriefSpacing.xs),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onBrand else colors.textSecondary,
        )
    }
}

private fun formatMorningOfflineRun(at: Long): String =
    if (at <= 0L) "尚未运行"
    else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))

@Composable
private fun SettingsSectionHeader(title: String) {
    MBSectionHeader(title = title)
}

@Composable
private fun SettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        color = colors.card,
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = MorningBriefSpacing.md),
        color = LocalMorningBriefColors.current.divider,
    )
}

@Composable
private fun StorageSummary(usedBytes: Long, quotaBytes: Long, onClick: () -> Unit) {
    val colors = LocalMorningBriefColors.current
    val ratio = if (quotaBytes > 0L) (usedBytes.toFloat() / quotaBytes.toFloat()).coerceIn(0f, 1f) else 0f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("setting-storage")
            .clickable(onClick = onClick)
            .padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.compact),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "存储配额",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            Text(
                "已用 ${formatBytes(usedBytes)} / ${formatBytes(quotaBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.size(MorningBriefSpacing.xs))
            MBShortArrow()
        }
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = colors.brand,
            trackColor = colors.divider,
        )
        Text(
            "点击进入下载管理；配额上限可在下载管理调整。",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }
}

private fun buildAccountSubtitle(
    settings: AppSettings?,
    guestMode: Boolean,
    offline: Boolean,
    synced: Boolean,
): String {
    val device = settings?.deviceId?.take(8).orEmpty().ifBlank { "本地设备" }
    val lastSyncAt = settings?.lastSyncAt ?: 0L
    val sync = when {
        offline -> "离线模式"
        synced -> "匿名账号已同步"
        lastSyncAt > 0L -> "最近同步 ${formatSettingsDate(lastSyncAt)}"
        guestMode -> "仅本地内容"
        else -> "尚未同步"
    }
    return "设备 $device · $sync"
}

private fun formatSettingsDate(millis: Long): String =
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(millis))

