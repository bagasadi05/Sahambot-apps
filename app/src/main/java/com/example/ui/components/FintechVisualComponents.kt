package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.R
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricLargeStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.PriceHeadlineStyle
import com.example.ui.theme.PriceLargeStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SurfaceHighest
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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

private object EditorialHeroTokens {
    val SurfaceBase = Color(0xFF0E1C1E)
    val ScrimHorizontalStart = Color(0xE8091719)
    val ScrimHorizontalMid = Color(0xB80B1D20)
    val ScrimHorizontalEnd = Color(0x380B1D20)
    val ScrimVerticalStart = Color(0x1A091719)
    val ScrimVerticalMid = Color(0x52091719)
    val ScrimVerticalEnd = Color(0xCC071214)
    val BadgeSurface = Color(0xCC0E2225)
    val EyebrowOnDark = Color(0xFFD0ECE8)
    val BadgeOnDark = Color(0xFFF3F8F7)
    val SubtitleOnDark = Color(0xFFDDE9E8)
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
    val bannerShape = remember { RoundedCornerShape(20.dp) }
    val horizontalScrimBrush = remember(
        EditorialHeroTokens.ScrimHorizontalStart,
        EditorialHeroTokens.ScrimHorizontalMid,
        EditorialHeroTokens.ScrimHorizontalEnd
    ) {
        Brush.horizontalGradient(
            colorStops = arrayOf(
                0.0f to EditorialHeroTokens.ScrimHorizontalStart,
                0.52f to EditorialHeroTokens.ScrimHorizontalMid,
                1.0f to EditorialHeroTokens.ScrimHorizontalEnd
            )
        )
    }
    val verticalScrimBrush = remember(
        EditorialHeroTokens.ScrimVerticalStart,
        EditorialHeroTokens.ScrimVerticalMid,
        EditorialHeroTokens.ScrimVerticalEnd
    ) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to EditorialHeroTokens.ScrimVerticalStart,
                0.55f to EditorialHeroTokens.ScrimVerticalMid,
                1.0f to EditorialHeroTokens.ScrimVerticalEnd
            )
        )
    }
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
                modifier = Modifier.matchParentSize()
            )

            // Smooth horizontal + vertical pine-slate scrim for effortless contrast over bright artwork
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(horizontalScrimBrush)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(verticalScrimBrush)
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
    modifier: Modifier = Modifier
) {
    val safeMax = maxScore.coerceAtLeast(1)
    val clampedScore = score.coerceIn(0, safeMax)
    val targetProgress = clampedScore.toFloat() / safeMax.toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "circularScoreProgress"
    )
    val trackColor = SurfaceHighest
    val haloColor = accentColor.copy(alpha = 0.12f)

    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "$label $clampedScore dari $safeMax"
        },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(96.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 8.dp.toPx()
                val inset = strokeWidth / 2f + 2.dp.toPx()
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val topLeft = Offset(inset, inset)

                // Soft ambient halo behind active arc
                drawArc(
                    color = haloColor,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth + 4.dp.toPx(), cap = StrokeCap.Round)
                )

                // Track arc
                drawArc(
                    color = trackColor,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )

                // Active progress arc
                if (animatedProgress > 0f) {
                    drawArc(
                        color = accentColor,
                        startAngle = 135f,
                        sweepAngle = 270f * animatedProgress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = clampedScore.toString(),
                    style = PriceHeadlineStyle,
                    color = TextPrimary,
                    maxLines = 1
                )
                Text(
                    text = "/$safeMax",
                    style = MonoLabelSmallStyle,
                    color = TextMuted,
                    maxLines = 1
                )
            }
        }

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
    val chevronRotation by animateFloatAsState(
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
                        .graphicsLayer { rotationZ = chevronRotation }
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
