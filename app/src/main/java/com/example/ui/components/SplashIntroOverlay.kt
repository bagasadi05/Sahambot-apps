package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.LocalTerminalColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cold-start animated splash overlay adapted to the active theme
 * (Fresh Daylight porcelain-sky-mint by default, or Obsidian in Dark Mode).
 * Tapping anywhere skips immediately.
 */
@Composable
fun SplashIntroOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTerminalColors.current
    val isDark = palette.isDark
    val bgColor = palette.obsidianBg
    val surfaceColor = palette.slateSurface
    val cyan = palette.electricCyan
    val emerald = palette.emeraldBullish
    val textPrimary = palette.textPrimary
    val textSecondary = palette.textSecondary
    val backdropRes = if (isDark) {
        R.drawable.img_market_hero_1795830468498
    } else {
        R.drawable.img_header_fresh_bg_1795834258906
    }

    val emblemScale = remember { Animatable(0.72f) }
    val emblemAlpha = remember { Animatable(0f) }
    val bar1Progress = remember { Animatable(0f) }
    val bar2Progress = remember { Animatable(0f) }
    val bar3Progress = remember { Animatable(0f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleOffsetY = remember { Animatable(16f) }
    val sweepProgress = remember { Animatable(0f) }

    val infiniteTransition = rememberInfiniteTransition(label = "splash_pulse")
    val ringPulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring_pulse"
    )
    val ringAlpha by infiniteTransition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring_alpha"
    )

    LaunchedEffect(Unit) {
        launch { emblemAlpha.animateTo(1f, tween(280)) }
        launch {
            emblemScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            delay(120)
            bar1Progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
        }
        launch {
            delay(200)
            bar2Progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
        }
        launch {
            delay(280)
            bar3Progress.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow))
        }
        launch {
            delay(220)
            titleAlpha.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
        }
        launch {
            delay(220)
            titleOffsetY.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow))
        }
        launch {
            delay(320)
            sweepProgress.animateTo(1f, tween(700, easing = LinearEasing))
        }

        delay(1280)
        onFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished
            )
            .testTag("splash_intro_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = backdropRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = if (isDark) 0.24f else 0.72f,
            modifier = Modifier.fillMaxSize()
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height * 0.44f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        cyan.copy(alpha = if (isDark) 0.20f else 0.14f),
                        emerald.copy(alpha = if (isDark) 0.08f else 0.10f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.56f
                ),
                radius = size.minDimension * 0.56f,
                center = center
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        bgColor.copy(alpha = if (isDark) 0.65f else 0.40f),
                        Color.Transparent,
                        bgColor.copy(alpha = if (isDark) 0.90f else 0.72f)
                    )
                )
            )
        }

        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(134.dp)
                    .scale(emblemScale.value)
                    .alpha(emblemAlpha.value),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val baseRadius = size.minDimension * 0.44f
                    drawCircle(
                        color = cyan.copy(alpha = ringAlpha),
                        radius = baseRadius * ringPulse,
                        style = Stroke(width = 2.dp.toPx())
                    )
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                cyan.copy(alpha = 0.0f),
                                cyan.copy(alpha = 0.65f),
                                emerald.copy(alpha = 0.75f),
                                cyan.copy(alpha = 0.0f)
                            )
                        ),
                        radius = baseRadius * 0.88f,
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = surfaceColor.copy(alpha = 0.96f),
                    shadowElevation = if (isDark) 0.dp else 8.dp,
                    border = BorderStroke(
                        width = 1.2.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(cyan.copy(alpha = 0.55f), emerald.copy(alpha = 0.50f))
                        )
                    ),
                    modifier = Modifier.size(92.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Canvas(
                            modifier = Modifier
                                .size(56.dp)
                                .alpha(0.26f)
                        ) {
                            val barWidth = size.width * 0.16f
                            val bottomY = size.height * 0.88f
                            val h1 = size.height * 0.30f * bar1Progress.value
                            val h2 = size.height * 0.48f * bar2Progress.value
                            val h3 = size.height * 0.68f * bar3Progress.value

                            drawRoundRect(
                                color = cyan,
                                topLeft = Offset(size.width * 0.14f, bottomY - h1),
                                size = Size(barWidth, h1),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                            drawRoundRect(
                                color = cyan,
                                topLeft = Offset(size.width * 0.42f, bottomY - h2),
                                size = Size(barWidth, h2),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                            drawRoundRect(
                                color = emerald,
                                topLeft = Offset(size.width * 0.70f, bottomY - h3),
                                size = Size(barWidth, h3),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }

                        Icon(
                            painter = painterResource(id = R.drawable.ic_sahambot_mark),
                            contentDescription = "SahamBot",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .alpha(titleAlpha.value)
                    .padding(top = titleOffsetY.value.coerceAtLeast(0f).dp)
            ) {
                Text(
                    text = "SahamBot",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary,
                    letterSpacing = 0.3.sp
                )

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    color = surfaceColor.copy(alpha = 0.88f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, cyan.copy(alpha = 0.25f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_ai_spark_mark),
                            contentDescription = null,
                            tint = emerald,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "IDX • AI SCREENER",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = textSecondary,
                            letterSpacing = 0.9.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Box(
                    modifier = Modifier
                        .width(128.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(palette.elevatedNavy)
                ) {
                    Box(
                        modifier = Modifier
                            .width((128f * sweepProgress.value).dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(cyan, emerald)
                                )
                            )
                    )
                }
            }
        }
    }
}
