package com.quabtun.louji.ui.settings

import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quabtun.louji.R
import com.quabtun.louji.data.ai.AiIngestUiState
import com.quabtun.louji.data.ai.AiLlmConfig
import com.quabtun.louji.data.ai.AiProviderPreset
import com.quabtun.louji.data.ai.AiTestUiState
import com.quabtun.louji.data.ai.AiUrlValidator
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.ui.components.CompactSegmentedRow
import com.quabtun.louji.ui.components.ConfirmDialog
import com.quabtun.louji.ui.theme.LocalLouJiGlassColors
import com.quabtun.louji.ui.theme.LouJiGlassHairline
import com.quabtun.louji.ui.theme.LouJiSquircleIconBadge
import com.quabtun.louji.ui.theme.LocalLouJiStatusColors
import com.quabtun.louji.ui.theme.louJiSwitchColors

/**
 * Settings section rows for model configuration and one-shot AI ingestion.
 * 仅输出内部行，由调用方 [SettingsScreen] 外层统一包一张分组玻璃卡，避免组 3 出现孤立单行卡。
 */
@Composable
internal fun AiSettingsSection(
    config: AiLlmConfig,
    onEnabledChange: (Boolean) -> Unit,
    onOpenConfig: () -> Unit,
    onOpenIngest: () -> Unit,
) {
    FunctionSwitchRow(
        title = "启用 AI 大模型分析",
        subtitle = "开启后赋能快速入库、建单识别与系统分享；外发文本强制本地脱敏，默认不传原图",
        checked = config.enabled,
        onChecked = onEnabledChange,
        tag = "ai_enabled_switch",
    )
    LouJiGlassHairline(startIndent = 16.dp)
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text("AI 大模型配置") },
        supportingContent = {
            Column {
                Text(
                    text = buildString {
                        append(config.provider.name)
                        append(" · ")
                        append(config.model.ifBlank { "尚未选择模型" })
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AiKeyPill(configured = config.hasApiKey)
                    if (config.apiKeyHint.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = config.apiKeyHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        leadingContent = {
            LouJiSquircleIconBadge(
                iconRes = R.drawable.ic_key,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                containerColor = LocalLouJiGlassColors.current.recessedFill,
            )
        },
        trailingContent = {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        modifier = Modifier
            .testTag("settings_ai_config")
            .clickable(onClick = onOpenConfig),
    )
    LouJiGlassHairline(startIndent = 56.dp)
    SettingsRow(
        title = "AI 分析快速入库",
        subtitle = "粘贴聊天/运单或选截图，本地脱敏后 AI 提取并去重入库，默认不传原图",
        icon = R.drawable.ic_export,
        modifier = Modifier.testTag("settings_ai_ingest"),
        onClick = onOpenIngest,
    )
}

@Composable
private fun AiKeyPill(configured: Boolean) {
    val status = LocalLouJiStatusColors.current
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (configured) status.noStairContainer else status.unknownContainer,
        border = BorderStroke(
            1.dp,
            if (configured) status.noStair else status.rule,
        ),
    ) {
        Text(
            text = if (configured) "已配置密钥" else "未配置",
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (configured) status.onNoStairContainer else status.onUnknownContainer,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiConfigSheet(
    config: AiLlmConfig,
    testState: AiTestUiState,
    onDismiss: () -> Unit,
    onResetTest: () -> Unit,
    onTest: (baseUrl: String, model: String, apiKey: String?) -> Unit,
    onClearKey: () -> Unit,
    onSave: (
        providerId: String,
        baseUrl: String,
        model: String,
        supportsVision: Boolean,
        apiKey: String?,
        onResult: (Boolean, String?) -> Unit,
    ) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var providerId by remember { mutableStateOf(config.providerId) }
    var baseUrl by remember { mutableStateOf(config.baseUrl) }
    var model by remember { mutableStateOf(config.model) }
    var supportsVision by remember { mutableStateOf(config.supportsVision) }
    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showClearKeyConfirm by remember { mutableStateOf(false) }

    val urlError = AiUrlValidator.validateBaseUrl(baseUrl)
    val testing = testState is AiTestUiState.Testing
    val canSubmit = urlError == null && model.isNotBlank() && !saving && !testing

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        ) {
            Text("AI 大模型配置", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "选择预设后填写自己的 API Key。密钥用 Android Keystore 加密，只保存在本机。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Text("服务商预设", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AiProviderPreset.all.forEach { preset ->
                    val selected = providerId == preset.id
                    FilterChip(
                        selected = selected,
                        onClick = {
                            providerId = preset.id
                            if (preset.id != AiProviderPreset.CUSTOM_ID) {
                                baseUrl = preset.defaultBaseUrl
                                model = preset.defaultModel
                            }
                            saveError = null
                            onResetTest()
                        },
                        label = { Text(preset.name) },
                        shape = RoundedCornerShape(8.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor =
                                MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor =
                                MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.testTag("ai_preset_${preset.id}"),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = baseUrl,
                onValueChange = {
                    baseUrl = it.trim()
                    saveError = null
                    onResetTest()
                },
                modifier = Modifier.fillMaxWidth().testTag("ai_base_url"),
                label = { Text("Base URL") },
                placeholder = { Text("https://api.example.com/v1") },
                singleLine = true,
                isError = baseUrl.isNotBlank() && urlError != null,
                supportingText = {
                    Text(
                        if (baseUrl.isNotBlank() && urlError != null) {
                            urlError
                        } else {
                            "必须以 https:// 开头；不允许本机、内网或云元数据地址"
                        },
                    )
                },
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    saveError = null
                    onResetTest()
                },
                modifier = Modifier.fillMaxWidth().testTag("ai_api_key"),
                label = { Text("API Key") },
                placeholder = {
                    Text(
                        if (config.hasApiKey) {
                            "已加密保存（留空保持不变）"
                        } else {
                            "粘贴 API Key"
                        },
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_key),
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    IconButton(
                        onClick = { showKey = !showKey },
                        modifier = Modifier.testTag("ai_api_key_visibility"),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (showKey) R.drawable.ic_visibility_off
                                else R.drawable.ic_visibility,
                            ),
                            contentDescription = if (showKey) "隐藏 API Key" else "显示 API Key",
                        )
                    }
                },
                visualTransformation = if (showKey) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                singleLine = true,
                supportingText = {
                    Text(
                        if (config.hasApiKey) {
                            "已保存：${config.apiKeyHint}（留空保持不变）"
                        } else {
                            "使用 Android Keystore AES-GCM 加密，不写入日志、备份或 CSV"
                        },
                    )
                },
                shape = RoundedCornerShape(12.dp),
            )
            if (config.hasApiKey) {
                TextButton(
                    onClick = { showClearKeyConfirm = true },
                    modifier = Modifier.testTag("ai_clear_key"),
                ) {
                    Text("清除已保存密钥", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = model,
                onValueChange = {
                    model = it.trim()
                    saveError = null
                    onResetTest()
                },
                modifier = Modifier.fillMaxWidth().testTag("ai_model"),
                label = { Text("模型名称") },
                placeholder = { Text("deepseek-chat") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (supportsVision) {
                        LocalLouJiStatusColors.current.noStair.copy(alpha = 0.45f)
                    } else {
                        LocalLouJiStatusColors.current.info.copy(alpha = 0.35f)
                    },
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "视觉大模型直接看图识别",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (supportsVision) {
                                "已开启：将缩放压缩后的截图直接发给所配多模态模型（如 qwen-vl / glm-4v / gpt-4o-mini），跳过离线 OCR。"
                            } else {
                                "未开启：仅本机离线 OCR，脱敏文本后发给模型。离线识别小字效果较差，如使用视觉模型请打开。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = supportsVision,
                        onCheckedChange = { supportsVision = it },
                        modifier = Modifier.testTag("ai_supports_vision_switch"),
                        colors = louJiSwitchColors(),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            when (testState) {
                is AiTestUiState.Testing -> AiFeedbackBar(
                    text = "正在测试连接…",
                    tone = AiBarTone.INFO,
                )
                is AiTestUiState.Success -> AiFeedbackBar(
                    text = "连接成功 · ${testState.latencyMs} ms",
                    tone = AiBarTone.SUCCESS,
                )
                is AiTestUiState.Failure -> AiFeedbackBar(
                    text = testState.message,
                    tone = AiBarTone.ERROR,
                )
                AiTestUiState.Idle -> Unit
            }
            saveError?.let {
                Spacer(Modifier.height(8.dp))
                AiFeedbackBar(text = it, tone = AiBarTone.ERROR)
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        onTest(
                            baseUrl,
                            model,
                            apiKey.takeIf { it.isNotBlank() },
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("ai_test_connection"),
                    enabled = urlError == null && model.isNotBlank() && !saving && !testing,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (testing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text("测试连接")
                    }
                }
                Button(
                    onClick = {
                        saving = true
                        saveError = null
                        onSave(
                            providerId,
                            baseUrl,
                            model,
                            supportsVision,
                            apiKey.takeIf { it.isNotBlank() },
                        ) { ok, message ->
                            saving = false
                            if (ok) onDismiss() else saveError = message ?: "保存失败"
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("ai_save_config"),
                    enabled = canSubmit,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        Text("保存配置", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "保存后请打开上方「启用 AI 大模型分析」。测试连接使用已保存密钥时可留空 API Key。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showClearKeyConfirm) {
        ConfirmDialog(
            title = "清除已保存的 API Key？",
            text = "清除后 AI 分析会停止，直到重新填写并保存新的 Key。此操作不会影响已有记录。",
            confirmLabel = "清除密钥",
            destructive = true,
            onConfirm = {
                showClearKeyConfirm = false
                apiKey = ""
                onClearKey()
            },
            onDismiss = { showClearKeyConfirm = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiQuickIngestSheet(
    config: AiLlmConfig,
    state: AiIngestUiState,
    onDismiss: () -> Unit,
    onIngest: (text: String, imageUri: Uri?, trustList: TrustList) -> Unit,
    onViewRecord: (Long) -> Unit,
    onResetResult: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var trustList by remember { mutableStateOf(TrustList.WHITELIST) }
    val analyzing = state is AiIngestUiState.Analyzing
    val terminal = state is AiIngestUiState.Saved || state is AiIngestUiState.DuplicateFound
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> imageUri = uri }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        ) {
            Text("AI 分析快速入库", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "把聊天记录或运单文字粘进来，本地脱敏后由 AI 提取位置、楼层、房号和爬楼信息；" +
                    "截图默认只在本机 OCR、不上传原图（可在 AI 配置里显式开启视觉直读），入库前会先判重。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 132.dp)
                    .testTag("ai_quick_text"),
                label = { Text("订单文字") },
                placeholder = { Text("粘贴聊天/运单内容，例如：阳光花园3栋1804，尾号1234，要爬楼") },
                minLines = 4,
                maxLines = 8,
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val clip = clipboard?.primaryClip
                        if (clip != null && clip.itemCount > 0) {
                            text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_quick_clipboard"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("从剪贴板粘贴")
                }
                OutlinedButton(
                    onClick = {
                        imagePicker.launch(
                            PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.ImageOnly,
                            ),
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_quick_pick_image"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(if (imageUri == null) "选一张图片（可选）" else "更换图片")
                }
            }
            if (imageUri != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_gallery),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("已选择一张图片", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { imageUri = null }) { Text("移除") }
                }
            }
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                CompactSegmentedRow(
                    label = "入库名单",
                    options = listOf(
                        TrustList.WHITELIST to "白名单",
                        TrustList.BLACKLIST to "黑名单",
                    ),
                    selected = trustList,
                    onSelect = { trustList = it },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    testTagPrefix = "ai_quick_trust",
                )
            }
            if (!config.readyForNetwork) {
                Spacer(Modifier.height(12.dp))
                AiFeedbackBar(
                    text = "请先在「AI 大模型配置」中启用分析并保存有效的 API Key。",
                    tone = AiBarTone.INFO,
                )
            }
            Spacer(Modifier.height(14.dp))
            when (state) {
                is AiIngestUiState.Saved -> {
                    AiFeedbackBar(
                        text = buildString {
                            append("已入库：")
                            append(state.label)
                            state.warning?.let { append(" · ").append(it) }
                        },
                        tone = AiBarTone.SUCCESS,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onViewRecord(state.recordId) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ai_quick_view_record"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        ) { Text("查看详情") }
                        OutlinedButton(
                            onClick = {
                                text = ""
                                imageUri = null
                                onResetResult()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ai_quick_again"),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("再记一条") }
                    }
                }
                is AiIngestUiState.DuplicateFound -> {
                    AiFeedbackBar(
                        text = "已存在相同记录，未重复保存：${state.label}",
                        tone = AiBarTone.WARNING,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onViewRecord(state.recordId) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ai_quick_view_record"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        ) { Text("查看已有记录") }
                        OutlinedButton(
                            onClick = {
                                text = ""
                                imageUri = null
                                onResetResult()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ai_quick_again"),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("再记一条") }
                    }
                }
                else -> {
                    if (state is AiIngestUiState.Failed) {
                        AiFeedbackBar(text = state.message, tone = AiBarTone.ERROR)
                        Spacer(Modifier.height(10.dp))
                    }
                    Button(
                        onClick = { onIngest(text, imageUri, trustList) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("ai_quick_submit"),
                        enabled = (text.isNotBlank() || imageUri != null) &&
                            config.readyForNetwork && !analyzing,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) {
                        if (analyzing) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("AI 正在分析…")
                            }
                        } else {
                            Text("AI 分析并快速入库", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            if (!terminal) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "截图默认仅在本机离线 OCR、不上传原图（开启视觉直读后才会发送给你配置的模型服务商）；外发文本会在本地自动脱敏手机号、姓名、订单号、证件、密码与密钥。AI 不可用或返回异常时，建单页与系统分享会自动回退本地解析。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private enum class AiBarTone { SUCCESS, WARNING, ERROR, INFO }

@Composable
private fun AiFeedbackBar(text: String, tone: AiBarTone) {
    val status = LocalLouJiStatusColors.current
    val container = when (tone) {
        AiBarTone.SUCCESS -> status.noStairContainer
        AiBarTone.WARNING -> status.stairContainer
        AiBarTone.ERROR -> status.dangerContainer
        AiBarTone.INFO -> status.infoContainer
    }
    val content = when (tone) {
        AiBarTone.SUCCESS -> status.onNoStairContainer
        AiBarTone.WARNING -> status.onStairContainer
        AiBarTone.ERROR -> status.onDangerContainer
        AiBarTone.INFO -> status.onInfoContainer
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = container,
        border = BorderStroke(
            1.dp,
            when (tone) {
                AiBarTone.SUCCESS -> status.noStair
                AiBarTone.WARNING -> status.stair
                AiBarTone.INFO -> status.info
                AiBarTone.ERROR -> status.danger
            },
        ),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = content,
        )
    }
}
