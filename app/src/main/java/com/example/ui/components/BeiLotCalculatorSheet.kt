package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.MlShadowPredictionDto
import com.example.domain.BeiPricing
import com.example.domain.ScalingStrategy
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import java.util.Locale
import kotlin.math.floor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BeiLotCalculatorSheet(
    ticker: String,
    defaultCapitalIdr: Double,
    defaultRiskPct: Double,
    initialEntry: Double,
    initialStopLoss: Double,
    initialTp1: Double,
    onDismiss: () -> Unit,
    onSaveOrderToPortfolio: (lots: Int, entry: Double, sl: Double, tp1: Double, validity: String) -> Unit,
    onSavePositionWithStatus: ((lots: Int, entry: Double, sl: Double, tp1: Double, validity: String, status: String) -> Unit)? = null,
    freeBalanceIdr: Double = 0.0,
    maxPositionCapPct: Double = 0.25,
    isFca: Boolean = false,
    mlShadowPrediction: MlShadowPredictionDto? = null
) {
    var capitalStr by remember { mutableStateOf(defaultCapitalIdr.toLong().toString()) }
    var riskPctStr by remember { mutableStateOf(defaultRiskPct.toString()) }
    var entryStr by remember {
        mutableStateOf(
            if (initialEntry > 0) BeiPricing.roundToBeiFraction(initialEntry).toInt().toString() else ""
        )
    }
    var slStr by remember {
        mutableStateOf(
            if (initialStopLoss > 0) BeiPricing.roundToBeiFraction(initialStopLoss).toInt().toString() else ""
        )
    }
    var tp1Str by remember {
        mutableStateOf(
            if (initialTp1 > 0) BeiPricing.roundToBeiFraction(initialTp1).toInt().toString() else ""
        )
    }
    var orderValidity by remember { mutableStateOf("DAY") }
    var orderStatus by remember { mutableStateOf("OPEN") }
    var isMlDefensivePresetActive by remember { mutableStateOf(false) }
    var activePositionCapPct by remember(maxPositionCapPct) { mutableStateOf(maxPositionCapPct) }
    var showRiskInfoDialog by remember { mutableStateOf(false) }

    val onCapitalChange: (String) -> Unit = remember {
        { raw -> capitalStr = raw.filter(Char::isDigit) }
    }
    val onEntryChange: (String) -> Unit = remember {
        { raw -> entryStr = raw.filter(Char::isDigit) }
    }
    val onSlChange: (String) -> Unit = remember {
        { raw -> slStr = raw.filter(Char::isDigit) }
    }
    val onTp1Change: (String) -> Unit = remember {
        { raw -> tp1Str = raw.filter(Char::isDigit) }
    }

    val capitalVal = capitalStr.toDoubleOrNull() ?: 0.0
    val capBudget = if (activePositionCapPct in 0.01..1.0) capitalVal * activePositionCapPct else capitalVal
    val effectivePositionBudget = if (freeBalanceIdr > 0.0) minOf(capBudget, freeBalanceIdr) else capBudget

    val plan = remember(capitalStr, riskPctStr, entryStr, slStr, tp1Str, freeBalanceIdr, activePositionCapPct, isFca) {
        val basePlan = BeiPricing.calculateLotPlan(
            capitalIdr = capitalVal,
            maxRiskPct = riskPctStr.toDoubleOrNull() ?: 0.0,
            rawEntry = entryStr.toDoubleOrNull() ?: 0.0,
            rawStopLoss = slStr.toDoubleOrNull() ?: 0.0,
            rawTp1 = tp1Str.toDoubleOrNull() ?: 0.0,
            isFca = isFca
        )
        if (basePlan.roundedEntry <= 0.0 || basePlan.recommendedLots <= 0 || effectivePositionBudget <= 0.0) {
            basePlan
        } else {
            val costPerLotWithFee = basePlan.roundedEntry * BeiPricing.SHARES_PER_LOT * (1.0 + BeiPricing.BUY_FEE_RATE)
            val cappedAffordableLots = floor(effectivePositionBudget / costPerLotWithFee).toInt().coerceAtLeast(0)
            if (cappedAffordableLots >= basePlan.recommendedLots) {
                basePlan
            } else {
                val shares = cappedAffordableLots * BeiPricing.SHARES_PER_LOT
                val grossCapital = shares * basePlan.roundedEntry
                val buyFee = grossCapital * BeiPricing.BUY_FEE_RATE
                val totalCash = grossCapital + buyFee
                val slProceedsNet = shares * basePlan.roundedStopLoss * (1.0 - BeiPricing.SELL_FEE_RATE)
                val maxLossNet = (totalCash - slProceedsNet).coerceAtLeast(0.0)
                val tpProceedsNet = shares * basePlan.roundedTp1 * (1.0 - BeiPricing.SELL_FEE_RATE)
                val targetProfitNet = tpProceedsNet - totalCash
                val rr = if (maxLossNet > 0.0 && targetProfitNet > 0.0) targetProfitNet / maxLossNet else 0.0
                val strategy = when {
                    cappedAffordableLots <= 0 -> ScalingStrategy.INSUFFICIENT_CAPITAL
                    cappedAffordableLots == 1 -> ScalingStrategy.SINGLE_BULLET
                    else -> ScalingStrategy.SCALING_40_60
                }
                val tranche1 = when (strategy) {
                    ScalingStrategy.SCALING_40_60 -> floor(cappedAffordableLots * 0.4).toInt().coerceAtLeast(1)
                    ScalingStrategy.SINGLE_BULLET -> 1
                    ScalingStrategy.INSUFFICIENT_CAPITAL -> 0
                }
                val tranche2 = (cappedAffordableLots - tranche1).coerceAtLeast(0)
                val capPctInt = (activePositionCapPct * 100.0).toInt()
                val capError = if (cappedAffordableLots == 0 && basePlan.validationError == null) {
                    "Batas alokasi posisi ($capPctInt% modal / saldo tersedia ${BeiPricing.formatIdr(effectivePositionBudget)}) tidak cukup untuk minimal 1 lot"
                } else {
                    basePlan.validationError
                }
                basePlan.copy(
                    recommendedLots = cappedAffordableLots,
                    affordableLots = minOf(basePlan.affordableLots, cappedAffordableLots),
                    tranche1Lots = tranche1,
                    tranche2Lots = tranche2,
                    strategy = strategy,
                    grossCapitalUsedIdr = grossCapital,
                    buyFeeIdr = buyFee,
                    totalCashRequiredIdr = totalCash,
                    maxLossNetIdr = maxLossNet,
                    targetProfitNetIdr = targetProfitNet,
                    riskRewardRatio = rr,
                    validationError = capError
                )
            }
        }
    }

    if (showRiskInfoDialog) {
        AlertDialog(
            onDismissRequest = { showRiskInfoDialog = false },
            containerColor = SlateSurface,
            title = {
                Text(
                    text = "Risiko per Trade & Net R:R",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    text = "Risiko per Trade adalah batas maksimal kerugian dari modal jika harga menyentuh Stop Loss (umumnya 0,5%–1%), sedangkan Net R:R adalah perbandingan potensi untung bersih terhadap rugi bersih setelah fee beli 0,15% dan jual 0,25% BEI.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { showRiskInfoDialog = false }) {
                    Text(
                        text = "Mengerti",
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan
                    )
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = SlateSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Kalkulator Lot & Fee BEI — $ticker",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { showRiskInfoDialog = true },
                        modifier = Modifier.testTag("lot_calc_risk_info_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Info Risiko per Trade dan Net R:R",
                            tint = ElectricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    text = "Otomatis membulatkan harga ke fraksi Peraturan II-A BEI serta menghitung fee beli 0,15% & fee jual 0,25%.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = capitalStr,
                    onValueChange = onCapitalChange,
                    label = { Text("Modal (IDR)") },
                    textStyle = MetricValueStyle,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1.4f)
                )
                OutlinedTextField(
                    value = riskPctStr,
                    onValueChange = { raw ->
                        val normalized = raw.replace(',', '.')
                        var seenDot = false
                        val cleaned = buildString {
                            for (ch in normalized) {
                                when {
                                    ch.isDigit() -> append(ch)
                                    ch == '.' && !seenDot -> {
                                        seenDot = true
                                        append(ch)
                                    }
                                }
                            }
                        }
                        riskPctStr = cleaned
                        isMlDefensivePresetActive = false
                        activePositionCapPct = maxPositionCapPct
                    },
                    label = { Text("Risiko (%)") },
                    textStyle = MetricValueStyle,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Preset Risiko & Sizing (Monte Carlo / ML Shadow v2.1)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val isHalf = !isMlDefensivePresetActive && (riskPctStr.toDoubleOrNull() ?: -1.0) == 0.5
                    val isOne = !isMlDefensivePresetActive && (riskPctStr.toDoubleOrNull() ?: -1.0) == 1.0
                    FilterChip(
                        selected = isHalf,
                        onClick = {
                            isMlDefensivePresetActive = false
                            activePositionCapPct = maxPositionCapPct
                            riskPctStr = "0.5"
                        },
                        shape = CircleShape,
                        label = {
                            Text(
                                text = "0,5% Konservatif (~12% DD)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isHalf) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldBullish,
                            selectedLabelColor = ObsidianBg,
                            containerColor = ElevatedNavy,
                            labelColor = TextSecondary
                        ),
                        border = null
                    )
                    FilterChip(
                        selected = isOne,
                        onClick = {
                            isMlDefensivePresetActive = false
                            activePositionCapPct = maxPositionCapPct
                            riskPctStr = "1.0"
                        },
                        shape = CircleShape,
                        label = {
                            Text(
                                text = "1,0% Moderat (~23% DD)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isOne) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = WarmAmber,
                            selectedLabelColor = ObsidianBg,
                            containerColor = ElevatedNavy,
                            labelColor = TextSecondary
                        ),
                        border = null
                    )
                    val mlSlRef = mlShadowPrediction?.closeSl10Ref?.takeIf { it.isFinite() && it > 0.0 }
                    if (mlShadowPrediction != null && mlSlRef != null) {
                        val mult = mlShadowPrediction.exposureMultiplier.coerceIn(0.15, 1.0)
                        val multLabel = String.format(Locale.US, "%.2fx", mult)
                        FilterChip(
                            selected = isMlDefensivePresetActive,
                            onClick = {
                                val roundedSl = BeiPricing.roundToBeiFraction(mlSlRef)
                                slStr = roundedSl.toInt().toString()
                                val currentEntry = entryStr.toDoubleOrNull() ?: 0.0
                                val mlEntry = mlShadowPrediction.entryRef?.takeIf { it.isFinite() && it > roundedSl }
                                if (currentEntry <= roundedSl && mlEntry != null) {
                                    entryStr = BeiPricing.roundToBeiFraction(mlEntry).toInt().toString()
                                }
                                activePositionCapPct = (maxPositionCapPct * mult).coerceIn(0.05, maxPositionCapPct)
                                riskPctStr = when {
                                    mult <= 0.35 -> "0.5"
                                    mult <= 0.80 -> "0.75"
                                    else -> "1.0"
                                }
                                isMlDefensivePresetActive = true
                            },
                            shape = CircleShape,
                            label = {
                                Text(
                                    text = "Preset ML Defensif ($multLabel • SL-10%)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isMlDefensivePresetActive) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = VioletPoc,
                                selectedLabelColor = ObsidianBg,
                                containerColor = ElevatedNavy,
                                labelColor = VioletPoc
                            ),
                            border = BorderStroke(1.dp, VioletPoc.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("lot_calc_preset_ml_defensive")
                        )
                    }
                }
                Surface(
                    color = ElevatedNavy.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val presetInfoText = if (isMlDefensivePresetActive && mlShadowPrediction != null) {
                        val multPct = (mlShadowPrediction.exposureMultiplier.coerceIn(0.15, 1.0) * 100.0).toInt()
                        val capPct = (activePositionCapPct * 100.0).toInt()
                        val reg = mlShadowPrediction.regimeIhsg ?: "NEUTRAL"
                        "Preset ML Defensif aktif (Rezim IHSG $reg • Eksposur $multPct% • Batas posisi $capPct% modal • Close SL -10% di Rp${slStr})."
                    } else {
                        "Horizon swing ideal: 5–15 hari • Exit 2-segmen (50% di TP1/4%, 50% trailing Chandelier)."
                    }
                    Text(
                        text = presetInfoText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isMlDefensivePresetActive) VioletPoc else TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            val isLargeFont = LocalDensity.current.fontScale >= 1.4f
            if (isLargeFont) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = entryStr,
                            onValueChange = onEntryChange,
                            label = { Text("Entry") },
                            textStyle = MetricValueStyle,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = slStr,
                            onValueChange = onSlChange,
                            label = { Text("Stop Loss") },
                            textStyle = MetricValueStyle,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = tp1Str,
                        onValueChange = onTp1Change,
                        label = { Text("TP1") },
                        textStyle = MetricValueStyle,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = entryStr,
                        onValueChange = onEntryChange,
                        label = { Text("Entry") },
                        textStyle = MetricValueStyle,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = slStr,
                        onValueChange = onSlChange,
                        label = { Text("Stop Loss") },
                        textStyle = MetricValueStyle,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tp1Str,
                        onValueChange = onTp1Change,
                        label = { Text("TP1") },
                        textStyle = MetricValueStyle,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (plan.arbGapRisk) {
                val arbLimitPct = BeiPricing.arbLimitPctForPrice(
                    price = if (plan.roundedEntry > 0.0) plan.roundedEntry else initialEntry.coerceAtLeast(1000.0),
                    isFca = isFca
                )
                val arbPctInt = arbLimitPct.toInt()
                val slDistPct = if (plan.roundedEntry > 0.0 && plan.roundedStopLoss > 0.0) {
                    ((plan.roundedEntry - plan.roundedStopLoss) / plan.roundedEntry) * 100.0
                } else 0.0
                val boardLabel = if (isFca) "Papan FCA ($arbPctInt%)" else "ARB BEI $arbPctInt%"
                WarningBanner(
                    title = if (isFca) "Peringatan Risiko Gap Papan FCA $arbPctInt%" else "Peringatan Risiko Gap ARB $arbPctInt%",
                    message = String.format(
                        Locale.US,
                        "Jarak Entry ke Stop Loss (%.1f%%) mendekati batas %s (ambang %.1f%%). Risiko gap dapat melampaui batas rugi rencana Anda.",
                        slDistPct,
                        boardLabel,
                        arbLimitPct * 0.75
                    ),
                    isCritical = true
                )
            }

            if (plan.validationError != null) {
                WarningBanner(
                    title = "Periksa Input Harga/Modal",
                    message = plan.validationError,
                    isCritical = false
                )
            }

            Surface(
                color = ElevatedNavy,
                shape = MaterialTheme.shapes.large
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CalcRow("Entry / SL / TP1 (BEI)", "${plan.roundedEntry.toInt()} / ${plan.roundedStopLoss.toInt()} / ${plan.roundedTp1.toInt()}")
                    CalcRow("Harga BEP (+0,40%)", BeiPricing.formatPriceIdr(plan.bepPrice), valueColor = WarmAmber)
                    if (effectivePositionBudget > 0.0 && (freeBalanceIdr > 0.0 || maxPositionCapPct < 1.0)) {
                        val capLabel = if (freeBalanceIdr > 0.0) {
                            "Batas Posisi (${(maxPositionCapPct * 100).toInt()}% / Saldo)"
                        } else {
                            "Batas Posisi Maks (${(maxPositionCapPct * 100).toInt()}%)"
                        }
                        CalcRow(capLabel, BeiPricing.formatIdr(effectivePositionBudget), valueColor = TextSecondary)
                    }
                    CalcRow(
                        "Rekomendasi Lot",
                        "${plan.recommendedLots} lot (${plan.recommendedLots * 100} lbr)",
                        valueColor = ElectricCyan
                    )
                    val strategyLabel = when (plan.strategy) {
                        ScalingStrategy.SCALING_40_60 -> "Scaling 40/60 (${plan.tranche1Lots} + ${plan.tranche2Lots} lot)"
                        ScalingStrategy.SINGLE_BULLET -> "Single-Bullet (1 lot)"
                        ScalingStrategy.INSUFFICIENT_CAPITAL -> "Modal tidak mencukupi"
                    }
                    CalcRow("Strategi Eksekusi", strategyLabel, valueColor = WarmAmber)
                    CalcRow("Dana + Fee Beli (0,15%)", BeiPricing.formatIdr(plan.totalCashRequiredIdr))
                    CalcRow("Estimasi Rugi Maks (Net)", "-${BeiPricing.formatIdr(plan.maxLossNetIdr)}", valueColor = CoralBearish)
                    CalcRow("Estimasi Untung TP1 (Net)", BeiPricing.formatIdr(plan.targetProfitNetIdr), valueColor = EmeraldBullish)
                    CalcRow("Risk : Reward Net", String.format(Locale.US, "1 : %.2f", plan.riskRewardRatio))
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Status Pencatatan Portofolio",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = orderStatus == "OPEN",
                        onClick = { orderStatus = "OPEN" },
                        shape = CircleShape,
                        label = {
                            Text(
                                text = "Antrean Order (OPEN)",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElevatedNavy,
                            selectedLabelColor = WarmAmber
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = orderStatus == "OPEN",
                            borderColor = HairlineBorder,
                            selectedBorderColor = WarmAmber.copy(alpha = 0.65f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("lot_status_open_chip")
                    )
                    FilterChip(
                        selected = orderStatus == "MATCHED",
                        onClick = { orderStatus = "MATCHED" },
                        shape = CircleShape,
                        label = {
                            Text(
                                text = "Sudah Match (HOLD)",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElevatedNavy,
                            selectedLabelColor = EmeraldBullish
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = orderStatus == "MATCHED",
                            borderColor = HairlineBorder,
                            selectedBorderColor = EmeraldBullish.copy(alpha = 0.65f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("lot_status_hold_chip")
                    )
                }
            }

            if (orderStatus == "OPEN") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Masa Berlaku Antrean",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = orderValidity == "DAY",
                            onClick = { orderValidity = "DAY" },
                            shape = CircleShape,
                            label = { Text("DAY (Hari Ini)", style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElevatedNavy,
                                selectedLabelColor = ElectricCyan
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                        FilterChip(
                            selected = orderValidity == "GTC",
                            onClick = { orderValidity = "GTC" },
                            shape = CircleShape,
                            label = { Text("GTC (5 Hari)", style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElevatedNavy,
                                selectedLabelColor = ElectricCyan
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }
            }

            val isHoldMode = orderStatus == "MATCHED"
            Button(
                onClick = {
                    val effectiveValidity = if (isHoldMode) "MATCHED" else orderValidity
                    if (onSavePositionWithStatus != null) {
                        onSavePositionWithStatus(
                            plan.recommendedLots,
                            plan.roundedEntry,
                            plan.roundedStopLoss,
                            plan.roundedTp1,
                            effectiveValidity,
                            orderStatus
                        )
                    } else {
                        onSaveOrderToPortfolio(
                            plan.recommendedLots,
                            plan.roundedEntry,
                            plan.roundedStopLoss,
                            plan.roundedTp1,
                            effectiveValidity
                        )
                    }
                    onDismiss()
                },
                enabled = plan.recommendedLots > 0 && plan.validationError == null,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isHoldMode) EmeraldBullish else ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("save_lot_plan_button")
            ) {
                Text(
                    text = if (isHoldMode) "Simpan Posisi Sudah Match (HOLD)" else "Simpan ke Antrean Order (OPEN)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CalcRow(
    label: String,
    value: String,
    valueColor: Color = TextPrimary
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MetricValueStyle,
            color = valueColor,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
