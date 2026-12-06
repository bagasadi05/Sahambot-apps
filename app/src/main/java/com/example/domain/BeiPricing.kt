package com.example.domain

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

enum class BeiRoundingMode {
    NEAREST,
    FLOOR,
    CEIL
}

enum class ScalingStrategy {
    SCALING_40_60,
    SINGLE_BULLET,
    INSUFFICIENT_CAPITAL
}

data class LotPlanResult(
    val roundedEntry: Double,
    val roundedStopLoss: Double,
    val roundedTp1: Double,
    val bepPrice: Double,
    val recommendedLots: Int,
    val affordableLots: Int,
    val riskBasedLots: Int,
    val tranche1Lots: Int,
    val tranche2Lots: Int,
    val strategy: ScalingStrategy,
    val grossCapitalUsedIdr: Double,
    val buyFeeIdr: Double,
    val totalCashRequiredIdr: Double,
    val maxLossNetIdr: Double,
    val targetProfitNetIdr: Double,
    val riskRewardRatio: Double,
    val arbGapRisk: Boolean,
    val validationError: String? = null
)

object BeiPricing {
    const val SHARES_PER_LOT = 100
    const val BUY_FEE_RATE = 0.0015 // 0.15%
    const val SELL_FEE_RATE = 0.0025 // 0.25%
    const val BEP_BUFFER_RATE = 0.0040 // +0.40%
    const val ARB_FCA_LIMIT_PCT = 10.0
    const val ARB_REGULAR_LIMIT_PCT = 15.0  // ARB asimetris BEI flat 15% (berlaku 8 Apr 2025)
    const val ARA_LOW_TIER_PCT = 35.0       // Rp50 - Rp200
    const val ARA_MID_TIER_PCT = 25.0       // >Rp200 - Rp5.000
    const val ARA_HIGH_TIER_PCT = 20.0      // >Rp5.000
    const val ARB_LOW_TIER_PCT = ARB_REGULAR_LIMIT_PCT
    const val ARB_MID_TIER_PCT = ARB_REGULAR_LIMIT_PCT
    const val ARB_HIGH_TIER_PCT = ARB_REGULAR_LIMIT_PCT

    /**
     * Peraturan II-A BEI price tick fractions:
     * < 200 -> 1
     * 200 .. 499 -> 2
     * 500 .. 1999 -> 5
     * 2000 .. 4999 -> 10
     * >= 5000 -> 25
     */
    fun fractionForPrice(price: Double): Int {
        return when {
            price < 200.0 -> 1
            price < 500.0 -> 2
            price < 2000.0 -> 5
            price < 5000.0 -> 10
            else -> 25
        }
    }

    fun roundToBeiFraction(
        price: Double,
        mode: BeiRoundingMode = BeiRoundingMode.NEAREST
    ): Double {
        if (!price.isFinite() || price <= 0.0) return 0.0
        val tick = fractionForPrice(price).toDouble()
        val ratio = price / tick
        val ticks = when (mode) {
            BeiRoundingMode.NEAREST -> ratio.roundToLong()
            BeiRoundingMode.FLOOR -> floor(ratio).toLong()
            BeiRoundingMode.CEIL -> ceil(ratio).toLong()
        }
        return (ticks.coerceAtLeast(1L) * tick)
    }

    fun calculateBepPrice(entryPrice: Double): Double {
        if (!entryPrice.isFinite() || entryPrice <= 0.0) return 0.0
        val exactBep = entryPrice * (1.0 + BUY_FEE_RATE) / (1.0 - SELL_FEE_RATE)
        return roundToBeiFraction(exactBep, BeiRoundingMode.CEIL)
    }

    fun isFcaBoard(board: String?): Boolean {
        val norm = board?.trim()?.lowercase().orEmpty()
        return norm.contains("fca") || norm.contains("ppk") || norm.contains("khusus") || norm.contains("pemantauan")
    }

    /**
     * Aturan ARA BEI & Papan Pemantauan Khusus (FCA/PPK 10%):
     * - FCA/PPK (Pemantauan Khusus): 10%
     * - Harga <= Rp200: 35%
     * - Harga > Rp200 .. Rp5.000: 25%
     * - Harga > Rp5.000: 20%
     */
    fun araLimitPctForPrice(price: Double, isFca: Boolean = false): Double {
        if (isFca) return ARB_FCA_LIMIT_PCT
        if (!price.isFinite() || price <= 0.0) return ARA_MID_TIER_PCT
        return when {
            price <= 200.0 -> ARA_LOW_TIER_PCT
            price <= 5000.0 -> ARA_MID_TIER_PCT
            else -> ARA_HIGH_TIER_PCT
        }
    }

    /**
     * Aturan ARB Asimetris BEI (berlaku 8 April 2025) & Papan Pemantauan Khusus (FCA/PPK 10%):
     * - FCA/PPK (Pemantauan Khusus): 10%
     * - Papan Reguler (seluruh fraksi harga): 15% flat
     */
    fun arbLimitPctForPrice(price: Double, isFca: Boolean = false): Double {
        return if (isFca) ARB_FCA_LIMIT_PCT else ARB_REGULAR_LIMIT_PCT
    }

    /**
     * Flags ARB Gap Risk when SL distance reaches >= 75% of the applicable BEI ARB limit
     * (e.g. >= 7.5% on FCA 10% board, >= 15% on >Rp5.000 board, >= 18.75% on Rp201-5.000).
     */
    fun isArbGapRisk(entryPrice: Double, stopLoss: Double, isFca: Boolean = false): Boolean {
        if (!entryPrice.isFinite() || !stopLoss.isFinite() || entryPrice <= 0.0) return false
        val slDistPct = ((entryPrice - stopLoss) / entryPrice) * 100.0
        val arbLimit = arbLimitPctForPrice(entryPrice, isFca)
        return slDistPct >= (arbLimit * 0.75)
    }

    /**
     * Net-of-fee Risk:Reward ratio accounting for BEI 0.15% buy fee + 0.25% sell fee.
     */
    fun calculateNetRiskReward(entryPrice: Double, stopLoss: Double, tp1: Double): Double {
        if (!entryPrice.isFinite() || !stopLoss.isFinite() || !tp1.isFinite()) return 0.0
        if (entryPrice <= 0.0 || stopLoss >= entryPrice || tp1 <= entryPrice) return 0.0
        val buyCost = entryPrice * (1.0 + BUY_FEE_RATE)
        val slProceeds = stopLoss * (1.0 - SELL_FEE_RATE)
        val tpProceeds = tp1 * (1.0 - SELL_FEE_RATE)
        val risk = buyCost - slProceeds
        val reward = tpProceeds - buyCost
        return if (risk > 0.0 && reward > 0.0) reward / risk else 0.0
    }

    fun calculateLotPlan(
        capitalIdr: Double,
        maxRiskPct: Double,
        rawEntry: Double,
        rawStopLoss: Double,
        rawTp1: Double,
        isFca: Boolean = false
    ): LotPlanResult {
        if (!capitalIdr.isFinite() || !maxRiskPct.isFinite() ||
            !rawEntry.isFinite() || !rawStopLoss.isFinite() || !rawTp1.isFinite()
        ) {
            return LotPlanResult(
                roundedEntry = 0.0,
                roundedStopLoss = 0.0,
                roundedTp1 = 0.0,
                bepPrice = 0.0,
                recommendedLots = 0,
                affordableLots = 0,
                riskBasedLots = 0,
                tranche1Lots = 0,
                tranche2Lots = 0,
                strategy = ScalingStrategy.INSUFFICIENT_CAPITAL,
                grossCapitalUsedIdr = 0.0,
                buyFeeIdr = 0.0,
                totalCashRequiredIdr = 0.0,
                maxLossNetIdr = 0.0,
                targetProfitNetIdr = 0.0,
                riskRewardRatio = 0.0,
                arbGapRisk = false,
                validationError = "Input kalkulator lot harus berupa angka valid"
            )
        }

        val entry = roundToBeiFraction(rawEntry, BeiRoundingMode.NEAREST)
        val stopLoss = roundToBeiFraction(rawStopLoss, BeiRoundingMode.FLOOR)
        val tp1 = roundToBeiFraction(rawTp1, BeiRoundingMode.CEIL)
        val bep = calculateBepPrice(entry)

        if (capitalIdr <= 0.0 || maxRiskPct <= 0.0 || entry <= 0.0 || rawStopLoss <= 0.0 || stopLoss <= 0.0) {
            return LotPlanResult(
                roundedEntry = entry,
                roundedStopLoss = stopLoss,
                roundedTp1 = tp1,
                bepPrice = bep,
                recommendedLots = 0,
                affordableLots = 0,
                riskBasedLots = 0,
                tranche1Lots = 0,
                tranche2Lots = 0,
                strategy = ScalingStrategy.INSUFFICIENT_CAPITAL,
                grossCapitalUsedIdr = 0.0,
                buyFeeIdr = 0.0,
                totalCashRequiredIdr = 0.0,
                maxLossNetIdr = 0.0,
                targetProfitNetIdr = 0.0,
                riskRewardRatio = 0.0,
                arbGapRisk = false,
                validationError = "Modal, risiko, harga entry, dan Stop Loss harus lebih dari 0"
            )
        }

        if (stopLoss >= entry) {
            return LotPlanResult(
                roundedEntry = entry,
                roundedStopLoss = stopLoss,
                roundedTp1 = tp1,
                bepPrice = bep,
                recommendedLots = 0,
                affordableLots = 0,
                riskBasedLots = 0,
                tranche1Lots = 0,
                tranche2Lots = 0,
                strategy = ScalingStrategy.INSUFFICIENT_CAPITAL,
                grossCapitalUsedIdr = 0.0,
                buyFeeIdr = 0.0,
                totalCashRequiredIdr = 0.0,
                maxLossNetIdr = 0.0,
                targetProfitNetIdr = 0.0,
                riskRewardRatio = 0.0,
                arbGapRisk = false,
                validationError = "Stop Loss harus di bawah harga Entry"
            )
        }

        val costPerLotWithFee = entry * SHARES_PER_LOT * (1.0 + BUY_FEE_RATE)
        val affordableLots = floor(capitalIdr / costPerLotWithFee).toInt().coerceAtLeast(0)

        val maxRiskIdr = capitalIdr * (maxRiskPct / 100.0)
        val lossPerShareNet = (entry * (1.0 + BUY_FEE_RATE)) - (stopLoss * (1.0 - SELL_FEE_RATE))
        val lossPerLotNet = (lossPerShareNet * SHARES_PER_LOT).coerceAtLeast(1.0)
        val riskBasedLots = floor(maxRiskIdr / lossPerLotNet).toInt().coerceAtLeast(0)

        val recommendedLots = when {
            affordableLots <= 0 -> 0
            riskBasedLots <= 0 -> 1.coerceAtMost(affordableLots)
            else -> minOf(affordableLots, riskBasedLots)
        }

        val strategy = when {
            recommendedLots <= 0 -> ScalingStrategy.INSUFFICIENT_CAPITAL
            recommendedLots == 1 -> ScalingStrategy.SINGLE_BULLET
            else -> ScalingStrategy.SCALING_40_60
        }

        val tranche1 = when (strategy) {
            ScalingStrategy.SCALING_40_60 -> floor(recommendedLots * 0.4).toInt().coerceAtLeast(1)
            ScalingStrategy.SINGLE_BULLET -> 1
            ScalingStrategy.INSUFFICIENT_CAPITAL -> 0
        }
        val tranche2 = (recommendedLots - tranche1).coerceAtLeast(0)

        val shares = recommendedLots * SHARES_PER_LOT
        val grossCapital = shares * entry
        val buyFee = grossCapital * BUY_FEE_RATE
        val totalCash = grossCapital + buyFee

        val slProceedsNet = shares * stopLoss * (1.0 - SELL_FEE_RATE)
        val maxLossNet = (totalCash - slProceedsNet).coerceAtLeast(0.0)

        val tpProceedsNet = shares * tp1 * (1.0 - SELL_FEE_RATE)
        val targetProfitNet = tpProceedsNet - totalCash

        val rr = if (maxLossNet > 0.0 && targetProfitNet > 0.0) {
            targetProfitNet / maxLossNet
        } else 0.0

        val validationMessage = when {
            affordableLots == 0 -> "Modal tidak cukup untuk minimal 1 lot"
            riskBasedLots == 0 ->
                "Risiko 1 lot (${formatIdr(maxLossNet)}) melebihi batas risiko ${formatPercent(maxRiskPct, signed = false)} modal (${formatIdr(maxRiskIdr)})"
            else -> null
        }

        return LotPlanResult(
            roundedEntry = entry,
            roundedStopLoss = stopLoss,
            roundedTp1 = tp1,
            bepPrice = bep,
            recommendedLots = recommendedLots,
            affordableLots = affordableLots,
            riskBasedLots = riskBasedLots,
            tranche1Lots = tranche1,
            tranche2Lots = tranche2,
            strategy = strategy,
            grossCapitalUsedIdr = grossCapital,
            buyFeeIdr = buyFee,
            totalCashRequiredIdr = totalCash,
            maxLossNetIdr = maxLossNet,
            targetProfitNetIdr = targetProfitNet,
            riskRewardRatio = rr,
            arbGapRisk = isArbGapRisk(entry, stopLoss, isFca),
            validationError = validationMessage
        )
    }

    fun calculateMatchedNetPnl(lots: Int, entryPrice: Double, currentPrice: Double): Pair<Double, Double> {
        if (lots <= 0 || !entryPrice.isFinite() || !currentPrice.isFinite() || entryPrice <= 0.0 || currentPrice <= 0.0) {
            return 0.0 to 0.0
        }
        val shares = lots.toDouble() * SHARES_PER_LOT
        val totalCost = shares * entryPrice * (1.0 + BUY_FEE_RATE)
        val netValue = shares * currentPrice * (1.0 - SELL_FEE_RATE)
        val pnlIdr = netValue - totalCost
        val pnlPct = if (totalCost > 0.0) (pnlIdr / totalCost) * 100.0 else 0.0
        return if (pnlIdr.isFinite() && pnlPct.isFinite()) pnlIdr to pnlPct else 0.0 to 0.0
    }

    fun currentWibDateIso(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        return sdf.format(Date())
    }

    fun isDayOrderExpired(orderDateIso: String, todayWibIso: String = currentWibDateIso()): Boolean {
        val cleanOrder = orderDateIso.trim().take(10)
        val cleanToday = todayWibIso.trim().take(10)
        if (cleanOrder.length != 10 || cleanToday.length != 10) return false
        return cleanOrder < cleanToday
    }

    fun formatIdr(amount: Double?): String {
        if (amount == null || !amount.isFinite()) return "n/a"
        val nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID"))
        nf.maximumFractionDigits = 0
        val absStr = nf.format(kotlin.math.abs(amount).roundToLong())
        return if (amount < 0) "-Rp$absStr" else "Rp$absStr"
    }

    fun formatPriceIdr(price: Double?): String {
        if (price == null || !price.isFinite()) return "n/a"
        val nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID"))
        nf.maximumFractionDigits = if (price % 1.0 == 0.0) 0 else 2
        return "Rp${nf.format(price)}"
    }

    fun formatPercent(pct: Double?, signed: Boolean = true): String {
        if (pct == null || !pct.isFinite()) return "n/a"
        val prefix = if (signed && pct > 0.0) "+" else ""
        return String.format(Locale.US, "%s%.2f%%", prefix, pct)
    }

    fun formatDecimal(value: Double?, suffix: String = ""): String {
        if (value == null || !value.isFinite()) return "n/a"
        return String.format(Locale.US, "%.2f%s", value, suffix)
    }
}
