package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.platform.testTag
import com.example.R
import com.example.data.remote.PillarScoresDto
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.EditorialHeroTokens
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricLargeStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.PriceHeadlineStyle
import com.example.ui.theme.PriceLargeStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.SurfaceHighest
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bundled fintech vector drawables used across hero banners, KPI tiles, and section headers.
 * [isMonochrome] marks single-color white vectors that should be tinted with an accent color.
 */
enum class FintechVisualIcon(
    @DrawableRes val drawableRes: Int,
    val defaultContentDescription: String,
    val isMonochrome: Boolean
) {
    MARKET_WAVE(R.drawable.ic_market_wave, "Gelombang Pasar", isMonochrome = false),
    SAHAMBOT_MARK(R.drawable.ic_sahambot_mark, "SahamBot", isMonochrome = false),
    SYARIAH_EMBLEM(R.drawable.ic_syariah_emblem, "Syariah", isMonochrome = true),
    PORTFOLIO_BAG(R.drawable.ic_portfolio_bag, "Portofolio", isMonochrome = false),
    BACKTEST_LAB(R.drawable.ic_backtest_lab, "Backtest Lab", isMonochrome = false),
    BULL_PULSE(R.drawable.ic_bull_pulse, "Momentum Bullish", isMonochrome = true)
}

/**
 * Tinted squircle badge hosting one of the bundled [FintechVisualIcon] vector drawables.
 */
@Composable
fun FintechIconBadge(
    icon: FintechVisualIcon,
    accentColor: Color = ElectricCyan,
    containerColor: Color = accentColor.copy(alpha = 0.14f),
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(0.75.dp, accentColor.copy(alpha = 0.25f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(id = icon.drawableRes),
                contentDescription = icon.defaultContentDescription,
                tint = if (icon.isMonochrome) accentColor else Color.Unspecified,
                modifier = Modifier.size(size * 0.56f)
            )
        }
    }
}

/**
 * Editorial 140dp rounded-20dp hero banner with WebP artwork and dual-axis dark scrim
 * so light foreground typography stays 100% legible in both Light and Dark themes.
 */
@Composable
fun EditorialHeroBanner(
    @DrawableRes imageRes: Int,
    eyebrow: String,
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    badgeColor: Color = EmeraldBullish,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val bannerShape = RoundedCornerShape(20.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp),
        shape = bannerShape,
        color = EditorialHeroTokens.SurfaceBase,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 140.dp),
            contentAlignment = Alignment.BottomStart
        ) {
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .drawWithCache {
                        val horizontalScrim = Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to EditorialHeroTokens.ScrimHorizontalStart,
                                0.52f to EditorialHeroTokens.ScrimHorizontalMid,
                                1.0f to EditorialHeroTokens.ScrimHorizontalEnd
                            )
                        )
                        val verticalScrim = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to EditorialHeroTokens.ScrimVerticalStart,
                                0.55f to EditorialHeroTokens.ScrimVerticalMid,
                                1.0f to EditorialHeroTokens.ScrimVerticalEnd
                            )
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(horizontalScrim)
                            drawRect(verticalScrim)
                        }
                    }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = eyebrow.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp
                            ),
                            color = EditorialHeroTokens.EyebrowOnDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!badgeText.isNullOrBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = EditorialHeroTokens.BadgeSurface,
                                border = BorderStroke(0.75.dp, badgeColor.copy(alpha = 0.55f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(badgeColor)
                                    )
                                    Text(
                                        text = badgeText,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = EditorialHeroTokens.BadgeOnDark,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = EditorialHeroTokens.SubtitleOnDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (trailingContent != null) {
                    Box(
                        modifier = Modifier.align(Alignment.CenterVertically),
                        contentAlignment = Alignment.Center
                    ) {
                        trailingContent()
                    }
                }
            }
        }
    }
}

/**
 * Centered editorial empty-state card with 148dp rounded illustration, concise headline/subtitle,
 * and optional 48dp pill CTA button.
 */
@Composable
fun EditorialEmptyStateCard(
    @DrawableRes imageRes: Int,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.85f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .height(148.dp)
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(16.dp))
                    .border(
                        width = 1.dp,
                        color = HairlineBorder.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(16.dp)
                    )
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Clean 14dp-rounded compact metric box with strict single-line ellipsis for 360dp-safe grids.
 */
@Composable
fun CompactMetricTile(
    label: String,
    value: String,
    deltaText: String? = null,
    accentColor: Color = EmeraldBullish,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.85f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = value,
                style = MetricLargeStyle,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (!deltaText.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Text(
                        text = deltaText,
                        style = MonoLabelSmallStyle,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Animated 270-degree fintech radial score gauge with tabular numeric readout and label.
 */
@Composable
fun CircularScoreGauge(
    score: Int,
    maxScore: Int = 100,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    diameter: Dp = 96.dp
) {
    val safeMax = maxScore.coerceAtLeast(1)
    val clampedScore = score.coerceIn(0, safeMax)
    val targetProgress = clampedScore.toFloat() / safeMax.toFloat()
    val reducedMotion = LocalReducedMotion.current
    val animatedProgressState = animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = 0.80f,
            stiffness = Spring.StiffnessLow
        ),
        label = "circularScoreProgress"
    )
    val trackColor = SurfaceHighest
    val haloColor = accentColor.copy(alpha = 0.14f)
    val tipHighlight = Color.White.copy(alpha = 0.90f)

    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "$label $clampedScore dari $safeMax"
        },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(diameter),
            contentAlignment = Alignment.Center
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val strokeWidth = (size.minDimension * 0.088f).coerceAtLeast(6.dp.toPx())
                        val inset = strokeWidth / 2f + 3.dp.toPx()
                        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                        val topLeft = Offset(inset, inset)
                        val radius = arcSize.width / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val haloStroke = Stroke(width = strokeWidth + 5.dp.toPx(), cap = StrokeCap.Round)
                        val mainStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        val arcBrush = Brush.linearGradient(
                            colors = listOf(accentColor.copy(alpha = 0.72f), accentColor),
                            start = Offset(inset, size.height - inset),
                            end = Offset(size.width - inset, inset)
                        )
                        onDrawBehind {
                            drawArc(
                                color = haloColor,
                                startAngle = 135f,
                                sweepAngle = 270f,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = haloStroke
                            )
                            drawArc(
                                color = trackColor,
                                startAngle = 135f,
                                sweepAngle = 270f,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = mainStroke
                            )
                            val progress = animatedProgressState.value.coerceIn(0f, 1f)
                            if (progress > 0f) {
                                val sweep = 270f * progress
                                drawArc(
                                    brush = arcBrush,
                                    startAngle = 135f,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = mainStroke
                                )
                                // Glowing tip dot at end of arc
                                val angleRad = ((135f + sweep) * PI / 180.0)
                                val tipX = center.x + (radius * cos(angleRad)).toFloat()
                                val tipY = center.y + (radius * sin(angleRad)).toFloat()
                                drawCircle(
                                    color = accentColor.copy(alpha = 0.32f),
                                    radius = strokeWidth * 0.85f,
                                    center = Offset(tipX, tipY)
                                )
                                drawCircle(
                                    color = tipHighlight,
                                    radius = strokeWidth * 0.30f,
                                    center = Offset(tipX, tipY)
                                )
                            }
                        }
                    }
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedSpringIntCounter(
                    targetValue = clampedScore,
                    style = PriceHeadlineStyle,
                    color = TextPrimary
                )
                Text(
                    text = "/$safeMax",
                    style = MonoLabelSmallStyle,
                    color = TextMuted,
                    maxLines = 1
                )
            }
        }

        if (label.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Clean 2-column-ready bento KPI tile with tabular metric readout and optional status badge.
 */
@Composable
fun BentoMetricTile(
    label: String,
    value: String,
    badge: String? = null,
    accentColor: Color = ElectricCyan,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.85f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 3.dp, height = 12.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!badge.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    SegmentedStatusPill(
                        text = badge,
                        color = accentColor,
                        backgroundColor = accentColor.copy(alpha = 0.14f)
                    )
                }
            }

            Text(
                text = value,
                style = PriceLargeStyle,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Interactive accordion card for deep institutional analysis sections with KPI pill and smooth chevron rotation.
 */
@Composable
fun CollapsibleProSection(
    title: String,
    badge: String? = null,
    badgeColor: Color = ElectricCyan,
    initiallyExpanded: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable(title, initiallyExpanded) {
        mutableStateOf(initiallyExpanded)
    }
    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "collapsibleChevronRotation"
    )
    val borderColor = if (expanded) {
        badgeColor.copy(alpha = 0.38f)
    } else {
        HairlineBorder.copy(alpha = 0.85f)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable { expanded = !expanded }
                    .semantics {
                        role = Role.Button
                        stateDescription = if (expanded) "Terbuka" else "Tertutup"
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (!badge.isNullOrBlank()) {
                    SegmentedStatusPill(
                        text = badge,
                        color = badgeColor,
                        backgroundColor = badgeColor.copy(alpha = 0.14f)
                    )
                }

                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Tutup $title" else "Buka $title",
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { rotationZ = chevronRotationState.value }
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                exit = shrinkVertically(
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(durationMillis = 140))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        color = HairlineBorder.copy(alpha = 0.65f),
                        thickness = 1.dp
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        content()
                    }
                }
            }
        }
    }
}

/**
 * Compact high-contrast status pill with leading indicator dot and tabular numeric support.
 */
@Composable
fun SegmentedStatusPill(
    text: String,
    color: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = backgroundColor,
        border = BorderStroke(0.75.dp, color.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = color,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compact 38dp radial score ring for Screener Bento stock cards (0-100 scale, 60fps drawWithCache).
 */
@Composable
fun MiniScoreRing(
    score: Int?,
    accentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    val safeScore = score?.coerceIn(0, 100)
    val progress = (safeScore ?: 0) / 100f
    val trackColor = SurfaceHighest
    val bgTint = accentColor.copy(alpha = 0.08f)

    Box(
        modifier = modifier
            .size(size)
            .semantics(mergeDescendants = true) {
                contentDescription = if (safeScore != null) "Skor $safeScore dari 100" else "Skor belum tersedia"
            },
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val strokePx = 3.2.dp.toPx()
                    val inset = strokePx / 2f + 1.dp.toPx()
                    val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
                    val topLeft = Offset(inset, inset)
                    val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                    onDrawBehind {
                        drawCircle(color = bgTint, radius = (arcSize.width / 2f))
                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke
                        )
                        if (progress > 0f) {
                            drawArc(
                                color = accentColor,
                                startAngle = -90f,
                                sweepAngle = 360f * progress,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = stroke
                            )
                        }
                    }
                }
        )
        Text(
            text = safeScore?.toString() ?: "—",
            style = MonoLabelSmallStyle.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.sp
            ),
            color = if (safeScore != null) TextPrimary else TextMuted,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Real 20D smooth Bezier area sparkline with vertical gradient fill and glowing live endpoint.
 * Falls back cleanly to a 2-segment directional momentum curve when historical closes are absent.
 * Built 100% with drawWithCache for rock-solid 60fps list scrolling.
 */
@Composable
fun RealAreaSparkline(
    prices: List<Double>,
    changePercent: Double,
    rs20d: Double,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val cleanPrices = remember(prices) { prices.filter { it.isFinite() && it > 0.0 } }
    val baselineColor = TextMuted.copy(alpha = 0.22f)

    Spacer(
        modifier = modifier
            .drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val padX = 2.5.dp.toPx()
                val padY = 3.5.dp.toPx()
                val usableW = (w - padX * 2f).coerceAtLeast(1f)
                val usableH = (h - padY * 2f).coerceAtLeast(1f)

                val pts: List<Offset> = if (cleanPrices.size >= 2) {
                    val minP = cleanPrices.minOrNull() ?: 0.0
                    val maxP = cleanPrices.maxOrNull() ?: 1.0
                    val span = (maxP - minP).takeIf { it > 1e-6 } ?: 1.0
                    val stepX = usableW / (cleanPrices.size - 1).toFloat()
                    cleanPrices.mapIndexed { idx, p ->
                        val normY = ((p - minP) / span).toFloat().coerceIn(0f, 1f)
                        Offset(
                            x = padX + idx * stepX,
                            y = padY + usableH * (1f - normY)
                        )
                    }
                } else {
                    val midY = h * 0.5f
                    val rsShift = (rs20d.toFloat() / 15f).coerceIn(-1f, 1f) * (usableH * 0.28f)
                    val chgShift = (changePercent.toFloat() / 6f).coerceIn(-1f, 1f) * (usableH * 0.36f)
                    listOf(
                        Offset(padX, (midY + rsShift * 0.5f).coerceIn(padY, h - padY)),
                        Offset(padX + usableW * 0.52f, (midY - rsShift).coerceIn(padY, h - padY)),
                        Offset(padX + usableW, (midY - rsShift - chgShift).coerceIn(padY, h - padY))
                    )
                }

                val linePath = Path().apply {
                    moveTo(pts.first().x, pts.first().y)
                    for (i in 1 until pts.size) {
                        val prev = pts[i - 1]
                        val curr = pts[i]
                        val midX = (prev.x + curr.x) * 0.5f
                        cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                    }
                }

                val areaPath = Path().apply {
                    addPath(linePath)
                    lineTo(pts.last().x, h)
                    lineTo(pts.first().x, h)
                    close()
                }

                val areaBrush = Brush.verticalGradient(
                    colors = listOf(
                        lineColor.copy(alpha = 0.28f),
                        lineColor.copy(alpha = 0.02f)
                    ),
                    startY = padY,
                    endY = h
                )
                val lineStroke = Stroke(
                    width = 1.9.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val endPt = pts.last()
                val glowRadius = 4.2.dp.toPx()
                val dotRadius = 2.2.dp.toPx()
                val baseY = pts.first().y

                onDrawBehind {
                    drawLine(
                        color = baselineColor,
                        start = Offset(padX, baseY),
                        end = Offset(padX + usableW, baseY),
                        strokeWidth = 1f
                    )
                    drawPath(path = areaPath, brush = areaBrush)
                    drawPath(path = linePath, color = lineColor, style = lineStroke)
                    drawCircle(color = lineColor.copy(alpha = 0.28f), radius = glowRadius, center = endPt)
                    drawCircle(color = lineColor, radius = dotRadius, center = endPt)
                }
            }
    )
}

/**
 * 4-zone color signal meter (Hindari <45 | Tunggu 45-59 | Cicil 60-74 | Beli 75+)
 * with a spring-gliding pin indicating exact score position.
 */
@Composable
fun SignalZoneMeter(
    score: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped = score.coerceIn(0, 100)
    val reducedMotion = LocalReducedMotion.current
    val animatedFracState = animateFloatAsState(
        targetValue = clamped / 100f,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessLow),
        label = "signal_zone_pin"
    )
    val avoidColor = CoralBearish.copy(alpha = 0.85f)
    val waitColor = WarmAmber.copy(alpha = 0.85f)
    val accumColor = ElectricCyan.copy(alpha = 0.85f)
    val buyColor = EmeraldBullish.copy(alpha = 0.90f)
    val pinHalo = accentColor.copy(alpha = 0.30f)
    val pinCore = TextPrimary

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("signal_zone_meter"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .drawWithCache {
                    val cy = size.height / 2f
                    val barH = 6.dp.toPx()
                    val gap = 2.5.dp.toPx()
                    val totalW = size.width.coerceAtLeast(1f)
                    val z1End = totalW * 0.45f
                    val z2End = totalW * 0.60f
                    val z3End = totalW * 0.75f
                    val pinHaloR = 6.dp.toPx()
                    val pinCoreR = 3.2.dp.toPx()

                    onDrawBehind {
                        drawLine(avoidColor, Offset(barH / 2f, cy), Offset((z1End - gap).coerceAtLeast(barH), cy), barH, StrokeCap.Round)
                        drawLine(waitColor, Offset(z1End + gap, cy), Offset((z2End - gap).coerceAtLeast(z1End + gap + 2f), cy), barH, StrokeCap.Round)
                        drawLine(accumColor, Offset(z2End + gap, cy), Offset((z3End - gap).coerceAtLeast(z2End + gap + 2f), cy), barH, StrokeCap.Round)
                        drawLine(buyColor, Offset(z3End + gap, cy), Offset((totalW - barH / 2f).coerceAtLeast(z3End + gap + 2f), cy), barH, StrokeCap.Round)

                        val pinX = (totalW * animatedFracState.value).coerceIn(pinHaloR, (totalW - pinHaloR).coerceAtLeast(pinHaloR))
                        drawCircle(color = pinHalo, radius = pinHaloR, center = Offset(pinX, cy))
                        drawCircle(color = pinCore, radius = pinCoreR, center = Offset(pinX, cy))
                    }
                }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Hindari", style = MonoLabelSmallStyle.copy(fontSize = 11.sp), color = TextMuted)
            Text("Tunggu", style = MonoLabelSmallStyle.copy(fontSize = 11.sp), color = TextMuted)
            Text("Cicil", style = MonoLabelSmallStyle.copy(fontSize = 11.sp), color = TextMuted)
            Text("Beli", style = MonoLabelSmallStyle.copy(fontSize = 11.sp), color = EmeraldBullish)
        }
    }
}

/**
 * 5-Pillar horizontal animated progress bars (LIVE_EVAL_V1.1) replacing verbose pillar text.
 */
@Composable
fun FivePillarVisualBars(
    pillars: PillarScoresDto,
    modifier: Modifier = Modifier
) {
    val rows = remember(pillars) {
        buildList {
            add("Tren" to pillars.trendMtf)
            add("Momentum" to pillars.momentum)
            add("Volume" to pillars.bandarmologi)
            if (pillars.hasFundamentalData) add("Fundamental" to pillars.fundamental)
            add("Untung-Rugi" to pillars.riskReward)
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("five_pillar_visual_bars"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        rows.forEach { (label, value) ->
            val clamped = value.coerceIn(0, 100)
            val barColor = when {
                clamped >= 75 -> EmeraldBullish
                clamped >= 55 -> ElectricCyan
                clamped >= 45 -> WarmAmber
                else -> CoralBearish
            }
            val reducedMotion = LocalReducedMotion.current
            val animatedFillState = animateFloatAsState(
                targetValue = clamped / 100f,
                animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow),
                label = "pillar_bar_$label"
            )
            val track = SurfaceHighest
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(78.dp)
                )
                Spacer(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(CircleShape)
                        .drawWithCache {
                            val h = size.height
                            onDrawBehind {
                                drawRect(color = track, size = Size(size.width, h))
                                val fillW = size.width * animatedFillState.value.coerceIn(0f, 1f)
                                if (fillW > 0f) {
                                    drawRect(color = barColor, size = Size(fillW, h))
                                }
                            }
                        }
                )
                Text(
                    text = "$clamped",
                    style = MonoLabelSmallStyle.copy(fontWeight = FontWeight.Bold),
                    color = barColor,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(26.dp)
                )
            }
        }
    }
}

/**
 * Compact 52dp exposure arc gauge for Beranda Pasar Bento grid (35% / 65% / 100%).
 */
@Composable
fun MiniExposureArcGauge(
    exposurePct: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped = exposurePct.coerceIn(0, 100)
    val reducedMotion = LocalReducedMotion.current
    val animatedSweepState = animateFloatAsState(
        targetValue = (clamped / 100f) * 240f,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessLow),
        label = "exposure_arc_sweep"
    )
    val track = SurfaceHighest
    Box(
        modifier = modifier.size(56.dp),
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val strokeW = 5.dp.toPx()
                    val inset = strokeW / 2f + 1.dp.toPx()
                    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                    val topLeft = Offset(inset, inset)
                    val stroke = Stroke(width = strokeW, cap = StrokeCap.Round)
                    onDrawBehind {
                        drawArc(track, 150f, 240f, false, topLeft, arcSize, style = stroke)
                        val sweep = animatedSweepState.value
                        if (sweep > 0f) {
                            drawArc(accentColor, 150f, sweep, false, topLeft, arcSize, style = stroke)
                        }
                    }
                }
        )
        AnimatedSpringIntCounter(
            targetValue = clamped,
            suffix = "%",
            style = MonoLabelSmallStyle.copy(fontWeight = FontWeight.ExtraBold, fontSize = 11.sp),
            color = TextPrimary
        )
    }
}

/**
 * Visual-first Signal Distribution Bento card showing Beli / Tunggu / Hindari stacked bar.
 * Clicking navigates directly to Screener so beginners immediately act on the visual pulse.
 */
@Composable
fun SignalDistributionBentoCard(
    buyCount: Int,
    waitCount: Int,
    avoidCount: Int,
    onOpenScreener: () -> Unit,
    modifier: Modifier = Modifier
) {
    val total = (buyCount + waitCount + avoidCount).coerceAtLeast(1)
    val reducedMotion = LocalReducedMotion.current
    val buyFracState = animateFloatAsState(
        targetValue = buyCount.toFloat() / total.toFloat(),
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessLow),
        label = "dist_buy"
    )
    val waitFracState = animateFloatAsState(
        targetValue = waitCount.toFloat() / total.toFloat(),
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessLow),
        label = "dist_wait"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val buyCol = EmeraldBullish
    val waitCol = WarmAmber
    val avoidCol = CoralBearish

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .bentoPressScale(interactionSource)
            .clip(RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onOpenScreener
            )
            .testTag("market_signal_distribution_bento")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sebaran Sinyal",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "${buyCount + waitCount + avoidCount} emiten",
                    style = MonoLabelSmallStyle,
                    color = TextMuted
                )
            }
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .drawWithCache {
                        val h = size.height
                        onDrawBehind {
                            val totalW = size.width.coerceAtLeast(1f)
                            val bFrac = buyFracState.value.coerceIn(0f, 1f)
                            val bW = totalW * bFrac
                            val wW = totalW * waitFracState.value.coerceIn(0f, 1f - bFrac)
                            val aW = (totalW - bW - wW).coerceAtLeast(0f)
                            if (bW > 0f) drawRect(buyCol, Offset.Zero, Size(bW, h))
                            if (wW > 0f) drawRect(waitCol, Offset(bW, 0f), Size(wW, h))
                            if (aW > 0f) drawRect(avoidCol, Offset(bW + wW, 0f), Size(aW, h))
                        }
                    }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SignalCountLegendDot(label = "Beli", count = buyCount, color = EmeraldBullish)
                SignalCountLegendDot(label = "Tunggu", count = waitCount, color = WarmAmber)
                SignalCountLegendDot(label = "Hindari", count = avoidCount, color = CoralBearish)
            }
        }
    }
}

@Composable
private fun SignalCountLegendDot(
    label: String,
    count: Int,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$count $label",
            style = MonoLabelSmallStyle.copy(fontWeight = FontWeight.SemiBold),
            color = TextSecondary,
            maxLines = 1
        )
    }
}
