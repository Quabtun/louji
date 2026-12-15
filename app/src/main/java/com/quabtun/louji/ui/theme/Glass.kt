package com.quabtun.louji.ui.theme

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * macOS Sequoia / Liquid Glass vibrancy tokens.
 *
 * 全部玻璃色彩集中在此文件与 Theme.kt —— 页面文件严禁出现 Color.White / Color.Black / Color(0x...)，
 * 一律通过 [LocalLouJiGlassColors] 与 Material 语义色取值；亮/暗双主题各自成对提供。
 *
 * 立体质感由四层叠加构成（不使用霓虹渐变或装饰性光晕）：
 * 1) 半透明磨砂玻璃层（[surfaceFill] / [elevatedFill] / [recessedFill]）；
 * 2) 1dp 垂直渐变镜面高光顶边（[rimTop] → [rimBottom]，Specular Rim）；
 * 3) 极轻内部顶光晕（[innerSheenTop] → 透明，Inner Top Sheen）；
 * 4) 柔和环境影（Surface shadowElevation，带偏移与柔化模糊）。
 */
@Immutable
data class LouJiGlassColors(
    /** 背景柔和垂直渐变画布（顶部 → 底部）。 */
    val canvasTop: Color,
    val canvasBottom: Color,
    /** 极轻环境漫反射柔光球（透明度 0.06..0.10，禁止艳俗霓虹）。 */
    val ambientPrimary: Color,
    val ambientCool: Color,
    /** 常规玻璃卡片填充。 */
    val surfaceFill: Color,
    /** 悬浮栏 / 弹窗 / 地图控件玻璃填充。 */
    val elevatedFill: Color,
    /** 分段控件凹槽 / 输入槽。 */
    val recessedFill: Color,
    /** 1dp 镜面高光顶边。 */
    val rimTop: Color,
    /** 1dp 底部收边。 */
    val rimBottom: Color,
    /** 顶部轻柔反光晕。 */
    val innerSheenTop: Color,
    /** 0.5dp macOS 发丝分割线。 */
    val hairline: Color,
    /** 底栏选中玻璃胶囊填充。 */
    val dockActiveFill: Color,
    /** 底栏选中胶囊细边。 */
    val dockActiveBorder: Color,
    /** 开关滑块色：亮/暗主题下选中与未选中均需清晰高对比。 */
    val switchThumb: Color,
    /** 开关未选中轨道色：避免与暗色背景/凹槽糊成一片。 */
    val switchUncheckedTrack: Color,
    /** 柔和环境影（大范围、低透明度）。 */
    val shadowAmbient: Color,
    /** 柔和投影（小范围、高透明度）。 */
    val shadowSpot: Color,
)

val LightGlassColors = LouJiGlassColors(
    canvasTop = Color(0xFFF3F6FB),
    canvasBottom = Color(0xFFE9EEF6),
    ambientPrimary = ActionAmber.copy(alpha = 0.07f),
    ambientCool = InfoBlue.copy(alpha = 0.06f),
    surfaceFill = Color(0xFFFFFFFF).copy(alpha = 0.82f),
    elevatedFill = Color(0xFFFFFFFF).copy(alpha = 0.88f),
    recessedFill = Color(0xFFE5EAF3).copy(alpha = 0.68f),
    rimTop = Color(0xFFFFFFFF).copy(alpha = 0.92f),
    rimBottom = Color(0xFF94A3B8).copy(alpha = 0.22f),
    innerSheenTop = Color(0xFFFFFFFF).copy(alpha = 0.36f),
    hairline = Color(0xFF0F172A).copy(alpha = 0.08f),
    dockActiveFill = ActionAmber.copy(alpha = 0.20f),
    dockActiveBorder = ActionAmberLightText.copy(alpha = 0.38f),
    switchThumb = Color(0xFFFFFFFF),
    switchUncheckedTrack = Color(0xFFDCE3EE).copy(alpha = 0.85f),
    shadowAmbient = Color(0xFF0F172A).copy(alpha = 0.08f),
    shadowSpot = Color(0xFF0F172A).copy(alpha = 0.14f),
)

val DarkGlassColors = LouJiGlassColors(
    canvasTop = Color(0xFF10151F),
    canvasBottom = Color(0xFF0A0E16),
    ambientPrimary = ActionAmberDarkText.copy(alpha = 0.07f),
    ambientCool = InfoBlueNight.copy(alpha = 0.08f),
    surfaceFill = Color(0xFF171E2C).copy(alpha = 0.78f),
    elevatedFill = Color(0xFF1B2333).copy(alpha = 0.84f),
    recessedFill = Color(0xFF0E1420).copy(alpha = 0.72f),
    rimTop = Color(0xFFFFFFFF).copy(alpha = 0.22f),
    rimBottom = Color(0xFFFFFFFF).copy(alpha = 0.06f),
    innerSheenTop = Color(0xFFFFFFFF).copy(alpha = 0.06f),
    hairline = Color(0xFFF1F5F9).copy(alpha = 0.10f),
    dockActiveFill = ActionAmberDarkText.copy(alpha = 0.22f),
    dockActiveBorder = ActionAmberDarkText.copy(alpha = 0.36f),
    switchThumb = Color(0xFFF8FAFC),
    switchUncheckedTrack = Color(0xFF334155).copy(alpha = 0.82f),
    shadowAmbient = Color(0xFF000000).copy(alpha = 0.36f),
    shadowSpot = Color(0xFF000000).copy(alpha = 0.48f),
)

val LocalLouJiGlassColors = staticCompositionLocalOf { LightGlassColors }

/** 玻璃卡片默认圆角（macOS 系统设置分组卡）。 */
private val GlassCardShape = RoundedCornerShape(18.dp)

/**
 * 冷珠光 / 深石板渐变画布 + 顶部两处极柔和环境漫反射光斑。
 *
 * 性能安全：`Modifier.blur` 仅用于底层**非交互**光斑，且加 Android 12+ 守卫；
 * Android 7–11 直接以径向渐变绘制，零额外开销。
 * 严禁对交互卡片、列表文字或地图 MapView/TextureMapView 加 blur。
 */
@Composable
fun LouJiGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val glass = LocalLouJiGlassColors.current
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(glass.canvasTop, glass.canvasBottom))),
    ) {
        // 环境漫反射光斑（纯装饰底层，无交互、无文字）。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (canBlur) Modifier.blur(64.dp) else Modifier)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(glass.ambientPrimary, Color.Transparent),
                            center = androidx.compose.ui.geometry.Offset(size.width * 0.18f, size.height * 0.10f),
                            radius = size.minDimension * 0.55f,
                        ),
                        radius = size.minDimension * 0.55f,
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.18f, size.height * 0.10f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(glass.ambientCool, Color.Transparent),
                            center = androidx.compose.ui.geometry.Offset(size.width * 0.88f, size.height * 0.06f),
                            radius = size.minDimension * 0.42f,
                        ),
                        radius = size.minDimension * 0.42f,
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.88f, size.height * 0.06f),
                    )
                },
        )
        content()
    }
}

/**
 * 半透明磨砂玻璃卡片：Surface（零 tonal 抬升）+ 垂直渐变镜面顶边 + 内部顶部反光层 + 柔和环境影。
 * @param elevated 悬浮层（弹窗 / 顶栏 / 搜索槽）用更高的填充不透明度与阴影。
 * @param borderAccent 语义边色（如黑名单红、雷区），缺省用玻璃底部收边。
 */
@Composable
fun LouJiGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = GlassCardShape,
    elevated: Boolean = false,
    borderAccent: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalLouJiGlassColors.current
    val fill = if (elevated) glass.elevatedFill else glass.surfaceFill
    val elevation = if (elevated) 8.dp else 2.dp
    val rim = Brush.verticalGradient(
        listOf(glass.rimTop, borderAccent ?: glass.rimBottom),
    )
    // 柔和阴影改为 Modifier.shadow（ambientColor/spotColor），避免 Surface 默认黑影在浅色玻璃下透灰。
    val shadowModifier = if (elevation > 0.dp) {
        Modifier.shadow(
            elevation = elevation,
            shape = shape,
            clip = false,
            ambientColor = glass.shadowAmbient,
            spotColor = glass.shadowSpot,
        )
    } else {
        Modifier
    }
    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .border(1.dp, rim, shape)
                .background(
                    brush = Brush.verticalGradient(
                        listOf(glass.innerSheenTop, Color.Transparent),
                        startY = 0f,
                        endY = 120f,
                    ),
                    shape = shape,
                ),
            content = content,
        )
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.then(shadowModifier),
            shape = shape,
            color = fill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            content = body,
        )
    } else {
        Surface(
            modifier = modifier.then(shadowModifier),
            shape = shape,
            color = fill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            content = body,
        )
    }
}

/**
 * 紧凑玻璃胶囊：顶部按钮、计数胶囊、地图控件与悬浮提示条。
 * @param tint 需要染色（如琥珀行动）时传入；缺省用玻璃浮层填充。
 */
@Composable
fun LouJiGlassPill(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(999.dp),
    elevated: Boolean = true,
    tint: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val glass = LocalLouJiGlassColors.current
    val fill = tint ?: if (elevated) glass.elevatedFill else glass.surfaceFill
    val elevation = if (elevated) 6.dp else 0.dp
    val rim = Brush.verticalGradient(listOf(glass.rimTop, glass.rimBottom))
    val shadowModifier = if (elevation > 0.dp) {
        Modifier.shadow(
            elevation = elevation,
            shape = shape,
            clip = false,
            ambientColor = glass.shadowAmbient,
            spotColor = glass.shadowSpot,
        )
    } else {
        Modifier
    }
    val body: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .border(1.dp, rim, shape)
                .background(
                    brush = Brush.verticalGradient(
                        listOf(glass.innerSheenTop, Color.Transparent),
                        startY = 0f,
                        endY = 80f,
                    ),
                    shape = shape,
                ),
            content = content,
        )
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.then(shadowModifier),
            shape = shape,
            color = fill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            content = body,
        )
    } else {
        Surface(
            modifier = modifier.then(shadowModifier),
            shape = shape,
            color = fill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            content = body,
        )
    }
}

/** 0.5dp macOS 发丝分割线；有图标行用 56dp 缩进，无图标行用 16dp。 */
@Composable
fun LouJiGlassHairline(
    modifier: Modifier = Modifier,
    startIndent: Dp = 0.dp,
) {
    HorizontalDivider(
        modifier = modifier.padding(start = startIndent),
        thickness = 0.5.dp,
        color = LocalLouJiGlassColors.current.hairline,
    )
}

/** macOS 系统设置风格 30dp 圆角方形柔底图标徽标。 */
@Composable
fun LouJiSquircleIconBadge(
    @DrawableRes iconRes: Int,
    tint: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(30.dp),
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = tint,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint),
            )
        }
    }
}

/**
 * 柔和 macOS 风格开关色：选中轨道用语义绿/琥珀，选中滑块用高对比面色。
 * 彻底替换刺眼的亮黄轨道 + 黑圆点默认外观。
 */
@Composable
fun louJiSwitchColors(): SwitchColors {
    val glass = LocalLouJiGlassColors.current
    val status = LocalLouJiStatusColors.current
    return SwitchDefaults.colors(
        checkedThumbColor = glass.switchThumb,
        checkedTrackColor = status.noStair,
        checkedBorderColor = status.noStair,
        uncheckedThumbColor = glass.switchThumb,
        uncheckedTrackColor = glass.switchUncheckedTrack,
        uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    )
}
