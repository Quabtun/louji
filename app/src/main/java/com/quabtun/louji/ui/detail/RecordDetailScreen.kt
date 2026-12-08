@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.quabtun.louji.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quabtun.louji.R
import com.quabtun.louji.data.db.RecordWithAttachments
import com.quabtun.louji.model.AttachmentCategory
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import com.quabtun.louji.model.categoryLabel
import com.quabtun.louji.ui.components.ConfirmDialog
import com.quabtun.louji.ui.components.HighlightedFloorRoomRow
import com.quabtun.louji.ui.components.HighlightedLocationBadge
import com.quabtun.louji.ui.components.LedgerRow
import com.quabtun.louji.ui.components.MediaTile
import com.quabtun.louji.ui.components.SectionHeader
import com.quabtun.louji.ui.components.StatusStamp
import com.quabtun.louji.ui.components.TileSegmentedSelector
import com.quabtun.louji.ui.components.TrustListBadge
import com.quabtun.louji.ui.theme.LocalLouJiStatusColors
import com.quabtun.louji.util.canOpenLabel
import com.quabtun.louji.util.doorLabel
import com.quabtun.louji.util.formatFullDateTime
import com.quabtun.louji.util.label
import com.quabtun.louji.util.placeDisplay
import com.quabtun.louji.util.shareText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordDetailScreen(
    viewModel: RecordDetailViewModel,
    recordId: Long,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onArchive: (Boolean) -> Unit,
    onOpenMedia: (Long, Int) -> Unit,
    onOpenMediaScreen: (Long) -> Unit = {},
    onOpenOnMap: (Long) -> Unit = {},
    mediaProToolsEnabled: Boolean = true,
    showEmptyDetailFields: Boolean = true,
    batchAndArchiveEnabled: Boolean = true,
    onOpenAnnotate: (Long) -> Unit,
) {
    val record by viewModel.record.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val statusColors = LocalLouJiStatusColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showPurgeDialog by remember { mutableStateOf(false) }
    var waited by remember { mutableStateOf(false) }

    LaunchedEffect(recordId) {
        viewModel.load(recordId)
        delay(700)
        waited = true
    }

    Scaffold(
        modifier = Modifier.testTag("record_detail").semantics { testTagsAsResourceId = true },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = record?.record?.location ?: "记录",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    record?.let { item ->
                        if (item.record.deletedAt == 0L) {
                            IconButton(
                                onClick = { onEdit(item.record.id) },
                                modifier = Modifier.testTag("detail_edit"),
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = "编辑")
                            }
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                if (item.record.deletedAt > 0L) {
                                    DropdownMenuItem(
                                        text = { Text("恢复") },
                                        onClick = {
                                            menuExpanded = false
                                            viewModel.restore(onRestored = onBack)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text("彻底删除", color = MaterialTheme.colorScheme.error)
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            showPurgeDialog = true
                                        },
                                    )
                                } else {
                                    // Simplified mode has no archived entry point, so archiving
                                    // would strand the record — hide it there too.
                                    if (batchAndArchiveEnabled) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(if (item.record.archived) "取消归档" else "归档")
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onArchive(!item.record.archived)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("复制摘要") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Share, contentDescription = null)
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            clipboard.setText(AnnotatedString(item.shareText()))
                                            scope.launch {
                                                snackbar.showSnackbar("摘要已复制")
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("复制脱敏摘要") },
                                        onClick = {
                                            menuExpanded = false
                                            clipboard.setText(
                                                AnnotatedString(item.desensitisedShareText()),
                                            )
                                            scope.launch {
                                                snackbar.showSnackbar("脱敏摘要已复制")
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "移到回收站",
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            showDeleteDialog = true
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            record == null && !waited -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            record == null -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("记录不存在", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "这条记录可能已经被删除。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = onBack) { Text("返回") }
                }
            }

            else -> {
                val item = record!!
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
                        HeroCard(item = item)
                        if (item.record.deletedAt == 0L) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "名单分类",
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Spacer(Modifier.height(6.dp))
                            val whitelisted = item.record.trustList == TrustList.WHITELIST
                            TileSegmentedSelector(
                                options = listOf(
                                    TrustList.WHITELIST to "白名单",
                                    TrustList.BLACKLIST to "黑名单",
                                ),
                                selected = item.record.trustList,
                                onSelect = { next ->
                                    if (next != item.record.trustList) {
                                        viewModel.setTrustList(next)
                                        scope.launch {
                                            snackbar.showSnackbar(
                                                if (next == TrustList.WHITELIST) {
                                                    "已移入白名单"
                                                } else {
                                                    "已移入黑名单"
                                                },
                                            )
                                        }
                                    }
                                },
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
                                testTagPrefix = "detail_trust_list",
                            )
                        }

                        Spacer(Modifier.height(22.dp))
                        SectionHeader("爬楼与通行")
                        Spacer(Modifier.height(4.dp))
                        LedgerRow(
                            label = "位置",
                            value = item.record.location.ifBlank { "未填写" },
                            valueColor = LocalLouJiStatusColors.current.info,
                        )
                        LedgerRow(
                            label = "楼层 / 房号",
                            value = if (item.record.floor.isBlank() && item.record.roomNo.isBlank()) {
                                "未填写"
                            } else {
                                placeDisplay(item.record.floor, item.record.roomNo)
                            },
                            valueColor = when (item.record.noStairs) {
                                TriState.YES -> LocalLouJiStatusColors.current.noStair
                                else -> LocalLouJiStatusColors.current.stair
                            },
                        )
                        LedgerRow(
                            label = "不用爬楼",
                            value = if (item.record.noStairs == TriState.YES) "是" else "否",
                        )
                        if (showEmptyDetailFields ||
                            item.record.doorIntact != DoorStatus.UNKNOWN
                        ) {
                            LedgerRow(
                                label = "门状态",
                                value = item.record.doorIntact.doorLabel(),
                                valueColor = when (item.record.doorIntact) {
                                    DoorStatus.DAMAGED -> MaterialTheme.colorScheme.error
                                    DoorStatus.NO_DOOR -> LocalLouJiStatusColors.current.info
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                        if (item.record.doorIntact == DoorStatus.INTACT &&
                            (showEmptyDetailFields ||
                                item.record.canOpenFromAbove != DoorOpenOption.UNKNOWN)
                        ) {
                            LedgerRow(
                                label = "开门情况",
                                value = item.record.canOpenFromAbove.canOpenLabel(),
                                valueColor = if (item.record.canOpenFromAbove ==
                                    DoorOpenOption.CANNOT_OPEN
                                ) {
                                    LocalLouJiStatusColors.current.stair
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                        if (showEmptyDetailFields || item.record.climbNote.isNotBlank()) {
                            LedgerRow(
                                label = "爬楼说明",
                                value = item.record.climbNote.ifBlank { "未填写" },
                            )
                        }

                        Spacer(Modifier.height(20.dp))
                        SectionHeader("客户与联系")
                        Spacer(Modifier.height(4.dp))
                        if (showEmptyDetailFields || item.record.gender != Gender.UNKNOWN) {
                            LedgerRow(label = "性别", value = item.record.gender.label())
                        }
                        if (showEmptyDetailFields || item.record.willComeDown != TriState.UNKNOWN) {
                            LedgerRow(
                                label = "会下来拿",
                                value = when (item.record.willComeDown) {
                                    TriState.YES -> "会"
                                    TriState.NO -> "不会"
                                    TriState.UNKNOWN -> "未知"
                                },
                                valueColor = if (item.record.willComeDown == TriState.YES) {
                                    LocalLouJiStatusColors.current.noStair
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                        if (showEmptyDetailFields || item.record.phoneTail.isNotBlank()) {
                            LedgerRow(
                                label = "手机尾号",
                                value = item.record.phoneTail.ifBlank { "未填写" },
                            )
                        }
                        if (item.record.phoneTail.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, item.record.phoneTail)
                                    Toast.makeText(
                                        context,
                                        "已复制尾号：${item.record.phoneTail}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                modifier = Modifier.testTag("detail_copy_phone"),
                                shape = RoundedCornerShape(10.dp),
                            ) { Text("复制尾号") }
                        }

                        // Old records carried their note in personalityNote; show either source.
                        val note = item.record.remark.ifBlank { item.record.personalityNote }
                        Spacer(Modifier.height(20.dp))
                        SectionHeader("备注")
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = note.ifBlank { "还没有备注" },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (note.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )

                        Spacer(Modifier.height(20.dp))
                        SectionHeader("现场（${item.attachments.size}）")
                        Spacer(Modifier.height(10.dp))
                        if (item.attachments.isEmpty()) {
                            Text(
                                text = "还没有现场附件",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            if (mediaProToolsEnabled) {
                                OutlinedButton(
                                    onClick = { onOpenMediaScreen(item.record.id) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detail_media_gallery"),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_gallery),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("汇总查看全部 ${item.attachments.size} 个现场附件")
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                maxItemsInEachRow = 3,
                            ) {
                                item.attachments.forEachIndexed { index, attachment ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        MediaTile(
                                            type = attachment.type,
                                            filePath = attachment.filePath,
                                            thumbPath = attachment.thumbPath,
                                            durationMs = attachment.durationMs,
                                            modifier = Modifier.testTag("media_tile_$index"),
                                            onClick = { onOpenMedia(item.record.id, index) },
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = attachment.category.categoryLabel(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (mediaProToolsEnabled && attachment.type ==
                                                com.quabtun.louji.model.MediaType.IMAGE
                                            ) {
                                                TextButton(
                                                    onClick = { onOpenAnnotate(attachment.id) },
                                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                                        4.dp,
                                                    ),
                                                ) {
                                                    Text(
                                                        "标注",
                                                        style = MaterialTheme.typography.labelSmall,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(24.dp))
                        if (item.record.deletedAt > 0L) {
                            OutlinedButton(
                                onClick = { viewModel.restore(onRestored = onBack) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                            ) { Text("恢复记录") }
                        } else {
                            Button(
                                onClick = { onOpenOnMap(item.record.id) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("detail_open_on_map"),
                                shape = RoundedCornerShape(12.dp),
                            ) { Text("在地图上查看") }
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { onEdit(item.record.id) },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) { Text("编辑记录") }
                        }

                        Spacer(Modifier.height(20.dp))
                        HorizontalDivider(color = LocalLouJiStatusColors.current.rule)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "创建于 ${formatFullDateTime(item.record.createdAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (item.record.updatedAt != item.record.createdAt) {
                            Text(
                                text = "更新于 ${formatFullDateTime(item.record.updatedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        ConfirmDialog(
            title = "移到回收站？",
            text = "记录和它的附件会一起移入回收站，保留 7 天，之后自动彻底删除。",
            confirmLabel = "移到回收站",
            destructive = false,
            onConfirm = {
                showDeleteDialog = false
                viewModel.trash(onTrashed = onBack)
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
    if (showPurgeDialog) {
        ConfirmDialog(
            title = "彻底删除这条记录？",
            text = "记录和它的附件会立即删除，无法恢复。",
            confirmLabel = "彻底删除",
            destructive = true,
            onConfirm = {
                showPurgeDialog = false
                viewModel.purge(onPurged = onBack)
            },
            onDismiss = { showPurgeDialog = false },
        )
    }
}

@Composable
private fun HeroCard(item: RecordWithAttachments) {
    val record = item.record
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusStamp(noStairs = record.noStairs, compact = false)
                TrustListBadge(trustList = record.trustList)
            }
            Spacer(Modifier.height(10.dp))
            HighlightedLocationBadge(location = record.location, prominent = true)
            Spacer(Modifier.height(10.dp))
            HighlightedFloorRoomRow(
                floor = record.floor,
                roomNo = record.roomNo,
                noStairs = record.noStairs,
                prominent = true,
            )
        }
    }
}

private fun RecordWithAttachments.desensitisedShareText(): String {
    val record = this.record
    return buildString {
        appendLine("【用户记录表】${record.location}")
        if (record.floor.isNotBlank()) appendLine("楼层：${record.floor}")
        appendLine(
            "爬楼：" + if (record.noStairs == TriState.YES) "免爬" else "要爬",
        )
        if (record.climbNote.isNotBlank()) appendLine("说明：${record.climbNote}")
        appendLine("（已隐去手机尾号与房号）")
    }.trim()
}

private fun copyToClipboard(context: Context, value: String) {
    runCatching {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("louji", value))
    }
}
