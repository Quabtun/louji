package com.quabtun.louji.ui.edit

import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import com.airbnb.lottie.compose.LottieConstants
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quabtun.louji.R
import com.quabtun.louji.data.LocalMediaStore
import com.quabtun.louji.data.ai.AiExtractedRecord
import com.quabtun.louji.model.AttachmentCategory
import com.quabtun.louji.model.ClimbReasons
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.RecordDraft
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import com.quabtun.louji.model.categoryLabel
import com.quabtun.louji.ui.camera.CameraCaptureScreen
import com.quabtun.louji.ui.components.CompactSegmentedRow
import com.quabtun.louji.ui.components.ConfirmDialog
import com.quabtun.louji.ui.components.MediaTile
import com.quabtun.louji.ui.components.PillTone
import com.quabtun.louji.ui.components.SemanticPill
import com.quabtun.louji.ui.components.TileSegmentedSelector
import com.quabtun.louji.ui.theme.LocalLouJiGlassColors
import com.quabtun.louji.ui.theme.LouJiGlassBackdrop
import com.quabtun.louji.ui.theme.LouJiGlassCard
import com.quabtun.louji.ui.theme.LouJiGlassPill
import com.quabtun.louji.ui.theme.LocalLouJiStatusColors
import com.quabtun.louji.ui.theme.LouJiLottieIcon
import com.quabtun.louji.ui.theme.LouJiMotion
import com.quabtun.louji.ui.theme.LocalReducedMotion
import com.quabtun.louji.ui.theme.louJiShimmer
import com.quabtun.louji.ui.theme.pressScale
import com.quabtun.louji.util.BuildingCategory
import com.quabtun.louji.util.BuildingCategoryClassifier
import com.quabtun.louji.util.ClipboardOrderParser
import com.quabtun.louji.util.ParsedOrder
import com.quabtun.louji.util.canOpenLabel
import com.quabtun.louji.util.doorLabel
import com.quabtun.louji.util.placeDisplay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun RecordEditScreen(
    viewModel: RecordEditViewModel,
    mediaStore: LocalMediaStore,
    recordId: Long?,
    initialLocation: String?,
    initialLatitude: Double? = null,
    initialLongitude: Double? = null,
    initialTrustList: TrustList = TrustList.WHITELIST,
    autoPaste: Boolean,
    onBack: () -> Unit,
    onSaved: (Long) -> Unit,
    onOpenExisting: (Long) -> Unit,
    onOpenAnnotate: (Long) -> Unit = {},
    mediaProTools: Boolean = true,
    addressGeocoder: com.quabtun.louji.util.AddressGeocoder? = null,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val recentLocations by viewModel.recentLocations.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val statusColors = LocalLouJiStatusColors.current
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val reducedMotion = LocalReducedMotion.current

    var showDiscardDialog by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    var showCamera by remember { mutableStateOf(false) }
    var showVerifyMap by remember { mutableStateOf(false) }
    var cameraVideo by remember { mutableStateOf(false) }
    var pendingPaste by remember { mutableStateOf<ParsedOrder?>(null) }
    var pendingFillLabel by remember { mutableStateOf("剪贴板") }
    var pendingDiff by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingAfterApply by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingAi by remember { mutableStateOf<AiExtractedRecord?>(null) }
    var showCategorySheetFor by remember { mutableStateOf<Long?>(null) }
    var showPendingCategoryFor by remember { mutableStateOf<Int?>(null) }
    var annotatingPending by remember { mutableStateOf<com.quabtun.louji.model.MediaDraft?>(null) }
    val formScrollState = rememberScrollState()
    var autoPasted by remember { mutableStateOf(false) }

    LaunchedEffect(recordId, initialLocation, initialLatitude, initialLongitude, initialTrustList) {
        viewModel.initialize(
            requestedRecordId = recordId,
            initialLocation = initialLocation,
            initialLatitude = initialLatitude,
            initialLongitude = initialLongitude,
            initialTrustList = initialTrustList,
        )
    }
    LaunchedEffect(ui.message) {
        val message = ui.message
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    /**
     * One shared write path for clipboard, OCR and voice. Existing fields only trigger the
     * overwrite dialog when the incoming value actually differs, so the rider sees a real diff.
     */
    fun requestApply(
        parsed: ParsedOrder,
        label: String,
        afterApply: (() -> Unit)? = null,
    ) {
        val diff = ui.draft.pendingDiff(parsed, locationAutoFilled = ui.locationAutoFilled)
        if (diff.isEmpty()) {
            viewModel.applyParsed(parsed, overwrite = true)
            afterApply?.invoke()
            scope.launch {
                snackbar.showSnackbar("已从${label}填入：${parsed.labels().joinToString("、")}")
            }
            return
        }
        pendingFillLabel = label
        pendingDiff = diff
        pendingAfterApply = afterApply
        pendingPaste = parsed
    }

    /**
     * AI 结果的统一写入：无冲突（空白新建单 + 自动定位占坑单）时零弹窗直接全量填入，
     * 有用户手填冲突时弹「全部覆盖 / 只补空白项」确认。
     */
    fun requestApplyAi(extracted: AiExtractedRecord) {
        val diff = ui.draft.pendingAiDiff(extracted, ui.locationAutoFilled)
        if (diff.isEmpty()) {
            viewModel.applyAiExtracted(extracted, overwrite = false)
            val names = extracted.labels()
            scope.launch {
                snackbar.showSnackbar(
                    if (names.isEmpty()) "AI 已识别" else "AI 已自动填入：" + names.joinToString("、"),
                )
            }
            return
        }
        pendingAi = extracted
        pendingDiff = diff
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(20),
    ) { uris -> viewModel.importUris(uris) }
    val ocrLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        uri?.let {
            viewModel.recognizeImage(
                uri = it,
                attach = true,
                onParsed = { parsed -> requestApply(parsed, "识图") },
                onAiExtracted = { extracted -> requestApplyAi(extracted) },
            )
        }
    }

    val attemptBack: () -> Unit = {
        if (ui.saving) {
            scope.launch { snackbar.showSnackbar("正在保存，请稍候") }
        } else if (viewModel.hasUnsavedChanges()) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    fun pasteOrder() {
        val text = runCatching {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
            } else {
                ""
            }
        }.getOrDefault("")
        if (text.isBlank()) {
            scope.launch { snackbar.showSnackbar("剪贴板没有文字或无法读取") }
            return
        }
        viewModel.parsePastedTextForFill(text) { result ->
            val extracted = result.extracted
            if (result.usedAi && extracted != null) {
                requestApplyAi(extracted)
                return@parsePastedTextForFill
            }
            if (result.parsed.isEmpty) {
                val reason = result.fallbackReason
                scope.launch {
                    snackbar.showSnackbar(
                        if (reason != null) {
                            "AI 未能识别：$reason"
                        } else {
                            "没识别到订单信息，可手动填写"
                        },
                    )
                }
                return@parsePastedTextForFill
            }
            requestApply(result.parsed, "剪贴板")
        }
    }

    LaunchedEffect(autoPaste, ui.initialized) {
        if (autoPaste && !autoPasted && ui.initialized) {
            autoPasted = true
            pasteOrder()
        }
    }

    // Annotate a not-yet-saved draft in place; the annotated image replaces the draft and keeps
    // its category (e.g. ORDER_SCREENSHOT) without touching the database.
    annotatingPending?.let { draft ->
        val container = (context.applicationContext as com.quabtun.louji.LouJiApp).container
        val annotationFactory = remember(container) {
            com.quabtun.louji.ui.AppViewModelFactory(container)
        }
        val annotationViewModel: com.quabtun.louji.ui.media.AnnotationViewModel =
            androidx.lifecycle.viewmodel.compose.viewModel(factory = annotationFactory)
        com.quabtun.louji.ui.media.ImageAnnotationScreen(
            viewModel = annotationViewModel,
            attachmentId = -1L,
            onClose = { annotatingPending = null },
            pendingSource = draft,
            onPendingAnnotated = { annotated ->
                viewModel.replacePending(draft, annotated)
                annotatingPending = null
            },
        )
        return
    }

    if (showCamera) {
        CameraCaptureScreen(
            mediaStore = mediaStore,
            initialVideo = cameraVideo,
            onClose = { showCamera = false },
            onCaptured = { draft ->
                viewModel.addCaptured(draft)
                showCamera = false
            },
        )
        return
    }

    LouJiGlassBackdrop {
    Scaffold(
        modifier = Modifier
            .testTag("record_edit")
            .semantics { testTagsAsResourceId = true },
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (ui.isEditing) "编辑记录" else "新记录",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = attemptBack,
                        modifier = Modifier.testTag("close_edit"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                },
                actions = {},
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
            )
        },
        bottomBar = {
            Surface(
                color = LocalLouJiGlassColors.current.elevatedFill,
            ) {
                Column {
                    // 仅顶部一条全宽 1dp 镜面高光分界线（去掉左右底三边多余白框）。
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = LocalLouJiGlassColors.current.rimTop,
                    )
                    Box(modifier = Modifier.navigationBarsPadding().imePadding()) {
                        Button(
                            onClick = { viewModel.save(onSaved) },
                            enabled = !ui.saving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                                .height(52.dp)
                                .pressScale(pressedScale = 0.97f)
                                .testTag("save_record"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            if (ui.saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text("保存记录", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        },
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .verticalScroll(formScrollState)
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 24.dp)
                    .testTag("form_scroll"),
            ) {
                // ---- 10-second workbench: one compact row of two primary tools ----
                val aiToolBusy = ui.aiAnalyzing || ui.recognizing
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ToolTile(
                        label = if (ui.aiAnalyzing) "AI 分析中…" else "粘贴运单",
                        icon = R.drawable.ic_export,
                        modifier = Modifier.weight(1f).testTag("paste_order"),
                        loading = ui.aiAnalyzing,
                        enabled = !aiToolBusy,
                        onClick = { pasteOrder() },
                    )
                    ToolTile(
                        label = if (ui.recognizing) "识别中…" else "识图填单",
                        icon = R.drawable.ic_gallery,
                        modifier = Modifier.weight(1f).testTag("ocr_order"),
                        loading = ui.recognizing,
                        enabled = !aiToolBusy,
                        onClick = {
                            ocrLauncher.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                ),
                            )
                        },
                    )
                }

                // AI / OCR 解析态内联提示卡：非阻塞展示扫描动效与骨架字段，完成后自然收起。
                AnimatedVisibility(
                    visible = aiToolBusy,
                    enter = LouJiMotion.expandEnter(reducedMotion),
                    exit = LouJiMotion.collapseExit(reducedMotion),
                ) {
                    LouJiGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("ai_scan_status"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            LouJiLottieIcon(
                                rawRes = R.raw.lottie_ai_scan,
                                tintColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                                iterations = LottieConstants.IterateForever,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (ui.aiAnalyzing) {
                                        "AI 正在解析订单…"
                                    } else {
                                        "正在识别截图文字…"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.82f)
                                        .height(11.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .louJiShimmer(active = true),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.58f)
                                        .height(11.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .louJiShimmer(active = true),
                                )
                            }
                        }
                    }
                }

                if (ui.recognizedFields.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    RecognitionSummary(fields = ui.recognizedFields, draft = ui.draft)
                }

                // 通用建筑类型决定「爬楼与门状态」是否展开：小区默认隐藏，老楼/街巷默认展示。
                val buildingCategory = BuildingCategoryClassifier.classify(
                    location = ui.draft.location,
                    floor = ui.draft.floor,
                    roomNo = ui.draft.roomNo,
                    extraHint = "${ui.draft.climbNote} ${ui.draft.remark}",
                )
                val hasExistingClimbOrDoorData =
                    ui.draft.doorIntact != DoorStatus.UNKNOWN ||
                        ui.draft.canOpenFromAbove != DoorOpenOption.UNKNOWN ||
                        ui.draft.climbNote.isNotBlank()
                val showClimbAndDoorCard = when {
                    buildingCategory == BuildingCategory.RESIDENTIAL_COMPOUND ->
                        ui.manualShowClimbDoor || hasExistingClimbOrDoorData
                    buildingCategory == BuildingCategory.OLD_WALKUP_WITH_FLOOR -> true
                    else -> ui.manualShowClimbDoor || hasExistingClimbOrDoorData
                }

                Spacer(Modifier.height(12.dp))
                // ---- Card 1: place, room/floor, phone tail ----
                FormCard(title = "位置与房号") {
                    OutlinedTextField(
                        value = ui.draft.location,
                        onValueChange = viewModel::setLocation,
                        modifier = Modifier.fillMaxWidth().testTag("field_location"),
                        label = { Text("位置 *") },
                        placeholder = { Text("小区 / 楼栋，如 XX小区 3 栋") },
                        isError = ui.errors.location != null,
                        supportingText = ui.errors.location?.let { { Text(it) } },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (addressGeocoder != null) {
                                        // 先收起软键盘并清焦点，再展开同窗悬浮地图，避免键盘遮挡/误触。
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                        showVerifyMap = true
                                    } else {
                                        viewModel.resolveLocationCoordinates(force = true)
                                    }
                                },
                                modifier = Modifier.testTag("resolve_location_coordinates"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_pin),
                                    contentDescription = "地图校验位置",
                                )
                            }
                        },
                    )
                    // 按位置文字匹配地图坐标的状态提示。
                    AnimatedContent(
                        targetState = when {
                            ui.resolvingLocation -> LocationStatus.RESOLVING
                            ui.locationCoordinateMatched -> LocationStatus.MATCHED
                            ui.draft.location.isNotBlank() -> LocationStatus.UNMATCHED
                            else -> LocationStatus.EMPTY
                        },
                        transitionSpec = {
                            if (reducedMotion) {
                                (fadeIn(tween(80)) togetherWith fadeOut(tween(60)))
                            } else {
                                (fadeIn(tween(LouJiMotion.FAST_MS)) togetherWith fadeOut(
                                    tween(LouJiMotion.FAST_MS),
                                ))
                            }
                        },
                        label = "locationStatus",
                    ) { status ->
                        when (status) {
                            LocationStatus.EMPTY -> Box(Modifier)
                            LocationStatus.RESOLVING -> Row(
                                modifier = Modifier.padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(120.dp)
                                        .height(12.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .louJiShimmer(active = true),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "正在根据地址匹配地图位置…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            LocationStatus.MATCHED -> Row(
                                modifier = Modifier.padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                LouJiLottieIcon(
                                    rawRes = R.raw.lottie_pin_confirm,
                                    tintColor = LocalLouJiStatusColors.current.noStair,
                                    modifier = Modifier.size(18.dp),
                                    iterations = 1,
                                )
                                Text(
                                    text = "已按地址匹配地图位置",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LocalLouJiStatusColors.current.noStair,
                                )
                            }
                            LocationStatus.UNMATCHED -> Text(
                                modifier = Modifier.padding(top = 6.dp),
                                text = ui.locationResolveHint
                                    ?: "暂未自动匹配到坐标，可点击右侧图标重试或在地图拖动选点",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (recentLocations.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            recentLocations.take(6).forEach { place ->
                                FilterChip(
                                    selected = ui.draft.location == place,
                                    onClick = { viewModel.setLocation(place) },
                                    label = { Text(place, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // 先输房号 → 自动带出楼层 → 不准再改，符合单手录单动线。
                        OutlinedTextField(
                            value = ui.draft.roomNo,
                            onValueChange = viewModel::setRoomNo,
                            modifier = Modifier.weight(1.3f).testTag("field_room"),
                            label = { Text("房号") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                        OutlinedTextField(
                            value = ui.draft.floor,
                            onValueChange = viewModel::setFloor,
                            modifier = Modifier.weight(1f).testTag("field_floor"),
                            label = { Text("楼层") },
                            singleLine = true,
                            supportingText = if (ui.floorAutoFilledFromRoom) {
                                { Text("已按房号首字自动填入，可直接修改") }
                            } else {
                                null
                            },
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = ui.draft.phoneTail,
                        onValueChange = viewModel::setPhoneTail,
                        modifier = Modifier.fillMaxWidth().testTag("field_tail"),
                        label = { Text("手机尾号") },
                        singleLine = true,
                        isError = ui.errors.phoneTail != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                    )
                    // 识别为现代小区时默认收起爬楼/门状态；极少数无电梯老楼可手动展开。
                    if (!showClimbAndDoorCard) {
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            onClick = viewModel::toggleManualClimbDoor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("toggle_manual_climb_door"),
                            contentPadding = PaddingValues(vertical = 2.dp),
                        ) {
                            Text(
                                text = "老楼或特殊情况？手动填写爬楼与门状态",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showClimbAndDoorCard,
                    enter = LouJiMotion.expandEnter(reducedMotion),
                    exit = LouJiMotion.collapseExit(reducedMotion),
                ) {
                    Column {
                        Spacer(Modifier.height(16.dp))
                        // ---- Card 2: climb decision + door state (only for walk-ups) ----
                        FormCard(title = "爬楼决策") {
                            val stairsSelected = ui.draft.noStairs != TriState.YES
                            TileSegmentedSelector(
                                options = listOf(
                                    TriState.NO to "要爬",
                                    TriState.YES to "免爬",
                                ),
                                selected = if (stairsSelected) TriState.NO else TriState.YES,
                                onSelect = viewModel::setNoStairs,
                                selectedContainerColor = if (stairsSelected) {
                                    statusColors.stairContainer
                                } else {
                                    statusColors.noStairContainer
                                },
                                selectedContentColor = if (stairsSelected) {
                                    statusColors.onStairContainer
                                } else {
                                    statusColors.onNoStairContainer
                                },
                                selectedBorderColor = if (stairsSelected) {
                                    statusColors.stair.copy(alpha = 0.55f)
                                } else {
                                    statusColors.noStair.copy(alpha = 0.45f)
                                },
                                testTagPrefix = "decision_tile",
                            )
                            // 选「免爬」时隐藏门状态与开门情况（VM 会同时清空未保存的门状态）。
                            AnimatedVisibility(
                                visible = ui.draft.noStairs != TriState.YES,
                                enter = LouJiMotion.expandEnter(reducedMotion),
                                exit = LouJiMotion.collapseExit(reducedMotion),
                            ) {
                                Column {
                                    Spacer(Modifier.height(8.dp))
                                    Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    val doorColors = when (ui.draft.doorIntact) {
                                        DoorStatus.DAMAGED -> statusColors.dangerContainer to
                                            statusColors.onDangerContainer
                                        DoorStatus.NO_DOOR -> statusColors.infoContainer to
                                            statusColors.onInfoContainer
                                        DoorStatus.INTACT -> statusColors.noStairContainer to
                                            statusColors.onNoStairContainer
                                        DoorStatus.UNKNOWN ->
                                            MaterialTheme.colorScheme.surface to
                                                MaterialTheme.colorScheme.onSurface
                                    }
                                    CompactSegmentedRow(
                                        label = "门状态",
                                        options = listOf(
                                            DoorStatus.INTACT to "完好",
                                            DoorStatus.DAMAGED to "损坏",
                                            DoorStatus.NO_DOOR to "没有门",
                                        ),
                                        selected = ui.draft.doorIntact,
                                        onSelect = viewModel::setDoorIntact,
                                        testTagPrefix = "door",
                                        selectedContainerColor = doorColors.first,
                                        selectedContentColor = doorColors.second,
                                        selectedBorderColor = when (ui.draft.doorIntact) {
                                            DoorStatus.DAMAGED -> statusColors.danger.copy(alpha = 0.45f)
                                            DoorStatus.NO_DOOR -> statusColors.info.copy(alpha = 0.45f)
                                            DoorStatus.INTACT -> statusColors.noStair.copy(alpha = 0.45f)
                                            DoorStatus.UNKNOWN -> MaterialTheme.colorScheme.outline
                                        },
                                    )
                                    AnimatedVisibility(
                                        visible = ui.draft.doorIntact == DoorStatus.INTACT,
                                        enter = LouJiMotion.expandEnter(reducedMotion),
                                        exit = LouJiMotion.collapseExit(reducedMotion),
                                    ) {
                                        Column {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(vertical = 6.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant
                                                    .copy(alpha = 0.7f),
                                            )
                                            Text(
                                                text = "开门情况",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            // 「门好但下来拿」6 个字，按 0.9 : 1.0 : 1.35 分配宽度，
                                            // 允许两行，避免被截断成省略号。
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                DoorOpenOptionChip(
                                                    text = "能开门",
                                                    selected = ui.draft.canOpenFromAbove ==
                                                        DoorOpenOption.CAN_OPEN,
                                                    container = statusColors.noStairContainer,
                                                    content = statusColors.onNoStairContainer,
                                                    border = statusColors.noStair,
                                                    tag = "open_above_0",
                                                    modifier = Modifier.weight(0.9f),
                                                    onClick = {
                                                        viewModel.setCanOpenFromAbove(
                                                            DoorOpenOption.CAN_OPEN,
                                                        )
                                                    },
                                                )
                                                DoorOpenOptionChip(
                                                    text = "不能开门",
                                                    selected = ui.draft.canOpenFromAbove ==
                                                        DoorOpenOption.CANNOT_OPEN,
                                                    container = statusColors.stairContainer,
                                                    content = statusColors.onStairContainer,
                                                    border = statusColors.stair,
                                                    tag = "open_above_1",
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        viewModel.setCanOpenFromAbove(
                                                            DoorOpenOption.CANNOT_OPEN,
                                                        )
                                                    },
                                                )
                                                DoorOpenOptionChip(
                                                    text = "门好但下来拿",
                                                    selected = ui.draft.canOpenFromAbove ==
                                                        DoorOpenOption.COME_DOWN,
                                                    container = statusColors.noStairContainer,
                                                    content = statusColors.onNoStairContainer,
                                                    border = statusColors.noStair,
                                                    tag = "open_above_2",
                                                    modifier = Modifier.weight(1.35f),
                                                    onClick = {
                                                        viewModel.setCanOpenFromAbove(
                                                            DoorOpenOption.COME_DOWN,
                                                        )
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                }
                            }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val presets = if (ui.draft.noStairs == TriState.YES) {
                                    ClimbReasons.noStairs
                                } else {
                                    ClimbReasons.stairs
                                }
                                presets.forEach { reason ->
                                    FilterChip(
                                        selected = ui.draft.climbNote.contains(reason),
                                        onClick = {
                                            val current = ui.draft.climbNote
                                            val next = if (current.isBlank()) {
                                                reason
                                            } else if (current.contains(reason)) {
                                                current.replace("、$reason", "").replace(reason, "")
                                            } else {
                                                "$current、$reason"
                                            }
                                            viewModel.setClimbNote(next.trim('、', ' '))
                                        },
                                        label = { Text(reason) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = ui.draft.climbNote,
                                onValueChange = viewModel::setClimbNote,
                                modifier = Modifier.fillMaxWidth().testTag("field_climb_note"),
                                label = { Text(climbNoteLabel(ui.draft.noStairs)) },
                                placeholder = { Text(climbNotePlaceholder(ui.draft.noStairs)) },
                                supportingText = { Text("选填 · ${ui.draft.climbNote.length}/300") },
                                minLines = 1,
                                maxLines = 3,
                                shape = RoundedCornerShape(12.dp),
                            )
                            // 小区下无论手动展开还是因已填门状态而保持可见，都提供「收起并清除」。
                            if (buildingCategory == BuildingCategory.RESIDENTIAL_COMPOUND) {
                                TextButton(
                                    onClick = viewModel::collapseClimbDoor,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("toggle_manual_climb_door"),
                                    contentPadding = PaddingValues(vertical = 2.dp),
                                ) {
                                    Text(
                                        text = "收起并清除爬楼/门状态",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                // ---- Card 3: customer + remark (promoted to always visible) ----
                FormCard(title = "客户与备注") {
                    val whitelisted = ui.draft.trustList == TrustList.WHITELIST
                    CompactSegmentedRow(
                        label = "名单分类",
                        options = listOf(
                            TrustList.WHITELIST to "白名单",
                            TrustList.BLACKLIST to "黑名单",
                        ),
                        selected = ui.draft.trustList,
                        onSelect = viewModel::setTrustList,
                        testTagPrefix = "trust_list",
                        selectedContainerColor = if (whitelisted) {
                            statusColors.noStairContainer
                        } else {
                            statusColors.dangerContainer
                        },
                        selectedContentColor = if (whitelisted) {
                            statusColors.onNoStairContainer
                        } else {
                            statusColors.onDangerContainer
                        },
                        selectedBorderColor = if (whitelisted) {
                            statusColors.noStair.copy(alpha = 0.45f)
                        } else {
                            statusColors.danger.copy(alpha = 0.45f)
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    )
                    CompactSegmentedRow(
                        label = "性别",
                        options = listOf(
                            Gender.MALE to "男",
                            Gender.FEMALE to "女",
                            Gender.UNKNOWN to "未知",
                        ),
                        selected = ui.draft.gender,
                        onSelect = viewModel::setGender,
                        testTagPrefix = "gender",
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    )
                    val comeDownColors = if (ui.draft.willComeDown == TriState.YES) {
                        statusColors.noStairContainer to statusColors.onNoStairContainer
                    } else {
                        MaterialTheme.colorScheme.surface to MaterialTheme.colorScheme.onSurface
                    }
                    CompactSegmentedRow(
                        label = "会下楼吗",
                        options = listOf(
                            TriState.YES to "会",
                            TriState.NO to "不会",
                            TriState.UNKNOWN to "未知",
                        ),
                        selected = ui.draft.willComeDown,
                        onSelect = viewModel::setWillComeDown,
                        testTagPrefix = "come_down",
                        selectedContainerColor = comeDownColors.first,
                        selectedContentColor = comeDownColors.second,
                        selectedBorderColor = if (ui.draft.willComeDown == TriState.YES) {
                            statusColors.noStair.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = ui.draft.remark,
                        onValueChange = viewModel::setRemark,
                        modifier = Modifier.fillMaxWidth().testTag("field_remark"),
                        label = { Text("备注") },
                        supportingText = { Text("选填 · ${ui.draft.remark.length}/300") },
                        minLines = 1,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                    )
                }

                Spacer(Modifier.height(16.dp))
                // ---- Card 4: media ----
                FormCard(title = "现场影像") {
                    if (ui.existingMedia.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ui.existingMedia.forEach { attachment ->
                                if (attachment.id in ui.removedMediaIds) return@forEach
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    MediaTile(
                                        type = attachment.type,
                                        filePath = attachment.filePath,
                                        thumbPath = attachment.thumbPath,
                                        durationMs = attachment.durationMs,
                                        onRemove = { viewModel.removeExisting(attachment.id) },
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    // 48dp text buttons keep the two actions separate and tappable,
                                    // instead of two tiny overlays fighting for the same thumbnail.
                                    // Both are pro tools; simplified mode keeps only the remove (×).
                                    if (mediaProTools) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (attachment.type ==
                                                com.quabtun.louji.model.MediaType.IMAGE
                                            ) {
                                                TextButton(
                                                    onClick = { onOpenAnnotate(attachment.id) },
                                                    modifier = Modifier.testTag(
                                                        "annotate_${attachment.id}",
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.ic_brush),
                                                        contentDescription = null,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                    Spacer(Modifier.width(2.dp))
                                                    Text("标注", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                            TextButton(
                                                onClick = { showCategorySheetFor = attachment.id },
                                                contentPadding = PaddingValues(horizontal = 6.dp),
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_tag),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                                Spacer(Modifier.width(2.dp))
                                                Text(
                                                    text = attachment.category.categoryLabel(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (ui.pendingMedia.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ui.pendingMedia.forEachIndexed { index, media ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    MediaTile(
                                        type = media.type,
                                        filePath = media.filePath,
                                        thumbPath = media.thumbPath,
                                        durationMs = media.durationMs,
                                        modifier = Modifier.testTag("pending_media_$index"),
                                        onRemove = { viewModel.removePending(media) },
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    if (mediaProTools) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (media.type ==
                                                com.quabtun.louji.model.MediaType.IMAGE
                                            ) {
                                                TextButton(
                                                    onClick = { annotatingPending = media },
                                                    modifier = Modifier.testTag(
                                                        "pending_annotate_$index",
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.ic_brush),
                                                        contentDescription = null,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                    Spacer(Modifier.width(2.dp))
                                                    Text("标注", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                            TextButton(
                                                onClick = { showPendingCategoryFor = index },
                                                contentPadding = PaddingValues(horizontal = 6.dp),
                                                modifier = Modifier.testTag("pending_category_$index"),
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_tag),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                                Spacer(Modifier.width(2.dp))
                                                Text(
                                                    text = media.category.categoryLabel(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    OutlinedButton(
                        onClick = { showMediaSheet = true },
                        modifier = Modifier.fillMaxWidth().testTag("add_media"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("添加现场附件")
                    }
                }
            }
        }
    }

    if (showMediaSheet) {
        AlertDialog(
            onDismissRequest = { showMediaSheet = false },
            title = { Text("添加现场附件") },
            text = {
                Column {
                    Text(
                        if (mediaProTools) {
                            "从相册选截图 / 照片 / 视频，或直接拍照录像。"
                        } else {
                            "从相册选截图 / 照片，或直接拍照。"
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        onClick = {
                            showMediaSheet = false
                            galleryLauncher.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageAndVideo,
                                ),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("从相册选择") }
                    TextButton(
                        onClick = {
                            showMediaSheet = false
                            cameraVideo = false
                            showCamera = true
                        },
                        modifier = Modifier.fillMaxWidth().testTag("media_photo"),
                    ) { Text("拍照") }
                    // 录像 is a pro tool: simplified mode keeps the picker to album + photo.
                    if (mediaProTools) {
                        TextButton(
                            onClick = {
                                showMediaSheet = false
                                cameraVideo = true
                                showCamera = true
                            },
                            modifier = Modifier.fillMaxWidth().testTag("media_video"),
                        ) { Text("录像") }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showMediaSheet = false }) { Text("取消") } },
        )
    }

    if (ui.loadFailed) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text("记录不存在") },
            text = { Text("这条记录可能已经被删除。") },
            confirmButton = { TextButton(onClick = onBack) { Text("返回") } },
        )
    }

    if (showDiscardDialog) {
        ConfirmDialog(
            title = "放弃这单？",
            text = "已填写的内容和刚拍的照片不会保存。",
            confirmLabel = "放弃",
            destructive = true,
            onConfirm = {
                showDiscardDialog = false
                viewModel.discard()
                onBack()
            },
            onDismiss = { showDiscardDialog = false },
        )
    }

    pendingPaste?.let { parsed ->
        AlertDialog(
            onDismissRequest = {
                pendingPaste = null
                pendingAfterApply = null
            },
            title = { Text("用${pendingFillLabel}覆盖已填字段？") },
            text = {
                Column {
                    Text(
                        text = "以下字段会被替换：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    pendingDiff.forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val after = pendingAfterApply
                        pendingPaste = null
                        pendingAfterApply = null
                        pendingDiff = emptyList()
                        viewModel.applyParsed(parsed, overwrite = true)
                        after?.invoke()
                        scope.launch {
                            snackbar.showSnackbar("已从${pendingFillLabel}填入")
                        }
                    },
                ) { Text("覆盖填入") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingPaste = null
                        pendingAfterApply = null
                    },
                ) { Text("取消") }
            },
        )
    }

    pendingAi?.let { extracted ->
        AlertDialog(
            onDismissRequest = { pendingAi = null },
            title = { Text("AI 识别结果与已填内容不同") },
            text = {
                Column {
                    Text(
                        text = "以下字段会被替换：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    pendingDiff.forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingAi = null
                        pendingDiff = emptyList()
                        viewModel.applyAiExtracted(extracted, overwrite = true)
                        scope.launch { snackbar.showSnackbar("已全部覆盖填入") }
                    },
                ) { Text("全部覆盖填入") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingAi = null
                        pendingDiff = emptyList()
                        viewModel.applyAiExtracted(extracted, overwrite = false)
                        scope.launch { snackbar.showSnackbar("已只补空白项") }
                    },
                ) { Text("只补空白项") }
            },
        )
    }

    ui.duplicateConflict?.let { conflict ->
        val listLabel = if (conflict.trustList == TrustList.WHITELIST) "白名单" else "黑名单"
        AlertDialog(
            onDismissRequest = { viewModel.dismissDuplicateConflict() },
            title = { Text("已存在相同记录") },
            text = {
                Column {
                    Text(
                        text = "该位置与房号已在「$listLabel」中记录过，无需重复记录。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "位置：${conflict.location.ifBlank { "未填写" }}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "楼层 / 房号：${placeDisplay(conflict.floor, conflict.roomNo)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissDuplicateConflict()
                        viewModel.discard()
                        onOpenExisting(conflict.recordId)
                    },
                    modifier = Modifier.testTag("open_existing_record"),
                ) { Text("查看已有记录") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissDuplicateConflict() }) {
                    Text("返回修改")
                }
            },
        )
    }

    showCategorySheetFor?.let { attachmentId ->
        CategoryDialog(
            onDismiss = { showCategorySheetFor = null },
            onPick = { category ->
                showCategorySheetFor = null
                viewModel.setExistingCategory(attachmentId, category)
            },
        )
    }
    showPendingCategoryFor?.let { index ->
        val media = ui.pendingMedia.getOrNull(index)
        CategoryDialog(
            onDismiss = { showPendingCategoryFor = null },
            onPick = { category ->
                showPendingCategoryFor = null
                media?.let { viewModel.setPendingCategory(it, category) }
            },
        )
    }

    // 悬浮地图校验：确认后写回位置文字与坐标，并取消在途旧寻址。
    if (showVerifyMap && addressGeocoder != null) {
        LocationVerifyMapDialog(
            initialLocation = ui.draft.location,
            initialLatitude = ui.draft.latitude,
            initialLongitude = ui.draft.longitude,
            referenceLandmarks = ui.miniMapLandmarks,
            addressGeocoder = addressGeocoder,
            onDismiss = { showVerifyMap = false },
            onConfirm = { location, latitude, longitude ->
                showVerifyMap = false
                viewModel.setLocationWithCoordinates(location, latitude, longitude)
                scope.launch { snackbar.showSnackbar("已校验并更新位置") }
            },
        )
    }
    }
}

@Composable
private fun ToolTile(
    label: String,
    icon: Int,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    LouJiGlassPill(
        modifier = modifier
            .heightIn(min = 40.dp)
            // 禁用（AI/OCR 忙碌）时明确降透明度，让用户感知不可点。
            .alpha(if (enabled || loading) 1f else 0.48f)
            .pressScale(enabled = enabled, pressedScale = 0.97f),
        shape = RoundedCornerShape(12.dp),
        elevated = false,
        onClick = if (enabled) onClick else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FormCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    LouJiGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun CategoryDialog(onDismiss: () -> Unit, onPick: (AttachmentCategory) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("附件分类") },
        text = {
            Column {
                AttachmentCategory.entries.forEach { category ->
                    TextButton(
                        onClick = { onPick(category) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(category.categoryLabel(), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun climbNoteLabel(noStairs: TriState): String =
    if (noStairs == TriState.YES) "为什么不用爬楼" else "为什么要爬楼"

private fun climbNotePlaceholder(noStairs: TriState): String =
    if (noStairs == TriState.YES) {
        "如：电梯直达 / 客户下楼拿"
    } else {
        "如：老小区无电梯 / 电梯坏了"
    }

/** Human-readable diff of filled fields the incoming parse would replace. */
internal fun RecordDraft.pendingDiff(
    parsed: ParsedOrder,
    locationAutoFilled: Boolean = false,
): List<String> = buildList {
    fun cmp(label: String, current: String, incoming: String?) {
        val next = incoming?.trim().orEmpty()
        if (next.isNotEmpty() && current.isNotBlank() && current.trim() != next) {
            add("· $label：${current.trim()} → $next")
        }
    }
    // 自动定位占坑的 location 不触发覆盖确认弹窗。
    if (!locationAutoFilled) cmp("位置", location, parsed.location)
    cmp("尾号", phoneTail, parsed.phoneTail)
    cmp("楼层", floor, parsed.floor)
    cmp("房号", roomNo, parsed.roomNo)
}

/** 用户手填字段与 AI 结果的冲突清单；自动定位占坑的 location 不算冲突。 */
internal fun RecordDraft.pendingAiDiff(
    ai: AiExtractedRecord,
    locationAutoFilled: Boolean,
): List<String> = buildList {
    fun cmp(label: String, current: String, incoming: String?) {
        val next = incoming?.trim().orEmpty()
        if (next.isNotEmpty() && current.isNotBlank() && current.trim() != next) {
            add("· $label：${current.trim()} → $next")
        }
    }
    fun cmpTri(label: String, current: TriState, incoming: TriState?) {
        if ((incoming == TriState.YES || incoming == TriState.NO) &&
            (current == TriState.YES || current == TriState.NO) &&
            current != incoming
        ) {
            add("· $label：${current.label()} → ${incoming.label()}")
        }
    }
    fun cmpDoor(current: DoorStatus, incoming: DoorStatus?) {
        if (incoming != null && incoming != DoorStatus.UNKNOWN &&
            current != DoorStatus.UNKNOWN && current != incoming
        ) {
            add("· 门状态：${current.doorLabel()} → ${incoming.doorLabel()}")
        }
    }
    fun cmpOpen(current: DoorOpenOption, incoming: DoorOpenOption?) {
        if (incoming != null && incoming != DoorOpenOption.UNKNOWN &&
            current != DoorOpenOption.UNKNOWN && current != incoming
        ) {
            add("· 开门情况：${current.canOpenLabel()} → ${incoming.canOpenLabel()}")
        }
    }

    if (!locationAutoFilled) cmp("位置", location, ai.location)
    cmp("房号", roomNo, ai.roomNo)
    cmp("楼层", floor, ai.floor)
    cmp("尾号", phoneTail, ai.phoneTail)
    cmp("爬楼说明", climbNote, ai.climbNote)
    cmp("备注", remark, ai.remark)
    cmpDoor(doorIntact, ai.doorIntact)
    cmpOpen(canOpenFromAbove, ai.canOpenFromAbove)
    cmpTri("会下楼", willComeDown, ai.willComeDown)
    if (ai.gender == Gender.MALE || ai.gender == Gender.FEMALE) {
        if ((gender == Gender.MALE || gender == Gender.FEMALE) && gender != ai.gender) {
            add("· 性别：${gender.label()} → ${ai.gender.label()}")
        }
    }
    if (ai.trustList != null && ai.trustList != TrustList.WHITELIST && trustList != ai.trustList) {
        add("· 名单：${trustList.name} → ${ai.trustList.name}")
    }
}

private fun TriState.label(): String = when (this) {
    TriState.YES -> "是"
    TriState.NO -> "否"
    TriState.UNKNOWN -> "未知"
}

private fun Gender.label(): String = when (this) {
    Gender.MALE -> "男"
    Gender.FEMALE -> "女"
    Gender.UNKNOWN -> "未知"
}

/** "已提取：位置 · 房号 · 尾号" plus a red reminder for required fields the parse missed. */
@Composable
private fun RecognitionSummary(fields: List<String>, draft: RecordDraft) {
    val status = LocalLouJiStatusColors.current
    val missing = buildList {
        if (draft.location.isBlank()) add("位置")
        if (draft.floor.isBlank()) add("楼层")
        if (draft.roomNo.isBlank()) add("房号")
    }
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("recognition_summary"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (missing.isEmpty()) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                status.danger.copy(alpha = 0.5f)
            },
        ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = status.noStair,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "识别结果",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "已提取 ${fields.size} 项",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                fields.forEach { label ->
                    SemanticPill(text = label, tone = PillTone.INFO)
                }
            }
            if (missing.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "待补：${missing.joinToString("、")}",
                    style = MaterialTheme.typography.labelMedium,
                    color = status.danger,
                )
            }
        }
    }
}

/**
 * 「开门情况」三段式胶囊：按权重分配宽度、允许两行，保证「门好但下来拿」不被截断。
 * 全部颜色来自语义令牌，不出现任何硬编码色值。
 */
@Composable
private fun DoorOpenOptionChip(
    text: String,
    selected: Boolean,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
    border: androidx.compose.ui.graphics.Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 38.dp).testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) container else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) content else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            if (selected) border.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
            )
        }
    }
}


/** 位置匹配三态（AnimatedContent 驱动）：解析中 / 已匹配 / 未匹配。 */
private enum class LocationStatus { EMPTY, RESOLVING, MATCHED, UNMATCHED }
