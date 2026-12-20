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

internal val PORTFOLIO_TICKER_REGEX = Regex("[^A-Z0-9]")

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

internal data class PortfolioSubTabItem(
    val tab: PortfolioSubTab,
    val label: String,
    val badgeCount: Int,
    val testTag: String
)

@Composable
internal fun PortfolioSegmentedBar(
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
internal fun WatchlistTabContent(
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
internal fun PortfolioTabContent(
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
                val wins = summary.realizedTrades.count { it.realizedPnlIdr > 0.0 }
                val wrPct = if (summary.realizedTrades.isNotEmpty()) {
                    (wins * 100.0 / summary.realizedTrades.size).toInt()
                } else 0
                CollapsibleSectionCard(
                    title = "Eksekusi Bulanan",
                    subtitle = null,
                    icon = Icons.Rounded.Insights,
                    badgeText = "WR $wrPct% · ${summary.realizedTrades.size}T",
                    badgeColor = if (wrPct >= 50) EmeraldBullish else WarmAmber,
                    iconTint = ElectricCyan,
                    initiallyExpanded = false,
                    saveKey = "portfolio_monthly_summary_card",
                    headerTestTag = "portfolio_monthly_summary_collapsible_header"
                ) {
                    MonthlyExecutionSummaryCard(
                        realizedTrades = summary.realizedTrades,
                        hideBalance = hideBalance
                    )
                }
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

