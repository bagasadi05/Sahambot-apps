package com.example.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.AiPortfolioAudit
import com.example.ai.AiUiState
import com.example.data.local.ExperienceMode
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.TradingProfile
import com.example.data.local.WatchlistEntity
import com.example.data.remote.TrackerReportResponse
import com.example.domain.BeiPricing
import com.example.domain.CalibrationConfidenceTier
import com.example.domain.ExecutionJournalExporter
import com.example.domain.SetupCalibrationBucket
import com.example.domain.SetupCalibrationEngine
import com.example.domain.SetupCalibrationReport
import com.example.ui.components.AiPortfolioAuditCard
import com.example.ui.components.AddPortfolioPositionDialog
import com.example.ui.components.AnimatedSpringDoubleCounter
import com.example.ui.components.ClosePositionDialog
import com.example.ui.components.CollapsibleSectionCard
import com.example.ui.components.EditPositionDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ScreenerListSkeleton
import com.example.ui.components.ErrorStateCard
import com.example.ui.components.OfflineCacheBanner
import com.example.ui.components.PriceAlertCreateDialog
import com.example.ui.components.PriceAlertsTabContent
import com.example.ui.components.RealizedTradeCard
import com.example.ui.components.ServerSetupPromptCard
import com.example.ui.components.StockMotionKeys
import com.example.ui.components.bentoPressScale
import com.example.ui.components.SyariahBadge
import com.example.ui.components.VerdictChip
import com.example.ui.components.materialSharedAxisXTransition
import com.example.ui.components.stockSharedBounds
import com.example.ui.components.stockSharedElement
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.PriceLargeStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.PortfolioSummary
import com.example.ui.viewmodel.PriceAlertUiState
import com.example.ui.viewmodel.TrackerUiState
import com.example.ui.viewmodel.UiLoadState

private val PORTFOLIO_TICKER_REGEX = Regex("[^A-Z0-9]")

@Composable
fun PortfolioTrackerScreen(
    watchlist: List<WatchlistEntity>,
    portfolioSummary: PortfolioSummary,
    trackerState: TrackerUiState,
    aiAuditState: AiUiState<AiPortfolioAudit>,
    selectedTradingProfile: TradingProfile = TradingProfile.SWING,
    onSelectTradingProfile: (TradingProfile) -> Unit = {},
    onAnalyzePortfolioWithAi: () -> Unit,
    onOpenTicker: (String) -> Unit,
    onRemoveWatchlist: (String) -> Unit,
    onAddManualPosition: (
        ticker: String,
        name: String,
        isSyariah: Boolean,
        status: String,
        validity: String,
        lots: Int,
        entryPrice: Double,
        sl: Double,
        tp1: Double,
        notes: String
    ) -> Unit,
    onMarkMatched: (PortfolioPositionEntity) -> Unit,
    onDeletePosition: (Long) -> Unit,
    onRefreshTracker: () -> Unit,
    onEvaluateTracker: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    priceAlerts: List<PriceAlertEntity> = emptyList(),
    priceAlertUiState: PriceAlertUiState = PriceAlertUiState(),
    onCheckAlertsNow: () -> Unit = {},
    onCreatePriceAlert: (ticker: String, stockName: String, condition: String, targetPrice: Double, notes: String) -> Unit = { _, _, _, _, _ -> },
    onTogglePriceAlert: (Long, Boolean) -> Unit = { _, _ -> },
    onDeletePriceAlert: (Long) -> Unit = {},
    hideBalance: Boolean = false,
    onToggleHideBalance: () -> Unit = {},
    onEditPosition: (PortfolioPositionEntity, Int, Double, Double, Double, String) -> Unit = { _, _, _, _, _, _ -> },
    onAveragePosition: (PortfolioPositionEntity, Int, Double, String) -> Unit = { _, _, _, _ -> },
    onClosePosition: (PortfolioPositionEntity, Int, Double, String) -> Unit = { _, _, _, _ -> },
    onDeleteRealizedTrade: (Long) -> Unit = {},
    onNavigateToScreener: () -> Unit = {},
    riskAndJournalContent: (@Composable () -> Unit)? = null,
    selectedSubTab: PortfolioSubTab? = null,
    onSelectSubTab: ((PortfolioSubTab) -> Unit)? = null,
    setupCalibrationReport: SetupCalibrationReport? = null,
    experienceMode: ExperienceMode = ExperienceMode.PRO,
    ihsgChangePct: Double? = null
) {
    var internalSubTab by rememberSaveable { mutableStateOf(PortfolioSubTab.POSITIONS) }
    val activeSubTab = selectedSubTab ?: internalSubTab
    val handleSelectSubTab: (PortfolioSubTab) -> Unit = { tab ->
        internalSubTab = tab
        onSelectSubTab?.invoke(tab)
    }
    var showAddDialog by remember { mutableStateOf(false) }
    var showCreateAlertDialog by remember { mutableStateOf(false) }
    var editingPosition by remember { mutableStateOf<PortfolioPositionEntity?>(null) }
    var closingPosition by remember { mutableStateOf<PortfolioPositionEntity?>(null) }
    var pendingDeletePosition by remember { mutableStateOf<PortfolioPositionEntity?>(null) }

    LaunchedEffect(activeSubTab) {
        if (activeSubTab == PortfolioSubTab.TRACKER && trackerState.reportState is UiLoadState.Idle) {
            onRefreshTracker()
        }
    }

    if (showAddDialog) {
        AddPortfolioPositionDialog(
            onDismiss = { showAddDialog = false },
            onSave = { ticker, name, isSyariah, status, validity, lots, entry, sl, tp1, notes ->
                onAddManualPosition(ticker, name, isSyariah, status, validity, lots, entry, sl, tp1, notes)
                showAddDialog = false
            },
            onAutoCreateSlTpAlerts = { ticker, name, sl, tp1 ->
                val displayName = name.ifBlank { ticker }
                if (sl > 0.0) {
                    onCreatePriceAlert(ticker, displayName, "BELOW", sl, "Auto SL posisi $ticker")
                }
                if (tp1 > 0.0) {
                    onCreatePriceAlert(ticker, displayName, "ABOVE", tp1, "Auto TP1 posisi $ticker")
                }
            }
        )
    }

    editingPosition?.let { pos ->
        EditPositionDialog(
            position = pos,
            onDismiss = { editingPosition = null },
            onSaveEdit = { lots, entry, sl, tp1, notes ->
                onEditPosition(pos, lots, entry, sl, tp1, notes)
                editingPosition = null
            },
            onSaveAverage = { addLots, buyPrice, notes ->
                onAveragePosition(pos, addLots, buyPrice, notes)
                editingPosition = null
            }
        )
    }

    closingPosition?.let { pos ->
        ClosePositionDialog(
            position = pos,
            onDismiss = { closingPosition = null },
            onConfirmClose = { sellLots, sellPrice, notes ->
                onClosePosition(pos, sellLots, sellPrice, notes)
                closingPosition = null
            }
        )
    }

    pendingDeletePosition?.let { pos ->
        AlertDialog(
            onDismissRequest = { pendingDeletePosition = null },
            shape = RoundedCornerShape(24.dp),
            containerColor = SlateSurface,
            title = {
                Text(
                    text = "Hapus Posisi ${pos.ticker}?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    text = "Posisi ${pos.lots} lot ${pos.ticker} akan dihapus permanen dari portofolio.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePosition(pos.id)
                        pendingDeletePosition = null
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CoralBearish,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_position_button")
                ) {
                    Text("Hapus", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeletePosition = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Batal", color = TextSecondary)
                }
            }
        )
    }

    if (showCreateAlertDialog) {
        PriceAlertCreateDialog(
            lockTicker = false,
            onDismiss = { showCreateAlertDialog = false },
            onSave = { ticker, name, condition, targetPrice, notes ->
                onCreatePriceAlert(ticker, name, condition, targetPrice, notes)
                showCreateAlertDialog = false
            }
        )
    }

    val activeAlertsCount = priceAlerts.count { it.isActive }
    val activePositionsCount = portfolioSummary.matchedPositions.size + portfolioSummary.activeOpenOrders.size

    Column(modifier = modifier.fillMaxSize()) {
        PortfolioSegmentedBar(
            selectedTab = activeSubTab,
            watchlistCount = watchlist.size,
            portfolioCount = activePositionsCount,
            alertCount = activeAlertsCount,
            showRiskJournalTab = riskAndJournalContent != null,
            onSelect = handleSelectSubTab
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = activeSubTab,
                transitionSpec = {
                    materialSharedAxisXTransition(forward = targetState.ordinal >= initialState.ordinal)
                },
                label = "portfolio_subtab_transition"
            ) { tab ->
                when (tab) {
                    PortfolioSubTab.WATCHLIST -> WatchlistTabContent(
                        watchlist = watchlist,
                        onOpenTicker = onOpenTicker,
                        onRemove = onRemoveWatchlist,
                        onNavigateToScreener = onNavigateToScreener
                    )
                    PortfolioSubTab.POSITIONS -> PortfolioTabContent(
                        summary = portfolioSummary,
                        hideBalance = hideBalance,
                        onToggleHideBalance = onToggleHideBalance,
                        aiAuditState = aiAuditState,
                        selectedTradingProfile = selectedTradingProfile,
                        onSelectTradingProfile = onSelectTradingProfile,
                        onAnalyzePortfolio = onAnalyzePortfolioWithAi,
                        onOpenTicker = onOpenTicker,
                        onMarkMatched = onMarkMatched,
                        onEdit = { editingPosition = it },
                        onCloseSell = { closingPosition = it },
                        onRequestDelete = { pendingDeletePosition = it },
                        onDeleteRealized = onDeleteRealizedTrade,
                        onAddPosition = { showAddDialog = true },
                        setupCalibrationReport = setupCalibrationReport,
                        experienceMode = experienceMode,
                        ihsgChangePct = ihsgChangePct
                    )
                    PortfolioSubTab.RISK_JOURNAL -> {
                        riskAndJournalContent?.invoke()
                    }
                    PortfolioSubTab.ALERTS -> PriceAlertsTabContent(
                        alerts = priceAlerts,
                        alertUiState = priceAlertUiState,
                        onCheckNow = onCheckAlertsNow,
                        onCreateAlert = { showCreateAlertDialog = true },
                        onToggleAlert = onTogglePriceAlert,
                        onDeleteAlert = onDeletePriceAlert,
                        onOpenTicker = onOpenTicker
                    )
                    PortfolioSubTab.TRACKER -> AccuracyTrackerTabContent(
                        trackerState = trackerState,
                        onRefresh = onRefreshTracker,
                        onEvaluate = onEvaluateTracker,
                        onOpenSettings = onOpenSettings
                    )
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = activeSubTab == PortfolioSubTab.POSITIONS,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut() + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                ExtendedFloatingActionButton(
                    onClick = { showAddDialog = true },
                    shape = CircleShape,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = {
                        Text(
                            "Tambah Posisi",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    containerColor = ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_portfolio_button")
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = activeSubTab == PortfolioSubTab.ALERTS,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut() + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                ExtendedFloatingActionButton(
                    onClick = { showCreateAlertDialog = true },
                    shape = CircleShape,
                    icon = { Icon(Icons.Rounded.AddAlert, contentDescription = null) },
                    text = {
                        Text(
                            "Buat Alert",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    containerColor = ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_price_alert_button")
                )
            }
        }
    }
}

enum class PortfolioSubTab {
    POSITIONS,
    WATCHLIST,
    RISK_JOURNAL,
    ALERTS,
    TRACKER
}

private data class PortfolioSubTabItem(
    val tab: PortfolioSubTab,
    val label: String,
    val badgeCount: Int,
    val testTag: String
)

@Composable
private fun PortfolioSegmentedBar(
    selectedTab: PortfolioSubTab,
    watchlistCount: Int,
    portfolioCount: Int,
    alertCount: Int,
    showRiskJournalTab: Boolean,
    onSelect: (PortfolioSubTab) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val tabs = buildList {
        add(PortfolioSubTabItem(PortfolioSubTab.POSITIONS, "Posisi", portfolioCount, "subtab_portfolio"))
        add(PortfolioSubTabItem(PortfolioSubTab.WATCHLIST, "Pantau", watchlistCount, "subtab_watchlist"))
        if (showRiskJournalTab) {
            add(PortfolioSubTabItem(PortfolioSubTab.RISK_JOURNAL, "Risiko & Jurnal", 0, "subtab_risk_journal"))
        }
        add(PortfolioSubTabItem(PortfolioSubTab.ALERTS, "Alert", alertCount, "subtab_alerts"))
        add(PortfolioSubTabItem(PortfolioSubTab.TRACKER, "Rapor", 0, "subtab_tracker"))
    }

    val isDark = LocalTerminalColors.current.isDark
    Surface(
        color = SlateSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { item ->
                    val isSelected = selectedTab == item.tab
                    val pillBg by animateColorAsState(
                        targetValue = when {
                            isSelected && isDark -> ElectricCyan.copy(alpha = 0.20f)
                            isSelected -> CyanMuted
                            isDark -> SubtleSurface
                            else -> ElevatedNavy.copy(alpha = 0.72f)
                        },
                        label = "subtab_bg_${item.tab.name}"
                    )
                    val labelColor by animateColorAsState(
                        targetValue = if (isSelected) ElectricCyan else TextSecondary,
                        label = "subtab_fg_${item.tab.name}"
                    )

                    Surface(
                        color = pillBg,
                        shape = CircleShape,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) ElectricCyan.copy(alpha = 0.55f) else HairlineBorder.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .semantics {
                                role = Role.Tab
                                selected = isSelected
                            }
                            .clickable {
                                if (!isSelected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(item.tab)
                                }
                            }
                            .testTag(item.testTag)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = labelColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.badgeCount > 0) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    color = if (isSelected) ElectricCyan else ElevatedNavy,
                                    shape = CircleShape
                                ) {
                                    Text(
                                        text = if (item.badgeCount > 99) "99+" else item.badgeCount.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else TextSecondary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchlistTabContent(
    watchlist: List<WatchlistEntity>,
    onOpenTicker: (String) -> Unit,
    onRemove: (String) -> Unit,
    onNavigateToScreener: () -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (watchlist.isEmpty()) {
            item(key = "watchlist_empty", contentType = "empty_state") {
                EmptyStateCard(
                    icon = Icons.Rounded.Bookmark,
                    title = "Watchlist Kosong",
                    subtitle = "Tandai saham favorit dari Screener untuk pantau cepat.",
                    actionLabel = "Jelajahi Screener",
                    onAction = onNavigateToScreener
                )
            }
        } else {
            items(
                items = watchlist,
                key = { it.ticker },
                contentType = { "watchlist_card" }
            ) { item ->
                val chg = item.changePercent
                val chgColor = when {
                    chg == null -> TextSecondary
                    chg > 0.0 -> EmeraldBullish
                    chg < 0.0 -> CoralBearish
                    else -> TextSecondary
                }
                val priceFormatted = remember(item.lastPrice) { BeiPricing.formatPriceIdr(item.lastPrice) }
                val chgFormatted = remember(chg) { BeiPricing.formatPercent(chg) }
                Card(
                    onClick = { onOpenTicker(item.ticker) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("watchlist_card_${item.ticker}"),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp),
                    border = null
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = item.ticker,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                SyariahBadge(isSyariah = item.isSyariah)
                                if (!item.verdict.isNullOrBlank()) {
                                    VerdictChip(verdict = item.verdict)
                                }
                            }
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val metaText = remember(item.powerScore, item.asOf) {
                                buildList {
                                    item.powerScore?.let { add("PS $it") }
                                    item.asOf?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }.joinToString(" • ")
                            }
                            if (metaText.isNotEmpty()) {
                                Text(
                                    text = metaText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = priceFormatted,
                                    style = PriceLargeStyle,
                                    color = TextPrimary
                                )
                                Surface(
                                    color = chgColor.copy(alpha = 0.14f),
                                    shape = CircleShape
                                ) {
                                    Text(
                                        text = chgFormatted,
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = chgColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onRemove(item.ticker) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Hapus dari watchlist",
                                    tint = TextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortfolioTabContent(
    summary: PortfolioSummary,
    hideBalance: Boolean,
    onToggleHideBalance: () -> Unit,
    aiAuditState: AiUiState<AiPortfolioAudit>,
    selectedTradingProfile: TradingProfile,
    onSelectTradingProfile: (TradingProfile) -> Unit,
    onAnalyzePortfolio: () -> Unit,
    onOpenTicker: (String) -> Unit,
    onMarkMatched: (PortfolioPositionEntity) -> Unit,
    onEdit: (PortfolioPositionEntity) -> Unit,
    onCloseSell: (PortfolioPositionEntity) -> Unit,
    onRequestDelete: (PortfolioPositionEntity) -> Unit,
    onDeleteRealized: (Long) -> Unit,
    onAddPosition: () -> Unit = {},
    setupCalibrationReport: SetupCalibrationReport? = null,
    experienceMode: ExperienceMode = ExperienceMode.PRO,
    ihsgChangePct: Double? = null
) {
    val pnlColor = when {
        summary.totalNetPnlIdr > 0.0 -> EmeraldBullish
        summary.totalNetPnlIdr < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val realizedColor = when {
        summary.totalRealizedPnlIdr > 0.0 -> EmeraldBullish
        summary.totalRealizedPnlIdr < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val marketValueIdr = (summary.totalInvestedIdr + summary.totalNetPnlIdr).coerceAtLeast(0.0)
    val matchedCount = summary.matchedPositions.size
    val maskIdr: (Double) -> String = { amount ->
        if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(amount)
    }

    val effectiveCalibrationReport = remember(setupCalibrationReport, summary.realizedTrades) {
        setupCalibrationReport ?: if (summary.realizedTrades.isNotEmpty()) {
            SetupCalibrationEngine.evaluate(summary.realizedTrades)
        } else {
            null
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("portfolio_positions_list"),
        contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Hero Portfolio Summary Card with theme-aware semantic gradient backdrop
        item(key = "portfolio_hero_summary", contentType = "hero_summary") {
            val palette = LocalTerminalColors.current
            val isDark = palette.isDark
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = if (isDark) ElevatedNavy else SlateSurface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 2.dp),
                border = BorderStroke(
                    1.dp,
                    if (isDark) ElectricCyan.copy(alpha = 0.28f) else ElectricCyan.copy(alpha = 0.22f)
                )
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(
                            id = if (isDark) R.drawable.img_market_hero_1795830468498
                            else R.drawable.img_header_fresh_bg_1795834258906
                        ),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = if (isDark) 0.28f else 0.45f,
                        modifier = Modifier
                            .matchParentSize()
                            .drawWithCache {
                                val heroBrush = Brush.horizontalGradient(
                                    colors = listOf(
                                        palette.portfolioHeroStart.copy(alpha = 0.90f),
                                        palette.portfolioHeroMid.copy(alpha = if (isDark) 0.65f else 0.78f),
                                        palette.portfolioHeroEnd.copy(alpha = if (isDark) 0.42f else 0.70f)
                                    )
                                )
                                onDrawWithContent {
                                    drawContent()
                                    drawRect(heroBrush)
                                }
                            }
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = if (isDark) SubtleSurface else SlateSurface,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.22f)),
                                modifier = Modifier.size(30.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_portfolio_bag),
                                        contentDescription = null,
                                        tint = Color.Unspecified,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Nilai Portofolio",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary
                            )
                            Surface(
                                color = ElectricCyan.copy(alpha = 0.14f),
                                shape = CircleShape
                            ) {
                                Text(
                                    text = "$matchedCount Aktif",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ElectricCyan,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onToggleHideBalance,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("toggle_hide_balance_button")
                        ) {
                            Icon(
                                imageVector = if (hideBalance) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (hideBalance) "Tampilkan nominal saldo" else "Sembunyikan nominal saldo",
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hideBalance) {
                            Text(
                                text = maskIdr(marketValueIdr),
                                style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            AnimatedSpringDoubleCounter(
                                targetValue = marketValueIdr,
                                formatter = { BeiPricing.formatIdr(it) },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (matchedCount > 0) {
                            Surface(
                                color = pnlColor.copy(alpha = 0.16f),
                                shape = CircleShape
                            ) {
                                Text(
                                    text = BeiPricing.formatPercent(summary.totalNetPnlPct),
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = pnlColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    // Crisp 2-tile KPI row: Modal (Allocation) & Floating P/L
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PortfolioKpiTile(
                            label = "Modal",
                            value = maskIdr(summary.totalInvestedIdr),
                            valueColor = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioKpiTile(
                            label = "Untung/Rugi",
                            value = maskIdr(summary.totalNetPnlIdr),
                            valueColor = pnlColor,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    val finiteIhsgPct = ihsgChangePct?.takeIf { it.isFinite() }
                    val isDownside = summary.totalNetPnlIdr < 0.0
                    if (matchedCount > 0 && (finiteIhsgPct != null || isDownside)) {
                        PortfolioBenchmarkDownsideStrip(
                            portfolioPnlPct = summary.totalNetPnlPct,
                            portfolioPnlIdr = summary.totalNetPnlIdr,
                            ihsgChangePct = finiteIhsgPct,
                            experienceMode = experienceMode,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 4.dp)
                        )
                    }

                    // Compact status & realized strip (replaces verbose sub-caption)
                    val openCount = summary.activeOpenOrders.size
                    if (summary.realizedTrades.isNotEmpty() || openCount > 0) {
                        Surface(
                            color = SubtleSurface.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 4.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (summary.realizedTrades.isNotEmpty()) {
                                        Text(
                                            text = "Realisasi (${summary.realizedWins}W/${summary.realizedLosses}L)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = maskIdr(summary.totalRealizedPnlIdr),
                                            style = MonoLabelSmallStyle,
                                            fontWeight = FontWeight.Bold,
                                            color = realizedColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    } else {
                                        Text(
                                            text = "Antrean Order",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "$openCount Aktif",
                                            style = MonoLabelSmallStyle,
                                            fontWeight = FontWeight.Bold,
                                            color = WarmAmber,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                if (summary.realizedTrades.isNotEmpty()) {
                                    val totalClosed = (summary.realizedWins + summary.realizedLosses).coerceAtLeast(1)
                                    val winRatio = (summary.realizedWins.toFloat() / totalClosed.toFloat()).coerceIn(0f, 1f)
                                    val winBarColor = EmeraldBullish
                                    val lossBarColor = CoralBearish.copy(alpha = 0.78f)
                                    val dividerBarColor = SlateSurface
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .drawWithCache {
                                                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                                                val winW = size.width * winRatio
                                                val lossW = (size.width - winW).coerceAtLeast(0f)
                                                onDrawBehind {
                                                    drawRoundRect(
                                                        color = lossBarColor,
                                                        topLeft = Offset.Zero,
                                                        size = size,
                                                        cornerRadius = radius
                                                    )
                                                    if (winW > 0f) {
                                                        drawRoundRect(
                                                            color = winBarColor,
                                                            topLeft = Offset.Zero,
                                                            size = Size(winW, size.height),
                                                            cornerRadius = radius
                                                        )
                                                    }
                                                    if (winW > 0f && lossW > 0f) {
                                                        drawLine(
                                                            color = dividerBarColor,
                                                            start = Offset(winW, 0f),
                                                            end = Offset(winW, size.height),
                                                            strokeWidth = 2.dp.toPx()
                                                        )
                                                    }
                                                }
                                            }
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            }
        }

        if (summary.matchedPositions.isEmpty() &&
            summary.activeOpenOrders.isEmpty() &&
            summary.expiredDayOrders.isEmpty() &&
            summary.realizedTrades.isEmpty()
        ) {
            item(key = "portfolio_empty_card", contentType = "empty_state") {
                EditorialPortfolioEmptyCard(onAddFirstPosition = onAddPosition)
            }
        }

        // Active Positions FIRST right below Portfolio Hero Summary
        if (summary.matchedPositions.isNotEmpty()) {
            item(key = "section_matched_positions", contentType = "section_header") {
                PortfolioSectionHeader(
                    title = "Posisi Aktif",
                    count = summary.matchedPositions.size,
                    accentColor = EmeraldBullish
                )
            }
            items(
                items = summary.matchedPositions,
                key = { "matched_${it.id}" },
                contentType = { "position_card" }
            ) { pos ->
                PortfolioPositionCard(
                    pos = pos,
                    badgeText = "Aktif",
                    badgeColor = EmeraldBullish,
                    hideBalance = hideBalance,
                    showMatchAction = false,
                    onOpenTicker = { onOpenTicker(pos.ticker) },
                    onMarkMatched = {},
                    onEdit = { onEdit(pos) },
                    onCloseSell = { onCloseSell(pos) },
                    onDelete = { onRequestDelete(pos) }
                )
            }
        }

        // Progressive Disclosure: Gemini AI Portfolio Audit & Behavior Coach (compact 1-line headers)
        item(key = "portfolio_ai_audit", contentType = "ai_audit") {
            com.example.ui.components.CollapsibleSectionCard(
                title = "Audit AI",
                subtitle = null,
                icon = Icons.Rounded.AutoAwesome,
                badgeText = if (aiAuditState is AiUiState.Success) "Siap" else "Audit",
                badgeColor = ElectricCyan,
                iconTint = ElectricCyan,
                initiallyExpanded = aiAuditState is AiUiState.Success || aiAuditState is AiUiState.Loading,
                saveKey = "portfolio_ai_audit_card",
                headerTestTag = "portfolio_ai_audit_collapsible_header"
            ) {
                AiPortfolioAuditCard(
                    auditState = aiAuditState,
                    hasPositions = summary.matchedPositions.isNotEmpty() || summary.activeOpenOrders.isNotEmpty(),
                    selectedProfile = selectedTradingProfile,
                    onSelectProfile = onSelectTradingProfile,
                    onAnalyzePortfolio = onAnalyzePortfolio,
                    onOpenTicker = onOpenTicker
                )
            }
        }

        item(key = "behavior_coach_card", contentType = "behavior_coach") {
            com.example.ui.components.CollapsibleSectionCard(
                title = "Disiplin",
                subtitle = null,
                icon = Icons.Rounded.Insights,
                badgeText = "${summary.realizedTrades.size} Trade",
                badgeColor = WarmAmber,
                iconTint = WarmAmber,
                initiallyExpanded = false,
                saveKey = "portfolio_behavior_coach_card",
                headerTestTag = "portfolio_behavior_coach_collapsible_header"
            ) {
                BehaviorCoachCard(
                    matchedPositions = summary.matchedPositions,
                    realizedTrades = summary.realizedTrades
                )
            }
        }

        if (summary.activeOpenOrders.isNotEmpty()) {
            item(key = "section_open_orders", contentType = "section_header") {
                PortfolioSectionHeader(
                    title = "Antrean Order",
                    count = summary.activeOpenOrders.size,
                    accentColor = WarmAmber
                )
            }
            items(
                items = summary.activeOpenOrders,
                key = { "open_${it.id}" },
                contentType = { "position_card" }
            ) { pos ->
                PortfolioPositionCard(
                    pos = pos,
                    badgeText = "Antre • ${pos.orderValidity}",
                    badgeColor = WarmAmber,
                    hideBalance = hideBalance,
                    showMatchAction = true,
                    onOpenTicker = { onOpenTicker(pos.ticker) },
                    onMarkMatched = { onMarkMatched(pos) },
                    onEdit = { onEdit(pos) },
                    onCloseSell = {},
                    onDelete = { onRequestDelete(pos) }
                )
            }
        }

        if (summary.expiredDayOrders.isNotEmpty()) {
            item(key = "section_expired_orders", contentType = "section_header") {
                PortfolioSectionHeader(
                    title = "Order Kadaluarsa",
                    count = summary.expiredDayOrders.size,
                    accentColor = CoralBearish
                )
            }
            items(
                items = summary.expiredDayOrders,
                key = { "expired_${it.id}" },
                contentType = { "position_card" }
            ) { pos ->
                PortfolioPositionCard(
                    pos = pos,
                    badgeText = "Kadaluarsa",
                    badgeColor = CoralBearish,
                    hideBalance = hideBalance,
                    showMatchAction = false,
                    onOpenTicker = { onOpenTicker(pos.ticker) },
                    onMarkMatched = {},
                    onEdit = { onEdit(pos) },
                    onCloseSell = {},
                    onDelete = { onRequestDelete(pos) }
                )
            }
        }

        if (effectiveCalibrationReport != null) {
            item(key = "portfolio_setup_calibration", contentType = "setup_calibration") {
                if (experienceMode == ExperienceMode.PEMULA) {
                    CollapsibleSectionCard(
                        title = "Kalibrasi",
                        subtitle = null,
                        icon = Icons.Rounded.Assessment,
                        badgeText = if (effectiveCalibrationReport.isEnforcementReady) {
                            "Siap ${effectiveCalibrationReport.counterfactualObservedN}/${effectiveCalibrationReport.minCounterfactualN}"
                        } else {
                            "Shadow ${effectiveCalibrationReport.counterfactualObservedN}/${effectiveCalibrationReport.minCounterfactualN}"
                        },
                        badgeColor = if (effectiveCalibrationReport.isEnforcementReady) EmeraldBullish else WarmAmber,
                        iconTint = ElectricCyan,
                        initiallyExpanded = false,
                        saveKey = "portfolio_setup_calibration_card_${experienceMode.name}",
                        headerTestTag = "portfolio_setup_calibration_collapsible_header"
                    ) {
                        SetupCalibrationCard(report = effectiveCalibrationReport)
                    }
                } else {
                    SetupCalibrationCard(report = effectiveCalibrationReport)
                }
            }
        }

        if (summary.realizedTrades.isNotEmpty()) {
            item(key = "section_realized_trades", contentType = "section_header") {
                PortfolioSectionHeader(
                    title = "Jurnal Realisasi",
                    count = summary.realizedTrades.size,
                    accentColor = realizedColor
                )
            }
            item(key = "monthly_execution_summary", contentType = "monthly_execution_summary") {
                MonthlyExecutionSummaryCard(
                    realizedTrades = summary.realizedTrades,
                    hideBalance = hideBalance
                )
            }
            items(
                items = summary.realizedTrades,
                key = { "realized_${it.id}" },
                contentType = { "realized_card" }
            ) { trade ->
                RealizedTradeCard(
                    trade = trade,
                    hideBalance = hideBalance,
                    onOpenTicker = { onOpenTicker(trade.ticker) },
                    onDelete = { onDeleteRealized(trade.id) }
                )
            }
        }
    }
}

@Composable
private fun PortfolioBenchmarkDownsideStrip(
    portfolioPnlPct: Double,
    portfolioPnlIdr: Double,
    ihsgChangePct: Double?,
    experienceMode: ExperienceMode,
    modifier: Modifier = Modifier
) {
    val safePortfolioPct = if (portfolioPnlPct.isFinite()) portfolioPnlPct else 0.0
    val isDownside = portfolioPnlIdr < 0.0
    val relativeDelta = ihsgChangePct?.let { safePortfolioPct - it }
    val isOutperforming = relativeDelta != null && relativeDelta >= 0.0

    val containerBg = when {
        isOutperforming && !isDownside -> EmeraldSurface.copy(alpha = 0.28f)
        else -> SubtleSurface.copy(alpha = 0.88f)
    }
    val borderColor = when {
        isOutperforming && !isDownside -> EmeraldBullish.copy(alpha = 0.28f)
        isDownside -> ElectricCyan.copy(alpha = 0.24f)
        else -> HairlineBorder.copy(alpha = 0.65f)
    }

    Surface(
        color = containerBg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.testTag("portfolio_benchmark_downside_strip")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (ihsgChangePct != null && relativeDelta != null) {
                val badgeColor = if (isOutperforming) EmeraldBullish else WarmAmber
                val badgeBg = if (isOutperforming) {
                    EmeraldSurface.copy(alpha = 0.45f)
                } else {
                    AmberSurface.copy(alpha = 0.45f)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Insights,
                            contentDescription = null,
                            tint = if (isOutperforming) EmeraldBullish else ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Vs IHSG (${BeiPricing.formatPercent(ihsgChangePct)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = badgeBg,
                        shape = CircleShape
                    ) {
                        Text(
                            text = if (isOutperforming) {
                                "Unggul ${BeiPricing.formatPercent(relativeDelta)}"
                            } else {
                                "${BeiPricing.formatPercent(relativeDelta)} vs IHSG"
                            },
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (isDownside) {
                val calmNote = if (ihsgChangePct != null && ihsgChangePct < 0.0 && isOutperforming) {
                    "Lebih tahan dari IHSG — patuhi batas Stop Loss."
                } else {
                    "Fluktuasi wajar — tetap patuhi batas Stop Loss."
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(15.dp)
                    )
                    Text(
                        text = calmNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PortfolioSectionHeader(
    title: String,
    count: Int,
    accentColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Surface(
            color = accentColor.copy(alpha = 0.14f),
            shape = CircleShape
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PortfolioPositionCard(
    pos: PortfolioPositionEntity,
    badgeText: String,
    badgeColor: Color,
    hideBalance: Boolean,
    showMatchAction: Boolean,
    onOpenTicker: () -> Unit,
    onMarkMatched: () -> Unit,
    onEdit: () -> Unit,
    onCloseSell: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isMatched = pos.status == "MATCHED"
    val refPrice = pos.lastPrice?.takeIf { it > 0.0 } ?: pos.entryPrice
    val (pnlIdr, pnlPct) = remember(isMatched, pos.lots, pos.entryPrice, refPrice) {
        if (isMatched) {
            BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, refPrice)
        } else 0.0 to 0.0
    }
    val pnlColor = if (pnlIdr >= 0.0) EmeraldBullish else CoralBearish

    val posInteractionSource = remember { MutableInteractionSource() }
    val posCardShape = RoundedCornerShape(20.dp)
    Surface(
        shape = posCardShape,
        color = SlateSurface,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .bentoPressScale(posInteractionSource)
            .clip(posCardShape)
            .clickable(
                interactionSource = posInteractionSource,
                indication = LocalIndication.current,
                onClick = onOpenTicker
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header: Ticker + badges + delete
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
                        text = pos.ticker,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    SyariahBadge(isSyariah = pos.isSyariah)
                    Surface(
                        color = badgeColor.copy(alpha = 0.16f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus posisi",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Lot + Avg vs Net P&L / Order Date (collision-safe on 360dp widths)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${pos.lots} lot • ${BeiPricing.formatPriceIdr(pos.entryPrice)}",
                    style = MetricValueStyle,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp)
                )
                if (isMatched) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(pnlIdr),
                            style = MetricValueStyle,
                            color = pnlColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            color = pnlColor.copy(alpha = 0.14f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = BeiPricing.formatPercent(pnlPct),
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.Bold,
                                color = pnlColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = pos.orderDateWib,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            // Adaptive price levels strip
            val isLargeFont = LocalDensity.current.fontScale >= 1.4f
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.padding(end = 4.dp)
            ) {
                if (isLargeFont) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PositionLevelCell("Stop Loss", BeiPricing.formatPriceIdr(pos.stopLoss), CoralBearish, Modifier.weight(1f))
                            PositionLevelCell("Target TP1", BeiPricing.formatPriceIdr(pos.takeProfit1), EmeraldBullish, Modifier.weight(1f))
                        }
                        PositionLevelCell("Harga", BeiPricing.formatPriceIdr(refPrice), TextSecondary, Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PositionLevelCell("Stop Loss", BeiPricing.formatPriceIdr(pos.stopLoss), CoralBearish, Modifier.weight(1f))
                        PositionLevelCell("Target TP1", BeiPricing.formatPriceIdr(pos.takeProfit1), EmeraldBullish, Modifier.weight(1f))
                        PositionLevelCell("Harga", BeiPricing.formatPriceIdr(refPrice), TextSecondary, Modifier.weight(1f))
                    }
                }
            }

            if (pos.stopLoss > 0.0 && pos.takeProfit1 > pos.stopLoss && refPrice > 0.0) {
                SlToTp1ProgressBar(
                    positionId = pos.id,
                    stopLoss = pos.stopLoss,
                    entryPrice = pos.entryPrice,
                    currentPrice = refPrice,
                    takeProfit1 = pos.takeProfit1,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp)
                )
            }

            if (isMatched && pos.lots > 0 && pos.entryPrice > 0.0 && refPrice > 0.0) {
                val partialTarget = remember(pos.takeProfit1, pos.entryPrice) {
                    val raw = if (pos.takeProfit1 > 0.0) minOf(pos.takeProfit1, pos.entryPrice * 1.04) else pos.entryPrice * 1.04
                    BeiPricing.roundToBeiFraction(raw)
                }
                val partialHit = partialTarget > 0.0 && refPrice >= partialTarget
                val heldTradingDays = remember(pos.orderDateWib, pos.createdAt) {
                    countBeiWeekdaysSince(pos.orderDateWib, pos.createdAt)
                }
                val targetPriceText = remember(partialTarget) { BeiPricing.formatPriceIdr(partialTarget) }
                Surface(
                    color = if (partialHit) EmeraldSurface.copy(alpha = 0.40f) else ElevatedNavy.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                pos.lots == 1 && partialHit -> "Target 100% tercapai • $targetPriceText"
                                partialHit -> "TP 50% tercapai • $targetPriceText + Trail"
                                pos.lots == 1 -> "Exit 100%: $targetPriceText"
                                else -> "TP 50%: $targetPriceText • Trail"
                            },
                            style = MonoLabelSmallStyle,
                            fontWeight = if (partialHit) FontWeight.Bold else FontWeight.Medium,
                            color = if (partialHit) EmeraldBullish else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        if (heldTradingDays >= 5) {
                            Surface(
                                color = AmberSurface.copy(alpha = 0.75f),
                                shape = CircleShape
                            ) {
                                Text(
                                    text = "H$heldTradingDays • Cek",
                                    style = MonoLabelSmallStyle,
                                    color = WarmAmber,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (pos.notes.isNotBlank()) {
                Text(
                    text = pos.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }

            if (isMatched) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onEdit,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = SubtleSurface,
                            contentColor = TextPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("edit_position_${pos.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Edit / Avg",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = onCloseSell,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = EmeraldBullish.copy(alpha = 0.16f),
                            contentColor = EmeraldBullish
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("close_position_${pos.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Sell,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Jual",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (showMatchAction) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onEdit,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = SubtleSurface,
                            contentColor = TextPrimary
                        ),
                        modifier = Modifier
                            .weight(0.9f)
                            .heightIn(min = 48.dp)
                            .testTag("edit_position_${pos.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Edit",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = onMarkMatched,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = EmeraldBullish.copy(alpha = 0.16f),
                            contentColor = EmeraldBullish
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Sudah Match",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                FilledTonalButton(
                    onClick = onEdit,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = SubtleSurface,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp)
                        .heightIn(min = 48.dp)
                        .testTag("edit_position_${pos.id}")
                ) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "Edit Order",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun PositionLevelCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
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
            style = MonoLabelSmallStyle,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccuracyTrackerTabContent(
    trackerState: TrackerUiState,
    onRefresh: () -> Unit,
    onEvaluate: () -> Unit,
    onOpenSettings: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "tracker_header_card", contentType = "tracker_header") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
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
                            text = "Rapor Akurasi",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Audit sinyal H+5 / H+20",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    if (trackerState.reportState !is UiLoadState.StandaloneNotice) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "Muat ulang rapor",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            FilledTonalButton(
                                onClick = onEvaluate,
                                enabled = !trackerState.isEvaluating,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = CyanMuted,
                                    contentColor = ElectricCyan
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("evaluate_tracker_button")
                            ) {
                                Text(
                                    text = if (trackerState.isEvaluating) "Proses..." else "Evaluasi",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        if (trackerState.feedback != null) {
            item(key = "tracker_feedback_banner", contentType = "feedback_banner") {
                OfflineCacheBanner(message = trackerState.feedback)
            }
        }

        when (val rState = trackerState.reportState) {
            UiLoadState.Idle, UiLoadState.Loading -> {
                item(key = "tracker_loading", contentType = "loading") {
                    ScreenerListSkeleton(
                        itemCount = 3,
                        modifier = Modifier.testTag("tracker_loading_skeleton")
                    )
                }
            }
            is UiLoadState.StandaloneNotice -> {
                item(key = "tracker_standalone_notice", contentType = "empty_state") {
                    EmptyStateCard(
                        icon = Icons.Rounded.Assessment,
                        title = "Membutuhkan Server Backend",
                        subtitle = rState.message,
                        actionLabel = "Buka Pengaturan",
                        onAction = onOpenSettings
                    )
                }
            }
            is UiLoadState.NeedsConfig -> {
                item(key = "tracker_needs_config", contentType = "empty_state") {
                    ServerSetupPromptCard(message = rState.message, onOpenSettings = onOpenSettings)
                }
            }
            is UiLoadState.Error -> {
                item(key = "tracker_error", contentType = "error_state") {
                    ErrorStateCard(message = rState.message, onRetry = onRefresh, onOpenSettings = onOpenSettings)
                }
            }
            is UiLoadState.Ready -> {
                val report = rState.data
                item(key = "tracker_summary_card", contentType = "tracker_summary") {
                    TrackerSummaryCard(report = report)
                }
                if (report.byRegime.isNotEmpty()) {
                    item(key = "tracker_by_regime_card", contentType = "tracker_by_regime") {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = SlateSurface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Per Rezim IHSG", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                report.byRegime.forEach { (regimeName, stat) ->
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = regimeName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (regimeName == "RISK_ON") EmeraldBullish else WarmAmber
                                        )
                                        Text(
                                            text = "Total ${stat.total} • Fill ${stat.filled} • TP1 ${stat.tp1} • SL ${stat.sl}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerSummaryCard(report: TrackerReportResponse) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val isLargeFont = LocalDensity.current.fontScale >= 1.4f
            if (isLargeFont) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("Fill Rate", BeiPricing.formatPercent(report.fillRatePct, signed = false), ElectricCyan, Modifier.weight(1f))
                    TrackerStat("Win Rate", BeiPricing.formatPercent(report.winRatePct, signed = false), EmeraldBullish, Modifier.weight(1f))
                }
                HorizontalDivider(color = HairlineBorder)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("SL Hit", BeiPricing.formatPercent(report.slRatePct, signed = false), CoralBearish, Modifier.weight(1f))
                    TrackerStat("Avg Net", BeiPricing.formatPercent(report.avgClosedReturnPct), TextPrimary, Modifier.weight(1f))
                }
                HorizontalDivider(color = HairlineBorder)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("Sinyal", report.totalRecords.toString(), TextPrimary, Modifier.weight(1f))
                    TrackerStat("Selesai", "${report.filledCount}/${report.closedCount}", TextSecondary, Modifier.weight(1f))
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("Fill Rate", BeiPricing.formatPercent(report.fillRatePct, signed = false), ElectricCyan, Modifier.weight(1f))
                    TrackerStat("Win Rate", BeiPricing.formatPercent(report.winRatePct, signed = false), EmeraldBullish, Modifier.weight(1f))
                    TrackerStat("SL Hit", BeiPricing.formatPercent(report.slRatePct, signed = false), CoralBearish, Modifier.weight(1f))
                }
                HorizontalDivider(color = HairlineBorder)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("Avg Net", BeiPricing.formatPercent(report.avgClosedReturnPct), TextPrimary, Modifier.weight(1f))
                    TrackerStat("Sinyal", report.totalRecords.toString(), TextPrimary, Modifier.weight(1f))
                    TrackerStat("Selesai", "${report.filledCount}/${report.closedCount}", TextSecondary, Modifier.weight(1f))
                }
            }
            HorizontalDivider(color = HairlineBorder)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Pending ${report.pending}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text("Open ${report.open}", style = MaterialTheme.typography.labelSmall, color = WarmAmber)
                Text("Expired ${report.expiredUnfilled}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text("TP1 ${report.tp1HitCount} • SL ${report.slHitCount}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun TrackerStat(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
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
            style = PriceLargeStyle,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SlToTp1ProgressBar(
    positionId: Long,
    stopLoss: Double,
    entryPrice: Double,
    currentPrice: Double,
    takeProfit1: Double,
    modifier: Modifier = Modifier
) {
    val range = (takeProfit1 - stopLoss).coerceAtLeast(1.0)
    val progress = ((currentPrice - stopLoss) / range).toFloat().coerceIn(0f, 1f)
    val entryFraction = ((entryPrice - stopLoss) / range).toFloat().coerceIn(0f, 1f)
    val distToSlPct = ((stopLoss - currentPrice) / currentPrice) * 100.0
    val distToTp1Pct = ((takeProfit1 - currentPrice) / currentPrice) * 100.0

    val fillColor = when {
        currentPrice <= stopLoss || progress < 0.25f -> CoralBearish
        progress < 0.50f -> WarmAmber
        progress < 0.80f -> ElectricCyan
        else -> EmeraldBullish
    }
    val statusLabel = when {
        currentPrice <= stopLoss -> "Tersentuh SL"
        currentPrice >= takeProfit1 -> "Capai TP1"
        progress < 0.25f -> "Dekat SL"
        progress >= 0.80f -> "Dekat TP1"
        else -> "SL → TP1"
    }
    val trackColor = ElevatedNavy
    val entryTickColor = TextMuted.copy(alpha = 0.85f)

    Column(
        modifier = modifier.testTag("sl_tp_progress_$positionId"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SL ${BeiPricing.formatPercent(distToSlPct)}",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.SemiBold,
                color = CoralBearish,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fillColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "TP1 ${BeiPricing.formatPercent(distToTp1Pct)}",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.SemiBold,
                color = EmeraldBullish,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .drawWithCache {
                    val cy = size.height / 2f
                    val strokePx = 6.dp.toPx()
                    val pad = strokePx / 2f
                    val usableW = (size.width - strokePx).coerceAtLeast(1f)
                    val trackStart = Offset(pad, cy)
                    val trackEnd = Offset(pad + usableW, cy)
                    val fillEndX = pad + usableW * progress
                    val fillEnd = Offset(fillEndX, cy)
                    val entryX = pad + usableW * entryFraction
                    val tickStart = Offset(entryX, 1.dp.toPx())
                    val tickEnd = Offset(entryX, size.height - 1.dp.toPx())
                    val tickStroke = 1.5.dp.toPx()
                    val dotRadius = 4.dp.toPx()

                    onDrawBehind {
                        drawLine(
                            color = trackColor,
                            start = trackStart,
                            end = trackEnd,
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                        if (progress > 0f) {
                            drawLine(
                                color = fillColor,
                                start = trackStart,
                                end = fillEnd,
                                strokeWidth = strokePx,
                                cap = StrokeCap.Round
                            )
                        }
                        drawLine(
                            color = entryTickColor,
                            start = tickStart,
                            end = tickEnd,
                            strokeWidth = tickStroke,
                            cap = StrokeCap.Round
                        )
                        drawCircle(
                            color = fillColor,
                            radius = dotRadius,
                            center = fillEnd
                        )
                    }
                }
        )
    }
}

@Composable
private fun PortfolioKpiTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SubtleSurface.copy(alpha = 0.85f),
        shape = RoundedCornerShape(14.dp),
        border = null,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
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
                style = MetricValueStyle,
                color = valueColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EditorialPortfolioEmptyCard(
    onAddFirstPosition: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                border = null,
                color = SubtleSurface,
                modifier = Modifier
                    .width(198.dp)
                    .height(148.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_portfolio),
                    contentDescription = "Ilustrasi portofolio kosong",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Text(
                text = "Mulai Portofolio Pertamamu",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Pantau P&L & target BEI.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Button(
                onClick = onAddFirstPosition,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = "+ Catat Saham Pertama",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}


private val PORTFOLIO_WIB_TIME_ZONE: java.util.TimeZone =
    java.util.TimeZone.getTimeZone("Asia/Jakarta")

private val PORTFOLIO_ISO_DATE_WIB_FORMAT = object : ThreadLocal<java.text.SimpleDateFormat>() {
    override fun initialValue(): java.text.SimpleDateFormat =
        java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = PORTFOLIO_WIB_TIME_ZONE
            isLenient = false
        }
}

private fun countBeiWeekdaysSince(orderDateWib: String, fallbackCreatedAt: Long): Int {
    val tz = PORTFOLIO_WIB_TIME_ZONE
    val startCal = java.util.Calendar.getInstance(tz).apply {
        val clean = orderDateWib.trim().take(10)
        val parsed = if (clean.length == 10) {
            runCatching {
                val sdf = PORTFOLIO_ISO_DATE_WIB_FORMAT.get()
                    ?: java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                        timeZone = tz
                        isLenient = false
                    }
                sdf.parse(clean)
            }.getOrNull()
        } else null
        timeInMillis = parsed?.time ?: fallbackCreatedAt
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }
    val todayCal = java.util.Calendar.getInstance(tz).apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }
    if (!startCal.before(todayCal)) return 0
    var weekdays = 0
    val cursor = startCal.clone() as java.util.Calendar
    while (cursor.before(todayCal)) {
        cursor.add(java.util.Calendar.DAY_OF_MONTH, 1)
        val dow = cursor.get(java.util.Calendar.DAY_OF_WEEK)
        if (dow != java.util.Calendar.SATURDAY && dow != java.util.Calendar.SUNDAY) {
            weekdays++
        }
    }
    return weekdays
}

@Composable
private fun BehaviorCoachCard(
    matchedPositions: List<PortfolioPositionEntity>,
    realizedTrades: List<RealizedTradeEntity> = emptyList()
) {
    fun matchedNetReturnPct(pos: PortfolioPositionEntity): Double? {
        if (pos.entryPrice <= 0.0) return null
        val ref = pos.lastPrice?.takeIf { it > 0.0 } ?: pos.entryPrice
        return if (pos.lots > 0) {
            BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, ref).second
        } else {
            val buyCost = pos.entryPrice * (1.0 + BeiPricing.BUY_FEE_RATE)
            val sellNet = ref * (1.0 - BeiPricing.SELL_FEE_RATE)
            if (buyCost > 0.0) ((sellNet - buyCost) / buyCost) * 100.0 else null
        }
    }

    val (patuhReturns, overrideReturns, patuhAvg, overrideAvg) = remember(matchedPositions, realizedTrades) {
        val patuh = buildList {
            matchedPositions
                .filter { it.notes.contains("[PATUH]", ignoreCase = true) }
                .mapNotNullTo(this) { matchedNetReturnPct(it) }
            realizedTrades
                .filter { it.notes.contains("[PATUH]", ignoreCase = true) }
                .mapTo(this) { it.realizedPnlPct }
        }
        val overrides = buildList {
            matchedPositions
                .filter { it.notes.contains("[OVERRIDE]", ignoreCase = true) }
                .mapNotNullTo(this) { matchedNetReturnPct(it) }
            realizedTrades
                .filter { it.notes.contains("[OVERRIDE]", ignoreCase = true) }
                .mapTo(this) { it.realizedPnlPct }
        }
        BehaviorCoachMetrics(
            patuhReturns = patuh,
            overrideReturns = overrides,
            patuhAvg = if (patuh.isEmpty()) null else patuh.average(),
            overrideAvg = if (overrides.isEmpty()) null else overrides.average()
        )
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Behavior Coach — Disiplin Eksekusi",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Surface(
                    color = ElevatedNavy,
                    shape = CircleShape
                ) {
                    Text(
                        text = "${patuhReturns.size + overrideReturns.size} terukur",
                        style = MonoLabelSmallStyle,
                        color = ElectricCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (patuhReturns.isEmpty() && overrideReturns.isEmpty()) {
                Text(
                    text = "Catat order lewat Kalkulator Lot di Detail Saham agar aplikasi otomatis membandingkan return Patuh Sistem vs Override Manual.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = EmeraldSurface.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Patuh Sistem (${patuhReturns.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            Text(
                                text = patuhAvg?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "—",
                                style = MetricValueStyle,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    patuhAvg == null -> TextMuted
                                    patuhAvg >= 0.0 -> EmeraldBullish
                                    else -> CoralBearish
                                }
                            )
                        }
                    }
                    Surface(
                        color = AmberSurface.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Override Manual (${overrideReturns.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            Text(
                                text = overrideAvg?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "—",
                                style = MetricValueStyle,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    overrideAvg == null -> TextMuted
                                    overrideAvg >= 0.0 -> EmeraldBullish
                                    else -> CoralBearish
                                }
                            )
                        }
                    }
                }

                val insight = when {
                    patuhAvg != null && overrideAvg != null -> {
                        val delta = patuhAvg - overrideAvg
                        if (delta >= 0.0) {
                            String.format(Locale.US, "Mengikuti sistem unggul +%.2f%% dibanding keputusan manualmu.", delta)
                        } else {
                            String.format(Locale.US, "Override manual sementara unggul +%.2f%% — tetap pantau risiko drawdown.", -delta)
                        }
                    }
                    patuhAvg != null -> "100% disiplin mengikuti sinyal sistem — pertahankan konsistensi eksekusi."
                    else -> "Posisi tercatat sebagai Override Manual (di luar sinyal BUY/zona entry). Gunakan alert unlock agar tidak FOMO."
                }
                Text(
                    text = insight,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthlyExecutionSummaryCard(
    realizedTrades: List<RealizedTradeEntity>,
    hideBalance: Boolean
) {
    val summaries = remember(realizedTrades) {
        ExecutionJournalExporter.computeMonthlySummaries(realizedTrades)
    }
    if (summaries.isEmpty()) return

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isExportingCsv by remember { mutableStateOf(false) }
    var selectedMonthIndex by remember(summaries) { mutableIntStateOf(0) }
    val active = summaries[selectedMonthIndex.coerceIn(0, summaries.lastIndex)]
    val netPnlColor = when {
        active.totalNetPnlIdr > 0.0 -> EmeraldBullish
        active.totalNetPnlIdr < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val pfColor = when {
        active.profitFactor >= 1.5 -> EmeraldBullish
        active.profitFactor >= 1.0 -> ElectricCyan
        else -> CoralBearish
    }
    val monthTitle = ExecutionJournalExporter.formatMonthLabelId(active.monthLabel)

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("monthly_execution_summary_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                        text = "Ringkasan Eksekusi Bulanan",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$monthTitle • ${active.tradeCount} transaksi (${active.winCount}W)",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(
                    enabled = !isExportingCsv,
                    onClick = {
                        if (isExportingCsv) return@FilledTonalButton
                        val monthLabel = active.monthLabel
                        val tradesSnapshot = realizedTrades.toList()
                        isExportingCsv = true
                        coroutineScope.launch {
                            try {
                                val safeMonthSlug = monthLabel.replace(Regex("[^A-Za-z0-9_-]"), "_")
                                val fileName = "SahamBot_Execution_Journal_${safeMonthSlug}.csv"
                                val (csvPayload, fileUri) = withContext(Dispatchers.IO) {
                                    val filteredTrades = ExecutionJournalExporter.filterTradesForMonth(
                                        trades = tradesSnapshot,
                                        monthLabel = monthLabel
                                    )
                                    val payload = ExecutionJournalExporter.exportToCsv(filteredTrades)
                                    val uri = runCatching {
                                        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        exportDir.listFiles { file ->
                                            file.isFile && file.extension.equals("csv", ignoreCase = true)
                                        }?.forEach { oldCsv ->
                                            runCatching { oldCsv.delete() }
                                        }
                                        val exportFile = File(exportDir, fileName)
                                        exportFile.writeText(payload, Charsets.UTF_8)
                                        FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            exportFile
                                        )
                                    }.getOrNull()
                                    payload to uri
                                }
                                val launchedStream = if (fileUri != null) {
                                    val streamIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/csv"
                                        putExtra(Intent.EXTRA_SUBJECT, fileName)
                                        putExtra(Intent.EXTRA_STREAM, fileUri)
                                        clipData = ClipData.newUri(context.contentResolver, fileName, fileUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching {
                                        val chooser = Intent.createChooser(streamIntent, "Export CSV Jurnal Eksekusi").apply {
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(chooser)
                                    }.isSuccess
                                } else {
                                    false
                                }
                                if (!launchedStream) {
                                    val fallbackIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, fileName)
                                        putExtra(Intent.EXTRA_TEXT, csvPayload)
                                    }
                                    runCatching {
                                        val chooser = Intent.createChooser(fallbackIntent, "Export CSV Jurnal Eksekusi").apply {
                                            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(chooser)
                                    }
                                }
                            } finally {
                                isExportingCsv = false
                            }
                        }
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = CyanMuted,
                        contentColor = ElectricCyan
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("export_journal_csv_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Export CSV",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (summaries.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    summaries.forEachIndexed { idx, item ->
                        val selected = idx == selectedMonthIndex
                        FilterChip(
                            selected = selected,
                            onClick = { selectedMonthIndex = idx },
                            label = {
                                Text(
                                    text = ExecutionJournalExporter.formatMonthLabelId(item.monthLabel),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanMuted,
                                selectedLabelColor = ElectricCyan,
                                containerColor = SubtleSurface,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PortfolioKpiTile(
                    label = "Win Rate",
                    value = String.format(Locale.US, "%.1f%%", active.winRatePct),
                    valueColor = if (active.winRatePct >= 50.0) EmeraldBullish else WarmAmber,
                    modifier = Modifier.weight(1f)
                )
                PortfolioKpiTile(
                    label = "Profit Factor",
                    value = String.format(Locale.US, "%.2f", active.profitFactor),
                    valueColor = pfColor,
                    modifier = Modifier.weight(1f)
                )
                PortfolioKpiTile(
                    label = "Net P/L",
                    value = if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(active.totalNetPnlIdr),
                    valueColor = netPnlColor,
                    modifier = Modifier.weight(1.25f)
                )
            }

            Surface(
                color = SubtleSurface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val rText = active.avgRMultiple?.let { String.format(Locale.US, "%+.2fR", it) } ?: "—"
                    val slipText = active.avgSlippagePct?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "—"
                    val maeText = active.avgMaePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
                    val mfeText = active.avgMfePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
                    val alphaText = active.avgAlphaVsIhsgPct?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "—"

                    Text(
                        text = "Avg R: $rText",
                        style = MonoLabelSmallStyle,
                        color = TextPrimary
                    )
                    Text(
                        text = "Slippage: $slipText",
                        style = MonoLabelSmallStyle,
                        color = TextSecondary
                    )
                    Text(
                        text = "MAE/MFE: $maeText / $mfeText",
                        style = MonoLabelSmallStyle,
                        color = TextSecondary
                    )
                    Text(
                        text = "Alpha IHSG: $alphaText",
                        style = MonoLabelSmallStyle,
                        color = when {
                            active.avgAlphaVsIhsgPct == null -> TextMuted
                            active.avgAlphaVsIhsgPct >= 0.0 -> EmeraldBullish
                            else -> CoralBearish
                        }
                    )
                }
            }

            if (active.bestTicker != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Terbaik: ${active.bestTicker}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldBullish
                    )
                    if (active.worstTicker != null && active.worstTicker != active.bestTicker) {
                        Text(
                            text = "Terlemah: ${active.worstTicker}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = CoralBearish
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupCalibrationCard(
    report: SetupCalibrationReport,
    modifier: Modifier = Modifier
) {
    val readinessColor = if (report.isEnforcementReady) EmeraldBullish else WarmAmber
    val readinessBg = if (report.isEnforcementReady) EmeraldSurface.copy(alpha = 0.52f) else AmberSurface.copy(alpha = 0.55f)
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_setup_calibration_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kalibrasi Setup & Counterfactual (v23.3)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Surface(
                    color = readinessBg,
                    shape = CircleShape,
                    border = BorderStroke(0.75.dp, readinessColor.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .semantics(mergeDescendants = true) {}
                        .testTag("portfolio_counterfactual_readiness_badge")
                ) {
                    Text(
                        text = if (report.isEnforcementReady) {
                            "Siap ${report.counterfactualObservedN}/${report.minCounterfactualN}"
                        } else {
                            "Shadow ${report.counterfactualObservedN}/${report.minCounterfactualN}"
                        },
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = readinessColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = report.counterfactualStatusLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            report.buckets.forEach { bucket ->
                SetupCalibrationBucketRow(bucket = bucket)
            }
        }
    }
}

@Composable
private fun SetupCalibrationBucketRow(
    bucket: SetupCalibrationBucket,
    modifier: Modifier = Modifier
) {
    val (tierColor, tierBg) = when (bucket.confidenceTier) {
        CalibrationConfidenceTier.CALIBRATED -> EmeraldBullish to EmeraldSurface.copy(alpha = 0.5f)
        CalibrationConfidenceTier.LOW_CONFIDENCE -> WarmAmber to AmberSurface.copy(alpha = 0.5f)
        CalibrationConfidenceTier.INSUFFICIENT_SAMPLE -> TextSecondary to SubtleSurface
    }
    Surface(
        color = ElevatedNavy.copy(alpha = 0.65f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.75.dp, HairlineBorder.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("calibration_bucket_row_${bucket.setupType}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${bucket.setupType} (N=${bucket.sampleCount})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    color = tierBg,
                    shape = CircleShape,
                    border = BorderStroke(0.75.dp, tierColor.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .semantics(mergeDescendants = true) {}
                        .testTag("calibration_tier_badge_${bucket.setupType}")
                ) {
                    Text(
                        text = bucket.confidenceTier.labelId,
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = tierColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = String.format(Locale.US, "Win Rate (Shrunk): %.1f%%", bucket.winRateShrunk * 100.0),
                    style = MonoLabelSmallStyle,
                    color = TextPrimary
                )
                Text(
                    text = String.format(Locale.US, "E[R]: %+.2fR", bucket.expectedRShrunk),
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = if (bucket.expectedRShrunk >= 0.0) EmeraldBullish else CoralBearish
                )
            }
            Text(
                text = bucket.statusLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
    }
}

private data class BehaviorCoachMetrics(
    val patuhReturns: List<Double>,
    val overrideReturns: List<Double>,
    val patuhAvg: Double?,
    val overrideAvg: Double?
)
