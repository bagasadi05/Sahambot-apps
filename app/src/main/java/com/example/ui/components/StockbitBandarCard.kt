package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.StockbitBandarDto
import com.example.data.remote.StockbitBrokerRowDto
import com.example.data.remote.StockbitEnrichmentDto
import com.example.data.remote.StockbitKeystatsDto
import com.example.data.remote.StockbitOrderbookDto
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StockbitBandarCard(
    enrichment: StockbitEnrichmentDto?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    fallbackLastPrice: Double? = null
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null,
        modifier = modifier
            .fillMaxWidth()
            .testTag("stockbit_bandar_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row with refresh action
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = CyanMuted,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountBalance,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier
                                .padding(7.dp)
                                .size(18.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Stockbit Bandarmology & Orderbook",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sessionLabel = enrichment?.bandar?.sessionDate?.takeIf { it.isNotBlank() }
                        Text(
                            text = if (sessionLabel != null) "Sesi $sessionLabel • On-demand" else "Broker Summary, Orderbook & Keystats",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("stockbit_refresh_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = ElectricCyan,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Segarkan data Stockbit",
                            tint = ElectricCyan
                        )
                    }
                }
            }

            if (isLoading && enrichment != null) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ElectricCyan,
                    trackColor = SubtleSurface
                )
            }

            // Loading empty state
            if (isLoading && enrichment == null) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ElectricCyan,
                    trackColor = SubtleSurface
                )
                Text(
                    text = "Memuat Bandarmology, Orderbook & Keystats dari Stockbit...",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                return@Column
            }

            // Unavailable / circuit breaker / unconfigured state
            if (enrichment == null || !enrichment.available) {
                StockbitUnavailableBanner(
                    enrichment = enrichment,
                    onOpenSettings = onOpenSettings
                )
                return@Column
            }

            // 1. Overlay warning banner (e.g. Distribusi Bandar Terdeteksi)
            val warning = enrichment.overlayWarning?.takeIf { it.isNotBlank() }
            if (warning != null) {
                Surface(
                    color = CoralSurface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stockbit_overlay_warning")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = CoralBearish,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = CoralBearish
                        )
                    }
                }
            }

            val resolvedNetForeign = enrichment.bandar?.netForeignValue ?: enrichment.orderbook?.netForeign

            // 2. Bandar Detector Section
            enrichment.bandar?.let { bandar ->
                BandarDetectorSection(
                    bandar = bandar,
                    resolvedNetForeign = resolvedNetForeign
                )
            }

            // 3. Orderbook Section
            enrichment.orderbook?.let { orderbook ->
                if (enrichment.bandar != null) {
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))
                }
                OrderbookSection(
                    orderbook = orderbook,
                    fallbackLastPrice = fallbackLastPrice,
                    showNetForeign = enrichment.bandar == null
                )
            }

            // 4. Keystats Section
            enrichment.keystats?.let { keystats ->
                val hasAnyStat = keystats.peRatio != null ||
                    keystats.pbv != null ||
                    keystats.roe != null ||
                    keystats.der != null ||
                    keystats.dividendYield != null
                if (hasAnyStat) {
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))
                    KeystatsSection(keystats = keystats)
                }
            }
        }
    }
}

private fun stockbitStatusLabelId(circuit: String): String = when (circuit.uppercase(Locale.US)) {
    "TOKEN_EXPIRED" -> "Token Kadaluwarsa"
    "PAYMENT_REQUIRED" -> "Butuh Akun Pro / RDN (402)"
    "CLOUDFLARE_CHALLENGE" -> "Terbatas Cloudflare"
    "RATE_LIMITED" -> "Batas Permintaan"
    "SERVER_REQUIRED" -> "Butuh Server Pribadi"
    "NOT_CONFIGURED", "UNCONFIGURED" -> "Belum Terhubung"
    "OPEN" -> "Sementara Terjeda"
    "CLOSED", "" -> "Stockbit Tidak Aktif"
    else -> "Tidak Tersedia"
}

private fun formatStockbitReasonText(
    circuit: String,
    rawReason: String?,
    statusMessage: String?
): String {
    val reason = rawReason?.trim().orEmpty()
    val msg = statusMessage?.trim().orEmpty()
    val isPaymentRequired = circuit == "PAYMENT_REQUIRED" ||
        reason.equals("HTTP_402", ignoreCase = true) ||
        reason.startsWith("PAYMENT_REQUIRED", ignoreCase = true)
    if (isPaymentRequired) {
        val detail = msg.ifBlank {
            reason
                .removePrefix("PAYMENT_REQUIRED:")
                .removePrefix("PAYMENT_REQUIRED")
                .removePrefix("HTTP_402")
                .trim()
        }
        return if (detail.isNotBlank() && !detail.equals("HTTP_402", ignoreCase = true)) {
            if (detail.contains("402", ignoreCase = true)) {
                "Token Stockbit valid, akses ditolak — $detail"
            } else {
                "Token Stockbit valid, akses butuh paket Pro/RDN (HTTP 402): $detail"
            }
        } else {
            "Token Stockbit valid, namun butuh akun Stockbit Pro / RDN aktif (HTTP 402)."
        }
    }
    return reason.ifBlank { msg }.ifBlank {
        "Hubungkan Server Pribadi & token Stockbit di Pengaturan untuk Broker Summary, Orderbook, dan Keystats."
    }
}

@Composable
private fun StockbitUnavailableBanner(
    enrichment: StockbitEnrichmentDto?,
    onOpenSettings: () -> Unit = {}
) {
    val rawReason = enrichment?.reason?.trim().orEmpty()
    val rawCircuit = enrichment?.status?.circuitState?.uppercase(Locale.US).orEmpty()
    val circuit = if (rawCircuit.isBlank() || rawCircuit == "CLOSED") {
        if (rawReason.equals("HTTP_402", ignoreCase = true) ||
            rawReason.startsWith("PAYMENT_REQUIRED", ignoreCase = true)
        ) {
            "PAYMENT_REQUIRED"
        } else {
            rawCircuit
        }
    } else {
        rawCircuit
    }
    val statusLabel = stockbitStatusLabelId(circuit)
    val isAlert = circuit == "TOKEN_EXPIRED" ||
        circuit == "PAYMENT_REQUIRED" ||
        circuit == "CLOUDFLARE_CHALLENGE" ||
        circuit == "RATE_LIMITED" ||
        circuit == "SERVER_REQUIRED"
    val bgColor = when (circuit) {
        "TOKEN_EXPIRED" -> CoralSurface.copy(alpha = 0.65f)
        "PAYMENT_REQUIRED", "CLOUDFLARE_CHALLENGE", "RATE_LIMITED", "SERVER_REQUIRED" -> AmberSurface.copy(alpha = 0.7f)
        else -> SubtleSurface
    }
    val borderColor = when (circuit) {
        "TOKEN_EXPIRED" -> CoralBearish.copy(alpha = 0.5f)
        "PAYMENT_REQUIRED", "CLOUDFLARE_CHALLENGE", "RATE_LIMITED", "SERVER_REQUIRED" -> WarmAmber.copy(alpha = 0.5f)
        else -> HairlineBorder.copy(alpha = 0.65f)
    }
    val accentColor = when (circuit) {
        "TOKEN_EXPIRED" -> CoralBearish
        "PAYMENT_REQUIRED", "CLOUDFLARE_CHALLENGE", "RATE_LIMITED", "SERVER_REQUIRED" -> WarmAmber
        else -> TextSecondary
    }

    val reasonText = formatStockbitReasonText(
        circuit = circuit,
        rawReason = enrichment?.reason,
        statusMessage = enrichment?.status?.message
    )

    Surface(
        color = bgColor,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stockbit_unavailable_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isAlert) Icons.Rounded.WarningAmber else Icons.Rounded.Info,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Surface(
                    color = accentColor.copy(alpha = 0.16f),
                    shape = CircleShape
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                val retrySec = enrichment?.status?.retryAfterSeconds
                if (retrySec != null && retrySec > 0L) {
                    val mins = (retrySec + 59L) / 60L
                    Text(
                        text = "Coba lagi ~${mins}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
            Text(
                text = reasonText,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            FilledTonalButton(
                onClick = onOpenSettings,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = CyanMuted,
                    contentColor = ElectricCyan
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("stockbit_open_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Atur Stockbit di Pengaturan",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun interpretBandarSignal(bandar: StockbitBandarDto, netForeign: Double?): Pair<String, Color> {
    val raw = bandar.brokerAccDist.orEmpty().lowercase(Locale.US)
    return when {
        raw.contains("big acc") -> {
            val suffix = if ((netForeign ?: 0.0) > 0.0) " • Asing Net Buy" else ""
            "Akumulasi Kuat Top Broker$suffix" to EmeraldBullish
        }
        raw.contains("acc") -> {
            val suffix = if ((netForeign ?: 0.0) > 0.0) " • Asing Net Buy" else ""
            "Akumulasi Top Broker$suffix" to EmeraldBullish
        }
        raw.contains("big dist") -> {
            "Waspada Distribusi Besar Bandar" to CoralBearish
        }
        raw.contains("dist") -> {
            "Waspada Distribusi Bandar" to CoralBearish
        }
        (netForeign ?: 0.0) > 0.0 -> "Aliran Broker Netral • Asing Net Buy" to ElectricCyan
        (netForeign ?: 0.0) < 0.0 -> "Aliran Broker Netral • Asing Net Sell" to WarmAmber
        else -> "Aliran Broker Netral / Seimbang" to TextSecondary
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BandarDetectorSection(
    bandar: StockbitBandarDto,
    resolvedNetForeign: Double? = bandar.netForeignValue
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Section header + main brokerAccDist badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Bandar Detector",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            val mainAccDist = bandar.brokerAccDist?.takeIf { it.isNotBlank() } ?: "Netral"
            val (badgeFg, badgeBg) = accDistColors(mainAccDist)
            Surface(
                color = badgeBg,
                shape = CircleShape,
                border = BorderStroke(1.dp, badgeFg.copy(alpha = 0.45f))
            ) {
                Text(
                    text = mainAccDist,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // 1-line plain Indonesian Bandar interpretation
        val (interpText, interpColor) = interpretBandarSignal(bandar, resolvedNetForeign)
        Surface(
            color = interpColor.copy(alpha = 0.11f),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, interpColor.copy(alpha = 0.28f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("stockbit_bandar_interpretation")
        ) {
            Text(
                text = interpText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = interpColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        // Top 1 / Top 3 / Top 5 Acc/Dist chips
        val topChips = listOfNotNull(
            bandar.top1AccDist?.takeIf { it.isNotBlank() }?.let { "Top 1" to it },
            bandar.top3AccDist?.takeIf { it.isNotBlank() }?.let { "Top 3" to it },
            bandar.top5AccDist?.takeIf { it.isNotBlank() }?.let { "Top 5" to it }
        )
        if (topChips.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                topChips.forEach { (label, value) ->
                    val (fg, bg) = accDistColors(value)
                    Surface(
                        color = bg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, fg.copy(alpha = 0.3f))
                    ) {
                        Text(
                            text = "$label: $value",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // Total Buyer vs Seller & Net Foreign summary tiles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(10.dp),
                border = null,
                modifier = Modifier.weight(1f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Buyer vs Seller",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${bandar.totalBuyer ?: 0}",
                            style = MetricValueStyle,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldBullish
                        )
                        Text("/", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Text(
                            text = "${bandar.totalSeller ?: 0}",
                            style = MetricValueStyle,
                            fontWeight = FontWeight.Bold,
                            color = CoralBearish
                        )
                    }
                    val bCnt = (bandar.totalBuyer ?: 0).coerceAtLeast(0)
                    val sCnt = (bandar.totalSeller ?: 0).coerceAtLeast(0)
                    val bsTotal = bCnt + sCnt
                    if (bsTotal > 0) {
                        val bFrac = (bCnt.toFloat() / bsTotal.toFloat()).coerceIn(0.04f, 0.96f)
                        Spacer(modifier = Modifier.height(3.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(CoralBearish.copy(alpha = 0.65f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(bFrac)
                                    .fillMaxHeight()
                                    .background(EmeraldBullish)
                            )
                        }
                    }
                }
            }

            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(10.dp),
                border = null,
                modifier = Modifier.weight(1.25f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Net Foreign",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val nf = resolvedNetForeign
                    val nfColor = when {
                        nf == null -> TextSecondary
                        nf > 0.0 -> EmeraldBullish
                        nf < 0.0 -> CoralBearish
                        else -> TextSecondary
                    }
                    Text(
                        text = nf?.let { formatIdrCompact(it, signed = true) } ?: "-",
                        style = MetricValueStyle,
                        fontWeight = FontWeight.Bold,
                        color = nfColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Compact Top 5 Buyers vs Top 5 Sellers table
        val topBuyers = bandar.brokersBuy.take(5)
        val topSellers = bandar.brokersSell.take(5)
        val rowCount = maxOf(topBuyers.size, topSellers.size)
        if (rowCount > 0) {
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(10.dp),
                border = null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Top 5 Buyer",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldBullish,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Top 5 Seller",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = CoralBearish,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))

                    for (idx in 0 until rowCount) {
                        val buyer = topBuyers.getOrNull(idx)
                        val seller = topSellers.getOrNull(idx)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BrokerMiniCell(
                                row = buyer,
                                isBuyer = true,
                                modifier = Modifier.weight(1f)
                            )
                            BrokerMiniCell(
                                row = seller,
                                isBuyer = false,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrokerMiniCell(
    row: StockbitBrokerRowDto?,
    isBuyer: Boolean,
    modifier: Modifier = Modifier
) {
    if (row == null) {
        Spacer(modifier = modifier.height(18.dp))
        return
    }
    val brokerType = row.type.orEmpty()
    val isForeign = brokerType.contains("asing", ignoreCase = true) ||
        brokerType.contains("foreign", ignoreCase = true)
    val tagText = if (isForeign) "Asing" else "Lokal"
    val tagColor = if (isForeign) ElectricCyan else TextMuted
    val codeColor = if (isBuyer) EmeraldBullish else CoralBearish

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f, fill = false)
        ) {
            Text(
                text = row.code.ifBlank { "-" },
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = codeColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                color = tagColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    text = tagText,
                    style = MaterialTheme.typography.labelSmall,
                    color = tagColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${formatCompactCount(row.lots)} lot",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = row.avgPrice?.takeIf { it.isFinite() && it > 0.0 }?.let { "@${formatIntPrice(it)}" } ?: "-",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OrderbookSection(
    orderbook: StockbitOrderbookDto,
    fallbackLastPrice: Double? = null,
    showNetForeign: Boolean = false
) {
    val refPrice = orderbook.lastPrice?.takeIf { it > 0.0 } ?: fallbackLastPrice?.takeIf { it > 0.0 }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Orderbook (Top 5)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (orderbook.marketClosed) {
                    Surface(
                        color = AmberSurface,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.5f)),
                        modifier = Modifier.testTag("stockbit_after_hours_badge")
                    ) {
                        Text(
                            text = "Pasar Tutup (After-Hours)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = WarmAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Tutup Orderbook" else "Buka Orderbook",
                    tint = TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // ARA / ARB (with % distance from lastPrice) & optional Net Foreign (only if not already shown in Bandar)
        val hasMeta = orderbook.ara != null || orderbook.arb != null || (showNetForeign && orderbook.netForeign != null)
        if (hasMeta) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                orderbook.ara?.let { ara ->
                    val araDist = refPrice?.let { base ->
                        val pct = ((ara - base) / base) * 100.0
                        String.format(Locale.US, "%+.1f%% dari harga", pct)
                    }
                    OrderbookMetaChip(
                        label = "ARA",
                        value = formatIntPrice(ara),
                        valueColor = EmeraldBullish,
                        subtitle = araDist,
                        modifier = Modifier.weight(1f)
                    )
                }
                orderbook.arb?.let { arb ->
                    val arbDist = refPrice?.let { base ->
                        val pct = ((arb - base) / base) * 100.0
                        String.format(Locale.US, "%+.1f%% dari harga", pct)
                    }
                    OrderbookMetaChip(
                        label = "ARB",
                        value = formatIntPrice(arb),
                        valueColor = CoralBearish,
                        subtitle = arbDist,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (showNetForeign) {
                    orderbook.netForeign?.let { nf ->
                        val nfColor = when {
                            nf > 0.0 -> EmeraldBullish
                            nf < 0.0 -> CoralBearish
                            else -> TextSecondary
                        }
                        OrderbookMetaChip(
                            label = "Net Foreign",
                            value = formatIdrCompact(nf, signed = true),
                            valueColor = nfColor,
                            modifier = Modifier.weight(1.2f)
                        )
                    }
                }
            }
        }

        val topBids = orderbook.bids.take(5)
        val topOffers = orderbook.offers.take(5)
        val levels = maxOf(topBids.size, topOffers.size)
        val maxBidVol = topBids.maxOfOrNull { it.volume }?.coerceAtLeast(1L) ?: 1L
        val maxOfferVol = topOffers.maxOfOrNull { it.volume }?.coerceAtLeast(1L) ?: 1L

        if (!orderbook.marketClosed && levels > 0) {
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(10.dp),
                border = null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Bid Lot",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Bid",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldBullish,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Offer",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = CoralBearish,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Offer Lot",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))

                    for (i in 0 until levels) {
                        val bid = topBids.getOrNull(i)
                        val offer = topOffers.getOrNull(i)
                        val bidFrac = if (bid != null && bid.volume > 0L) {
                            (bid.volume.toFloat() / maxBidVol.toFloat()).coerceIn(0.06f, 1f)
                        } else 0f
                        val offerFrac = if (offer != null && offer.volume > 0L) {
                            (offer.volume.toFloat() / maxOfferVol.toFloat()).coerceIn(0.06f, 1f)
                        } else 0f

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Bid side with right-aligned proportional depth bar
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 22.dp)
                            ) {
                                if (bidFrac > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .fillMaxWidth(bidFrac)
                                            .fillMaxHeight()
                                            .background(
                                                color = EmeraldBullish.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(4.dp)
                                            )
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = bid?.let { formatCompactCount(it.volume.toDouble()) } ?: "-",
                                        style = MonoLabelSmallStyle,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = bid?.let { formatIntPrice(it.price) } ?: "-",
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = EmeraldBullish,
                                        textAlign = TextAlign.End,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            // Offer side with left-aligned proportional depth bar
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 22.dp)
                            ) {
                                if (offerFrac > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .fillMaxWidth(offerFrac)
                                            .fillMaxHeight()
                                            .background(
                                                color = CoralBearish.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(4.dp)
                                            )
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = offer?.let { formatIntPrice(it.price) } ?: "-",
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = CoralBearish,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = offer?.let { formatCompactCount(it.volume.toDouble()) } ?: "-",
                                        style = MonoLabelSmallStyle,
                                        color = TextSecondary,
                                        textAlign = TextAlign.End,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (orderbook.marketClosed) {
            Text(
                text = "Antrean Bid/Offer kosong di luar jam perdagangan bursa BEI.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
            }
        }
    }
}

@Composable
private fun OrderbookMetaChip(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Surface(
        color = SubtleSurface,
        shape = RoundedCornerShape(8.dp),
        border = null,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Text(
                text = value,
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = valueColor.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeystatsSection(keystats: StockbitKeystatsDto) {
    val chips = buildList {
        keystats.peRatio?.let { add("PER" to String.format(Locale.US, "%.2fx", it)) }
        keystats.pbv?.let { add("PBV" to String.format(Locale.US, "%.2fx", it)) }
        keystats.roe?.let { add("ROE" to String.format(Locale.US, "%.1f%%", it)) }
        keystats.der?.let { add("DER" to String.format(Locale.US, "%.2fx", it)) }
        keystats.dividendYield?.let { add("Div Yield" to String.format(Locale.US, "%.2f%%", it)) }
    }
    if (chips.isEmpty()) return

    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Keystats Stockbit",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${chips.size} rasio",
                    style = MonoLabelSmallStyle,
                    color = TextMuted,
                    maxLines = 1
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Tutup Keystats" else "Buka Keystats",
                    tint = TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        AnimatedVisibility(visible = expanded) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            chips.forEach { (label, value) ->
                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(10.dp),
                    border = null
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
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
private fun accDistColors(label: String): Pair<Color, Color> {
    val lower = label.lowercase(Locale.US)
    return when {
        lower.contains("acc") -> EmeraldBullish to EmeraldSurface
        lower.contains("dist") -> CoralBearish to CoralSurface
        else -> TextSecondary to SubtleSurface
    }
}

private fun formatIdrCompact(value: Double, signed: Boolean = false): String {
    if (!value.isFinite()) return "-"
    val absVal = abs(value)
    val sign = when {
        value < 0 -> "-"
        signed && value > 0 -> "+"
        else -> ""
    }
    return when {
        absVal >= 1_000_000_000_000.0 -> String.format(Locale.US, "%sRp %.2f T", sign, absVal / 1_000_000_000_000.0)
        absVal >= 1_000_000_000.0 -> String.format(Locale.US, "%sRp %.2f B", sign, absVal / 1_000_000_000.0)
        absVal >= 1_000_000.0 -> String.format(Locale.US, "%sRp %.2f M", sign, absVal / 1_000_000.0)
        absVal >= 1_000.0 -> String.format(Locale.US, "%sRp %.1f K", sign, absVal / 1_000.0)
        else -> String.format(Locale.US, "%sRp %d", sign, absVal.roundToLong())
    }
}

private fun formatCompactCount(value: Double): String {
    if (!value.isFinite()) return "-"
    val absVal = abs(value)
    return when {
        absVal >= 1_000_000.0 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
        absVal >= 10_000.0 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        absVal >= 1_000.0 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> value.roundToLong().toString()
    }
}

private fun formatIntPrice(price: Double): String {
    if (!price.isFinite()) return "-"
    return String.format(Locale.US, "%,d", price.roundToLong())
}
