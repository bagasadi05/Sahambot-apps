package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DataSourceMode
import com.example.data.local.ExperienceMode
import com.example.data.remote.RegimeResponse
import com.example.domain.BeiPricing
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import kotlin.math.roundToInt

@Composable
fun SyariahBadge(
    isSyariah: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = if (isSyariah) EmeraldSurface else CoralSurface
    val fg = if (isSyariah) EmeraldBullish else CoralBearish
    val label = if (isSyariah) "Syariah" else "Non-Syariah"

    Surface(
        modifier = modifier,
        color = bg,
        shape = CircleShape
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isSyariah) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_syariah_emblem),
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun BoardBadge(board: String?, modifier: Modifier = Modifier) {
    if (board.isNullOrBlank()) return
    val isFca = board.contains("Khusus", ignoreCase = true) || board.equals("FCA", ignoreCase = true)
    val fg = if (isFca) CoralBearish else TextSecondary
    val bg = if (isFca) CoralSurface else ElevatedNavy
    Surface(
        modifier = modifier,
        color = bg,
        shape = CircleShape
    ) {
        Text(
            text = if (isFca) "FCA" else board,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

fun isRegimeBullish(raw: String?): Boolean {
    val norm = raw?.uppercase()?.trim().orEmpty()
    return norm == "BULLISH" || norm == "RISK_ON"
}

fun isRegimeBearish(raw: String?): Boolean {
    val norm = raw?.uppercase()?.trim().orEmpty()
    return norm == "BEARISH" || norm == "DEFENSIVE" || norm == "RISK_OFF"
}

fun formatRegimeStatusLabel(raw: String?): String = when (raw?.uppercase()?.trim()) {
    "BULLISH", "RISK_ON" -> "Pasar Aman"
    "NEUTRAL", "NETRAL" -> "Hati-hati"
    "BEARISH", "RISK_OFF", "DEFENSIVE" -> "Pasar Turun"
    null, "" -> "—"
    else -> raw.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}

fun formatVerdictLabel(raw: String?): String {
    val normalized = raw?.uppercase()?.trim().orEmpty()
    return when {
        normalized.contains("TACTICAL") -> "Beli Berisiko"
        normalized.contains("ACCUM") -> "Cicil Beli"
        normalized.contains("STRONG") && normalized.contains("BUY") -> "Beli"
        normalized.contains("LAYAK") || normalized.contains("BUY") -> "Beli"
        normalized.contains("TUNGGU") || normalized.contains("WAIT") || normalized.contains("HOLD") -> "Tunggu"
        normalized.contains("HINDARI") || normalized.contains("AVOID") || normalized.contains("SELL") -> "Hindari"
        normalized.isEmpty() -> "—"
        else -> normalized.lowercase().replaceFirstChar { it.uppercase() }
    }
}

@Composable
fun VerdictChip(verdict: String?, modifier: Modifier = Modifier) {
    val normalized = verdict?.uppercase()?.trim().orEmpty()
    val (fg, bg) = when {
        normalized.contains("LAYAK") || normalized.contains("BUY") || normalized.contains("ACCUM") -> EmeraldBullish to EmeraldSurface
        normalized.contains("TUNGGU") || normalized.contains("WAIT") || normalized.contains("HOLD") -> WarmAmber to AmberSurface
        normalized.contains("HINDARI") || normalized.contains("AVOID") || normalized.contains("SELL") -> CoralBearish to CoralSurface
        else -> TextSecondary to ElevatedNavy
    }
    Surface(
        modifier = modifier,
        color = bg,
        shape = CircleShape
    ) {
        Text(
            text = formatVerdictLabel(verdict),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun TerminalTopBar(
    title: String,
    dataSourceMode: DataSourceMode,
    modifier: Modifier = Modifier,
    subtitleBadge: String? = null,
    showBackButton: Boolean = false,
    onBackClick: (() -> Unit)? = null,
    onRefreshClick: (() -> Unit)? = null,
    refreshDescription: String = "Muat ulang data",
    showSettingsAction: Boolean = true,
    onSettingsClick: (() -> Unit)? = null,
    experienceMode: ExperienceMode? = null,
    onExperienceModeChange: ((ExperienceMode) -> Unit)? = null
) {
    val colors = LocalTerminalColors.current
    val isDark = colors.isDark
    val sourceLabel = if (dataSourceMode == DataSourceMode.STANDALONE_YAHOO) "Live" else "Server"
    val sourceColor = if (dataSourceMode == DataSourceMode.STANDALONE_YAHOO) EmeraldBullish else ElectricCyan
    val pulseTransition = rememberInfiniteTransition(label = "live_status_pulse")
    val liveDotAlphaState = pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "live_dot_alpha"
    )

    val titleTint = colors.headerOnSurface
    val iconTint = if (isDark) TextSecondary else colors.headerOnSurface.copy(alpha = 0.94f)
    val refreshTint = if (isDark) ElectricCyan else colors.headerOnSurface

    Surface(
        color = if (isDark) ObsidianBg else SlateSurface,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = if (showBackButton) 0.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (showBackButton && onBackClick != null) {
                            IconButton(
                                onClick = onBackClick,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("topbar_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Kembali",
                                    tint = titleTint
                                )
                            }
                        } else {
                            val cyan = ElectricCyan
                            val emerald = EmeraldBullish
                            val logoBorderBrush = remember(isDark, cyan, emerald, colors.headerOnSurface) {
                                if (isDark) {
                                    Brush.linearGradient(
                                        listOf(
                                            cyan.copy(alpha = 0.45f),
                                            emerald.copy(alpha = 0.40f)
                                        )
                                    )
                                } else {
                                    Brush.linearGradient(
                                        listOf(colors.headerOnSurface, colors.headerOnSurface.copy(alpha = 0.7f))
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isDark) ElevatedNavy else SlateSurface,
                                shadowElevation = if (isDark) 0.dp else 2.dp,
                                border = BorderStroke(1.dp, logoBorderBrush),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_sahambot_mark),
                                        contentDescription = null,
                                        tint = Color.Unspecified,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = titleTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )

                        Surface(
                            color = if (isDark) sourceColor.copy(alpha = 0.16f) else colors.headerOnSurface.copy(alpha = 0.20f),
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                if (isDark) sourceColor.copy(alpha = 0.22f) else colors.headerOnSurface.copy(alpha = 0.35f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .graphicsLayer { alpha = liveDotAlphaState.value }
                                        .background(
                                            if (isDark) sourceColor else colors.headerLiveDot,
                                            CircleShape
                                        )
                                )
                                Text(
                                    text = subtitleBadge ?: sourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isDark) sourceColor else colors.headerOnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (experienceMode != null && onExperienceModeChange != null) {
                            val isPemula = experienceMode == ExperienceMode.PEMULA
                            val pillAccent = if (isPemula) EmeraldBullish else ElectricCyan
                            val nextMode = if (isPemula) ExperienceMode.PRO else ExperienceMode.PEMULA
                            Surface(
                                onClick = { onExperienceModeChange(nextMode) },
                                color = if (isDark) pillAccent.copy(alpha = 0.16f) else pillAccent.copy(alpha = 0.14f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, pillAccent.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 32.dp)
                                    .testTag("topbar_experience_mode_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = if (isPemula) "Pemula" else "Pro",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDark) pillAccent else colors.headerOnSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (onRefreshClick != null) {
                            IconButton(
                                onClick = onRefreshClick,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("topbar_refresh_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = refreshDescription,
                                    tint = refreshTint
                                )
                            }
                        }
                        if (showSettingsAction && onSettingsClick != null) {
                            IconButton(
                                onClick = onSettingsClick,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("nav_settings_topbar")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Pengaturan",
                                    tint = iconTint
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = if (isDark) HairlineBorder.copy(alpha = 0.65f) else HairlineBorder
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompactRegimePillCard(
    regime: RegimeResponse,
    isFromCache: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    quickActionLabel: String? = null,
    onQuickAction: (() -> Unit)? = null
) {
    val colors = LocalTerminalColors.current
    val isDark = colors.isDark
    var expanded by remember { mutableStateOf(false) }
    val isRiskOn = isRegimeBullish(regime.status)
    val isBearish = isRegimeBearish(regime.status)
    val accent = when {
        isRiskOn -> EmeraldBullish
        isBearish -> CoralBearish
        else -> WarmAmber
    }
    val accentBg = when {
        isRiskOn -> EmeraldSurface
        isBearish -> CoralSurface
        else -> AmberSurface
    }
    val exposurePct = ((regime.exposureScale ?: 1.0) * 100.0).roundToInt()
    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(),
        label = "regime_chevron_rotation"
    )

    val lightCardBrush = remember(isRiskOn, colors) {
        if (isRiskOn) {
            Brush.horizontalGradient(listOf(colors.regimeRiskOnStart, colors.regimeRiskOnEnd))
        } else {
            Brush.horizontalGradient(listOf(colors.regimeDefensiveStart, colors.regimeDefensiveEnd))
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 2.dp),
        border = BorderStroke(1.2.dp, accent.copy(alpha = if (isDark) 0.30f else 0.38f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!isDark) Modifier.background(lightCardBrush) else Modifier)
        ) {
            Image(
                painter = painterResource(
                    id = if (isDark) R.drawable.img_market_hero_1795830468498
                    else R.drawable.img_header_fresh_bg_1795834258906
                ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (isDark) 0.18f else 0.28f,
                modifier = Modifier.matchParentSize()
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clip(MaterialTheme.shapes.large)
                        .semantics {
                            role = Role.Button
                            stateDescription = if (expanded) "Detail IHSG terbuka" else "Detail IHSG tertutup"
                        }
                        .clickable { expanded = !expanded }
                        .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = if (isDark) accentBg else SlateSurface.copy(alpha = 0.94f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isRiskOn) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_market_wave),
                                        contentDescription = null,
                                        tint = Color.Unspecified,
                                        modifier = Modifier.size(19.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Shield,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "IHSG ${BeiPricing.formatDecimal(regime.close)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    color = accentBg,
                                    shape = CircleShape
                                ) {
                                    Text(
                                        text = "${formatRegimeStatusLabel(regime.status)} • $exposurePct%",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "MA50 ${BeiPricing.formatPercent(regime.gapPct)}${if (isFromCache) " · Cache" else ""}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (!quickActionLabel.isNullOrBlank() && onQuickAction != null) {
                            Surface(
                                onClick = onQuickAction,
                                color = WarmAmber,
                                shape = CircleShape
                            ) {
                                Text(
                                    text = quickActionLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) ObsidianBg else TextPrimary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("refresh_regime_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Muat ulang rezim IHSG",
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (expanded) "Tutup detail IHSG" else "Lihat detail IHSG",
                            tint = TextSecondary,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(20.dp)
                                .graphicsLayer { rotationZ = chevronRotationState.value }
                        )
                    }
                }

                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(animationSpec = spring()) + fadeIn(),
                    exit = shrinkVertically(animationSpec = spring()) + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = SlateSurface.copy(alpha = 0.88f),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricMiniLabel("Jarak MA50", BeiPricing.formatPercent(regime.gapPct), Modifier.weight(1f))
                                MetricMiniLabel("Gejolak 20H", BeiPricing.formatPercent(regime.vol20Pct, signed = false), Modifier.weight(1f))
                                MetricMiniLabel("Per", regime.asOf ?: "—", Modifier.weight(1f))
                            }
                        }
                        if (!regime.label.isNullOrBlank()) {
                            Text(
                                text = regime.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricMiniLabel(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MetricValueStyle,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun IntradayWarningBanner(asOf: String?, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = AmberSurface.copy(alpha = 0.85f),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = "Data intraday",
                tint = WarmAmber,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Intraday (${asOf ?: "Hari ini"}) • Harga bergerak s.d. 16.15 WIB",
                style = MaterialTheme.typography.labelSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun OfflineCacheBanner(message: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = CyanMuted.copy(alpha = 0.65f),
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = "Mode cache offline",
                tint = ElectricCyan,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary
            )
        }
    }
}

@Composable
fun ServerSetupPromptCard(
    message: String,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Konfigurasi server",
                    tint = ElectricCyan
                )
                Text(
                    text = "Hubungkan Server Analis",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Button(
                onClick = onOpenSettings,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("go_to_settings_button")
            ) {
                Text("Buka Pengaturan", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ErrorStateCard(
    message: String,
    onRetry: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Kesalahan koneksi",
                    tint = CoralBearish
                )
                Text(
                    text = "Gagal Memuat Data",
                    style = MaterialTheme.typography.titleMedium,
                    color = CoralBearish
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRetry,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = "Coba Lagi",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (onOpenSettings != null) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "Pengaturan API",
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val isDark = LocalTerminalColors.current.isDark
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.6f))
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (!isDark) {
                Image(
                    painter = painterResource(id = R.drawable.img_header_fresh_bg_1795834258906),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.16f,
                    modifier = Modifier.matchParentSize()
                )
                val surfaceColor = SlateSurface
                val darkScrim = remember(surfaceColor) {
                    Brush.verticalGradient(
                        colors = listOf(
                            surfaceColor.copy(alpha = 0.18f),
                            surfaceColor.copy(alpha = 0.72f),
                            surfaceColor.copy(alpha = 0.94f)
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(darkScrim)
                )
            } else {
                val cyanMutedColor = CyanMuted
                val lightScrim = remember(cyanMutedColor) {
                    Brush.verticalGradient(
                        colors = listOf(
                            cyanMutedColor.copy(alpha = 0.32f),
                            Color.Transparent
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(lightScrim)
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .background(ElectricCyan.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isDark) ElevatedNavy else SlateSurface,
                        shadowElevation = if (isDark) 0.dp else 2.dp,
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.25f)),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
                if (actionLabel != null && onAction != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = onAction,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = actionLabel,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun WarningBanner(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    isCritical: Boolean = true
) {
    val accent = if (isCritical) CoralBearish else WarmAmber
    val bg = if (isCritical) CoralSurface.copy(alpha = 0.72f) else AmberSurface.copy(alpha = 0.72f)
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = bg,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = title,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary
                )
            }
        }
    }
}
