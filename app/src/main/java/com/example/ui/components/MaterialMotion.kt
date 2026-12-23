package com.example.ui.components

import com.example.ui.theme.LocalReducedMotion

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import java.util.Locale

/**
 * Lightweight header snapshot passed from stock list cards (Screener / Watchlist)
 * into StockDetailScreen so the destination Shared Element renders immediately on Frame 1
 * while the full analysis payload is still loading.
 */
data class StockHeaderPreview(
    val ticker: String,
    val name: String? = null,
    val sector: String? = null,
    val board: String? = null,
    val isSyariah: Boolean = false,
    val price: Double? = null,
    val changePercent: Double? = null,
    val asOf: String? = null
)

// Material 3 Emphasized Motion Easing curves (M3 Motion spec)
val MaterialEmphasizedEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
val MaterialEmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
val MaterialEmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

private const val MOTION_CONTAINER_DURATION_MS = 380
private const val MOTION_SHARED_AXIS_DURATION_MS = 300
private const val MOTION_FADE_THROUGH_ENTER_MS = 230
private const val MOTION_FADE_THROUGH_EXIT_MS = 110

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
private val StockSharedBoundsTransform = BoundsTransform { _, _ ->
    tween(
        durationMillis = MOTION_CONTAINER_DURATION_MS,
        easing = MaterialEmphasizedEasing
    )
}

object StockMotionKeys {
    fun card(ticker: String): String = "stock_card_${ticker.trim().uppercase()}"
    fun ticker(ticker: String): String = "stock_ticker_${ticker.trim().uppercase()}"
    fun price(ticker: String): String = "stock_price_${ticker.trim().uppercase()}"
}

/**
 * Applies Material 3 Container Transform shared bounds when inside a SharedTransitionLayout.
 * Automatically becomes a safe no-op on Expanded tablet split-screen layouts where both
 * list and detail are visible side-by-side.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.stockSharedBounds(
    key: String,
    shape: Shape = MaterialTheme.shapes.large,
    zIndexInOverlay: Float = 0f,
    enabled: Boolean = true
): Modifier {
    if (!enabled) return this
    val sharedTransitionScope = LocalSharedTransitionScope.current ?: return this
    val animatedVisibilityScope = LocalAnimatedVisibilityScope.current ?: return this
    return with(sharedTransitionScope) {
        this@stockSharedBounds.sharedBounds(
            rememberSharedContentState(key = key),
            animatedVisibilityScope,
            enter = fadeIn(
                animationSpec = tween(
                    durationMillis = MOTION_CONTAINER_DURATION_MS,
                    easing = MaterialEmphasizedDecelerate
                )
            ),
            exit = fadeOut(
                animationSpec = tween(
                    durationMillis = 150,
                    easing = MaterialEmphasizedAccelerate
                )
            ),
            boundsTransform = StockSharedBoundsTransform,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            zIndexInOverlay = zIndexInOverlay,
            clipInOverlayDuringTransition = OverlayClip(shape)
        )
    }
}

/**
 * Applies Material 3 Shared Element morphing for key typography elements (ticker symbol, price)
 * synchronized with the container bounds transform.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.stockSharedElement(
    key: String,
    zIndexInOverlay: Float = 1f,
    enabled: Boolean = true
): Modifier {
    if (!enabled) return this
    val sharedTransitionScope = LocalSharedTransitionScope.current ?: return this
    val animatedVisibilityScope = LocalAnimatedVisibilityScope.current ?: return this
    return with(sharedTransitionScope) {
        this@stockSharedElement
            .sharedElement(
                rememberSharedContentState(key = key),
                animatedVisibilityScope,
                boundsTransform = StockSharedBoundsTransform,
                zIndexInOverlay = zIndexInOverlay
            )
            .skipToLookaheadSize()
    }
}

/**
 * Material Motion transition for top-level destinations:
 * - Entering/exiting Stock Detail: smooth emphasized fade + subtle scale to complement Shared Element morphing
 * - Entering/exiting Settings: Material Shared Axis X slide
 * - Switching top-level bottom navigation tabs: Material Fade-Through
 */
fun materialScreenTransition(
    enteringDetail: Boolean,
    exitingDetail: Boolean,
    enteringSettings: Boolean,
    exitingSettings: Boolean,
    tabDirection: Int = 0
): ContentTransform {
    val springSlide = spring<IntOffset>(
        dampingRatio = 0.88f,
        stiffness = Spring.StiffnessMediumLow
    )
    return when {
        enteringSettings -> {
            (slideInHorizontally(
                animationSpec = springSlide,
                initialOffsetX = { fullWidth -> (fullWidth * 0.24f).toInt() }
            ) + fadeIn(
                animationSpec = tween(220, delayMillis = 30, easing = MaterialEmphasizedDecelerate)
            )) togetherWith (slideOutHorizontally(
                animationSpec = springSlide,
                targetOffsetX = { fullWidth -> -(fullWidth * 0.12f).toInt() }
            ) + fadeOut(
                animationSpec = tween(140, easing = MaterialEmphasizedAccelerate)
            ))
        }
        exitingSettings -> {
            (slideInHorizontally(
                animationSpec = springSlide,
                initialOffsetX = { fullWidth -> -(fullWidth * 0.12f).toInt() }
            ) + fadeIn(
                animationSpec = tween(220, delayMillis = 30, easing = MaterialEmphasizedDecelerate)
            )) togetherWith (slideOutHorizontally(
                animationSpec = springSlide,
                targetOffsetX = { fullWidth -> (fullWidth * 0.24f).toInt() }
            ) + fadeOut(
                animationSpec = tween(140, easing = MaterialEmphasizedAccelerate)
            ))
        }
        enteringDetail -> {
            (fadeIn(
                animationSpec = tween(MOTION_CONTAINER_DURATION_MS, easing = MaterialEmphasizedDecelerate)
            ) + scaleIn(
                initialScale = 0.96f,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
            )) togetherWith (fadeOut(
                animationSpec = tween(160, easing = MaterialEmphasizedAccelerate)
            ) + scaleOut(
                targetScale = 0.98f,
                animationSpec = tween(220, easing = MaterialEmphasizedEasing)
            ))
        }
        exitingDetail -> {
            (fadeIn(
                animationSpec = tween(MOTION_CONTAINER_DURATION_MS, easing = MaterialEmphasizedDecelerate)
            ) + scaleIn(
                initialScale = 0.98f,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
            )) togetherWith (fadeOut(
                animationSpec = tween(160, easing = MaterialEmphasizedAccelerate)
            ) + scaleOut(
                targetScale = 0.96f,
                animationSpec = tween(220, easing = MaterialEmphasizedEasing)
            ))
        }
        tabDirection != 0 -> {
            // Flutter-style directional spring slide between peer bottom navigation tabs
            val dir = if (tabDirection > 0) 1 else -1
            (slideInHorizontally(
                animationSpec = springSlide,
                initialOffsetX = { fullWidth -> (fullWidth * 0.16f * dir).toInt() }
            ) + fadeIn(
                animationSpec = tween(200, easing = MaterialEmphasizedDecelerate)
            )) togetherWith (slideOutHorizontally(
                animationSpec = springSlide,
                targetOffsetX = { fullWidth -> -(fullWidth * 0.10f * dir).toInt() }
            ) + fadeOut(
                animationSpec = tween(130, easing = MaterialEmphasizedAccelerate)
            ))
        }
        else -> {
            (fadeIn(
                animationSpec = tween(
                    durationMillis = MOTION_FADE_THROUGH_ENTER_MS,
                    delayMillis = 50,
                    easing = MaterialEmphasizedDecelerate
                )
            ) + scaleIn(
                initialScale = 0.97f,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
            )) togetherWith fadeOut(
                animationSpec = tween(
                    durationMillis = MOTION_FADE_THROUGH_EXIT_MS,
                    easing = MaterialEmphasizedAccelerate
                )
            )
        }
    }
}

/**
 * Material 3 / Flutter-style Spring Shared Axis X transition for peer sub-tabs.
 */
fun materialSharedAxisXTransition(forward: Boolean): ContentTransform {
    val direction = if (forward) 1 else -1
    val springSlide = spring<IntOffset>(
        dampingRatio = 0.88f,
        stiffness = Spring.StiffnessMediumLow
    )
    return (slideInHorizontally(
        animationSpec = springSlide,
        initialOffsetX = { fullWidth -> (fullWidth * 0.14f * direction).toInt() }
    ) + fadeIn(
        animationSpec = tween(200, delayMillis = 35, easing = MaterialEmphasizedDecelerate)
    )) togetherWith (slideOutHorizontally(
        animationSpec = springSlide,
        targetOffsetX = { fullWidth -> -(fullWidth * 0.12f * direction).toInt() }
    ) + fadeOut(
        animationSpec = tween(110, easing = MaterialEmphasizedAccelerate)
    ))
}

/**
 * GPU-accelerated Flutter-style tactile spring press scale for Bento cards & interactive pills.
 * Applies scaling exclusively in graphicsLayer so layout and list scrolling stay 60fps.
 */
fun Modifier.bentoPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.97f
): Modifier = this then BentoPressScaleElement(
    interactionSource = interactionSource,
    pressedScale = pressedScale
)

private data class BentoPressScaleElement(
    val interactionSource: InteractionSource,
    val pressedScale: Float
) : ModifierNodeElement<BentoPressScaleNode>() {
    override fun create(): BentoPressScaleNode = BentoPressScaleNode(interactionSource, pressedScale)

    override fun update(node: BentoPressScaleNode) {
        node.updateParams(interactionSource, pressedScale)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "bentoPressScale"
        properties["pressedScale"] = pressedScale
    }
}

private class BentoPressScaleNode(
    private var interactionSource: InteractionSource,
    private var pressedScale: Float
) : Modifier.Node(), DrawModifierNode {
    private val scaleAnim = Animatable(1f)
    private var collectJob: Job? = null
    private var animJob: Job? = null

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        animJob?.cancel()
        animJob = null
    }

    fun updateParams(newSource: InteractionSource, newPressedScale: Float) {
        pressedScale = newPressedScale
        if (interactionSource != newSource) {
            interactionSource = newSource
            if (isAttached) startCollecting()
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        collectJob = coroutineScope.launch {
            var activePresses = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        activePresses++
                        if (activePresses == 1) animateScaleTo(pressedScale)
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        if (activePresses > 0) activePresses--
                        if (activePresses == 0) animateScaleTo(1f)
                    }
                }
            }
        }
    }

    private fun animateScaleTo(target: Float) {
        animJob?.cancel()
        animJob = coroutineScope.launch {
            scaleAnim.animateTo(
                targetValue = target,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 620f)
            ) {
                invalidateDraw()
            }
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val currentScale = scaleAnim.value
        if (currentScale == 1f) {
            drawContent()
        } else {
            scale(scaleX = currentScale, scaleY = currentScale) {
                this@draw.drawContent()
            }
        }
    }
}

/**
 * Smooth spring-animated tabular integer counter (e.g. Power Score 0-100, Exposure %, Counts).
 */
@Composable
fun AnimatedSpringIntCounter(
    targetValue: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    prefix: String = "",
    suffix: String = ""
) {
    val reducedMotion = LocalReducedMotion.current
    val animatedValue by animateIntAsState(
        targetValue = targetValue,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = 0.86f,
            stiffness = Spring.StiffnessLow
        ),
        label = "spring_int_counter"
    )
    Text(
        text = "$prefix$animatedValue$suffix",
        style = style.copy(fontFeatureSettings = "tnum"),
        fontWeight = fontWeight ?: style.fontWeight,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/**
 * Smooth spring-animated tabular decimal counter (e.g. IHSG index level, Expected R).
 */
@Composable
fun AnimatedSpringDoubleCounter(
    targetValue: Double,
    formatter: (Double) -> String = { String.format(Locale.US, "%,.1f", it) },
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null
) {
    val safeTarget = if (targetValue.isFinite()) targetValue.toFloat() else 0f
    val reducedMotion = LocalReducedMotion.current
    val animatedValue by animateFloatAsState(
        targetValue = safeTarget,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = 0.88f,
            stiffness = Spring.StiffnessLow
        ),
        label = "spring_double_counter"
    )
    Text(
        text = formatter(animatedValue.toDouble()),
        style = style.copy(fontFeatureSettings = "tnum"),
        fontWeight = fontWeight ?: style.fontWeight,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}
