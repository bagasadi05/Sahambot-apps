package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DividendEntity
import com.example.data.local.ExperienceMode
import com.example.data.remote.RegimeResponse
import com.example.domain.AssistantAction
import com.example.domain.BeginnerEducationCatalog
import com.example.domain.BeiPricing
import com.example.domain.DailyActionItem
import com.example.domain.DailyActionPlan
import com.example.domain.DataAvailabilityStatus
import com.example.domain.IdxMarketHours
import com.example.domain.SectorRegimeLabel
import com.example.domain.SectorRegimeSummary
import com.example.domain.IntermarketMacroSummary
import com.example.domain.MarketBreadthSummary
import com.example.domain.NewsSentimentLabel
import com.example.domain.NewsSentimentSummary
import com.example.domain.SectorQuadrant
import com.example.domain.SectorRotationRow
import com.example.ui.components.IntermarketMacroCard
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
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

private object MarketHeroTokens {
    val ScrimHorizontalStart = Color(0xE60B1520)
    val ScrimHorizontalMid = Color(0xBD0B1520)
    val ScrimHorizontalEnd = Color(0x730B1520)
    val ScrimVerticalStart = Color(0x330B1520)
    val ScrimVerticalMid = Color(0x660B1520)
    val ScrimVerticalEnd = Color(0xCC0B1520)
    val PillSurface = Color(0xB30F172A)
    val OnDarkPrimary = Color(0xFFF8FAFC)
    val OnDarkSecondary = Color(0xFFE2E8F0)
    val OnDarkMuted = Color(0xFFCBD5E1)
    val DotClosed = Color(0xFF94A3B8)
    val AccentBullish = Color(0xFF34D399)
    val AccentDefensive = Color(0xFFFBBF24)
    val AccentBearish = Color(0xFFF87171)
}

private val ISO_DATE_UTC_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }
}

private fun calendarDaysBetweenIso(startIso: String, endIso: String): Int? {
    val sdf = ISO_DATE_UTC_FORMAT.get()
        ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }
    val startMs = runCatching { sdf.parse(startIso.trim())?.time }.getOrNull() ?: return null
    val endMs = runCatching { sdf.parse(endIso.trim())?.time }.getOrNull() ?: return null
    return ((endMs - startMs) / 86_400_000L).toInt()
}

/**
 * Tab 1 — Pasar (Makro IHSG, Market Breadth, Heatmap Rotasi 11 Sektor IDX-IC, Sentimen Berita Makro & Agenda 14H).
 */
@Composable
fun MarketOverviewScreen(
    experienceMode: ExperienceMode,
    activeCapitalIdr: Double,
    regime: RegimeResponse?,
    breadth: MarketBreadthSummary?,
    sectorRotation: List<SectorRotationRow>,
    macroNews: NewsSentimentSummary?,
    isLoadingMacroNews: Boolean,
    dividends: List<DividendEntity>,
    onSelectCapitalPreset: (Double) -> Unit,
    onRefreshMarket: () -> Unit,
    onRefreshMacroNews: () -> Unit,
    onOpenTicker: (String) -> Unit,
    onNavigateTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
    intermarketMacro: IntermarketMacroSummary? = null,
    isLoadingIntermarket: Boolean = false,
    onRefreshIntermarket: () -> Unit = {},
    defaultRiskPct: Double = 1.0,
    onAddDividend: ((ticker: String, stockName: String, lots: Int, dividendPerShare: Double, taxPct: Double, payDateWib: String, notes: String) -> Unit)? = null,
    onDeleteDividend: ((Long) -> Unit)? = null,
    dailyActionPlan: DailyActionPlan? = null,
    sectorRegimeList: List<SectorRegimeSummary> = emptyList(),
    showSectorRegime: Boolean = true
) {
    val session = IdxMarketHours.currentSession()
    val todayWib = IdxMarketHours.formatDateWib()
    val upcomingDividends = remember(dividends, todayWib) {
        dividends
            .mapNotNull { div ->
                val days = calendarDaysBetweenIso(todayWib, div.payDateWib) ?: return@mapNotNull null
                if (days in 0..14) div to days else null
            }
            .sortedBy { it.second }
    }
    val activeSectors = remember(sectorRotation) {
        sectorRotation.filter { it.stockCount > 0 }
    }
    var beginnerGuideExpanded by rememberSaveable { mutableStateOf(false) }
    var sectorHeatmapExpanded by rememberSaveable { mutableStateOf(false) }
    var showAddDividendDialog by rememberSaveable { mutableStateOf(false) }

    if (showAddDividendDialog && onAddDividend != null) {
        AddDividendDialog(
            defaultDateWib = todayWib,
            onDismiss = { showAddDividendDialog = false },
            onConfirm = { ticker, lots, dps, taxPct, payDateWib, notes ->
                onAddDividend(ticker, "", lots, dps, taxPct, payDateWib, notes)
                showAddDividendDialog = false
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("market_overview_list"),
        contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Editorial Hero Banner — IHSG Status & 1-Line Market Pulse
        item(key = "market_editorial_hero", contentType = "market_hero") {
            val isDefensive = regime?.status?.equals("DEFENSIVE", ignoreCase = true) == true
            val accent = if (isDefensive) WarmAmber else EmeraldBullish
            val statusLabel = regime?.label ?: if (isDefensive) "DEFENSIF" else "RISK-ON"
            val heroAccentBright = if (isDefensive) MarketHeroTokens.AccentDefensive else MarketHeroTokens.AccentBullish
            val pulseLine = if (isDefensive) {
                "Mode bertahan • Batasi eksposur & pilih defensif"
            } else {
                "Tren kondusif • Fokus pemimpin sektor & likuiditas"
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 144.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 144.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_hero_pasar_editorial),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        // Smooth dark gradient scrim for crisp legibility in both Light & Dark themes
                        val horizontalScrim = remember(
                            MarketHeroTokens.ScrimHorizontalStart,
                            MarketHeroTokens.ScrimHorizontalMid,
                            MarketHeroTokens.ScrimHorizontalEnd
                        ) {
                            Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to MarketHeroTokens.ScrimHorizontalStart,
                                    0.55f to MarketHeroTokens.ScrimHorizontalMid,
                                    1.0f to MarketHeroTokens.ScrimHorizontalEnd
                                )
                            )
                        }
                        val verticalScrim = remember(
                            MarketHeroTokens.ScrimVerticalStart,
                            MarketHeroTokens.ScrimVerticalMid,
                            MarketHeroTokens.ScrimVerticalEnd
                        ) {
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to MarketHeroTokens.ScrimVerticalStart,
                                    0.65f to MarketHeroTokens.ScrimVerticalMid,
                                    1.0f to MarketHeroTokens.ScrimVerticalEnd
                                )
                            )
                        }
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(horizontalScrim)
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(verticalScrim)
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 144.dp)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Top row: Live session eyebrow + Regime badge
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(if (session.isOpen) MarketHeroTokens.AccentBullish else MarketHeroTokens.DotClosed)
                                    )
                                    Text(
                                        text = "IHSG • ${session.label}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MarketHeroTokens.OnDarkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Surface(
                                    color = MarketHeroTokens.PillSurface,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, heroAccentBright.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = statusLabel,
                                        color = heroAccentBright,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            // Bottom block: Big tabular IHSG figure + Gap pill + 1-line pulse
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    val closeText = remember(regime?.close) {
                                        regime?.close?.let { String.format(Locale.US, "%,.1f", it) } ?: "Memuat..."
                                    }
                                    Text(
                                        text = closeText,
                                        style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = MarketHeroTokens.OnDarkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    regime?.gapPct?.let { gap ->
                                        val gapColor = if (gap >= 0.0) MarketHeroTokens.AccentBullish else MarketHeroTokens.AccentBearish
                                        val gapText = remember(gap) { "Gap ${String.format(Locale.US, "%+.2f%%", gap)}" }
                                        Surface(
                                            color = MarketHeroTokens.PillSurface,
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, gapColor.copy(alpha = 0.45f))
                                        ) {
                                            Text(
                                                text = gapText,
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.Bold,
                                                color = gapColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = pulseLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MarketHeroTokens.OnDarkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Compact Risk Guardrail & Pro SMA Strip
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = null,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val exposureScale = (regime?.exposureScale?.takeIf { it.isFinite() && it > 0.0 }
                                ?: if (isDefensive) 0.5 else 1.0).coerceIn(0.1, 1.0)
                            val effectiveRiskPct = defaultRiskPct.coerceIn(0.1, 10.0)
                            val effectiveRiskText = remember(effectiveRiskPct) {
                                String.format(Locale.US, "%.1f%%", effectiveRiskPct)
                            }
                            val maxAllocationPct = (exposureScale * 100.0).roundToInt()
                            CompactRuleTile(
                                label = "Maks Risiko",
                                value = effectiveRiskText,
                                unit = "/ trade",
                                accentColor = accent,
                                modifier = Modifier.weight(1f)
                            )
                            CompactRuleTile(
                                label = "Maks Alokasi",
                                value = "$maxAllocationPct%",
                                unit = "ekuitas",
                                accentColor = ElectricCyan,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (experienceMode == ExperienceMode.PRO) {
                            val sma50Text = remember(regime?.sma50) {
                                regime?.sma50?.let { String.format(Locale.US, "%,.0f", it) } ?: "-"
                            }
                            val sma200Text = remember(regime?.sma200) {
                                regime?.sma200?.let { String.format(Locale.US, "%,.0f", it) } ?: "-"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MiniStatChip(
                                    label = "SMA50",
                                    value = sma50Text,
                                    modifier = Modifier.weight(1f)
                                )
                                MiniStatChip(
                                    label = "SMA200",
                                    value = sma200Text,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (dailyActionPlan != null) {
            item(key = "daily_action_plan_card", contentType = "daily_action_plan") {
                DailyActionPlanCard(
                    plan = dailyActionPlan,
                    onOpenTicker = onOpenTicker
                )
            }
        }

        // 2. Mode Pemula: Panduan Cepat & Preset Modal
        if (experienceMode == ExperienceMode.PEMULA) {
            item(key = "market_beginner_guide", contentType = "beginner_guide") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { beginnerGuideExpanded = !beginnerGuideExpanded }
                        ) {
                            Surface(
                                color = CyanMuted,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.size(32.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.School,
                                        contentDescription = null,
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Panduan Pemula & Modal",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (beginnerGuideExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = if (beginnerGuideExpanded) "Sembunyikan panduan" else "Tampilkan panduan",
                                tint = TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // Horizontal capital preset chips (>=48dp touch targets)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BeginnerEducationCatalog.capitalPresets.forEach { preset ->
                                val selected = abs(activeCapitalIdr - preset.amountIdr) < 1_000.0
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectCapitalPreset(preset.amountIdr) },
                                    label = {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyanMuted,
                                        selectedLabelColor = ElectricCyan
                                    ),
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }

                        AnimatedVisibility(visible = beginnerGuideExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                                // Compact scannable step pills (>=48dp touch height)
                                BeginnerEducationCatalog.fiveStepBeginnerGuide.forEach { step ->
                                Surface(
                                    color = ElevatedNavy.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onNavigateTab(step.targetTabIndex) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = CyanMuted,
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "${step.stepNumber}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                    fontWeight = FontWeight.Bold,
                                                    color = ElectricCyan
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = step.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = step.shortSummary,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2b. Makro Intermarket Global (Collapsible secondary detail)
        item(key = "intermarket_macro_card", contentType = "intermarket_macro") {
            com.example.ui.components.CollapsibleSectionCard(
                title = "Makro Intermarket Global",
                subtitle = "USD/IDR, US10Y, Emas, Brent & S&P 500",
                icon = Icons.Rounded.Public,
                badgeText = if (isLoadingIntermarket) "Memuat..." else intermarketMacro?.let { "${it.assets.size} Aset" },
                badgeColor = ElectricCyan,
                iconTint = ElectricCyan,
                initiallyExpanded = false,
                saveKey = "market_intermarket_macro",
                headerTestTag = "market_intermarket_collapsible_header"
            ) {
                IntermarketMacroCard(
                    summary = intermarketMacro,
                    isLoading = isLoadingIntermarket,
                    onRefresh = onRefreshIntermarket
                )
            }
        }

        // 3. Compact Market Breadth Segmented Bar (collapsed in PEMULA mode to keep above-the-fold focused)
        if (breadth != null) {
            item(key = "market_breadth_card", contentType = "market_breadth") {
                val isPositiveBreadth = breadth.breadthRatioPct >= 50.0
                if (experienceMode == ExperienceMode.PEMULA) {
                    val breadthSubtitle = remember(breadth.advancing, breadth.unchanged, breadth.declining) {
                        "${breadth.advancing} Naik • ${breadth.unchanged} Stagnan • ${breadth.declining} Turun"
                    }
                    val breadthBadgeText = remember(breadth.breadthRatioPct) {
                        "${String.format(Locale.US, "%.0f", breadth.breadthRatioPct)}% Menguat"
                    }
                    com.example.ui.components.CollapsibleSectionCard(
                        title = "Market Breadth",
                        subtitle = breadthSubtitle,
                        icon = Icons.AutoMirrored.Rounded.TrendingUp,
                        badgeText = breadthBadgeText,
                        badgeColor = if (isPositiveBreadth) EmeraldBullish else CoralBearish,
                        badgeBg = if (isPositiveBreadth) EmeraldSurface else CoralSurface,
                        iconTint = if (isPositiveBreadth) EmeraldBullish else CoralBearish,
                        initiallyExpanded = false,
                        saveKey = "market_breadth_pemula",
                        headerTestTag = "market_breadth_collapsible_header"
                    ) {
                        MarketBreadthCard(breadth = breadth)
                    }
                } else {
                    MarketBreadthCard(breadth = breadth)
                }
            }
        }

        // 3b. Peta Regime Sektor IDX (Collapsible so it does not visually duplicate Sector Heatmap)
        if (showSectorRegime) {
            item(key = "market_sector_regime_card", contentType = "sector_regime") {
                com.example.ui.components.CollapsibleSectionCard(
                    title = "Regime Sektor IDX (RS 20H)",
                    subtitle = "Kekuatan relatif lintas sektor terhadap IHSG",
                    icon = Icons.AutoMirrored.Rounded.TrendingUp,
                    badgeText = "${sectorRegimeList.size} Sektor",
                    badgeColor = EmeraldBullish,
                    iconTint = EmeraldBullish,
                    initiallyExpanded = false,
                    saveKey = "market_sector_regime",
                    headerTestTag = "market_sector_regime_collapsible_header"
                ) {
                    PureMarketSectorRegimeCard(
                        sectorRegimeList = sectorRegimeList
                    )
                }
            }
        }

        // 4. 11-Sector IDX-IC 2-Column Visual Heatmap Tile Grid (Collapsible secondary detail)
        item(key = "sector_heatmap_card", contentType = "sector_heatmap") {
            val strongSectorsCount = remember(activeSectors) {
                activeSectors.count {
                    it.quadrant == SectorQuadrant.LEADING || it.quadrant == SectorQuadrant.IMPROVING
                }
            }
            val summaryText = if (activeSectors.isEmpty()) {
                "Memindai"
            } else {
                "$strongSectorsCount/${activeSectors.size} Kuat"
            }
            val summaryColor = when {
                activeSectors.isEmpty() -> TextMuted
                strongSectorsCount > 0 -> EmeraldBullish
                else -> WarmAmber
            }
            val summaryBg = when {
                activeSectors.isEmpty() -> ElevatedNavy
                strongSectorsCount > 0 -> EmeraldSurface
                else -> AmberSurface
            }

            if (experienceMode == ExperienceMode.PEMULA) {
                com.example.ui.components.CollapsibleSectionCard(
                    title = "Heatmap 11 Sektor IDX-IC",
                    subtitle = "Rotasi kekuatan 11 sektor bursa",
                    icon = Icons.Rounded.AutoGraph,
                    badgeText = summaryText,
                    badgeColor = summaryColor,
                    badgeBg = summaryBg.copy(alpha = 0.7f),
                    iconTint = VioletPoc,
                    initiallyExpanded = false,
                    saveKey = "market_sector_heatmap_pemula",
                    headerTestTag = "market_sector_heatmap_collapsible_header"
                ) {
                    SectorHeatmapCard(
                        activeSectors = activeSectors,
                        summaryText = summaryText,
                        summaryColor = summaryColor,
                        summaryBg = summaryBg,
                        expanded = true,
                        onToggleExpanded = null,
                        onRefreshMarket = onRefreshMarket,
                        onOpenTicker = onOpenTicker
                    )
                }
            } else {
                SectorHeatmapCard(
                    activeSectors = activeSectors,
                    summaryText = summaryText,
                    summaryColor = summaryColor,
                    summaryBg = summaryBg,
                    expanded = sectorHeatmapExpanded,
                    onToggleExpanded = { sectorHeatmapExpanded = !sectorHeatmapExpanded },
                    onRefreshMarket = onRefreshMarket,
                    onOpenTicker = onOpenTicker
                )
            }
        }

        // 5. Top 3 Macro News Headlines with 1-Word Sentiment Pills
        item(key = "macro_news_card", contentType = "macro_news") {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = null,
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Newspaper,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Berita Makro",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            macroNews?.let { summary ->
                                val (oColor, oBg) = sentimentColors(summary.overallLabel)
                                Spacer(Modifier.width(8.dp))
                                Surface(color = oBg, shape = RoundedCornerShape(999.dp)) {
                                    Text(
                                        text = summary.overallLabel.labelId,
                                        color = oColor,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onRefreshMacroNews, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Segarkan Berita",
                                tint = ElectricCyan
                            )
                        }
                    }

                    if (isLoadingMacroNews) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ElectricCyan)
                    }

                    val topArticles = macroNews?.articles?.take(3).orEmpty()
                    if (topArticles.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            topArticles.forEach { art ->
                                val (sColor, sBg) = sentimentColors(art.sentiment)
                                Surface(
                                    color = ElevatedNavy.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = art.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TextPrimary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = art.source,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Surface(color = sBg, shape = RoundedCornerShape(999.dp)) {
                                            Text(
                                                text = art.sentiment.labelId,
                                                color = sColor,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "Ketuk segarkan untuk berita makro.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 6. Kalender Agenda & Ex-Date Dividen 14 Hari ke Depan
        item(key = "upcoming_dividends_card", contentType = "upcoming_dividends") {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = null,
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.EventNote,
                                contentDescription = null,
                                tint = WarmAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Dividen 14 Hari",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (onAddDividend != null) {
                            Surface(
                                color = AmberSurface,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { showAddDividendDialog = true }
                                    .testTag("btn_add_dividend")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = WarmAmber,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Catat Dividen",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = WarmAmber,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    if (upcomingDividends.isEmpty()) {
                        Text(
                            text = if (dividends.isEmpty()) {
                                "Belum ada dividen 14 hari ke depan."
                            } else {
                                "Belum ada dividen 14 hari (${dividends.size} di kalender)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            upcomingDividends.forEach { (div, dLeft) ->
                                val divDetailText = remember(div.dividendPerShare, div.lots, div.netAmountIdr) {
                                    "${BeiPricing.formatPriceIdr(div.dividendPerShare)}/lbr • ${div.lots} lot • Net ${BeiPricing.formatIdr(div.netAmountIdr)}"
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(ElevatedNavy.copy(alpha = 0.55f))
                                        .clickable { onOpenTicker(div.ticker) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    ) {
                                        Text(
                                            text = "${div.ticker} • ${div.payDateWib}",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = divDetailText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Surface(color = AmberSurface, shape = RoundedCornerShape(999.dp)) {
                                            Text(
                                                text = if (dLeft == 0) "HARI INI" else "H-$dLeft",
                                                color = WarmAmber,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                        if (onDeleteDividend != null) {
                                            IconButton(
                                                onClick = { onDeleteDividend(div.id) },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Hapus dividen ${div.ticker}",
                                                    tint = TextMuted,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "market_bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(14.dp)) }
    }
}

@Composable
private fun MarketBreadthCard(
    breadth: MarketBreadthSummary,
    modifier: Modifier = Modifier
) {
    val (advWeight, uncWeight, decWeight) = remember(breadth.advancing, breadth.unchanged, breadth.declining) {
        val total = (breadth.advancing + breadth.unchanged + breadth.declining).coerceAtLeast(1)
        Triple(
            (breadth.advancing.toFloat() / total).coerceAtLeast(0.001f),
            (breadth.unchanged.toFloat() / total).coerceAtLeast(0.001f),
            (breadth.declining.toFloat() / total).coerceAtLeast(0.001f)
        )
    }
    val isPositiveBreadth = breadth.breadthRatioPct >= 50.0
    val ratioBadgeText = remember(breadth.breadthRatioPct) {
        "${String.format(Locale.US, "%.0f", breadth.breadthRatioPct)}% Menguat"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("market_breadth_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Market Breadth",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Surface(
                    color = if (isPositiveBreadth) EmeraldSurface else CoralSurface,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = ratioBadgeText,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = if (isPositiveBreadth) EmeraldBullish else CoralBearish,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // 3-Segment visual breadth bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp)),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (breadth.advancing > 0) {
                    Box(
                        modifier = Modifier
                            .weight(advWeight)
                            .fillMaxHeight()
                            .background(EmeraldBullish)
                    )
                }
                if (breadth.unchanged > 0) {
                    Box(
                        modifier = Modifier
                            .weight(uncWeight)
                            .fillMaxHeight()
                            .background(TextMuted.copy(alpha = 0.45f))
                    )
                }
                if (breadth.declining > 0) {
                    Box(
                        modifier = Modifier
                            .weight(decWeight)
                            .fillMaxHeight()
                            .background(CoralBearish)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                BreadthLegendChip(label = "Naik", count = breadth.advancing, color = EmeraldBullish)
                BreadthLegendChip(label = "Stagnan", count = breadth.unchanged, color = TextMuted)
                BreadthLegendChip(label = "Turun", count = breadth.declining, color = CoralBearish)
            }
        }
    }
}

@Composable
private fun SectorHeatmapCard(
    activeSectors: List<SectorRotationRow>,
    summaryText: String,
    summaryColor: Color,
    summaryBg: Color,
    expanded: Boolean,
    onToggleExpanded: (() -> Unit)?,
    onRefreshMarket: () -> Unit,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("sector_heatmap_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (onToggleExpanded != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleExpanded),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoGraph,
                            contentDescription = null,
                            tint = VioletPoc,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Heatmap 11 Sektor IDX-IC",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = summaryBg.copy(alpha = 0.7f),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, summaryColor.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = summaryText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = summaryColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (expanded) "Tutup heatmap sektor" else "Buka heatmap sektor",
                            tint = TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (onToggleExpanded != null) {
                        HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ketuk sektor untuk buka saham pemimpin",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        IconButton(onClick = onRefreshMarket, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Segarkan Sektor",
                                tint = ElectricCyan
                            )
                        }
                    }

                    if (activeSectors.isEmpty()) {
                        Text(
                            text = "Memindai 11 sektor IDX-IC...",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        val sectorPairs = remember(activeSectors) { activeSectors.chunked(2) }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            sectorPairs.forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    pair.forEach { row ->
                                        SectorHeatmapTile(
                                            row = row,
                                            onOpenTicker = onOpenTicker,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddDividendDialog(
    defaultDateWib: String,
    onDismiss: () -> Unit,
    onConfirm: (ticker: String, lots: Int, dps: Double, taxPct: Double, payDateWib: String, notes: String) -> Unit
) {
    var tickerInput by rememberSaveable { mutableStateOf("") }
    var lotsInput by rememberSaveable { mutableStateOf("1") }
    var dpsInput by rememberSaveable { mutableStateOf("") }
    var taxInput by rememberSaveable { mutableStateOf("10") }
    var dateInput by rememberSaveable { mutableStateOf(defaultDateWib) }
    var notesInput by rememberSaveable { mutableStateOf("") }

    val cleanTicker = tickerInput.trim().uppercase(Locale.US).removeSuffix(".JK")
    val lots = lotsInput.toIntOrNull() ?: 0
    val dps = dpsInput.replace(',', '.').toDoubleOrNull() ?: 0.0
    val taxPct = (taxInput.replace(',', '.').toDoubleOrNull() ?: 10.0).coerceIn(0.0, 50.0)
    val dateValid = calendarDaysBetweenIso(defaultDateWib, dateInput.trim()) != null
    val isValid = cleanTicker.length >= 3 && lots > 0 && dps > 0.0 && dateValid
    val previewNet = if (lots > 0 && dps > 0.0) {
        lots * BeiPricing.SHARES_PER_LOT * dps * (1.0 - taxPct / 100.0)
    } else 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = {
            Text(
                text = "Catat Jadwal Dividen",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = tickerInput,
                    onValueChange = { tickerInput = it.filter { ch -> ch.isLetterOrDigit() || ch == '.' }.take(8) },
                    label = { Text("Kode Saham (cth. BBCA)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = lotsInput,
                        onValueChange = { lotsInput = it.filter { ch -> ch.isDigit() }.take(7) },
                        label = { Text("Lot") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = dpsInput,
                        onValueChange = { dpsInput = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(10) },
                        label = { Text("Div/Lbr (Rp)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1.3f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = dateInput,
                        onValueChange = { dateInput = it.take(10) },
                        label = { Text("Ex-Date (YYYY-MM-DD)") },
                        isError = dateInput.isNotBlank() && !dateValid,
                        singleLine = true,
                        modifier = Modifier.weight(1.5f)
                    )
                    OutlinedTextField(
                        value = taxInput,
                        onValueChange = { taxInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5) },
                        label = { Text("Pajak %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.9f)
                    )
                }
                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it.take(80) },
                    label = { Text("Catatan (opsional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (previewNet > 0.0) {
                    Text(
                        text = "Estimasi Net: ${BeiPricing.formatIdr(previewNet)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldBullish
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(cleanTicker, lots, dps, taxPct, dateInput.trim(), notesInput.trim()) },
                enabled = isValid,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = ObsidianBg)
            ) {
                Text(
                    text = "Simpan",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Batal",
                    color = TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun CompactRuleTile(
    label: String,
    value: String,
    unit: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ElevatedNavy.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun BreadthLegendChip(
    label: String,
    count: Int,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$label $count",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SectorHeatmapTile(
    row: SectorRotationRow,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val (qColor, qBg) = when (row.quadrant) {
        SectorQuadrant.LEADING -> EmeraldBullish to EmeraldSurface
        SectorQuadrant.IMPROVING -> ElectricCyan to CyanMuted
        SectorQuadrant.WEAKENING -> WarmAmber to AmberSurface
        SectorQuadrant.LAGGING -> CoralBearish to CoralSurface
    }
    val quadrantWord = row.quadrant.labelId.substringBefore(" ")

    Surface(
        color = qBg.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, qColor.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .heightIn(min = 84.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = row.topTicker != null) {
                row.topTicker?.let(onOpenTicker)
            }
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = row.sector.labelId,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                Surface(color = qBg, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = quadrantWord,
                        color = qColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            val rs20dText = remember(row.avgRs20dPct) {
                String.format(Locale.US, "%+.1f%%", row.avgRs20dPct)
            }
            Text(
                text = rs20dText,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = qColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = row.topTicker ?: "-",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "PS ${row.avgPowerScore}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MiniStatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = ElevatedNavy.copy(alpha = 0.6f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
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
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun sentimentColors(label: NewsSentimentLabel): Pair<Color, Color> = when (label) {
    NewsSentimentLabel.POSITIF -> EmeraldBullish to EmeraldSurface
    NewsSentimentLabel.NEGATIF -> CoralBearish to CoralSurface
    NewsSentimentLabel.CAMPURAN -> WarmAmber to AmberSurface
    NewsSentimentLabel.NETRAL -> TextSecondary to ElevatedNavy
}


@Composable
private fun DailyActionPlanCard(
    plan: DailyActionPlan,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val hasUrgent = plan.portfolioActions.any { it.action.isUrgent }
    val borderColor = when {
        hasUrgent -> CoralBearish.copy(alpha = 0.50f)
        plan.isRiskOff -> WarmAmber.copy(alpha = 0.48f)
        else -> ElectricCyan.copy(alpha = 0.35f)
    }
    val regimeColor = if (plan.isRiskOff) WarmAmber else EmeraldBullish

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("daily_action_plan_card"),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Rencana Aksi Hari Ini",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = regimeColor.copy(alpha = 0.16f),
                    shape = CircleShape,
                    border = BorderStroke(0.75.dp, regimeColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = plan.regimeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = regimeColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = plan.summaryHeadline,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            if (!plan.hasAnyAction) {
                Surface(
                    color = ElevatedNavy.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.75.dp, HairlineBorder)
                ) {
                    Text(
                        text = "Belum ada aksi atau peluang baru. Pantau watchlist.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            } else {
                if (plan.portfolioActions.isNotEmpty()) {
                    Text(
                        text = "Aksi Portofolio (${plan.portfolioActions.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (hasUrgent) CoralBearish else WarmAmber
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        plan.portfolioActions.forEach { item ->
                            DailyActionItemRow(
                                item = item,
                                onClick = { onOpenTicker(item.ticker) }
                            )
                        }
                    }
                }

                if (plan.buyOpportunities.isNotEmpty()) {
                    if (plan.portfolioActions.isNotEmpty()) {
                        HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.75f))
                    }
                    Text(
                        text = if (plan.isRiskOff) {
                            "Kandidat Taktis (${plan.buyOpportunities.size})"
                        } else {
                            "Peluang Beli Teratas (${plan.buyOpportunities.size})"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (plan.isRiskOff) WarmAmber else EmeraldBullish
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        plan.buyOpportunities.forEach { item ->
                            DailyActionItemRow(
                                item = item,
                                onClick = { onOpenTicker(item.ticker) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyActionItemRow(
    item: DailyActionItem,
    onClick: () -> Unit
) {
    val isDark = LocalTerminalColors.current.isDark
    val (badgeBg, badgeFg, rowBorder) = when (item.action) {
        AssistantAction.JUAL_CUT_LOSS,
        AssistantAction.HINDARI -> Triple(
            CoralBearish,
            if (isDark) ObsidianBg else MaterialTheme.colorScheme.onError,
            CoralBearish.copy(alpha = 0.40f)
        )
        AssistantAction.JUAL_AMBIL_PROFIT,
        AssistantAction.BELI -> Triple(
            EmeraldBullish,
            if (isDark) ObsidianBg else MaterialTheme.colorScheme.onSecondary,
            EmeraldBullish.copy(alpha = 0.35f)
        )
        AssistantAction.BELI_TAKTIS,
        AssistantAction.TAHAN_NAIKKAN_SL,
        AssistantAction.TAHAN_TUNGGU -> Triple(
            WarmAmber,
            if (isDark) ObsidianBg else TextPrimary,
            WarmAmber.copy(alpha = 0.40f)
        )
        AssistantAction.TAHAN_PANTAU -> Triple(
            ElectricCyan,
            if (isDark) ObsidianBg else MaterialTheme.colorScheme.onPrimary,
            ElectricCyan.copy(alpha = 0.35f)
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("daily_action_item_${item.ticker}"),
        color = ElevatedNavy.copy(alpha = 0.72f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.75.dp, rowBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.ticker,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Surface(
                        color = badgeBg,
                        shape = CircleShape
                    ) {
                        Text(
                            text = item.action.shortBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    if (item.name.isNotBlank()) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
                Text(
                    text = item.headline,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.detailLine.isNotBlank()) {
                    Text(
                        text = item.detailLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val pnl = item.unrealizedPnlPct?.takeIf { it.isFinite() }
                if (pnl != null) {
                    Text(
                        text = BeiPricing.formatPercent(pnl),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = if (pnl >= 0.0) EmeraldBullish else CoralBearish,
                        maxLines = 1
                    )
                } else if (item.powerScore != null) {
                    Text(
                        text = "PS ${item.powerScore}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan,
                        maxLines = 1
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}


@Composable
private fun PureMarketSectorRegimeCard(
    sectorRegimeList: List<SectorRegimeSummary>,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("market_sector_regime_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Peta Regime Sektor IDX",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Pure-Market • % > MA20 & Median RS20D",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (sectorRegimeList.isEmpty()) {
                Text(
                    text = "Memindai regime sektor IDX...",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sectorRegimeList.forEach { summary ->
                        val (badgeAccent, badgeBg) = when (summary.regime) {
                            SectorRegimeLabel.AKUMULASI -> EmeraldBullish to EmeraldSurface
                            SectorRegimeLabel.NETRAL -> WarmAmber to AmberSurface
                            SectorRegimeLabel.DISTRIBUSI -> CoralBearish to CoralSurface
                        }
                        val metricsLine = remember(summary.pctAboveMa20, summary.medianRs20d) {
                            val ma20Text = summary.pctAboveMa20?.let {
                                String.format(Locale.US, ">MA20 %.0f%%", it)
                            } ?: ">MA20 N/A"
                            val rs20Text = summary.medianRs20d?.let {
                                String.format(Locale.US, "Med RS20D %+.1f%%", it)
                            } ?: "Med RS20D N/A"
                            "$ma20Text • $rs20Text"
                        }
                        val isSmallSample = summary.stockCount < summary.minSampleRequired ||
                            summary.dataStatus == DataAvailabilityStatus.PARTIAL ||
                            summary.dataStatus == DataAvailabilityStatus.INSUFFICIENT_HISTORY

                        Surface(
                            color = ElevatedNavy.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.75.dp, HairlineBorder.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${summary.sector.labelId} (${summary.stockCount})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    Surface(
                                        color = badgeBg.copy(alpha = 0.85f),
                                        shape = CircleShape,
                                        border = BorderStroke(0.75.dp, badgeAccent.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .semantics(mergeDescendants = true) {}
                                            .testTag("sector_regime_badge_${summary.sector.name}")
                                    ) {
                                        Text(
                                            text = summary.regime.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeAccent,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = metricsLine,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isSmallSample) {
                                    Text(
                                        text = "Sampel kecil (${summary.stockCount}/${summary.minSampleRequired}) — hati-hati",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = WarmAmber,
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
    }
}
