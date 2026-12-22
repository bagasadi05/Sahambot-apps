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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.example.R
import com.example.SahamBotApplication
import com.example.data.local.DataSourceMode
import com.example.data.remote.AlphaLiveProgressDto
import com.example.data.remote.AlphaWarehouseStatusDto
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.MlShadowReportDto
import com.example.data.remote.PostFreezeReadinessResponseDto
import com.example.data.remote.ShadowV2RankingsResponseDto
import com.example.data.remote.ShadowV2ReportDto
import com.example.data.remote.StockbitCronSessionStatusDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.example.data.local.ExperienceMode
import com.example.data.local.SignalHistoryEntity
import com.example.domain.BeginnerEducationCatalog
import com.example.domain.BeiPricing
import com.example.domain.GlossaryCategory
import com.example.domain.GlossaryEntry
import com.example.domain.LiveScorecardSummary
import com.example.domain.WalkForwardBacktestResult
import com.example.ui.components.MiniExposureArcGauge
import com.example.ui.components.PostFreezeReadinessCard
import com.example.ui.components.ShadowV2HeadToHeadCard
import com.example.ui.components.WalkForwardPortfolioBacktestSection
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import java.util.Locale

/**
 * Tab 5 — Riset (Backtest 2 Tahun, Scorecard Live /jejak, Kamus & Edukasi /belajar, Walk-Forward).
 */
@Composable
fun ResearchHubScreen(
    experienceMode: ExperienceMode,
    liveScorecard: LiveScorecardSummary?,
    signalHistory: List<SignalHistoryEntity>,
    isLoadingScorecard: Boolean,
    onRefreshScorecard: () -> Unit,
    onNavigateTab: (Int) -> Unit,
    backtestContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    walkForwardResult: WalkForwardBacktestResult? = null,
    isRunningWalkForward: Boolean = false,
    activeCapitalIdr: Double = 10_000_000.0,
    onRunWalkForward: () -> Unit = {}
) {
    val visibleTabs = remember(experienceMode) {
        if (experienceMode == ExperienceMode.PEMULA) {
            listOf(ResearchSubTab.GLOSSARY, ResearchSubTab.SCORECARD)
        } else {
            listOf(
                ResearchSubTab.BACKTEST,
                ResearchSubTab.SCORECARD,
                ResearchSubTab.GLOSSARY,
                ResearchSubTab.WALK_FORWARD
            )
        }
    }
    var selectedTabName by rememberSaveable {
        mutableStateOf(
            if (experienceMode == ExperienceMode.PEMULA) ResearchSubTab.GLOSSARY.name else ResearchSubTab.BACKTEST.name
        )
    }
    LaunchedEffect(experienceMode) {
        val current = runCatching { ResearchSubTab.valueOf(selectedTabName) }.getOrNull()
        if (current == null || current !in visibleTabs) {
            selectedTabName = visibleTabs.first().name
        }
    }
    val activeTab = remember(selectedTabName, visibleTabs) {
        val parsed = runCatching { ResearchSubTab.valueOf(selectedTabName) }.getOrNull()
        if (parsed != null && parsed in visibleTabs) parsed else visibleTabs.first()
    }
    val selectedTabIndex = visibleTabs.indexOf(activeTab).coerceAtLeast(0)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        ResearchEditorialHeroBanner(
            experienceMode = experienceMode,
            maturedSignals = liveScorecard?.maturedCount ?: 0,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp)
        )

        ScrollableTabRow(
            selectedTabIndex = selectedTabIndex,
            edgePadding = 12.dp,
            containerColor = SlateSurface,
            contentColor = ElectricCyan
        ) {
            visibleTabs.forEach { tab ->
                val isSelected = activeTab == tab
                Tab(
                    selected = isSelected,
                    onClick = { selectedTabName = tab.name },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tab.testTag),
                    text = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        when (activeTab) {
            ResearchSubTab.BACKTEST -> backtestContent()
            ResearchSubTab.SCORECARD -> LiveScorecardSubTab(
                experienceMode = experienceMode,
                scorecard = liveScorecard,
                history = signalHistory,
                isLoading = isLoadingScorecard,
                onRefresh = onRefreshScorecard
            )
            ResearchSubTab.GLOSSARY -> EducationGlossarySubTab(
                onNavigateTab = onNavigateTab
            )
            ResearchSubTab.WALK_FORWARD -> WalkForwardPortfolioBacktestSection(
                result = walkForwardResult,
                isRunning = isRunningWalkForward,
                capitalIdr = activeCapitalIdr,
                onRunWalkForward = onRunWalkForward
            )
        }
    }
}

private enum class ResearchSubTab(val label: String, val testTag: String) {
    BACKTEST("Backtest 2T", "research_tab_backtest"),
    SCORECARD("Scorecard", "research_tab_scorecard"),
    GLOSSARY("Kamus / Belajar", "research_tab_glossary"),
    WALK_FORWARD("Walk-Forward", "research_tab_walk_forward")
}

private object ResearchHeroTokens {
    val ScrimStart = Color(0xE00B141E)
    val ScrimMid = Color(0xB80E1E2B)
    val ScrimEnd = Color(0x520E1E2B)
    val LabPillSurface = Color(0xFF0F2922)
    val LabPillBorder = Color(0xFF34D399)
    val LabPillText = Color(0xFF6EE7B7)
    val StatusPillSurface = Color(0xFF0F172A)
    val OnDarkPrimary = Color(0xFFF8FAFC)
    val OnDarkSecondary = Color(0xFFE2E8F0)
}

@Composable
private fun ResearchEditorialHeroBanner(
    experienceMode: ExperienceMode,
    maturedSignals: Int,
    modifier: Modifier = Modifier
) {
    if (experienceMode == ExperienceMode.PEMULA) {
        Surface(
            color = SlateSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.28f)),
            modifier = modifier
                .fillMaxWidth()
                .testTag("research_pemula_compact_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kamus & Rapor Pasar",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (maturedSignals > 0) {
                    Surface(
                        color = EmeraldSurface.copy(alpha = 0.55f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.35f)),
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = "$maturedSignals Matang",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldBullish,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
        return
    }
    Card(
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.30f)),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 124.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 124.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_research_lab_banner),
                contentDescription = "Lab Riset Kuantitatif",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .drawWithCache {
                        val scrim = Brush.horizontalGradient(
                            colors = listOf(
                                ResearchHeroTokens.ScrimStart,
                                ResearchHeroTokens.ScrimMid,
                                ResearchHeroTokens.ScrimEnd
                            )
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(scrim)
                        }
                    }
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 124.dp)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = ResearchHeroTokens.LabPillSurface.copy(alpha = 0.86f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ResearchHeroTokens.LabPillBorder.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "LAB RISET IDX",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = ResearchHeroTokens.LabPillText,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = ResearchHeroTokens.StatusPillSurface.copy(alpha = 0.72f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f))
                    ) {
                        Text(
                            text = if (maturedSignals > 0) "$maturedSignals Sinyal Matang" else experienceMode.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ResearchHeroTokens.OnDarkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }

                Text(
                    text = "Riset & Validasi Strategi",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LiveScorecardSubTab(
    experienceMode: ExperienceMode = ExperienceMode.PRO,
    scorecard: LiveScorecardSummary?,
    history: List<SignalHistoryEntity>,
    isLoading: Boolean,
    onRefresh: () -> Unit
) {
    var alphaRefreshTick by remember { mutableIntStateOf(0) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "alpha_live_eval_card", contentType = "alpha_live_eval") {
            AlphaEngineLiveEvaluationCard(
                experienceMode = experienceMode,
                refreshTick = alphaRefreshTick,
                onRefreshClick = {
                    alphaRefreshTick++
                    onRefresh()
                }
            )
        }
        // 2-Column Bento KPI Grid Card
        item(key = "alpha_scorecard_bento", contentType = "scorecard_bento") {
            val sc = scorecard
            val winRateAccent = when {
                sc == null -> ElectricCyan
                sc.liveWinRatePct >= 50.0 -> EmeraldBullish
                else -> CoralBearish
            }
            val retAccent = when {
                sc == null -> ElectricCyan
                sc.avgReturn20dPct >= 0.0 -> EmeraldBullish
                else -> CoralBearish
            }
            val spreadAccent = when {
                sc == null -> ElectricCyan
                sc.q5VsQ1SpreadPct >= 0.0 -> EmeraldBullish
                else -> CoralBearish
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.30f)),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                color = CyanMuted,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Insights,
                                        contentDescription = null,
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Scorecard Sinyal Live",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Surface(color = CyanMuted, shape = RoundedCornerShape(999.dp)) {
                                        Text(
                                            text = "/jejak",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = ElectricCyan,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "Evaluasi performa sinyal Q5 tiap 20 hari bursa.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Evaluasi Ulang",
                                tint = ElectricCyan
                            )
                        }
                    }

                    if (isLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ElectricCyan)
                    }

                    // Row 1: Visual Win Rate Arc Gauge Bento + Avg Ret 20H
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = ElevatedNavy.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, winRateAccent.copy(alpha = 0.25f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MiniExposureArcGauge(
                                    exposurePct = sc?.liveWinRatePct?.toInt() ?: 0,
                                    accentColor = winRateAccent
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Win Rate",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "20H Live",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        BentoKpiTile(
                            label = "Avg Ret 20H",
                            value = sc?.let { String.format(Locale.US, "%+.2f%%", it.avgReturn20dPct) } ?: "-",
                            badge = "XIDX",
                            accentColor = retAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Row 2: Q5 - Q1 Spread | Live IC (Rank)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoKpiTile(
                            label = "Spread Q5 − Q1",
                            value = sc?.let { String.format(Locale.US, "%+.2f%%", it.q5VsQ1SpreadPct) } ?: "-",
                            badge = "ALPHA",
                            accentColor = spreadAccent,
                            modifier = Modifier.weight(1f)
                        )
                        BentoKpiTile(
                            label = "Live IC (Rank)",
                            value = sc?.let { String.format(Locale.US, "%+.3f", it.spearmanRankIc) } ?: "-",
                            badge = "SPEARMAN",
                            accentColor = VioletPoc,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Row 3: t_hac (NW) | Matang / Total
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoKpiTile(
                            label = "t_hac (NW)",
                            value = sc?.let { String.format(Locale.US, "%+.2f", it.neweyWestTHac) } ?: "-",
                            badge = "UJI-T",
                            accentColor = WarmAmber,
                            modifier = Modifier.weight(1f)
                        )
                        BentoKpiTile(
                            label = "Matang / Total",
                            value = sc?.let { "${it.maturedCount}/${it.totalLoggedSignals}" } ?: "0/0",
                            badge = "SINYAL",
                            accentColor = ElectricCyan,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    sc?.reliabilityLabel?.let { status ->
                        Surface(
                            color = ElevatedNavy.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = status,
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Signal history list
        if (history.isEmpty()) {
            item(key = "alpha_history_empty", contentType = "empty_state") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = CyanMuted,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = "Belum ada sinyal. Pindai Screener untuk mencatat otomatis.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        } else {
            items(history.take(30), key = { it.signalKey }, contentType = { "signal_history_row" }) { sig ->
                val isEval = sig.evaluatedAfter20d
                val ret = sig.return20dPct
                val (badgeColor, badgeBg) = when {
                    !isEval -> WarmAmber to AmberSurface
                    (ret ?: 0.0) >= 0.0 -> EmeraldBullish to EmeraldSurface
                    else -> CoralBearish to CoralSurface
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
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
                                    text = sig.ticker,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1
                                )
                                Surface(color = CyanMuted, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        text = sig.relativeQuintile,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ElectricCyan,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text(
                                    text = "PS ${sig.powerScore}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextSecondary,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = "${sig.signalDateWib} • ${BeiPricing.formatPriceIdr(sig.entryPrice)} • Z=${String.format(Locale.US, "%+.2f", sig.zScore12)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(color = badgeBg, shape = RoundedCornerShape(999.dp)) {
                            Text(
                                text = if (isEval && ret != null) String.format(Locale.US, "%+.1f%%", ret) else "PENDING",
                                color = badgeColor,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        item(key = "alpha_bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun BentoKpiTile(
    label: String,
    value: String,
    badge: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ElevatedNavy.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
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
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                Surface(
                    color = accentColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EducationGlossarySubTab(onNavigateTab: (Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(GlossaryCategory.ALL) }
    val expandedMap = remember { mutableStateMapOf<String, Boolean>() }

    val filtered = BeginnerEducationCatalog.glossaryEntries.filter { entry ->
        val catOk = selectedCategory == GlossaryCategory.ALL || entry.category == selectedCategory
        val qOk = query.isBlank() ||
            entry.term.contains(query, ignoreCase = true) ||
            entry.plainMeaning.contains(query, ignoreCase = true)
        catOk && qOk
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "glossary_search_bar", contentType = "search_bar") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        text = "Cari istilah (VCP, ROE, ARB, Syariah)...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        item(key = "glossary_category_filters", contentType = "category_filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlossaryCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.labelId) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanMuted,
                            selectedLabelColor = ElectricCyan
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
            }
        }

        items(filtered, key = { it.term }, contentType = { "glossary_card" }) { entry ->
            val isExpanded = expandedMap[entry.term] == true
            ExpandableGlossaryCard(
                entry = entry,
                expanded = isExpanded,
                onToggle = { expandedMap[entry.term] = !isExpanded }
            )
        }

        item(key = "glossary_bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ExpandableGlossaryCard(
    entry: GlossaryEntry,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val badgeIcon = when (entry.category) {
        GlossaryCategory.TEKNIKAL -> Icons.AutoMirrored.Rounded.ShowChart
        GlossaryCategory.FORENSIK, GlossaryCategory.ATURAN_BEI -> Icons.Rounded.Shield
        GlossaryCategory.SYARIAH -> Icons.Rounded.AutoAwesome
        else -> Icons.AutoMirrored.Rounded.MenuBook
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) ElectricCyan.copy(alpha = 0.45f) else HairlineBorder
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = CyanMuted,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entry.term,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!expanded) {
                        Text(
                            text = entry.plainMeaning,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(color = CyanMuted, shape = RoundedCornerShape(999.dp)) {
                    Text(
                        text = entry.category.labelId,
                        color = ElectricCyan,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Tutup definisi" else "Buka definisi",
                    tint = TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                    Text(
                        text = entry.plainMeaning,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Surface(
                        color = EmeraldSurface.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Tips Praktik",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldBullish
                            )
                            Text(
                                text = entry.practicalTip,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}


private data class AlphaDashboardBundle(
    val liveProgress: AlphaLiveProgressDto? = null,
    val warehouse: AlphaWarehouseStatusDto? = null,
    val mlReport: MlShadowReportDto? = null,
    val shadowV2Report: ShadowV2ReportDto? = null,
    val shadowV2HybridRankings: ShadowV2RankingsResponseDto? = null,
    val shadowV2RuleRankings: ShadowV2RankingsResponseDto? = null,
    val postFreezeReadiness: PostFreezeReadinessResponseDto? = null,
    val statusNote: String? = null
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlphaEngineLiveEvaluationCard(
    experienceMode: ExperienceMode = ExperienceMode.PRO,
    refreshTick: Int,
    onRefreshClick: () -> Unit
) {
    val context = LocalContext.current
    var liveProgress by remember { mutableStateOf<AlphaLiveProgressDto?>(null) }
    var warehouse by remember { mutableStateOf<AlphaWarehouseStatusDto?>(null) }
    var mlReport by remember { mutableStateOf<MlShadowReportDto?>(null) }
    var shadowV2Report by remember { mutableStateOf<ShadowV2ReportDto?>(null) }
    var shadowV2HybridRankings by remember { mutableStateOf<ShadowV2RankingsResponseDto?>(null) }
    var shadowV2RuleRankings by remember { mutableStateOf<ShadowV2RankingsResponseDto?>(null) }
    var postFreezeReadiness by remember { mutableStateOf<PostFreezeReadinessResponseDto?>(null) }
    var isFetching by remember { mutableStateOf(false) }
    var statusNote by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refreshTick) {
        val app = context.applicationContext as? SahamBotApplication ?: return@LaunchedEffect
        isFetching = true
        try {
            val bundle = withContext(Dispatchers.IO) {
                val settings = try {
                    app.settingsDataStore.settingsFlow.first()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
                if (settings == null || settings.dataSourceMode != DataSourceMode.SAHAM_BOT_SERVER || settings.baseUrl.isBlank()) {
                    AlphaDashboardBundle(
                        statusNote = "Mode Standalone aktif — hubungkan server SahamBot untuk memantau ujian LIVE, Warehouse v2 & ML Shadow v2.1."
                    )
                } else {
                    val api = try {
                        DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Throwable) {
                        return@withContext AlphaDashboardBundle(
                            statusNote = "URL server belum valid: ${e.message ?: "periksa pengaturan server"}"
                        )
                    }
                    coroutineScope {
                        val progDeferred = async {
                            try {
                                Result.success(api.getAlphaLiveProgress("v1"))
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Throwable) {
                                Result.failure<AlphaLiveProgressDto>(e)
                            }
                        }
                        val whDeferred = async {
                            try {
                                Result.success(api.getAlphaWarehouseStatus())
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Throwable) {
                                Result.failure<AlphaWarehouseStatusDto>(e)
                            }
                        }
                        val mlDeferred = async {
                            try {
                                Result.success(api.getMlShadowReport())
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Throwable) {
                                Result.failure<MlShadowReportDto>(e)
                            }
                        }
                        val s2ReportDeferred = async {
                            try {
                                Result.success(api.getShadowV2Report())
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Throwable) {
                                Result.failure<ShadowV2ReportDto>(e)
                            }
                        }
                        val s2HybridDeferred = async {
                            try {
                                Result.success(api.getShadowV2Rankings("hybrid_70ml_30v1_2", limit = 8))
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Throwable) {
                                Result.failure<ShadowV2RankingsResponseDto>(e)
                            }
                        }
                        val s2RuleDeferred = async {
                            try {
                                Result.success(api.getShadowV2Rankings("rule_v1_2", limit = 8))
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Throwable) {
                                Result.failure<ShadowV2RankingsResponseDto>(e)
                            }
                        }
                        val pfDeferred = async {
                            try {
                                Result.success(api.getPostFreezeReadiness())
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Throwable) {
                                Result.failure<PostFreezeReadinessResponseDto>(e)
                            }
                        }
                        val progRes = progDeferred.await()
                        val whRes = whDeferred.await()
                        val mlRes = mlDeferred.await()
                        val s2RepRes = s2ReportDeferred.await()
                        val s2HybRes = s2HybridDeferred.await()
                        val s2RuleRes = s2RuleDeferred.await()
                        val pfRes = pfDeferred.await()
                        val p = progRes.getOrNull()
                        val w = whRes.getOrNull()
                        val m = mlRes.getOrNull()
                        val s2 = s2RepRes.getOrNull()
                        val pf = pfRes.getOrNull()
                        val msg = if (p == null && w == null && m == null && s2 == null && pf == null) {
                            val err = progRes.exceptionOrNull()
                            val detail = err?.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: err?.javaClass?.simpleName
                            if (detail != null) {
                                "Gagal memuat status Alpha Engine: $detail"
                            } else {
                                "Endpoint Alpha Engine belum tersedia di server aktif."
                            }
                        } else {
                            null
                        }
                        AlphaDashboardBundle(
                            liveProgress = p,
                            warehouse = w,
                            mlReport = m,
                            shadowV2Report = s2,
                            shadowV2HybridRankings = s2HybRes.getOrNull(),
                            shadowV2RuleRankings = s2RuleRes.getOrNull(),
                            postFreezeReadiness = pf,
                            statusNote = msg
                        )
                    }
                }
            }
            liveProgress = bundle.liveProgress
            warehouse = bundle.warehouse
            mlReport = bundle.mlReport
            shadowV2Report = bundle.shadowV2Report
            shadowV2HybridRankings = bundle.shadowV2HybridRankings
            shadowV2RuleRankings = bundle.shadowV2RuleRankings
            postFreezeReadiness = bundle.postFreezeReadiness
            statusNote = bundle.statusNote
        } finally {
            isFetching = false
        }
    }

    var showBaselineInfo by remember { mutableStateOf(false) }
    if (showBaselineInfo) {
        AlertDialog(
            onDismissRequest = { showBaselineInfo = false },
            containerColor = SlateSurface,
            title = {
                Text(
                    text = "Baseline Ujian LIVE",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    text = "Engine v1 dibekukan tanpa optimasi ulang. Exit parsial 50% memangkas median rugi (-4,62% → -0,93%). Simulasi Monte Carlo: risiko 0,5% (~12,4% DD) · 1,0% (~23,0% DD). Tunggu vonis LIVE (N ≥ 30) sebelum modal besar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { showBaselineInfo = false }) {
                    Text("Mengerti", fontWeight = FontWeight.Bold, color = ElectricCyan)
                }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1) Server Stockbit Cron Session Health Banner (H-2 renewal alert < 36h)
        // In PEMULA mode, suppress healthy server/env-secret jargon and only surface actionable expiry warnings.
        warehouse?.stockbitCronSession?.let { sbSession ->
            val needsAction = !sbSession.refreshValid || sbSession.needsRenewalSoon
            if (experienceMode == ExperienceMode.PRO || needsAction) {
                StockbitCronHealthBanner(session = sbSession)
            }
        }

        // 2) Frozen Engine v1 + Warehouse v2 Telemetry Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.30f)),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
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
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Ujian LIVE",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        val badgeText = liveProgress?.contractVersion ?: "LIVE_EVAL_V1.1"
                        Surface(
                            color = AmberSurface.copy(alpha = 0.75f),
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .testTag("live_eval_version_badge")
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = WarmAmber,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showBaselineInfo = true },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = "Info Baseline Ujian LIVE",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onRefreshClick, enabled = !isFetching, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Muat ulang ujian LIVE",
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (isFetching) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape),
                        color = ElectricCyan,
                        trackColor = ElevatedNavy
                    )
                }

                val prog = liveProgress
                if (prog != null) {
                    val t1 = prog.target1PillarCalibration
                    val t2 = prog.target2DecisionEdge

                    if (t1 != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "T1 Kalibrasi Pilar",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${t1.effectiveMature}/${t1.goalEffectiveN} (raw ${t1.rawCollected})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (t1.pctComplete / 100.0).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = ElectricCyan,
                                trackColor = ElevatedNavy
                            )
                            t1.estReadyDateWib?.let { eta ->
                                Text(
                                    text = "ETA $eta WIB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                    }

                    if (t2 != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "T2 Edge BUY/ACCUM",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${t2.effectiveMature}/${t2.goalEffectiveN} • Aktif ${prog.paperPortfolioActive}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldBullish
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (t2.pctComplete / 100.0).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = EmeraldBullish,
                                trackColor = ElevatedNavy
                            )
                        }
                    }
                } else if (!statusNote.isNullOrBlank()) {
                    Surface(
                        color = ElevatedNavy.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusNote.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Full Warehouse v2 Metrics Grid
                val wh = warehouse
                if (wh != null) {
                    Surface(
                        color = ElevatedNavy.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Warehouse v2",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                wh.activeArbRule?.let { arb ->
                                    Surface(
                                        color = CoralSurface.copy(alpha = 0.65f),
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = "ARB ${arb.arbPct.toInt()}%",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = CoralBearish,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                WarehouseMetricCell(
                                    label = "Snapshot",
                                    value = wh.brokerSnapshots.toString(),
                                    valueColor = TextPrimary,
                                    alignment = Alignment.Start
                                )
                                WarehouseMetricCell(
                                    label = "Broker Flow",
                                    value = wh.brokerFlowRows.toString(),
                                    valueColor = ElectricCyan,
                                    alignment = Alignment.CenterHorizontally
                                )
                                WarehouseMetricCell(
                                    label = "Foreign",
                                    value = wh.foreignFlowRows.toString(),
                                    valueColor = EmeraldBullish,
                                    alignment = Alignment.End
                                )
                            }
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                WarehouseMetricCell(
                                    label = "Makro",
                                    value = wh.macroRows.toString(),
                                    valueColor = TextPrimary,
                                    alignment = Alignment.Start
                                )
                                WarehouseMetricCell(
                                    label = "Sentimen",
                                    value = wh.newsSentimentRows.toString(),
                                    valueColor = VioletPoc,
                                    alignment = Alignment.CenterHorizontally
                                )
                                WarehouseMetricCell(
                                    label = "FCA",
                                    value = "${wh.fcaFlaggedCount}",
                                    valueColor = if (wh.fcaFlaggedCount > 0) WarmAmber else TextSecondary,
                                    alignment = Alignment.End
                                )
                            }
                            val footParts = buildList {
                                wh.latestExtremes?.let { ext ->
                                    add("ARA ${ext.araCount} · ARB ${ext.arbCount}")
                                } ?: run {
                                    add("Ekstrem ${wh.dailyExtremesDays}H")
                                }
                                add("Katalis ${wh.corporateCatalystsArchived}")
                                if (wh.fcaTickers.isNotEmpty()) {
                                    add("FCA: ${wh.fcaTickers.take(4).joinToString(", ")}")
                                }
                            }
                            Text(
                                text = footParts.joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 3) ML Shadow v2.1 Live Evaluation & Promotion Gate Card (Collapsed by default with progress badge)
        mlReport?.let { report ->
            val matureTop = report.liveEvaluation?.matureTopAlphaTrades ?: 0
            val minGate = (report.liveEvaluation?.minRequiredForGate ?: 30).coerceAtLeast(1)
            val gateReady = report.liveEvaluation?.gateReady == true
            com.example.ui.components.CollapsibleSectionCard(
                title = "ML Shadow v2.1",
                subtitle = null,
                icon = Icons.Rounded.Psychology,
                badgeText = if (gateReady) "SIAP $matureTop/$minGate" else "$matureTop/$minGate",
                badgeColor = if (gateReady) EmeraldBullish else VioletPoc,
                iconTint = VioletPoc,
                initiallyExpanded = false,
                saveKey = "research_ml_shadow_collapsible",
                headerTestTag = "research_ml_shadow_collapsible_header"
            ) {
                MlShadowLiveEvaluationCard(report = report)
            }
        }

        // 4) Shadow v2 Head-to-Head 4-Engine Comparison & Top Alpha Rankings Card (Collapsed by default)
        shadowV2Report?.let { s2Report ->
            val hDays = s2Report.engines["hybrid_70ml_30v1_2"]?.distinctTradingDays ?: 0
            com.example.ui.components.CollapsibleSectionCard(
                title = "Shadow v2 · 4 Engine",
                subtitle = null,
                icon = Icons.Rounded.AutoGraph,
                badgeText = if (hDays > 0) "${hDays}H · 20D" else "HOLD 20D",
                badgeColor = VioletPoc,
                iconTint = VioletPoc,
                initiallyExpanded = false,
                saveKey = "research_shadow_v2_collapsible",
                headerTestTag = "research_shadow_v2_collapsible_header"
            ) {
                ShadowV2HeadToHeadCard(
                    report = s2Report,
                    hybridRankings = shadowV2HybridRankings,
                    ruleV12Rankings = shadowV2RuleRankings
                )
            }
        }

        // 5) Post-Freeze Promotion Gate & ML v3 60-Day Warehouse Readiness Card (Collapsed by default)
        postFreezeReadiness?.let { readiness ->
            val passedCount = readiness.promotionChecks.count { it.passed }
            val totalChecks = readiness.promotionChecks.size.coerceAtLeast(1)
            val remDays = readiness.mlV3WarehouseReadiness?.estimatedTradingDaysRemaining
            val badge = when {
                readiness.readyForPostFreezePromotion -> "SIAP"
                remDays != null -> "$passedCount/$totalChecks · H-$remDays"
                else -> "$passedCount/$totalChecks"
            }
            com.example.ui.components.CollapsibleSectionCard(
                title = "Post-Freeze & ML v3",
                subtitle = null,
                icon = Icons.Rounded.Verified,
                badgeText = badge,
                badgeColor = if (readiness.readyForPostFreezePromotion) EmeraldBullish else ElectricCyan,
                iconTint = if (readiness.readyForPostFreezePromotion) EmeraldBullish else ElectricCyan,
                initiallyExpanded = false,
                saveKey = "research_post_freeze_collapsible",
                headerTestTag = "research_post_freeze_collapsible_header"
            ) {
                PostFreezeReadinessCard(readiness = readiness)
            }
        }
    }
}

@Composable
private fun WarehouseMetricCell(
    label: String,
    value: String,
    valueColor: Color,
    alignment: Alignment.Horizontal
) {
    Column(horizontalAlignment = alignment) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}

@Composable
private fun StockbitCronHealthBanner(session: StockbitCronSessionStatusDto) {
    val (bg, border, accent, icon, title, subtitle) = when {
        !session.configured -> {
            Tuple6(
                ElevatedNavy.copy(alpha = 0.65f),
                HairlineBorder,
                TextSecondary,
                Icons.Rounded.Shield,
                "Stockbit Server Belum Terpasang",
                "Fallback IPOT aktif · pasang STOCKBIT_REFRESH_TOKEN di Fly."
            )
        }
        !session.refreshValid -> {
            Tuple6(
                CoralSurface.copy(alpha = 0.72f),
                CoralBearish.copy(alpha = 0.55f),
                CoralBearish,
                Icons.Rounded.WarningAmber,
                "Token Stockbit Server Kedaluwarsa",
                "Perbarui STOCKBIT_REFRESH_TOKEN di Fly Secrets."
            )
        }
        session.needsRenewalSoon -> {
            val remHours = session.refreshRemainingHours?.let { String.format(Locale.US, "%.1f", it) } ?: "<36"
            val expShort = session.refreshExpiresAt?.take(10) ?: "-"
            Tuple6(
                AmberSurface.copy(alpha = 0.75f),
                WarmAmber.copy(alpha = 0.55f),
                WarmAmber,
                Icons.Rounded.WarningAmber,
                "Token Stockbit Sisa ${remHours}j",
                "Perbarui sebelum $expShort UTC."
            )
        }
        else -> {
            val remHours = session.refreshRemainingHours
            val remLabel = if (remHours != null && remHours >= 24.0) {
                val days = (remHours / 24.0).toInt()
                val hrs = (remHours % 24.0).toInt()
                "${days}h ${hrs}j"
            } else if (remHours != null) {
                String.format(Locale.US, "%.0fj", remHours)
            } else {
                "aktif"
            }
            Tuple6(
                EmeraldSurface.copy(alpha = 0.45f),
                EmeraldBullish.copy(alpha = 0.40f),
                EmeraldBullish,
                Icons.Rounded.CheckCircle,
                "Stockbit Cron Sehat · Sisa $remLabel",
                ""
            )
        }
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private data class Tuple6<A, B, C, D, E, F>(
    val a: A,
    val b: B,
    val c: C,
    val d: D,
    val e: E,
    val f: F
)

@Composable
private fun MlShadowLiveEvaluationCard(report: MlShadowReportDto) {
    val live = report.liveEvaluation
    val meta = report.trainingMetadata
    val matureTop = live?.matureTopAlphaTrades ?: 0
    val minGate = (live?.minRequiredForGate ?: 30).coerceAtLeast(1)
    val gateReady = live?.gateReady == true
    val gateProgress = (matureTop.toFloat() / minGate.toFloat()).coerceIn(0f, 1f)

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, VioletPoc.copy(alpha = 0.38f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Psychology,
                        contentDescription = null,
                        tint = VioletPoc,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "ML Shadow v2.1",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                Surface(
                    color = if (gateReady) EmeraldSurface.copy(alpha = 0.75f) else ElevatedNavy,
                    shape = CircleShape
                ) {
                    Text(
                        text = if (gateReady) "SIAP AUDIT" else "SHADOW",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (gateReady) EmeraldBullish else VioletPoc,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            val modelLine = buildString {
                report.latestSignalDate?.let { append("Sesi $it • ") }
                append("${report.totalPredictionsLogged} prediksi (${report.distinctTradingDays} hari)")
            }
            Text(
                text = modelLine,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Promotion Gate N >= 30 Progress
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Gate Promosi (N ≥ $minGate)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "$matureTop/$minGate matang",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (gateReady) EmeraldBullish else VioletPoc
                    )
                }
                LinearProgressIndicator(
                    progress = { gateProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = if (gateReady) EmeraldBullish else VioletPoc,
                    trackColor = ElevatedNavy
                )
            }

            // OOS 5Y Validation Summary
            val oosIc = meta?.oosRankIc?.meanIc
            val oosIcir = meta?.oosRankIc?.icir
            val oosEce = meta?.calibrationOosTopHalf?.ece
            Surface(
                color = ElevatedNavy.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    WarehouseMetricCell(
                        label = "5Y RankIC",
                        value = oosIc?.let { String.format(Locale.US, "%+.3f", it) } ?: "—",
                        valueColor = EmeraldBullish,
                        alignment = Alignment.Start
                    )
                    WarehouseMetricCell(
                        label = "OOS ICIR",
                        value = oosIcir?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                        valueColor = ElectricCyan,
                        alignment = Alignment.CenterHorizontally
                    )
                    WarehouseMetricCell(
                        label = "ECE",
                        value = oosEce?.let { String.format(Locale.US, "%.4f", it) } ?: "—",
                        valueColor = VioletPoc,
                        alignment = Alignment.End
                    )
                }
            }

            // Live Matured Trade Metrics (shown once 20-day forward returns mature)
            if (matureTop > 0 && live != null) {
                Surface(
                    color = EmeraldSurface.copy(alpha = 0.30f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        WarehouseMetricCell(
                            label = "WinRate",
                            value = live.topAlphaWinRatePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—",
                            valueColor = EmeraldBullish,
                            alignment = Alignment.Start
                        )
                        WarehouseMetricCell(
                            label = "Live PF",
                            value = live.topAlphaProfitFactor?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                            valueColor = ElectricCyan,
                            alignment = Alignment.CenterHorizontally
                        )
                        WarehouseMetricCell(
                            label = "Brier",
                            value = live.topAlphaBrierScore?.let { String.format(Locale.US, "%.4f", it) } ?: "—",
                            valueColor = TextPrimary,
                            alignment = Alignment.End
                        )
                    }
                }
            } else {
                Text(
                    text = "Horizon 20H berjalan · tunggu $minGate trade matang.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
