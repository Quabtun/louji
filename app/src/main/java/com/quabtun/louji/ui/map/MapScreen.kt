@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.quabtun.louji.ui.map

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.MyLocationStyle
import com.quabtun.louji.BuildConfig
import com.quabtun.louji.R
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.TriState
import com.quabtun.louji.ui.components.HighlightedFloorRoomRow
import com.quabtun.louji.ui.components.HighlightedLocationBadge
import com.quabtun.louji.ui.components.LouJiFilterChip
import com.quabtun.louji.ui.components.PillTone
import com.quabtun.louji.ui.components.SectionHeader
import com.quabtun.louji.ui.components.SemanticPill
import com.quabtun.louji.ui.components.StatusStamp
import com.quabtun.louji.ui.components.TrustListBadge
import com.quabtun.louji.ui.theme.LocalLouJiGlassColors
import com.quabtun.louji.ui.theme.LouJiGlassCard
import com.quabtun.louji.ui.theme.LouJiGlassHairline
import com.quabtun.louji.ui.theme.LouJiGlassPill
import com.quabtun.louji.ui.theme.LocalLouJiStatusColors
import com.quabtun.louji.ui.theme.TabularNumbers
import com.quabtun.louji.util.ExternalMapNavigator
import com.quabtun.louji.util.LocationHelper
import com.quabtun.louji.util.formatFriendlyTime
import com.quabtun.louji.util.placeDisplay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MapScreen(
    viewModel: MapViewModel,
    onOpenDetail: (Long) -> Unit,
    onCreateAt: (String, Double, Double) -> Unit,
    focusRecordId: Long? = null,
    focusRecordTick: Int = 0,
    onFocusRecordConsumed: () -> Unit = {},
    onEditRecord: (Long) -> Unit = {},
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val statusColors = LocalLouJiStatusColors.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val canUseMap = remember {
        BuildConfig.HAS_AMAP_KEY && AmapRuntime.canLoadNativeLibrary()
    }
    var hasPermission by remember { mutableStateOf(LocationHelper.hasPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        hasPermission = grants.values.any { it }
        if (hasPermission) viewModel.locateMe(context)
    }

    LaunchedEffect(ui.message) {
        val message = ui.message
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    // 记录表/详情页跳入地图：聚焦该记录（无坐标则自动解析或进入点选绑定），随后清空请求。
    LaunchedEffect(focusRecordId, focusRecordTick) {
        if (focusRecordId != null) {
            viewModel.focusRecordFromLedger(focusRecordId)
            onFocusRecordConsumed()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .semantics { testTagsAsResourceId = true }
            .testTag("map_screen"),
    ) {
        when {
            !BuildConfig.HAS_AMAP_KEY -> MapFallbackScreen(
                markers = ui.allMarkers,
                title = "未配置高德地图 Key",
                body = "地图与定位需要高德开放平台 Key；当前版本仍可查看已定位记录并唤起外部导航。",
                steps = listOf(
                    "在 local.properties 添加 AMAP_API_KEY=你的Key（该文件已被 .gitignore 忽略）",
                    "在高德开放平台绑定包名 com.quabtun.louji 与签名 SHA1",
                    "重新构建安装后即可加载地图",
                ),
                emptyText = "还没有带坐标的记录。配置 Key 后，新建记录时点定位即可自动打点。",
                context = context,
                snackbar = snackbar,
                onOpenDetail = onOpenDetail,
                tag = "map_no_key",
            )

            !canUseMap -> MapFallbackScreen(
                markers = ui.allMarkers,
                title = "当前设备架构暂不支持地图",
                body = "高德地图 SDK 仅包含 arm64-v8a / armeabi-v7a 原生库，本机无法加载地图引擎。" +
                    "仍可查看已定位记录并唤起外部导航。",
                steps = null,
                emptyText = "还没有带坐标的记录。",
                context = context,
                snackbar = snackbar,
                onOpenDetail = onOpenDetail,
                tag = "map_abi_unsupported",
            )

            else -> MapCanvas(
                viewModel = viewModel,
                ui = ui,
                isDark = isDark,
                hasPermission = hasPermission,
                statusColors = statusColors,
                snackbar = snackbar,
                context = context,
                onOpenDetail = onOpenDetail,
                onEditRecord = onEditRecord,
                onCreateAt = onCreateAt,
                onRequestPermission = {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                },
            )
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .padding(bottom = 108.dp),
        )
    }
}

private object AmapRuntime {
    /**
     * Build.SUPPORTED_ABIS lies on emulators with ARM translation (x86_64 + arm64-v8a), while the
     * installer only extracts the primary ABI; the only reliable check is loading the real lib.
     */
    fun canLoadNativeLibrary(): Boolean = runCatching {
        System.loadLibrary(BuildConfig.AMAP_NATIVE_LIB)
        true
    }.getOrDefault(false)
}

@Composable
private fun BoxScope.MapCanvas(
    viewModel: MapViewModel,
    ui: MapUiState,
    isDark: Boolean,
    hasPermission: Boolean,
    statusColors: com.quabtun.louji.ui.theme.LouJiStatusColors,
    snackbar: SnackbarHostState,
    context: android.content.Context,
    onOpenDetail: (Long) -> Unit,
    onCreateAt: (String, Double, Double) -> Unit,
    onRequestPermission: () -> Unit,
    onEditRecord: (Long) -> Unit = {},
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var layer by rememberSaveable {
        mutableStateOf(if (isDark) MapBaseLayer.NIGHT else MapBaseLayer.STANDARD)
    }
    var searchPanelOpen by rememberSaveable { mutableStateOf(false) }
    var showUnlocatedPanel by rememberSaveable { mutableStateOf(false) }
    var showPinListSheet by rememberSaveable { mutableStateOf(false) }
    val clusterColor = MaterialTheme.colorScheme.primary
    val mapResult = remember {
        runCatching {
            // Compliance gate again right before construction: never create a MapView without it.
            com.amap.api.maps.MapsInitializer.updatePrivacyShow(context, true, true)
            com.amap.api.maps.MapsInitializer.updatePrivacyAgree(context, true)
            MapView(context)
        }
    }
    val mapView = mapResult.getOrNull()
    // MapView.getMap() is only valid after onCreate(); state lets every effect wait for it.
    var mapReady by remember(mapView) { mutableStateOf(false) }
    var mapLoaded by remember(mapView) { mutableStateOf(false) }
    // Live tilt/bearing mirrored from the camera so toolbar controls stay in sync with gestures.
    var mapBearing by remember { mutableStateOf(0f) }
    var mapCenter by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var syncingPerspective by remember { mutableStateOf(false) }
    // 真实手势拖动判定：只有位移超过系统 touchSlop 才算用户拖动（用于解锁位置名称）。
    var userDraggingAdjustMap by remember { mutableStateOf(false) }
    var dragDownX by remember { mutableStateOf(0f) }
    var dragDownY by remember { mutableStateOf(0f) }
    val touchSlop = remember(context) {
        android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    }
    val deviceAzimuth = rememberDeviceAzimuth(context, lifecycleOwner)
    val isAdjusting = ui.adjustingLocation != null
    // 拖动模式锚点：规格口径 = (topBarHeightPx + (canvasHeightPx - adjustCardHeightPx)) / 2。
    // topBarHeightPx 取顶部胶囊在画布内的底边，adjustCardHeightPx 取卡片实测高度；
    // 卡片下方还有外层 padding，需再减去该留白的一半才能与实际渲染重合（见 MapAdjustGeometry）。
    var canvasWidthPx by remember { mutableIntStateOf(0) }
    var canvasHeightPx by remember { mutableIntStateOf(0) }
    var canvasTopPx by remember { mutableIntStateOf(0) }
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    // 顶部浮动控制区（搜索/筛选/提示条）在画布内的底边像素；右侧 Dock 依此下移避让，数学上杜绝遮挡。
    var topControlsBottomPx by remember { mutableIntStateOf(0) }
    var adjustCardTopPx by remember { mutableIntStateOf(0) }
    var adjustCardHeightPx by remember { mutableIntStateOf(0) }
    val cardBottomGapPx = MapAdjustGeometry.cardBottomGapPx(
        canvasTopPx = canvasTopPx,
        canvasHeightPx = canvasHeightPx,
        adjustCardTopPx = adjustCardTopPx,
        adjustCardHeightPx = adjustCardHeightPx,
    )
    val visibleCenterY = if (!isAdjusting) {
        canvasTopPx + canvasHeightPx / 2
    } else {
        MapAdjustGeometry.visibleCenterY(
            canvasTopPx = canvasTopPx,
            canvasHeightPx = canvasHeightPx,
            topBarHeightPx = topBarHeightPx,
            adjustCardHeightPx = adjustCardHeightPx,
            cardBottomGapPx = cardBottomGapPx,
        )
    }
    if (mapView == null) {
        MapFallbackScreen(
            markers = ui.allMarkers,
            title = "地图初始化失败",
            body = "当前设备无法创建地图视图，请检查高德 Key 与网络后重试。仍可查看已定位记录并唤起外部导航。",
            steps = null,
            emptyText = "还没有带坐标的记录。",
            context = context,
            snackbar = snackbar,
            onOpenDetail = onOpenDetail,
            tag = "map_init_failed",
        )
        return
    }

    // Full MapView lifecycle bridge; the tab can be entered while the activity is already RESUMED.
    DisposableEffect(lifecycleOwner, mapView) {
        var created = false
        fun ensureCreated() {
            if (!created) {
                created = true
                val ok = runCatching { mapView.onCreate(null) }.isSuccess
                if (ok) mapReady = true
            }
        }
        ensureCreated()
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            runCatching { mapView.onResume() }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> ensureCreated()
                Lifecycle.Event.ON_RESUME -> runCatching { mapView.onResume() }
                Lifecycle.Event.ON_PAUSE -> runCatching { mapView.onPause() }
                Lifecycle.Event.ON_DESTROY -> runCatching { mapView.onDestroy() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching {
                mapView.map?.apply {
                    clear()
                    setOnMarkerClickListener(null)
                    setOnMapClickListener(null)
                    setOnMapLongClickListener(null)
                    setOnMapLoadedListener(null)
                    setOnPOIClickListener(null)
                    setOnCameraChangeListener(null)
                    setOnMyLocationChangeListener(null)
                    setOnMapTouchListener(null)
                    isMyLocationEnabled = false
                }
            }
            runCatching { mapView.onPause() }
            runCatching { mapView.onDestroy() }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = Modifier
            .fillMaxSize()
            .testTag("map_canvas")
            .onSizeChanged { size ->
                canvasWidthPx = size.width
                canvasHeightPx = size.height
            }
            .onGloballyPositioned { canvasTopPx = it.boundsInRoot().top.toInt() },
    )

    // 拖动调整模式下的选点大头针：针尖按锚点绝对像素定位，与 setPointToCenter 使用同一份几何。
    ui.adjustingLocation?.let { adjust ->
        AdjustCenterPin(
            isDragging = adjust.isDragging,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset {
                    androidx.compose.ui.unit.IntOffset(
                        0,
                        if (isAdjusting) {
                            // 画布 64dp、针尖在画布正中 → 左上角 = 锚点 - 32dp。
                            MapAdjustGeometry.pinOffsetY(
                                visibleCenterY = visibleCenterY,
                                canvasTopPx = canvasTopPx,
                            ) - (32 * density).toInt()
                        } else {
                            -canvasHeightPx
                        },
                    )
                },
            color = statusColors.info,
        )
    }

    // 把高德相机中心精确锚定到同一像素坐标；退出调整模式恢复屏幕正中心。
    LaunchedEffect(mapView, mapReady, isAdjusting, visibleCenterY, canvasWidthPx, canvasHeightPx) {
        if (!mapReady || canvasWidthPx <= 0 || canvasHeightPx <= 0) return@LaunchedEffect
        val aMap = runCatching { mapView.map }.getOrNull() ?: return@LaunchedEffect
        runCatching {
            aMap.setPointToCenter(
                canvasWidthPx / 2,
                if (isAdjusting) {
                    MapAdjustGeometry.pinOffsetY(
                        visibleCenterY = visibleCenterY,
                        canvasTopPx = canvasTopPx,
                    )
                } else {
                    canvasHeightPx / 2
                },
            )
        }
    }

    LaunchedEffect(mapView, mapReady) {
        if (!mapReady) return@LaunchedEffect
        val aMap = runCatching { mapView.map }.getOrNull() ?: return@LaunchedEffect
        runCatching {
            aMap.uiSettings.setZoomControlsEnabled(false)
            aMap.uiSettings.setMyLocationButtonEnabled(false)
            aMap.uiSettings.setScaleControlsEnabled(true)
            // 内置指南针会被顶部搜索栏遮挡，改由右侧工具栏的自绘指南针按钮接管。
            aMap.uiSettings.setCompassEnabled(false)
            aMap.showBuildings(true)
        }
        aMap.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
            override fun onCameraChange(position: CameraPosition) {
                mapBearing = position.bearing
                mapCenter = position.target.latitude to position.target.longitude
                if (viewModel.ui.value.adjustingLocation != null) {
                    viewModel.onAdjustCameraMoving(
                        position.target.latitude,
                        position.target.longitude,
                        fromUserDrag = userDraggingAdjustMap,
                    )
                }
                if (syncingPerspective) return
                val current = viewModel.ui.value.perspective
                val tilt = position.tilt
                val next = when {
                    tilt >= 30f && current == MapPerspective.VIEW_2D -> MapPerspective.VIEW_3D
                    tilt <= 5f && current == MapPerspective.VIEW_3D -> MapPerspective.VIEW_2D
                    else -> null
                }
                if (next != null) viewModel.setPerspective(next)
            }

            override fun onCameraChangeFinish(position: CameraPosition) {
                if (viewModel.ui.value.adjustingLocation != null) {
                    viewModel.onAdjustCameraSettled(
                        context,
                        position.target.latitude,
                        position.target.longitude,
                    )
                }
                // 一次相机动作结束，复位「真实拖动」标记，避免后续程序化移动被误判为用户拖动。
                userDraggingAdjustMap = false
            }
        })
        aMap.setOnMarkerClickListener { marker ->
            searchPanelOpen = false
            focusManager.clearFocus()
            val clusterId = marker.getObject() as? String
            // 调整模式下点标点：仅平滑移动镜头，不篡改 selectedPin（保持中心大头针微调语义）。
            if (viewModel.ui.value.adjustingLocation != null) {
                runCatching {
                    aMap.animateCamera(
                        CameraUpdateFactory.newLatLng(marker.position),
                        240L,
                        null,
                    )
                }
                return@setOnMarkerClickListener true
            }
            // 绑定模式下点标点：直接将该未定位记录绑定到该标点坐标。
            val binding = viewModel.ui.value.bindingRecord
            if (binding != null) {
                viewModel.bindRecordToCoordinates(
                    binding.recordId,
                    marker.position.latitude,
                    marker.position.longitude,
                )
                return@setOnMarkerClickListener true
            }
            if (clusterId != null) {
                val cluster = viewModel.ui.value.clusters.firstOrNull { it.id == clusterId }
                viewModel.onClusterClick(clusterId)
                if (cluster != null) {
                    runCatching {
                        aMap.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(
                                LatLng(cluster.latitude, cluster.longitude),
                                if (cluster.count > 1) 16f else 17f,
                            ),
                            280L,
                            object : AMap.CancelableCallback {
                                override fun onFinish() {
                                    // Nudge the pin up so the bottom card never covers it.
                                    runCatching {
                                        aMap.animateCamera(
                                            CameraUpdateFactory.scrollBy(0f, 96f * density),
                                        )
                                    }
                                }

                                override fun onCancel() = Unit
                            },
                        )
                    }
                }
            }
            true
        }
        aMap.setOnMapClickListener { latLng ->
            searchPanelOpen = false
            focusManager.clearFocus()
            keyboard?.hide()
            // 屏幕像素容错吸附：点击落在标点/聚合点 28dp 内视为点该标点，绝不误清空选中。
            val hitCluster = ui.clusters.minByOrNull { cluster ->
                val screen = runCatching {
                    aMap.projection.toScreenLocation(
                        LatLng(cluster.latitude, cluster.longitude),
                    )
                }.getOrNull()
                if (screen == null) Double.MAX_VALUE else {
                    val px = screen.x - aMap.projection.toScreenLocation(latLng).x
                    val py = screen.y - aMap.projection.toScreenLocation(latLng).y
                    sqrt((px * px + py * py).toDouble())
                }
            }
            val hitDistance = hitCluster?.let { cluster ->
                val screen = runCatching {
                    aMap.projection.toScreenLocation(
                        LatLng(cluster.latitude, cluster.longitude),
                    )
                }.getOrNull()
                if (screen == null) Double.MAX_VALUE else {
                    val px = screen.x - aMap.projection.toScreenLocation(latLng).x
                    val py = screen.y - aMap.projection.toScreenLocation(latLng).y
                    sqrt((px * px + py * py).toDouble())
                }
            }
            if (hitCluster != null && hitDistance != null &&
                hitDistance <= 28f * density
            ) {
                viewModel.onClusterClick(hitCluster.id)
                return@setOnMapClickListener
            }
            viewModel.clearSelection()
            viewModel.clearPickedPoint()
        }
        aMap.setOnMapLongClickListener { latLng ->
            searchPanelOpen = false
            focusManager.clearFocus()
            keyboard?.hide()
            viewModel.onMapLongClick(context, latLng.latitude, latLng.longitude)
        }
        aMap.setOnPOIClickListener { poi ->
            searchPanelOpen = false
            focusManager.clearFocus()
            keyboard?.hide()
            val point = poi.coordinate
            val name = poi.name?.trim().orEmpty()
            if (point != null && name.isNotEmpty()) {
                viewModel.onPoiClick(name, point.latitude, point.longitude)
            }
        }
        aMap.setOnMapTouchListener { event ->
            // 只有真实手势拖动才解锁位置名称；程序化 animateCamera/缩放/寻址不会走这里。
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dragDownX = event.x
                    dragDownY = event.y
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!userDraggingAdjustMap) {
                        val dx = event.x - dragDownX
                        val dy = event.y - dragDownY
                        if (dx * dx + dy * dy > touchSlop * touchSlop) {
                            userDraggingAdjustMap = true
                            if (viewModel.ui.value.adjustingLocation != null) {
                                viewModel.unlockAdjustLocationByUserDrag()
                            }
                        }
                    }
                }
            }
        }
        aMap.setOnMapLoadedListener { mapLoaded = true }
        // Never block pin framing forever if the tile engine stays offline.
        delay(3_000)
        if (!mapLoaded) mapLoaded = true
    }

    LaunchedEffect(mapView, mapReady, layer) {
        if (!mapReady) return@LaunchedEffect
        val aMap = runCatching { mapView.map }.getOrNull() ?: return@LaunchedEffect
        runCatching {
            aMap.mapType = when (layer) {
                MapBaseLayer.SATELLITE -> AMap.MAP_TYPE_SATELLITE
                MapBaseLayer.NIGHT -> AMap.MAP_TYPE_NIGHT
                MapBaseLayer.STANDARD -> AMap.MAP_TYPE_NORMAL
            }
        }
    }

    LaunchedEffect(mapView, mapReady, ui.trafficEnabled) {
        if (!mapReady) return@LaunchedEffect
        val aMap = runCatching { mapView.map }.getOrNull() ?: return@LaunchedEffect
        runCatching { aMap.isTrafficEnabled = ui.trafficEnabled }
    }

    // 2D/3D 视角：按钮或手势改状态后，用 changeTilt 平滑过渡俯仰角（0° ↔ 45°）。
    LaunchedEffect(mapView, mapReady, ui.perspective) {
        if (!mapReady) return@LaunchedEffect
        val aMap = runCatching { mapView.map }.getOrNull() ?: return@LaunchedEffect
        val targetTilt = ui.perspective.tilt
        val currentTilt = runCatching { aMap.cameraPosition.tilt }.getOrDefault(targetTilt)
        if (abs(currentTilt - targetTilt) < 1f) return@LaunchedEffect
        syncingPerspective = true
        runCatching {
            aMap.animateCamera(
                CameraUpdateFactory.changeTilt(targetTilt),
                420L,
                object : AMap.CancelableCallback {
                    override fun onFinish() { syncingPerspective = false }
                    override fun onCancel() { syncingPerspective = false }
                },
            )
        }.onFailure { syncingPerspective = false }
    }

    LaunchedEffect(mapView, mapReady, hasPermission) {
        if (!mapReady) return@LaunchedEffect
        val aMap = runCatching { mapView.map }.getOrNull() ?: return@LaunchedEffect
        if (!hasPermission) {
            runCatching { aMap.isMyLocationEnabled = false }
            return@LaunchedEffect
        }
        runCatching {
            val style = MyLocationStyle()
                .myLocationType(MyLocationStyle.LOCATION_TYPE_LOCATION_ROTATE_NO_CENTER)
                .showMyLocation(true)
                .myLocationIcon(MapPinIcons.myLocationDescriptor(statusColors.info, density))
                .anchor(0.5f, 0.5f)
                // 蓝点每 2s 刷新一次，与定位采集节奏一致，避免高频闪烁。
                .interval(2_000L)
                .strokeColor(statusColors.info.copy(alpha = 0.45f).toArgb())
                .radiusFillColor(statusColors.info.copy(alpha = 0.12f).toArgb())
            aMap.myLocationStyle = style
            aMap.isMyLocationEnabled = true
            // 蓝点位置直接回流 ViewModel：距离文案 / 绑定当前位置与业务定位使用同一坐标源。
            aMap.setOnMyLocationChangeListener { location ->
                if (location != null) {
                    viewModel.onNativeMyLocationChanged(location.latitude, location.longitude)
                }
            }
        }
    }

    // Distances need a fix, but entering the tab should not steal the camera or show errors.
    LaunchedEffect(hasPermission) {
        if (hasPermission && ui.myLocation == null && !ui.locating) {
            viewModel.locateMe(context, moveCamera = false, silent = true)
        }
    }

    // Marker diffing: update in place so filtering never flashes the whole layer.
    val markerById = remember { mutableMapOf<String, Marker>() }
    val markerSignature = remember { mutableMapOf<String, String>() }
    LaunchedEffect(mapView, mapReady, ui.clusters, ui.selectedPin?.recordId, clusterColor) {
        if (!mapReady) return@LaunchedEffect
        val aMap = runCatching { mapView.map }.getOrNull() ?: return@LaunchedEffect
        val selectedId = ui.selectedPin?.recordId

        fun toneOf(pin: MapRecordPin): Color =
            if (pin.noStairs == TriState.YES) statusColors.noStair else statusColors.stair

        fun ringOf(cluster: MapPinCluster): Color? =
            if (cluster.hasBlacklist) statusColors.danger else null

        fun iconOf(cluster: MapPinCluster, selected: Boolean): BitmapDescriptor =
            if (cluster.count > 1) {
                MapPinIcons.clusterDescriptor(
                    count = cluster.count,
                    color = clusterColor,
                    ringColor = ringOf(cluster),
                    density = density,
                )
            } else {
                MapPinIcons.descriptor(
                    color = toneOf(cluster.pins.first()),
                    selected = selected,
                    ringColor = ringOf(cluster),
                    density = density,
                )
            }

        val alive = ui.clusters.map { it.id }.toSet()
        markerById.keys.filter { it !in alive }.forEach { id ->
            runCatching { markerById[id]?.remove() }
            markerById.remove(id)
            markerSignature.remove(id)
        }
        ui.clusters.forEach { cluster ->
            val selected = selectedId != null &&
                cluster.pins.any { it.recordId == selectedId }
            val ring = ringOf(cluster)?.toArgb() ?: -1
            val signature = if (cluster.count > 1) {
                "cluster-${cluster.count}-${clusterColor.toArgb()}-$ring"
            } else {
                "pin-${toneOf(cluster.pins.first()).toArgb()}-$selected-$ring"
            }
            val existing = markerById[cluster.id]
            if (existing == null) {
                runCatching {
                    val marker = aMap.addMarker(
                        MarkerOptions()
                            .position(LatLng(cluster.latitude, cluster.longitude))
                            .icon(iconOf(cluster, selected))
                            .anchor(0.5f, 0.5f)
                            .zIndex(if (selected) 10f else 1f),
                    )
                    marker?.setObject(cluster.id)
                    if (marker != null) {
                        markerById[cluster.id] = marker
                        markerSignature[cluster.id] = signature
                    }
                }
            } else {
                runCatching {
                    // A new record joining a cluster moves its centroid, so keep the marker glued.
                    existing.position = LatLng(cluster.latitude, cluster.longitude)
                    if (markerSignature[cluster.id] != signature) {
                        existing.setIcon(iconOf(cluster, selected))
                        existing.setZIndex(if (selected) 10f else 1f)
                        markerSignature[cluster.id] = signature
                    }
                }
            }
        }
    }

    // Frame existing pins once the map surface really is ready, instead of AMap's country view.
    var initialFitDone by remember { mutableStateOf(false) }
    LaunchedEffect(mapLoaded, ui.filteredMarkers) {
        if (!mapLoaded || initialFitDone || ui.filteredMarkers.isEmpty()) {
            return@LaunchedEffect
        }
        val aMap = runCatching { mapView.map }.getOrNull() ?: return@LaunchedEffect
        initialFitDone = true
        runCatching {
            val points = ui.filteredMarkers
            if (points.size == 1) {
                aMap.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(points.first().latitude, points.first().longitude),
                        16f,
                    ),
                )
            } else {
                val builder = LatLngBounds.Builder()
                points.forEach { builder.include(LatLng(it.latitude, it.longitude)) }
                aMap.animateCamera(
                    CameraUpdateFactory.newLatLngBounds(builder.build(), (72 * density).toInt()),
                )
            }
        }
    }

    LaunchedEffect(mapView, mapReady) {
        if (!mapReady) return@LaunchedEffect
        viewModel.cameraMoveEvent.collect { target ->
            runCatching {
                mapView.map?.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(target.latitude, target.longitude),
                        target.zoom,
                    ),
                )
            }
        }
    }

    fun focusPin(pin: MapRecordPin, keepCluster: Boolean = false) {
        if (keepCluster) {
            viewModel.selectPinFromCluster(pin.recordId)
        } else {
            viewModel.selectPin(pin.recordId)
        }
        runCatching {
            mapView.map?.animateCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(pin.latitude, pin.longitude), 17f),
            )
        }
    }

    fun moveToOverview() {
        val points = ui.filteredMarkers
        if (points.isEmpty()) {
            scope.launch { snackbar.showSnackbar("没有可总览的点位") }
            return
        }
        val aMap = runCatching { mapView.map }.getOrNull() ?: return
        runCatching {
            if (points.size == 1) {
                aMap.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(points.first().latitude, points.first().longitude),
                        16f,
                    ),
                )
            } else {
                val builder = LatLngBounds.Builder()
                points.forEach { builder.include(LatLng(it.latitude, it.longitude)) }
                aMap.animateCamera(
                    CameraUpdateFactory.newLatLngBounds(builder.build(), (72 * density).toInt()),
                )
            }
        }.onFailure {
            scope.launch { snackbar.showSnackbar("无法缩放到全部点位") }
        }
    }

    // ---- Top floating controls（拖动调整模式下隐藏全部搜索/筛选/提示遮挡层） ----
    AnimatedVisibility(visible = !isAdjusting) {
    Column(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .onGloballyPositioned {
                // 仅在搜索下拉收起时记录底边，确保 map_search_panel 高度绝不计入 topControlsBottomPx。
                if (!searchPanelOpen) {
                    topControlsBottomPx = (it.boundsInRoot().bottom - canvasTopPx).toInt()
                }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LouJiGlassPill(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                elevated = true,
            ) {
                OutlinedTextField(
                    value = ui.searchQuery,
                    onValueChange = { value ->
                        viewModel.setSearchQuery(value)
                        viewModel.searchPlaces(context, value)
                        searchPanelOpen = value.isNotBlank()
                    },
                    placeholder = {
                        Text(
                            text = "搜位置、房号或备注",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (ui.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    viewModel.setSearchQuery("")
                                    searchPanelOpen = false
                                },
                            ) {
                                Icon(Icons.Filled.Clear, contentDescription = "清除搜索")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        // 点键盘搜索：优先聚焦已有点位，其次未定位记录，其次地图地点。
                        val pinned = ui.searchMatchedPins.firstOrNull()
                        val unlocated = ui.searchMatchedUnlocated.firstOrNull()
                        val place = ui.placeSuggestions.firstOrNull()
                        when {
                            pinned != null -> {
                                searchPanelOpen = false
                                focusManager.clearFocus()
                                keyboard?.hide()
                                viewModel.focusSearchPin(pinned)
                            }
                            unlocated != null -> {
                                searchPanelOpen = false
                                focusManager.clearFocus()
                                keyboard?.hide()
                                viewModel.startAdjustingUnlocated(context, unlocated, mapCenter)
                            }
                            place != null -> {
                                searchPanelOpen = false
                                focusManager.clearFocus()
                                keyboard?.hide()
                                viewModel.selectPlaceSuggestion(place)
                            }
                            else -> {
                                scope.launch {
                                    snackbar.showSnackbar("未找到「${ui.searchQuery}」对应点位")
                                }
                            }
                        }
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("map_search")
                        .onFocusChanged { state ->
                            if (state.isFocused && ui.searchQuery.isNotBlank()) {
                                searchPanelOpen = true
                            }
                        },
                )
            }
            LouJiGlassPill(
                shape = RoundedCornerShape(16.dp),
                elevated = true,
                onClick = { showPinListSheet = true },
            ) {
                Text(
                    text = "${ui.filteredMarkers.size} 个点位",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        val localMatches = if (ui.searchQuery.isBlank()) {
            emptyList()
        } else {
            ui.searchMatchedPins.take(8)
        }
        val unlocatedMatches = if (ui.searchQuery.isBlank()) {
            emptyList()
        } else {
            ui.searchMatchedUnlocated.take(4)
        }
        val showEmptyState = ui.searchQuery.isNotBlank() &&
            !ui.searchingPlaces &&
            localMatches.isEmpty() &&
            unlocatedMatches.isEmpty() &&
            ui.placeSuggestions.isEmpty()
        AnimatedVisibility(
            visible = searchPanelOpen &&
                ui.searchQuery.isNotBlank() &&
                (ui.searchingPlaces ||
                    localMatches.isNotEmpty() ||
                    unlocatedMatches.isNotEmpty() ||
                    ui.placeSuggestions.isNotEmpty() ||
                    showEmptyState),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            LouJiGlassCard(
                modifier = Modifier.fillMaxWidth().testTag("map_search_panel"),
                shape = RoundedCornerShape(18.dp),
                elevated = true,
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                ) {
                    if (ui.searchingPlaces) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "正在搜索地点…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (localMatches.isNotEmpty()) {
                        Text(
                            text = "已有点位",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        localMatches.forEach { pin ->
                            MapSearchRow(
                                icon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_pin),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                title = pin.location.ifBlank { "未命名位置" },
                                subtitle = listOf(
                                    placeDisplay(pin.floor, pin.roomNo).ifBlank { null },
                                    pin.phoneTail.takeIf { it.isNotBlank() }?.let { "尾号$it" },
                                ).filterNotNull().joinToString(" · "),
                                tag = "map_search_local_${pin.recordId}",
                                onClick = {
                                    searchPanelOpen = false
                                    focusManager.clearFocus()
                                    keyboard?.hide()
                                    viewModel.focusSearchPin(pin)
                                },
                            )
                        }
                    }
                    if (unlocatedMatches.isNotEmpty()) {
                        Text(
                            text = "未定位记录",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        unlocatedMatches.forEach { record ->
                            MapSearchRow(
                                icon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_pin),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                title = record.location.ifBlank { "未命名位置" },
                                subtitle = "去地图定位",
                                tag = "map_search_unlocated_${record.recordId}",
                                onClick = {
                                    searchPanelOpen = false
                                    focusManager.clearFocus()
                                    keyboard?.hide()
                                    viewModel.startAdjustingUnlocated(context, record, mapCenter)
                                },
                            )
                        }
                    }
                    if (ui.placeSuggestions.isNotEmpty()) {
                        Text(
                            text = "地图地点",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ui.placeSuggestions.forEachIndexed { index, suggestion ->
                            MapSearchRow(
                                icon = {
                                    Icon(
                                        imageVector = Icons.Filled.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                title = suggestion.name,
                                subtitle = suggestion.address.ifBlank { "地图地点" },
                                tag = "map_search_place_$index",
                                onClick = {
                                    searchPanelOpen = false
                                    focusManager.clearFocus()
                                    keyboard?.hide()
                                    viewModel.selectPlaceSuggestion(suggestion)
                                },
                            )
                        }
                    }
                    if (showEmptyState) {
                        Text(
                            text = "未找到匹配的已有点位或地点",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        LouJiGlassPill(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            elevated = true,
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MapPinFilter.entries.forEach { filter ->
                    LouJiFilterChip(
                        selected = ui.filter == filter,
                        onClick = { viewModel.setFilter(filter) },
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("map_filter_${filter.name}"),
                    )
                }
                listOf(MapTrustFilter.WHITELIST, MapTrustFilter.BLACKLIST).forEach { trust ->
                    LouJiFilterChip(
                        selected = ui.trustFilter == trust,
                        onClick = {
                            viewModel.setTrustFilter(
                                if (ui.trustFilter == trust) MapTrustFilter.ALL else trust,
                            )
                        },
                        label = { Text(trust.label) },
                        modifier = Modifier.testTag("map_trust_${trust.name}"),
                    )
                }
            }
        }
        AnimatedVisibility(visible = !hasPermission) {
            LouJiGlassPill(
                modifier = Modifier.fillMaxWidth().testTag("map_permission_hint"),
                shape = RoundedCornerShape(14.dp),
                elevated = false,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_locate),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = statusColors.info,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "开启定位后可查看当前位置",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(
                        onClick = onRequestPermission,
                        modifier = Modifier.heightIn(min = 32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("开启") }
                }
            }
        }
        AnimatedVisibility(visible = !ui.currentPlaceName.isNullOrBlank()) {
            LouJiGlassPill(
                modifier = Modifier.fillMaxWidth().testTag("map_current_place"),
                shape = RoundedCornerShape(14.dp),
                elevated = false,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_locate),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = statusColors.info,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "当前位置：${ui.currentPlaceName.orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // 绑定引导：提示在地图上点击/长按为记录设位置。
        ui.bindingRecord?.let { binding ->
            LouJiGlassPill(
                modifier = Modifier.fillMaxWidth().testTag("map_binding_banner"),
                shape = RoundedCornerShape(14.dp),
                elevated = false,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "点击或长按地图为「${binding.location}」设置位置",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = viewModel::cancelBindingRecord,
                        modifier = Modifier.heightIn(min = 32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("取消") }
                }
            }
        }
        // 未定位记录入口：一键自动解析 + 手动点选绑定。
        if (ui.unlocatedRecords.isNotEmpty()) {
            LouJiGlassPill(
                modifier = Modifier.fillMaxWidth().testTag("map_unlocated_chip"),
                shape = RoundedCornerShape(14.dp),
                elevated = false,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${ui.unlocatedRecords.size} 条记录未定位",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = { viewModel.syncUnlocatedRecords() },
                        enabled = !ui.resolvingUnlocated,
                        modifier = Modifier.heightIn(min = 32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        if (ui.resolvingUnlocated) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text("自动解析")
                        }
                    }
                    TextButton(
                        onClick = { showUnlocatedPanel = true },
                        modifier = Modifier.heightIn(min = 32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("手动绑定") }
                }
            }
        }
    }
    }

    // 拖动模式顶部极简状态胶囊：图标 + 提示 + （可选）工作区县 + 取消。
    AnimatedVisibility(visible = isAdjusting) {
        val districtLabel = viewModel.currentWorkDistrictName()
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .onGloballyPositioned {
                    topBarHeightPx = (it.boundsInRoot().bottom - canvasTopPx).toInt()
                }
                .testTag("map_adjust_top_bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                shadowElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_pin),
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = statusColors.info,
                    )
                    Text(
                        text = "拖动地图对准目标",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    if (districtLabel.isNotBlank()) {
                        SemanticPill(text = districtLabel, tone = PillTone.INFO)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = viewModel::cancelAdjustLocation) { Text("取消") }
        }
    }

    // ---- Right floating toolbar ----
    // 常规模式：8 颗按钮归拢为 3 组竖向磨砂玻璃胶囊，用 TopEnd + 顶部提示条实测底边像素精确下移，
    // 从数学上保证永远不遮挡「开启 / 自动解析 / 手动绑定」任一像素。
    // 拖动模式：仅保留「定位 + 放大 + 缩小」单胶囊，置于顶部下方避开极简条与中心大头针。
    // 展开搜索下拉或弹出底部卡片时常规右侧胶囊淡出避让；拖动模式始终可见。
    val hideNormalRightDock = !isAdjusting && (
        (searchPanelOpen && ui.searchQuery.isNotBlank()) ||
            ui.selectedPin != null ||
            ui.pickedPoint != null ||
            ui.expandedCluster != null ||
            showUnlocatedPanel
        )
    Column(
        modifier = if (isAdjusting) {
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(end = 12.dp, top = 56.dp)
        } else {
            Modifier
                .align(Alignment.TopEnd)
                // 首帧 topControlsBottomPx 尚未测得（<=0）时隐藏，测量完成后立即显示，避免压住状态栏/搜索条。
                .alpha(if (topControlsBottomPx <= 0) 0f else 1f)
                .padding(
                    top = with(LocalDensity.current) { topControlsBottomPx.toDp() } + 10.dp,
                    end = 12.dp,
                    // 极小屏防越界兜底：底部留白避免撞到底部浮卡。
                    bottom = 84.dp,
                )
                .verticalScroll(rememberScrollState())
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!isAdjusting) {
            AnimatedVisibility(visible = !hideNormalRightDock, enter = fadeIn(), exit = fadeOut()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MapGlassControlDock {
                        MapCompassButton(
                            bearing = mapBearing,
                            azimuth = deviceAzimuth,
                            tag = "map_compass",
                            onClick = {
                                runCatching {
                                    mapView.map?.animateCamera(
                                        CameraUpdateFactory.changeBearing(0f),
                                        320L,
                                        null,
                                    )
                                }
                            },
                        )
                        LouJiGlassHairline()
                        MapPerspectiveButton(
                            perspective = ui.perspective,
                            tag = "map_perspective",
                            onClick = viewModel::togglePerspective,
                        )
                        LouJiGlassHairline()
                        MapControlButton(
                            iconRes = R.drawable.ic_layers,
                            label = "切换地图图层，当前${layer.label}",
                            tag = "map_layer",
                            onClick = { layer = layer.next() },
                        )
                        LouJiGlassHairline()
                        MapControlButton(
                            iconRes = R.drawable.ic_traffic,
                            label = "路况开关",
                            tag = "map_traffic",
                            selected = ui.trafficEnabled,
                            onClick = viewModel::toggleTraffic,
                        )
                    }
                    MapGlassControlDock {
                        MapControlButton(
                            icon = Icons.Filled.Add,
                            label = "放大地图",
                            tag = "map_zoom_in",
                            onClick = {
                                runCatching { mapView.map?.animateCamera(CameraUpdateFactory.zoomIn()) }
                            },
                        )
                        LouJiGlassHairline()
                        MapControlButton(
                            iconRes = R.drawable.ic_zoom_out,
                            label = "缩小地图",
                            tag = "map_zoom_out",
                            onClick = {
                                runCatching { mapView.map?.animateCamera(CameraUpdateFactory.zoomOut()) }
                            },
                        )
                    }
                    MapGlassControlDock {
                        MapControlButton(
                            iconRes = R.drawable.ic_locate,
                            label = "回到当前位置",
                            loading = ui.locating,
                            tag = "map_locate",
                            onClick = {
                                if (hasPermission) viewModel.locateMe(context) else onRequestPermission()
                            },
                        )
                        LouJiGlassHairline()
                        MapControlButton(
                            iconRes = R.drawable.ic_pin,
                            label = "总览全部点位",
                            tag = "map_overview",
                            onClick = { moveToOverview() },
                        )
                    }
                }
            }
        } else {
            // 拖动模式：定位 + 放大 + 缩小 单胶囊。
            MapGlassControlDock {
                MapControlButton(
                    iconRes = R.drawable.ic_locate,
                    label = "回到当前位置",
                    loading = ui.locating,
                    tag = "map_locate",
                    onClick = {
                        if (hasPermission) viewModel.locateMe(context) else onRequestPermission()
                    },
                )
                LouJiGlassHairline()
                MapControlButton(
                    icon = Icons.Filled.Add,
                    label = "放大地图",
                    tag = "map_zoom_in",
                    onClick = {
                        runCatching { mapView.map?.animateCamera(CameraUpdateFactory.zoomIn()) }
                    },
                )
                LouJiGlassHairline()
                MapControlButton(
                    iconRes = R.drawable.ic_zoom_out,
                    label = "缩小地图",
                    tag = "map_zoom_out",
                    onClick = {
                        runCatching { mapView.map?.animateCamera(CameraUpdateFactory.zoomOut()) }
                    },
                )
            }
        }
    }

    // ---- Bottom cards ----
    var lastPicked by remember { mutableStateOf<PickedMapPoint?>(null) }
    var lastSelected by remember { mutableStateOf<MapRecordPin?>(null) }
    var lastCluster by remember { mutableStateOf<MapPinCluster?>(null) }
    LaunchedEffect(ui.pickedPoint) {
        if (ui.pickedPoint != null) lastPicked = ui.pickedPoint
    }
    LaunchedEffect(ui.selectedPin) {
        if (ui.selectedPin != null) lastSelected = ui.selectedPin
    }
    LaunchedEffect(ui.expandedCluster) {
        if (ui.expandedCluster != null) lastCluster = ui.expandedCluster
    }
    val selected = ui.selectedPin
    val expandedCluster = ui.expandedCluster
    val inCluster = expandedCluster != null
    val selectedGroup = if (selected != null) {
        pinsAtSamePlace(ui.filteredMarkers, selected)
    } else {
        emptyList()
    }
    fun distanceText(latitude: Double, longitude: Double): String? =
        ui.myLocation?.let { location ->
            MapPinClustering.formatDistance(
                MapPinClustering.distanceMeters(
                    location.first,
                    location.second,
                    latitude,
                    longitude,
                ),
            ).takeIf { it.isNotBlank() }
        }

    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        AnimatedVisibility(
            visible = ui.adjustingLocation != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            ui.adjustingLocation?.let { adjust ->
                AdjustLocationCard(
                    state = adjust,
                    onEditedLocationChange = viewModel::setAdjustEditedLocation,
                    onLocateAddress = { viewModel.locateAdjustEditedAddress(context) },
                    onUseResolvedAddress = viewModel::applyResolvedAddressToEditedLocation,
                    onSelectCandidate = viewModel::selectAdjustCandidate,
                    onToggleCollapsed = viewModel::toggleAdjustCollapsed,
                    modifier = Modifier.onGloballyPositioned { coords ->
                        adjustCardTopPx = coords.boundsInRoot().top.toInt()
                        adjustCardHeightPx = coords.size.height
                    },
                    onCancel = viewModel::cancelAdjustLocation,
                    onConfirm = {
                        // 所见即所存：用与针尖绘制、setPointToCenter 完全相同的像素锚点反投影。
                        val projected = if (canvasWidthPx > 0 && canvasHeightPx > 0) {
                            runCatching {
                                mapView.map?.projection?.fromScreenLocation(
                                    android.graphics.Point(
                                        canvasWidthPx / 2,
                                        MapAdjustGeometry.pinOffsetY(
                                            visibleCenterY = visibleCenterY,
                                            canvasTopPx = canvasTopPx,
                                        ),
                                    ),
                                )
                            }.getOrNull()
                        } else {
                            null
                        }
                        val target = projected
                            ?: runCatching { mapView.map?.cameraPosition?.target }.getOrNull()
                        viewModel.confirmAdjustLocation(target?.latitude, target?.longitude)
                    },
                )
            }
        }
        AnimatedVisibility(
            visible = ui.adjustingLocation == null && ui.pickedPoint != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            lastPicked?.let { picked ->
                PickedPointCard(
                    picked = picked,
                    distanceText = distanceText(picked.latitude, picked.longitude),
                    onAddressChange = viewModel::setPickedAddress,
                    onCancel = viewModel::clearPickedPoint,
                    onCreate = {
                        onCreateAt(picked.address.trim(), picked.latitude, picked.longitude)
                    },
                )
            }
        }
        AnimatedVisibility(
            visible = ui.adjustingLocation == null && ui.pickedPoint == null && selected != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            lastSelected?.let { pin ->
                SelectedPinCard(
                    pin = pin,
                    groupSize = selectedGroup.size.coerceAtLeast(1),
                    distanceText = distanceText(pin.latitude, pin.longitude),
                    clusterCount = expandedCluster?.count,
                    onBackToCluster = if (inCluster) {
                        { viewModel.backToExpandedCluster() }
                    } else {
                        null
                    },
                    onPrevious = {
                        selectedGroup.previousOf(pin)?.let {
                            focusPin(it, keepCluster = inCluster)
                        }
                    },
                    onNext = {
                        selectedGroup.nextOf(pin)?.let {
                            focusPin(it, keepCluster = inCluster)
                        }
                    },
                    onOpenDetail = { onOpenDetail(pin.recordId) },
                    onEditRecord = { onEditRecord(pin.recordId) },
                    onAdjustLocation = { viewModel.startAdjustingPin(context, pin) },
                    onNavigate = {
                        val opened = ExternalMapNavigator.openNavigation(
                            context,
                            pin.latitude,
                            pin.longitude,
                            pin.location,
                        )
                        if (!opened) {
                            scope.launch {
                                snackbar.showSnackbar("未找到可用的导航应用")
                            }
                        }
                    },
                )
            }
        }
        AnimatedVisibility(
            visible = ui.adjustingLocation == null &&
                ui.pickedPoint == null &&
                selected == null &&
                expandedCluster != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            lastCluster?.let { cluster ->
                ClusterExpandCard(
                    cluster = cluster,
                    myLocation = ui.myLocation,
                    onSelect = { pin -> focusPin(pin, keepCluster = true) },
                    onClose = viewModel::clearSelection,
                )
            }
        }
        AnimatedVisibility(
            visible = ui.adjustingLocation == null &&
                ui.pickedPoint == null &&
                selected == null &&
                expandedCluster == null &&
                ui.filteredMarkers.isEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            EmptyMapCard(
                hasAnyMarker = ui.allMarkers.isNotEmpty(),
                onClearFilters = {
                    viewModel.setFilter(MapPinFilter.ALL)
                    viewModel.setSearchQuery("")
                },
            )
        }
        AnimatedVisibility(
            visible = ui.adjustingLocation == null &&
                showUnlocatedPanel &&
                ui.pickedPoint == null &&
                selected == null &&
                expandedCluster == null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            UnlocatedRecordsCard(
                records = ui.unlocatedRecords,
                resolving = ui.resolvingUnlocated,
                onResolveAll = { viewModel.syncUnlocatedRecords() },
                onBindToCurrent = { record ->
                    viewModel.bindRecordToCurrentLocation(context, record)
                },
                onPickOnMap = { record ->
                    showUnlocatedPanel = false
                    viewModel.startAdjustingUnlocated(context, record, mapCenter)
                },
                onOpenDetail = { record -> onOpenDetail(record.recordId) },
                onClose = { showUnlocatedPanel = false },
            )
        }
    }

    // 点位总览列表（右下角「N 个点位」胶囊点开）：可点选直达或一键编辑。
    if (showPinListSheet) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(
            onDismissRequest = { showPinListSheet = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp),
            ) {
                Text(
                    text = "已有点位（${ui.filteredMarkers.size}）",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (ui.filteredMarkers.isEmpty()) {
                    Text(
                        text = "还没有带坐标的记录。",
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(
                            items = ui.filteredMarkers,
                            key = { it.recordId },
                            contentType = { "map_pin_row" },
                        ) { pin ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showPinListSheet = false
                                        viewModel.focusSearchPin(pin)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pin.location.ifBlank { "未命名位置" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = listOf(
                                            placeDisplay(pin.floor, pin.roomNo).ifBlank { null },
                                            pin.phoneTail.takeIf { it.isNotBlank() }?.let { "尾号$it" },
                                        ).filterNotNull().joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        showPinListSheet = false
                                        onEditRecord(pin.recordId)
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) { Text("编辑", maxLines = 1) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/**
 * 右侧工具栏的 macOS 竖向磨砂玻璃胶囊：单张玻璃底 + 1dp 镜面高光顶边 + 柔和阴影，
 * 内部按钮透明排列，相邻按钮以 [LouJiGlassHairline] 轻隔。禁止对地图 MapView 施加 blur。
 */
@Composable
private fun MapGlassControlDock(content: @Composable ColumnScope.() -> Unit) {
    val glass = LocalLouJiGlassColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = glass.elevatedFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
    ) {
        Column(
            // 关键：LouJiGlassHairline 基于 Material3 HorizontalDivider，默认 fillMaxWidth；
            // 必须给内层 Column 固定 44dp 宽度，否则分隔线会把胶囊撑成整屏宽、令 TopEnd 失效。
            modifier = Modifier
                .width(44.dp)
                .border(
                    width = 1.dp,
                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(glass.rimTop, glass.rimBottom),
                    ),
                    shape = RoundedCornerShape(16.dp),
                ),
            content = content,
        )
    }
}

@Composable
private fun MapControlButton(
    label: String,
    tag: String,
    iconRes: Int? = null,
    icon: ImageVector? = null,
    loading: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        enabled = !loading,
        modifier = Modifier.size(width = 44.dp, height = 40.dp).testTag(tag),
        shape = RoundedCornerShape(0.dp),
        color = if (selected) {
            LocalLouJiGlassColors.current.dockActiveFill
        } else {
            Color.Transparent
        },
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                loading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }

                icon != null -> {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        modifier = Modifier.size(22.dp),
                        tint = contentColor,
                    )
                }

                iconRes != null -> {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = label,
                        modifier = Modifier.size(22.dp),
                        tint = contentColor,
                    )
                }
            }
        }
    }
}

/** 指南针：指针按设备航向旋转，点击把地图回到正北。 */
@Composable
private fun MapCompassButton(
    bearing: Float,
    azimuth: Float?,
    tag: String,
    onClick: () -> Unit,
) {
    val needleRotation = azimuth?.let { -it } ?: -bearing
    val centerDotColor = MaterialTheme.colorScheme.onSurface
    val northColor = LocalLouJiStatusColors.current.danger
    val southColor = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = Modifier.size(width = 44.dp, height = 40.dp).testTag(tag),
        shape = RoundedCornerShape(0.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f
            rotate(needleRotation, center) {
                // 北指针（语义色）与南指针（次级色）
                drawLine(
                    color = northColor,
                    start = center,
                    end = Offset(center.x, center.y - radius),
                    strokeWidth = 3f,
                )
                drawLine(
                    color = southColor,
                    start = center,
                    end = Offset(center.x, center.y + radius),
                    strokeWidth = 3f,
                )
            }
            drawCircle(
                color = centerDotColor,
                radius = 2.5f,
                center = center,
            )
        }
    }
}

/** 地图可见净空中心的大头针：针尖（最低蓝色像素）精确落在锚点，四向准星对称，无向下越界刻度。 */
@Composable
private fun AdjustCenterPin(
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    color: Color,
) {
    // 拖动时仅轻抬水滴针体，地面投影点与四向准星固定在地图正中心。
    val pinLift by animateDpAsState(
        targetValue = if (isDragging) (-8).dp else 0.dp,
        label = "adjust_pin_lift",
    )
    val centerDotColor = MaterialTheme.colorScheme.surface
    Canvas(modifier = modifier.size(64.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val stroke = 1.5.dp.toPx()
        val tick = 5.dp.toPx()
        val gap = 6.dp.toPx()
        val tickColor = color.copy(alpha = 0.9f)
        // 准星：上 + 左 + 右三向刻度。下方不画刻度，让针尖自己成为最低的蓝色像素，
        // 从而「最低蓝色像素 = 锚点 = setPointToCenter 的像素」严格重合（0 像素误差）。
        drawLine(tickColor, Offset(center.x - gap, center.y), Offset(center.x - gap - tick, center.y), stroke)
        drawLine(tickColor, Offset(center.x + gap, center.y), Offset(center.x + gap + tick, center.y), stroke)
        drawLine(tickColor, Offset(center.x, center.y - gap), Offset(center.x, center.y - gap - tick), stroke)
        // 水滴针体（针尖精确在中心点；仅针体随拖动轻抬）
        val tipY = center.y + pinLift.toPx()
        val headRadius = 8.dp.toPx()
        val headCenterY = tipY - headRadius - 11.dp.toPx()
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(center.x, tipY)
            lineTo(center.x - headRadius, headCenterY)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(
                    left = center.x - headRadius,
                    top = headCenterY - headRadius,
                    right = center.x + headRadius,
                    bottom = headCenterY + headRadius,
                ),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 180f,
                forceMoveTo = false,
            )
            lineTo(center.x, tipY)
            close()
        }
        // 白色描边先画在针体下方（形成外发光），再压蓝色针体，
        // 保证针尖像素是纯蓝、最低蓝色像素严格等于锚点。
        drawPath(
            path = path,
            color = centerDotColor,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.4.dp.toPx()),
        )
        drawPath(path, color)
        // 针尖补一小段实心短线（止于锚点像素，不越过）：抵消 path 尖锐末端的抗锯齿，
        // 让「最低蓝色像素」与 setPointToCenter 的像素严格一致（0 像素误差）。
        // 必须用 Butt 平头：Round 线帽会向下外溢半个线宽（≈1.85px），使最低像素落到锚点下方 1px。
        drawLine(
            color = color,
            start = Offset(center.x, center.y - 1.6.dp.toPx()),
            end = Offset(center.x, center.y),
            strokeWidth = 1.4.dp.toPx(),
            cap = androidx.compose.ui.graphics.StrokeCap.Butt,
        )
    }
}

/**
 * 拖动调整模式的底部确认卡片：
 * 1) 可直接输入地址并按「定位到此地址」一键寻址；
 * 2) 实时显示针尖位置的精准逆地理结果，可一键「采用此地址」；
 * 3) 确认时坐标以相机实时中心为准，位置名称以输入框为准，一起写回记录。
 */
@Composable
private fun AdjustLocationCard(
    state: MapAdjustLocationState,
    onEditedLocationChange: (String) -> Unit,
    onLocateAddress: () -> Unit,
    onUseResolvedAddress: () -> Unit,
    onSelectCandidate: (String) -> Unit,
    onToggleCollapsed: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val statusColors = LocalLouJiStatusColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    fun submitAddress() {
        focusManager.clearFocus()
        keyboard?.hide()
        onLocateAddress()
    }
    LouJiGlassCard(
        modifier = modifier.fillMaxWidth().testTag("map_adjust_card"),
        shape = RoundedCornerShape(20.dp),
        elevated = true,
    ) {
        Column(
            modifier = if (state.collapsed) {
                Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            } else {
                Modifier
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState())
            },
        ) {
            if (state.collapsed) {
                // 单行极简态（约 60dp）：位置名 + 展开 + 确认，尽量把地图留给拖动。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (state.resolvingAddress) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = state.editedLocation.ifBlank { "未填位置名称" },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onToggleCollapsed)
                            .testTag("map_adjust_collapse_toggle"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowUp,
                            contentDescription = "展开",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Button(
                        onClick = onConfirm,
                        modifier = Modifier.height(32.dp).testTag("map_confirm_adjust"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) { Text("确认", style = MaterialTheme.typography.labelMedium) }
                }
            } else {
            // 顶部精简栏：坐标简显 / 识别中 + 缩小。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_pin),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = statusColors.info,
                )
                Spacer(Modifier.width(6.dp))
                if (state.resolvingAddress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = "${ExternalMapNavigator.formatCoordinate(state.latitude)}, " +
                        ExternalMapNavigator.formatCoordinate(state.longitude),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onToggleCollapsed)
                        .testTag("map_adjust_collapse_toggle"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "缩小",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = state.editedLocation,
                onValueChange = onEditedLocationChange,
                modifier = Modifier.fillMaxWidth().testTag("map_adjust_address_input"),
                label = { Text("位置名称") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitAddress() }),
                trailingIcon = {
                    IconButton(
                        onClick = ::submitAddress,
                        enabled = !state.searchingAddress && state.editedLocation.isNotBlank(),
                        modifier = Modifier.testTag("map_adjust_locate_address"),
                    ) {
                        if (state.searchingAddress) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(Icons.Filled.Search, contentDescription = "查找定位")
                        }
                    }
                },
            )
            if (state.candidateAddresses.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag("map_adjust_candidates"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.candidateAddresses.forEach { candidate ->
                        FilterChip(
                            selected = candidate == state.editedLocation,
                            onClick = { onSelectCandidate(candidate) },
                            label = {
                                Text(
                                    candidate,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "针尖位置",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.resolvedAddress.isNotBlank() &&
                    state.resolvedAddress != state.editedLocation
                ) {
                    TextButton(
                        onClick = onUseResolvedAddress,
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("map_adjust_use_resolved"),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("采用此地址", style = MaterialTheme.typography.labelSmall) }
                }
            }
            if (state.resolvingAddress) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "正在识别该位置…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = state.resolvedAddress.ifBlank { "未识别到具体门牌，可输入地址定位" },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(0.dp),
                ) { Text("取消") }
                Button(
                    onClick = onConfirm,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .testTag("map_confirm_adjust"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(0.dp),
                ) { Text("确认位置") }
            }
            }
        }
    }
}

/** 2D/3D 切换按钮：显示当前视角标签，点击切换并带动俯仰角平滑过渡。 */
@Composable
private fun MapPerspectiveButton(
    perspective: MapPerspective,
    tag: String,
    onClick: () -> Unit,
) {
    val selected = perspective == MapPerspective.VIEW_3D
    Surface(
        onClick = onClick,
        modifier = Modifier.size(width = 44.dp, height = 40.dp).testTag(tag),
        shape = RoundedCornerShape(0.dp),
        color = if (selected) {
            LocalLouJiGlassColors.current.dockActiveFill
        } else {
            Color.Transparent
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = perspective.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun SelectedPinCard(
    pin: MapRecordPin,
    groupSize: Int,
    distanceText: String?,
    clusterCount: Int?,
    onBackToCluster: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenDetail: () -> Unit,
    onEditRecord: () -> Unit,
    onAdjustLocation: () -> Unit,
    onNavigate: () -> Unit,
) {
    val statusColors = LocalLouJiStatusColors.current
    LouJiGlassCard(
        modifier = Modifier.fillMaxWidth().testTag("map_selected_card"),
        shape = RoundedCornerShape(20.dp),
        elevated = true,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (onBackToCluster != null) {
                TextButton(
                    onClick = onBackToCluster,
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "返回聚合列表" +
                            (clusterCount?.let { "（$it 条）" } ?: ""),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusStamp(noStairs = pin.noStairs)
                TrustListBadge(trustList = pin.trustList)
            }
            if (distanceText != null || groupSize > 1) {
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.End,
                ) {
                    if (distanceText != null) {
                        Text(
                            text = "距你 $distanceText",
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColors.info,
                        )
                    }
                    if (groupSize > 1) {
                        Text(
                            text = "该位置共 $groupSize 条记录",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            HighlightedLocationBadge(
                location = pin.location.ifBlank { "未命名位置" },
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    HighlightedFloorRoomRow(
                        floor = pin.floor,
                        roomNo = pin.roomNo,
                        noStairs = pin.noStairs,
                    )
                }
                if (groupSize > 1) {
                    IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一条")
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一条")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (pin.doorIntact != DoorStatus.UNKNOWN) {
                    SemanticPill(
                        text = when (pin.doorIntact) {
                            DoorStatus.INTACT -> "门完好"
                            DoorStatus.DAMAGED -> "门损坏"
                            DoorStatus.NO_DOOR -> "没有门"
                            DoorStatus.UNKNOWN -> "未知"
                        },
                        tone = when (pin.doorIntact) {
                            DoorStatus.DAMAGED -> PillTone.DANGER
                            DoorStatus.NO_DOOR -> PillTone.INFO
                            DoorStatus.INTACT -> PillTone.PASS
                            DoorStatus.UNKNOWN -> PillTone.NEUTRAL
                        },
                    )
                }
                if (pin.doorIntact == DoorStatus.INTACT &&
                    pin.canOpenFromAbove != DoorOpenOption.UNKNOWN
                ) {
                    SemanticPill(
                        text = when (pin.canOpenFromAbove) {
                            DoorOpenOption.CAN_OPEN -> "能开门"
                            DoorOpenOption.CANNOT_OPEN -> "不能开门"
                            DoorOpenOption.COME_DOWN -> "门好但下来拿"
                            DoorOpenOption.UNKNOWN -> "未知"
                        },
                        tone = if (pin.canOpenFromAbove == DoorOpenOption.CANNOT_OPEN) {
                            PillTone.CLIMB
                        } else {
                            PillTone.PASS
                        },
                    )
                }
                // 门好但下来拿已隐含「会下楼」，避免同义绿标重复；UNKNOWN 不再显示噪点胶囊。
                val doorComeDown = pin.doorIntact == DoorStatus.INTACT &&
                    pin.canOpenFromAbove == DoorOpenOption.COME_DOWN
                if (pin.willComeDown != TriState.UNKNOWN &&
                    !(pin.willComeDown == TriState.YES && doorComeDown)
                ) {
                    SemanticPill(
                        text = if (pin.willComeDown == TriState.YES) {
                            "会下楼"
                        } else {
                            "不会下楼"
                        },
                        tone = if (pin.willComeDown == TriState.YES) {
                            PillTone.PASS
                        } else {
                            PillTone.NEUTRAL
                        },
                    )
                }
            }
            if (pin.remark.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = pin.remark,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "更新于 ${formatFriendlyTime(pin.updatedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = onEditRecord,
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("编辑记录", maxLines = 1, fontSize = 12.sp) }
                OutlinedButton(
                    onClick = onAdjustLocation,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("map_adjust_location"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("修改位置", maxLines = 1, fontSize = 12.sp) }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onOpenDetail,
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("详情", maxLines = 1, fontSize = 12.sp) }
                Button(
                    onClick = onNavigate,
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("导航", maxLines = 1, fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun PickedPointCard(
    picked: PickedMapPoint,
    distanceText: String?,
    onAddressChange: (String) -> Unit,
    onCancel: () -> Unit,
    onCreate: () -> Unit,
) {
    LouJiGlassCard(
        modifier = Modifier.fillMaxWidth().testTag("map_picked_card"),
        shape = RoundedCornerShape(20.dp),
        elevated = true,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_pin),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "在这里新建记录",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = listOfNotNull(
                            distanceText?.let { "距你 $it" },
                            "${ExternalMapNavigator.formatCoordinate(picked.latitude)}, " +
                                ExternalMapNavigator.formatCoordinate(picked.longitude),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            if (picked.resolving) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "正在解析地址…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
            OutlinedTextField(
                value = picked.address,
                onValueChange = onAddressChange,
                modifier = Modifier.fillMaxWidth().testTag("map_picked_address"),
                label = { Text("位置名称") },
                placeholder = { Text("如 阳光花园 3 栋") },
                singleLine = true,
                isError = picked.resolveFailed,
                supportingText = {
                    Text(
                        if (picked.resolveFailed) {
                            "未能解析地名，可直接手动填写"
                        } else {
                            "已带入新建表单，可继续补充房号与楼层"
                        },
                    )
                },
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onCreate,
                    enabled = !picked.resolving,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("在此位置新建记录") }
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.height(48.dp),
                ) { Text("取消") }
            }
        }
    }
}

@Composable
private fun MapSearchRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon()
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ClusterExpandCard(
    cluster: MapPinCluster,
    myLocation: Pair<Double, Double>?,
    onSelect: (MapRecordPin) -> Unit,
    onClose: () -> Unit,
) {
    val statusColors = LocalLouJiStatusColors.current
    LouJiGlassCard(
        modifier = Modifier.fillMaxWidth().testTag("map_cluster_card"),
        shape = RoundedCornerShape(20.dp),
        elevated = true,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_pin),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "同位置的 ${cluster.count} 条记录",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "点选一条查看完整信息",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "关闭聚合列表",
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(cluster.pins, key = { it.recordId }) { pin ->
                    val distance = myLocation?.let { location ->
                        MapPinClustering.formatDistance(
                            MapPinClustering.distanceMeters(
                                location.first,
                                location.second,
                                pin.latitude,
                                pin.longitude,
                            ),
                        ).takeIf { it.isNotBlank() }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(pin) }
                            .testTag("map_cluster_row_${pin.recordId}")
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatusStamp(noStairs = pin.noStairs)
                            Text(
                                text = pin.location.ifBlank { "未命名位置" },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = buildString {
                                    append(placeDisplay(pin.floor, pin.roomNo))
                                    if (distance != null) {
                                        append(" · ")
                                        append(distance)
                                    } else {
                                        append(" · ")
                                        append(formatFriendlyTime(pin.updatedAt))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                                ),
                                color = if (distance != null) {
                                    statusColors.info
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TrustListBadge(trustList = pin.trustList)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyMapCard(
    hasAnyMarker: Boolean,
    onClearFilters: () -> Unit,
) {
    LouJiGlassCard(
        modifier = Modifier.fillMaxWidth().testTag("map_empty_hint"),
        shape = RoundedCornerShape(20.dp),
        elevated = true,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_pin),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (hasAnyMarker) {
                    "没有匹配的点位，换个关键词或筛选"
                } else {
                    "暂无带坐标的记录，长按地图任意位置即可在此新建记录"
                },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasAnyMarker) {
                TextButton(onClick = onClearFilters) { Text("清除筛选") }
            }
        }
    }
}

@Composable
private fun UnlocatedRecordsCard(
    records: List<MapUnlocatedRecord>,
    resolving: Boolean,
    onResolveAll: () -> Unit,
    onBindToCurrent: (MapUnlocatedRecord) -> Unit,
    onPickOnMap: (MapUnlocatedRecord) -> Unit,
    onOpenDetail: (MapUnlocatedRecord) -> Unit,
    onClose: () -> Unit,
) {
    LouJiGlassCard(
        modifier = Modifier.fillMaxWidth().testTag("map_unlocated_card"),
        shape = RoundedCornerShape(20.dp),
        elevated = true,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_pin),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "未定位的 ${records.size} 条记录",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "自动解析失败或想手动修正时，可直接绑定到当前位置或地图选点",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(imageVector = Icons.Filled.Close, contentDescription = "关闭")
                }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onResolveAll,
                enabled = !resolving,
                modifier = Modifier.align(Alignment.End),
            ) {
                if (resolving) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (resolving) "正在解析…" else "全部自动解析")
            }
            Spacer(Modifier.height(4.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(records, key = { it.recordId }) { record ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenDetail(record) }
                            .testTag("map_unlocated_row_${record.recordId}")
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatusStamp(noStairs = record.noStairs)
                            Text(
                                text = record.location.ifBlank { "未命名位置" },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = buildString {
                                    append(placeDisplay(record.floor, record.roomNo))
                                    append(" · ")
                                    append(formatFriendlyTime(record.updatedAt))
                                },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { onBindToCurrent(record) }) { Text("定位到此") }
                            TextButton(onClick = { onPickOnMap(record) }) { Text("地图选点") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapFallbackScreen(
    markers: List<MapRecordPin>,
    title: String,
    body: String,
    steps: List<String>?,
    emptyText: String,
    context: android.content.Context,
    snackbar: SnackbarHostState,
    onOpenDetail: (Long) -> Unit,
    tag: String,
) {
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 32.dp)
            .testTag(tag),
    ) {
        Text(
            text = "地图",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_pin),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                steps?.forEach { step ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "· $step",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        if (markers.isEmpty()) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            SectionHeader("已定位记录（${markers.size}）")
            Spacer(Modifier.height(8.dp))
            markers.forEach { pin ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusStamp(noStairs = pin.noStairs)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = pin.location.ifBlank { "未命名位置" },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = placeDisplay(pin.floor, pin.roomNo),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                                ),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = formatFriendlyTime(pin.updatedAt),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { onOpenDetail(pin.recordId) }) {
                                Text("查看详情")
                            }
                            OutlinedButton(
                                onClick = {
                                    val opened = ExternalMapNavigator.openNavigation(
                                        context,
                                        pin.latitude,
                                        pin.longitude,
                                        pin.location,
                                    )
                                    if (!opened) {
                                        scope.launch {
                                            snackbar.showSnackbar("未找到可用的导航应用")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                            ) { Text("导航") }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** Records within ~30m of [pin] — "同一个位置" on the map. */
private fun pinsAtSamePlace(
    pins: List<MapRecordPin>,
    pin: MapRecordPin,
): List<MapRecordPin> = pins.filter {
    abs(it.latitude - pin.latitude) <= 0.0003 &&
        abs(it.longitude - pin.longitude) <= 0.0003
}.sortedByDescending { it.updatedAt }

private fun List<MapRecordPin>.nextOf(pin: MapRecordPin): MapRecordPin? {
    if (size < 2) return null
    val index = indexOfFirst { it.recordId == pin.recordId }
    if (index < 0) return null
    return this[(index + 1) % size]
}

private fun List<MapRecordPin>.previousOf(pin: MapRecordPin): MapRecordPin? {
    if (size < 2) return null
    val index = indexOfFirst { it.recordId == pin.recordId }
    if (index < 0) return null
    return this[(index - 1 + size) % size]
}

/**
 * Device heading (azimuth in degrees east of north) from the rotation-vector sensor, with an
 * accelerometer + magnetometer fallback. Registered/unregistered against the composition and
 * paused on lifecycle stop, so no sensor keeps firing while the map is in the background.
 */
@Composable
private fun rememberDeviceAzimuth(
    context: Context,
    lifecycleOwner: LifecycleOwner,
): Float? {
    val azimuth = remember { mutableStateOf<Float?>(null) }
    DisposableEffect(context, lifecycleOwner) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val delay = SensorManager.SENSOR_DELAY_UI
        var hasRotation = false

        val listener = object : SensorEventListener {
            private var lastGravity: FloatArray? = null
            private var lastGeomagnetic: FloatArray? = null

            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        val matrix = FloatArray(9)
                        SensorManager.getRotationMatrixFromVector(matrix, event.values)
                        hasRotation = true
                        publishAzimuth(matrix)
                    }

                    Sensor.TYPE_ACCELEROMETER -> lastGravity = event.values.clone()
                    Sensor.TYPE_MAGNETIC_FIELD -> lastGeomagnetic = event.values.clone()
                }
                if (!hasRotation) {
                    val gravity = lastGravity ?: return
                    val geomagnetic = lastGeomagnetic ?: return
                    val matrix = FloatArray(9)
                    if (SensorManager.getRotationMatrix(matrix, null, gravity, geomagnetic)) {
                        publishAzimuth(matrix)
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

            private fun publishAzimuth(matrix: FloatArray) {
                val orientation = FloatArray(3)
                SensorManager.getOrientation(matrix, orientation)
                azimuth.value = Math.toDegrees(orientation[0].toDouble()).toFloat()
            }
        }

        fun registerAll() {
            val manager = sensorManager ?: return
            manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?.let { manager.registerListener(listener, it, delay) }
            manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                ?.let { manager.registerListener(listener, it, delay) }
            manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
                ?.let { manager.registerListener(listener, it, delay) }
        }
        registerAll()

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP ->
                    sensorManager?.let { runCatching { it.unregisterListener(listener) } }
                Lifecycle.Event.ON_START -> registerAll()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            sensorManager?.let { runCatching { it.unregisterListener(listener) } }
        }
    }
    return azimuth.value
}

/**
 * Cached, canvas-drawn markers: mini status dots (6dp, 8.5dp when selected, red ring for
 * blacklisted records) and stacked count badges for overlapped clusters.
 */
private object MapPinIcons {
    private val cache = mutableMapOf<String, BitmapDescriptor>()

    fun descriptor(
        color: Color,
        selected: Boolean,
        ringColor: Color?,
        density: Float,
    ): BitmapDescriptor {
        val key = "pin-${color.toArgb()}-$selected-${ringColor?.toArgb() ?: -1}-" +
            densityKey(density)
        return cache.getOrPut(key) {
            BitmapDescriptorFactory.fromBitmap(
                createPinBitmap(color, selected, ringColor, density),
            )
        }
    }

    fun clusterDescriptor(
        count: Int,
        color: Color,
        ringColor: Color?,
        density: Float,
    ): BitmapDescriptor {
        val shown = count.coerceAtMost(100)
        val key = "cluster-$shown-${color.toArgb()}-${ringColor?.toArgb() ?: -1}-" +
            densityKey(density)
        return cache.getOrPut(key) {
            BitmapDescriptorFactory.fromBitmap(
                createClusterBitmap(count, color, ringColor, density),
            )
        }
    }

    /** 当前位置方向图标：蓝色圆点 + 朝向前方的指针，随航向旋转。 */
    fun myLocationDescriptor(color: Color, density: Float): BitmapDescriptor {
        val key = "mylocation-${color.toArgb()}-${densityKey(density)}"
        return cache.getOrPut(key) {
            BitmapDescriptorFactory.fromBitmap(createMyLocationBitmap(color, density))
        }
    }

    private fun densityKey(density: Float): Int = (density * 10).roundToInt()

    private fun createMyLocationBitmap(color: Color, density: Float): Bitmap {
        val dotDp = 7f
        val borderDp = 1.5f
        val pointerLenDp = 9f
        val pointerHalfWidthDp = 4.5f
        val paddingDp = 2f
        val extentDp = dotDp + borderDp + pointerLenDp + paddingDp * 2
        val size = (extentDp * 2f * density).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val center = size / 2f
        val radius = dotDp * density

        // 阴影
        paint.color = 0x33000000
        canvas.drawCircle(center, center + 1.2f * density, radius + borderDp * density, paint)

        // 白边
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(center, center, radius + borderDp * density, paint)

        // 蓝色圆点
        paint.color = color.toArgb()
        canvas.drawCircle(center, center, radius, paint)

        // 朝向前方的指针（向上），组合 LOCATION_TYPE_LOCATION_ROTATE_NO_CENTER 后随航向旋转。
        val pointerTip = center - radius - borderDp * density - pointerLenDp * density
        val pointerBase = center - radius * 0.25f
        val path = Path().apply {
            moveTo(center, pointerTip)
            lineTo(center - pointerHalfWidthDp * density, pointerBase)
            lineTo(center + pointerHalfWidthDp * density, pointerBase)
            close()
        }
        paint.color = color.toArgb()
        canvas.drawPath(path, paint)
        return bitmap
    }

    private fun createPinBitmap(
        color: Color,
        selected: Boolean,
        ringColor: Color?,
        density: Float,
    ): Bitmap {
        // 视觉圆点：未选中 7.5dp / 选中 10dp（清晰易辨），整个画布强制 ≥48dp 保证点击热区。
        val radiusDp = if (selected) 10f else 7.5f
        val ringDp = if (ringColor != null) 1.6f else 0f
        val haloDp = if (selected) 4f else 0f
        val borderDp = 1.5f
        val paddingDp = 2f
        val extentDp = radiusDp + ringDp + borderDp + haloDp + paddingDp
        val size = (extentDp * 2f * density).roundToInt()
            .coerceAtLeast((48f * density).roundToInt())
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val center = size / 2f
        val radius = radiusDp * density

        paint.color = 0x33000000
        canvas.drawCircle(
            center,
            center + 1.2f * density,
            radius + (borderDp + ringDp + 1f) * density,
            paint,
        )

        if (selected) {
            paint.color = color.toArgb()
            paint.alpha = 70
            canvas.drawCircle(
                center,
                center,
                radius + (haloDp + borderDp + ringDp) * density,
                paint,
            )
            paint.alpha = 255
        }

        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(center, center, radius + (borderDp + ringDp) * density, paint)

        if (ringColor != null) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = ringDp * density
            paint.color = ringColor.toArgb()
            canvas.drawCircle(center, center, radius + (ringDp / 2f) * density, paint)
            paint.style = Paint.Style.FILL
        }

        paint.color = color.toArgb()
        canvas.drawCircle(center, center, radius, paint)
        return bitmap
    }

    private fun createClusterBitmap(
        count: Int,
        color: Color,
        ringColor: Color?,
        density: Float,
    ): Bitmap {
        val radiusDp = 12f
        val stackDp = 3f
        val ringDp = if (ringColor != null) 1.6f else 0f
        val borderDp = 1.5f
        val paddingDp = 2f
        val extentDp = radiusDp + stackDp + ringDp + borderDp + paddingDp
        val size = (extentDp * 2f * density).roundToInt()
            .coerceAtLeast((48f * density).roundToInt())
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val center = size / 2f
        val radius = radiusDp * density

        paint.color = color.toArgb()
        paint.alpha = 90
        canvas.drawCircle(
            center - stackDp * density,
            center - stackDp * density,
            radius,
            paint,
        )
        canvas.drawCircle(
            center + stackDp * density,
            center + stackDp * density,
            radius,
            paint,
        )
        paint.alpha = 255

        paint.color = 0x33000000
        canvas.drawCircle(
            center,
            center + 1.5f * density,
            radius + (borderDp + ringDp) * density,
            paint,
        )

        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(center, center, radius + (borderDp + ringDp) * density, paint)

        if (ringColor != null) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = ringDp * density
            paint.color = ringColor.toArgb()
            canvas.drawCircle(center, center, radius + (ringDp / 2f) * density, paint)
            paint.style = Paint.Style.FILL
        }

        paint.color = color.toArgb()
        canvas.drawCircle(center, center, radius, paint)

        paint.color = 0xFFFFFFFF.toInt()
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        paint.textSize = 11f * density
        val label = if (count > 99) "99+" else count.toString()
        val metrics = paint.fontMetrics
        canvas.drawText(label, center, center - (metrics.ascent + metrics.descent) / 2f, paint)
        return bitmap
    }
}
