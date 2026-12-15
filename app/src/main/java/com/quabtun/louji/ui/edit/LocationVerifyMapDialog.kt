@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.quabtun.louji.ui.edit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.LatLng
import com.quabtun.louji.BuildConfig
import com.quabtun.louji.R
import com.quabtun.louji.ui.components.PillTone
import com.quabtun.louji.ui.components.SemanticPill
import com.quabtun.louji.ui.theme.LocalLouJiStatusColors
import com.quabtun.louji.util.AddressGeocoder
import com.quabtun.louji.ui.theme.LouJiGlassCard
import com.quabtun.louji.ui.theme.LouJiGlassHairline
import com.quabtun.louji.ui.theme.LocalReducedMotion
import com.quabtun.louji.ui.theme.LouJiMotion
import com.quabtun.louji.ui.theme.louJiShimmer
import com.quabtun.louji.util.LocationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * 编辑页悬浮地图校验：大面积可拖动地图 + 中心准星 + 多候选地名。
 *
 * 隐私铁律：地图只显示公开路网，所有逆地理查询都经 AddressGeocoder 的门禁；
 * 截图/手机号/房号绝不出本机。MapView 生命周期严格 onCreate/onResume/onPause/onDestroy。
 */
@Composable
fun LocationVerifyMapDialog(
    initialLocation: String,
    initialLatitude: Double?,
    initialLongitude: Double?,
    referenceLandmarks: List<String>,
    addressGeocoder: AddressGeocoder,
    onDismiss: () -> Unit,
    onConfirm: (location: String, latitude: Double, longitude: Double) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val statusColors = LocalLouJiStatusColors.current

    val mapView = remember {
        if (!BuildConfig.HAS_AMAP_KEY) {
            null
        } else {
            runCatching {
                // 构造前先校验原生库可加载（模拟器 ARM 翻译环境下只有主 ABI 被解包）。
                System.loadLibrary(BuildConfig.AMAP_NATIVE_LIB)
                com.amap.api.maps.MapsInitializer.updatePrivacyShow(context, true, true)
                com.amap.api.maps.MapsInitializer.updatePrivacyAgree(context, true)
                TextureMapView(context)
            }.getOrNull()
        }
    }
    var mapReady by remember(mapView) { mutableStateOf(false) }

    val workDistrict = addressGeocoder.currentWorkDistrict()
    var locationText by rememberSaveable { mutableStateOf(initialLocation) }
    var candidates by remember { mutableStateOf(emptyList<String>()) }
    var primaryAddress by remember { mutableStateOf("") }
    var resolving by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    // 已有地址时先锁定原名，避免打开弹窗的首次逆地理就把用户输入覆盖掉；空白新建则自动填。
    var manualLocked by remember { mutableStateOf(initialLocation.isNotBlank()) }
    var panelCollapsed by rememberSaveable { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var reverseJob by remember { mutableStateOf<Job?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var locateJob by remember { mutableStateOf<Job?>(null) }
    /** 初始打开时的定位任务：搜索时必须取消，避免慢返回的初始化反抢相机。 */
    var initJob by remember { mutableStateOf<Job?>(null) }
    var reverseSeq by remember { mutableStateOf(0L) }
    /** 地图是否处于真实拖动中（用于准星轻抬；ACTION_UP/CANCEL 立即复位，绝不永久悬空）。 */
    var isMapDragging by remember { mutableStateOf(false) }
    var dragDownX by remember { mutableStateOf(0f) }
    var dragDownY by remember { mutableStateOf(0f) }
    val touchSlop = remember(context) {
        android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    }

    fun applyCoordinates(lat: Double, lng: Double, animate: Boolean = true) {
        val aMap = runCatching { mapView?.map }.getOrNull() ?: return
        runCatching {
            val update = CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), 17f)
            if (animate) aMap.animateCamera(update, 260L, null) else aMap.moveCamera(update)
        }
    }

    fun scheduleReverse(lat: Double, lng: Double, immediate: Boolean) {
        reverseJob?.cancel()
        val seq = ++reverseSeq
        reverseJob = scope.launch {
            if (!immediate) delay(250L)
            val result = runCatchingNonCancellable {
                addressGeocoder.reverseGeocodeDetailed(lat, lng)
            }.getOrNull()
            if (seq != reverseSeq) return@launch
            val primary = result?.primaryAddress.orEmpty()
            resolving = false
            primaryAddress = primary
            candidates = result?.candidates.orEmpty()
            if (!manualLocked && primary.isNotBlank()) {
                locationText = primary.take(60)
            }
        }
        resolving = true
    }

    /** 两个地址是否共享明显语境（同串或含公共 2 字片段），用于决定是否带旧图地标做交叉校验。 */
    fun sharesContextWith(query: String, reference: String): Boolean {
        if (query.isBlank() || reference.isBlank()) return false
        if (query == reference) return true
        for (i in 0 until query.length - 1) {
            val bigram = query.substring(i, i + 2)
            if (bigram.all { it in '\u4e00'..'\u9fa5' } && reference.contains(bigram)) return true
        }
        return false
    }

    /**
     * 按名称搜索 —— 与实时 GPS 彻底解耦：
     * 只按输入框文字查地址，绝不调用 LocationHelper.currentPlace() / centerToCurrentArea()，
     * 并先取消初始化与定位协程，避免慢返回的旧回调反抢相机。
     */
    fun searchByText() {
        val query = locationText.trim()
        if (query.isEmpty()) {
            errorText = "请先输入要定位的地址"
            return
        }
        if (searching) return
        // 第一步：掐断所有可能反抢相机的在途任务；同时让旧逆地理回调彻底失效。
        initJob?.cancel()
        locateJob?.cancel()
        reverseJob?.cancel()
        reverseSeq++
        resolving = false
        focusManager.clearFocus()
        keyboard?.hide()
        searching = true
        errorText = null
        searchJob?.cancel()
        // 只有当输入与初始地址相关时才带旧图地标，避免无关地名被旧地标拉偏。
        val landmarksForQuery = if (sharesContextWith(query, initialLocation)) {
            referenceLandmarks
        } else {
            emptyList()
        }
        searchJob = scope.launch {
            val resolved = runCatchingNonCancellable {
                addressGeocoder.resolve(query, landmarksForQuery)
            }.getOrNull()
            ensureActive()
            searching = false
            if (resolved == null) {
                // 未命中只提示，绝不跳转去获取实时位置。
                errorText = "未找到「$query」，可补全路名/小区名或直接拖动地图"
                return@launch
            }
            ensureActive()
            manualLocked = true
            errorText = null
            applyCoordinates(resolved.latitude, resolved.longitude)
            scheduleReverse(resolved.latitude, resolved.longitude, immediate = false)
        }
    }

    /**
     * 按图片地图参照一键校验：优先用当前文字 + 地标联合定位，
     * 文字未收录时退化为「仅按地标居中」，让文字定位与图片地图位置可直观互校。
     */
    fun calibrateByLandmarks() {
        if (referenceLandmarks.isEmpty()) return
        initJob?.cancel()
        locateJob?.cancel()
        reverseJob?.cancel()
        reverseSeq++
        resolving = false
        searchJob?.cancel()
        searching = true
        errorText = null
        searchJob = scope.launch {
            val query = locationText.trim().ifBlank { initialLocation.trim() }
            val byText = if (query.isNotBlank()) {
                runCatchingNonCancellable {
                    addressGeocoder.resolve(query, referenceLandmarks)
                }.getOrNull()
            } else {
                null
            }
            ensureActive()
            val resolved = byText ?: runCatchingNonCancellable {
                addressGeocoder.resolveByLandmarks(referenceLandmarks)
            }.getOrNull()
            ensureActive()
            searching = false
            if (resolved == null) {
                errorText = "图片地图参照也未能定位，请直接拖动地图选点"
                return@launch
            }
            ensureActive()
            manualLocked = true
            applyCoordinates(resolved.latitude, resolved.longitude)
            scheduleReverse(resolved.latitude, resolved.longitude, immediate = false)
            errorText = if (byText == null) "已按图片地图周边参照居中，可微调位置" else null
        }
    }

    /** 最终回退：优先当前定位，其次最近缓存锚点，落到骑手当前片区让用户立刻可拖。 */
    suspend fun centerToCurrentArea() {
        resolving = true
        val coordinates = runCatchingNonCancellable {
            val current = LocationHelper.currentPlace(context.applicationContext)
            when (current) {
                is LocationHelper.Result.Success -> current.latitude to current.longitude
                is LocationHelper.Result.CoordinatesOnly -> current.latitude to current.longitude
                else -> null
            }
        }.getOrNull() ?: addressGeocoder.lastAnchor()

        currentCoroutineContext().ensureActive()
        if (coordinates != null) {
            applyCoordinates(coordinates.first, coordinates.second, animate = false)
            scheduleReverse(coordinates.first, coordinates.second, immediate = true)
            errorText = "已定位到当前附近，可拖动地图对准目标"
        } else {
            resolving = false
            errorText = "未获取到当前位置，请直接拖动地图选点"
        }
    }

    if (mapView != null) {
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
                        setOnCameraChangeListener(null)
                        setOnMapTouchListener(null)
                        isMyLocationEnabled = false
                    }
                }
                runCatching { mapView.onPause() }
                runCatching { mapView.onDestroy() }
            }
        }
    }

    // 地图就绪：强制 2D、显式启用手势、绑定相机回调、三级兜底初始居中。
    LaunchedEffect(mapView, mapReady) {
        if (!mapReady) return@LaunchedEffect
        val aMap = runCatching { mapView?.map }.getOrNull() ?: return@LaunchedEffect
        runCatching {
            aMap.uiSettings.apply {
                isScrollGesturesEnabled = true
                isZoomGesturesEnabled = true
                isTiltGesturesEnabled = false
                isRotateGesturesEnabled = false
                setZoomControlsEnabled(false)
                setMyLocationButtonEnabled(false)
                setCompassEnabled(false)
            }
            aMap.animateCamera(CameraUpdateFactory.changeTilt(0f), 1L, null)
        }
        aMap.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
            override fun onCameraChange(position: CameraPosition) = Unit

            override fun onCameraChangeFinish(position: CameraPosition) {
                scheduleReverse(
                    position.target.latitude,
                    position.target.longitude,
                    immediate = false,
                )
            }
        })
        val lat = initialLatitude
        val lng = initialLongitude
        initJob?.cancel()
        initJob = scope.launch {
            when {
                lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0 -> {
                    resolving = true
                    ensureActive()
                    applyCoordinates(lat, lng, animate = false)
                    scheduleReverse(lat, lng, immediate = true)
                }
                initialLocation.isNotBlank() -> {
                    resolving = true
                    val resolved = runCatchingNonCancellable {
                        addressGeocoder.resolve(initialLocation, referenceLandmarks)
                    }.getOrNull()
                    ensureActive()
                    if (resolved != null) {
                        applyCoordinates(resolved.latitude, resolved.longitude, animate = false)
                        scheduleReverse(resolved.latitude, resolved.longitude, immediate = true)
                        return@launch
                    }
                    // 主地址未命中 → 先按图片小地图地标居中（若截图带参照）。
                    if (referenceLandmarks.isNotEmpty()) {
                        val byLandmarks = runCatchingNonCancellable {
                            addressGeocoder.resolveByLandmarks(referenceLandmarks)
                        }.getOrNull()
                        ensureActive()
                        if (byLandmarks != null) {
                            applyCoordinates(byLandmarks.latitude, byLandmarks.longitude, animate = false)
                            scheduleReverse(byLandmarks.latitude, byLandmarks.longitude, immediate = true)
                            errorText = "已按图片地图周边参照居中，可微调位置"
                            return@launch
                        }
                    }
                    // 再回退到已缓存锚点（瞬时同城居中，不请求实时 GPS）。
                    ensureActive()
                    val cached = addressGeocoder.lastAnchor()
                    if (cached != null) {
                        ensureActive()
                        applyCoordinates(cached.first, cached.second, animate = false)
                        scheduleReverse(cached.first, cached.second, immediate = true)
                        errorText = "已定位到当前片区，可拖动地图对准目标"
                        return@launch
                    }
                    resolving = false
                    errorText = "未能定位「${initialLocation.take(30)}」，请拖动地图选点"
                }
                else -> {
                    // 空白新建且无地标：优先缓存锚点，仍没有才请求实时 GPS。
                    ensureActive()
                    val cached = addressGeocoder.lastAnchor()
                    if (cached != null) {
                        resolving = true
                        ensureActive()
                        applyCoordinates(cached.first, cached.second, animate = false)
                        scheduleReverse(cached.first, cached.second, immediate = true)
                    } else {
                        centerToCurrentArea()
                    }
                }
            }
        }
    }

    // 真实手势拖动才解锁：程序化 animateCamera（定位/寻址/缩放）不会走 touch 回调。
    LaunchedEffect(mapView, mapReady) {
        val aMap = runCatching { mapView?.map }.getOrNull() ?: return@LaunchedEffect
        aMap.setOnMapTouchListener { event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dragDownX = event.x
                    dragDownY = event.y
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - dragDownX
                    val dy = event.y - dragDownY
                    if (dx * dx + dy * dy > touchSlop * touchSlop) {
                        isMapDragging = true
                        if (manualLocked) manualLocked = false
                    }
                }
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL,
                -> isMapDragging = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            reverseJob?.cancel()
            searchJob?.cancel()
            locateJob?.cancel()
            initJob?.cancel()
        }
    }

    // 同窗口悬浮浮层（替代独立 Dialog 窗口）：彻底规避 GLSurfaceView 多 GL 上下文黑屏，
    // 在当前 Activity 顶层渲染，支持系统返回键关闭。
    BackHandler(onBack = onDismiss)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.44f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .semantics { testTagsAsResourceId = true },
        contentAlignment = Alignment.Center,
    ) {
        LouJiGlassCard(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.86f)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(22.dp),
            elevated = true,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(10.dp),
            ) {
                // 顶部精简栏
                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_pin),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = statusColors.info,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "地图校验位置",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (workDistrict.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        SemanticPill(text = "限定：$workDistrict", tone = PillTone.INFO)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                }

                // 中部地图区：几何中心即准星，天然零遮挡；保底 200dp 高度防键盘挤压。
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 200.dp)
                        .testTag("verify_map_area"),
                ) {
                    if (mapView != null) {
                        AndroidView(
                            factory = { mapView },
                            modifier = Modifier.matchParentSize(),
                        )
                        CenterCrosshair(
                            color = statusColors.info,
                            lifted = resolving || isMapDragging,
                        )
                        // 右下角迷你控件：复用 LouJiGlassCard（1dp 镜面渐变边 + 顶光晕 + 软阴影），
                        // 与主地图页 MapGlassControlDock 语言一致；内层固定 40dp 宽避免 HorizontalDivider 撑满。
                        LouJiGlassCard(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .width(40.dp),
                            shape = RoundedCornerShape(14.dp),
                            elevated = true,
                        ) {
                            Column(modifier = Modifier.width(40.dp)) {
                                MiniMapButton(
                                    iconRes = R.drawable.ic_locate,
                                    label = "回到当前定位",
                                    tag = "verify_map_locate",
                                    onClick = {
                                        // 主动跳转：取消在途逆地理/寻址，解锁并清错，再移动相机刷新地址。
                                        reverseJob?.cancel()
                                        searchJob?.cancel()
                                        locateJob?.cancel()
                                        locateJob = scope.launch {
                                            val current = runCatchingNonCancellable {
                                                LocationHelper.currentPlace(context.applicationContext)
                                            }.getOrNull()
                                            ensureActive()
                                            val coordinates = when (current) {
                                                is LocationHelper.Result.Success ->
                                                    current.latitude to current.longitude
                                                is LocationHelper.Result.CoordinatesOnly ->
                                                    current.latitude to current.longitude
                                                else -> null
                                            }
                                            ensureActive()
                                            if (coordinates != null) {
                                                manualLocked = false
                                                errorText = null
                                                applyCoordinates(coordinates.first, coordinates.second)
                                                scheduleReverse(
                                                    coordinates.first,
                                                    coordinates.second,
                                                    immediate = false,
                                                )
                                            } else {
                                                errorText = "未能获取当前位置"
                                            }
                                        }
                                    },
                                )
                                LouJiGlassHairline()
                                MiniMapButton(
                                    iconRes = 0,
                                    label = "放大",
                                    tag = "verify_map_zoom_in",
                                    icon = Icons.Filled.Add,
                                    onClick = {
                                        runCatching {
                                            mapView.map?.animateCamera(CameraUpdateFactory.zoomIn())
                                        }
                                    },
                                )
                                LouJiGlassHairline()
                                MiniMapButton(
                                    iconRes = R.drawable.ic_zoom_out,
                                    label = "缩小",
                                    tag = "verify_map_zoom_out",
                                    onClick = {
                                        runCatching {
                                            mapView.map?.animateCamera(CameraUpdateFactory.zoomOut())
                                        }
                                    },
                                )
                            }
                        }
                    } else {
                        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = if (BuildConfig.HAS_AMAP_KEY) {
                                    "地图初始化失败，可取消后手动填写位置"
                                } else {
                                    "未配置高德地图 Key，无法加载校验地图"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // 底部交互区（可折叠）
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "拖动地图实时校验",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { panelCollapsed = !panelCollapsed },
                        modifier = Modifier.testTag("verify_panel_toggle"),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text(if (panelCollapsed) "展开面板" else "缩小面板") }
                }
                AnimatedVisibility(
                    visible = !panelCollapsed,
                    enter = LouJiMotion.expandEnter(LocalReducedMotion.current),
                    exit = LouJiMotion.collapseExit(LocalReducedMotion.current),
                ) {
                    // 面板限高 + 内部滚动：保证地图区至少留出可拖动高度，软键盘弹起也不裁切输入与按钮。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                    OutlinedTextField(
                        value = locationText,
                        onValueChange = {
                            locationText = it.take(60)
                            manualLocked = true
                        },
                        modifier = Modifier.fillMaxWidth().testTag("verify_location_input"),
                        label = { Text("位置名称") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        shape = RoundedCornerShape(12.dp),
                        isError = errorText != null,
                        supportingText = errorText?.let { { Text(it, maxLines = 1) } },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { searchByText() }),
                        trailingIcon = {
                            IconButton(
                                onClick = { searchByText() },
                                enabled = !searching,
                                modifier = Modifier.testTag("verify_location_search"),
                            ) {
                                if (searching) {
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
                    if (candidates.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .testTag("verify_candidates"),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            candidates.forEach { candidate ->
                                FilterChip(
                                    selected = candidate == locationText,
                                    onClick = {
                                        locationText = candidate
                                        manualLocked = true
                                    },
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
                    // 图片地图参照条 + 一键按图校位（让文字定位与截图地标可直观互校）。
                    if (referenceLandmarks.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "图片地图参照：" + referenceLandmarks.take(3).joinToString(" · "),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                onClick = { calibrateByLandmarks() },
                                enabled = !searching,
                                modifier = Modifier.testTag("verify_calibrate_by_landmarks"),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) { Text("按图校位", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "针尖位置",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (primaryAddress.isNotBlank() && primaryAddress != locationText) {
                            TextButton(
                                onClick = {
                                    locationText = primaryAddress.take(60)
                                    manualLocked = true
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) { Text("采用此地址", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    if (resolving) {
                        // 解析中：柔和骨架条替代静态文字抖动。
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.7f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .louJiShimmer(active = true),
                        )
                    } else {
                        Text(
                            text = primaryAddress.ifBlank { "未识别到具体门牌" },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("取消") }
                    androidx.compose.material3.Button(
                        onClick = {
                            val target = runCatching {
                                mapView?.map?.cameraPosition?.target
                            }.getOrNull()
                            val lat = target?.latitude
                            val lng = target?.longitude
                            if (lat == null || lng == null) {
                                errorText = "地图尚未就绪，请稍后再试"
                                return@Button
                            }
                            val name = locationText.trim()
                                .ifBlank { primaryAddress.trim() }
                                .ifBlank { initialLocation.trim() }
                            if (name.isBlank()) {
                                // 绝不把空字符串回写草稿（会把用户已填位置清空）。
                                errorText = "请填写位置名称或拖动地图识别地址"
                                panelCollapsed = false
                                return@Button
                            }
                            onConfirm(name.take(60), lat, lng)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("verify_confirm"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp),
                    ) { Text("确认此位置") }
                }
            }
        }
    }
}

    /**
     * 地图几何中心准星（2D 下与相机中心 0 像素偏差）。
     * 解析中/拖动时准星轻抬 5dp 提示"拾取中"，但**锚点小圆点固定在精确几何中心像素**，
     * 保证坐标指向零偏差；减弱动画时不位移。
     */
    @Composable
    private fun CenterCrosshair(
        color: androidx.compose.ui.graphics.Color,
        lifted: Boolean,
    ) {
        val reducedMotion = LocalReducedMotion.current
        val lift by animateDpAsState(
            targetValue = if (lifted && !reducedMotion) (-5).dp else 0.dp,
            animationSpec = tween(LouJiMotion.FAST_MS),
            label = "crosshairLift",
        )
        // fillMaxSize 才能让 Alignment.Center 落在地图几何中心（否则会缩成 40dp 贴在顶部）。
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // 固定锚点小圆点：永远钉在精确几何中心像素，坐标语义不变。
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .background(color, CircleShape),
            )
            androidx.compose.foundation.Canvas(
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer { translationY = lift.toPx() },
            ) {
                val cx = size.width / 2
                val cy = size.height / 2
                drawCircle(color = color, radius = 5.dp.toPx(), center = androidx.compose.ui.geometry.Offset(cx, cy))
                drawCircle(
                    color = color.copy(alpha = 0.35f),
                    radius = 13.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
                )
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(cx, cy - 18.dp.toPx()),
                    end = androidx.compose.ui.geometry.Offset(cx, cy - 8.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
    }

/** 地图右下角迷你圆钮。 */
@Composable
private fun MiniMapButton(
    iconRes: Int,
    label: String,
    tag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(width = 40.dp, height = 38.dp).testTag(tag),
        shape = RoundedCornerShape(0.dp),
        color = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
            } else {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = label,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}


/**
 * 与 [runCatching] 的唯一区别：不吞 [CancellationException]。
 * 地理编码挂起调用被取消时必须把取消向上抛，否则已取消的 initJob/searchJob
 * 会继续执行同步兜底（如 lastAnchor + applyCoordinates）反抢相机、覆写 errorText。
 */
private inline fun <T> runCatchingNonCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }
