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


internal val PORTFOLIO_WIB_TIME_ZONE: java.util.TimeZone =
    java.util.TimeZone.getTimeZone("Asia/Jakarta")

internal val PORTFOLIO_ISO_DATE_WIB_FORMAT = object : ThreadLocal<java.text.SimpleDateFormat>() {
    override fun initialValue(): java.text.SimpleDateFormat =
        java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = PORTFOLIO_WIB_TIME_ZONE
            isLenient = false
        }
}

internal fun countBeiWeekdaysSince(orderDateWib: String, fallbackCreatedAt: Long): Int {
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
internal fun BehaviorCoachCard(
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
internal fun MonthlyExecutionSummaryCard(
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
internal fun SetupCalibrationCard(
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
internal fun SetupCalibrationBucketRow(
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

internal data class BehaviorCoachMetrics(
    val patuhReturns: List<Double>,
    val overrideReturns: List<Double>,
    val patuhAvg: Double?,
    val overrideAvg: Double?
)
