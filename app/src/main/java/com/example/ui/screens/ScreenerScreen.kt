package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.SahamBotApplication
import com.example.data.local.CachedStockDetailEntity
import com.example.data.local.DataSourceMode
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.StockDetailResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.example.data.local.ExperienceMode
import com.example.data.local.TradingProfile
import com.example.data.remote.MlShadowRankingItemDto
import com.example.data.remote.ScreenerItemDto
import com.example.domain.BeiPricing
import com.example.domain.RelativeTwelveFactorRank
import com.example.domain.TacticalCandidate
import com.example.domain.TacticalEvaluationSummary
import com.example.ui.components.AiScreenerBriefingCard
import com.example.ai.AiUiState
import com.example.ui.components.CompactRegimePillCard
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ErrorStateCard
import com.example.ui.components.MiniScoreRing
import com.example.ui.components.OfflineCacheBanner
import com.example.ui.components.RealAreaSparkline
import com.example.ui.components.bentoPressScale
import com.example.ui.components.formatVerdictLabel
import com.example.ui.components.RegimeBannerSkeleton
import com.example.ui.components.ScreenerListSkeleton
import com.example.ui.components.ServerSetupPromptCard
import com.example.ui.components.StockMotionKeys
import com.example.ui.components.VerdictChip
import com.example.ui.components.stockSharedBounds
import com.example.ui.components.stockSharedElement
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PriceLargeStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.ScreenerSort
import com.example.ui.viewmodel.ScreenerUiState
import com.example.ui.viewmodel.UiLoadState
import java.util.Locale

private enum class ProQuickFilter(val label: String) {
    ALL("All"),
    KUALITAS_SEHAT("Kualitas Sehat"),
    Q5_Q4_KUAT("Q5/Q4 Kuat"),
    RS_POSITIF("RS Positif")
}

private val VERDICT_FILTERS = listOf(
    "ALL" to "Semua",
    "LAYAK" to "Layak",
    "TUNGGU" to "Tunggu",
    "HINDARI" to "Hindari"
)

private val Q5_Q4_QUINTILES = setOf("Q5", "Q4")
private const val MIN_LIQUIDITY_5B_IDR = 5_000_000_000.0

private data class CachedScreenerSignals(
    val avgDailyValueIdr: Double? = null,
    val bandarPhase: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenerScreen(
    uiState: ScreenerUiState,
    selectedTicker: String?,
    watchlistedTickers: Set<String>,
    onRefreshAll: () -> Unit,
    onToggleSyariah: (Boolean) -> Unit,
    onSelectVerdict: (String) -> Unit,
    onQueryChanged: (String) -> Unit,
    onSelectSort: (ScreenerSort) -> Unit,
    onOpenTicker: (String) -> Unit,
    onToggleWatchlist: (ScreenerItemDto) -> Unit,
    selectedTradingProfile: TradingProfile = TradingProfile.SWING,
    onSelectTradingProfile: (TradingProfile) -> Unit = {},
    onAnalyzeScreenerWithAi: () -> Unit,
    onOpenSettings: () -> Unit,
    relativeRanks: Map<String, RelativeTwelveFactorRank> = emptyMap(),
    compareTickers: List<String> = emptyList(),
    onToggleCompare: (String) -> Unit = {},
    experienceMode: ExperienceMode = ExperienceMode.PRO,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val isProMode = experienceMode != ExperienceMode.PEMULA
    var selectedProFilterName by rememberSaveable { mutableStateOf(ProQuickFilter.ALL.name) }
    var liquidityFilterEnabled by rememberSaveable { mutableStateOf(false) }
    var bandarAccumFilterEnabled by rememberSaveable { mutableStateOf(false) }
    var nearValidOnly by rememberSaveable { mutableStateOf(false) }
    var showAdvancedFiltersInPemula by rememberSaveable { mutableStateOf(false) }
    var cachedSignalsMap by remember { mutableStateOf<Map<String, CachedScreenerSignals>>(emptyMap()) }

    val activeProFilter = ProQuickFilter.entries.firstOrNull { it.name == selectedProFilterName } ?: ProQuickFilter.ALL
    val comparedTickerSet = remember(compareTickers) {
        compareTickers.mapTo(HashSet(compareTickers.size)) { it.uppercase() }
    }

    val rawScreenerData = (uiState.screenerState as? UiLoadState.Ready)?.data
    val rawScreenerUpdatedAt = rawScreenerData?.updatedAt
    val rawScreenerItems = rawScreenerData?.items.orEmpty()
    val rawScreenerSize = rawScreenerItems.size

    LaunchedEffect(
        rawScreenerUpdatedAt,
        rawScreenerSize,
        selectedTradingProfile,
        uiState.dataSourceMode,
        uiState.syariahOnly,
        liquidityFilterEnabled,
        bandarAccumFilterEnabled
    ) {
        if ((!liquidityFilterEnabled && !bandarAccumFilterEnabled) || rawScreenerItems.isEmpty()) {
            return@LaunchedEffect
        }
        val app = context.applicationContext as? SahamBotApplication ?: return@LaunchedEffect
        val cacheDao = app.database.cacheDao()
        val loaded = withContext(Dispatchers.IO) {
            val settings = runCatching { app.settingsDataStore.settingsFlow.first() }.getOrNull()
            val serverKey = settings?.baseUrl?.takeIf { it.isNotBlank() }?.let { rawUrl ->
                val normalized = DynamicServerClient.normalizeBaseUrl(rawUrl) ?: rawUrl.trim()
                normalized.hashCode().toUInt().toString(16)
            }
            val syariahScope = if (settings?.syariahOnlyDefault ?: uiState.syariahOnly) "syariah" else "all"
            val tickers = rawScreenerItems.map { it.ticker.uppercase() }.distinct()

            val candidateKeysByTicker = HashMap<String, List<String>>(tickers.size)
            val allKeys = LinkedHashSet<String>(tickers.size * 5)
            for (tickerUpper in tickers) {
                val standaloneScopedKey = "standalone_${tickerUpper}_1y_1d_${selectedTradingProfile.name}_$syariahScope"
                val standaloneLegacyKey = "standalone_${tickerUpper}_1y_1d_${selectedTradingProfile.name}"
                val serverDetailKey = serverKey?.let { "server_${it}_${tickerUpper}_1y_1d" }
                val legacy1yKey = "${tickerUpper}_1y_1d"
                val legacy2yKey = "${tickerUpper}_2y_1d"

                val orderedKeys = if (uiState.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
                    listOfNotNull(
                        standaloneScopedKey,
                        standaloneLegacyKey,
                        serverDetailKey,
                        legacy1yKey,
                        legacy2yKey
                    )
                } else {
                    listOfNotNull(
                        serverDetailKey,
                        legacy1yKey,
                        legacy2yKey,
                        standaloneScopedKey,
                        standaloneLegacyKey
                    )
                }
                candidateKeysByTicker[tickerUpper] = orderedKeys
                allKeys.addAll(orderedKeys)
            }

            // Chunk at 900 to stay under SQLite's 999 bind-parameter limit while running in 1 SQL query for typical universes
            val cachedByKey = HashMap<String, CachedStockDetailEntity>()
            for (chunk in allKeys.toList().chunked(900)) {
                if (chunk.isNotEmpty()) {
                    for (entity in cacheDao.getStockDetailsByKeys(chunk)) {
                        cachedByKey[entity.cacheKey] = entity
                    }
                }
            }

            val adapter = DynamicServerClient.moshi.adapter(StockDetailResponse::class.java)
            val result = HashMap<String, CachedScreenerSignals>(tickers.size)
            for (tickerUpper in tickers) {
                val orderedKeys = candidateKeysByTicker[tickerUpper].orEmpty()
                val cached = orderedKeys.firstNotNullOfOrNull { cachedByKey[it] } ?: continue
                val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull() ?: continue
                val recentTurnovers = parsed.candles.takeLast(20).mapNotNull { c ->
                    val close = c.close?.takeIf { it > 0.0 } ?: return@mapNotNull null
                    val vol = c.volume?.takeIf { it > 0L } ?: return@mapNotNull null
                    close * vol.toDouble()
                }
                val avgDailyValue = if (recentTurnovers.isNotEmpty()) recentTurnovers.average() else null
                val phase = parsed.bandarmologi?.phase
                result[tickerUpper] = CachedScreenerSignals(
                    avgDailyValueIdr = avgDailyValue,
                    bandarPhase = phase
                )
            }
            result
        }
        cachedSignalsMap = loaded
    }

    val displayedItems = remember(
        uiState.sortedItems,
        activeProFilter,
        relativeRanks,
        liquidityFilterEnabled,
        bandarAccumFilterEnabled,
        nearValidOnly,
        cachedSignalsMap
    ) {
        val proFiltered = when (activeProFilter) {
            ProQuickFilter.ALL -> uiState.sortedItems
            ProQuickFilter.KUALITAS_SEHAT -> uiState.sortedItems.filter { item ->
                !item.vetoCapped && item.vetoReasons.isEmpty() && (item.powerScore ?: 0) >= 60
            }
            ProQuickFilter.Q5_Q4_KUAT -> uiState.sortedItems.filter { item ->
                val rank = relativeRanks[item.ticker] ?: relativeRanks[item.ticker.uppercase()]
                rank?.quintile?.uppercase() in Q5_Q4_QUINTILES
            }
            ProQuickFilter.RS_POSITIF -> uiState.sortedItems.filter { item ->
                (item.rsIhsg20d ?: Double.NEGATIVE_INFINITY) > 0.0
            }
        }
        proFiltered.filter { item ->
            val tickerUpper = item.ticker.uppercase()
            val signals = cachedSignalsMap[tickerUpper]
            val rank = relativeRanks[item.ticker] ?: relativeRanks[tickerUpper]

            val passesLiquidity = if (!liquidityFilterEnabled) {
                true
            } else {
                val avgVal = signals?.avgDailyValueIdr
                if (avgVal != null) {
                    avgVal >= MIN_LIQUIDITY_5B_IDR
                } else {
                    val hasIlliquidVeto = item.vetoReasons.any { reason ->
                        reason.contains("likuid", ignoreCase = true) ||
                            reason.contains("illiquid", ignoreCase = true) ||
                            reason.contains("volume tipis", ignoreCase = true) ||
                            reason.contains("turnover", ignoreCase = true)
                    }
                    val isMainBoardOrUnknown = item.board.isNullOrBlank() ||
                        item.board.contains("main", ignoreCase = true) ||
                        item.board.contains("utama", ignoreCase = true)
                    val volZ = rank?.factorZScores?.get("volume") ?: 0.0
                    !hasIlliquidVeto && isMainBoardOrUnknown && volZ >= -0.25
                }
            }

            val passesBandarAccum = if (!bandarAccumFilterEnabled) {
                true
            } else {
                val phase = signals?.bandarPhase
                if (!phase.isNullOrBlank()) {
                    phase.contains("ACCUMULATION", ignoreCase = true) ||
                        phase.contains("AKUMULASI", ignoreCase = true)
                } else {
                    val hasDistVeto = item.vetoReasons.any { reason ->
                        reason.contains("distribusi", ignoreCase = true) ||
                            reason.contains("distribution", ignoreCase = true)
                    }
                    val patternSignalsAccum = item.candlePattern?.let { pat ->
                        pat.contains("akumulasi", ignoreCase = true) ||
                            pat.contains("accumulation", ignoreCase = true) ||
                            pat.contains("breakout", ignoreCase = true) ||
                            pat.contains("engulfing", ignoreCase = true)
                    } == true
                    val volAccumProxy = (rank?.factorZScores?.get("volume") ?: Double.NEGATIVE_INFINITY) > 0.35 &&
                        (item.rsIhsg20d ?: 0.0) >= 0.0
                    val strongSetupProxy = !item.vetoCapped &&
                        (item.powerScore ?: 0) >= 65 &&
                        (item.rsIhsg20d ?: 0.0) > 0.0
                    !hasDistVeto && (patternSignalsAccum || volAccumProxy || strongSetupProxy)
                }
            }

            val passesNearValid = if (!nearValidOnly) {
                true
            } else {
                val vUp = item.verdict?.uppercase().orEmpty()
                val isWait = vUp.contains("WAIT") || vUp.contains("TUNGGU") || vUp.contains("HOLD")
                val isFallingKnife = item.vetoReasons.any { it.contains("falling knife", ignoreCase = true) }
                val px = item.price ?: 0.0
                val ent = item.entryPrice ?: 0.0
                val distPct = if (px > 0.0 && ent > 0.0) ((px - ent) / ent) * 100.0 else 99.0
                isWait && !isFallingKnife && distPct in -2.0..3.0
            }

            passesLiquidity && passesBandarAccum && passesNearValid
        }
    }
    val pullToRefreshState = rememberPullToRefreshState()
    var manualPullRefreshing by remember { mutableStateOf(false) }
    val backendLoading = uiState.isRefreshing ||
        (uiState.screenerState is UiLoadState.Loading && uiState.sortedItems.isNotEmpty())
    val isRefreshing = manualPullRefreshing || backendLoading

    LaunchedEffect(manualPullRefreshing, backendLoading) {
        if (manualPullRefreshing && !backendLoading) {
            kotlinx.coroutines.delay(350L)
            manualPullRefreshing = false
        }
    }
    LaunchedEffect(isRefreshing) {
        if (!isRefreshing) {
            pullToRefreshState.animateToHidden()
        }
    }

    PullToRefreshBox(
        state = pullToRefreshState,
        isRefreshing = isRefreshing,
        onRefresh = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            manualPullRefreshing = true
            onRefreshAll()
        },
        modifier = modifier.fillMaxSize()
    ) {
        val showSmartZeroLayak = displayedItems.isEmpty() &&
            uiState.verdictFilter.equals("LAYAK", ignoreCase = true) &&
            uiState.searchQuery.isBlank() &&
            uiState.tacticalSummary.isRiskOffRegime

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("screener_list"),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Compact IHSG Regime Pill (tap to expand full Gap MA / Vol / Reason)
            item(key = "screener_regime_pill", contentType = "regime_pill") {
                when (val rState = uiState.regimeState) {
                    is UiLoadState.Loading -> RegimeBannerSkeleton()
                    is UiLoadState.Ready -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactRegimePillCard(
                                regime = rState.data,
                                isFromCache = rState.isFromCache,
                                onRefresh = onRefreshAll
                            )
                            val isRiskOff = uiState.tacticalSummary.isRiskOffRegime
                            if (isRiskOff && !showSmartZeroLayak) {
                                Surface(
                                    color = CoralSurface.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Surface(
                                                    color = WarmAmber.copy(alpha = 0.18f),
                                                    shape = CircleShape
                                                ) {
                                                    Text(
                                                        text = "RISK OFF",
                                                        style = MonoLabelSmallStyle,
                                                        color = WarmAmber,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Text(
                                                    text = "Tahan beli",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = CoralBearish,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (!nearValidOnly) {
                                                Surface(
                                                    onClick = {
                                                        nearValidOnly = true
                                                        onSelectVerdict("ALL")
                                                    },
                                                    color = WarmAmber,
                                                    shape = CircleShape
                                                ) {
                                                    Text(
                                                        text = "≤3%",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (LocalTerminalColors.current.isDark) ObsidianBg else TextPrimary,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                    )
                                                }
                                            }
                                        }
                                }
                            }
                        }
                    }
                    is UiLoadState.StandaloneNotice -> OfflineCacheBanner(message = rState.message)
                    is UiLoadState.NeedsConfig -> {
                        ServerSetupPromptCard(
                            message = rState.message,
                            onOpenSettings = onOpenSettings
                        )
                    }
                    is UiLoadState.Error -> {
                        ErrorStateCard(
                            message = rState.message,
                            onRetry = onRefreshAll,
                            onOpenSettings = onOpenSettings
                        )
                    }
                    UiLoadState.Idle -> Unit
                }
            }

            // Compact 1-Row Quick Tools Strip (AI Briefing + ML Shadow Top-Alpha) — keeps stock list above the fold
            item(key = "screener_quick_ai_ml_bar", contentType = "quick_ai_ml_bar") {
                var showAiBriefing by rememberSaveable { mutableStateOf(false) }
                var showMlShadow by rememberSaveable { mutableStateOf(false) }
                val mlCount = uiState.mlShadowRankings?.rankings?.size ?: 0
                val hasMlShadow = uiState.isLoadingMlShadowRankings || mlCount > 0

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = showAiBriefing || uiState.aiBriefingState is AiUiState.Success,
                            onClick = { showAiBriefing = !showAiBriefing },
                            shape = CircleShape,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = "AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanMuted,
                                selectedLabelColor = ElectricCyan,
                                selectedLeadingIconColor = ElectricCyan,
                                containerColor = SlateSurface,
                                labelColor = TextPrimary,
                                iconColor = ElectricCyan
                            ),
                            border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("screener_toggle_ai_briefing")
                        )
                        if (hasMlShadow) {
                            FilterChip(
                                selected = showMlShadow,
                                onClick = { showMlShadow = !showMlShadow },
                                shape = CircleShape,
                                label = {
                                    Text(
                                        text = if (mlCount > 0) "ML ($mlCount)" else "ML...",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElevatedNavy,
                                    selectedLabelColor = ElectricCyan,
                                    containerColor = SlateSurface,
                                    labelColor = TextPrimary
                                ),
                                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("screener_toggle_ml_shadow")
                            )
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(visible = showAiBriefing) {
                        AiScreenerBriefingCard(
                            briefingState = uiState.aiBriefingState,
                            canAnalyze = uiState.sortedItems.isNotEmpty() && uiState.scanProgress == null,
                            selectedProfile = selectedTradingProfile,
                            onSelectProfile = onSelectTradingProfile,
                            onAnalyzeScreener = onAnalyzeScreenerWithAi,
                            onOpenTicker = onOpenTicker
                        )
                    }

                    if (hasMlShadow) {
                        androidx.compose.animation.AnimatedVisibility(visible = showMlShadow) {
                            com.example.ui.components.MlShadowTopAlphaStrip(
                                rankingsResponse = uiState.mlShadowRankings,
                                isLoading = uiState.isLoadingMlShadowRankings,
                                onOpenTicker = onOpenTicker
                            )
                        }
                    }
                }
            }

            // Progressive Scan Indicator (Standalone mode)
            uiState.scanProgress?.let { prog ->
                item(key = "screener_scan_progress", contentType = "scan_progress") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SlateSurface),
                        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Pindai IDX: ${prog.currentTicker}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                )
                                Text(
                                    text = "${prog.scanned}/${prog.total}",
                                    style = MonoLabelSmallStyle,
                                    color = TextSecondary,
                                    maxLines = 1
                                )
                            }
                            LinearProgressIndicator(
                                progress = {
                                    if (prog.total > 0) prog.scanned.toFloat() / prog.total.toFloat() else 0f
                                },
                                color = ElectricCyan,
                                trackColor = ElevatedNavy,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // Clean Search Pill + Direct Lookup
            item(key = "screener_search_bar", contentType = "search_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onQueryChanged,
                        placeholder = {
                            Text(
                                text = "Cari saham...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onQueryChanged("") },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = "Hapus pencarian",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (uiState.searchQuery.length >= 4) {
                                    onOpenTicker(uiState.searchQuery)
                                }
                            }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = HairlineBorder,
                            focusedContainerColor = SlateSurface,
                            unfocusedContainerColor = SlateSurface
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("screener_search_input")
                    )

                    if (uiState.searchQuery.length >= 4) {
                        FilledTonalButton(
                            onClick = { onOpenTicker(uiState.searchQuery) },
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = CyanMuted,
                                contentColor = ElectricCyan
                            ),
                            modifier = Modifier
                                .heightIn(min = 50.dp)
                                .testTag("direct_ticker_analyze_button")
                        ) {
                            Text(
                                text = "Cek",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Single-Row Thumb-Friendly Scrollable Filter & Sort Pill Bar
            item(key = "screener_filter_bar", contentType = "filter_bar") {
                val activeAdvancedCount = remember(
                    uiState.verdictFilter,
                    liquidityFilterEnabled,
                    bandarAccumFilterEnabled,
                    uiState.sortBy,
                    activeProFilter
                ) {
                    var count = 0
                    if (!uiState.verdictFilter.equals("ALL", ignoreCase = true)) count++
                    if (liquidityFilterEnabled) count++
                    if (bandarAccumFilterEnabled) count++
                    if (uiState.sortBy != ScreenerSort.POWER_SCORE) count++
                    if (activeProFilter != ProQuickFilter.ALL) count++
                    count
                }
                val isDark = LocalTerminalColors.current.isDark
                val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
                val onSecondaryColor = MaterialTheme.colorScheme.onSecondary

                fun LazyListScope.addNearValidChip() {
                    item(key = "filter_near_valid", contentType = "filter_chip") {
                        FilterChip(
                            selected = nearValidOnly,
                            onClick = {
                                val next = !nearValidOnly
                                nearValidOnly = next
                                if (next && (uiState.verdictFilter.equals("LAYAK", ignoreCase = true) ||
                                        uiState.verdictFilter.equals("HINDARI", ignoreCase = true) ||
                                        uiState.verdictFilter.equals("TACTICAL", ignoreCase = true))
                                ) {
                                    onSelectVerdict("ALL")
                                }
                            },
                            shape = CircleShape,
                            label = {
                                Text(
                                    text = "Hampir Valid ≤3%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (nearValidOnly) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = WarmAmber,
                                selectedLabelColor = if (isDark) ObsidianBg else TextPrimary,
                                containerColor = SlateSurface,
                                labelColor = TextSecondary
                            ),
                            border = null,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("filter_near_valid")
                        )
                    }
                }

                fun LazyListScope.addSyariahChip() {
                    item(key = "filter_syariah", contentType = "filter_chip") {
                        FilterChip(
                            selected = uiState.syariahOnly,
                            onClick = { onToggleSyariah(!uiState.syariahOnly) },
                            shape = CircleShape,
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_syariah_emblem),
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = "Syariah",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (uiState.syariahOnly) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = SlateSurface,
                                labelColor = TextSecondary,
                                iconColor = EmeraldBullish,
                                selectedContainerColor = EmeraldBullish,
                                selectedLabelColor = onSecondaryColor,
                                selectedLeadingIconColor = onSecondaryColor
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = uiState.syariahOnly,
                                borderColor = HairlineBorder,
                                selectedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("syariah_only_switch")
                        )
                    }
                }

                fun LazyListScope.addVerdictChips(filters: List<Pair<String, String>>) {
                    items(
                        items = filters,
                        key = { "verdict_${it.first}" },
                        contentType = { "filter_chip" }
                    ) { (key, label) ->
                        val selected = if (!isProMode && key.equals("ALL", ignoreCase = true)) {
                            uiState.verdictFilter.equals(key, ignoreCase = true) && !nearValidOnly
                        } else {
                            uiState.verdictFilter.equals(key, ignoreCase = true)
                        }
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (key.equals("LAYAK", ignoreCase = true) ||
                                    key.equals("HINDARI", ignoreCase = true) ||
                                    key.equals("TACTICAL", ignoreCase = true) ||
                                    (!isProMode && key.equals("ALL", ignoreCase = true))
                                ) {
                                    nearValidOnly = false
                                }
                                onSelectVerdict(key)
                            },
                            shape = CircleShape,
                            label = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = SlateSurface,
                                labelColor = TextSecondary,
                                selectedContainerColor = ElectricCyan,
                                selectedLabelColor = onPrimaryColor
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = HairlineBorder,
                                selectedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("verdict_filter_${key.lowercase()}")
                        )
                    }
                }

                fun LazyListScope.addAdvancedFilterAndSortChips(includeProExtras: Boolean) {
                    if (uiState.tacticalSummary.candidates.isNotEmpty() ||
                        uiState.verdictFilter.equals("TACTICAL", ignoreCase = true)
                    ) {
                        item(key = "verdict_TACTICAL", contentType = "filter_chip") {
                            val selected = uiState.verdictFilter.equals("TACTICAL", ignoreCase = true)
                            val tacticalCount = uiState.tacticalSummary.candidates.size
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    nearValidOnly = false
                                    onSelectVerdict("TACTICAL")
                                },
                                shape = CircleShape,
                                label = {
                                    Text(
                                        text = if (tacticalCount > 0) "Taktis ($tacticalCount)" else "Taktis",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = AmberSurface.copy(alpha = 0.45f),
                                    labelColor = WarmAmber,
                                    selectedContainerColor = WarmAmber,
                                    selectedLabelColor = if (isDark) ObsidianBg else TextPrimary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = WarmAmber.copy(alpha = 0.45f),
                                    selectedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("verdict_filter_tactical")
                            )
                        }
                    }

                    item(key = "filter_liquidity_5b", contentType = "filter_chip") {
                        FilterChip(
                            selected = liquidityFilterEnabled,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                liquidityFilterEnabled = !liquidityFilterEnabled
                            },
                            shape = CircleShape,
                            label = {
                                Text(
                                    text = "Likuid >5M",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (liquidityFilterEnabled) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = SlateSurface,
                                labelColor = TextSecondary,
                                selectedContainerColor = EmeraldBullish,
                                selectedLabelColor = onSecondaryColor
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = liquidityFilterEnabled,
                                borderColor = HairlineBorder,
                                selectedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("screener_filter_liquidity_5b")
                        )
                    }

                    item(key = "filter_bandar_accum", contentType = "filter_chip") {
                        FilterChip(
                            selected = bandarAccumFilterEnabled,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                bandarAccumFilterEnabled = !bandarAccumFilterEnabled
                            },
                            shape = CircleShape,
                            label = {
                                Text(
                                    text = "Akumulasi",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (bandarAccumFilterEnabled) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = SlateSurface,
                                labelColor = TextSecondary,
                                selectedContainerColor = ElectricCyan,
                                selectedLabelColor = onPrimaryColor
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = bandarAccumFilterEnabled,
                                borderColor = HairlineBorder,
                                selectedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("screener_filter_bandar_accum")
                        )
                    }

                    item(key = "filter_divider_sort", contentType = "divider") {
                        VerticalDivider(
                            color = HairlineBorder.copy(alpha = 0.8f),
                            modifier = Modifier
                                .height(20.dp)
                                .padding(horizontal = 2.dp)
                        )
                    }

                    item(key = "sort_power_score", contentType = "sort_chip") {
                        val selected = uiState.sortBy == ScreenerSort.POWER_SCORE
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectSort(ScreenerSort.POWER_SCORE) },
                            shape = CircleShape,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.SwapVert,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = "Skor",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = SlateSurface,
                                labelColor = TextSecondary,
                                iconColor = TextSecondary,
                                selectedContainerColor = ElectricCyan,
                                selectedLabelColor = onPrimaryColor,
                                selectedLeadingIconColor = onPrimaryColor
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = HairlineBorder,
                                selectedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }

                    if (uiState.mlShadowByTicker.isNotEmpty()) {
                        item(key = "sort_ml_shadow_rank", contentType = "sort_chip") {
                            val selected = uiState.sortBy == ScreenerSort.ML_SHADOW_RANK
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectSort(ScreenerSort.ML_SHADOW_RANK) },
                                shape = CircleShape,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapVert,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = "ML Rank",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = SlateSurface,
                                    labelColor = VioletPoc,
                                    iconColor = VioletPoc,
                                    selectedContainerColor = VioletPoc,
                                    selectedLabelColor = ObsidianBg,
                                    selectedLeadingIconColor = ObsidianBg
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = VioletPoc.copy(alpha = 0.45f),
                                    selectedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("screener_sort_ml_rank")
                            )
                        }
                    }

                    if (includeProExtras) {
                        item(key = "sort_rs_20d", contentType = "sort_chip") {
                            val selected = uiState.sortBy == ScreenerSort.RS_IHSG_20D
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectSort(ScreenerSort.RS_IHSG_20D) },
                                shape = CircleShape,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapVert,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = "RS 20H",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = SlateSurface,
                                    labelColor = TextSecondary,
                                    iconColor = TextSecondary,
                                    selectedContainerColor = ElectricCyan,
                                    selectedLabelColor = onPrimaryColor,
                                    selectedLeadingIconColor = onPrimaryColor
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = HairlineBorder,
                                    selectedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }

                        item(key = "filter_divider_pro", contentType = "divider") {
                            VerticalDivider(
                                color = HairlineBorder.copy(alpha = 0.8f),
                                modifier = Modifier
                                    .height(20.dp)
                                    .padding(horizontal = 2.dp)
                            )
                        }

                        items(
                            items = ProQuickFilter.entries,
                            key = { "pro_filter_${it.name}" },
                            contentType = { "pro_filter_chip" }
                        ) { filter ->
                            val selected = activeProFilter == filter
                            FilterChip(
                                selected = selected,
                                onClick = { selectedProFilterName = filter.name },
                                shape = CircleShape,
                                label = {
                                    Text(
                                        text = filter.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = SlateSurface,
                                    labelColor = TextSecondary,
                                    selectedContainerColor = CyanMuted,
                                    selectedLabelColor = ElectricCyan
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = HairlineBorder,
                                    selectedBorderColor = ElectricCyan.copy(alpha = 0.65f)
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("pro_filter_${filter.name.lowercase()}")
                            )
                        }
                    }
                }

                if (isProMode) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("screener_filter_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        addNearValidChip()
                        addSyariahChip()
                        addVerdictChips(VERDICT_FILTERS)
                        addAdvancedFilterAndSortChips(includeProExtras = true)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("screener_filter_row"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            addVerdictChips(VERDICT_FILTERS.take(1)) // Semua
                            addNearValidChip()
                            addSyariahChip()
                            item(key = "filter_expand_advanced", contentType = "filter_chip") {
                                val chipSelected = showAdvancedFiltersInPemula || activeAdvancedCount > 0
                                FilterChip(
                                    selected = chipSelected,
                                    onClick = { showAdvancedFiltersInPemula = !showAdvancedFiltersInPemula },
                                    shape = CircleShape,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Tune,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = if (showAdvancedFiltersInPemula) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = if (activeAdvancedCount > 0) "Filter & Urutkan ($activeAdvancedCount)" else "Filter & Urutkan",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (chipSelected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = SlateSurface,
                                        labelColor = TextSecondary,
                                        iconColor = TextSecondary,
                                        selectedContainerColor = CyanMuted,
                                        selectedLabelColor = ElectricCyan,
                                        selectedLeadingIconColor = ElectricCyan,
                                        selectedTrailingIconColor = ElectricCyan
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = chipSelected,
                                        borderColor = HairlineBorder,
                                        selectedBorderColor = ElectricCyan.copy(alpha = 0.65f)
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("screener_expand_filters_chip")
                                )
                            }
                        }

                        AnimatedVisibility(visible = showAdvancedFiltersInPemula) {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("screener_advanced_filter_row"),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                addVerdictChips(VERDICT_FILTERS.drop(1)) // Layak, Tunggu, Hindari
                                addAdvancedFilterAndSortChips(includeProExtras = true)
                            }
                        }
                    }
                }
            }

            // Screener Body State
            when (val sState = uiState.screenerState) {
                is UiLoadState.Loading -> {
                    item(key = "screener_loading_skeleton", contentType = "loading_skeleton") {
                        ScreenerListSkeleton(itemCount = 6)
                    }
                }
                is UiLoadState.Ready -> {
                    if (sState.isFromCache && sState.notice != null) {
                        item(key = "screener_cache_banner", contentType = "cache_banner") {
                            OfflineCacheBanner(message = sState.notice)
                        }
                    }
                    val totalUniverse = maxOf(
                        uiState.universeCount,
                        sState.data.items.size,
                        uiState.sortedItems.size
                    )
                    val hasAnyFilter = !uiState.verdictFilter.equals("ALL", ignoreCase = true) ||
                        uiState.searchQuery.isNotBlank() ||
                        nearValidOnly ||
                        activeProFilter != ProQuickFilter.ALL ||
                        liquidityFilterEnabled ||
                        bandarAccumFilterEnabled
                    val emitenCounterText = if (hasAnyFilter && totalUniverse > 0) {
                        "${displayedItems.size}/$totalUniverse emiten"
                    } else {
                        "${displayedItems.size} emiten"
                    }

                    if (!sState.data.updatedAt.isNullOrBlank() || totalUniverse > 0) {
                        item(key = "screener_updated_meta", contentType = "meta_row") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (!sState.data.updatedAt.isNullOrBlank()) {
                                        "Update ${sState.data.updatedAt}"
                                    } else {
                                        "Screener IDX"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                )
                                Text(
                                    text = emitenCounterText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    modifier = Modifier.testTag("screener_emiten_count")
                                )
                            }
                        }
                    }

                    if (displayedItems.isEmpty()) {
                        if (showSmartZeroLayak) {
                            item(key = "smart_zero_layak_risk_off", contentType = "smart_zero_layak_header") {
                                SmartZeroLayakRiskOffHeaderCard(
                                    summary = uiState.tacticalSummary,
                                    onJumpNearValid = {
                                        nearValidOnly = true
                                        onSelectVerdict("ALL")
                                    },
                                    onResetFilter = {
                                        onQueryChanged("")
                                        onSelectVerdict("ALL")
                                        selectedProFilterName = ProQuickFilter.ALL.name
                                        liquidityFilterEnabled = false
                                        bandarAccumFilterEnabled = false
                                        nearValidOnly = false
                                    }
                                )
                            }
                            if (uiState.tacticalSummary.candidates.isNotEmpty()) {
                                item(key = "smart_zero_layak_tactical", contentType = "tactical_candidates") {
                                    SmartZeroLayakTacticalSection(
                                        summary = uiState.tacticalSummary,
                                        onOpenTicker = onOpenTicker
                                    )
                                }
                            }
                        } else {
                            val hasActiveFilters = uiState.searchQuery.isNotBlank() ||
                                uiState.verdictFilter != "ALL" ||
                                uiState.syariahOnly ||
                                activeProFilter != ProQuickFilter.ALL ||
                                liquidityFilterEnabled ||
                                bandarAccumFilterEnabled ||
                                nearValidOnly
                            item(key = "screener_editorial_empty", contentType = "empty_state") {
                                ScreenerEditorialEmptyState(
                                    title = "Emiten Tidak Ditemukan",
                                    subtitle = "Ubah filter atau cari kode lain.",
                                    actionLabel = if (hasActiveFilters) "Reset Filter" else "Segarkan Data",
                                    onAction = if (hasActiveFilters) {
                                        {
                                            onQueryChanged("")
                                            onSelectVerdict("ALL")
                                            if (uiState.syariahOnly) onToggleSyariah(false)
                                            selectedProFilterName = ProQuickFilter.ALL.name
                                            liquidityFilterEnabled = false
                                            bandarAccumFilterEnabled = false
                                            nearValidOnly = false
                                        }
                                    } else {
                                        onRefreshAll
                                    }
                                )
                            }
                        }
                    } else {
                        if (uiState.verdictFilter.equals("TACTICAL", ignoreCase = true) &&
                            uiState.tacticalSummary.disclaimer.isNotBlank()
                        ) {
                            item(key = "tactical_tab_disclaimer", contentType = "tactical_disclaimer") {
                                TacticalDisclaimerBanner(disclaimer = uiState.tacticalSummary.disclaimer)
                            }
                        }
                        items(
                            items = displayedItems,
                            key = { it.ticker },
                            contentType = { "stock_card" }
                        ) { item ->
                            val tickerUpper = item.ticker.uppercase(Locale.US)
                            val rank = relativeRanks[item.ticker] ?: relativeRanks[tickerUpper]
                            val isCompared = comparedTickerSet.contains(tickerUpper)
                            val mlShadowItem = uiState.mlShadowByTicker[tickerUpper]
                            ScreenerStockCard(
                                item = item,
                                isSelected = selectedTicker.equals(item.ticker, ignoreCase = true),
                                isWatchlisted = watchlistedTickers.contains(tickerUpper),
                                relativeRank = rank,
                                mlShadowItem = mlShadowItem,
                                isCompared = isCompared,
                                showProBadges = isProMode,
                                onClick = { onOpenTicker(item.ticker) },
                                onToggleWatchlist = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleWatchlist(item)
                                },
                                onToggleCompare = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleCompare(item.ticker)
                                }
                            )
                        }
                    }
                }
                is UiLoadState.StandaloneNotice -> {
                    item(key = "screener_standalone_notice", contentType = "cache_banner") {
                        OfflineCacheBanner(message = sState.message)
                    }
                }
                is UiLoadState.NeedsConfig -> {
                    item(key = "screener_needs_config", contentType = "empty_state") {
                        EmptyStateCard(
                            icon = Icons.AutoMirrored.Rounded.TrendingUp,
                            title = "Server Belum Terhubung",
                            subtitle = "Atur URL server di Pengaturan.",
                            actionLabel = "Pengaturan",
                            onAction = onOpenSettings
                        )
                    }
                }
                is UiLoadState.Error -> {
                    item(key = "screener_error_state", contentType = "error_state") {
                        ErrorStateCard(
                            message = sState.message,
                            onRetry = onRefreshAll,
                            onOpenSettings = onOpenSettings
                        )
                    }
                }
                UiLoadState.Idle -> Unit
            }
        }
    }
}


@Composable
private fun SmartZeroLayakRiskOffHeaderCard(
    summary: TacticalEvaluationSummary,
    onJumpNearValid: () -> Unit,
    onResetFilter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalTerminalColors.current.isDark
    val vetoReasonText = summary.primaryRegimeVetoReason?.takeIf { it.isNotBlank() }
        ?: "Regime IHSG defensif: sinyal BUY reguler ditahan untuk melindungi modal dari drawdown."

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("smart_zero_layak_risk_off_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.42f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "0 Sinyal Layak — Mode Defensif IHSG",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Surface(
                    color = CoralSurface.copy(alpha = 0.75f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = summary.regimeLabel?.takeIf { it.isNotBlank() } ?: "RISK-OFF",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = CoralBearish,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Surface(
                color = CoralSurface.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, CoralBearish.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = vetoReasonText,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary
                    )
                    Text(
                        text = "${summary.regimeVetoedHighPowerCount} saham ber-RawPower ≥65 tertahan veto rezim IHSG",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = WarmAmber
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onJumpNearValid,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WarmAmber,
                        contentColor = if (isDark) ObsidianBg else TextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("zero_layak_jump_near_valid")
                ) {
                    Text(
                        text = "Pantau Hampir Valid (≤3%)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onResetFilter,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("zero_layak_reset_filter")
                ) {
                    Text(
                        text = "Reset Filter",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun TacticalDisclaimerBanner(
    disclaimer: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag("tactical_disclaimer_banner"),
        color = AmberSurface.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "DISCLAIMER MODE TAKTIS RISK-OFF",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = WarmAmber
            )
            Text(
                text = disclaimer,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun SmartZeroLayakTacticalSection(
    summary: TacticalEvaluationSummary,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("tactical_candidates_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TacticalDisclaimerBanner(disclaimer = summary.disclaimer)

        Text(
            text = "Kandidat Taktis Teratas (${summary.candidates.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = WarmAmber,
            modifier = Modifier.padding(horizontal = 2.dp)
        )

        summary.candidates.forEach { candidate ->
            TacticalCandidateCard(
                candidate = candidate,
                onClick = { onOpenTicker(candidate.item.ticker) }
            )
        }
    }
}

@Composable
private fun TacticalCandidateCard(
    candidate: TacticalCandidate,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalTerminalColors.current.isDark
    val item = candidate.item
    val changePct = item.changePercent
    val changeColor = when {
        changePct == null -> TextSecondary
        changePct > 0.0 -> EmeraldBullish
        changePct < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val originalVerdict = item.verdict?.takeIf { it.isNotBlank() } ?: "WAIT"

    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .testTag("tactical_card_${item.ticker}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.42f))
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = WarmAmber,
                        shape = CircleShape
                    ) {
                        Text(
                            text = "TAKTIS · 25-50% LOT",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) ObsidianBg else TextPrimary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = AmberSurface.copy(alpha = 0.65f),
                        shape = CircleShape,
                        border = BorderStroke(0.5.dp, WarmAmber.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = candidate.lotScaleLabel,
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = WarmAmber,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                Text(
                    text = "Verdict Asli: $originalVerdict",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMuted,
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = item.ticker,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = item.name ?: item.sector ?: "—",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = BeiPricing.formatPriceIdr(item.price),
                        style = PriceLargeStyle,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                    val dirArrow = when {
                        changePct == null -> ""
                        changePct > 0.0 -> "▲ "
                        changePct < 0.0 -> "▼ "
                        else -> ""
                    }
                    Text(
                        text = "$dirArrow${BeiPricing.formatPercent(changePct)}",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = changeColor,
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RawPower ${candidate.effectiveRawPower}",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldBullish,
                    maxLines = 1
                )
                Text(
                    text = "RS20D ${BeiPricing.formatPercent(candidate.rsIhsg20d)}",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = ElectricCyan,
                    maxLines = 1
                )
            }

            Text(
                text = candidate.tightStopLossNote,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ScreenerEditorialEmptyState(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(0.5.dp, HairlineBorder.copy(alpha = 0.38f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.7f)),
                color = ElevatedNavy.copy(alpha = 0.35f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_screener),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 196.dp, height = 148.dp)
                        .clip(RoundedCornerShape(18.dp))
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = onAction,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldBullish,
                    contentColor = if (LocalTerminalColors.current.isDark) ObsidianBg else MaterialTheme.colorScheme.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("screener_reset_filter_button")
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ScreenerStockCard(
    item: ScreenerItemDto,
    isSelected: Boolean,
    isWatchlisted: Boolean,
    relativeRank: RelativeTwelveFactorRank?,
    mlShadowItem: MlShadowRankingItemDto? = null,
    isCompared: Boolean,
    showProBadges: Boolean = true,
    onClick: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onToggleCompare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val changePct = item.changePercent
    val changeColor = when {
        changePct == null -> TextSecondary
        changePct > 0.0 -> EmeraldBullish
        changePct < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val verdictUpper = remember(item.verdict) { item.verdict?.uppercase().orEmpty() }
    val verdictLabel = remember(item.verdict) { formatVerdictLabel(item.verdict) }
    val verdictColor = when {
        verdictUpper.contains("BUY") || verdictUpper.contains("ACCUM") || verdictUpper.contains("LAYAK") -> EmeraldBullish
        verdictUpper.contains("AVOID") || verdictUpper.contains("HINDARI") || verdictUpper.contains("SELL") -> CoralBearish
        else -> WarmAmber
    }
    val priceFormatted = remember(item.price) { BeiPricing.formatPriceIdr(item.price) }
    val changeFormatted = remember(changePct) { BeiPricing.formatPercent(changePct) }
    val rsLabel = remember(item.rsIhsg20d) {
        item.rsIhsg20d?.let { "RS ${BeiPricing.formatPercent(it)}" }.orEmpty()
    }
    val metaText = remember(
        item.netRiskReward,
        item.probTpPct,
        item.expectedR,
        showProBadges,
        relativeRank?.quintile
    ) {
        buildList {
            item.netRiskReward?.takeIf { it > 0.0 }?.let { add("R:R %.1fx".format(it)) }
            val tpPct = item.probTpPct
            val ev = item.expectedR?.takeIf { it.isFinite() }
            if (tpPct != null && ev != null) {
                add("TP $tpPct% · ${String.format(Locale.US, "%+.1fR", ev)}")
            }
            if (showProBadges && relativeRank != null) add(relativeRank.quintile)
        }.joinToString(" · ")
    }

    val cardInteractionSource = remember { MutableInteractionSource() }
    val cardShape = RoundedCornerShape(20.dp)
    val cardBg = if (isSelected) ElevatedNavy.copy(alpha = 0.85f) else SlateSurface
    val cardBorderColor = if (isSelected) ElectricCyan.copy(alpha = 0.55f) else HairlineBorder.copy(alpha = 0.60f)
    val verdictBadgeBg = when {
        verdictUpper.contains("BUY") || verdictUpper.contains("ACCUM") || verdictUpper.contains("LAYAK") -> EmeraldSurface
        verdictUpper.contains("AVOID") || verdictUpper.contains("HINDARI") || verdictUpper.contains("SELL") -> CoralSurface
        else -> AmberSurface
    }
    val tpPctVal = item.probTpPct
    val slPctVal = item.probSlPct
    val evVal = item.expectedR?.takeIf { it.isFinite() }

    Surface(
        shape = cardShape,
        color = cardBg,
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .bentoPressScale(cardInteractionSource)
            .clip(cardShape)
            .clickable(
                interactionSource = cardInteractionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .testTag("screener_card_${item.ticker}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // LEFT: Animated-style Mini Radial Score Ring (0-100)
                MiniScoreRing(
                    score = item.powerScore,
                    accentColor = verdictColor,
                    size = 40.dp
                )

                // Ticker + Syariah dot + Concise Pill + 1-line Name
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = item.ticker,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            modifier = Modifier.stockSharedElement(
                                key = StockMotionKeys.ticker(item.ticker),
                                enabled = isSelected
                            )
                        )
                        if (item.isSyariah) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldBullish)
                            )
                        }
                        Surface(
                            color = verdictBadgeBg,
                            shape = CircleShape
                        ) {
                            Text(
                                text = verdictLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = verdictColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    Text(
                        text = item.name ?: item.sector ?: "—",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // CENTER: Real 20D Smooth Bezier Area Sparkline (60fps drawWithCache)
                RealAreaSparkline(
                    prices = item.sparklinePrices,
                    changePercent = changePct ?: 0.0,
                    rs20d = item.rsIhsg20d ?: 0.0,
                    lineColor = changeColor,
                    modifier = Modifier.size(width = 62.dp, height = 30.dp)
                )

                // RIGHT: Tabular Hero Price + % + Watchlist Star
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = priceFormatted,
                        style = PriceLargeStyle,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        modifier = Modifier.stockSharedElement(
                            key = StockMotionKeys.price(item.ticker),
                            enabled = isSelected
                        )
                    )
                    Text(
                        text = changeFormatted,
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = changeColor,
                        maxLines = 1
                    )
                }

                WatchlistIconToggle(
                    ticker = item.ticker,
                    isWatchlisted = isWatchlisted,
                    onClick = onToggleWatchlist
                )
            }

            // BOTTOM VISUAL STRIP: Micro TP/SL Probability Bar + Compact Numeric Readout + Compare
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (tpPctVal != null && slPctVal != null) {
                        val tpF = (tpPctVal / 100f).coerceIn(0f, 1f)
                        val slF = (slPctVal / 100f).coerceIn(0f, 1f - tpF)
                        val tpCol = EmeraldBullish
                        val midCol = TextMuted.copy(alpha = 0.28f)
                        val slCol = CoralBearish
                        Spacer(
                            modifier = Modifier
                                .size(width = 52.dp, height = 5.dp)
                                .clip(CircleShape)
                                .drawWithCache {
                                    val w = size.width.coerceAtLeast(1f)
                                    val h = size.height
                                    val tpW = w * tpF
                                    val slW = w * slF
                                    val midW = (w - tpW - slW).coerceAtLeast(0f)
                                    onDrawBehind {
                                        if (tpW > 0f) drawRect(tpCol, Offset.Zero, androidx.compose.ui.geometry.Size(tpW, h))
                                        if (midW > 0f) drawRect(midCol, Offset(tpW, 0f), androidx.compose.ui.geometry.Size(midW, h))
                                        if (slW > 0f) drawRect(slCol, Offset(tpW + midW, 0f), androidx.compose.ui.geometry.Size(slW, h))
                                    }
                                }
                        )
                        val evSummary = buildList {
                            add("TP $tpPctVal%")
                            if (evVal != null) add(String.format(Locale.US, "%+.1fR", evVal))
                            item.netRiskReward?.takeIf { it > 0.0 }?.let { add("R:R %.1fx".format(it)) }
                        }.joinToString(" · ")
                        Text(
                            text = evSummary,
                            style = MonoLabelSmallStyle,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (metaText.isNotEmpty()) {
                        Text(
                            text = metaText,
                            style = MonoLabelSmallStyle,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (rsLabel.isNotBlank()) {
                        Text(
                            text = rsLabel,
                            style = MonoLabelSmallStyle,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (showProBadges && mlShadowItem != null) {
                        val tierUpper = mlShadowItem.shadowTier.uppercase(Locale.US)
                        val (badgeFg, badgeBg) = when {
                            tierUpper.startsWith("TOP_ALPHA") -> VioletPoc to ElevatedNavy
                            tierUpper == "WATCH" -> ElectricCyan to CyanMuted.copy(alpha = 0.55f)
                            tierUpper == "AVOID" -> CoralBearish to CoralSurface.copy(alpha = 0.55f)
                            else -> TextSecondary to ElevatedNavy.copy(alpha = 0.65f)
                        }
                        Surface(
                            color = badgeBg,
                            shape = CircleShape,
                            border = BorderStroke(0.5.dp, badgeFg.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("screener_ml_badge_${item.ticker}")
                        ) {
                            Text(
                                text = "ML ${mlShadowItem.csRankPct.toInt()}% · P${mlShadowItem.beatIhsgProbPct.toInt()}%",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeFg,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                CompareToggleChip(
                    ticker = item.ticker,
                    isCompared = isCompared,
                    onClick = onToggleCompare
                )
            }
        }
    }
}

@Composable
private fun DirectionalMomentumIndicator(
    changePercent: Double,
    rs20d: Double,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val baselineColor = HairlineBorder.copy(alpha = 0.55f)
    Box(
        modifier = modifier
            .semantics {
                contentDescription = "Arah momentum RS20D ke harian"
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) {
                    return@drawWithCache onDrawBehind {}
                }

                val baselineY = h * 0.5f
                val baselineStrokePx = 1.dp.toPx()

                // Straight 2-segment trajectory: neutral start -> RS20d slope -> 1D daily move
                val rsNorm = (rs20d.coerceIn(-15.0, 15.0) / 15.0).toFloat()
                val dayNorm = (changePercent.coerceIn(-8.0, 8.0) / 8.0).toFloat()
                val midYFrac = (0.5f - rsNorm * 0.32f).coerceIn(0.14f, 0.86f)
                val endYFrac = (midYFrac - dayNorm * 0.28f).coerceIn(0.12f, 0.88f)

                val xMid = w * 0.62f
                val yMid = midYFrac * h
                val xEnd = w - 2.dp.toPx()
                val yEnd = endYFrac * h

                val path = Path().apply {
                    moveTo(0f, baselineY)
                    lineTo(xMid, yMid)
                    lineTo(xEnd, yEnd)
                }
                val lineStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val pathColor = lineColor.copy(alpha = 0.90f)
                val dotRadius = 2.2.dp.toPx()
                val endCenter = Offset(xEnd, yEnd)

                onDrawBehind {
                    drawLine(
                        color = baselineColor,
                        start = Offset(0f, baselineY),
                        end = Offset(w, baselineY),
                        strokeWidth = baselineStrokePx
                    )
                    drawPath(
                        path = path,
                        color = pathColor,
                        style = lineStroke
                    )
                    drawCircle(
                        color = lineColor,
                        radius = dotRadius,
                        center = endCenter
                    )
                }
            }
    )
}

@Composable
private fun TickerIdentityBlock(
    ticker: String,
    companyName: String,
    isSyariah: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = ticker,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.stockSharedElement(StockMotionKeys.ticker(ticker))
            )
            if (isSyariah) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_syariah_emblem),
                    contentDescription = "Saham Syariah DES",
                    tint = EmeraldBullish,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        Text(
            text = companyName,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChangePercentPill(
    changePercent: Double?,
    textColor: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = backgroundColor,
        shape = CircleShape
    ) {
        Text(
            text = BeiPricing.formatPercent(changePercent),
            style = MonoLabelSmallStyle,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun PowerScoreRingBadge(
    powerScore: Int?,
    modifier: Modifier = Modifier
) {
    val score = powerScore?.coerceIn(0, 100)
    val accent = when {
        score == null -> TextMuted
        score >= 70 -> EmeraldBullish
        score >= 50 -> ElectricCyan
        score >= 35 -> WarmAmber
        else -> CoralBearish
    }
    val trackColor = HairlineBorder.copy(alpha = 0.5f)
    val sweepFraction = (score ?: 0) / 100f
    val semanticLabel = if (score != null) "PowerScore $score dari 100" else "PowerScore belum tersedia"

    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = semanticLabel
        },
        color = accent.copy(alpha = 0.12f),
        shape = CircleShape,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.padding(start = 5.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Spacer(
                modifier = Modifier
                    .size(15.dp)
                    .drawWithCache {
                        val strokeWidth = 2.dp.toPx()
                        val trackStroke = Stroke(width = strokeWidth)
                        val activeStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        onDrawBehind {
                            drawArc(
                                color = trackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = trackStroke
                            )
                            if (score != null && sweepFraction > 0f) {
                                drawArc(
                                    color = accent,
                                    startAngle = -90f,
                                    sweepAngle = 360f * sweepFraction,
                                    useCenter = false,
                                    style = activeStroke
                                )
                            }
                        }
                    }
            )
            Text(
                text = if (score != null) "PS $score" else "PS —",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = accent,
                letterSpacing = 0.1.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TwelveFactorQuintileBadge(
    quintile: String,
    modifier: Modifier = Modifier
) {
    val normalized = quintile.trim().uppercase()
    val accent = when (normalized) {
        "Q5" -> EmeraldBullish
        "Q4" -> ElectricCyan
        "Q3" -> TextSecondary
        "Q2" -> WarmAmber
        "Q1" -> CoralBearish
        else -> TextSecondary
    }
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "Kuintil 12-Faktor $normalized"
        },
        color = accent.copy(alpha = 0.14f),
        shape = CircleShape,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Text(
            text = normalized,
            style = MonoLabelSmallStyle,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun CompareToggleChip(
    ticker: String,
    isCompared: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isCompared) CyanMuted else ElevatedNavy.copy(alpha = 0.72f)
    val borderColor = if (isCompared) ElectricCyan.copy(alpha = 0.7f) else HairlineBorder.copy(alpha = 0.65f)
    val contentColor = if (isCompared) ElectricCyan else TextMuted
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = if (isCompared) {
                    "Hapus $ticker dari perbandingan"
                } else {
                    "Tambahkan $ticker ke perbandingan"
                }
            }
            .clickable(onClick = onClick)
            .testTag("compare_toggle_$ticker"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(32.dp),
            color = containerColor,
            shape = CircleShape,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isCompared) Icons.Rounded.Check else Icons.Rounded.CompareArrows,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun WatchlistIconToggle(
    ticker: String,
    isWatchlisted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isWatchlisted) CyanMuted else SubtleSurface
    val borderColor = if (isWatchlisted) ElectricCyan.copy(alpha = 0.55f) else HairlineBorder.copy(alpha = 0.8f)
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = if (isWatchlisted) {
                    "Hapus $ticker dari watchlist"
                } else {
                    "Simpan $ticker ke watchlist"
                }
            }
            .clickable(onClick = onClick)
            .testTag("watchlist_toggle_$ticker"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(34.dp),
            color = containerColor,
            shape = CircleShape,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isWatchlisted) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = null,
                    tint = if (isWatchlisted) ElectricCyan else TextMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}
