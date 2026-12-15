package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AlertStatusLogEntity
import com.example.data.local.ExperienceMode
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.domain.BeiPricing
import com.example.domain.EmpiricalRealismReport
import com.example.domain.ExecutionJournalAnalytics
import com.example.domain.IdxIcSector
import com.example.domain.InstitutionalQuantEngine
import com.example.domain.InstitutionalQuantReport
import com.example.domain.InverseVolAllocation
import com.example.domain.PortfolioRiskAnalytics
import com.example.domain.PortfolioStressTestEngine
import com.example.domain.PortfolioStressTestReport
import com.example.domain.RawBar
import com.example.domain.RelativeTwelveFactorRank
import com.example.domain.SevenLayerProEngine
import com.example.domain.SevenLayerStockReport
import com.example.domain.ThesisStatus
import com.example.domain.TrapWarningType
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PriceHeadlineStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bilah Pengalih Cepat Mode Pemula ↔ Mode Pro yang ditempatkan di bawah TopBar.
 */
@Composable
fun ExperienceModeSwitchStrip(
    mode: ExperienceMode,
    onModeChange: (ExperienceMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SlateSurface,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (mode == ExperienceMode.PEMULA) "Mode Pemula" else "Mode Pro",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ExperienceMode.entries.forEach { m ->
                    val selected = mode == m
                    Surface(
                        color = if (selected) CyanMuted else ElevatedNavy.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, if (selected) ElectricCyan else HairlineBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onModeChange(m) }
                    ) {
                        Text(
                            text = m.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) ElectricCyan else TextMuted,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sub-Tab Screener: Paket Beli Inverse-Volatility + Salin Tiket Stockbit.
 */
@Composable
fun BuyPackageSubTab(
    allocations: List<InverseVolAllocation>,
    capitalIdr: Double,
    onOpenTicker: (String) -> Unit,
    onCopiedTicket: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(ObsidianBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "buy_package_header", contentType = "buy_package_header") {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Paket Beli Inverse-Volatility",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        CompactKpiPill(
                            text = BeiPricing.formatIdr(capitalIdr),
                            fg = ElectricCyan,
                            bg = CyanMuted
                        )
                    }
                    Text(
                        text = "Alokasi multi-saham otomatis berbasis volatilitas terbalik & batas risiko rezim IHSG.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Button(
                        onClick = {
                            val ticket = SevenLayerProEngine.formatBuyPackageStockbitTicket(allocations, capitalIdr)
                            clipboard.setText(AnnotatedString(ticket))
                            onCopiedTicket("Tiket Paket Beli siap Stockbit disalin ke clipboard!")
                        },
                        enabled = allocations.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Salin Tiket Paket Beli (Siap Stockbit)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (allocations.isEmpty()) {
            item(key = "buy_package_empty", contentType = "buy_package_empty") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = null,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "Belum ada kandidat Paket Beli bebas Veto. Muat ulang Screener untuk memindai emiten terbaru.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(allocations, key = { it.ticker }, contentType = { "buy_package_item" }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = null,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.clickable { onOpenTicker(item.ticker) }
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${item.ticker} • ${item.sector.labelId}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            CompactKpiPill(
                                text = "${item.recommendedLots} Lot (${String.format(Locale.US, "%.1f%%", item.targetWeightPct)})",
                                fg = EmeraldBullish,
                                bg = EmeraldSurface
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BentoKpiTile("Entry", BeiPricing.formatPriceIdr(item.entryPrice), TextPrimary, Modifier.weight(1f))
                            BentoKpiTile("SL", BeiPricing.formatPriceIdr(item.stopLoss), CoralBearish, Modifier.weight(1f))
                            BentoKpiTile("TP1", BeiPricing.formatPriceIdr(item.takeProfit1), EmeraldBullish, Modifier.weight(1f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Alokasi ${BeiPricing.formatIdr(item.allocationIdr)}",
                                style = MonoLabelSmallStyle,
                                color = TextSecondary
                            )
                            Text(
                                text = "Vol ~${String.format(Locale.US, "%.0f%%", item.annualizedVolPct)}/thn",
                                style = MonoLabelSmallStyle,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Sub-Tab Screener: Bandingkan 2–3 Emiten Side-by-Side pada seluruh 7 Lapisan.
 */
@Composable
fun CompareStocksSubTab(
    allItems: List<ScreenerItemDto>,
    ranks: Map<String, RelativeTwelveFactorRank>,
    selectedTickers: List<String>,
    onToggleTicker: (String) -> Unit,
    onOpenTicker: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val compared = remember(selectedTickers, allItems) {
        selectedTickers.mapNotNull { t -> allItems.firstOrNull { it.ticker.equals(t, ignoreCase = true) } }
    }
    val selectableItems = remember(allItems, selectedTickers, searchQuery) {
        val q = searchQuery.trim()
        val selectedSet = selectedTickers.map { it.uppercase(Locale.US) }.toSet()
        val filtered = if (q.isEmpty()) {
            allItems
        } else {
            allItems.filter { item ->
                item.ticker.contains(q, ignoreCase = true) ||
                    item.name.orEmpty().contains(q, ignoreCase = true)
            }
        }
        filtered.sortedByDescending { selectedSet.contains(it.ticker.uppercase(Locale.US)) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(ObsidianBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "compare_selector", contentType = "compare_selector") {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = null,
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Bandingkan 2–3 Emiten (7 Lapisan)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        CompactKpiPill(
                            text = "${compared.size}/3 Dipilih",
                            fg = ElectricCyan,
                            bg = CyanMuted
                        )
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                "Cari kode atau nama emiten (${allItems.size} tersedia)...",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Hapus pencarian",
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = HairlineBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (selectableItems.isEmpty()) {
                        Text(
                            text = "Tidak ada emiten yang cocok dengan \"$searchQuery\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    } else {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(selectableItems, key = { it.ticker }) { item ->
                                val picked = selectedTickers.any { it.equals(item.ticker, ignoreCase = true) }
                                FilterChip(
                                    selected = picked,
                                    onClick = { onToggleTicker(item.ticker) },
                                    label = { Text(item.ticker, fontWeight = FontWeight.SemiBold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyanMuted,
                                        selectedLabelColor = ElectricCyan
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        if (compared.size < 2) {
            item(key = "compare_empty", contentType = "compare_empty") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = null,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "Pilih minimal 2 emiten di atas untuk melihat tabel perbandingan side-by-side.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            item(key = "compare_table", contentType = "compare_table") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompareRow("Metrik", compared.map { it.ticker }, isHeader = true)
                        HorizontalDivider(color = HairlineBorder)
                        CompareRow("Harga", compared.map { BeiPricing.formatPriceIdr(it.price) })
                        CompareRow("Verdict", compared.map { it.verdict ?: "-" })
                        CompareRow("PowerScore", compared.map { "${it.powerScore ?: "-"}/100" })
                        CompareRow("Kuintil 12F", compared.map { ranks[it.ticker.uppercase()]?.quintile ?: "-" })
                        CompareRow("Z-Score 12F", compared.map { ranks[it.ticker.uppercase()]?.let { r -> String.format(Locale.US, "%+.2f", r.marketZScore12) } ?: "-" })
                        CompareRow("RS vs IHSG", compared.map { it.rsIhsg20d?.let { r -> String.format(Locale.US, "%+.1f%%", r) } ?: "-" })
                        CompareRow("Net R:R", compared.map { it.netRiskReward?.let { r -> String.format(Locale.US, "%.2fx", r) } ?: "-" })
                        CompareRow("Syariah", compared.map { if (it.isSyariah) "ISSI" else "Non" })
                        CompareRow("Veto", compared.map { if (it.vetoCapped) "ADA" else "Aman" })
                        Spacer(Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            compared.forEach { item ->
                                Button(
                                    onClick = { onOpenTicker(item.ticker) },
                                    colors = ButtonDefaults.buttonColors(containerColor = CyanMuted, contentColor = ElectricCyan),
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Bedah ${item.ticker}", maxLines = 1, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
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
private fun CompareRow(label: String, values: List<String>, isHeader: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Medium,
            color = if (isHeader) ElectricCyan else TextMuted,
            modifier = Modifier.weight(1.1f)
        )
        values.forEach { v ->
            Text(
                text = v,
                style = if (isHeader) MaterialTheme.typography.labelSmall else MonoLabelSmallStyle,
                fontWeight = if (isHeader) FontWeight.Bold else FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * Panel 7 Lapisan Mendalam & Institutional Quant Pro untuk Tab 3 — Analisis.
 * Visual-first fintech layout:
 * - Hero Verdict Card (PowerScore 3-Pin gauge + 3 pin bars + Cek 5 Detik 1-line checkmarks)
 * - 5 interactive expandable accordion cards (collapsed by default in PEMULA, first 2 expanded in PRO)
 */
val LocalPrecomputedQuantReport = compositionLocalOf<InstitutionalQuantReport?> { null }
val LocalPrecomputedRealismReport = compositionLocalOf<EmpiricalRealismReport?> { null }
val LocalOnOpenTicker = staticCompositionLocalOf<(String) -> Unit> { {} }

@Suppress("UNUSED_PARAMETER")
@Composable
fun AnalysisSevenLayerDeepPanel(
    report: SevenLayerStockReport?,
    isLoading: Boolean,
    experienceMode: ExperienceMode,
    capitalIdr: Double,
    onRefreshNews: () -> Unit = {},
    onCopiedTicket: (String) -> Unit = {},
    detail: StockDetailResponse? = null,
    precomputedQuantReport: InstitutionalQuantReport? = null
) {
    val resolvedPrecomputed = precomputedQuantReport ?: LocalPrecomputedQuantReport.current
    val precomputedRealism = LocalPrecomputedRealismReport.current
    val onOpenPeerTicker = LocalOnOpenTicker.current
    val targetCleanTicker = (detail?.ticker ?: report?.ticker)?.trim()?.removeSuffix(".JK")
    val matchingRealismReport = precomputedRealism?.takeIf { r ->
        targetCleanTicker == null || r.ticker.equals(targetCleanTicker, ignoreCase = true)
    }
    val matchingPrecomputed = resolvedPrecomputed?.takeIf { q ->
        targetCleanTicker == null || q.ticker.equals(targetCleanTicker, ignoreCase = true)
    }
    val fallbackQuantReport by produceState<InstitutionalQuantReport?>(
        initialValue = null,
        key1 = matchingPrecomputed,
        key2 = detail?.ticker to detail?.asOf,
        key3 = capitalIdr to report?.ticker
    ) {
        if (matchingPrecomputed != null) {
            value = null
            return@produceState
        }
        val targetTicker = detail?.ticker ?: report?.ticker
        if (targetTicker == null) {
            value = null
            return@produceState
        }
        val detailSnapshot = detail
        value = withContext(Dispatchers.Default) {
            val bars = detailSnapshot?.candles.orEmpty().mapNotNull { c ->
                val close = c.close?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
                val open = c.open?.takeIf { it.isFinite() && it > 0.0 } ?: close
                val high = c.high?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtLeast(maxOf(open, close))
                    ?: maxOf(open, close)
                val low = c.low?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(minOf(open, close))
                    ?: minOf(open, close)
                RawBar(
                    timestamp = c.timestamp,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    volume = (c.volume ?: 0L).coerceAtLeast(0L)
                )
            }
            val sector = IdxIcSector.fromRawSector(detailSnapshot?.sector)
            val isFca = detailSnapshot?.board?.let { b ->
                b.contains("FCA", ignoreCase = true) || b.contains("Pemantauan", ignoreCase = true)
            } ?: false
            InstitutionalQuantEngine.analyze(
                ticker = targetTicker,
                bars = bars,
                fundamental = detailSnapshot?.fundamental,
                sector = sector,
                currentPrice = detailSnapshot?.price,
                capitalIdr = capitalIdr,
                isFca = isFca
            )
        }
    }
    val quantReport = matchingPrecomputed ?: fallbackQuantReport

    val isProMode = experienceMode == ExperienceMode.PRO

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(ObsidianBg),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isLoading) {
            item(key = "analysis_loading", contentType = "analysis_loading") { LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ElectricCyan) }
        }
        if (report == null) {
            item(key = "analysis_empty", contentType = "analysis_empty") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = null,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "Pilih emiten dari tab Screener atau cari kode saham untuk memuat laporan 7 Lapisan & Institutional Quant Pro.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            return@LazyColumn
        }

        // 1. VISUAL HERO VERDICT CARD (PowerScore 3-Pin + 3 Pin Bars + Verdict Pill + 5 Tight 1-Line Cek 5 Detik Rows)
        item(key = "hero_verdict_${report.ticker}", contentType = "hero_verdict") {
            HeroVerdictAndFiveSecondCard(
                report = report,
                quant = quantReport
            )
        }

        // 1b. EMPIRICAL REALISM & CREDIBILITY SECTION (Data Confidence, 5T Analog, IDX-IC Peers, BEI Execution, Pre-Mortem)
        if (matchingRealismReport != null) {
            item(key = "empirical_realism_${report.ticker}_${experienceMode.name}", contentType = "empirical_realism") {
                EmpiricalRealismSection(
                    report = matchingRealismReport,
                    experienceMode = experienceMode,
                    onOpenTicker = onOpenPeerTicker
                )
            }
        }

        // 2. ACCORDION 1: Valuasi 5-Model & Fair Value (Expanded by default in PRO mode #1)
        item(key = "acc_valuation_${report.ticker}_${experienceMode.name}", contentType = "accordion_valuation") {
            val fv = report.fairValue
            val qVal = quantReport?.valuation
            val mosPct = qVal?.marginOfSafetyPct ?: fv.marginOfSafetyPct
            val valBadgeText = when {
                mosPct != null -> String.format(Locale.US, "MoS %+.0f%%", mosPct)
                else -> (qVal?.valuationStatus ?: fv.valuationStatus).replace('_', ' ')
            }
            val (valFg, valBg) = when {
                (mosPct ?: 0.0) >= 15.0 -> EmeraldBullish to EmeraldSurface
                (mosPct ?: 0.0) <= -10.0 -> CoralBearish to CoralSurface
                else -> ElectricCyan to CyanMuted
            }

            AccordionSectionCard(
                title = "Valuasi 5-Model & Fair Value",
                kpiText = valBadgeText,
                kpiFg = valFg,
                kpiBg = valBg,
                initiallyExpanded = isProMode
            ) {
                val fairValDisplay = qVal?.blendedIntrinsicValueIdr ?: fv.fairValueIdr
                val statusLabel = (qVal?.valuationStatus ?: fv.valuationStatus).replace('_', ' ')
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BentoKpiTile(
                        label = "Nilai Wajar",
                        value = fairValDisplay?.let { BeiPricing.formatPriceIdr(it) } ?: "N/A",
                        valueColor = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    BentoKpiTile(
                        label = "MoS",
                        value = mosPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A",
                        valueColor = valFg,
                        modifier = Modifier.weight(1f)
                    )
                    BentoKpiTile(
                        label = "Status",
                        value = statusLabel,
                        valueColor = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (qVal?.targetLowIdr != null && qVal.targetHighIdr != null) {
                    val upsideStr = qVal.upsidePct?.let { String.format(Locale.US, " (%+.1f%%)", it) } ?: ""
                    Surface(
                        color = SubtleSurface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Rentang Target", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = "${BeiPricing.formatPriceIdr(qVal.targetLowIdr)} – ${BeiPricing.formatPriceIdr(qVal.targetHighIdr)}$upsideStr",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldBullish
                            )
                        }
                    }
                }

                if (qVal != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("DCF 3-Stage", qVal.dcf3StageValueIdr?.let { BeiPricing.formatPriceIdr(it) } ?: "N/A", TextPrimary, Modifier.weight(1f))
                        BentoKpiTile("Graham", qVal.grahamNumberIdr?.let { BeiPricing.formatPriceIdr(it) } ?: "N/A", TextPrimary, Modifier.weight(1f))
                        BentoKpiTile("PEG Fair", qVal.pegFairValueIdr?.let { BeiPricing.formatPriceIdr(it) } ?: "N/A", TextPrimary, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("PBV-ROE", qVal.pbvRoeValueIdr?.let { BeiPricing.formatPriceIdr(it) } ?: "N/A", TextPrimary, Modifier.weight(1f))
                        BentoKpiTile("Sector PER", qVal.sectorPerValueIdr?.let { BeiPricing.formatPriceIdr(it) } ?: "N/A", TextPrimary, Modifier.weight(1f))
                        BentoKpiTile(
                            "Median Sektor",
                            "${String.format(Locale.US, "%.1fx", fv.sectorMedianPer)}/${String.format(Locale.US, "%.1fx", fv.sectorMedianPbv)}",
                            TextSecondary,
                            Modifier.weight(1f)
                        )
                    }
                } else {
                    Text(
                        text = "${fv.methodLabel} • Median Sektor PER ${String.format(Locale.US, "%.1fx", fv.sectorMedianPer)} / PBV ${String.format(Locale.US, "%.1fx", fv.sectorMedianPbv)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // 3. ACCORDION 2: Piotroski F-Score & Altman Z'' (Expanded by default in PRO mode #2)
        item(key = "acc_quality_${report.ticker}_${experienceMode.name}", contentType = "accordion_quality") {
            val f = report.forensicAudit
            val q = quantReport?.quality
            val fKpiText = q?.let { "F ${it.piotroskiFScore}/9" } ?: f.healthGrade
            val (fFg, fBg) = when {
                (q?.piotroskiFScore ?: 5) >= 7 -> EmeraldBullish to EmeraldSurface
                (q?.piotroskiFScore ?: 5) <= 3 -> CoralBearish to CoralSurface
                else -> WarmAmber to AmberSurface
            }

            AccordionSectionCard(
                title = "Piotroski F-Score & Altman Z''",
                kpiText = fKpiText,
                kpiFg = fFg,
                kpiBg = fBg,
                initiallyExpanded = isProMode
            ) {
                if (q != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("Piotroski F", "${q.piotroskiFScore}/9", fFg, Modifier.weight(1f))
                        BentoKpiTile(
                            "Altman Z''",
                            q.altmanZScoreProxy?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A",
                            TextPrimary,
                            Modifier.weight(1f)
                        )
                        BentoKpiTile("Grade Laba", q.earningsQualityGrade.code, ElectricCyan, Modifier.weight(1f))
                        BentoKpiTile("Audit Kas", f.healthGrade, TextPrimary, Modifier.weight(1f))
                    }
                    Text(
                        text = "${q.piotroskiLabel} • ${q.altmanZone.labelId} • ${q.earningsQualityGrade.labelId}" +
                            (q.accrualsSpreadPct?.let { String.format(Locale.US, " (Akrual %+.1f%%)", it) } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("Audit Kas", f.healthGrade, fFg, Modifier.weight(1f))
                    }
                }

                Text(f.ocfToNetIncomeNote, style = MaterialTheme.typography.labelSmall, color = TextMuted)

                if (f.redFlags.isNotEmpty() || f.greenFlags.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        f.redFlags.forEach { flag ->
                            Text("⚠ $flag", style = MaterialTheme.typography.labelSmall, color = CoralBearish)
                        }
                        f.greenFlags.forEach { flag ->
                            Text("✓ $flag", style = MaterialTheme.typography.labelSmall, color = EmeraldBullish)
                        }
                    }
                }
            }
        }

        // 4. ACCORDION 3: Smart Money Concepts & Wyckoff (Collapsed by default)
        if (quantReport != null) {
            item(key = "acc_smc_${report.ticker}_${experienceMode.name}", contentType = "accordion_smc") {
                val smc = quantReport.smcStructure
                val biasLabel = smc.structureBias.labelId
                val (smcFg, smcBg) = when {
                    biasLabel.contains("Bull", ignoreCase = true) -> EmeraldBullish to EmeraldSurface
                    biasLabel.contains("Bear", ignoreCase = true) -> CoralBearish to CoralSurface
                    else -> ElectricCyan to CyanMuted
                }

                AccordionSectionCard(
                    title = "Smart Money Concepts & Wyckoff",
                    kpiText = biasLabel,
                    kpiFg = smcFg,
                    kpiBg = smcBg,
                    initiallyExpanded = false
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("Bias SMC", smc.structureBias.labelId, smcFg, Modifier.weight(1f))
                        BentoKpiTile("Wyckoff (${smc.wyckoffConfidencePct}%)", smc.wyckoffPhase.labelId, VioletPoc, Modifier.weight(1f))
                    }
                    Surface(
                        color = SubtleSurface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = smc.latestStructureEvent?.let {
                                "Struktur: ${it.type.labelId} @ ${BeiPricing.formatPriceIdr(it.brokenLevel)}"
                            } ?: "Struktur: Belum ada BOS / CHoCH terbaru",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    val bullObText = smc.latestBullishOrderBlock?.let {
                        "${BeiPricing.formatPriceIdr(it.lowPrice)}–${BeiPricing.formatPriceIdr(it.highPrice)}"
                    } ?: "N/A"
                    val bearObText = smc.latestBearishOrderBlock?.let {
                        "${BeiPricing.formatPriceIdr(it.lowPrice)}–${BeiPricing.formatPriceIdr(it.highPrice)}"
                    } ?: "N/A"
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("FVG Aktif", "${smc.activeBullishFvgs.size}B / ${smc.activeBearishFvgs.size}S", ElectricCyan, Modifier.weight(1f))
                        BentoKpiTile("OB Bull", bullObText, EmeraldBullish, Modifier.weight(1f))
                        BentoKpiTile("OB Bear", bearObText, CoralBearish, Modifier.weight(1f))
                    }
                }
            }
        }

        // 5. ACCORDION 4: 6 Pilar & 3 Skenario (Collapsed by default)
        item(key = "acc_pillars_${report.ticker}_${experienceMode.name}", contentType = "accordion_pillars") {
            val strongCount = report.sixPillarMatrix.count { it.score >= 65 }
            val (pFg, pBg) = when {
                strongCount >= 4 -> EmeraldBullish to EmeraldSurface
                strongCount >= 2 -> WarmAmber to AmberSurface
                else -> CoralBearish to CoralSurface
            }

            AccordionSectionCard(
                title = "6 Pilar & 3 Skenario",
                kpiText = "$strongCount/${report.sixPillarMatrix.size} Kuat",
                kpiFg = pFg,
                kpiBg = pBg,
                initiallyExpanded = false
            ) {
                if (report.vcpAndPivot.trapWarning != TrapWarningType.NONE) {
                    Surface(color = CoralSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = CoralBearish, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${report.vcpAndPivot.trapWarning.labelId}: ${report.vcpAndPivot.trapWarning.detailId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = CoralBearish
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    report.sixPillarMatrix.forEach { p ->
                        val barColor = when {
                            p.score >= 65 -> EmeraldBullish
                            p.score >= 45 -> WarmAmber
                            else -> CoralBearish
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = p.pillarName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${p.score}/100 • ${p.status}",
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = barColor
                                )
                            }
                            RoundedProgressBar(progress = p.score / 100f, color = barColor)
                            Text(
                                text = p.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "3 Skenario Harga",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    if (report.scenariosCalibrated) {
                        Surface(
                            color = EmeraldSurface.copy(alpha = 0.55f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Kalibrasi 20H",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldBullish,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.scenarios.forEach { sc ->
                        val scColor = when (sc.name.uppercase()) {
                            "BULL" -> EmeraldBullish
                            "BEAR" -> CoralBearish
                            else -> ElectricCyan
                        }
                        Surface(
                            color = SubtleSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, scColor.copy(alpha = 0.3f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "${sc.name} (${sc.probabilityPct}%)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = scColor,
                                    maxLines = 1
                                )
                                Text(
                                    text = BeiPricing.formatPriceIdr(sc.targetPrice),
                                    style = MetricValueStyle,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = String.format(Locale.US, "%+.1f%%", sc.expectedReturnPct),
                                    style = MonoLabelSmallStyle,
                                    color = scColor
                                )
                            }
                        }
                    }
                }

                if (isProMode && report.killCriteria.isNotEmpty()) {
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
                    Text("Kill Criteria (Batas Gugur Tesis)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = CoralBearish)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        report.killCriteria.forEach { kc ->
                            Text("• $kc", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }
            }
        }

        // 6. ACCORDION 5: Half-Kelly & Volatility Cone (Collapsed by default)
        if (quantReport != null) {
            item(key = "acc_kelly_${report.ticker}_${experienceMode.name}", contentType = "accordion_kelly") {
                val kelly = quantReport.risk.kellySizing
                val ratios = quantReport.risk.ratios
                val cone = quantReport.risk.volatilityCone

                AccordionSectionCard(
                    title = "Half-Kelly & Volatility Cone",
                    kpiText = "${kelly.recommendedLots} Lot",
                    kpiFg = ElectricCyan,
                    kpiBg = CyanMuted,
                    initiallyExpanded = false
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("Half-Kelly", String.format(Locale.US, "%.1f%%", kelly.halfKellyPct), ElectricCyan, Modifier.weight(1f))
                        BentoKpiTile("Cap Alokasi", String.format(Locale.US, "%.1f%%", kelly.cappedAllocationPct), TextPrimary, Modifier.weight(1f))
                        BentoKpiTile("Saran Lot", "${kelly.recommendedLots} Lot", EmeraldBullish, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("Sharpe", String.format(Locale.US, "%.2f", ratios.sharpeRatio), TextPrimary, Modifier.weight(1f))
                        BentoKpiTile("Sortino", String.format(Locale.US, "%.2f", ratios.sortinoRatio), TextPrimary, Modifier.weight(1f))
                        BentoKpiTile("Calmar", String.format(Locale.US, "%.2f", ratios.calmarRatio), TextPrimary, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile(
                            "YZ Vol 5H",
                            cone.cone5d.currentYangZhangPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A",
                            TextSecondary,
                            Modifier.weight(1f)
                        )
                        BentoKpiTile(
                            "YZ Vol 20H",
                            cone.cone20d.currentYangZhangPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A",
                            TextSecondary,
                            Modifier.weight(1f)
                        )
                        BentoKpiTile("Rezim Vol", cone.volatilityRegime.labelId, VioletPoc, Modifier.weight(1f))
                    }
                    Text(cone.coneNote, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }

    }
}

@Composable
private fun HeroVerdictAndFiveSecondCard(
    report: SevenLayerStockReport,
    quant: InstitutionalQuantReport?
) {
    val ps = report.powerScore3Pin
    val five = report.fiveSecondCheck
    val (verdictFg, verdictBg) = when (five.verdictBadge) {
        "SIAP LANJUT" -> EmeraldBullish to EmeraldSurface
        "TAHAN DULU" -> WarmAmber to AmberSurface
        else -> CoralBearish to CoralSurface
    }
    val scoreColor = when {
        ps.totalScore >= 70 -> EmeraldBullish
        ps.totalScore >= 50 -> ElectricCyan
        ps.totalScore >= 35 -> WarmAmber
        else -> CoralBearish
    }
    val passedCount = five.items.count { it.passed }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, verdictFg.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Hero Row: Circular PowerScore Gauge + Rating/Quintile + Verdict Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PowerScoreRingGauge(
                    score = ps.totalScore,
                    accentColor = scoreColor
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "PowerScore 3-Pin",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        CompactKpiPill(
                            text = five.verdictBadge,
                            fg = verdictFg,
                            bg = verdictBg
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompactKpiPill(
                            text = ps.rating,
                            fg = scoreColor,
                            bg = ElevatedNavy
                        )
                        report.relativeRank?.let { r ->
                            CompactKpiPill(
                                text = "${r.quintile} • P${r.marketPercentile}",
                                fg = VioletPoc,
                                bg = ElevatedNavy
                            )
                        }
                        if (quant != null) {
                            CompactKpiPill(
                                text = "IQ ${quant.institutionalScore}",
                                fg = ElectricCyan,
                                bg = CyanMuted
                            )
                        }
                    }
                    Text(
                        text = five.plainAdvice,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 3 Compact Pin Bars (Teknikal 50% | Fundamental 30% | Berita 20%)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactPinBarTile(
                    label = "Teknikal 50%",
                    score = ps.technicalPin,
                    modifier = Modifier.weight(1f)
                )
                CompactPinBarTile(
                    label = if (ps.forensicPenaltyApplied > 0) "Fund (-${ps.forensicPenaltyApplied})" else "Fund 30%",
                    score = ps.fundamentalPin,
                    modifier = Modifier.weight(1f)
                )
                CompactPinBarTile(
                    label = "Berita 20%",
                    score = ps.newsPin,
                    modifier = Modifier.weight(1f)
                )
            }

            if (ps.hardVetoes.isNotEmpty()) {
                Surface(
                    color = CoralSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        ps.hardVetoes.forEach { v ->
                            Text(
                                text = "⚠ $v",
                                style = MaterialTheme.typography.labelSmall,
                                color = CoralBearish,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))

            // Cek 5 Detik: 5 tight 1-line checkmark rows
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cek 5 Detik Anti-FOMO",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "$passedCount/${five.items.size} Lolos",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = verdictFg
                    )
                }
                five.items.take(5).forEach { chk ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (chk.passed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (chk.passed) EmeraldBullish else CoralBearish,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = chk.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (chk.passed) "OK" else "Cek",
                            style = MonoLabelSmallStyle,
                            color = if (chk.passed) EmeraldBullish else CoralBearish
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PowerScoreRingGauge(
    score: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped = score.coerceIn(0, 100)
    val trackColor = ElevatedNavy
    Box(
        modifier = modifier.size(72.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            val strokeWidth = 7.dp.toPx()
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = 360f * (clamped / 100f),
                useCenter = false,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$clamped",
                style = PriceHeadlineStyle,
                color = accentColor
            )
            Text(
                text = "/100",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun CompactPinBarTile(
    label: String,
    score: Int,
    modifier: Modifier = Modifier
) {
    val clamped = score.coerceIn(0, 100)
    val barColor = when {
        clamped >= 70 -> EmeraldBullish
        clamped >= 45 -> ElectricCyan
        clamped >= 30 -> WarmAmber
        else -> CoralBearish
    }
    Surface(
        color = SubtleSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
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
                Text(
                    text = "$clamped",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = barColor
                )
            }
            RoundedProgressBar(progress = clamped / 100f, color = barColor, heightDp = 6)
        }
    }
}

@Composable
private fun AccordionSectionCard(
    title: String,
    kpiText: String,
    kpiFg: Color,
    kpiBg: Color,
    initiallyExpanded: Boolean,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) ElectricCyan.copy(alpha = 0.35f) else HairlineBorder.copy(alpha = 0.6f)
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactKpiPill(text = kpiText, fg = kpiFg, bg = kpiBg)
                    trailingAction?.invoke()
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Tutup bagian" else "Buka bagian",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))
                    content()
                }
            }
        }
    }
}

private val EmptyExecutionJournalAnalytics = ExecutionJournalAnalytics(
    totalClosedTrades = 0,
    winRatePct = 0.0,
    profitFactor = 0.0,
    avgSlippagePct = 0.0,
    avgMaePct = 0.0,
    avgMfePct = 0.0,
    avgRMultiple = 0.0,
    avgAlphaVsIhsgPct = 0.0,
    totalRealizedPnlIdr = 0.0
)

/**
 * Panel Risiko Portofolio (VaR95/ES95, Beta, Korelasi, Inverse-Vol), Pelacak Tesis, Jurnal MAE/MFE & Alert 9 Jenis.
 */
@Composable
fun PortfolioRiskAndJournalSubTab(
    positions: List<PortfolioPositionEntity>,
    screenerItems: List<ScreenerItemDto>,
    realizedTrades: List<RealizedTradeEntity>,
    riskAnalytics: PortfolioRiskAnalytics?,
    alertStatusLogs: List<AlertStatusLogEntity>,
    isLoadingRisk: Boolean,
    onRefreshRisk: () -> Unit,
    onOpenTicker: (String) -> Unit,
    onCopiedCsv: (String) -> Unit = {},
    hideBalance: Boolean = false
) {
    val clipboard = LocalClipboardManager.current
    val activePositions = remember(positions) {
        positions.filter { it.status == "MATCHED" && it.lots > 0 }
    }
    val journal by produceState(
        initialValue = EmptyExecutionJournalAnalytics,
        key1 = realizedTrades
    ) {
        value = if (realizedTrades.isEmpty()) {
            EmptyExecutionJournalAnalytics
        } else {
            withContext(Dispatchers.Default) {
                SevenLayerProEngine.computeJournalAnalytics(realizedTrades)
            }
        }
    }
    val thesisEvaluations = remember(activePositions, screenerItems) {
        val screenerByTicker = screenerItems.associateBy { it.ticker.uppercase(Locale.US) }
        activePositions.map { pos ->
            val latest = screenerByTicker[pos.ticker.uppercase(Locale.US)]
            pos to SevenLayerProEngine.evaluatePositionThesis(pos, latest)
        }
    }
    val stressTestReport by produceState<PortfolioStressTestReport?>(
        initialValue = null,
        key1 = activePositions,
        key2 = riskAnalytics
    ) {
        value = withContext(Dispatchers.Default) {
            PortfolioStressTestEngine.runStressTests(
                positions = activePositions,
                riskAnalytics = riskAnalytics
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(ObsidianBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Pelacak Tesis Otomatis (Expandable Position Rows)
        item(key = "portfolio_thesis_tracker", contentType = "portfolio_thesis_tracker") {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = null,
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Pelacak Tesis Otomatis",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        CompactKpiPill(
                            text = "${activePositions.size} Aktif",
                            fg = ElectricCyan,
                            bg = CyanMuted
                        )
                    }

                    if (activePositions.isEmpty()) {
                        Text(
                            text = "Belum ada posisi MATCHED aktif untuk dilacak tesisnya.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            thesisEvaluations.forEach { (pos, eval) ->
                                val (tCol, tBg) = when (eval.status) {
                                    ThesisStatus.MENGUAT -> EmeraldBullish to EmeraldSurface
                                    ThesisStatus.TETAP -> ElectricCyan to CyanMuted
                                    ThesisStatus.MELEMAH -> WarmAmber to AmberSurface
                                    ThesisStatus.GUGUR -> CoralBearish to CoralSurface
                                }
                                var rowExpanded by remember(pos.ticker) { mutableStateOf(false) }

                                Surface(
                                    color = SubtleSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, if (rowExpanded) tCol.copy(alpha = 0.4f) else HairlineBorder.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { rowExpanded = !rowExpanded }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    text = pos.ticker,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = TextPrimary
                                                )
                                                Text(
                                                    text = String.format(Locale.US, "%+.1f%%", eval.unrealizedPnlPct),
                                                    style = MonoLabelSmallStyle,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (eval.unrealizedPnlPct >= 0.0) EmeraldBullish else CoralBearish
                                                )
                                            }
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                CompactKpiPill(text = eval.status.labelId, fg = tCol, bg = tBg)
                                                Icon(
                                                    imageVector = if (rowExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                                    contentDescription = null,
                                                    tint = TextMuted,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        AnimatedVisibility(
                                            visible = rowExpanded,
                                            enter = expandVertically() + fadeIn(),
                                            exit = shrinkVertically() + fadeOut()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                                                Text(eval.reason, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                                Text("Aksi: ${eval.actionHint}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = tCol)
                                                Button(
                                                    onClick = { onOpenTicker(pos.ticker) },
                                                    colors = ButtonDefaults.buttonColors(containerColor = CyanMuted, contentColor = ElectricCyan),
                                                    shape = RoundedCornerShape(999.dp),
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                                    modifier = Modifier.height(34.dp)
                                                ) {
                                                    Text("Bedah ${pos.ticker}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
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
        }

        // 2. Risiko Portofolio Bento KPIs (VaR95 / ES95 / Beta / Vol / Drawdown)
        item(key = "portfolio_risk_bento", contentType = "portfolio_risk_bento") {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Risiko Portofolio (VaR95 / ES95)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onRefreshRisk, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Hitung Risiko", tint = ElectricCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (isLoadingRisk) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ElectricCyan)
                    }
                    val r = riskAnalytics
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile(
                            "VaR 95% (1H)",
                            r?.let { String.format(Locale.US, "%.2f%%", it.historicalVar95Pct) } ?: "-",
                            WarmAmber,
                            Modifier.weight(1f)
                        )
                        BentoKpiTile(
                            "ES 95% (CVaR)",
                            r?.let { String.format(Locale.US, "%.2f%%", it.expectedShortfall95Pct) } ?: "-",
                            CoralBearish,
                            Modifier.weight(1f)
                        )
                        BentoKpiTile(
                            "Beta IHSG",
                            r?.let { String.format(Locale.US, "%.2fx", it.betaVsIhsg) } ?: "-",
                            ElectricCyan,
                            Modifier.weight(1f)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile(
                            "Vol Tahunan",
                            r?.let { String.format(Locale.US, "%.1f%%", it.annualizedVolPct) } ?: "-",
                            VioletPoc,
                            Modifier.weight(1f)
                        )
                        BentoKpiTile(
                            "Drawdown",
                            r?.let { String.format(Locale.US, "%.1f%%", it.runningDrawdownPct) } ?: "-",
                            CoralBearish,
                            Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 2b. Grafik Portofolio Institusional (Expandable Card)
        riskAnalytics?.let { r ->
            item(key = "portfolio_pro_charts", contentType = "portfolio_pro_charts") {
                AccordionSectionCard(
                    title = "Grafik Portofolio Institusional",
                    kpiText = "3 Grafik",
                    kpiFg = ElectricCyan,
                    kpiBg = CyanMuted,
                    initiallyExpanded = true
                ) {
                    PortfolioProChartsSection(riskAnalytics = r, hideBalance = hideBalance)
                }
            }
        }

        // 2c. Portfolio Stress Test BEI (5 Skenario Guncangan)
        item(key = "portfolio_stress_test", contentType = "portfolio_stress_test") {
            PortfolioStressTestCard(report = stressTestReport, hideBalance = hideBalance)
        }

        // 3. Jurnal Eksekusi (MAE / MFE / Slippage) + Expandable Trade Detail Rows + Ekspor CSV
        item(key = "portfolio_execution_journal", contentType = "portfolio_execution_journal") {
            val pnlColor = if (journal.totalRealizedPnlIdr >= 0.0) EmeraldBullish else CoralBearish
            val winColor = if (journal.winRatePct >= 50.0) EmeraldBullish else WarmAmber

            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = null,
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Jurnal Eksekusi (MAE / MFE)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        CompactKpiPill(
                            text = "${journal.totalClosedTrades} Transaksi",
                            fg = ElectricCyan,
                            bg = CyanMuted
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("Win Rate", String.format(Locale.US, "%.1f%%", journal.winRatePct), winColor, Modifier.weight(1f))
                        BentoKpiTile("Profit Factor", String.format(Locale.US, "%.2f", journal.profitFactor), ElectricCyan, Modifier.weight(1f))
                        BentoKpiTile("Avg R-Mult", String.format(Locale.US, "%+.2fR", journal.avgRMultiple), TextPrimary, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoKpiTile("Slippage", String.format(Locale.US, "%+.2f%%", journal.avgSlippagePct), TextSecondary, Modifier.weight(1f))
                        BentoKpiTile("Avg MAE", String.format(Locale.US, "%.1f%%", journal.avgMaePct), CoralBearish, Modifier.weight(1f))
                        BentoKpiTile("Avg MFE", String.format(Locale.US, "+%.1f%%", journal.avgMfePct), EmeraldBullish, Modifier.weight(1f))
                    }

                    Surface(
                        color = SubtleSurface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Net Realized P&L", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            val netRealizedText = if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(journal.totalRealizedPnlIdr)
                            Text(
                                text = "$netRealizedText • Alpha ${String.format(Locale.US, "%+.2f%%", journal.avgAlphaVsIhsgPct)}",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.Bold,
                                color = pnlColor
                            )
                        }
                    }

                    if (realizedTrades.isNotEmpty()) {
                        var showHistory by remember { mutableStateOf(false) }
                        Surface(
                            color = SubtleSurface,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showHistory = !showHistory }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Detail Transaksi Tertutup (${realizedTrades.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary
                                    )
                                    Icon(
                                        imageVector = if (showHistory) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                AnimatedVisibility(
                                    visible = showHistory,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                                        realizedTrades.take(8).forEach { tr ->
                                            val trColor = if (tr.realizedPnlIdr >= 0.0) EmeraldBullish else CoralBearish
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "${tr.ticker} • ${tr.lots} Lot (${tr.sellDateWib})",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = TextPrimary
                                                    )
                                                    Text(
                                                        text = "${BeiPricing.formatPriceIdr(tr.entryPrice)} → ${BeiPricing.formatPriceIdr(tr.exitPrice)}" +
                                                            (tr.rMultiple?.let { String.format(Locale.US, " • %+.1fR", it) } ?: ""),
                                                        style = MonoLabelSmallStyle,
                                                        color = TextMuted
                                                    )
                                                }
                                                Text(
                                                    text = String.format(Locale.US, "%+.1f%%", tr.realizedPnlPct),
                                                    style = MonoLabelSmallStyle,
                                                    fontWeight = FontWeight.Bold,
                                                    color = trColor
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val csv = exportJournalToCsv(realizedTrades)
                            clipboard.setText(AnnotatedString(csv))
                            onCopiedCsv("Ekspor Jurnal CSV (${realizedTrades.size} transaksi) disalin ke clipboard!")
                        },
                        enabled = realizedTrades.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanMuted, contentColor = ElectricCyan),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Salin Ekspor Jurnal CSV", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 4. Log Perubahan Status 9 Jenis Alert (Collapsible Accordion)
        item(key = "portfolio_alert_logs", contentType = "portfolio_alert_logs") {
            AccordionSectionCard(
                title = "Riwayat Alert 9 Jenis",
                kpiText = if (alertStatusLogs.isEmpty()) "Aktif" else "${alertStatusLogs.size} Log",
                kpiFg = if (alertStatusLogs.isEmpty()) EmeraldBullish else ElectricCyan,
                kpiBg = if (alertStatusLogs.isEmpty()) EmeraldSurface else CyanMuted,
                initiallyExpanded = false
            ) {
                if (alertStatusLogs.isEmpty()) {
                    Text(
                        text = "Memantau aktif: Target Harga, SL/TP Breach, Perubahan Verdict, VCP Breakout, RSI Divergence, MA Cross, Rezim IHSG, Aksi Korporasi, dan Dividen H-3/H-1.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        alertStatusLogs.take(10).forEach { log ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SubtleSurface)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CompactKpiPill(text = log.ticker, fg = ElectricCyan, bg = CyanMuted)
                                Text(
                                    text = "[${log.alertType}] ${log.lastMessage}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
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
private fun BentoKpiTile(
    label: String,
    value: String,
    valueColor: Color = TextPrimary,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SubtleSurface,
        shape = RoundedCornerShape(12.dp),
        border = null,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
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
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactKpiPill(
    text: String,
    fg: Color,
    bg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = bg,
        shape = CircleShape,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun RoundedProgressBar(
    progress: Float,
    color: Color,
    heightDp: Int = 7,
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(ElevatedNavy)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(color)
        )
    }
}
