package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DataSourceMode
import com.example.data.remote.YahooFinanceClient
import com.example.domain.IdxMarketHours
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun DataSourceInfoCard(
    ticker: String,
    dataSourceMode: DataSourceMode,
    sourceLabel: String?,
    fetchedAtMillis: Long?,
    candleAsOf: String?,
    isFromCache: Boolean,
    isIntradayBar: Boolean,
    hasFundamentals: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var expanded by rememberSaveable(ticker) { mutableStateOf(false) }

    val yahooSymbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
    val resolvedSource = sourceLabel ?: when (dataSourceMode) {
        DataSourceMode.STANDALONE_YAHOO -> {
            if (hasFundamentals) "Yahoo Finance API v8 & v10 ($yahooSymbol)"
            else "Yahoo Finance Chart API v8 ($yahooSymbol)"
        }
        DataSourceMode.SAHAM_BOT_SERVER -> "Server saham-bot REST API (/api/detail/$ticker)"
    }

    val endpointDetail = when (dataSourceMode) {
        DataSourceMode.STANDALONE_YAHOO -> {
            if (hasFundamentals) {
                "query1.finance.yahoo.com/v8/finance/chart/$yahooSymbol + /v10/finance/quoteSummary"
            } else {
                "query1.finance.yahoo.com/v8/finance/chart/$yahooSymbol"
            }
        }
        DataSourceMode.SAHAM_BOT_SERVER -> "/api/detail/$ticker (REST API saham-bot)"
    }

    val statusText = if (isFromCache) "Cache" else "Live"
    val statusFg = if (isFromCache) WarmAmber else EmeraldBullish
    val statusBg = if (isFromCache) AmberSurface else EmeraldSurface

    val beiSession = IdxMarketHours.currentSession()
    val showDelayBadge = dataSourceMode == DataSourceMode.STANDALONE_YAHOO && beiSession.isOpen

    val formattedShortTime = fetchedAtMillis?.let { formatWibTimestamp(it, includeSeconds = false) }
    val formattedFullTime = fetchedAtMillis?.let { formatWibTimestamp(it, includeSeconds = true) }
    val relativeFreshness = fetchedAtMillis?.let { formatRelativeFreshness(it) }

    val freshnessSubtitle = buildString {
        if (formattedShortTime != null) {
            append(formattedShortTime)
            if (relativeFreshness != null) {
                append(" • ")
                append(relativeFreshness)
            }
        } else {
            append("Candle per ")
            append(candleAsOf ?: "—")
        }
        append(" • ")
        append(if (showDelayBadge) "Jeda ±15 mnt" else beiSession.label)
    }

    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(),
        label = "data_source_chevron"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("data_source_info_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(MaterialTheme.shapes.large)
                    .semantics {
                        role = Role.Button
                        stateDescription = if (expanded) "Detail sumber data terbuka" else "Detail sumber data tertutup"
                    }
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        expanded = !expanded
                    }
                    .padding(start = 14.dp, top = 10.dp, end = 6.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(statusBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isFromCache) Icons.Rounded.History else Icons.Rounded.CloudDone,
                        contentDescription = if (isFromCache) "Data dari cache lokal" else "Data segar dari API",
                        tint = statusFg,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = statusBg,
                            shape = CircleShape
                        ) {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = statusFg,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = resolvedSource,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = freshnessSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRefresh()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("data_source_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Perbarui data terbaru dari API",
                        tint = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Tutup detail sumber data" else "Lihat detail sumber data",
                    tint = TextMuted,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotationState.value }
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))

                    Surface(
                        color = SubtleSurface,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DataSourceMetaRow(
                                label = "Sumber",
                                value = endpointDetail
                            )
                            DataSourceMetaRow(
                                label = "Pembaruan",
                                value = formattedFullTime ?: "Sesi ini"
                            )
                            DataSourceMetaRow(
                                label = "Candle",
                                value = "${candleAsOf ?: "—"} • ${if (isIntradayBar) "Intraday" else "EOD"}"
                            )
                            DataSourceMetaRow(
                                label = "Status",
                                value = if (isFromCache) "Cache lokal (tekan Refresh untuk terbaru)" else "Langsung dari API"
                            )
                            DataSourceMetaRow(
                                label = "Jeda Data (${beiSession.label})",
                                value = if (dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
                                    "Yahoo Finance ±15 menit (cocok untuk swing & investasi)"
                                } else {
                                    "Sesuai jadwal sinkronisasi server pribadi"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DataSourceMetaRow(
    label: String,
    value: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary
        )
    }
}

private val WIB_TIMESTAMP_WITH_SECONDS_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("dd MMM yyyy, HH:mm:ss 'WIB'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
}

private val WIB_TIMESTAMP_MINUTE_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("dd MMM yyyy, HH:mm 'WIB'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
}

internal fun formatWibTimestamp(millis: Long, includeSeconds: Boolean): String {
    val holder = if (includeSeconds) WIB_TIMESTAMP_WITH_SECONDS_FORMAT else WIB_TIMESTAMP_MINUTE_FORMAT
    val sdf = holder.get()
        ?: SimpleDateFormat(
            if (includeSeconds) "dd MMM yyyy, HH:mm:ss 'WIB'" else "dd MMM yyyy, HH:mm 'WIB'",
            Locale.US
        ).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
    return sdf.format(Date(millis))
}

internal fun formatRelativeFreshness(fetchedAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val diffMs = (nowMillis - fetchedAtMillis).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    val hours = mins / 60L
    val days = hours / 24L
    return when {
        mins < 1L -> "Baru saja"
        mins < 60L -> "$mins mnt lalu"
        hours < 24L -> "$hours jam lalu"
        else -> "$days hari lalu"
    }
}
