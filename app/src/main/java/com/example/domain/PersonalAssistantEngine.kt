package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.local.PortfolioPositionEntity
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import java.util.Locale
import kotlin.math.floor

enum class AssistantAction(
    val labelId: String,
    val shortBadge: String,
    val isUrgent: Boolean
) {
    BELI("BELI SEKARANG", "BELI", false),
    BELI_TAKTIS("BELI TAKTIS", "TAKTIS", false),
    JUAL_CUT_LOSS("JUAL — CUT LOSS", "CUT LOSS", true),
    JUAL_AMBIL_PROFIT("JUAL — AMBIL PROFIT", "AMBIL PROFIT", true),
    TAHAN_NAIKKAN_SL("TAHAN — NAIKKAN SL", "NAIKKAN SL", true),
    TAHAN_PANTAU("TAHAN & PANTAU", "TAHAN", false),
    TAHAN_TUNGGU("TUNGGU KONFIRMASI", "TUNGGU", false),
    HINDARI("HINDARI", "HINDARI", false)
}

@Immutable
data class AssistantOverlayWarning(
    val level: Int,
    val severity: String,
    val category: String,
    val title: String,
    val explanation: String
)

@Immutable
data class AssistantStockDirective(
    val ticker: String,
    val action: AssistantAction,
    val hasOpenPosition: Boolean,
    val headline: String,
    val actionSteps: List<String>,
    val reasons: List<String>,
    val recommendedLots: Int? = null,
    val entryPriceIdr: Double? = null,
    val stopLossIdr: Double? = null,
    val takeProfit1Idr: Double? = null,
    val trailingStopIdr: Double? = null,
    val sellLotsSuggested: Int? = null,
    val positionLots: Int? = null,
    val positionAvgEntryIdr: Double? = null,
    val unrealizedPnlPct: Double? = null,
    val unrealizedPnlIdr: Double? = null,
    val originalVerdict: String? = null,
    val overlayWarnings: List<AssistantOverlayWarning> = emptyList(),
    val overlayShadowMode: Boolean = true,
    val entryZoneLowIdr: Double? = null,
    val entryZoneHighIdr: Double? = null,
    val priceVsVwap20Pct: Double? = null,
    val isChasingWarning: Boolean = false,
    val structuralInvalidationIdr: Double? = null,
    val entryRefinementNote: String? = null,
    val rs60dVsIhsgPct: Double? = null,
    val rs20dVsSectorPct: Double? = null,
    val rs60dVsSectorPct: Double? = null,
    val portfolioGuardSummary: String? = null,
    val setupCalibrationSummary: String? = null,
    val shadowModeAdvisoryNote: String? = null
)

@Immutable
data class DailyActionItem(
    val ticker: String,
    val name: String,
    val action: AssistantAction,
    val headline: String,
    val detailLine: String,
    val priority: Int,
    val unrealizedPnlPct: Double? = null,
    val powerScore: Int? = null
)

@Immutable
data class DailyActionPlan(
    val regimeLabel: String,
    val isRiskOff: Boolean,
    val summaryHeadline: String,
    val portfolioActions: List<DailyActionItem>,
    val buyOpportunities: List<DailyActionItem>,
    val heldPositionsCount: Int = 0
) {
    val hasAnyAction: Boolean
        get() = portfolioActions.isNotEmpty() || buyOpportunities.isNotEmpty()

    companion object {
        val EMPTY = DailyActionPlan(
            regimeLabel = "NETRAL",
            isRiskOff = false,
            summaryHeadline = "Belum ada aksi mendesak hari ini.",
            portfolioActions = emptyList(),
            buyOpportunities = emptyList(),
            heldPositionsCount = 0
        )
    }
}

object PersonalAssistantEngine {

    private const val DEFAULT_CAPITAL_IDR = 2_500_000.0
    private const val DEFAULT_RISK_PCT = 1.0
    private const val MAX_BUY_OPPORTUNITIES = 5
    private const val TRAILING_PROFIT_TRIGGER_PCT = 3.0
    private const val NO_AVG_DOWN_WARNING_PCT = -3.0
    const val CHASING_VWAP20_THRESHOLD_PCT = 5.0

    private data class EntryRefinementSnapshot(
        val entryZoneLowIdr: Double? = null,
        val entryZoneHighIdr: Double? = null,
        val priceVsVwap20Pct: Double? = null,
        val isChasingWarning: Boolean = false,
        val structuralInvalidationIdr: Double? = null,
        val entryRefinementNote: String? = null
    )

    private fun computeEntryRefinement(
        detail: StockDetailResponse,
        currentPrice: Double,
        isFca: Boolean
    ): EntryRefinementSnapshot {
        val ma20 = detail.levels?.entryPullbackMa20?.takeIf { it.isFinite() && it > 0.0 }
        val vwap20 = detail.bandarmologi?.vwap20?.takeIf { it.isFinite() && it > 0.0 }

        val (zoneLow, zoneHigh) = when {
            ma20 != null && vwap20 != null -> {
                val low = BeiPricing.roundToBeiFraction(minOf(ma20, vwap20), BeiRoundingMode.FLOOR).takeIf { it > 0.0 }
                val high = BeiPricing.roundToBeiFraction(maxOf(ma20, vwap20), BeiRoundingMode.CEIL).takeIf { it > 0.0 }
                low to high
            }
            ma20 != null -> {
                val low = BeiPricing.roundToBeiFraction(ma20, BeiRoundingMode.FLOOR).takeIf { it > 0.0 }
                val high = BeiPricing.roundToBeiFraction(ma20, BeiRoundingMode.CEIL).takeIf { it > 0.0 }
                low to high
            }
            vwap20 != null -> {
                val low = BeiPricing.roundToBeiFraction(vwap20, BeiRoundingMode.FLOOR).takeIf { it > 0.0 }
                val high = BeiPricing.roundToBeiFraction(vwap20, BeiRoundingMode.CEIL).takeIf { it > 0.0 }
                low to high
            }
            else -> null to null
        }

        val priceVsVwap = when {
            currentPrice.isFinite() && currentPrice > 0.0 && vwap20 != null && vwap20 > 0.0 ->
                ((currentPrice - vwap20) / vwap20) * 100.0
            else -> detail.bandarmologi?.priceVsVwapPct?.takeIf { it.isFinite() }
        }
        val isChasing = priceVsVwap != null && priceVsVwap > CHASING_VWAP20_THRESHOLD_PCT

        val swingSupport = detail.levels?.swingSupport?.takeIf { it.isFinite() && it > 0.0 }
        val vwap60 = detail.bandarmologi?.vwap60?.takeIf { it.isFinite() && it > 0.0 }
        val structuralBase = listOfNotNull(swingSupport, vwap60).minOrNull()
        val structuralInvalidation = structuralBase?.let { base ->
            val tick = BeiPricing.fractionForPrice(base).toDouble()
            val belowSupport = (base - tick).coerceAtLeast(1.0)
            BeiPricing.roundToBeiFraction(belowSupport, BeiRoundingMode.FLOOR).takeIf { it > 0.0 }
        }

        val sl1xAtr = detail.levels?.sl1xAtr?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.FLOOR) }
        val refEntry = zoneHigh ?: currentPrice.takeIf { it.isFinite() && it > 0.0 }
        val structuralArbGap = refEntry != null && structuralInvalidation != null &&
            BeiPricing.isArbGapRisk(refEntry, structuralInvalidation, isFca)

        val noteParts = mutableListOf<String>()
        if (isChasing && priceVsVwap != null) {
            val pctText = String.format(Locale.US, "%.1f", priceVsVwap)
            noteParts += "Harga +$pctText% di atas VWAP20 (chasing) — tunggu pullback ke zona entry."
        } else if (zoneLow != null && zoneHigh != null) {
            noteParts += "Zona entry ideal ${BeiPricing.formatPriceIdr(zoneLow)}–${BeiPricing.formatPriceIdr(zoneHigh)} (MA20–VWAP20)."
        }

        if (structuralInvalidation != null) {
            val slComp = when {
                structuralArbGap -> "Invalidasi struktural ${BeiPricing.formatPriceIdr(structuralInvalidation)} berisiko ARB Gap — prioritaskan SL ketat."
                sl1xAtr != null && structuralInvalidation < sl1xAtr ->
                    "Invalidasi struktural ${BeiPricing.formatPriceIdr(structuralInvalidation)} lebih dalam dari SL 1xATR (${BeiPricing.formatPriceIdr(sl1xAtr)})."
                sl1xAtr != null && structuralInvalidation > sl1xAtr ->
                    "Invalidasi struktural ${BeiPricing.formatPriceIdr(structuralInvalidation)} lebih ketat dari SL 1xATR (${BeiPricing.formatPriceIdr(sl1xAtr)})."
                else -> "Invalidasi struktural di ${BeiPricing.formatPriceIdr(structuralInvalidation)} (1 tick di bawah min support/VWAP60)."
            }
            noteParts += slComp
        }

        return EntryRefinementSnapshot(
            entryZoneLowIdr = zoneLow,
            entryZoneHighIdr = zoneHigh,
            priceVsVwap20Pct = priceVsVwap,
            isChasingWarning = isChasing,
            structuralInvalidationIdr = structuralInvalidation,
            entryRefinementNote = noteParts.takeIf { it.isNotEmpty() }?.joinToString(" ")
        )
    }

    fun aggregatePositionsForTicker(
        positions: List<PortfolioPositionEntity>,
        ticker: String
    ): PortfolioPositionEntity? {
        val normTicker = normalizeTicker(ticker)
        if (normTicker.isEmpty()) return null

        val matched = positions.filter { pos ->
            pos.status.equals("MATCHED", ignoreCase = true) &&
                pos.lots > 0 &&
                pos.entryPrice.isFinite() &&
                pos.entryPrice > 0.0 &&
                normalizeTicker(pos.ticker) == normTicker
        }
        if (matched.isEmpty()) return null
        if (matched.size == 1) return matched.first()

        val totalLots = matched.sumOf { it.lots }
        if (totalLots <= 0) return null

        val weightedEntry = matched.sumOf { it.lots.toDouble() * it.entryPrice } / totalLots.toDouble()
        if (!weightedEntry.isFinite() || weightedEntry <= 0.0) return null

        val effectiveSl = matched
            .mapNotNull { it.stopLoss.takeIf { sl -> sl.isFinite() && sl > 0.0 } }
            .maxOrNull() ?: 0.0
        val effectiveTp1 = matched
            .mapNotNull { it.takeProfit1.takeIf { tp -> tp.isFinite() && tp > 0.0 } }
            .minOrNull() ?: 0.0
        val latestLastPrice = matched
            .sortedByDescending { it.createdAt }
            .firstNotNullOfOrNull { it.lastPrice?.takeIf { p -> p.isFinite() && p > 0.0 } }

        val first = matched.first()
        return first.copy(
            ticker = normTicker,
            lots = totalLots,
            entryPrice = weightedEntry,
            stopLoss = effectiveSl,
            takeProfit1 = effectiveTp1,
            lastPrice = latestLastPrice,
            notes = "Gabungan ${matched.size} tranche"
        )
    }

    fun evaluateStockDirective(
        detail: StockDetailResponse,
        openPositions: List<PortfolioPositionEntity>,
        tacticalCandidate: TacticalCandidate? = null,
        capitalIdr: Double = DEFAULT_CAPITAL_IDR,
        riskPerTradePct: Double = DEFAULT_RISK_PCT,
        regime: RegimeResponse? = null,
        bandarOverlay: BandarOverlayResult? = null,
        forensicReport: ForensicQualityReport? = null,
        liquidityGuard: LiquidityGuardResult? = null,
        shadowMode: Boolean = true,
        sectorRegime: SectorRegimeSummary? = null,
        eventCalendarRisk: EventCalendarRiskResult? = null,
        stockRelativeStrength: StockRelativeStrengthResult? = null,
        portfolioGuard: PreTradePortfolioGuardResult? = null,
        setupCalibration: SetupCalibrationBucket? = null,
        isEnforcementUnlocked: Boolean = false
    ): AssistantStockDirective = evaluateStockDirective(
        detail = detail,
        openPosition = aggregatePositionsForTicker(openPositions, detail.ticker),
        tacticalCandidate = tacticalCandidate,
        capitalIdr = capitalIdr,
        riskPerTradePct = riskPerTradePct,
        regime = regime,
        bandarOverlay = bandarOverlay,
        forensicReport = forensicReport,
        liquidityGuard = liquidityGuard,
        shadowMode = shadowMode,
        sectorRegime = sectorRegime,
        eventCalendarRisk = eventCalendarRisk,
        stockRelativeStrength = stockRelativeStrength,
        portfolioGuard = portfolioGuard,
        setupCalibration = setupCalibration,
        isEnforcementUnlocked = isEnforcementUnlocked
    )

    fun evaluateStockDirective(
        detail: StockDetailResponse,
        openPosition: PortfolioPositionEntity?,
        tacticalCandidate: TacticalCandidate? = null,
        capitalIdr: Double = DEFAULT_CAPITAL_IDR,
        riskPerTradePct: Double = DEFAULT_RISK_PCT,
        regime: RegimeResponse? = null,
        bandarOverlay: BandarOverlayResult? = null,
        forensicReport: ForensicQualityReport? = null,
        liquidityGuard: LiquidityGuardResult? = null,
        shadowMode: Boolean = true,
        sectorRegime: SectorRegimeSummary? = null,
        eventCalendarRisk: EventCalendarRiskResult? = null,
        stockRelativeStrength: StockRelativeStrengthResult? = null,
        portfolioGuard: PreTradePortfolioGuardResult? = null,
        setupCalibration: SetupCalibrationBucket? = null,
        isEnforcementUnlocked: Boolean = false
    ): AssistantStockDirective {
        val ticker = normalizeTicker(detail.ticker).ifEmpty { detail.ticker.trim().uppercase() }
        val originalVerdict = detail.cek?.verdict
        val vetoCapped = detail.powerScore?.vetoCapped == true
        val vetoReasons = detail.powerScore?.vetoReasons
            .orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val nonRegimeFatalVeto = hasNonRegimeFatalVeto(vetoCapped, vetoReasons)
        val regimeOnlyVeto = isRegimeOnlyVeto(vetoCapped, vetoReasons)
        val nonRegimeVetoReasons = vetoReasons.filterNot { TacticalCandidateEvaluator.isRegimeVetoReason(it) }
        val verdictAvoid = isAvoidVerdict(originalVerdict)
        val verdictBuy = isRegularBuyVerdict(originalVerdict) && !verdictAvoid
        val isFca = BeiPricing.isFcaBoard(detail.board)

        val currentPrice = detail.price?.takeIf { it.isFinite() && it > 0.0 }
            ?: detail.candles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: openPosition?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: openPosition?.entryPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0

        val isHolding = openPosition != null &&
            openPosition.status.equals("MATCHED", ignoreCase = true) &&
            openPosition.lots > 0 &&
            openPosition.entryPrice.isFinite() &&
            openPosition.entryPrice > 0.0

        val entryRefinement = computeEntryRefinement(
            detail = detail,
            currentPrice = currentPrice,
            isFca = isFca
        )

        val overlayWarnings = buildOverlayWarnings(
            bandarOverlay = bandarOverlay,
            forensicReport = forensicReport,
            liquidityGuard = liquidityGuard,
            sectorRegime = sectorRegime,
            eventCalendarRisk = eventCalendarRisk,
            priceVsVwap20Pct = entryRefinement.priceVsVwap20Pct,
            portfolioGuard = portfolioGuard
        )

        val baseDirective = if (isHolding) {
            evaluateHoldingBranch(
                ticker = ticker,
                detail = detail,
                position = openPosition!!,
                currentPrice = currentPrice,
                originalVerdict = originalVerdict,
                verdictAvoid = verdictAvoid,
                nonRegimeFatalVeto = nonRegimeFatalVeto,
                regimeOnlyVeto = regimeOnlyVeto,
                nonRegimeVetoReasons = nonRegimeVetoReasons,
                vetoReasons = vetoReasons
            )
        } else {
            evaluateNonHoldingBranch(
                ticker = ticker,
                detail = detail,
                tacticalCandidate = tacticalCandidate,
                capitalIdr = capitalIdr,
                riskPerTradePct = riskPerTradePct,
                regime = regime,
                currentPrice = currentPrice,
                originalVerdict = originalVerdict,
                verdictBuy = verdictBuy,
                verdictAvoid = verdictAvoid,
                vetoCapped = vetoCapped,
                nonRegimeFatalVeto = nonRegimeFatalVeto,
                regimeOnlyVeto = regimeOnlyVeto,
                nonRegimeVetoReasons = nonRegimeVetoReasons,
                vetoReasons = vetoReasons,
                isFca = isFca
            )
        }

        val setupCalibrationSummary = formatSetupCalibrationSummary(setupCalibration)
        val portfolioGuardSummary = portfolioGuard?.summaryLine

        // Enforcement gate (v23.3): ONLY when shadowMode == false && isEnforcementUnlocked == true (N >= 30)
        // may defensive sizing reduction apply on Level 1/3/5 warnings. Never increases lot size or mutates verdict.
        val enforcementActive = !shadowMode && isEnforcementUnlocked
        var effectiveLots = baseDirective.recommendedLots
        var advisoryNote: String? = null

        val isBuyDirective = !isHolding &&
            (baseDirective.action == AssistantAction.BELI || baseDirective.action == AssistantAction.BELI_TAKTIS)
        val defensiveWarnings = overlayWarnings.filter { it.level == 1 || it.level == 3 || it.level == 5 }

        if (enforcementActive) {
            val origLots = baseDirective.recommendedLots ?: 0
            if (isBuyDirective && origLots > 0 && defensiveWarnings.isNotEmpty()) {
                val hasLevel1Critical = defensiveWarnings.any { it.level == 1 && it.severity.equals("CRITICAL", ignoreCase = true) }
                val reducedLots = if (hasLevel1Critical) {
                    floor(origLots * 0.5).toInt().coerceIn(0, origLots)
                } else if (origLots >= 2) {
                    floor(origLots * 0.5).toInt().coerceIn(1, origLots)
                } else {
                    origLots
                }
                effectiveLots = reducedLots
                val levelsText = defensiveWarnings.map { it.level }.distinct().sorted().joinToString("/")
                advisoryNote = if (reducedLots < origLots) {
                    "Enforcement aktif (N >= ${SetupCalibrationEngine.MIN_COUNTERFACTUAL_N}): ukuran lot dipangkas defensif dari $origLots lot ke $reducedLots lot karena peringatan risiko Level $levelsText."
                } else {
                    "Enforcement aktif (N >= ${SetupCalibrationEngine.MIN_COUNTERFACTUAL_N}): peringatan risiko Level $levelsText terdeteksi pada posisi minimum 1 lot."
                }
            }
        } else if (overlayWarnings.isNotEmpty()) {
            advisoryNote = if (shadowMode) {
                "Shadow Mode aktif: peringatan overlay bersifat informatif tanpa mengubah verdict atau ukuran lot v1."
            } else {
                "Mode advisory aktif: butuh minimal ${SetupCalibrationEngine.MIN_COUNTERFACTUAL_N} observasi counterfactual sebelum pemangkasan lot otomatis dibuka."
            }
        }

        return baseDirective.copy(
            recommendedLots = effectiveLots,
            overlayWarnings = overlayWarnings,
            overlayShadowMode = shadowMode,
            entryZoneLowIdr = entryRefinement.entryZoneLowIdr,
            entryZoneHighIdr = entryRefinement.entryZoneHighIdr,
            priceVsVwap20Pct = entryRefinement.priceVsVwap20Pct,
            isChasingWarning = entryRefinement.isChasingWarning,
            structuralInvalidationIdr = entryRefinement.structuralInvalidationIdr,
            entryRefinementNote = entryRefinement.entryRefinementNote,
            rs60dVsIhsgPct = stockRelativeStrength?.rs60dVsIhsgPct,
            rs20dVsSectorPct = stockRelativeStrength?.rs20dVsSectorPct,
            rs60dVsSectorPct = stockRelativeStrength?.rs60dVsSectorPct,
            portfolioGuardSummary = portfolioGuardSummary,
            setupCalibrationSummary = setupCalibrationSummary,
            shadowModeAdvisoryNote = advisoryNote
        )
    }

    /**
     * Builds deterministic v23.1 overlay warnings ordered by Master Plan Section 5.1 hierarchy:
     * Level 1 (Liquidity/Safety CRITICAL/CAUTION) -> Level 3 (Bandar HIGH/MEDIUM) -> Level 4 (Forensic MEDIUM).
     * Capped at top 3 warnings so PersonalAssistantDirectiveCard stays focused and readable.
     */
    fun buildOverlayWarnings(
        bandarOverlay: BandarOverlayResult? = null,
        forensicReport: ForensicQualityReport? = null,
        liquidityGuard: LiquidityGuardResult? = null,
        sectorRegime: SectorRegimeSummary? = null,
        eventCalendarRisk: EventCalendarRiskResult? = null,
        priceVsVwap20Pct: Double? = null,
        portfolioGuard: PreTradePortfolioGuardResult? = null
    ): List<AssistantOverlayWarning> {
        val list = mutableListOf<AssistantOverlayWarning>()

        // Level 1: Hard Tradeability & Safety (Liquidity / FCA / UMA / ARB Gap)
        if (liquidityGuard != null) {
            when (liquidityGuard.severity) {
                LiquiditySeverity.CRITICAL -> {
                    list += AssistantOverlayWarning(
                        level = 1,
                        severity = "CRITICAL",
                        category = "LIQUIDITY",
                        title = liquidityGuard.alertTitle ?: LiquidityTradeabilityGuard.MERGED_CRITICAL_TITLE,
                        explanation = liquidityGuard.explanation
                    )
                }
                LiquiditySeverity.CAUTION -> {
                    list += AssistantOverlayWarning(
                        level = 1,
                        severity = "CAUTION",
                        category = "LIQUIDITY",
                        title = liquidityGuard.alertTitle ?: "Waspada Likuiditas & Spread",
                        explanation = liquidityGuard.explanation
                    )
                }
                LiquiditySeverity.OK -> Unit
            }
        }

        // Level 2: Event & Calendar Risk (WIB trading days & corporate actions)
        if (eventCalendarRisk != null) {
            if (eventCalendarRisk.hasHighRiskEvent) {
                list += AssistantOverlayWarning(
                    level = 2,
                    severity = "HIGH",
                    category = "CALENDAR",
                    title = eventCalendarRisk.topWarningTitle ?: "Risiko Event & Kalender WIB",
                    explanation = eventCalendarRisk.topWarningExplanation ?: eventCalendarRisk.statusNote
                )
            } else if (eventCalendarRisk.hasCautionEvent) {
                list += AssistantOverlayWarning(
                    level = 2,
                    severity = "CAUTION",
                    category = "CALENDAR",
                    title = eventCalendarRisk.topWarningTitle ?: "Perhatian Aksi Korporasi",
                    explanation = eventCalendarRisk.topWarningExplanation ?: eventCalendarRisk.statusNote
                )
            }
        }

        // Level 3: Bandarmologi 3D/5D
        if (bandarOverlay != null) {
            if (bandarOverlay.isSevereDistribution) {
                list += AssistantOverlayWarning(
                    level = 3,
                    severity = "HIGH",
                    category = "BANDAR",
                    title = "Distribusi Berat Broker 3D/5D",
                    explanation = bandarOverlay.explanation
                )
            } else if (bandarOverlay.isProfitTakingRisk && !bandarOverlay.avgPriceCautionNote.isNullOrBlank()) {
                list += AssistantOverlayWarning(
                    level = 3,
                    severity = "MEDIUM",
                    category = "BANDAR",
                    title = "Harga Jauh Di Atas Avg Broker",
                    explanation = bandarOverlay.avgPriceCautionNote
                )
            }
        }

        // Level 4: Forensic Fundamental (>= 2 red flags)
        if (forensicReport != null &&
            forensicReport.dataStatus != DataAvailabilityStatus.UNAVAILABLE &&
            forensicReport.redFlags.size >= 2
        ) {
            list += AssistantOverlayWarning(
                level = 4,
                severity = "MEDIUM",
                category = "FORENSIC",
                title = "Forensik Fundamental: ${forensicReport.redFlags.size} Red Flag (Grade ${forensicReport.grade.name})",
                explanation = forensicReport.explanation
            )
        }

        // Level 5: Sector Regime DISTRIBUSI & Chasing (> +5% above VWAP20)
        if (sectorRegime != null &&
            sectorRegime.dataStatus == DataAvailabilityStatus.COMPLETE &&
            sectorRegime.regime == SectorRegimeLabel.DISTRIBUSI
        ) {
            list += AssistantOverlayWarning(
                level = 5,
                severity = "MEDIUM",
                category = "SECTOR",
                title = "Sektor ${sectorRegime.sector.labelId} Dalam Distribusi",
                explanation = sectorRegime.note
            )
        }
        if (priceVsVwap20Pct != null && priceVsVwap20Pct.isFinite() && priceVsVwap20Pct > CHASING_VWAP20_THRESHOLD_PCT) {
            val pctText = String.format(Locale.US, "%.1f", priceVsVwap20Pct)
            list += AssistantOverlayWarning(
                level = 5,
                severity = "MEDIUM",
                category = "CHASING",
                title = "Waspada Chasing (+$pctText% di atas VWAP20)",
                explanation = "Harga sudah melaju +$pctText% di atas VWAP20 — hindari mengejar harga, tunggu pullback ke zona entry MA20–VWAP20."
            )
        }
        if (portfolioGuard != null && portfolioGuard.warnings.isNotEmpty()) {
            for (guardWarning in portfolioGuard.warnings) {
                list += AssistantOverlayWarning(
                    level = 5,
                    severity = guardWarning.severity,
                    category = "PORTFOLIO",
                    title = guardWarning.title,
                    explanation = guardWarning.explanation
                )
            }
        }

        return list
            .sortedWith(
                compareBy<AssistantOverlayWarning> { it.level }
                    .thenBy { overlaySeverityRank(it.severity) }
            )
            .take(3)
    }

    private fun overlaySeverityRank(severity: String): Int = when (severity.uppercase()) {
        "CRITICAL" -> 0
        "HIGH" -> 1
        "MEDIUM" -> 2
        "CAUTION" -> 3
        else -> 4
    }

    private fun formatSetupCalibrationSummary(bucket: SetupCalibrationBucket?): String? {
        if (bucket == null) return null
        if (bucket.confidenceTier == CalibrationConfidenceTier.INSUFFICIENT_SAMPLE) {
            return "Setup ${bucket.setupType}: ${bucket.statusLabel}"
        }
        val winPct = String.format(Locale.US, "%.0f", bucket.winRateShrunk * 100.0)
        val expR = String.format(Locale.US, "%+.2f", bucket.expectedRShrunk)
        val regimePart = bucket.regime?.let { " ($it)" }.orEmpty()
        return "Setup ${bucket.setupType}$regimePart: Win Rate $winPct% (Shrunk), E[R] ${expR}R • ${bucket.confidenceTier.labelId} (N=${bucket.sampleCount})"
    }

    fun buildDailyActionPlan(
        openPositions: List<PortfolioPositionEntity>,
        screenerItems: List<ScreenerItemDto>,
        tacticalSummary: TacticalEvaluationSummary,
        regime: RegimeResponse?
    ): DailyActionPlan {
        val isRiskOff = tacticalSummary.isRiskOffRegime ||
            TacticalCandidateEvaluator.isRiskOffRegime(regime)
        val regimeLabel = regime?.label?.takeIf { it.isNotBlank() }
            ?: tacticalSummary.regimeLabel?.takeIf { it.isNotBlank() }
            ?: regime?.status?.takeIf { it.isNotBlank() }
            ?: tacticalSummary.regimeStatus?.takeIf { it.isNotBlank() }
            ?: if (isRiskOff) "RISK-OFF / DEFENSIF" else "NETRAL"

        val screenerByTicker = screenerItems.associateBy { normalizeTicker(it.ticker) }

        val distinctHeldTickers = openPositions
            .asSequence()
            .filter {
                it.status.equals("MATCHED", ignoreCase = true) &&
                    it.lots > 0 &&
                    it.entryPrice.isFinite() &&
                    it.entryPrice > 0.0
            }
            .map { normalizeTicker(it.ticker) }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

        val aggregatedHeld = distinctHeldTickers.mapNotNull { ticker ->
            aggregatePositionsForTicker(openPositions, ticker)
        }
        val heldTickerSet = aggregatedHeld.map { normalizeTicker(it.ticker) }.toSet()

        val portfolioActions = mutableListOf<DailyActionItem>()
        for (pos in aggregatedHeld) {
            val ticker = normalizeTicker(pos.ticker)
            val item = screenerByTicker[ticker]
            val currentPrice = item?.price?.takeIf { it.isFinite() && it > 0.0 }
                ?: pos.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: pos.entryPrice
            if (!currentPrice.isFinite() || currentPrice <= 0.0) continue

            val (_, pnlPct) = BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, currentPrice)
            val rawSl = pos.stopLoss.takeIf { it.isFinite() && it > 0.0 }
            val roundedSl = rawSl?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.FLOOR) }?.takeIf { it > 0.0 }
            val rawTp1 = pos.takeProfit1.takeIf { it.isFinite() && it > 0.0 }
                ?: item?.takeProfit1?.takeIf { it.isFinite() && it > 0.0 }
            val roundedTp1 = rawTp1?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.CEIL) }?.takeIf { it > 0.0 }

            val itemVetoCapped = item?.vetoCapped == true
            val itemVetoReasons = item?.vetoReasons.orEmpty()
            val nonRegimeFatalVeto = hasNonRegimeFatalVeto(itemVetoCapped, itemVetoReasons)
            val verdictAvoid = isAvoidVerdict(item?.verdict)
            val sanitizedItem = item?.copy(
                vetoCapped = nonRegimeFatalVeto,
                vetoReasons = if (nonRegimeFatalVeto) {
                    itemVetoReasons.filterNot { TacticalCandidateEvaluator.isRegimeVetoReason(it) }
                } else {
                    emptyList()
                }
            )
            val thesis = SevenLayerProEngine.evaluatePositionThesis(pos, sanitizedItem)
            val slBreached = rawSl != null && currentPrice <= rawSl
            val tp1Reached = rawTp1 != null && currentPrice >= rawTp1
            val bepPrice = BeiPricing.calculateBepPrice(pos.entryPrice).takeIf { it.isFinite() && it > 0.0 }
            val canRaiseToBep = bepPrice != null &&
                bepPrice < currentPrice &&
                (roundedSl == null || bepPrice > roundedSl)

            val stockName = item?.name?.takeIf { it.isNotBlank() } ?: pos.name.ifBlank { ticker }

            when {
                slBreached || verdictAvoid || nonRegimeFatalVeto || thesis.status == ThesisStatus.GUGUR -> {
                    val triggerNote = when {
                        slBreached -> "Harga ${BeiPricing.formatPriceIdr(currentPrice)} jebol SL ${BeiPricing.formatPriceIdr(roundedSl ?: rawSl)}"
                        verdictAvoid -> "Verdict berubah menjadi ${item?.verdict ?: "HINDARI"}"
                        nonRegimeFatalVeto -> itemVetoReasons.firstOrNull { !TacticalCandidateEvaluator.isRegimeVetoReason(it) }
                            ?: "Terkena veto keras non-rezim"
                        else -> thesis.reason
                    }
                    portfolioActions += DailyActionItem(
                        ticker = ticker,
                        name = stockName,
                        action = AssistantAction.JUAL_CUT_LOSS,
                        headline = "Cut Loss ${pos.lots} lot $ticker (${BeiPricing.formatPercent(pnlPct)})",
                        detailLine = triggerNote,
                        priority = 1,
                        unrealizedPnlPct = pnlPct,
                        powerScore = item?.powerScore
                    )
                }

                tp1Reached -> {
                    val sellLots = if (pos.lots >= 2) pos.lots / 2 else pos.lots
                    val trailNote = bepPrice?.takeIf { it < currentPrice }?.let {
                        " & geser SL sisa ke ${BeiPricing.formatPriceIdr(it)}"
                    }.orEmpty()
                    portfolioActions += DailyActionItem(
                        ticker = ticker,
                        name = stockName,
                        action = AssistantAction.JUAL_AMBIL_PROFIT,
                        headline = "Ambil Profit $sellLots/${pos.lots} lot $ticker (${BeiPricing.formatPercent(pnlPct)})",
                        detailLine = "Target TP1 ${BeiPricing.formatPriceIdr(roundedTp1 ?: rawTp1)} tercapai$trailNote",
                        priority = 2,
                        unrealizedPnlPct = pnlPct,
                        powerScore = item?.powerScore
                    )
                }

                pnlPct >= TRAILING_PROFIT_TRIGGER_PCT && canRaiseToBep -> {
                    portfolioActions += DailyActionItem(
                        ticker = ticker,
                        name = stockName,
                        action = AssistantAction.TAHAN_NAIKKAN_SL,
                        headline = "Naikkan SL $ticker ke ${BeiPricing.formatPriceIdr(bepPrice)} (${BeiPricing.formatPercent(pnlPct)})",
                        detailLine = "Kunci profit ${pos.lots} lot di atas BEP+0,40% agar bebas risiko rugi",
                        priority = 3,
                        unrealizedPnlPct = pnlPct,
                        powerScore = item?.powerScore
                    )
                }
            }
        }

        val sortedPortfolioActions = portfolioActions.sortedWith(
            compareBy<DailyActionItem> { it.priority }.thenBy { it.ticker }
        )

        val regularBuyItems = screenerItems
            .asSequence()
            .filter { item ->
                val norm = normalizeTicker(item.ticker)
                norm.isNotEmpty() &&
                    norm !in heldTickerSet &&
                    isRegularBuyVerdict(item.verdict) &&
                    !isAvoidVerdict(item.verdict) &&
                    !item.vetoCapped
            }
            .sortedWith(
                compareByDescending<ScreenerItemDto> { it.powerScore ?: Int.MIN_VALUE }
                    .thenByDescending { it.netRiskReward?.takeIf { rr -> rr.isFinite() } ?: Double.NEGATIVE_INFINITY }
                    .thenBy { normalizeTicker(it.ticker) }
            )
            .map { item ->
                val ticker = normalizeTicker(item.ticker)
                val entry = (item.entryPrice ?: item.price)?.takeIf { it.isFinite() && it > 0.0 }
                    ?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.NEAREST) }
                val sl = item.stopLoss?.takeIf { it.isFinite() && it > 0.0 }
                    ?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.FLOOR) }
                val tp1 = item.takeProfit1?.takeIf { it.isFinite() && it > 0.0 }
                    ?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.CEIL) }
                val rrText = item.netRiskReward?.takeIf { it.isFinite() && it > 0.0 }
                    ?.let { " • R:R ${BeiPricing.formatDecimal(it, "x")}" }
                    .orEmpty()
                DailyActionItem(
                    ticker = ticker,
                    name = item.name?.takeIf { it.isNotBlank() } ?: ticker,
                    action = AssistantAction.BELI,
                    headline = "Peluang Beli $ticker (Power ${item.powerScore ?: "-"})",
                    detailLine = "Entry ${BeiPricing.formatPriceIdr(entry)} • SL ${BeiPricing.formatPriceIdr(sl)} • TP1 ${BeiPricing.formatPriceIdr(tp1)}$rrText",
                    priority = 4,
                    unrealizedPnlPct = null,
                    powerScore = item.powerScore
                )
            }
            .toList()

        val seenBuyTickers = regularBuyItems.map { it.ticker }.toMutableSet()
        val tacticalBuyItems = if (isRiskOff || regularBuyItems.isEmpty()) {
            tacticalSummary.candidates
                .asSequence()
                .filter { cand ->
                    val norm = normalizeTicker(cand.item.ticker)
                    norm.isNotEmpty() && norm !in heldTickerSet && norm !in seenBuyTickers
                }
                .map { cand ->
                    val ticker = normalizeTicker(cand.item.ticker)
                    seenBuyTickers += ticker
                    val entry = (cand.item.entryPrice ?: cand.item.price)?.takeIf { it.isFinite() && it > 0.0 }
                        ?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.NEAREST) }
                    DailyActionItem(
                        ticker = ticker,
                        name = cand.item.name?.takeIf { it.isNotBlank() } ?: ticker,
                        action = AssistantAction.BELI_TAKTIS,
                        headline = "Taktis $ticker (${cand.lotScaleLabel} • Raw ${cand.effectiveRawPower})",
                        detailLine = "Entry ${BeiPricing.formatPriceIdr(entry)} • RS +${BeiPricing.formatDecimal(cand.rsIhsg20d, "%")} • ${cand.tightStopLossNote}",
                        priority = 5,
                        unrealizedPnlPct = null,
                        powerScore = cand.effectiveRawPower
                    )
                }
                .toList()
        } else {
            emptyList()
        }

        val buyOpportunities = (regularBuyItems + tacticalBuyItems).take(MAX_BUY_OPPORTUNITIES)

        val summaryHeadline = when {
            sortedPortfolioActions.isNotEmpty() && buyOpportunities.isNotEmpty() ->
                "${sortedPortfolioActions.size} aksi portofolio mendesak & ${buyOpportunities.size} peluang beli hari ini."
            sortedPortfolioActions.isNotEmpty() ->
                "${sortedPortfolioActions.size} posisi portofolio perlu tindakan segera hari ini."
            buyOpportunities.isNotEmpty() && buyOpportunities.all { it.action == AssistantAction.BELI_TAKTIS } ->
                "Mode Risk-Off: ${buyOpportunities.size} kandidat taktis tersedia (lot kecil & SL ketat)."
            buyOpportunities.isNotEmpty() ->
                "${buyOpportunities.size} peluang beli teratas siap dieksekusi hari ini."
            aggregatedHeld.isNotEmpty() ->
                "Belum ada aksi mendesak hari ini. ${aggregatedHeld.size} posisi portofolio terpantau aman."
            else ->
                "Belum ada aksi mendesak hari ini."
        }

        return DailyActionPlan(
            regimeLabel = regimeLabel,
            isRiskOff = isRiskOff,
            summaryHeadline = summaryHeadline,
            portfolioActions = sortedPortfolioActions,
            buyOpportunities = buyOpportunities,
            heldPositionsCount = aggregatedHeld.size
        )
    }

    private fun evaluateHoldingBranch(
        ticker: String,
        detail: StockDetailResponse,
        position: PortfolioPositionEntity,
        currentPrice: Double,
        originalVerdict: String?,
        verdictAvoid: Boolean,
        nonRegimeFatalVeto: Boolean,
        regimeOnlyVeto: Boolean,
        nonRegimeVetoReasons: List<String>,
        vetoReasons: List<String>
    ): AssistantStockDirective {
        val lots = position.lots
        val avgEntry = position.entryPrice
        val hasValidPrice = currentPrice.isFinite() && currentPrice > 0.0
        val (pnlIdr, pnlPct) = if (hasValidPrice) {
            BeiPricing.calculateMatchedNetPnl(lots, avgEntry, currentPrice)
        } else {
            0.0 to 0.0
        }

        val rawSl = position.stopLoss.takeIf { it.isFinite() && it > 0.0 }
        val roundedSl = rawSl?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.FLOOR) }?.takeIf { it > 0.0 }
        val rawTp1 = position.takeProfit1.takeIf { it.isFinite() && it > 0.0 }
            ?: detail.levels?.tp1?.takeIf { it.isFinite() && it > 0.0 }
        val roundedTp1 = rawTp1?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.CEIL) }?.takeIf { it > 0.0 }

        val bepPrice = BeiPricing.calculateBepPrice(avgEntry).takeIf { it.isFinite() && it > 0.0 }
        val chandelier = detail.levels?.trailingStopChandelier?.takeIf { it.isFinite() && it > 0.0 }
        val swingSupport = detail.levels?.swingSupport?.takeIf { it.isFinite() && it > 0.0 }

        // Sanitize regime-only veto before calling evaluatePositionThesis so Risk-Off does not
        // falsely mark healthy/profitable holdings as ThesisStatus.GUGUR.
        val syntheticScreener = ScreenerItemDto(
            ticker = ticker,
            name = detail.name,
            board = detail.board,
            isSyariah = detail.isSyariah,
            price = currentPrice.takeIf { hasValidPrice },
            changePercent = detail.changePercent,
            verdict = originalVerdict,
            powerScore = detail.powerScore?.pct,
            rawPower = detail.powerScore?.rawPower,
            vetoCapped = nonRegimeFatalVeto,
            vetoReasons = if (nonRegimeFatalVeto) nonRegimeVetoReasons else emptyList(),
            entryPrice = detail.levels?.entryPullbackMa20,
            stopLoss = detail.levels?.sl1xAtr,
            takeProfit1 = detail.levels?.tp1
        )
        val thesis = SevenLayerProEngine.evaluatePositionThesis(position, syntheticScreener)

        val slBreached = rawSl != null && hasValidPrice && currentPrice <= rawSl
        val tp1Reached = rawTp1 != null && hasValidPrice && currentPrice >= rawTp1

        // 1. JUAL_CUT_LOSS (strictly excludes regime-only veto on healthy open positions)
        if (slBreached || verdictAvoid || nonRegimeFatalVeto || thesis.status == ThesisStatus.GUGUR) {
            val reasons = buildList {
                if (slBreached) {
                    add("Harga saat ini (${BeiPricing.formatPriceIdr(currentPrice)}) menyentuh/jebol Stop Loss ${BeiPricing.formatPriceIdr(roundedSl ?: rawSl)}.")
                }
                if (verdictAvoid) {
                    add("Verdict sinyal berubah menjadi ${originalVerdict ?: "HINDARI"}.")
                }
                if (nonRegimeFatalVeto) {
                    if (nonRegimeVetoReasons.isNotEmpty()) {
                        addAll(nonRegimeVetoReasons.take(2))
                    } else {
                        add("Terkena veto risiko keras non-rezim pada sistem scoring.")
                    }
                }
                if (thesis.status == ThesisStatus.GUGUR && thesis.reason.isNotBlank()) {
                    add(thesis.reason)
                }
            }.distinct().take(3)

            val steps = listOf(
                "Jual seluruh posisi $lots lot $ticker di sekitar ${BeiPricing.formatPriceIdr(currentPrice.takeIf { hasValidPrice })} (est. PnL bersih ${BeiPricing.formatIdr(pnlIdr)} / ${BeiPricing.formatPercent(pnlPct)}).",
                "Eksekusi disiplin cut loss untuk melindungi modal; jangan menunda atau menambah muatan (no average down)."
            )

            return AssistantStockDirective(
                ticker = ticker,
                action = AssistantAction.JUAL_CUT_LOSS,
                hasOpenPosition = true,
                headline = "Jual $lots lot $ticker sekarang — batas risiko/tesis terlanggar",
                actionSteps = steps,
                reasons = reasons,
                stopLossIdr = roundedSl,
                takeProfit1Idr = roundedTp1,
                sellLotsSuggested = lots,
                positionLots = lots,
                positionAvgEntryIdr = avgEntry,
                unrealizedPnlPct = pnlPct,
                unrealizedPnlIdr = pnlIdr,
                originalVerdict = originalVerdict
            )
        }

        // 2. JUAL_AMBIL_PROFIT
        if (tp1Reached) {
            val sellLots = if (lots >= 2) lots / 2 else lots
            val remainingLots = (lots - sellLots).coerceAtLeast(0)
            val trailingStop = computeSafeTrailingStop(
                currentPrice = currentPrice,
                candidates = listOfNotNull(bepPrice, chandelier, swingSupport)
            )
            val steps = buildList {
                add("Jual $sellLots lot dari $lots lot $ticker di sekitar ${BeiPricing.formatPriceIdr(currentPrice)} (TP1 ${BeiPricing.formatPriceIdr(roundedTp1)} tercapai, PnL ${BeiPricing.formatPercent(pnlPct)}).")
                if (remainingLots > 0 && trailingStop != null) {
                    add("Sisa $remainingLots lot tetap ditahan; naikkan Stop Loss ke ${BeiPricing.formatPriceIdr(trailingStop)} untuk mengunci profit.")
                } else if (remainingLots > 0) {
                    add("Sisa $remainingLots lot tetap dipantau dengan trailing stop ketat di bawah support terdekat.")
                } else {
                    add("Realisasikan seluruh profit 1 lot sesuai rencana TP1.")
                }
            }
            val reasons = buildList {
                add("Harga ${BeiPricing.formatPriceIdr(currentPrice)} mencapai/melampaui target TP1 ${BeiPricing.formatPriceIdr(roundedTp1)}.")
                if (trailingStop != null && remainingLots > 0) {
                    add("Trailing SL ${BeiPricing.formatPriceIdr(trailingStop)} melindungi sisa posisi di atas BEP ${BeiPricing.formatPriceIdr(bepPrice)}.")
                }
                if (regimeOnlyVeto) {
                    add("IHSG sedang mode Risk-Off; realisasi profit parsial membantu menjaga kas portofolio.")
                }
            }.take(3)

            return AssistantStockDirective(
                ticker = ticker,
                action = AssistantAction.JUAL_AMBIL_PROFIT,
                hasOpenPosition = true,
                headline = "Ambil profit $sellLots lot $ticker — TP1 tercapai (${BeiPricing.formatPercent(pnlPct)})",
                actionSteps = steps,
                reasons = reasons,
                stopLossIdr = roundedSl,
                takeProfit1Idr = roundedTp1,
                trailingStopIdr = if (remainingLots > 0) trailingStop else null,
                sellLotsSuggested = sellLots,
                positionLots = lots,
                positionAvgEntryIdr = avgEntry,
                unrealizedPnlPct = pnlPct,
                unrealizedPnlIdr = pnlIdr,
                originalVerdict = originalVerdict
            )
        }

        // 3. TAHAN_NAIKKAN_SL
        val candidateTrailingSl = if (hasValidPrice) {
            computeSafeTrailingStop(
                currentPrice = currentPrice,
                candidates = listOfNotNull(bepPrice, chandelier)
            )
        } else {
            null
        }
        val canRaiseAboveCurrentSl = candidateTrailingSl != null &&
            candidateTrailingSl < currentPrice &&
            (roundedSl == null || candidateTrailingSl > roundedSl)
        val shouldRaiseSl = canRaiseAboveCurrentSl &&
            (pnlPct >= TRAILING_PROFIT_TRIGGER_PCT || (roundedSl != null && candidateTrailingSl!! > roundedSl))

        if (shouldRaiseSl && candidateTrailingSl != null) {
            val steps = buildList {
                add("Tahan $lots lot $ticker (PnL bersih ${BeiPricing.formatPercent(pnlPct)} / ${BeiPricing.formatIdr(pnlIdr)}).")
                val prevSlText = roundedSl?.let { " dari ${BeiPricing.formatPriceIdr(it)}" }.orEmpty()
                add("Naikkan Stop Loss$prevSlText ke ${BeiPricing.formatPriceIdr(candidateTrailingSl)} untuk mengunci profit / memangkas risiko.")
                if (roundedTp1 != null) {
                    add("Pertahankan target TP1 di ${BeiPricing.formatPriceIdr(roundedTp1)}.")
                }
            }
            val reasons = buildList {
                if (pnlPct >= TRAILING_PROFIT_TRIGGER_PCT) {
                    add("Posisi sudah profit ${BeiPricing.formatPercent(pnlPct)} (>= +3%), layak menggeser SL ke area aman.")
                }
                if (bepPrice != null && candidateTrailingSl >= bepPrice) {
                    add("Trailing SL ${BeiPricing.formatPriceIdr(candidateTrailingSl)} sudah berada di atas BEP+0,40% (${BeiPricing.formatPriceIdr(bepPrice)}).")
                } else if (chandelier != null) {
                    add("Level Chandelier Stop naik ke ${BeiPricing.formatPriceIdr(candidateTrailingSl)} di atas SL lama.")
                }
                if (regimeOnlyVeto) {
                    add("Rezim IHSG sedang Risk-Off — kunci profit lewat trailing SL tanpa panik cut loss.")
                }
            }.take(3)

            return AssistantStockDirective(
                ticker = ticker,
                action = AssistantAction.TAHAN_NAIKKAN_SL,
                hasOpenPosition = true,
                headline = "Tahan $lots lot $ticker & naikkan SL ke ${BeiPricing.formatPriceIdr(candidateTrailingSl)}",
                actionSteps = steps,
                reasons = reasons,
                stopLossIdr = roundedSl,
                takeProfit1Idr = roundedTp1,
                trailingStopIdr = candidateTrailingSl,
                positionLots = lots,
                positionAvgEntryIdr = avgEntry,
                unrealizedPnlPct = pnlPct,
                unrealizedPnlIdr = pnlIdr,
                originalVerdict = originalVerdict
            )
        }

        // 4. TAHAN_PANTAU (default holding state)
        val steps = buildList {
            add("Tahan $lots lot $ticker (avg ${BeiPricing.formatPriceIdr(avgEntry)}, PnL bersih ${BeiPricing.formatPercent(pnlPct)}).")
            if (roundedSl != null) {
                add("Jaga disiplin Stop Loss di ${BeiPricing.formatPriceIdr(roundedSl)}${roundedTp1?.let { " dan target TP1 ${BeiPricing.formatPriceIdr(it)}" }.orEmpty()}.")
            } else {
                add("Segera pasang Stop Loss pelindung di portofolio agar risiko tetap terkendali.")
            }
            if (pnlPct <= NO_AVG_DOWN_WARNING_PCT) {
                add("Posisi sedang minus ${BeiPricing.formatPercent(pnlPct)} — JANGAN average down sebelum tren berbalik valid.")
            }
        }
        val reasons = buildList {
            if (thesis.reason.isNotBlank()) add(thesis.reason)
            if (regimeOnlyVeto) {
                add("IHSG sedang mode Risk-Off (${vetoReasons.firstOrNull().orEmpty()}); tahan selama SL dan tesis emiten belum jebol.")
            }
            if (pnlPct <= NO_AVG_DOWN_WARNING_PCT) {
                add("Drawdown posisi sudah melewati -3%, utamakan disiplin SL dan hindari menambah risiko.")
            }
        }.distinct().take(3)

        return AssistantStockDirective(
            ticker = ticker,
            action = AssistantAction.TAHAN_PANTAU,
            hasOpenPosition = true,
            headline = "Tahan & pantau $lots lot $ticker (${BeiPricing.formatPercent(pnlPct)})",
            actionSteps = steps,
            reasons = reasons,
            stopLossIdr = roundedSl,
            takeProfit1Idr = roundedTp1,
            positionLots = lots,
            positionAvgEntryIdr = avgEntry,
            unrealizedPnlPct = pnlPct,
            unrealizedPnlIdr = pnlIdr,
            originalVerdict = originalVerdict
        )
    }

    private fun evaluateNonHoldingBranch(
        ticker: String,
        detail: StockDetailResponse,
        tacticalCandidate: TacticalCandidate?,
        capitalIdr: Double,
        riskPerTradePct: Double,
        regime: RegimeResponse?,
        currentPrice: Double,
        originalVerdict: String?,
        verdictBuy: Boolean,
        verdictAvoid: Boolean,
        vetoCapped: Boolean,
        nonRegimeFatalVeto: Boolean,
        regimeOnlyVeto: Boolean,
        nonRegimeVetoReasons: List<String>,
        vetoReasons: List<String>,
        isFca: Boolean
    ): AssistantStockDirective {
        val safeCapital = capitalIdr.takeIf { it.isFinite() && it > 0.0 } ?: DEFAULT_CAPITAL_IDR
        val safeRisk = riskPerTradePct.takeIf { it.isFinite() && it > 0.0 }?.coerceIn(0.1, 20.0) ?: DEFAULT_RISK_PCT

        val rawSl = detail.levels?.sl1xAtr?.takeIf { it.isFinite() && it > 0.0 }
            ?: tacticalCandidate?.item?.stopLoss?.takeIf { it.isFinite() && it > 0.0 }
            ?: detail.levels?.swingSupport?.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
        val pullbackEntry = detail.levels?.entryPullbackMa20?.takeIf { it.isFinite() && it > 0.0 }
        val tacticalEntry = tacticalCandidate?.item?.entryPrice?.takeIf { it.isFinite() && it > 0.0 }
        val rawEntry = when {
            pullbackEntry != null && (rawSl <= 0.0 || pullbackEntry > rawSl) -> pullbackEntry
            currentPrice > 0.0 && (rawSl <= 0.0 || currentPrice > rawSl) -> currentPrice
            tacticalEntry != null && (rawSl <= 0.0 || tacticalEntry > rawSl) -> tacticalEntry
            currentPrice > 0.0 -> currentPrice
            pullbackEntry != null -> pullbackEntry
            else -> 0.0
        }
        val rawTp1 = detail.levels?.tp1?.takeIf { it.isFinite() && it > 0.0 }
            ?: tacticalCandidate?.item?.takeProfit1?.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0

        val arbGapRisk = detail.levels?.arbGapRisk == true ||
            (rawEntry > 0.0 && rawSl > 0.0 && BeiPricing.isArbGapRisk(rawEntry, rawSl, isFca))

        // 1. BELI (regular buy verdict, no veto, no ARB gap risk)
        if (verdictBuy && !vetoCapped && !arbGapRisk) {
            val lotPlan = BeiPricing.calculateLotPlan(
                capitalIdr = safeCapital,
                maxRiskPct = safeRisk,
                rawEntry = rawEntry,
                rawStopLoss = rawSl,
                rawTp1 = rawTp1,
                isFca = isFca
            )
            val roundedEntry = lotPlan.roundedEntry.takeIf { it > 0.0 }
            val roundedSl = lotPlan.roundedStopLoss.takeIf { it > 0.0 }
            val roundedTp1 = lotPlan.roundedTp1.takeIf { it > 0.0 }

            val steps = buildList {
                if (lotPlan.recommendedLots > 0) {
                    val scalingNote = if (lotPlan.strategy == ScalingStrategy.SCALING_40_60) {
                        " (cicil ${lotPlan.tranche1Lots} lot + ${lotPlan.tranche2Lots} lot)"
                    } else {
                        ""
                    }
                    add(
                        "Beli ${lotPlan.recommendedLots} lot $ticker$scalingNote di sekitar ${BeiPricing.formatPriceIdr(roundedEntry)} " +
                            "(est. kas ${BeiPricing.formatIdr(lotPlan.totalCashRequiredIdr)} incl. fee 0,15%)."
                    )
                } else {
                    add(lotPlan.validationError ?: "Modal atau parameter SL belum mencukupi untuk minimal 1 lot.")
                }
                add("Pasang Stop Loss di ${BeiPricing.formatPriceIdr(roundedSl)} dan target TP1 di ${BeiPricing.formatPriceIdr(roundedTp1)} (BEP ${BeiPricing.formatPriceIdr(lotPlan.bepPrice.takeIf { it > 0.0 })}).")
            }
            val reasons = buildList {
                detail.powerScore?.pct?.let { ps ->
                    add("PowerScore $ps (${detail.powerScore.rating ?: "LAYAK"}) dengan verdict ${originalVerdict ?: "BUY"}.")
                }
                if (lotPlan.riskRewardRatio.isFinite() && lotPlan.riskRewardRatio > 0.0) {
                    add("Net Risk:Reward ${BeiPricing.formatDecimal(lotPlan.riskRewardRatio, "x")} setelah fee transaksi BEI.")
                }
                addAll(detail.cek?.bullPoints.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.take(2))
            }.distinct().take(3)

            return AssistantStockDirective(
                ticker = ticker,
                action = AssistantAction.BELI,
                hasOpenPosition = false,
                headline = if (lotPlan.recommendedLots > 0) {
                    "Beli ${lotPlan.recommendedLots} lot $ticker di ${BeiPricing.formatPriceIdr(roundedEntry)}"
                } else {
                    "Sinyal BELI $ticker — sesuaikan modal/risiko"
                },
                actionSteps = steps,
                reasons = reasons,
                recommendedLots = lotPlan.recommendedLots,
                entryPriceIdr = roundedEntry,
                stopLossIdr = roundedSl,
                takeProfit1Idr = roundedTp1,
                originalVerdict = originalVerdict
            )
        }

        // 2. HINDARI (only on AVOID/SELL/HINDARI verdict, non-regime fatal veto, or ARB gap risk)
        if (verdictAvoid || nonRegimeFatalVeto || arbGapRisk) {
            val reasons = buildList {
                if (verdictAvoid) {
                    add("Verdict sinyal adalah ${originalVerdict ?: "HINDARI"} — risiko penurunan masih dominan.")
                }
                if (nonRegimeFatalVeto) {
                    if (nonRegimeVetoReasons.isNotEmpty()) {
                        addAll(nonRegimeVetoReasons.take(2))
                    } else {
                        add("Terkena veto risiko keras pada sistem scoring.")
                    }
                }
                if (arbGapRisk) {
                    add("Jarak Stop Loss terlalu lebar dan berisiko terkena ARB Gap Risk.")
                }
                addAll(detail.cek?.warnings.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.take(2))
            }.distinct().take(3)

            return AssistantStockDirective(
                ticker = ticker,
                action = AssistantAction.HINDARI,
                hasOpenPosition = false,
                headline = "Hindari beli $ticker — risiko veto/struktur tidak layak",
                actionSteps = listOf(
                    "Jangan buka posisi baru di $ticker saat ini.",
                    "Tunggu perbaikan struktur tren dan hilangnya veto risiko sebelum evaluasi ulang."
                ),
                reasons = reasons,
                recommendedLots = 0,
                originalVerdict = originalVerdict
            )
        }

        // 3. BELI_TAKTIS (regime-only veto or WAIT with valid tacticalCandidate)
        if (tacticalCandidate != null) {
            val basePlan = BeiPricing.calculateLotPlan(
                capitalIdr = safeCapital,
                maxRiskPct = safeRisk,
                rawEntry = rawEntry,
                rawStopLoss = rawSl,
                rawTp1 = rawTp1,
                isFca = isFca
            )
            val safeScale = tacticalCandidate.recommendedLotScale
                .takeIf { it.isFinite() && it > 0.0 }
                ?.coerceIn(TacticalCandidateEvaluator.MIN_LOT_SCALE, TacticalCandidateEvaluator.MAX_LOT_SCALE)
                ?: TacticalCandidateEvaluator.MIN_LOT_SCALE
            val scaledLots = if (basePlan.recommendedLots > 0) {
                floor(basePlan.recommendedLots * safeScale).toInt().coerceAtLeast(1)
            } else {
                0
            }
            val roundedEntry = basePlan.roundedEntry.takeIf { it > 0.0 }
            val roundedSl = basePlan.roundedStopLoss.takeIf { it > 0.0 }
            val roundedTp1 = basePlan.roundedTp1.takeIf { it > 0.0 }
            val tacticalCash = if (scaledLots > 0 && roundedEntry != null) {
                scaledLots * BeiPricing.SHARES_PER_LOT * roundedEntry * (1.0 + BeiPricing.BUY_FEE_RATE)
            } else {
                0.0
            }

            val steps = buildList {
                if (scaledLots > 0) {
                    add(
                        "Opsi Beli Taktis $scaledLots lot (${tacticalCandidate.lotScaleLabel} dari ${basePlan.recommendedLots} lot normal) " +
                            "di ${BeiPricing.formatPriceIdr(roundedEntry)} (est. kas ${BeiPricing.formatIdr(tacticalCash)})."
                    )
                } else {
                    add(basePlan.validationError ?: "Modal tidak mencukupi untuk 1 lot opsi taktis.")
                }
                add("${tacticalCandidate.tightStopLossNote}; TP1 di ${BeiPricing.formatPriceIdr(roundedTp1)}.")
                add("Disclaimer Risk-Off: bukan sinyal BUY reguler — verdict asli tetap ${originalVerdict ?: "WAIT"}.")
            }
            val reasons = buildList {
                add("Raw Power ${tacticalCandidate.effectiveRawPower} & RS vs IHSG +${BeiPricing.formatDecimal(tacticalCandidate.rsIhsg20d, "%")} mengungguli pasar.")
                if (tacticalCandidate.regimeVetoReason.isNotBlank()) {
                    add("Satu-satunya veto adalah rezim IHSG (${tacticalCandidate.regimeVetoReason}).")
                }
                if (TacticalCandidateEvaluator.isRiskOffRegime(regime)) {
                    add("Rezim IHSG ${regime?.label ?: regime?.status ?: "Risk-Off"} mewajibkan ukuran lot kecil dan SL ketat.")
                }
            }.distinct().take(3)

            return AssistantStockDirective(
                ticker = ticker,
                action = AssistantAction.BELI_TAKTIS,
                hasOpenPosition = false,
                headline = if (scaledLots > 0) {
                    "Beli Taktis $scaledLots lot $ticker (${tacticalCandidate.lotScaleLabel}) — Mode Risk-Off"
                } else {
                    "Kandidat Taktis $ticker (${tacticalCandidate.lotScaleLabel}) — sesuaikan modal"
                },
                actionSteps = steps,
                reasons = reasons,
                recommendedLots = scaledLots,
                entryPriceIdr = roundedEntry,
                stopLossIdr = roundedSl,
                takeProfit1Idr = roundedTp1,
                originalVerdict = originalVerdict
            )
        }

        // 4. TAHAN_TUNGGU (all other non-holding WAIT/HOLD or regime-only veto without tacticalCandidate)
        val roundedEntry = rawEntry.takeIf { it > 0.0 }?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.NEAREST) }
        val roundedSl = rawSl.takeIf { it > 0.0 }?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.FLOOR) }
        val roundedTp1 = rawTp1.takeIf { it > 0.0 }?.let { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.CEIL) }

        val steps = buildList {
            if (roundedEntry != null) {
                add("Tunggu konfirmasi sinyal atau pullback ke area ${BeiPricing.formatPriceIdr(roundedEntry)} sebelum membuka posisi $ticker.")
            } else {
                add("Tunggu konfirmasi tren & momentum valid sebelum membuka posisi baru di $ticker.")
            }
            if (regimeOnlyVeto || TacticalCandidateEvaluator.isRiskOffRegime(regime)) {
                add("IHSG sedang mode defensif/Risk-Off — jaga kas dan hindari entry agresif.")
            }
        }
        val reasons = buildList {
            if (vetoReasons.isNotEmpty()) addAll(vetoReasons.take(2))
            addAll(detail.cek?.warnings.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.take(2))
            addAll(detail.cek?.bearPoints.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.take(2))
            if (isEmpty()) {
                add("Verdict saat ini ${originalVerdict ?: "WAIT"} — belum memenuhi syarat beli penuh.")
            }
        }.distinct().take(3)

        return AssistantStockDirective(
            ticker = ticker,
            action = AssistantAction.TAHAN_TUNGGU,
            hasOpenPosition = false,
            headline = "Tunggu konfirmasi di $ticker (${originalVerdict ?: "WAIT"})",
            actionSteps = steps,
            reasons = reasons,
            recommendedLots = 0,
            entryPriceIdr = roundedEntry,
            stopLossIdr = roundedSl,
            takeProfit1Idr = roundedTp1,
            originalVerdict = originalVerdict
        )
    }

    private fun computeSafeTrailingStop(
        currentPrice: Double,
        candidates: List<Double>
    ): Double? {
        if (!currentPrice.isFinite() || currentPrice <= 0.0) return null
        return candidates
            .asSequence()
            .filter { it.isFinite() && it > 0.0 }
            .map { BeiPricing.roundToBeiFraction(it, BeiRoundingMode.CEIL) }
            .filter { it.isFinite() && it > 0.0 && it < currentPrice }
            .maxOrNull()
    }

    private fun hasNonRegimeFatalVeto(vetoCapped: Boolean, vetoReasons: List<String>): Boolean {
        if (!vetoCapped) return false
        val cleaned = vetoReasons.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return true
        return cleaned.any { !TacticalCandidateEvaluator.isRegimeVetoReason(it) }
    }

    private fun isRegimeOnlyVeto(vetoCapped: Boolean, vetoReasons: List<String>): Boolean {
        if (!vetoCapped) return false
        val cleaned = vetoReasons.map { it.trim() }.filter { it.isNotEmpty() }
        return cleaned.isNotEmpty() && cleaned.all { TacticalCandidateEvaluator.isRegimeVetoReason(it) }
    }

    private fun isRegularBuyVerdict(verdict: String?): Boolean {
        val u = verdict.orEmpty().trim().uppercase()
        return u.contains("BUY") || u.contains("LAYAK") || u.contains("ACCUMULATE")
    }

    private fun isAvoidVerdict(verdict: String?): Boolean {
        val u = verdict.orEmpty().trim().uppercase()
        return u.contains("HINDARI") || u.contains("AVOID") || u.contains("SELL")
    }

    private fun normalizeTicker(ticker: String): String {
        return ticker.trim().uppercase().removeSuffix(".JK")
    }
}
