package com.quabtun.louji.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.quabtun.louji.R
import com.quabtun.louji.model.MediaType
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import com.quabtun.louji.ui.theme.LocalLouJiGlassColors
import com.quabtun.louji.ui.theme.LocalLouJiStatusColors
import com.quabtun.louji.ui.theme.LouJiLottieIcon
import com.quabtun.louji.ui.theme.LouJiMotion
import com.quabtun.louji.ui.theme.StampShape
import com.quabtun.louji.ui.theme.TabularNumbers
import com.quabtun.louji.ui.theme.pressScale
import com.quabtun.louji.util.floorDisplay
import java.io.File

/** Keeps long forms readable on tablets and landscape without stretching the phone layout. */
@Composable
fun ContentColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth(),
            content = content,
        )
    }
}

@Composable
fun StatusStamp(
    noStairs: TriState,
    modifier: Modifier = Modifier,
    compact: Boolean = true,
) {
    val status = LocalLouJiStatusColors.current
    val background: Color
    val foreground: Color
    val label: String
    val icon: Painter?
    when (noStairs) {
        TriState.YES -> {
            background = status.noStairContainer
            foreground = status.onNoStairContainer
            label = if (compact) "免爬" else "不用爬楼"
            icon = null
        }
        TriState.NO, TriState.UNKNOWN -> {
            background = status.stairContainer
            foreground = status.onStairContainer
            label = if (compact) "要爬" else "要爬楼"
            icon = painterResource(R.drawable.ic_stairs)
        }
    }
    Surface(
        modifier = modifier,
        color = background,
        contentColor = foreground,
        shape = StampShape,
        border = BorderStroke(1.5.dp, foreground.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            } else if (noStairs == TriState.YES) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun ClimbDecisionSelector(
    selected: TriState,
    onSelect: (TriState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "这单要爬楼吗？",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DecisionOption(
                label = "不用爬楼",
                caption = "省一趟",
                selected = selected == TriState.YES,
                accent = LocalLouJiStatusColors.current.noStair,
                container = LocalLouJiStatusColors.current.noStairContainer,
                onContainer = LocalLouJiStatusColors.current.onNoStairContainer,
                modifier = Modifier.weight(1f),
                testTag = "decision_no_stairs",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSelect(TriState.YES)
                },
            )
            DecisionOption(
                label = "要爬楼",
                caption = "带好门禁",
                selected = selected != TriState.YES,
                accent = LocalLouJiStatusColors.current.stair,
                container = LocalLouJiStatusColors.current.stairContainer,
                onContainer = LocalLouJiStatusColors.current.onStairContainer,
                modifier = Modifier.weight(1f),
                testTag = "decision_stairs",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSelect(TriState.NO)
                },
            )
        }
    }
}

@Composable
private fun DecisionOption(
    label: String,
    caption: String,
    selected: Boolean,
    accent: Color,
    container: Color,
    onContainer: Color,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .heightIn(min = 74.dp)
            .clip(shape)
            .testTag(testTag)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        color = if (selected) container else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) onContainer else MaterialTheme.colorScheme.onSurface,
        shape = shape,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) onContainer.copy(alpha = 0.78f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun LouJiFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalLouJiGlassColors.current
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = glass.rimBottom,
            selectedBorderColor = glass.dockActiveBorder,
            borderWidth = 0.8.dp,
            selectedBorderWidth = 1.dp,
        ),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = glass.surfaceFill,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = glass.dockActiveFill,
            selectedLabelColor = MaterialTheme.colorScheme.primary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.primary,
            selectedTrailingIconColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@Composable
fun TriStateSelector(
    label: String,
    value: TriState,
    onSelect: (TriState) -> Unit,
    modifier: Modifier = Modifier,
    yesLabel: String = "是",
    noLabel: String = "否",
    unknownLabel: String = "未知",
    supportingText: String? = null,
    testTagPrefix: String? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
        )
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                TriState.YES to yesLabel,
                TriState.NO to noLabel,
                TriState.UNKNOWN to unknownLabel,
            ).forEach { (state, text) ->
                LouJiFilterChip(
                    selected = value == state,
                    onClick = { onSelect(state) },
                    label = { Text(text) },
                    modifier = if (testTagPrefix != null) {
                        Modifier.testTag(
                            "${testTagPrefix}_" + when (state) {
                                TriState.YES -> "yes"
                                TriState.NO -> "no"
                                TriState.UNKNOWN -> "unknown"
                            },
                        )
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    // macOS 系统设置风格组头：无粗色条、无长横线，靠字重与字距分层。
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 4.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.4.sp),
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun LedgerRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            modifier = Modifier.width(104.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.Top,
        ) {
            if (icon != null) {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(16.dp),
                    tint = valueColor,
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = valueColor,
            )
        }
    }
}

@Composable
fun MediaTile(
    type: MediaType,
    filePath: String,
    thumbPath: String?,
    durationMs: Long,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val model = thumbPath
        ?.takeIf { File(it).isFile }
        ?: filePath.takeIf { type == MediaType.IMAGE }
    Box(
        modifier = modifier
            .size(92.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        if (model != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(model))
                    .crossfade(true)
                    .build(),
                contentDescription = if (type == MediaType.VIDEO) "视频" else "照片",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                painter = painterResource(
                    if (type == MediaType.VIDEO) R.drawable.ic_video else R.drawable.ic_gallery,
                ),
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(28.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (type == MediaType.VIDEO) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp)
                    .background(Color.Black.copy(alpha = 0.48f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = com.quabtun.louji.util.formatDuration(durationMs),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .background(Color.Black.copy(alpha = 0.58f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
            )
        }
        if (onRemove != null) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(30.dp)
                    .background(Color.Black.copy(alpha = 0.52f), RoundedCornerShape(15.dp)),
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "移除附件",
                    tint = Color.White,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: Painter? = painterResource(R.drawable.ic_stairs),
    action: (@Composable () -> Unit)? = null,
    lottieRes: Int? = null,
) {
    ModernEmptyState(
        title = title,
        body = body,
        modifier = modifier,
        icon = icon,
        action = action,
        lottieRes = lottieRes,
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    color = if (destructive) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
fun ThinRule(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        color = LocalLouJiStatusColors.current.rule,
    )
}

@Composable
fun UnknownHint(text: String = "未填写") {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun WarnIcon(description: String = "注意") {
    Icon(
        Icons.Filled.Warning,
        contentDescription = description,
        tint = MaterialTheme.colorScheme.error,
    )
}

@Composable
fun InfoIcon(description: String = "说明") {
    Icon(
        Icons.Filled.Info,
        contentDescription = description,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ---------------------------------------------------------------------------
// 2.0 shared components — compact facts, copyable codes, tile selectors.
// ---------------------------------------------------------------------------

enum class PillTone { PASS, CLIMB, DANGER, INFO, NEUTRAL }

private data class PillColors(val fg: Color, val bg: Color, val border: Color)

@Composable
private fun pillColors(tone: PillTone): PillColors {
    val s = LocalLouJiStatusColors.current
    return when (tone) {
        PillTone.PASS -> PillColors(s.noStair, s.noStairContainer, s.noStair.copy(alpha = 0.35f))
        PillTone.CLIMB -> PillColors(s.stair, s.stairContainer, s.stair.copy(alpha = 0.35f))
        PillTone.DANGER -> PillColors(s.danger, s.dangerContainer, s.danger.copy(alpha = 0.35f))
        PillTone.INFO -> PillColors(s.info, s.infoContainer, s.info.copy(alpha = 0.35f))
        PillTone.NEUTRAL -> PillColors(
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

/** Compact structured fact: icon + short label, replaces long plain-text lines. */
@Composable
fun SemanticPill(
    text: String,
    tone: PillTone = PillTone.NEUTRAL,
    modifier: Modifier = Modifier,
    iconRes: Int? = null,
) {
    val colors = pillColors(tone)
    Surface(
        modifier = modifier,
        color = colors.bg,
        contentColor = colors.fg,
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(1.dp, colors.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (iconRes != null) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

/** Access-code badge: tap to copy, with haptic feedback and a snackbar hint. */
@Composable
fun CopyableCodeBadge(
    code: String,
    modifier: Modifier = Modifier,
    onCopied: (() -> Unit)? = null,
) {
    val colors = pillColors(PillTone.INFO)
    val haptics = LocalHapticFeedback.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    // 复制成功后短暂切换绿勾，让骑手一眼确认门禁密码已复制。
    var showCopied by remember { mutableStateOf(false) }
    LaunchedEffect(showCopied) {
        if (showCopied) {
            delay(900)
            showCopied = false
        }
    }
    Surface(
        modifier = modifier
            .pressScale(pressedScale = 0.95f)
            .clip(RoundedCornerShape(7.dp))
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(code))
                showCopied = true
                onCopied?.invoke()
            }
            .testTag("access_code_badge"),
        color = colors.bg,
        contentColor = colors.fg,
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(1.dp, colors.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AnimatedContent(
                targetState = showCopied,
                transitionSpec = {
                    (fadeIn(tween(LouJiMotion.FAST_MS)) togetherWith fadeOut(tween(LouJiMotion.FAST_MS)))
                },
                label = "accessCodeFeedback",
            ) { copied ->
                if (copied) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = "已复制",
                        modifier = Modifier.size(13.dp),
                        tint = LocalLouJiStatusColors.current.noStair,
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_key),
                        contentDescription = "门禁密码，点击复制",
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            Text(
                text = "#$code",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Large, glove-friendly segmented selector used for decisions and enum fields. */
@Composable
fun <T> TileSegmentedSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String? = null,
    columns: Int = 0,
    selectedContainerColor: Color? = null,
    selectedContentColor: Color? = null,
    selectedBorderColor: Color? = null,
) {
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(LocalLouJiGlassColors.current.recessedFill, shape)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val rows = if (columns > 0) options.chunked(columns) else listOf(options)
        rows.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                row.forEach { (value, label) ->
                    val isSelected = value == selected
                    // 选中态颜色平滑过渡（120ms，零硬编码色值）。
                    val container by animateColorAsState(
                        targetValue = if (isSelected) {
                            selectedContainerColor ?: LocalLouJiGlassColors.current.elevatedFill
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(LouJiMotion.FAST_MS),
                        label = "tileContainer",
                    )
                    val content by animateColorAsState(
                        targetValue = if (isSelected) {
                            selectedContentColor ?: MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(LouJiMotion.FAST_MS),
                        label = "tileContent",
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            selectedBorderColor
                                ?: MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(LouJiMotion.FAST_MS),
                        label = "tileBorder",
                    )
                    val itemSource = remember { MutableInteractionSource() }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .pressScale(pressedScale = 0.98f, interactionSource = itemSource)
                            .testTag(
                                if (testTagPrefix != null) {
                                    "${testTagPrefix}_${options.indexOfFirst { it.first == value }}"
                                } else {
                                    "tile_${options.indexOfFirst { it.first == value }}"
                                },
                            )
                            .selectable(
                                selected = isSelected,
                                interactionSource = itemSource,
                                indication = null,
                                role = Role.RadioButton,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSelect(value)
                                },
                            ),
                        color = container,
                        contentColor = content,
                        shape = RoundedCornerShape(9.dp),
                        border = if (isSelected) {
                            BorderStroke(1.dp, borderColor)
                        } else {
                            null
                        },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        }
                    }
                }
                if (columns > 0 && row.size < columns) {
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * Compact attribute row: a quiet label on the left and a small segmented capsule on the right.
 * Kept deliberately shorter than [TileSegmentedSelector] so several attributes can share one
 * card without the form turning into a stack of full-width buttons. At 2.0× font the label moves
 * above the capsule so three options never collapse into ellipses.
 */
@Composable
fun <T> CompactSegmentedRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String? = null,
    selectedContainerColor: Color? = null,
    selectedContentColor: Color? = null,
    selectedBorderColor: Color? = null,
) {
    val largeFont = LocalDensity.current.fontScale >= 1.5f
    if (largeFont) {
        Column(modifier = modifier.fillMaxWidth().heightIn(min = 40.dp)) {
            CompactAttributeLabel(label)
            Spacer(Modifier.height(2.dp))
            CompactSegmentedOptions(
                options = options,
                selected = selected,
                onSelect = onSelect,
                testTagPrefix = testTagPrefix,
                selectedContainerColor = selectedContainerColor,
                selectedContentColor = selectedContentColor,
                selectedBorderColor = selectedBorderColor,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth().heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompactAttributeLabel(label, Modifier.widthIn(min = 68.dp))
            Spacer(Modifier.width(10.dp))
            CompactSegmentedOptions(
                options = options,
                selected = selected,
                onSelect = onSelect,
                testTagPrefix = testTagPrefix,
                selectedContainerColor = selectedContainerColor,
                selectedContentColor = selectedContentColor,
                selectedBorderColor = selectedBorderColor,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CompactAttributeLabel(label: String, modifier: Modifier = Modifier) {
    Text(
        text = label,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun <T> CompactSegmentedOptions(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    testTagPrefix: String?,
    selectedContainerColor: Color?,
    selectedContentColor: Color?,
    selectedBorderColor: Color?,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .background(
                LocalLouJiGlassColors.current.recessedFill,
                RoundedCornerShape(10.dp),
            )
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { index, (value, text) ->
            val isSelected = value == selected
            // 选中态颜色平滑过渡（120ms，零硬编码色值）。
            val container by animateColorAsState(
                targetValue = if (isSelected) {
                    selectedContainerColor ?: LocalLouJiGlassColors.current.elevatedFill
                } else {
                    Color.Transparent
                },
                animationSpec = tween(LouJiMotion.FAST_MS),
                label = "compactContainer",
            )
            val content by animateColorAsState(
                targetValue = if (isSelected) {
                    selectedContentColor ?: MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = tween(LouJiMotion.FAST_MS),
                label = "compactContent",
            )
            val border by animateColorAsState(
                targetValue = if (isSelected) {
                    selectedBorderColor ?: MaterialTheme.colorScheme.outline
                } else {
                    Color.Transparent
                },
                animationSpec = tween(LouJiMotion.FAST_MS),
                label = "compactBorder",
            )
            val itemSource = remember { MutableInteractionSource() }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 34.dp)
                    .pressScale(pressedScale = 0.98f, interactionSource = itemSource)
                    .testTag(
                        if (testTagPrefix != null) {
                            "${testTagPrefix}_$index"
                        } else {
                            "compact_${index}"
                        },
                    )
                    .selectable(
                        selected = isSelected,
                        interactionSource = itemSource,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSelect(value)
                        },
                    ),
                color = container,
                contentColor = content,
                shape = RoundedCornerShape(8.dp),
                border = if (isSelected) {
                    BorderStroke(1.dp, border)
                } else {
                    null
                },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Medium
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Soft double-ring empty state that never uses a mint block on amber. */
@Composable
fun ModernEmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: Painter? = painterResource(R.drawable.ic_stairs),
    action: (@Composable () -> Unit)? = null,
    lottieRes: Int? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null || lottieRes != null) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(MaterialTheme.colorScheme.surface, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (lottieRes != null) {
                        // 离线 Lottie 空态：主题着色 + 单次播放 + 减弱动画定格终态。
                        LouJiLottieIcon(
                            rawRes = lottieRes,
                            tintColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp),
                            iterations = 1,
                            fallbackPainter = icon,
                        )
                    } else if (icon != null) {
                        Icon(
                            painter = icon,
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            action()
        }
    }
}

/** Coral risk banner used for warning records and door faults. */
@Composable
fun RiskBanner(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    val s = LocalLouJiStatusColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = s.dangerContainer,
        contentColor = s.onDangerContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, s.danger.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_warning),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = s.danger,
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(2.dp))
                Text(text = body, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Blue tip banner used for building-profile matches. */
@Composable
fun InfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val s = LocalLouJiStatusColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = s.infoContainer,
        contentColor = s.onInfoContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, s.info.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_building),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = s.info,
            )
            Text(
                text = text,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction, contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp)) {
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Trust list + scan-first highlighting primitives (stage 2).
// ---------------------------------------------------------------------------

/** Compact white/black list marker: emerald for the whitelist, danger red otherwise. */
@Composable
fun TrustListBadge(
    trustList: TrustList,
    modifier: Modifier = Modifier,
) {
    val status = LocalLouJiStatusColors.current
    val whitelisted = trustList == TrustList.WHITELIST
    Surface(
        modifier = modifier,
        color = if (whitelisted) status.noStairContainer else status.dangerContainer,
        contentColor = if (whitelisted) status.onNoStairContainer else status.onDangerContainer,
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(
            1.dp,
            if (whitelisted) {
                status.noStair.copy(alpha = 0.35f)
            } else {
                status.danger.copy(alpha = 0.45f)
            },
        ),
    ) {
        Text(
            text = if (whitelisted) "白名单" else "黑名单",
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** Two-position ledger switcher; the selected side carries the semantic container color. */
@Composable
fun TrustListSegmentedSwitcher(
    selected: TrustList,
    whitelistCount: Int,
    blacklistCount: Int,
    onSelect: (TrustList) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                LocalLouJiGlassColors.current.recessedFill,
                RoundedCornerShape(14.dp),
            )
            .border(
                0.5.dp,
                LocalLouJiGlassColors.current.rimBottom,
                RoundedCornerShape(14.dp),
            )
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TrustListSwitcherOption(
            trustList = TrustList.WHITELIST,
            label = "白名单",
            count = whitelistCount,
            selected = selected == TrustList.WHITELIST,
            onSelect = onSelect,
            modifier = Modifier.weight(1f),
        )
        TrustListSwitcherOption(
            trustList = TrustList.BLACKLIST,
            label = "黑名单",
            count = blacklistCount,
            selected = selected == TrustList.BLACKLIST,
            onSelect = onSelect,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TrustListSwitcherOption(
    trustList: TrustList,
    label: String,
    count: Int,
    selected: Boolean,
    onSelect: (TrustList) -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = LocalLouJiStatusColors.current
    val glass = LocalLouJiGlassColors.current
    val haptics = LocalHapticFeedback.current
    val whitelisted = trustList == TrustList.WHITELIST
    val accent = if (whitelisted) status.noStair else status.danger
    // 选中态：macOS 亮面玻璃滑块（浅色近纯白、深色抬升石板）+ 细语义边框。
    val animatedContainer by animateColorAsState(
        targetValue = if (selected) glass.elevatedFill else Color.Transparent,
        animationSpec = tween(LouJiMotion.FAST_MS),
        label = "trustContainer",
    )
    val animatedContent by animateColorAsState(
        targetValue = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(LouJiMotion.FAST_MS),
        label = "trustContent",
    )
    val itemSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale(pressedScale = 0.98f, interactionSource = itemSource)
            .testTag("trust_tab_${trustList.name}")
            .selectable(
                selected = selected,
                interactionSource = itemSource,
                indication = null,
                role = Role.RadioButton,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSelect(trustList)
                },
            ),
        color = animatedContainer,
        contentColor = animatedContent,
        shape = RoundedCornerShape(11.dp),
        tonalElevation = 0.dp,
        shadowElevation = if (selected) 2.dp else 0.dp,
        border = if (selected) {
            BorderStroke(
                1.dp,
                accent.copy(alpha = if (whitelisted) 0.42f else 0.48f),
            )
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFeatureSettings = TabularNumbers.fontFeatureSettings,
                ),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** Information-blue badge that makes the building name the first thing the eye lands on. */
@Composable
fun HighlightedLocationBadge(
    location: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
) {
    val status = LocalLouJiStatusColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = status.infoContainer,
        contentColor = status.onInfoContainer,
        border = BorderStroke(1.dp, status.info.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_pin),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = status.info,
            )
            Text(
                text = location.ifBlank { "未填写" },
                style = if (prominent) {
                    MaterialTheme.typography.titleLarge
                } else {
                    MaterialTheme.typography.titleMedium
                },
                fontWeight = FontWeight.Bold,
                color = status.onInfoContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Floor plate + room number. The floor badge inherits the climb decision color; the room number
 * stays in ink so the two read as one address line. The room number shrinks with ellipsis instead
 * of clipping at 2.0× fonts.
 */
@Composable
fun HighlightedFloorRoomRow(
    floor: String,
    roomNo: String,
    noStairs: TriState,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    showFloor: Boolean = true,
) {
    if (!showFloor) {
        // 主页记录表只显示房号：绝不回退显示「4F」，未填就明确提示未填房号。
        if (roomNo.isBlank()) {
            Text(
                text = "未填房号",
                modifier = modifier,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = roomNo,
                modifier = modifier,
                style = (if (prominent) {
                    MaterialTheme.typography.displaySmall
                } else {
                    MaterialTheme.typography.headlineSmall
                }).copy(fontFeatureSettings = TabularNumbers.fontFeatureSettings),
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    if (floor.isBlank() && roomNo.isBlank()) {
        Text(
            text = "楼层 / 房号未填",
            modifier = modifier,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val status = LocalLouJiStatusColors.current
    val floorContainer: Color
    val floorContent: Color
    val floorBorder: Color
    when (noStairs) {
        TriState.NO, TriState.UNKNOWN -> {
            floorContainer = status.stairContainer
            floorContent = status.onStairContainer
            floorBorder = status.stair.copy(alpha = 0.55f)
        }
        TriState.YES -> {
            floorContainer = status.noStairContainer
            floorContent = status.onNoStairContainer
            floorBorder = status.noStair.copy(alpha = 0.45f)
        }
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (floor.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = floorContainer,
                contentColor = floorContent,
                border = BorderStroke(1.5.dp, floorBorder),
            ) {
                Text(
                    text = floorDisplay(floor),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = (if (prominent) {
                        MaterialTheme.typography.headlineMedium
                    } else {
                        MaterialTheme.typography.titleLarge
                    }).copy(fontFeatureSettings = TabularNumbers.fontFeatureSettings),
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
            }
        }
        if (roomNo.isNotBlank()) {
            Text(
                text = roomNo,
                modifier = Modifier.weight(1f, fill = false),
                style = (if (prominent) {
                    MaterialTheme.typography.displaySmall
                } else {
                    MaterialTheme.typography.headlineSmall
                }).copy(fontFeatureSettings = TabularNumbers.fontFeatureSettings),
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
