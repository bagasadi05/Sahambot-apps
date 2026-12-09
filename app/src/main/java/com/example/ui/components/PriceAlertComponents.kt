package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.PriceAlertEntity
import com.example.data.remote.LevelsDto
import com.example.domain.BeiPricing
import com.example.notifications.PriceAlertNotifier
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.PriceLargeStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.PriceAlertUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PriceAlertCreateDialog(
    initialTicker: String = "",
    stockName: String = "",
    currentPrice: Double? = null,
    levels: LevelsDto? = null,
    lockTicker: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (ticker: String, stockName: String, condition: String, targetPrice: Double, notes: String) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var tickerInput by remember(initialTicker) { mutableStateOf(initialTicker.uppercase()) }
    var condition by remember { mutableStateOf("ABOVE") }
    val defaultTarget = remember(currentPrice, levels) {
        val suggested = levels?.tp1?.takeIf { it > 0.0 }
            ?: currentPrice?.takeIf { it > 0.0 }?.let { BeiPricing.roundToBeiFraction(it * 1.03) }
        suggested?.toInt()?.toString().orEmpty()
    }
    var targetPriceInput by remember(defaultTarget) { mutableStateOf(defaultTarget) }
    var notesInput by remember { mutableStateOf("") }

    var pendingSaveAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Alert still saves & evaluates in-app even if OS notification permission is denied
        pendingSaveAction?.invoke()
        pendingSaveAction = null
    }

    val parsedTarget = targetPriceInput.toDoubleOrNull()
    val distancePct = if (currentPrice != null && currentPrice > 0.0 && parsedTarget != null && parsedTarget > 0.0) {
        ((parsedTarget - currentPrice) / currentPrice) * 100.0
    } else null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddAlert,
                    contentDescription = null,
                    tint = WarmAmber
                )
                Column {
                        Text(
                            text = if (lockTicker && tickerInput.isNotBlank()) "Alert $tickerInput" else "Buat Alert Harga",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        if (currentPrice != null && currentPrice > 0.0) {
                            Text(
                                text = "Harga: ${BeiPricing.formatPriceIdr(currentPrice)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                        }
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!lockTicker) {
                        OutlinedTextField(
                            value = tickerInput,
                            onValueChange = { tickerInput = it.uppercase().replace(Regex("[^A-Z0-9]"), "").take(6) },
                            label = { Text("Kode Saham (cth: BBCA)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("alert_ticker_input")
                        )
                    }

                    // Condition Selector
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isAbove = condition == "ABOVE"
                        FilterChip(
                            selected = isAbove,
                            onClick = {
                                condition = "ABOVE"
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Rounded.TrendingUp,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Naik ≥", style = MaterialTheme.typography.labelSmall) },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldBullish.copy(alpha = 0.2f),
                                selectedLabelColor = EmeraldBullish,
                                selectedLeadingIconColor = EmeraldBullish
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("alert_condition_above")
                        )
                        FilterChip(
                            selected = !isAbove,
                            onClick = {
                                condition = "BELOW"
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Rounded.TrendingDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Turun ≤", style = MaterialTheme.typography.labelSmall) },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CoralBearish.copy(alpha = 0.2f),
                                selectedLabelColor = CoralBearish,
                                selectedLeadingIconColor = CoralBearish
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("alert_condition_below")
                        )
                    }

                    OutlinedTextField(
                        value = targetPriceInput,
                        onValueChange = { targetPriceInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Target Harga (Rp)") },
                        supportingText = {
                            val hintText = when {
                                distancePct != null -> {
                                    val dir = if (distancePct >= 0) "+" else ""
                                    "${dir}${String.format(Locale.US, "%.1f%%", distancePct)} dari harga sekarang"
                                }
                                else -> "Dibulatkan otomatis ke fraksi BEI"
                            }
                            Text(hintText, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("alert_target_price_input")
                    )

                // Quick technical level presets when current price / levels exist
                if (currentPrice != null && currentPrice > 0.0) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        levels?.tp1?.takeIf { it > 0.0 }?.let { tp1 ->
                            PresetAlertChip("TP1 ${tp1.toInt()}") {
                                condition = "ABOVE"
                                targetPriceInput = BeiPricing.roundToBeiFraction(tp1).toInt().toString()
                            }
                        }
                        levels?.entryPullbackMa20?.takeIf { it > 0.0 }?.let { entry ->
                            PresetAlertChip("Entry ${entry.toInt()}") {
                                condition = if (entry <= currentPrice) "BELOW" else "ABOVE"
                                targetPriceInput = BeiPricing.roundToBeiFraction(entry).toInt().toString()
                            }
                        }
                        levels?.sl1xAtr?.takeIf { it > 0.0 }?.let { sl ->
                            PresetAlertChip("SL ${sl.toInt()}") {
                                condition = "BELOW"
                                targetPriceInput = BeiPricing.roundToBeiFraction(sl).toInt().toString()
                            }
                        }
                        val plus3 = BeiPricing.roundToBeiFraction(currentPrice * 1.03)
                        PresetAlertChip("+3% (${plus3.toInt()})") {
                            condition = "ABOVE"
                            targetPriceInput = plus3.toInt().toString()
                        }
                        val minus3 = BeiPricing.roundToBeiFraction(currentPrice * 0.97)
                        PresetAlertChip("-3% (${minus3.toInt()})") {
                            condition = "BELOW"
                            targetPriceInput = minus3.toInt().toString()
                        }
                    }
                }

                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it.take(80) },
                    label = { Text("Catatan (opsional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alert_notes_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanTicker = tickerInput.trim().uppercase()
                    val rawPrice = targetPriceInput.toDoubleOrNull() ?: 0.0
                    if (cleanTicker.length >= 3 && rawPrice > 0.0) {
                        val rounded = BeiPricing.roundToBeiFraction(rawPrice)
                        val commitSave = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSave(
                                cleanTicker,
                                stockName.ifBlank { cleanTicker },
                                condition,
                                rounded,
                                notesInput.trim()
                            )
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !PriceAlertNotifier.hasNotificationPermission(context)
                        ) {
                            pendingSaveAction = commitSave
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            commitSave()
                        }
                    }
                },
                enabled = tickerInput.trim().length >= 3 && (targetPriceInput.toDoubleOrNull() ?: 0.0) > 0.0,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("alert_save_button")
            ) {
                Text("Simpan", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun PresetAlertChip(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = ElevatedNavy,
        shape = CircleShape,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.7f)),
        modifier = Modifier.minimumInteractiveComponentSize()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TickerActiveAlertsStrip(
    alerts: List<PriceAlertEntity>,
    onAddAlert: () -> Unit,
    onDeleteAlert: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (alerts.isEmpty()) return
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ticker_active_alerts_strip"),
        color = SubtleSurface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = WarmAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Alert Harga Aktif (${alerts.count { it.isActive }})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
                TextButton(
                    onClick = onAddAlert,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(
                        text = "+ Tambah",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                alerts.take(4).forEach { alert ->
                    val isAbove = alert.condition.equals("ABOVE", ignoreCase = true)
                    val isTriggered = alert.triggeredAt != null && !alert.isActive
                    val chipColor = when {
                        isTriggered -> EmeraldBullish
                        !alert.isActive -> TextMuted
                        isAbove -> WarmAmber
                        else -> CoralBearish
                    }
                    Surface(
                        color = chipColor.copy(alpha = 0.14f),
                        shape = CircleShape
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 10.dp, end = 2.dp)
                        ) {
                            val dirSym = if (isAbove) "≥" else "≤"
                            val statusTag = if (isTriggered) "✓ " else ""
                            Text(
                                text = "$statusTag$dirSym ${BeiPricing.formatPriceIdr(alert.targetPrice)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = chipColor
                            )
                            IconButton(
                                onClick = { onDeleteAlert(alert.id) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Hapus alert ${BeiPricing.formatPriceIdr(alert.targetPrice)}",
                                    tint = chipColor,
                                    modifier = Modifier.size(16.dp)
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
fun TriggeredAlertInAppBanner(
    alert: PriceAlertEntity,
    onViewTicker: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAbove = alert.condition.equals("ABOVE", ignoreCase = true)
    val accentColor = if (isAbove) EmeraldBullish else CoralBearish
    val dirText = if (isAbove) "menembus naik ≥" else "turun menyentuh ≤"
    val hitPrice = alert.triggeredPrice ?: alert.targetPrice

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("triggered_alert_banner"),
        color = ElevatedNavy,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.7f)),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Alert ${alert.ticker} Terpicu!",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "${BeiPricing.formatPriceIdr(hitPrice)} $dirText ${BeiPricing.formatPriceIdr(alert.targetPrice)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = { onViewTicker(alert.ticker) }) {
                Text("Lihat", color = ElectricCyan, fontWeight = FontWeight.Bold)
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tutup notifikasi alert",
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun PriceAlertsTabContent(
    alerts: List<PriceAlertEntity>,
    alertUiState: PriceAlertUiState,
    onCheckNow: () -> Unit,
    onCreateAlert: () -> Unit,
    onToggleAlert: (Long, Boolean) -> Unit,
    onDeleteAlert: (Long) -> Unit,
    onOpenTicker: (String) -> Unit
) {
    val activeCount = alerts.count { it.isActive }
    val triggeredCount = alerts.count { it.triggeredAt != null && !it.isActive }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("price_alerts_list"),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val isLight = !LocalTerminalColors.current.isDark
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = if (isLight) 0.7f else 0.45f)),
                elevation = CardDefaults.cardElevation(defaultElevation = if (isLight) 1.dp else 0.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (isLight) {
                        Image(
                            painter = painterResource(id = R.drawable.img_header_fresh_bg_1795834258906),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.42f,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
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
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Alert Harga",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = WarmAmber.copy(alpha = 0.15f),
                                    shape = CircleShape
                                ) {
                                    Text(
                                        text = "$activeCount Aktif",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = WarmAmber,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                if (triggeredCount > 0) {
                                    Surface(
                                        color = EmeraldBullish.copy(alpha = 0.15f),
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = "$triggeredCount Terpicu",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = EmeraldBullish,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = onCheckNow,
                            enabled = !alertUiState.isChecking && activeCount > 0,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = CyanMuted,
                                contentColor = ElectricCyan
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("check_alerts_now_button")
                        ) {
                            if (alertUiState.isChecking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan
                                )
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (alertUiState.isChecking) "Cek..." else "Cek Live",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    alertUiState.statusBanner?.let { banner ->
                        OfflineCacheBanner(message = banner)
                    }
                    }
                }
            }
        }

        if (alerts.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.AddAlert,
                    title = "Belum Ada Alert",
                    subtitle = "Atur target harga untuk notifikasi otomatis.",
                    actionLabel = "Buat Alert",
                    onAction = onCreateAlert
                )
            }
        } else {
            items(alerts, key = { it.id }) { alert ->
                PriceAlertRowCard(
                    alert = alert,
                    onClick = { onOpenTicker(alert.ticker) },
                    onToggle = { enabled -> onToggleAlert(alert.id, enabled) },
                    onDelete = { onDeleteAlert(alert.id) }
                )
            }
        }
    }
}

@Composable
private fun PriceAlertRowCard(
    alert: PriceAlertEntity,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val isAbove = alert.condition.equals("ABOVE", ignoreCase = true)
    val isTriggered = alert.triggeredAt != null && !alert.isActive
    val condColor = if (isAbove) EmeraldBullish else CoralBearish

    val isLight = !LocalTerminalColors.current.isDark
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("price_alert_card_${alert.id}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isTriggered) ElevatedNavy else SlateSurface
        ),
        border = BorderStroke(
            1.dp,
            if (isTriggered) EmeraldBullish.copy(alpha = 0.5f)
            else HairlineBorder.copy(alpha = if (isLight) 0.65f else 0.35f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isLight) 1.dp else 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = when {
                            isTriggered -> Icons.Rounded.CheckCircle
                            alert.isActive -> Icons.Rounded.NotificationsActive
                            else -> Icons.Rounded.NotificationsOff
                        },
                        contentDescription = null,
                        tint = when {
                            isTriggered -> EmeraldBullish
                            alert.isActive -> WarmAmber
                            else -> TextMuted
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = alert.ticker,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Surface(
                                color = condColor.copy(alpha = 0.15f),
                                shape = CircleShape
                            ) {
                                Text(
                                    text = if (isAbove) "≥ Naik" else "≤ Turun",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = condColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = alert.stockName,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = BeiPricing.formatPriceIdr(alert.targetPrice),
                        style = PriceLargeStyle,
                        color = TextPrimary
                    )
                    Text(
                        text = when {
                            isTriggered -> "Terpicu"
                            alert.isActive -> "Aktif"
                            else -> "Jeda"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            isTriggered -> EmeraldBullish
                            alert.isActive -> ElectricCyan
                            else -> TextMuted
                        }
                    )
                }
            }

            val triggeredAt = alert.triggeredAt
            if (!alert.isActive && triggeredAt != null) {
                val timeStr = formatAlertTimeWib(triggeredAt)
                val hitPriceStr = BeiPricing.formatPriceIdr(alert.triggeredPrice ?: alert.targetPrice)
                Surface(
                    color = EmeraldBullish.copy(alpha = 0.12f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    Text(
                        text = "Tersentuh di $hitPriceStr • $timeStr",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldBullish,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            if (alert.notes.isNotBlank()) {
                Text(
                    text = alert.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatAlertTimeWib(alert.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Switch(
                        checked = alert.isActive,
                        onCheckedChange = onToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = ElectricCyan
                        ),
                        modifier = Modifier.testTag("alert_switch_${alert.id}")
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("alert_delete_${alert.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Hapus alert harga",
                            tint = TextMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

private val ALERT_TIME_WIB_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("dd MMM HH:mm 'WIB'", Locale.forLanguageTag("id-ID")).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
}

private fun formatAlertTimeWib(millis: Long): String {
    val sdf = ALERT_TIME_WIB_FORMAT.get()
        ?: SimpleDateFormat("dd MMM HH:mm 'WIB'", Locale.forLanguageTag("id-ID")).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
    return sdf.format(Date(millis))
}
