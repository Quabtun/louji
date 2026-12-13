package com.quabtun.louji.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quabtun.louji.R
import com.quabtun.louji.data.AppSettings
import com.quabtun.louji.data.ImportMode
import com.quabtun.louji.model.ThemeMode
import com.quabtun.louji.ui.components.SectionHeader
import com.quabtun.louji.ui.update.UpdateUiState
import com.quabtun.louji.ui.update.UpdateViewModel
import com.quabtun.louji.util.backupFileName
import com.quabtun.louji.util.formatBytes
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    updateViewModel: UpdateViewModel,
    onBack: (() -> Unit)?,
    onOpenGitHub: () -> Unit,
    onOpenTrash: () -> Unit = {},
    onOpenRecord: (Long) -> Unit = {},
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val backup by viewModel.backup.collectAsStateWithLifecycle()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val trashedCount by viewModel.trashedCount.collectAsStateWithLifecycle()
    val aiConfig by viewModel.aiConfig.collectAsStateWithLifecycle()
    val aiTestState by viewModel.aiTestState.collectAsStateWithLifecycle()
    val aiIngestState by viewModel.aiIngestState.collectAsStateWithLifecycle()
    val workDetecting by viewModel.workRegionDetecting.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showThemeDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showAiConfig by remember { mutableStateOf(false) }
    var showAiIngest by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf("") }
    var importPassword by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let { viewModel.export(it, exportPassword.ifBlank { null }) } }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importPassword = ""
            pendingImportUri = uri
        }
    }

    LaunchedEffect(backup.message) {
        val message = backup.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissBackupMessage()
        }
    }

    Scaffold(
        modifier = Modifier.testTag("settings_screen").semantics { testTagsAsResourceId = true },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("我的", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back")) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 32.dp),
            ) {
                SectionHeader("外观主题")
                Spacer(Modifier.height(10.dp))
                SettingsCard {
                    SettingsRow(
                        title = "主题",
                        subtitle = when (settings.themeMode) {
                            ThemeMode.SYSTEM -> "跟随系统"
                            ThemeMode.LIGHT -> "浅色"
                            ThemeMode.DARK -> "深色"
                        },
                        onClick = { showThemeDialog = true },
                    )
                }

                Spacer(Modifier.height(20.dp))
                WorkRegionSection(
                    settings = settings,
                    detecting = workDetecting,
                    onSave = viewModel::setWorkRegion,
                    onDetect = { onResult -> viewModel.detectWorkRegionFromLocation(context, onResult) },
                )

                Spacer(Modifier.height(20.dp))
                SectionHeader("数据备份与恢复")
                Spacer(Modifier.height(10.dp))
                SettingsCard {
                    SettingsRow(
                        title = "回收站",
                        subtitle = if (trashedCount > 0) {
                            "共 $trashedCount 条已删除记录 · 7 天后自动彻底删除"
                        } else {
                            "回收站为空 · 删除的记录保留 7 天"
                        },
                        icon = R.drawable.ic_delete,
                        modifier = Modifier.testTag("settings_open_trash"),
                        onClick = onOpenTrash,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        headlineContent = { Text("每周备份提醒") },
                        supportingContent = { Text("超过一周未导出备份时，启动后提醒一次") },
                        trailingContent = {
                            Switch(
                                checked = settings.backupReminderEnabled,
                                onCheckedChange = viewModel::setBackupReminderEnabled,
                                modifier = Modifier.testTag("backup_reminder_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsRow(
                        title = "导出备份",
                        subtitle = "打包记录和全部附件为 zip；可设密码 AES-256 加密",
                        icon = R.drawable.ic_export,
                        onClick = { showExportPasswordDialog = true },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsRow(
                        title = "导入备份",
                        subtitle = "从 zip 恢复；可选择合并或覆盖，兼容旧版备份",
                        icon = R.drawable.ic_backup,
                        onClick = {
                            importLauncher.launch(
                                arrayOf("application/zip", "application/octet-stream"),
                            )
                        },
                    )
                }

                Spacer(Modifier.height(20.dp))
                AiSettingsSection(
                    config = aiConfig,
                    onEnabledChange = viewModel::setAiEnabled,
                    onOpenConfig = {
                        viewModel.resetAiTestState()
                        showAiConfig = true
                    },
                    onOpenIngest = {
                        viewModel.dismissAiIngest()
                        showAiIngest = true
                    },
                )

                Spacer(Modifier.height(20.dp))
                SectionHeader("效率工具")
                Spacer(Modifier.height(10.dp))
                SettingsCard {
                    ListItem(
                        headlineContent = { Text("识图 / 粘贴后自动保存") },
                        supportingContent = {
                            Text("系统分享直接入库；关闭后先填入表单确认")
                        },
                        trailingContent = {
                            Switch(
                                checked = settings.autoSaveOrders,
                                onCheckedChange = viewModel::setAutoSaveOrders,
                                modifier = Modifier.testTag("auto_save_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsRow(
                        title = "媒体占用",
                        subtitle = storage?.let {
                            "${formatBytes(it.totalBytes)} · ${it.itemCount} 个文件"
                        } ?: "正在计算…",
                        icon = R.drawable.ic_gallery,
                        onClick = { viewModel.refreshStorage() },
                    )
                }

                Spacer(Modifier.height(20.dp))
                SectionHeader("版本更新与关于")
                Spacer(Modifier.height(10.dp))
                SettingsCard {
                    ListItem(
                        headlineContent = { Text("当前版本") },
                        supportingContent = {
                            Text(
                                updateViewModel.currentVersion,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        headlineContent = { Text("自动检查更新") },
                        supportingContent = { Text("启动时最多每 24 小时检查一次") },
                        trailingContent = {
                            Switch(
                                checked = settings.autoCheckUpdates,
                                onCheckedChange = viewModel::setAutoCheckUpdates,
                                modifier = Modifier.testTag("auto_update_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        headlineContent = { Text("检查更新") },
                        supportingContent = {
                            Text(
                                when (val update = updateState) {
                                    is UpdateUiState.Ready -> "已下载 v${update.info.versionName} 待安装"
                                    is UpdateUiState.Downloading ->
                                        "后台正在下载 ${(update.progress * 100).toInt()}%"
                                    is UpdateUiState.Paused -> {
                                        if (update.message.isNotBlank()) {
                                            update.message
                                        } else {
                                            val percent = if (update.totalBytes > 0) {
                                                (update.downloadedBytes * 100 / update.totalBytes)
                                                    .toInt()
                                            } else {
                                                0
                                            }
                                            "下载已暂停（$percent%）"
                                        }
                                    }
                                    is UpdateUiState.Checking -> "正在检查…"
                                    else -> "从 GitHub Releases 获取最新版本"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        trailingContent = {
                            if (updateState is UpdateUiState.Checking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                // Clear action hint for the state the rider is actually in.
                                Text(
                                    text = when (updateState) {
                                        is UpdateUiState.Ready -> "打开安装"
                                        is UpdateUiState.Paused -> "继续下载"
                                        is UpdateUiState.Downloading -> "查看进度"
                                        else -> "立即检查"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                        modifier = Modifier
                            .clickable {
                                // Ready / Paused / Downloading open the sheet directly — offline
                                // install and resume never require a network round-trip.
                                updateViewModel.openCachedOrCheck()
                            }
                            .let { base ->
                                if (updateState is UpdateUiState.Ready ||
                                    updateState is UpdateUiState.Paused
                                ) {
                                    base.testTag("update_cache_entry")
                                } else {
                                    base
                                }
                            },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsRow(
                        title = "GitHub 仓库",
                        subtitle = "Quabtun/louji · 源码与版本发布",
                        icon = R.drawable.ic_link,
                        onClick = onOpenGitHub,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsRow(
                        title = "隐私说明",
                        subtitle = "记录只存本机；联网用于更新、地图与可选 AI 分析",
                        icon = R.drawable.ic_info,
                        onClick = { showPrivacyDialog = true },
                    )
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "用户记录表 v${updateViewModel.currentVersion}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "为骑手做的私人用户记录表。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showAiConfig) {
        AiConfigSheet(
            config = aiConfig,
            testState = aiTestState,
            onDismiss = {
                showAiConfig = false
                viewModel.resetAiTestState()
            },
            onResetTest = viewModel::resetAiTestState,
            onTest = viewModel::testAiConnection,
            onClearKey = viewModel::clearAiApiKey,
            onSave = { providerId, baseUrl, model, supportsVision, apiKey, onResult ->
                viewModel.saveAiConfig(
                    providerId = providerId,
                    baseUrl = baseUrl,
                    model = model,
                    supportsVision = supportsVision,
                    newApiKey = apiKey,
                    onResult = onResult,
                )
            },
        )
    }

    if (showAiIngest) {
        AiQuickIngestSheet(
            config = aiConfig,
            state = aiIngestState,
            onDismiss = {
                showAiIngest = false
                viewModel.dismissAiIngest()
            },
            onIngest = viewModel::runAiQuickIngest,
            onViewRecord = { recordId ->
                showAiIngest = false
                viewModel.dismissAiIngest()
                onOpenRecord(recordId)
            },
            onResetResult = viewModel::dismissAiIngest,
        )
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("主题") },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(
                        ThemeMode.SYSTEM to "跟随系统",
                        ThemeMode.LIGHT to "浅色",
                        ThemeMode.DARK to "深色",
                    ).forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = settings.themeMode == mode,
                                    role = Role.RadioButton,
                                    onClick = {
                                        viewModel.setThemeMode(mode)
                                        showThemeDialog = false
                                    },
                                )
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = settings.themeMode == mode, onClick = null)
                            Spacer(Modifier.size(10.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("完成") }
            },
        )
    }

    if (pendingImportUri != null) {
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("导入备份") },
            text = {
                Column {
                    Text("合并：保留现有记录，跳过相同记录。\n覆盖：先删除本机现有记录和附件，再导入备份。")
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = importPassword,
                        onValueChange = { importPassword = it },
                        modifier = Modifier.fillMaxWidth().testTag("import_password"),
                        label = { Text("备份密码（加密备份才需要）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val uri = pendingImportUri
                        pendingImportUri = null
                        uri?.let {
                            viewModel.import(it, ImportMode.MERGE, importPassword.ifBlank { null })
                        }
                    },
                ) { Text("合并导入") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val uri = pendingImportUri
                        pendingImportUri = null
                        uri?.let {
                            viewModel.import(it, ImportMode.OVERWRITE, importPassword.ifBlank { null })
                        }
                    },
                ) { Text("覆盖导入", color = MaterialTheme.colorScheme.error) }
            },
        )
    }

    if (showExportPasswordDialog) {
        AlertDialog(
            onDismissRequest = {
                showExportPasswordDialog = false
                exportPassword = ""
            },
            title = { Text("导出备份") },
            text = {
                Column {
                    Text(
                        "留空则导出明文 zip；填写密码则用 AES-256 加密，导入时需输入相同密码。" +
                            "备份包含本地客户记录与图片，强烈建议设置密码使用 AES-256 加密，勿明文上传公共网盘。",
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = exportPassword,
                        onValueChange = { exportPassword = it },
                        modifier = Modifier.fillMaxWidth().testTag("export_password"),
                        label = { Text("备份密码（可选）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExportPasswordDialog = false
                        exportLauncher.launch(backupFileName())
                    },
                ) { Text("导出") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showExportPasswordDialog = false
                        exportPassword = ""
                    },
                ) { Text("取消") }
            },
        )
    }

    if (backup.running) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("正在处理备份") },
            text = {
                Column {
                    if (backup.progress != null) {
                        LinearProgressIndicator(
                            progress = { backup.progress ?: 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "请不要离开应用，完成后会提示。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = viewModel::cancelBackup,
                    modifier = Modifier.testTag("backup_cancel"),
                ) { Text("取消") }
            },
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("隐私说明") },
            text = {
                Text(
                    "用户记录表不要求登录，所有客户记录、截图、照片、视频均只保存在本机应用私有目录。" +
                        "联网只用于访问 GitHub 检查新版本；「地图」页与「使用当前位置」定位由高德地图服务提供，" +
                        "定位或逆地理编码时会把坐标用于解析地址或展示地图。" +
                        "开启可选 AI 分析时，截图仅在本机离线 OCR、不上传原图，且外发文本会强制在本地脱敏" +
                        "手机号、姓名、完整订单号、证件、密码与密钥，手机尾号仅在本机提取回填；" +
                        "地图搜索含尾号/房号/备注等隐私词时仅在本地筛选，不发送给高德。" +
                        "API Key 由 Android Keystore 加密保存在本机。" +
                        "导出的备份包含客户信息，请自行妥善保管。",
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("知道了") }
            },
        )
    }
}

@Composable
internal fun SettingsCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 0.dp)
            .semantics(mergeDescendants = false) { },
    ) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column { content() }
        }
    }
}

@Composable
internal fun SettingsRow(
    title: String,
    subtitle: String,
    icon: Int? = null,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(
                text = title,
                color = if (danger) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
        leadingContent = icon?.let {
            {
                Icon(
                    painter = painterResource(it),
                    contentDescription = null,
                    tint = if (danger) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        modifier = modifier.clickable(onClick = onClick),
    )
}

/** One feature-visibility toggle with a plain-language explanation. */
@Composable
internal fun FunctionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    tag: String,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onChecked,
                modifier = Modifier.testTag(tag),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                ),
            )
        },
    )
}

/**
 * 工作区域（市 / 区）锁定：设置后正向寻址强制同城+同区，防止重名地址跨区漂移。
 * 「从当前定位自动识别」只回填输入框，需用户点「保存」才生效。
 */
@Composable
private fun WorkRegionSection(
    settings: AppSettings,
    detecting: Boolean,
    onSave: (String, String) -> Unit,
    onDetect: (onResult: (String?, String?, String?) -> Unit) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    var cityInput by remember { mutableStateOf("") }
    var districtInput by remember { mutableStateOf("") }
    var detectError by remember { mutableStateOf<String?>(null) }
    val configured = settings.workCity.isNotBlank() || settings.workDistrict.isNotBlank()
    val subtitle = when {
        settings.workCity.isNotBlank() && settings.workDistrict.isNotBlank() ->
            "${settings.workCity} · ${settings.workDistrict}"
        settings.workCity.isNotBlank() -> settings.workCity
        settings.workDistrict.isNotBlank() -> settings.workDistrict
        else -> "未限制（按当前定位自动识别）· 设置后可防止重名地址漂移"
    }

    SectionHeader("工作区域")
    Spacer(Modifier.height(10.dp))
    SettingsCard {
        SettingsRow(
            title = "工作区域（市 / 区）",
            subtitle = subtitle,
            icon = R.drawable.ic_pin,
            modifier = Modifier.testTag("settings_work_region"),
            onClick = {
                cityInput = settings.workCity
                districtInput = settings.workDistrict
                detectError = null
                showDialog = true
            },
        )
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("工作区域") },
            text = {
                Column {
                    Text(
                        "设置后地址只在本市/本区内解析，避免同名小区、路名漂到外区。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = cityInput,
                        onValueChange = { cityInput = it.take(20) },
                        label = { Text("工作城市") },
                        placeholder = { Text("如 珠海市 / 深圳市") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_work_city"),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = districtInput,
                        onValueChange = { districtInput = it.take(20) },
                        label = { Text("工作区 / 县") },
                        placeholder = { Text("如 金湾区 / 南山区") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_work_district"),
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        onClick = {
                            detectError = null
                            onDetect { city, district, error ->
                                if (city != null) cityInput = city
                                if (district != null) districtInput = district
                                detectError = error
                            }
                        },
                        enabled = !detecting,
                        modifier = Modifier.testTag("detect_work_region"),
                    ) {
                        if (detecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (detecting) "正在识别…" else "从当前定位自动识别")
                    }
                    detectError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSave(cityInput.trim(), districtInput.trim())
                        showDialog = false
                    },
                    modifier = Modifier.testTag("save_work_region"),
                ) { Text("保存") }
            },
            dismissButton = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (configured) {
                        TextButton(
                            onClick = {
                                onSave("", "")
                                showDialog = false
                            },
                            modifier = Modifier.testTag("clear_work_region"),
                        ) { Text("清空限制") }
                    }
                    TextButton(onClick = { showDialog = false }) { Text("取消") }
                }
            },
        )
    }
}
