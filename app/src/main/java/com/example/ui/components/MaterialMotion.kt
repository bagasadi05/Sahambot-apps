package com.example.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape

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
    zIndexInOverlay: Float = 0f
): Modifier {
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
    zIndexInOverlay: Float = 1f
): Modifier {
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
    exitingSettings: Boolean
): ContentTransform {
    return when {
        enteringSettings -> {
            (slideInHorizontally(
                animationSpec = tween(MOTION_SHARED_AXIS_DURATION_MS, easing = MaterialEmphasizedDecelerate),
                initialOffsetX = { fullWidth -> (fullWidth * 0.22f).toInt() }
            ) + fadeIn(
                animationSpec = tween(220, delayMillis = 50, easing = MaterialEmphasizedDecelerate)
            )) togetherWith (slideOutHorizontally(
                animationSpec = tween(MOTION_SHARED_AXIS_DURATION_MS, easing = MaterialEmphasizedAccelerate),
                targetOffsetX = { fullWidth -> -(fullWidth * 0.12f).toInt() }
            ) + fadeOut(
                animationSpec = tween(140, easing = MaterialEmphasizedAccelerate)
            ))
        }
        exitingSettings -> {
            (slideInHorizontally(
                animationSpec = tween(MOTION_SHARED_AXIS_DURATION_MS, easing = MaterialEmphasizedDecelerate),
                initialOffsetX = { fullWidth -> -(fullWidth * 0.12f).toInt() }
            ) + fadeIn(
                animationSpec = tween(220, delayMillis = 50, easing = MaterialEmphasizedDecelerate)
            )) togetherWith (slideOutHorizontally(
                animationSpec = tween(MOTION_SHARED_AXIS_DURATION_MS, easing = MaterialEmphasizedAccelerate),
                targetOffsetX = { fullWidth -> (fullWidth * 0.22f).toInt() }
            ) + fadeOut(
                animationSpec = tween(140, easing = MaterialEmphasizedAccelerate)
            ))
        }
        enteringDetail -> {
            (fadeIn(
                animationSpec = tween(MOTION_CONTAINER_DURATION_MS, easing = MaterialEmphasizedDecelerate)
            ) + scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(MOTION_CONTAINER_DURATION_MS, easing = MaterialEmphasizedEasing)
            )) togetherWith (fadeOut(
                animationSpec = tween(180, easing = MaterialEmphasizedAccelerate)
            ) + scaleOut(
                targetScale = 0.98f,
                animationSpec = tween(240, easing = MaterialEmphasizedEasing)
            ))
        }
        exitingDetail -> {
            (fadeIn(
                animationSpec = tween(MOTION_CONTAINER_DURATION_MS, easing = MaterialEmphasizedDecelerate)
            ) + scaleIn(
                initialScale = 0.98f,
                animationSpec = tween(MOTION_CONTAINER_DURATION_MS, easing = MaterialEmphasizedEasing)
            )) togetherWith (fadeOut(
                animationSpec = tween(180, easing = MaterialEmphasizedAccelerate)
            ) + scaleOut(
                targetScale = 0.96f,
                animationSpec = tween(240, easing = MaterialEmphasizedEasing)
            ))
        }
        else -> {
            // Material 3 Fade-Through for peer top-level tabs
            (fadeIn(
                animationSpec = tween(
                    durationMillis = MOTION_FADE_THROUGH_ENTER_MS,
                    delayMillis = 70,
                    easing = MaterialEmphasizedDecelerate
                )
            ) + scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(
                    durationMillis = MOTION_FADE_THROUGH_ENTER_MS,
                    delayMillis = 70,
                    easing = MaterialEmphasizedDecelerate
                )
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
 * Material 3 Shared Axis X transition for peer sub-tabs (e.g. StockDetail & Portfolio sub-tabs).
 */
fun materialSharedAxisXTransition(forward: Boolean): ContentTransform {
    val direction = if (forward) 1 else -1
    return (slideInHorizontally(
        animationSpec = tween(MOTION_SHARED_AXIS_DURATION_MS, easing = MaterialEmphasizedDecelerate),
        initialOffsetX = { fullWidth -> (fullWidth * 0.14f * direction).toInt() }
    ) + fadeIn(
        animationSpec = tween(210, delayMillis = 60, easing = MaterialEmphasizedDecelerate)
    )) togetherWith (slideOutHorizontally(
        animationSpec = tween(200, easing = MaterialEmphasizedAccelerate),
        targetOffsetX = { fullWidth -> -(fullWidth * 0.14f * direction).toInt() }
    ) + fadeOut(
        animationSpec = tween(120, easing = MaterialEmphasizedAccelerate)
    ))
}
