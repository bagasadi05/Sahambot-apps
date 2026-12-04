package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.RealizedTradeEntity
import com.example.domain.BeiPricing
import com.example.notifications.PriceAlertNotifier
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber

@Composable
fun EditPositionDialog(
    position: PortfolioPositionEntity,
    onDismiss: () -> Unit,
    onSaveEdit: (lots: Int, entry: Double, sl: Double, tp1: Double, notes: String) -> Unit,
    onSaveAverage: (addedLots: Int, buyPrice: Double, notes: String) -> Unit
) {
    // 0 = Ubah Data, 1 = Average Down/Up
    var mode by remember { mutableIntStateOf(0) }
    var lotsText by remember { mutableStateOf(position.lots.toString()) }
    var entryText by remember { mutableStateOf(position.entryPrice.toInt().toString()) }
    var slText by remember { mutableStateOf(if (position.stopLoss > 0) position.stopLoss.toInt().toString() else "") }
    var tpText by remember { mutableStateOf(if (position.takeProfit1 > 0) position.takeProfit1.toInt().toString() else "") }
    var notes by remember { mutableStateOf(position.notes) }

    // Average down/up state
    var addLotsText by remember { mutableStateOf("1") }
    var addPriceText by remember {
        mutableStateOf((position.lastPrice?.takeIf { it > 0 } ?: position.entryPrice).toInt().toString())
    }

    val addLots = addLotsText.toIntOrNull() ?: 0
    val addPrice = addPriceText.toDoubleOrNull() ?: 0.0
    val previewNewLots = position.lots + addLots.coerceAtLeast(0)
    val previewNewAvg = if (addLots > 0 && addPrice > 0.0 && previewNewLots > 0) {
        BeiPricing.roundToBeiFraction(
            ((position.lots * position.entryPrice) + (addLots * addPrice)) / previewNewLots.toDouble()
        )
    } else position.entryPrice

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Kelola ${position.ticker}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Saat ini: ${position.lots} lot @ ${BeiPricing.formatPriceIdr(position.entryPrice)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == 0,
                        onClick = { mode = 0 },
                        shape = CircleShape,
                        label = { Text("Ubah Data", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElevatedNavy,
                            selectedLabelColor = ElectricCyan
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_mode_data_chip")
                    )
                    if (position.status == "MATCHED") {
                        FilterChip(
                            selected = mode == 1,
                            onClick = { mode = 1 },
                            shape = CircleShape,
                            label = { Text("Average Beli", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElevatedNavy,
                                selectedLabelColor = EmeraldBullish
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("edit_mode_average_chip")
                        )
                    }
                }

                if (mode == 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = lotsText,
                            onValueChange = { lotsText = it.filter(Char::isDigit).take(6) },
                            label = { Text("Lot") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                        OutlinedTextField(
                            value = entryText,
                            onValueChange = { entryText = it.filter(Char::isDigit).take(7) },
                            label = { Text("Harga Avg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1.3f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = slText,
                            onValueChange = { slText = it.filter(Char::isDigit).take(7) },
                            label = { Text("Stop Loss") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = tpText,
                            onValueChange = { tpText = it.filter(Char::isDigit).take(7) },
                            label = { Text("Target TP1") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = addLotsText,
                            onValueChange = { addLotsText = it.filter(Char::isDigit).take(6) },
                            label = { Text("Tambah Lot") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = addPriceText,
                            onValueChange = { addPriceText = it.filter(Char::isDigit).take(7) },
                            label = { Text("Harga Beli Baru") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1.3f)
                        )
                    }

                    Surface(
                        color = SubtleSurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Simulasi Average Baru",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                text = "$previewNewLots lot • Avg ${BeiPricing.formatPriceIdr(previewNewAvg)}",
                                style = MetricValueStyle,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(120) },
                    label = { Text("Catatan") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val editLots = lotsText.toIntOrNull() ?: 0
            val editEntry = entryText.toDoubleOrNull() ?: 0.0
            val isEditConfirmEnabled = if (mode == 0) {
                editLots > 0 && editEntry > 0.0
            } else {
                addLots > 0 && addPrice > 0.0
            }
            Button(
                onClick = {
                    if (mode == 0) {
                        val sl = slText.toDoubleOrNull() ?: 0.0
                        val tp = tpText.toDoubleOrNull() ?: 0.0
                        if (editLots > 0 && editEntry > 0.0) {
                            onSaveEdit(editLots, editEntry, sl, tp, notes)
                        }
                    } else {
                        if (addLots > 0 && addPrice > 0.0) {
                            onSaveAverage(addLots, addPrice, notes)
                        }
                    }
                },
                enabled = isEditConfirmEnabled,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_edit_position_button")
            ) {
                Text(
                    if (mode == 0) "Simpan" else "Terapkan Avg",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}

@Composable
fun ClosePositionDialog(
    position: PortfolioPositionEntity,
    onDismiss: () -> Unit,
    onConfirmClose: (sellLots: Int, sellPrice: Double, notes: String) -> Unit
) {
    var sellLotsText by remember { mutableStateOf(position.lots.toString()) }
    var sellPriceText by remember {
        mutableStateOf((position.lastPrice?.takeIf { it > 0.0 } ?: position.entryPrice).toInt().toString())
    }
    var notes by remember { mutableStateOf(position.notes) }

    val rawSellLots = sellLotsText.toIntOrNull() ?: 0
    val exceedsOwnedLots = rawSellLots > position.lots
    val sellLots = rawSellLots.coerceIn(0, position.lots)
    val sellPrice = sellPriceText.toDoubleOrNull() ?: 0.0
    val isValidClose = rawSellLots in 1..position.lots && sellPrice > 0.0
    val roundedSell = if (sellPrice > 0.0) BeiPricing.roundToBeiFraction(sellPrice) else 0.0
    val (previewPnl, previewPct) = if (isValidClose && roundedSell > 0.0) {
        BeiPricing.calculateMatchedNetPnl(rawSellLots, position.entryPrice, roundedSell)
    } else 0.0 to 0.0
    val pnlColor = if (previewPnl >= 0.0) EmeraldBullish else CoralBearish

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Jual / Realisasi ${position.ticker}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Posisi: ${position.lots} lot • Beli ${BeiPricing.formatPriceIdr(position.entryPrice)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (position.lots >= 2) {
                        val half = (position.lots / 2).coerceAtLeast(1)
                        FilterChip(
                            selected = !exceedsOwnedLots && sellLots == half && sellLots < position.lots,
                            onClick = { sellLotsText = half.toString() },
                            shape = CircleShape,
                            label = { Text("50% ($half lot)", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElevatedNavy,
                                selectedLabelColor = ElectricCyan
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                    FilterChip(
                        selected = !exceedsOwnedLots && sellLots == position.lots,
                        onClick = { sellLotsText = position.lots.toString() },
                        shape = CircleShape,
                        label = { Text("Semua (${position.lots} lot)", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElevatedNavy,
                            selectedLabelColor = ElectricCyan
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sellLotsText,
                        onValueChange = { sellLotsText = it.filter(Char::isDigit).take(6) },
                        label = { Text("Lot Dijual") },
                        isError = exceedsOwnedLots,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                    OutlinedTextField(
                        value = sellPriceText,
                        onValueChange = { sellPriceText = it.filter(Char::isDigit).take(7) },
                        label = { Text("Harga Jual") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                }

                if (exceedsOwnedLots) {
                    Text(
                        text = "Jumlah lot ($rawSellLots) melebihi kepemilikan (${position.lots} lot).",
                        style = MaterialTheme.typography.labelSmall,
                        color = CoralBearish
                    )
                }

                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, pnlColor.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Estimasi Realized P&L (Net Fee BEI)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = BeiPricing.formatIdr(previewPnl),
                                style = MetricValueStyle,
                                fontWeight = FontWeight.Bold,
                                color = pnlColor
                            )
                            Text(
                                text = BeiPricing.formatPercent(previewPct),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = pnlColor
                            )
                        }
                        if (!exceedsOwnedLots && sellLots in 1 until position.lots) {
                            Text(
                                text = "Sisa posisi setelah jual sebagian: ${position.lots - sellLots} lot",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(120) },
                    label = { Text("Catatan Jurnal (TP1 / Trailing / Cut Loss)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValidClose) {
                        onConfirmClose(rawSellLots, sellPrice, notes)
                    }
                },
                enabled = isValidClose,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldBullish,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_close_position_button")
            ) {
                Text("Catat Realisasi", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RealizedTradeCard(
    trade: RealizedTradeEntity,
    hideBalance: Boolean,
    onOpenTicker: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isProfit = trade.realizedPnlIdr >= 0.0
    val pnlColor = if (isProfit) EmeraldBullish else CoralBearish

    Card(
        onClick = onOpenTicker,
        modifier = modifier
            .fillMaxWidth()
            .testTag("realized_trade_card_${trade.id}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                        text = trade.ticker,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    SyariahBadge(isSyariah = trade.isSyariah)
                    Surface(
                        color = pnlColor.copy(alpha = 0.14f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = BeiPricing.formatPercent(trade.realizedPnlPct),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = pnlColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus catatan jurnal",
                        tint = TextMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${trade.lots} lot • ${BeiPricing.formatPriceIdr(trade.entryPrice)} → ${BeiPricing.formatPriceIdr(trade.exitPrice)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(trade.realizedPnlIdr),
                    style = MetricValueStyle,
                    fontWeight = FontWeight.Bold,
                    color = pnlColor
                )
            }

            Text(
                text = buildString {
                    append("Tutup ${trade.sellDateWib}")
                    if (trade.notes.isNotBlank()) {
                        append(" • ")
                        append(trade.notes)
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    }
}

private val ADD_POSITION_TICKER_REGEX = Regex("[^A-Z0-9]")

@Composable
fun AddPortfolioPositionDialog(
    onDismiss: () -> Unit,
    onSave: (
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
    onAutoCreateSlTpAlerts: (
        ticker: String,
        name: String,
        sl: Double,
        tp1: Double
    ) -> Unit = { _, _, _, _ -> }
) {
    val context = LocalContext.current
    var ticker by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var isSyariah by rememberSaveable { mutableStateOf(true) }
    var status by rememberSaveable { mutableStateOf("MATCHED") }
    var validity by rememberSaveable { mutableStateOf("DAY") }
    var lotsStr by rememberSaveable { mutableStateOf("1") }
    var entryStr by rememberSaveable { mutableStateOf("") }
    var slStr by rememberSaveable { mutableStateOf("") }
    var tp1Str by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var autoCreateSlTpAlerts by rememberSaveable { mutableStateOf(true) }
    var pendingSaveAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingSaveAction?.invoke()
        pendingSaveAction = null
    }

    val cleanTicker = ticker.trim()
    val isTickerTooShort = cleanTicker.isNotEmpty() && cleanTicker.length < 3

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = SlateSurface,
        modifier = Modifier
            .widthIn(max = 520.dp)
            .imePadding(),
        title = {
            Text(
                "Catat Posisi",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = ticker,
                    onValueChange = { ticker = it.uppercase().replace(ADD_POSITION_TICKER_REGEX, "").take(6) },
                    label = { Text("Kode Saham (cth: BBCA)") },
                    isError = isTickerTooShort,
                    supportingText = if (isTickerTooShort) {
                        { Text("Minimal 3 karakter kode saham", color = CoralBearish) }
                    } else null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = status == "MATCHED",
                        onClick = { status = "MATCHED" },
                        label = {
                            Text(
                                "Aktif (Match)",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldBullish.copy(alpha = 0.18f),
                            selectedLabelColor = EmeraldBullish
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                    )
                    FilterChip(
                        selected = status == "OPEN",
                        onClick = { status = "OPEN" },
                        label = {
                            Text(
                                "Antrean",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = WarmAmber.copy(alpha = 0.18f),
                            selectedLabelColor = WarmAmber
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                    )
                }
                if (status == "OPEN") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = validity == "DAY",
                            onClick = { validity = "DAY" },
                            label = { Text("Order DAY", style = MaterialTheme.typography.labelSmall) },
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                        )
                        FilterChip(
                            selected = validity == "GTC",
                            onClick = { validity = "GTC" },
                            label = { Text("Order GTC", style = MaterialTheme.typography.labelSmall) },
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lotsStr,
                        onValueChange = { lotsStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Lot") },
                        textStyle = MetricValueStyle,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                    OutlinedTextField(
                        value = entryStr,
                        onValueChange = { entryStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Harga Beli") },
                        textStyle = MetricValueStyle,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = slStr,
                        onValueChange = { slStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Stop Loss") },
                        textStyle = MetricValueStyle,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tp1Str,
                        onValueChange = { tp1Str = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Target TP1") },
                        textStyle = MetricValueStyle,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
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
                            text = "Otomatis buat Alert SL & TP1",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Pasang notifikasi harga otomatis jika SL/TP1 diisi",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = autoCreateSlTpAlerts,
                        onCheckedChange = { autoCreateSlTpAlerts = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = EmeraldBullish
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("add_position_auto_alerts_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Saham Syariah (DES)", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Switch(
                        checked = isSyariah,
                        onCheckedChange = { isSyariah = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = ElectricCyan
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Catatan (opsional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lotsVal = lotsStr.toIntOrNull() ?: 1
                    val entryVal = entryStr.toDoubleOrNull() ?: 0.0
                    val slVal = slStr.toDoubleOrNull() ?: 0.0
                    val tp1Val = tp1Str.toDoubleOrNull() ?: 0.0
                    val shouldCreateAlerts = autoCreateSlTpAlerts && (slVal > 0.0 || tp1Val > 0.0)
                    val commitSave = {
                        onSave(
                            cleanTicker,
                            name,
                            isSyariah,
                            status,
                            validity,
                            lotsVal,
                            entryVal,
                            slVal,
                            tp1Val,
                            notes
                        )
                        if (shouldCreateAlerts) {
                            onAutoCreateSlTpAlerts(cleanTicker, name, slVal, tp1Val)
                        }
                    }
                    if (shouldCreateAlerts &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !PriceAlertNotifier.hasNotificationPermission(context)
                    ) {
                        pendingSaveAction = commitSave
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        commitSave()
                    }
                },
                enabled = cleanTicker.length >= 3 && (lotsStr.toIntOrNull() ?: 0) > 0 && (entryStr.toDoubleOrNull() ?: 0.0) > 0.0,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = MaterialTheme.colorScheme.onPrimary),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Simpan", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}
