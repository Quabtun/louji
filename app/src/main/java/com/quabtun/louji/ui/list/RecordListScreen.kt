@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.quabtun.louji.ui.list

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusManager
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.quabtun.louji.R
import com.quabtun.louji.data.db.RecordWithAttachments
import com.quabtun.louji.model.AttachmentCategory
import com.quabtun.louji.model.DateRange
import com.quabtun.louji.model.DateRangePresets
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.MediaType
import com.quabtun.louji.model.RecordFilter
import com.quabtun.louji.model.RecordSort
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import com.quabtun.louji.ui.components.ConfirmDialog
import com.quabtun.louji.ui.components.EmptyState
import com.quabtun.louji.ui.components.HighlightedFloorRoomRow
import com.quabtun.louji.ui.components.HighlightedLocationBadge
import com.quabtun.louji.ui.components.LouJiFilterChip
import com.quabtun.louji.ui.components.ModernEmptyState
import com.quabtun.louji.ui.components.PillTone
import com.quabtun.louji.ui.components.SemanticPill
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.quabtun.louji.ui.components.StatusStamp
import com.quabtun.louji.ui.components.TileSegmentedSelector
import com.quabtun.louji.ui.components.TrustListBadge
import com.quabtun.louji.ui.components.TrustListSegmentedSwitcher
import com.quabtun.louji.ui.theme.LocalLouJiGlassColors
import com.quabtun.louji.ui.theme.LocalLouJiStatusColors
import com.quabtun.louji.ui.theme.LouJiGlassBackdrop
import com.quabtun.louji.ui.theme.LouJiGlassCard
import com.quabtun.louji.ui.theme.LouJiGlassHairline
import com.quabtun.louji.ui.theme.LouJiGlassPill
import com.quabtun.louji.ui.theme.LocalReducedMotion
import com.quabtun.louji.ui.theme.LouJiMotion
import com.quabtun.louji.ui.theme.TabularNumbers
import com.quabtun.louji.ui.theme.louJiShimmer
import com.quabtun.louji.ui.theme.pressScale
import com.quabtun.louji.util.formatDateTime
import com.quabtun.louji.util.formatFriendlyTime
import com.quabtun.louji.util.recordSearchSubtitle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalComposeUiApi::class,
    ExperimentalLayoutApi::class,
    ExperimentalFoundationApi::class,
)
@Composable
fun RecordListScreen(
    viewModel: RecordListViewModel,
    onCreate: (TrustList) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onOpenOnMap: (Long) -> Unit = {},
    openTrashTick: Int = 0,
    focusSearchTick: Int = 0,
    onOpenTrashConsumed: () -> Unit = {},
    onFocusSearchConsumed: () -> Unit = {},
) {
    val recordsPaged = viewModel.recordsPaged.collectAsLazyPagingItems()
    val fallbackRecords by viewModel.records.collectAsStateWithLifecycle()
    val trustList by viewModel.trustList.collectAsStateWithLifecycle()
    val trustCounts by viewModel.trustListCounts.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val showArchived by viewModel.showArchived.collectAsStateWithLifecycle()
    val showTrash by viewModel.showTrash.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val dateRange by viewModel.dateRange.collectAsStateWithLifecycle()
    val undoState by viewModel.undoState.collectAsStateWithLifecycle()
    val radar by viewModel.radar.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val trashedCount by viewModel.trashedCount.collectAsStateWithLifecycle()

    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current
    val searchFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var zoomedImage by remember { mutableStateOf<String?>(null) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showEmptyTrashDialog by remember { mutableStateOf(false) }
    var headerManuallyCollapsed by rememberSaveable { mutableStateOf(false) }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var openSwipeRecordId by remember { mutableStateOf<Long?>(null) }
    val scrolledDown by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 72
        }
    }
    val headerCollapsed = !showTrash && (headerManuallyCollapsed || scrolledDown)
    val usePaged = sort == RecordSort.UPDATED && !showTrash
    // Swipe is always available outside the recycle bin; multi-select is gone.
    val swipeEnabled = !showTrash
    val activeConditionCount = listOf(
        showArchived,
        showTrash,
        dateRange.isActive,
        sort != RecordSort.UPDATED,
    ).count { it }

    LaunchedEffect(undoState) {
        if (undoState == null) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = "已移入回收站",
            actionLabel = "撤销",
            duration = SnackbarDuration.Long,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.restoreDeleted() else viewModel.consumeUndo()
    }
    LaunchedEffect(focusSearchTick) {
        if (focusSearchTick > 0) {
            searchVisible = true
            delay(80)
            runCatching { searchFocus.requestFocus() }
            onFocusSearchConsumed()
        }
    }
    LaunchedEffect(query) {
        if (query.isNotEmpty()) searchVisible = true
    }
    LaunchedEffect(openTrashTick) {
        if (openTrashTick > 0) {
            viewModel.setShowTrash(true)
            onOpenTrashConsumed()
        }
    }
    LaunchedEffect(showTrash) {
        if (showTrash) {
            searchVisible = false
            openSwipeRecordId = null
            if (query.isNotEmpty()) viewModel.setQuery("")
        }
    }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) openSwipeRecordId = null
    }
    LaunchedEffect(trustList, showTrash, query) {
        openSwipeRecordId = null
    }

    LouJiGlassBackdrop {
        Scaffold(
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = 96.dp),
                )
            },
            topBar = {
                // A self-sizing header instead of TopAppBar: at 2.0× font the fixed 64dp bar
                // clipped the brand subtitle and collided with the action button.
                Surface(color = Color.Transparent) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when {
                            showTrash -> {
                                IconButton(
                                    onClick = { viewModel.setShowTrash(false) },
                                    modifier = Modifier.testTag("exit_trash"),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "退出回收站",
                                    )
                                }
                                Text(
                                    text = "回收站（$trashedCount）",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (trashedCount > 0) {
                                    TextButton(
                                        onClick = { showEmptyTrashDialog = true },
                                        modifier = Modifier.testTag("empty_trash"),
                                    ) {
                                        Text(
                                            text = "清空",
                                            color = MaterialTheme.colorScheme.error,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }

                            else -> {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Surface(
                                        modifier = Modifier.size(30.dp),
                                        shape = RoundedCornerShape(9.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            androidx.compose.foundation.Image(
                                                painter = painterResource(R.drawable.ic_louji_mark),
                                                contentDescription = null,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(9.dp))
                                    Text(
                                        text = "用户记录表",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 1,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (searchVisible) {
                                            focusManager.clearFocus()
                                            if (query.isNotEmpty()) viewModel.setQuery("")
                                            searchVisible = false
                                            openSwipeRecordId = null
                                        } else {
                                            searchVisible = true
                                            scope.launch {
                                                delay(80)
                                                runCatching { searchFocus.requestFocus() }
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("toggle_search"),
                                ) {
                                    LouJiGlassPill(
                                        modifier = Modifier.size(38.dp),
                                        elevated = false,
                                    ) {
                                        Icon(
                                            imageVector = if (searchVisible) {
                                                Icons.Filled.Close
                                            } else {
                                                Icons.Filled.Search
                                            },
                                            contentDescription = if (searchVisible) {
                                                "收起搜索"
                                            } else {
                                                "展开搜索"
                                            },
                                            modifier = Modifier.align(Alignment.Center).size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (!showTrash) {
                            AnimatedVisibility(
                                visible = searchVisible,
                                enter = LouJiMotion.expandEnter(reducedMotion),
                                exit = LouJiMotion.collapseExit(reducedMotion),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = 20.dp,
                                            end = 20.dp,
                                            top = 4.dp,
                                            bottom = 6.dp,
                                        ),
                                ) {
                                    SearchField(
                                        query = query,
                                        focusRequester = searchFocus,
                                        onQueryChange = viewModel::setQuery,
                                        focusManager = focusManager,
                                        onPasteSearch = {
                                            val text = readClipboard(context)
                                            if (text.isBlank()) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("剪贴板没有文字")
                                                }
                                            } else {
                                                viewModel.setQuery(text.trim().take(40))
                                            }
                                        },
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = !headerCollapsed,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 20.dp, end = 20.dp, top = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            TrustListSegmentedSwitcher(
                                                selected = trustList,
                                                whitelistCount = trustCounts.whitelist,
                                                blacklistCount = trustCounts.blacklist,
                                                onSelect = viewModel::setTrustList,
                                                modifier = Modifier.testTag("trust_switcher"),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("collapse_trust_header")
                                                .clickable { headerManuallyCollapsed = true },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            LouJiGlassPill(
                                                modifier = Modifier.size(32.dp),
                                                elevated = false,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.KeyboardArrowUp,
                                                    contentDescription = "收起名单",
                                                    modifier = Modifier.align(Alignment.Center).size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                    ChipRow(
                                        filter = filter,
                                        dateRange = dateRange,
                                        activeConditionCount = activeConditionCount,
                                        onFilter = viewModel::setFilter,
                                        onOpenSheet = { showFilterSheet = true },
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = headerCollapsed,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut(),
                            ) {
                                CollapsedTrustHeader(
                                    trustList = trustList,
                                    whitelistCount = trustCounts.whitelist,
                                    blacklistCount = trustCounts.blacklist,
                                    onToggle = {
                                        viewModel.setTrustList(
                                            if (trustList == TrustList.WHITELIST) {
                                                TrustList.BLACKLIST
                                            } else {
                                                TrustList.WHITELIST
                                            },
                                        )
                                    },
                                    onExpand = {
                                        headerManuallyCollapsed = false
                                        scope.launch { listState.animateScrollToItem(0) }
                                    },
                                )
                            }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("record_list"),
                            contentPadding = PaddingValues(
                                start = 20.dp,
                                end = 20.dp,
                                top = 4.dp,
                                bottom = 104.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (!showTrash) {
                                radar?.let { hit ->
                                    item { RadarCard(hit = hit) }
                                }
                            }
                        if (showTrash) {
                            item {
                                Text(
                                    text = "回收站里的记录会保留 7 天，之后自动彻底删除。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (usePaged) {
                            val refresh = recordsPaged.loadState.refresh
                            if (refresh is androidx.paging.LoadState.Loading && recordsPaged.itemCount == 0) {
                                item { LoadingBlock() }
                            } else if (recordsPaged.itemCount == 0) {
                                item {
                                    EmptyBlock(
                                        showTrash = showTrash,
                                        query = query,
                                        filter = filter,
                                        trustList = trustList,
                                        onCreate = onCreate,
                                        onClear = {
                                            focusManager.clearFocus()
                                            searchVisible = false
                                            openSwipeRecordId = null
                                            viewModel.setQuery("")
                                            viewModel.setFilter(RecordFilter.ALL)
                                            viewModel.clearDateRange()
                                            viewModel.setShowTrash(false)
                                            viewModel.setSort(RecordSort.UPDATED)
                                        },
                                    )
                                }
                            } else {
                                items(
                                    count = recordsPaged.itemCount,
                                    key = recordsPaged.itemKey { it.record.id },
                                    contentType = { "record_card" },
                                ) { index ->
                                    val item = recordsPaged[index] ?: return@items
                                    Box(
                                        modifier = Modifier.animateItemPlacement(
                                            animationSpec = if (reducedMotion) {
                                                snap()
                                            } else {
                                                tween(LouJiMotion.NORMAL_MS)
                                            },
                                        ),
                                    ) {
                                    SwipeableRecordCard(
                                        item = item,
                                        isSwipeOpen = openSwipeRecordId == item.record.id,
                                        onSwipeOpenChange = { open ->
                                            openSwipeRecordId = if (open) item.record.id else null
                                        },
                                        swipingEnabled = swipeEnabled,
                                        showTrashActions = showTrash,
                                        onOpen = { onOpenDetail(item.record.id) },
                                        onOpenOnMap = { onOpenOnMap(item.record.id) },
                                        onOpenThumbnail = { zoomedImage = it },
                                        onTrash = { viewModel.trashOne(item.record.id) },
                                        onRestore = {
                                            viewModel.restoreOne(item.record.id)
                                            scope.launch {
                                                snackbarHostState.showSnackbar("已恢复")
                                            }
                                        },
                                        onPurge = { viewModel.purgeOne(item.record.id) },
                                    )
                                    }
                                }
                            }
                        } else if (fallbackRecords.isEmpty() && isLoading) {
                            item { LoadingBlock() }
                        } else if (fallbackRecords.isEmpty()) {
                            item {
                                EmptyBlock(
                                    showTrash = showTrash,
                                    query = query,
                                    filter = filter,
                                    trustList = trustList,
                                    onCreate = onCreate,
                                    onClear = {
                                        focusManager.clearFocus()
                                        searchVisible = false
                                        openSwipeRecordId = null
                                        viewModel.setQuery("")
                                        viewModel.setFilter(RecordFilter.ALL)
                                        viewModel.clearDateRange()
                                        viewModel.setShowTrash(false)
                                        viewModel.setSort(RecordSort.UPDATED)
                                    },
                                )
                            }
                        } else {
                            items(
                                items = fallbackRecords,
                                key = { it.record.id },
                                contentType = { "record_card" },
                            ) { item ->
                                Box(
                                    modifier = Modifier.animateItemPlacement(
                                        animationSpec = if (reducedMotion) {
                                            snap()
                                        } else {
                                            tween(LouJiMotion.NORMAL_MS)
                                        },
                                    ),
                                ) {
                                SwipeableRecordCard(
                                    item = item,
                                    isSwipeOpen = openSwipeRecordId == item.record.id,
                                    onSwipeOpenChange = { open ->
                                        openSwipeRecordId = if (open) item.record.id else null
                                    },
                                    swipingEnabled = swipeEnabled,
                                    showTrashActions = showTrash,
                                    onOpen = { onOpenDetail(item.record.id) },
                                    onOpenOnMap = { onOpenOnMap(item.record.id) },
                                    onOpenThumbnail = { zoomedImage = it },
                                    onTrash = { viewModel.trashOne(item.record.id) },
                                    onRestore = {
                                        viewModel.restoreOne(item.record.id)
                                        scope.launch {
                                            snackbarHostState.showSnackbar("已恢复")
                                        }
                                    },
                                    onPurge = { viewModel.purgeOne(item.record.id) },
                                )
                                }
                            }
                        }
                    }
                    }

                    AnimatedVisibility(
                        visible = !showTrash,
                        enter = if (reducedMotion) {
                            fadeIn(tween(80))
                        } else {
                            scaleIn(tween(LouJiMotion.FAST_MS)) + fadeIn(tween(LouJiMotion.FAST_MS))
                        },
                        exit = if (reducedMotion) {
                            fadeOut(tween(60))
                        } else {
                            scaleOut(tween(LouJiMotion.FAST_MS)) + fadeOut(tween(LouJiMotion.FAST_MS))
                        },
                        modifier = Modifier.align(Alignment.BottomEnd),
                    ) {
                        Surface(
                            onClick = { onCreate(trustList) },
                            modifier = Modifier
                                .padding(end = 20.dp, bottom = 14.dp)
                                .pressScale(pressedScale = 0.94f)
                                .testTag("create_record"),
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            tonalElevation = 0.dp,
                            shadowElevation = 8.dp,
                            border = BorderStroke(
                                1.dp,
                                LocalLouJiGlassColors.current.rimTop,
                            ),
                        ) {
                            Box(
                                modifier = Modifier.size(56.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = "记一单")
                            }
                        }
                    }
                }
            }
        }

        zoomedImage?.let { path ->
            OrderScreenshotOverlay(path = path, onDismiss = { zoomedImage = null })
        }

        if (showFilterSheet) {
            FilterSheet(
                showArchived = showArchived,
                showTrash = showTrash,
                sort = sort,
                dateRange = dateRange,
                onDismiss = { showFilterSheet = false },
                onView = { archived, trash ->
                    if (trash) viewModel.setShowTrash(true) else viewModel.setShowArchived(archived)
                },
                onSort = viewModel::setSort,
                onDate = viewModel::setDateRange,
                onReset = {
                    viewModel.setShowTrash(false)
                    viewModel.setFilter(RecordFilter.ALL)
                    viewModel.setSort(RecordSort.UPDATED)
                    viewModel.clearDateRange()
                },
            )
        }

        if (showEmptyTrashDialog) {
            ConfirmDialog(
                title = "清空回收站？",
                text = "回收站内全部 $trashedCount 条记录和附件将被彻底删除，无法恢复。",
                confirmLabel = "清空",
                destructive = true,
                onConfirm = {
                    showEmptyTrashDialog = false
                    viewModel.emptyTrash { removed ->
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (removed > 0) "已清空 $removed 条记录" else "回收站已为空",
                            )
                        }
                    }
                },
                onDismiss = { showEmptyTrashDialog = false },
            )
        }
    }
}

private fun readClipboard(context: Context): String = runCatching {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val clip = clipboard?.primaryClip
    if (clip != null && clip.itemCount > 0) {
        clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
    } else {
        ""
    }
}.getOrDefault("")

@Composable
private fun LoadingBlock() {
    // 首屏骨架卡：贴合 RecordCard 轮廓，减弱动画时静止为柔和占位（louJiShimmer 内部已降级）。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(3) {
            // 卡片底色与真实 RecordCard 一致（surface）；骨架色块用 surfaceVariant，
            // Shimmer 用 SrcAtop 只在这些已绘制色块上扫光，不污染卡片留白。
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .clip(RoundedCornerShape(14.dp)),
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .louJiShimmer(active = true),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.35f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyBlock(
    showTrash: Boolean,
    query: String,
    filter: RecordFilter,
    trustList: TrustList,
    onCreate: (TrustList) -> Unit,
    onClear: () -> Unit,
) {
    if (showTrash) {
        EmptyState(
            title = "回收站是空的",
            body = "删除的记录会在这里保留 7 天，之后自动彻底删除。",
            lottieRes = R.raw.lottie_empty_ledger,
        )
    } else {
        val whitelisted = trustList == TrustList.WHITELIST
        val noFilters = query.isBlank() && filter == RecordFilter.ALL
        ModernEmptyState(
            lottieRes = R.raw.lottie_empty_ledger,
            title = when {
                !noFilters -> "没有匹配的记录"
                whitelisted -> "白名单还没有记录"
                else -> "黑名单还没有记录"
            },
            body = when {
                !noFilters -> "换个关键词，或把筛选切回全部。"
                whitelisted -> "把熟悉、放心的客户记进白名单，下次先看这里。"
                else -> "把需要留神的客户记进黑名单，进楼前先扫一眼。"
            },
            action = {
                if (noFilters) {
                    FilledTonalButton(
                        onClick = { onCreate(trustList) },
                        shape = RoundedCornerShape(12.dp),
                        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) {
                        Text(if (whitelisted) "记入白名单" else "记入黑名单")
                    }
                } else {
                    TextButton(onClick = onClear) { Text("清除搜索和筛选") }
                }
            },
        )
    }
}

@Composable
private fun SearchField(
    query: String,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    focusManager: FocusManagerAlias,
    onPasteSearch: () -> Unit,
) {
    LouJiGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        elevated = true,
    ) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .semantics { contentDescription = "搜索位置、尾号、房号、备注" }
            .testTag("search_field"),
        placeholder = { Text("搜位置、尾号、房号、备注") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = "清除搜索")
                    }
                }
                TextButton(
                    onClick = onPasteSearch,
                    modifier = Modifier.testTag("paste_search"),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_clipboard),
                        contentDescription = "从剪贴板搜索",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        textStyle = MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
        ),
    )
    }
}

private typealias FocusManagerAlias = androidx.compose.ui.focus.FocusManager

@Composable
private fun ChipRow(
    filter: RecordFilter,
    dateRange: DateRange,
    activeConditionCount: Int,
    onFilter: (RecordFilter) -> Unit,
    onOpenSheet: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 精简模式只留最常用的决策过滤；「会下楼」「雷区」属于进阶用法。
        listOf(
            RecordFilter.ALL to "全部",
            RecordFilter.STAIRS to "要爬楼",
            RecordFilter.NO_STAIRS to "免爬",
        ).forEach { (value, label) ->
            LouJiFilterChip(
                selected = filter == value,
                onClick = { onFilter(value) },
                label = { Text(label) },
                modifier = Modifier.testTag("filter_${value.name}"),
            )
        }
        LouJiFilterChip(
            selected = filter == RecordFilter.WILL_COME_DOWN,
            onClick = { onFilter(RecordFilter.WILL_COME_DOWN) },
            label = { Text("会下楼") },
            modifier = Modifier.testTag("filter_${RecordFilter.WILL_COME_DOWN.name}"),
        )
        LouJiFilterChip(
            selected = activeConditionCount > 0 || dateRange.isActive,
            onClick = onOpenSheet,
            label = {
                Text(
                    if (activeConditionCount > 0) {
                        "筛选 ${activeConditionCount}"
                    } else {
                        "筛选"
                    },
                    maxLines = 1,
                )
            },
            modifier = Modifier.testTag("filter_sheet"),
        )
    }
}

@Composable
private fun CollapsedTrustHeader(
    trustList: TrustList,
    whitelistCount: Int,
    blacklistCount: Int,
    onToggle: () -> Unit,
    onExpand: () -> Unit,
) {
    val status = LocalLouJiStatusColors.current
    val whitelisted = trustList == TrustList.WHITELIST
    val count = if (whitelisted) whitelistCount else blacklistCount
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("collapsed_trust_header"),
        color = LocalLouJiGlassColors.current.elevatedFill,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 42.dp)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onToggle,
                    shape = RoundedCornerShape(9.dp),
                    color = if (whitelisted) {
                        status.noStairContainer
                    } else {
                        status.dangerContainer
                    },
                    contentColor = if (whitelisted) {
                        status.onNoStairContainer
                    } else {
                        status.onDangerContainer
                    },
                    border = BorderStroke(
                        1.dp,
                        if (whitelisted) {
                            status.noStair.copy(alpha = 0.4f)
                        } else {
                            status.danger.copy(alpha = 0.45f)
                        },
                    ),
                ) {
                    Text(
                        text = "${if (whitelisted) "白名单" else "黑名单"} $count",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onExpand,
                    modifier = Modifier.testTag("expand_trust_header"),
                ) {
                    Text("展开", style = MaterialTheme.typography.labelLarge)
                }
            }
            LouJiGlassHairline()
        }
    }
}

@Composable
private fun RadarCard(hit: RecordListViewModel.RadarHit) {
    val status = LocalLouJiStatusColors.current
    val customer = hit.customer
    LouJiGlassCard(
        modifier = Modifier.fillMaxWidth().testTag("radar_card"),
        shape = RoundedCornerShape(16.dp),
        borderAccent = status.info.copy(alpha = 0.35f),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_person),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = status.info,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "熟客速查",
                    style = MaterialTheme.typography.labelMedium,
                    color = status.info,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "尾号 ${hit.tailLabel} · 已送 ${customer.total} 次",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SemanticPill(text = "免爬 ${customer.noStairs} 次", tone = PillTone.PASS)
                SemanticPill(text = "会下楼 ${customer.willComeDown} 次", tone = PillTone.PASS)
            }
        }
    }
}

@Composable
private fun FilterSheet(
    showArchived: Boolean,
    showTrash: Boolean,
    sort: RecordSort,
    dateRange: DateRange,
    onDismiss: () -> Unit,
    onView: (Boolean, Boolean) -> Unit,
    onSort: (RecordSort) -> Unit,
    onDate: (DateRange) -> Unit,
    onReset: () -> Unit,
) {
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var startPicked by remember { mutableStateOf<Long?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        ) {
            Text("视图", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            TileSegmentedSelector(
                options = listOf("active" to "活跃", "archived" to "已归档", "trash" to "回收站"),
                selected = when {
                    showTrash -> "trash"
                    showArchived -> "archived"
                    else -> "active"
                },
                onSelect = { value ->
                    onView(value == "archived", value == "trash")
                },
                testTagPrefix = "sheet_view",
            )
            Spacer(Modifier.height(16.dp))
            Text("排序", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            TileSegmentedSelector(
                options = listOf(
                    RecordSort.UPDATED to "最近更新",
                    RecordSort.FLOOR to "楼层高低",
                    RecordSort.LOCATION to "位置名称",
                ),
                selected = sort,
                onSelect = onSort,
                testTagPrefix = "sheet_sort",
            )
            // 日期范围与归档视图始终可用，不再受功能开关影响。
            Spacer(Modifier.height(16.dp))
            Text("日期范围", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val now = remember { System.currentTimeMillis() }
                val presets = listOf(7, 30, 90)
                val matchedPreset = presets.firstOrNull { days ->
                    val preset = DateRangePresets.lastDays(now, days)
                    dateRange.isActive && dateRange.start == preset.start &&
                        dateRange.end == preset.end
                }
                val isCustom = dateRange.isActive && matchedPreset == null
                LouJiFilterChip(
                    selected = !dateRange.isActive,
                    onClick = { onDate(DateRange()) },
                    label = { Text("全部") },
                )
                presets.forEach { days ->
                    LouJiFilterChip(
                        selected = matchedPreset == days,
                        onClick = { onDate(DateRangePresets.lastDays(now, days)) },
                        label = { Text("近${days}天") },
                    )
                }
                LouJiFilterChip(
                    selected = isCustom,
                    onClick = { showStartPicker = true },
                    label = { Text("自定义") },
                )
            }
            if (dateRange.isActive) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = dateRangeLabel(dateRange),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = onReset) { Text("一键重置") }
                Spacer(Modifier.weight(1f))
                Button(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) { Text("完成") }
            }
        }
    }

    if (showStartPicker) {
        val state = androidx.compose.material3.rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        startPicked = state.selectedDateMillis
                        showStartPicker = false
                        if (state.selectedDateMillis != null) showEndPicker = true
                    },
                ) { Text("下一步") }
            },
            dismissButton = { TextButton(onClick = { showStartPicker = false }) { Text("取消") } },
        ) { DatePicker(state = state) }
    }
    if (showEndPicker) {
        val state = androidx.compose.material3.rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showEndPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEndPicker = false
                        val end = state.selectedDateMillis
                        if (end != null) {
                            // Pick the order automatically if the rider picked the days backwards.
                            val rawStart = startPicked?.let { DateRangePresets.startOfDay(it) }
                                ?: DateRangePresets.startOfDay(end)
                            val rawEnd = DateRangePresets.startOfDay(end)
                            val startOfDay = minOf(rawStart, rawEnd)
                            val endOfDay = maxOf(rawStart, rawEnd)
                            onDate(
                                DateRange(
                                    start = startOfDay,
                                    end = DateRangePresets.nextDayStart(endOfDay),
                                ),
                            )
                        }
                    },
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showEndPicker = false }) { Text("取消") } },
        ) { DatePicker(state = state) }
    }
}

private fun dateRangeLabel(range: DateRange): String {
    if (!range.isActive) return "全部"
    val formatter = SimpleDateFormat("MM/dd", Locale.getDefault())
    return if (range.end == 0L) {
        "自 ${formatter.format(Date(range.start))}"
    } else {
        "${formatter.format(Date(range.start))} – ${formatter.format(Date(range.end - 1))}"
    }
}

private const val SWIPE_OPEN_THRESHOLD = 0.42f

@Composable
private fun SwipeableRecordCard(
    item: RecordWithAttachments,
    isSwipeOpen: Boolean,
    onSwipeOpenChange: (Boolean) -> Unit,
    swipingEnabled: Boolean,
    showTrashActions: Boolean,
    onOpen: () -> Unit,
    onOpenOnMap: (() -> Unit)? = null,
    onOpenThumbnail: (String) -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    if (!swipingEnabled) {
        // Recycle bin cards already expose explicit restore/delete actions.
        RecordCard(
            item = item,
            showTrashActions = showTrashActions,
            onOpen = onOpen,
            onOpenOnMap = onOpenOnMap,
            onOpenThumbnail = onOpenThumbnail,
            onRestore = onRestore,
            onPurge = onPurge,
        )
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val revealWidth = (maxWidth * 0.25f).coerceIn(78.dp, 112.dp)
        val revealWidthPx = with(LocalDensity.current) { revealWidth.toPx() }
        var dragOffsetPx by remember(item.record.id) { mutableFloatStateOf(0f) }
        var isDragging by remember(item.record.id) { mutableStateOf(false) }
        val currentSwipeOpen by rememberUpdatedState(isSwipeOpen)
        val currentOnSwipeOpenChange by rememberUpdatedState(onSwipeOpenChange)

        LaunchedEffect(isSwipeOpen, revealWidthPx) {
            if (!isDragging) {
                dragOffsetPx = if (isSwipeOpen) -revealWidthPx else 0f
            }
        }

        val targetOffsetPx = when {
            isDragging -> dragOffsetPx
            isSwipeOpen -> -revealWidthPx
            else -> 0f
        }
        val animatedOffsetPx by animateFloatAsState(
            targetValue = targetOffsetPx,
            animationSpec = if (isDragging) {
                snap()
            } else {
                spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                )
            },
            label = "record_swipe_offset",
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(16.dp)),
        ) {
            if (animatedOffsetPx < -4f) {
                Surface(
                    onClick = {
                        onSwipeOpenChange(false)
                        onTrash()
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(revealWidth)
                        .testTag("swipe_delete_${item.record.id}"),
                    shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
                    color = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "删除",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(animatedOffsetPx.roundToInt(), 0) }
                    .pointerInput(item.record.id, revealWidthPx) {
                        fun settleSwipe() {
                            isDragging = false
                            val open =
                                -dragOffsetPx >= revealWidthPx * SWIPE_OPEN_THRESHOLD
                            dragOffsetPx = if (open) -revealWidthPx else 0f
                            currentOnSwipeOpenChange(open)
                        }
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                if (!currentSwipeOpen) currentOnSwipeOpenChange(true)
                            },
                            onDragEnd = { settleSwipe() },
                            onDragCancel = { settleSwipe() },
                        ) { change, dragAmount ->
                            change.consume()
                            dragOffsetPx =
                                (dragOffsetPx + dragAmount).coerceIn(-revealWidthPx, 0f)
                        }
                    },
            ) {
                RecordCard(
                    item = item,
                    showTrashActions = showTrashActions,
                    onOpen = {
                        if (isSwipeOpen) onSwipeOpenChange(false) else onOpen()
                    },
                    onOpenOnMap = onOpenOnMap,
                    onOpenThumbnail = { path ->
                        if (isSwipeOpen) onSwipeOpenChange(false) else onOpenThumbnail(path)
                    },
                    onRestore = onRestore,
                    onPurge = onPurge,
                )
            }
        }
    }
}

@Composable
private fun RecordCard(
    item: RecordWithAttachments,
    showTrashActions: Boolean,
    onOpen: () -> Unit,
    onOpenOnMap: (() -> Unit)? = null,
    onOpenThumbnail: (String) -> Unit,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    val record = item.record
    val status = LocalLouJiStatusColors.current
    val preview = remember(item.attachments) { item.cardMediaPreview() }
    var showPurgeDialog by remember { mutableStateOf(false) }
    LouJiGlassCard(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().testTag("record_card_${record.id}"),
        shape = RoundedCornerShape(18.dp),
        borderAccent = if (record.trustList == TrustList.BLACKLIST) {
            status.danger.copy(alpha = 0.42f)
        } else {
            null
        },
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusStamp(noStairs = record.noStairs)
                        TrustListBadge(trustList = record.trustList)
                    }

                    Spacer(Modifier.height(8.dp))
                    HighlightedLocationBadge(location = record.location)
                    val identityBlank = record.phoneTail.isBlank() && record.roomNo.isBlank()
                    if (identityBlank) {
                        // 尾号与房号都未填时合并为单行轻柔次级文字，消除双行「未填」空洞。
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "房号 / 尾号未填",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = recordSearchSubtitle(item),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Spacer(Modifier.height(8.dp))
                        HighlightedFloorRoomRow(
                            floor = record.floor,
                            roomNo = record.roomNo,
                            noStairs = record.noStairs,
                            showFloor = false,
                        )
                    }

                    val pills = buildList {
                        val doorComeDown = record.doorIntact == DoorStatus.INTACT &&
                            record.canOpenFromAbove == DoorOpenOption.COME_DOWN
                        when (record.doorIntact) {
                            DoorStatus.DAMAGED -> add("门损坏" to PillTone.DANGER)
                            DoorStatus.NO_DOOR -> add("没有门" to PillTone.INFO)
                            DoorStatus.INTACT -> when (record.canOpenFromAbove) {
                                DoorOpenOption.COME_DOWN -> add("门好但下来拿" to PillTone.PASS)
                                DoorOpenOption.CANNOT_OPEN -> add("不能开门" to PillTone.CLIMB)
                                else -> Unit
                            }
                            DoorStatus.UNKNOWN -> Unit
                        }
                        // 「门好但下来拿」已隐含会下楼，避免同义绿标重复。
                        if (record.willComeDown == TriState.YES && !doorComeDown) {
                            add("会下楼" to PillTone.PASS)
                        }
                    }
                    if (pills.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            pills.forEach { (value, tone) ->
                                SemanticPill(text = value, tone = tone)
                            }
                        }
                    }

                    val summary = record.climbNote.ifBlank { record.remark }
                    if (summary.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (preview != null) {
                    Spacer(Modifier.width(12.dp))
                    RecordCardThumbnail(
                        preview = preview,
                        recordId = record.id,
                        onClick = {
                            if (preview.isVideo) {
                                onOpen()
                            } else {
                                onOpenThumbnail(preview.fullPath)
                            }
                        },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            LouJiGlassHairline()
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.attachments.isNotEmpty()) {
                    Icon(
                        painter = painterResource(R.drawable.ic_gallery),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = item.attachments.size.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    text = formatFriendlyTime(record.createdAt),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onOpenOnMap != null) {
                    TextButton(
                        onClick = onOpenOnMap,
                        modifier = Modifier
                            .heightIn(min = 28.dp)
                            .testTag("map_record_${record.id}"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_pin),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("地图")
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (showTrashActions) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = onRestore,
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .testTag("restore_record_${record.id}"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) { Text("恢复") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { showPurgeDialog = true },
                        modifier = Modifier.testTag("purge_record_${record.id}"),
                    ) {
                        Text(
                            text = "彻底删除",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }

    if (showPurgeDialog) {
        ConfirmDialog(
            title = "彻底删除这条记录？",
            text = "记录和它的附件会立即删除，无法恢复。",
            confirmLabel = "彻底删除",
            destructive = true,
            onConfirm = {
                showPurgeDialog = false
                onPurge()
            },
            onDismiss = { showPurgeDialog = false },
        )
    }
}

private data class RecordCardMediaPreview(
    val thumbPath: String,
    val fullPath: String,
    val totalCount: Int,
    val isVideo: Boolean,
)

/**
 * Picks the best visual for the card's right rail: order screenshots first, then any user-added
 * photo, then a video cover with a real thumbnail file. Missing files never produce broken images.
 */
private fun RecordWithAttachments.cardMediaPreview(): RecordCardMediaPreview? {
    val existing = attachments.filter { attachment ->
        attachment.thumbPath?.let { File(it).isFile } == true ||
            File(attachment.filePath).isFile
    }
    val picked = existing.firstOrNull {
        it.type == MediaType.IMAGE && it.category == AttachmentCategory.ORDER_SCREENSHOT
    } ?: existing.firstOrNull {
        it.type == MediaType.IMAGE
    } ?: existing.firstOrNull {
        it.type == MediaType.VIDEO && it.thumbPath?.let { path -> File(path).isFile } == true
    } ?: return null
    val thumb = picked.thumbPath?.takeIf { File(it).isFile }
        ?: picked.filePath.takeIf { File(it).isFile }
        ?: return null
    val full = picked.filePath.takeIf { File(it).isFile } ?: thumb
    return RecordCardMediaPreview(
        thumbPath = thumb,
        fullPath = full,
        totalCount = attachments.size,
        isVideo = picked.type == MediaType.VIDEO,
    )
}

@Composable
private fun RecordCardThumbnail(
    preview: RecordCardMediaPreview,
    recordId: Long,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
    Box(
        modifier = Modifier
            .size(width = 84.dp, height = 104.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = "已添加图片缩略图，点击放大" }
            .testTag("order_thumb_$recordId"),
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(File(preview.thumbPath))
                .crossfade(true)
                .build(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            placeholder = placeholder,
            error = placeholder,
        )
        if (preview.isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp)
                    .background(Color.Black.copy(alpha = 0.62f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color.White,
                )
            }
        }
        if (preview.totalCount > 1) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(
                        Color.Black.copy(alpha = 0.65f),
                        RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "1/${preview.totalCount}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                    ),
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun OrderScreenshotOverlay(path: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val previousStatus = controller?.isAppearanceLightStatusBars
        val previousNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (previousStatus != null) controller.isAppearanceLightStatusBars = previousStatus
            if (previousNav != null) controller.isAppearanceLightNavigationBars = previousNav
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .testTag("order_zoom"),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(File(path)).crossfade(true).build(),
            contentDescription = "订单截屏大图，点击关闭",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 56.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .testTag("order_zoom_image"),
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(12.dp)
                .testTag("order_zoom_close"),
        ) {
            Icon(Icons.Filled.Close, contentDescription = "关闭大图", tint = Color.White)
        }
        Text(
            text = "点图片关闭",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.72f),
        )
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
