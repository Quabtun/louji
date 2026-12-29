package com.quabtun.louji.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import com.valentinilk.shimmer.Shimmer
import com.valentinilk.shimmer.ShimmerBounds
import com.valentinilk.shimmer.ShimmerTheme
import com.valentinilk.shimmer.rememberShimmer
import com.valentinilk.shimmer.shimmer
import androidx.compose.ui.graphics.BlendMode

/**
 * 统一动效时长阶梯（Operate 模式：快、准、克制、零阻断）。
 * 常规微交互 120ms / 状态切换 220ms / 页面浮层 300ms，禁止 > 400ms 与弹性过冲。
 */
object LouJiMotion {
    const val FAST_MS = 120
    const val NORMAL_MS = 220
    const val EMPHASIS_MS = 300

    /** 无回弹弹簧：状态数值切换（如缩放）用，绝不产生过冲。 */
    val CrispSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    /** 自然减速曲线：淡入与位移进入。 */
    val EnterEasing = LinearOutSlowInEasing

    /** 加速退出：淡出与位移退出。 */
    val ExitEasing = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** 展开/出现过渡；减弱动画时退化为极短淡入（80ms）。 */
    fun expandEnter(reducedMotion: Boolean): EnterTransition =
        if (reducedMotion) {
            fadeIn(tween(80, easing = LinearEasing))
        } else {
            fadeIn(tween(NORMAL_MS, easing = EnterEasing)) +
                expandVertically(
                    animationSpec = tween(NORMAL_MS, easing = EnterEasing),
                    expandFrom = Alignment.Top,
                )
        }

    /** 收起/退出过渡；减弱动画时退化为极短淡出（60ms）。 */
    fun collapseExit(reducedMotion: Boolean): ExitTransition =
        if (reducedMotion) {
            fadeOut(tween(60, easing = LinearEasing))
        } else {
            fadeOut(tween(FAST_MS, easing = ExitEasing)) +
                shrinkVertically(
                    animationSpec = tween(FAST_MS, easing = ExitEasing),
                    shrinkTowards = Alignment.Top,
                )
        }
}

/** 系统「移除动画」门禁：`ANIMATOR_DURATION_SCALE == 0` 时视为开启。 */
fun isSystemReducedMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
}.getOrDefault(false)

/** 系统「移除动画」开关的 CompositionLocal 注入（`LouJiTheme` 统一提供）。 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * 触感按压微缩放：只通过 graphicsLayer 缩放（零重排），不拦截任何点击/选择事件。
 * @param interactionSource 外层 clickable/selectable 使用的同一交互源；
 *   缺省时用**被动** pointerInput 在 [PointerEventPass.Initial] 监听按压（绝不 consume）。
 * 减弱动画开启时恒定 1f（零位移）。
 */
fun Modifier.pressScale(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    interactionSource: MutableInteractionSource? = null,
): Modifier = composed {
    if (!enabled || LocalReducedMotion.current) return@composed this
    // 无外部交互源时绝不自建孤儿 MutableInteractionSource（那样永远收不到按压事件）；
    // 改用 Initial 阶段的被动监听：只读 pressed、不消费，外层点击/滚动完全不受影响。
    var pointerPressed by remember { mutableStateOf(false) }
    val passiveModifier = if (interactionSource == null) {
        Modifier.pointerInput(enabled) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    pointerPressed = event.changes.any { it.pressed }
                }
            }
        }
    } else {
        Modifier
    }
    val pressed = if (interactionSource != null) {
        interactionSource.collectIsPressedAsState().value
    } else {
        pointerPressed
    }
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = LouJiMotion.CrispSpring,
        label = "loujiPressScale",
    )
    this.then(passiveModifier).graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 离线主题化 Lottie 图标：
 * - 素材必须来自 `res/raw`（100% 离线，零远程 URL）；
 * - 全路径 `**` 统一 COLOR/STROKE_COLOR 动态着色，亮/暗主题自动契合；
 * - 系统减弱动画时停播并定格 `progress = 1f` 清晰终态；
 * - composition 为 null 且提供 fallbackPainter 时渲染静态 Icon，零崩溃零闪烁。
 */
@Composable
fun LouJiLottieIcon(
    rawRes: Int,
    tintColor: Color,
    modifier: Modifier = Modifier,
    iterations: Int = 1,
    playing: Boolean = true,
    fallbackPainter: androidx.compose.ui.graphics.painter.Painter? = null,
) {
    val reducedMotion = LocalReducedMotion.current
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(rawRes))
    val argb = tintColor.toArgb()
    // 全路径动态着色：填充与描边统一为主题色，亮/暗主题零硬编码。
    val dynamicProperties = rememberLottieDynamicProperties(
        rememberLottieDynamicProperty(
            property = LottieProperty.COLOR,
            value = argb,
            keyPath = arrayOf("**"),
        ),
        rememberLottieDynamicProperty(
            property = LottieProperty.STROKE_COLOR,
            value = argb,
            keyPath = arrayOf("**"),
        ),
    )
    if (composition == null && fallbackPainter != null) {
        androidx.compose.material3.Icon(
            painter = fallbackPainter,
            contentDescription = null,
            tint = tintColor,
            modifier = modifier,
        )
        return
    }
    if (reducedMotion) {
        // 减弱动画：停播并定格清晰终态图形。
        LottieAnimation(
            composition = composition,
            progress = { 1f },
            dynamicProperties = dynamicProperties,
            modifier = modifier,
        )
    } else {
        LottieAnimation(
            composition = composition,
            isPlaying = playing,
            iterations = iterations,
            dynamicProperties = dynamicProperties,
            modifier = modifier,
        )
    }
}

/** 暗色主题判定：按**背景面色**亮度（用 onSurface 判断会把亮/暗参数整反）。 */
private fun isDarkSurface(color: Color): Boolean =
    (0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue) < 0.5f

/**
 * 主题化 Shimmer 骨架修饰器：基于 onSurface 的极低透明度扫光。
 * 亮色 0.04..0.14 / 暗色 0.06..0.20；`BlendMode.SrcAtop` 只在已绘制的骨架色块上扫光，
 * 不污染透明留白与卡片内边距。`!active` 或减弱动画时返回原样（骨架块自身背景即柔和静态占位）。
 */
@Composable
fun Modifier.louJiShimmer(active: Boolean = true): Modifier {
    if (!active || LocalReducedMotion.current) return this
    val base = MaterialTheme.colorScheme.onSurface
    // 暗色必须按背景 surface 亮度判断（onSurface 在暗色主题是浅色，会把区间整反）。
    val dark = isDarkSurface(MaterialTheme.colorScheme.surface)
    val lowAlpha = if (dark) 0.06f else 0.04f
    val highAlpha = if (dark) 0.20f else 0.14f
    // 主题仅在 base/dark 变化时重建，避免每次重组都分配新 ShimmerTheme。
    val shimmerTheme = remember(base, dark) {
        ShimmerTheme(
            animationSpec = tween(durationMillis = 1050, easing = LinearEasing),
            blendMode = BlendMode.SrcAtop,
            rotation = 15f,
            shaderColors = listOf(
                base.copy(alpha = lowAlpha),
                base.copy(alpha = highAlpha),
                base.copy(alpha = lowAlpha),
            ),
            shaderColorStops = listOf(0f, 0.5f, 1f),
            shimmerWidth = 200.dp,
        )
    }
    val shimmerInstance: Shimmer = rememberShimmer(
        shimmerBounds = ShimmerBounds.View,
        theme = shimmerTheme,
    )
    return this.shimmer(shimmerInstance)
}
