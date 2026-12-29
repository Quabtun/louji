package com.quabtun.louji

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.quabtun.louji.data.AppSettings
import com.quabtun.louji.data.OrderAutoSaver
import com.quabtun.louji.data.SharePayload
import com.quabtun.louji.data.ai.AiAnalyzeOutcome
import com.quabtun.louji.data.ai.AiExtractedRecord
import com.quabtun.louji.model.BackupReminder
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.ui.AppViewModelFactory
import com.quabtun.louji.ui.detail.RecordDetailScreen
import com.quabtun.louji.ui.detail.RecordDetailViewModel
import com.quabtun.louji.ui.edit.RecordEditScreen
import com.quabtun.louji.ui.edit.RecordEditViewModel
import com.quabtun.louji.ui.list.RecordListScreen
import com.quabtun.louji.ui.list.RecordListViewModel
import com.quabtun.louji.ui.map.MapScreen
import com.quabtun.louji.ui.map.MapViewModel
import com.quabtun.louji.ui.media.ImageAnnotationScreen
import com.quabtun.louji.ui.media.MediaViewerScreen
import com.quabtun.louji.ui.media.MediaViewerViewModel
import com.quabtun.louji.ui.media.RecordMediaScreen
import com.quabtun.louji.ui.media.RecordMediaViewModel
import com.quabtun.louji.ui.onboarding.OnboardingScreen
import com.quabtun.louji.ui.settings.SettingsScreen
import com.quabtun.louji.ui.settings.SettingsViewModel
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import com.quabtun.louji.ui.theme.LocalLouJiGlassColors
import com.quabtun.louji.ui.theme.LouJiGlassPill
import com.quabtun.louji.ui.theme.LouJiTheme
import com.quabtun.louji.ui.theme.LocalReducedMotion
import com.quabtun.louji.ui.theme.LouJiMotion
import com.quabtun.louji.ui.theme.pressScale
import com.quabtun.louji.ui.update.UpdateSheet
import com.quabtun.louji.ui.update.UpdateUiState
import com.quabtun.louji.ui.update.UpdateViewModel
import com.quabtun.louji.util.ClipboardOrderParser
import com.quabtun.louji.util.OcrLayoutAnalyzer
import com.quabtun.louji.util.ParsedOrder
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var shareTick by mutableIntStateOf(0)
    private var shortcutTick by mutableIntStateOf(0)
    private var shortcutKind by mutableStateOf<String?>(null)

    private val container: AppContainer by lazy { (application as LouJiApp).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            LouJiRoot(
                container = container,
                shareTick = shareTick,
                shortcutTick = shortcutTick,
                shortcutKind = shortcutKind,
                onShortcutConsumed = { shortcutKind = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val stream: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (text != null || stream != null) {
                    container.shareIntake.submit(SharePayload(text = text, imageUri = stream))
                    shareTick++
                    // The activity can be recreated (rotation / theme change) with the same
                    // launch intent; consume it so a share is never auto-saved twice.
                    setIntent(Intent())
                }
            }
            else -> {
                val kind = intent.getStringExtra(EXTRA_SHORTCUT)
                if (kind != null) {
                    shortcutKind = kind
                    shortcutTick++
                    setIntent(Intent())
                }
            }
        }
    }
}

private const val EXTRA_SHORTCUT = "louji.shortcut"

private const val ROUTE_LEDGER = "ledger"
private const val ROUTE_MAP = "map"
private const val ROUTE_ME = "me"
private const val ROUTE_EDIT =
    "edit?recordId={recordId}&building={building}&pasteNow={pasteNow}" +
        "&lat={lat}&lng={lng}&trustList={trustList}"
private const val ROUTE_DETAIL = "detail/{recordId}"
private const val ROUTE_RECORD_MEDIA = "record-media/{recordId}"
private const val ROUTE_VIEWER = "viewer/{recordId}?index={index}"
private const val ROUTE_ANNOTATE = "annotate/{attachmentId}"
private const val GITHUB_URL = "https://github.com/Quabtun/louji"

@Composable
private fun LouJiRoot(
    container: AppContainer,
    shareTick: Int,
    shortcutTick: Int,
    shortcutKind: String?,
    onShortcutConsumed: () -> Unit,
) {
    val factory = remember(container) { AppViewModelFactory(container) }
    val updateViewModel: UpdateViewModel = viewModel(factory = factory)
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val updateSheetVisible by updateViewModel.sheetVisible.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var settings by remember { mutableStateOf(AppSettings()) }
    var settingsReady by remember { mutableStateOf(false) }
    var showBackupReminder by remember { mutableStateOf(false) }
    var searchFocusTick by remember { mutableIntStateOf(0) }
    var openTrashTick by remember { mutableIntStateOf(0) }
    var mapFocusRecordId by remember { mutableStateOf<Long?>(null) }
    var mapFocusTick by remember { mutableIntStateOf(0) }
    var shareBusy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        container.settings.settings.collect {
            settings = it
            settingsReady = true
        }
    }
    LaunchedEffect(Unit) { updateViewModel.checkOnStartup() }
    LaunchedEffect(updateState) {
        when (val state = updateState) {
            is UpdateUiState.UpToDate -> {
                snackbarHostState.showSnackbar("已经是最新版本")
                updateViewModel.consumeUpToDate()
            }
            is UpdateUiState.Error -> {
                snackbarHostState.showSnackbar(state.message)
                updateViewModel.consumeError()
            }
            else -> Unit
        }
    }

    LouJiTheme(themeMode = settings.themeMode) {
        val scope = rememberCoroutineScope()
        // 必须在 LouJiTheme 内部读取，才能拿到 Theme 注入的系统减弱动画状态。
        val reducedMotion = LocalReducedMotion.current
        if (!settingsReady) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@LouJiTheme
        }
        if (!settings.onboardingSeen) {
            OnboardingScreen(
                onStart = { scope.launch { container.settings.setOnboardingSeen(true) } },
            )
            return@LouJiTheme
        }

        val navController = rememberNavController()
        val backStack by navController.currentBackStackEntryAsState()
        val currentRoute = backStack?.destination?.route
        val showBottomBar = currentRoute in setOf(
            ROUTE_LEDGER,
            ROUTE_MAP,
            ROUTE_ME,
        )

        fun switchTab(route: String) {
            navController.navigate(route) {
                popUpTo(ROUTE_LEDGER) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }

        // 从记录表/详情跳入地图并聚焦该记录；无坐标时地图侧会自动解析或进入点选绑定。
        fun openRecordOnMap(recordId: Long) {
            mapFocusRecordId = recordId
            mapFocusTick++
            switchTab(ROUTE_MAP)
        }

        suspend fun prepareSharedOrder(payload: SharePayload): PreparedShare {
            val text = payload.text?.trim().orEmpty()
            // Copy the screenshot first: the external URI can be revoked as soon as this method
            // returns, and the edit form must still be able to attach it.
            val media = if (payload.imageMedia == null && payload.imageUri != null) {
                runCatching { container.mediaStore.importFromUri(payload.imageUri) }.getOrNull()
            } else {
                payload.imageMedia
            }
            // AI is strictly best-effort: any failure flows into the existing local pipeline.
            var capturedLayout: com.quabtun.louji.util.StructuredOrderLayout? = null
            val aiExtracted = if (text.isNotEmpty() || payload.imageUri != null) {
                when (
                    val outcome = container.aiOrderAnalyzer.analyze(
                        text = text,
                        imageUri = payload.imageUri,
                        overrideTrustList = TrustList.WHITELIST,
                        workRegionHint = listOf(
                            container.addressGeocoder.currentWorkCity(),
                            container.addressGeocoder.currentWorkDistrict(),
                        ).filter { it.isNotBlank() }.joinToString("").takeIf { it.isNotBlank() },
                        onLayoutReady = { capturedLayout = it },
                    )
                ) {
                    is AiAnalyzeOutcome.Success -> outcome.extracted
                        .takeIf { it.hasUsableFields() }
                    else -> null
                }
            } else {
                null
            }
            if (aiExtracted != null) {
                // AI 成功分支也不丢小地图地标：合并 AI 地标 + 内部布局地标 + 调用方 OCR 地标。
                val payloadLayoutLandmarks = payload.ocr?.let { OcrLayoutAnalyzer.analyze(it) }
                    ?.miniMapLandmarks.orEmpty()
                val mergedLandmarks = (aiExtracted.mapLandmarks +
                    capturedLayout?.miniMapLandmarks.orEmpty() +
                    payloadLayoutLandmarks)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .take(5)
                return PreparedShare(
                    parsed = ParsedOrder(),
                    rawText = text,
                    ocr = null,
                    media = media,
                    aiExtracted = aiExtracted,
                    referenceLandmarks = mergedLandmarks,
                )
            }
            val fromText = if (text.isNotEmpty()) {
                ClipboardOrderParser.parse(text)
            } else {
                ParsedOrder()
            }
            val ocr = payload.ocr ?: payload.imageUri?.let { uri ->
                runCatching { container.orderTextRecognizer.analyze(uri) }.getOrElse {
                    com.quabtun.louji.data.OcrResult(errorReason = "无法读取图片文件")
                }
            }
            // 先按空间布局剔除骑手页头部/导航等噪声，再解析订单正文；地标随之透传。
            val layout = ocr?.let { OcrLayoutAnalyzer.analyze(it) }
            val fromImageRaw = layout?.coreText
                ?.ifBlank { ocr.rawText }
                ?.takeIf { it.isNotBlank() }
                ?.let { ClipboardOrderParser.parse(it) }
                ?: ParsedOrder()
            // 订单卡漏楼层时用小地图「送」图标标注兜底。
            val fromImage = if (fromImageRaw.floor.isNullOrBlank() &&
                !layout?.miniMapFloorHint.isNullOrBlank()
            ) {
                fromImageRaw.copy(floor = layout?.miniMapFloorHint)
            } else {
                fromImageRaw
            }
            val parsed = if (!fromText.isEmpty) fromText.fillMissingFrom(fromImage) else fromImage
            return PreparedShare(
                parsed = parsed,
                rawText = listOf(text, ocr?.rawText.orEmpty())
                    .filter { it.isNotBlank() }
                    .joinToString("\n"),
                ocr = ocr,
                media = media,
                referenceLandmarks = layout?.miniMapLandmarks.orEmpty(),
            )
        }

        LaunchedEffect(shareTick) {
            if (shareTick == 0) return@LaunchedEffect
            val payload = container.shareIntake.payload.value ?: return@LaunchedEffect
            if (!settings.autoSaveOrders) {
                if (payload.aiExtracted == null) {
                    // Prepare once here so the form never re-reads a revoked external URI and
                    // receives the AI result without a second network round-trip.
                    shareBusy = true
                    val prepared = runCatching { prepareSharedOrder(payload) }.getOrNull()
                    shareBusy = false
                    if (prepared != null) {
                        container.shareIntake.submit(
                            payload.copy(
                                ocr = prepared.ocr,
                                imageMedia = prepared.media,
                                text = payload.text ?: prepared.rawText.takeIf { it.isNotBlank() },
                                aiExtracted = prepared.aiExtracted,
                            ),
                        )
                    }
                }
                navController.navigate(editRoute())
                return@LaunchedEffect
            }
            container.shareIntake.consume()
            shareBusy = true
            val prepared = runCatching { prepareSharedOrder(payload) }
            val result = prepared.mapCatching { item ->
                if (item.aiExtracted == null && item.parsed.isEmpty) error("empty order")
                container.orderAutoSaver.save(
                    parsed = item.parsed,
                    screenshotUri = if (item.media == null) payload.imageUri else null,
                    sourceLabel = when {
                        item.aiExtracted != null -> "AI 分析"
                        payload.imageUri != null -> "分享截图"
                        else -> "分享文字"
                    },
                    rawText = item.rawText,
                    preImportedMedia = item.media,
                    aiExtracted = item.aiExtracted,
                    referenceLandmarks = item.referenceLandmarks,
                )
            }
            shareBusy = false
            result.fold(
                onSuccess = { saved ->
                    navController.navigate("detail/${saved.recordId}") {
                        popUpTo(ROUTE_LEDGER)
                    }
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (saved.skippedDuplicate) {
                                "已存在相同记录，已为你打开原记录（未重复保存）"
                            } else {
                                "已自动保存：${saved.label()}"
                            },
                        )
                    }
                },
                onFailure = { error ->
                    // Hand the screenshot/text back to the form so nothing the rider shared is lost.
                    val preparedShare = prepared.getOrNull()
                    container.shareIntake.submit(
                        payload.copy(
                            ocr = preparedShare?.ocr,
                            imageMedia = preparedShare?.media,
                            aiExtracted = preparedShare?.aiExtracted,
                        ),
                    )
                    navController.navigate(editRoute())
                    val reason = preparedShare?.ocr?.errorReason
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            when {
                                reason != null -> "识别未完成：$reason，已为你打开手动建单"
                                error.message == "empty order" ->
                                    "未识别出有效订单信息，已为你打开手动建单"
                                else -> "保存失败，已为你打开手动建单"
                            },
                        )
                    }
                },
            )
        }
        LaunchedEffect(shortcutTick) {
            if (shortcutTick > 0) {
                when (shortcutKind) {
                    "record" -> navController.navigate(editRoute())
                    "paste" -> navController.navigate(editRoute(pasteNow = true))
                    "search" -> {
                        searchFocusTick++
                        switchTab(ROUTE_LEDGER)
                    }
                }
                onShortcutConsumed()
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_LEDGER,
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = {
                            if (reducedMotion) {
                                fadeIn(tween(80))
                            } else {
                                fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 12 }
                            }
                        },
                        exitTransition = {
                            if (reducedMotion) fadeOut(tween(60)) else fadeOut(tween(120))
                        },
                        popEnterTransition = {
                            if (reducedMotion) fadeIn(tween(80)) else fadeIn(tween(180))
                        },
                        popExitTransition = {
                            if (reducedMotion) {
                                fadeOut(tween(60))
                            } else {
                                fadeOut(tween(120)) + slideOutHorizontally(tween(200)) { it / 12 }
                            }
                        },
                    ) {
                        composable(
                            ROUTE_LEDGER,
                            enterTransition = { fadeIn(tween(if (reducedMotion) 80 else 160)) },
                            exitTransition = { fadeOut(tween(if (reducedMotion) 60 else 120)) },
                            popEnterTransition = { fadeIn(tween(if (reducedMotion) 80 else 160)) },
                            popExitTransition = { fadeOut(tween(if (reducedMotion) 60 else 120)) },
                        ) {
                            val viewModel: RecordListViewModel = viewModel(factory = factory)
                            RecordListScreen(
                                viewModel = viewModel,
                                onCreate = { trustList ->
                                    navController.navigate(editRoute(trustList = trustList))
                                },
                                onOpenDetail = { id -> navController.navigate("detail/$id") },
                                onOpenOnMap = { id -> openRecordOnMap(id) },
                                openTrashTick = openTrashTick,
                                focusSearchTick = searchFocusTick,
                                onOpenTrashConsumed = { openTrashTick = 0 },
                                onFocusSearchConsumed = { searchFocusTick = 0 },
                            )
                        }
                        composable(
                            ROUTE_MAP,
                            enterTransition = { fadeIn(tween(if (reducedMotion) 80 else 160)) },
                            exitTransition = { fadeOut(tween(if (reducedMotion) 60 else 120)) },
                            popEnterTransition = { fadeIn(tween(if (reducedMotion) 80 else 160)) },
                            popExitTransition = { fadeOut(tween(if (reducedMotion) 60 else 120)) },
                        ) {
                            val viewModel: MapViewModel = viewModel(factory = factory)
                            MapScreen(
                                viewModel = viewModel,
                                onOpenDetail = { id -> navController.navigate("detail/$id") },
                                onEditRecord = { id -> navController.navigate(editRoute(recordId = id)) },
                                focusRecordId = mapFocusRecordId,
                                focusRecordTick = mapFocusTick,
                                onFocusRecordConsumed = { mapFocusRecordId = null },
                                onCreateAt = { location, latitude, longitude ->
                                    navController.navigate(
                                        editRoute(
                                            building = location,
                                            lat = com.quabtun.louji.util.ExternalMapNavigator
                                                .formatCoordinate(latitude),
                                            lng = com.quabtun.louji.util.ExternalMapNavigator
                                                .formatCoordinate(longitude),
                                        ),
                                    )
                                },
                            )
                        }
                        composable(
                            ROUTE_ME,
                            enterTransition = { fadeIn(tween(if (reducedMotion) 80 else 160)) },
                            exitTransition = { fadeOut(tween(if (reducedMotion) 60 else 120)) },
                            popEnterTransition = { fadeIn(tween(if (reducedMotion) 80 else 160)) },
                            popExitTransition = { fadeOut(tween(if (reducedMotion) 60 else 120)) },
                        ) {
                            val viewModel: SettingsViewModel = viewModel(factory = factory)
                            SettingsScreen(
                                viewModel = viewModel,
                                updateViewModel = updateViewModel,
                                onBack = null,
                                onOpenGitHub = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL)),
                                        )
                                    }
                                },
                                onOpenTrash = {
                                    openTrashTick++
                                    switchTab(ROUTE_LEDGER)
                                },
                                onOpenRecord = { id ->
                                    navController.navigate("detail/$id")
                                },
                            )
                        }
                        composable(
                            route = ROUTE_EDIT,
                            arguments = listOf(
                                navArgument("recordId") {
                                    type = NavType.LongType
                                    defaultValue = -1L
                                },
                                navArgument("building") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                                navArgument("pasteNow") {
                                    type = NavType.IntType
                                    defaultValue = 0
                                },
                                navArgument("lat") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                                navArgument("lng") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                                navArgument("trustList") {
                                    type = NavType.StringType
                                    defaultValue = TrustList.WHITELIST.name
                                },
                            ),
                        ) { entry ->
                            val viewModel: RecordEditViewModel = viewModel(factory = factory)
                            val initialLatitude = entry.arguments?.getString("lat")
                                ?.toDoubleOrNull()
                                ?.takeIf { it in -90.0..90.0 }
                            val initialLongitude = entry.arguments?.getString("lng")
                                ?.toDoubleOrNull()
                                ?.takeIf { it in -180.0..180.0 }
                            val initialTrustList = runCatching {
                                TrustList.valueOf(
                                    entry.arguments?.getString("trustList")
                                        ?: TrustList.WHITELIST.name,
                                )
                            }.getOrDefault(TrustList.WHITELIST)
                            RecordEditScreen(
                                viewModel = viewModel,
                                mediaStore = container.mediaStore,
                                recordId = entry.arguments?.getLong("recordId")?.takeIf { it > 0 },
                                initialLocation = entry.arguments?.getString("building")
                                    ?.takeIf { it.isNotBlank() },
                                initialLatitude = initialLatitude,
                                initialLongitude = initialLongitude,
                                initialTrustList = initialTrustList,
                                autoPaste = entry.arguments?.getInt("pasteNow") == 1,
                                mediaProTools = settings.enableMediaProTools,
                                addressGeocoder = container.addressGeocoder,
                                onBack = { navController.popBackStack() },
                                onSaved = { id ->
                                    navController.navigate("detail/$id") { popUpTo(ROUTE_LEDGER) }
                                },
                                onOpenExisting = { id ->
                                    navController.navigate("detail/$id") {
                                        popUpTo(ROUTE_LEDGER)
                                    }
                                },
                                onOpenAnnotate = { attachmentId ->
                                    navController.navigate("annotate/$attachmentId")
                                },
                            )
                        }
                        composable(
                            route = ROUTE_DETAIL,
                            arguments = listOf(navArgument("recordId") { type = NavType.LongType }),
                        ) { entry ->
                            val recordId = entry.arguments?.getLong("recordId") ?: return@composable
                            val viewModel: RecordDetailViewModel = viewModel(factory = factory)
                            RecordDetailScreen(
                                viewModel = viewModel,
                                recordId = recordId,
                                onBack = { navController.popBackStack() },
                                onEdit = { id -> navController.navigate(editRoute(recordId = id)) },
                                onArchive = { archived ->
                                    viewModel.setArchived(archived)
                                    navController.popBackStack()
                                },
                                onOpenMedia = { id, index ->
                                    navController.navigate("viewer/$id?index=$index")
                                },
                                onOpenMediaScreen = { id ->
                                    navController.navigate("record-media/$id")
                                },
                                onOpenOnMap = { id -> openRecordOnMap(id) },
                                mediaProToolsEnabled = settings.enableMediaProTools,
                                showEmptyDetailFields = settings.showEmptyDetailFields,
                                batchAndArchiveEnabled = settings.enableBatchAndArchive,
                                onOpenAnnotate = { attachmentId ->
                                    navController.navigate("annotate/$attachmentId")
                                },
                            )
                        }
                        composable(
                            route = ROUTE_RECORD_MEDIA,
                            arguments = listOf(navArgument("recordId") { type = NavType.LongType }),
                        ) { entry ->
                            val recordId = entry.arguments?.getLong("recordId") ?: return@composable
                            val viewModel: RecordMediaViewModel = viewModel(factory = factory)
                            RecordMediaScreen(
                                viewModel = viewModel,
                                recordId = recordId,
                                onBack = { navController.popBackStack() },
                                onOpenDetail = { navController.navigate("detail/$recordId") },
                                onOpenMedia = { index ->
                                    navController.navigate("viewer/$recordId?index=$index")
                                },
                                onEdit = {
                                    navController.navigate(editRoute(recordId = recordId))
                                },
                            )
                        }
                        composable(
                            route = ROUTE_VIEWER,
                            arguments = listOf(
                                navArgument("recordId") { type = NavType.LongType },
                                navArgument("index") {
                                    type = NavType.IntType
                                    defaultValue = 0
                                },
                            ),
                        ) { entry ->
                            val recordId = entry.arguments?.getLong("recordId") ?: return@composable
                            val index = entry.arguments?.getInt("index") ?: 0
                            val viewModel: MediaViewerViewModel = viewModel(factory = factory)
                            MediaViewerScreen(
                                viewModel = viewModel,
                                recordId = recordId,
                                initialIndex = index,
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable(
                            route = ROUTE_ANNOTATE,
                            arguments = listOf(
                                navArgument("attachmentId") { type = NavType.LongType },
                            ),
                        ) { entry ->
                            val attachmentId = entry.arguments?.getLong("attachmentId")
                                ?: return@composable
                            val viewModel: com.quabtun.louji.ui.media.AnnotationViewModel =
                                viewModel(factory = factory)
                            ImageAnnotationScreen(
                                viewModel = viewModel,
                                attachmentId = attachmentId,
                                onClose = { navController.popBackStack() },
                            )
                        }
                    }
                }

                if (showBottomBar) {
                    // macOS 悬浮磨砂玻璃 Dock：位于 weight(1f) 画布下方，不覆压 NavHost，
                    // 保持既有页面底边距与 MapAdjustGeometry 完全不变。
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(LocalLouJiGlassColors.current.canvasBottom),
                        contentAlignment = Alignment.Center,
                    ) {
                        LouJiGlassPill(
                            modifier = Modifier
                                .widthIn(max = 420.dp)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                            shape = RoundedCornerShape(26.dp),
                            elevated = true,
                        ) {
                            data class Tab(
                                val route: String,
                                val label: String,
                                val icon: Int,
                            )

                            val tabs = listOf(
                                Tab(ROUTE_LEDGER, "主页", R.drawable.ic_stairs),
                                Tab(ROUTE_MAP, "地图", R.drawable.ic_pin),
                                Tab(ROUTE_ME, "我的", R.drawable.ic_person),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                tabs.forEach { tab ->
                                    val selectedNow = currentRoute == tab.route
                                    val iconScale by animateFloatAsState(
                                        targetValue = if (selectedNow && !reducedMotion) 1.08f else 1f,
                                        animationSpec = tween(LouJiMotion.FAST_MS),
                                        label = "tabIconScale",
                                    )
                                    val itemSource = remember { MutableInteractionSource() }
                                    val activeFill by animateColorAsState(
                                        targetValue = if (selectedNow) {
                                            LocalLouJiGlassColors.current.dockActiveFill
                                        } else {
                                            Color.Transparent
                                        },
                                        animationSpec = tween(LouJiMotion.FAST_MS),
                                        label = "dockActiveFill",
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(activeFill)
                                            .then(
                                                if (selectedNow) {
                                                    Modifier.border(
                                                        1.dp,
                                                        LocalLouJiGlassColors.current.dockActiveBorder,
                                                        RoundedCornerShape(20.dp),
                                                    )
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .pressScale(pressedScale = 0.96f, interactionSource = itemSource)
                                            .testTag("tab_${tab.route}")
                                            .clickable(
                                                interactionSource = itemSource,
                                                indication = null,
                                            ) { switchTab(tab.route) }
                                            .padding(vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            painter = painterResource(tab.icon),
                                            contentDescription = tab.label,
                                            tint = if (selectedNow) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier
                                                .size(22.dp)
                                                .graphicsLayer {
                                                    scaleX = iconScale
                                                    scaleY = iconScale
                                                },
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selectedNow) {
                                                FontWeight.SemiBold
                                            } else {
                                                FontWeight.Medium
                                            },
                                            color = if (selectedNow) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            )

            if (shareBusy) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 6.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text("正在识别并保存…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        LaunchedEffect(settingsReady) {
            if (settingsReady && BackupReminder.shouldRemind(
                    lastBackupAt = settings.lastBackupAt,
                    now = System.currentTimeMillis(),
                    enabled = settings.backupReminderEnabled,
                )
            ) {
                showBackupReminder = true
            }
        }
        if (showBackupReminder) {
            AlertDialog(
                onDismissRequest = { showBackupReminder = false },
                title = { Text("备份提醒") },
                text = { Text("距离上次备份已超过一周，建议导出一次备份，以防数据丢失。") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showBackupReminder = false
                            switchTab(ROUTE_ME)
                        },
                    ) { Text("去备份") }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showBackupReminder = false
                            scope.launch {
                                container.settings.setLastBackupAt(System.currentTimeMillis())
                            }
                        },
                    ) { Text("稍后") }
                },
            )
        }

        // Sheet visibility is driven by its own flag so "后台下载" can minimize without the
        // next onProgress tick popping the sheet back open.
        if (updateSheetVisible) {
            when (val state = updateState) {
                is UpdateUiState.Available,
                is UpdateUiState.Downloading,
                is UpdateUiState.Ready,
                is UpdateUiState.NeedsPermission,
                is UpdateUiState.Paused,
                -> UpdateSheet(
                    state = state,
                    onDismiss = updateViewModel::minimize,
                    onDownload = { updateViewModel.download() },
                    onInstall = updateViewModel::install,
                    onOpenInstallSettings = updateViewModel::openInstallPermissionSettings,
                    onPauseDownload = updateViewModel::pauseDownload,
                    onResumeDownload = { updateViewModel.download() },
                    onRestartDownload = { updateViewModel.download(forceRestart = true) },
                )
                else -> Unit
            }
        }
    }
}

private fun editRoute(
    recordId: Long? = null,
    building: String? = null,
    pasteNow: Boolean = false,
    lat: String = "",
    lng: String = "",
    trustList: TrustList = TrustList.WHITELIST,
): String = "edit?recordId=${recordId ?: -1}" +
    "&building=${Uri.encode(building.orEmpty())}&pasteNow=${if (pasteNow) 1 else 0}" +
    "&lat=${Uri.encode(lat)}&lng=${Uri.encode(lng)}" +
    "&trustList=${trustList.name}"

/** Everything the share pipeline learned once, reused by the edit form on failure. */
private data class PreparedShare(
    val parsed: ParsedOrder,
    val rawText: String,
    val ocr: com.quabtun.louji.data.OcrResult?,
    val media: com.quabtun.louji.model.MediaDraft?,
    val aiExtracted: AiExtractedRecord? = null,
    /** OCR 布局分析得到的公开地标，透传给地址解析做同城纠偏参考。 */
    val referenceLandmarks: List<String> = emptyList(),
)
