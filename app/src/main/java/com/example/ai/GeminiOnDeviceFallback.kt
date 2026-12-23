package com.example.ai

import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.CandleDto
import com.example.data.remote.PillarScoresDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.StockbitEnrichmentDto
import com.example.domain.AltmanZone
import com.example.domain.BeiPricing
import com.example.domain.IdxIcSector
import com.example.domain.InstitutionalQuantEngine
import com.example.domain.InstitutionalQuantReport
import com.example.domain.LocalAnalyticsEngine
import com.example.domain.MarketStructureBias
import com.example.domain.RawBar
import com.example.domain.SevenLayerProEngine
import com.example.domain.StructureEventType
import com.example.domain.TrapWarningType
import com.example.domain.WyckoffPhase
import com.example.ui.viewmodel.PortfolioSummary
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Deterministic on-device Quant-AI fallback synthesis engines extracted from [GeminiStockAnalyzer].
 */
internal fun GeminiStockAnalyzer.synthesizeOnDeviceStockDecisionImpl(
    detail: StockDetailResponse,
    regime: RegimeResponse?,
    portfolioPositions: List<PortfolioPositionEntity>,
    userSettings: UserSettings,
    stockbit: StockbitEnrichmentDto? = null
): AiStockDecision {
    val ticker = normalizeTicker(detail.ticker).ifEmpty { detail.ticker.uppercase(Locale.US).trim() }
    val profile = userSettings.tradingProfile
    val lotPlan = computeAutoLotPlan(detail, regime, userSettings)
    val bars = detail.candles.toRawBars()
    val sector = IdxIcSector.fromRawSector(detail.sector)
    val price = detail.price ?: bars.lastOrNull()?.close ?: 0.0

    val fairValue = SevenLayerProEngine.computeFairValue(price.takeIf { it > 0.0 }, detail.fundamental, sector)
    val forensic = SevenLayerProEngine.runForensicAudit(detail.fundamental, sector)
    val vcpPivot = if (bars.size >= 15) {
        SevenLayerProEngine.computeVcpAndPivot(bars, detail.oscillators?.isBollingerSqueeze == true)
    } else null
    val instReport: InstitutionalQuantReport? = if (bars.size >= 15) {
        runCatching {
            InstitutionalQuantEngine.analyze(
                ticker = ticker,
                bars = bars,
                fundamental = detail.fundamental,
                sector = sector,
                currentPrice = price.takeIf { it > 0.0 },
                capitalIdr = userSettings.defaultCapitalIdr,
                winRatePct = detail.backtest?.winRatePct,
                isFca = BeiPricing.isFcaBoard(detail.board)
            )
        }.getOrNull()
    } else null
    val qualityOnly = instReport?.quality ?: detail.fundamental?.let {
        runCatching { InstitutionalQuantEngine.evaluateFundamentalQuality(it, sector) }.getOrNull()
    }
    val valuationOnly = instReport?.valuation ?: detail.fundamental?.let {
        runCatching { InstitutionalQuantEngine.evaluateIntrinsicValuation(price.takeIf { p -> p > 0.0 }, it, sector) }.getOrNull()
    }

    val ps = detail.powerScore
    val powerPct = ps?.pct ?: 0
    val vetoReasons = ps?.vetoReasons.orEmpty()
    val hasCriticalVeto = vetoReasons.any {
        it.contains("Falling Knife", ignoreCase = true) || it.contains("Likuiditas", ignoreCase = true)
    }
    val hasAnyVeto = ps?.vetoCapped == true || vetoReasons.isNotEmpty()
    val isDefensiveRegime = isDefensiveOrBearishRegime(regime)
    val minPowerScore = if (isDefensiveRegime) profile.minPowerScoreDefensive else profile.minPowerScoreRiskOn
    val lv = detail.levels
    val entryLevel = lv?.entryPullbackMa20 ?: 0.0
    val slLevel = lv?.sl1xAtr ?: 0.0
    val tp1Level = lv?.tp1 ?: 0.0
    val netRr = computeCurrentNetRr(price, slLevel, tp1Level, lv?.netRiskRewardRatio ?: lotPlan.riskRewardRatio)
    val syariahViolated = !detail.isSyariah && userSettings.syariahOnlyDefault
    val stockbitBigDist = hasStockbitBigDist(stockbit)
    val priceAboveEntryZone = price > 0.0 && entryLevel > 0.0 && price > entryLevel * 1.02
    val priceAtOrAboveTp1 = price > 0.0 && tp1Level > 0.0 && price >= tp1Level
    val latestRsi = resolveLatestRsi(detail)
    val rsiOverbought = latestRsi != null && latestRsi >= 70.0
    val latestStochK = resolveLatestStochK(detail)
    val stochOverbought = latestStochK != null && latestStochK >= 80.0
    val hasEnoughPiotroskiInputs = LocalAnalyticsEngine.countPiotroskiCriteriaWithInputs(detail.fundamental, sector) >= 4
    val piotroskiScore = if (hasEnoughPiotroskiInputs) {
        qualityOnly?.takeIf { it.piotroskiCriteria.isNotEmpty() }?.piotroskiFScore
            ?: resolvePiotroskiScore(detail)
    } else null
    val weakPiotroski = piotroskiScore != null && piotroskiScore <= 2
    val defensiveWeeklyBearish = (profile == TradingProfile.DEFENSIVE || isDefensiveRegime) &&
        isWeeklyBearish(detail.multiTimeframe)
    val strictBuyAllowed = !syariahViolated &&
        !hasAnyVeto &&
        !stockbitBigDist &&
        !defensiveWeeklyBearish &&
        !priceAboveEntryZone &&
        !priceAtOrAboveTp1 &&
        !rsiOverbought &&
        !stochOverbought &&
        !weakPiotroski &&
        netRr >= profile.minNetRiskReward
    val mtf = detail.multiTimeframe
    val osc = detail.oscillators
    val bandar = detail.bandarmologi
    val bt = detail.backtest
    val pillars = detail.pillarScores

    val mtfAlignedBullish = mtf?.alignment.equals("BULLISH_ALIGNED", ignoreCase = true) ||
        mtf?.alignment.equals("ALIGNED_BULLISH", ignoreCase = true) ||
        mtf?.alignment.equals("ALIGNED_BULL", ignoreCase = true)
    val mtfAlignedBearish = mtf?.alignment.equals("BEARISH_ALIGNED", ignoreCase = true) ||
        mtf?.alignment.equals("ALIGNED_BEARISH", ignoreCase = true) ||
        mtf?.alignment.equals("ALIGNED_BEAR", ignoreCase = true)
    val bandarPhaseUpper = bandar?.phase?.trim()?.uppercase(Locale.US).orEmpty()
    val bandarAccum = bandarPhaseUpper.contains("AKUMULASI") || bandarPhaseUpper.contains("ACCUM")
    val bandarDistrib = bandarPhaseUpper.contains("DISTRIBUSI") || bandarPhaseUpper.contains("DISTRIB")

    val matchedPos = portfolioPositions.firstOrNull {
        it.ticker.equals(ticker, ignoreCase = true) && it.status.equals("MATCHED", ignoreCase = true)
    }
    val matchedPnl = matchedPos?.let { pos ->
        BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, price.takeIf { it > 0.0 } ?: pos.entryPrice)
    }

    val rawVerdict = when {
        matchedPos != null && price > 0.0 && matchedPos.stopLoss > 0.0 && price <= matchedPos.stopLoss ->
            AiVerdict.SELL
        matchedPos != null && price > 0.0 && matchedPos.takeProfit1 > 0.0 && price >= matchedPos.takeProfit1 ->
            AiVerdict.TAKE_PROFIT
        matchedPos != null && (matchedPnl?.second ?: 0.0) >= 8.0 && (bandarDistrib || osc?.stochZone.equals("OVERBOUGHT", ignoreCase = true)) ->
            AiVerdict.TAKE_PROFIT
        hasCriticalVeto || powerPct <= -15 || (ps?.vetoCapped == true && powerPct < 0) ->
            AiVerdict.SELL
        strictBuyAllowed &&
            powerPct >= (minPowerScore + 18).coerceAtMost(82) &&
            (mtfAlignedBullish || bandarAccum || (instReport?.institutionalScore ?: 0) >= 70) ->
            AiVerdict.STRONG_BUY
        strictBuyAllowed &&
            powerPct >= minPowerScore ->
            AiVerdict.BUY
        else -> AiVerdict.HOLD
    }

    val tripleBarrier = lv?.tripleBarrier
    val tbCalibrated = tripleBarrier != null && tripleBarrier.rawSampleCount >= 10
    val tbNegativeExpectancy = tbCalibrated && (
        tripleBarrier.expectedR <= -0.10 ||
            tripleBarrier.probSlPct >= tripleBarrier.probTpPct + 10
        )
    val tbPositiveExpectancy = tbCalibrated &&
        tripleBarrier.expectedR >= 0.20 &&
        tripleBarrier.probTpPct >= 55

    val rawConfidence = buildConfidenceScore(
        powerPct = powerPct,
        pillars = pillars,
        instScore = instReport?.institutionalScore,
        mtfAlignedBullish = mtfAlignedBullish,
        mtfAlignedBearish = mtfAlignedBearish,
        winRatePct = bt?.winRatePct,
        hasAnyVeto = hasAnyVeto
    )
    val baseConfidence = when {
        tbNegativeExpectancy -> (rawConfidence - 8).coerceAtLeast(35)
        tbPositiveExpectancy && !hasAnyVeto -> (rawConfidence + 3).coerceAtMost(95)
        else -> rawConfidence
    }

    val horizonLabel = when (rawVerdict) {
        AiVerdict.STRONG_BUY, AiVerdict.BUY -> when (profile) {
            TradingProfile.DEFENSIVE -> "Defensif 7-21 Hari"
            TradingProfile.SWING -> "Swing 5-14 Hari"
            TradingProfile.AGGRESSIVE -> "Momentum 2-7 Hari"
        }
        AiVerdict.TAKE_PROFIT -> "Realisasi Profit Bertahap"
        AiVerdict.SELL -> "Proteksi Modal / Hindari"
        AiVerdict.HOLD -> "Tunggu Konfirmasi & R:R Ideal"
    }

    val entryPrice = lv?.entryPullbackMa20 ?: price
    val slPrice = lv?.sl1xAtr ?: (entryPrice * 0.95)
    val tp1Price = lv?.tp1 ?: (entryPrice * 1.06)
    val tp2Price = lv?.tp2 ?: (entryPrice * 1.12)
    val bepPrice = lv?.bepAfterTp1
    val chandelierPrice = lv?.trailingStopChandelier

    val executiveSummary = buildString {
        append("$ticker (${BeiPricing.formatPriceIdr(price.takeIf { it > 0.0 })}, ${BeiPricing.formatPercent(detail.changePercent)}) ")
        append("mencatat PowerScore $powerPct/100 (${ps?.rating ?: "NETRAL"})")
        if (pillars != null) {
            append(" dengan pilar dominan ${pillars.dominantSignal ?: "Tren & MTF"} ")
            append("(Tren ${pillars.trendMtf}, Mom ${pillars.momentum}, Bandar ${pillars.bandarmologi}, Fund ${pillars.fundamental}, R:R ${pillars.riskReward}). ")
        } else {
            append(". ")
        }
        if (mtf != null || bandar != null) {
            val mtfTxt = mtf?.let { "MTF 1W=${it.weeklyTrend ?: "-"}/1D=${it.dailyTrend ?: "-"}" }
            val bandarTxt = bandar?.let { "aliran dana ${it.phase ?: "-"} (CMF20 ${fmt(it.cmf20)})" }
            append(listOfNotNull(mtfTxt, bandarTxt).joinToString(" didukung ") + ". ")
        }
        val instBits = mutableListOf<String>()
        qualityOnly?.let { instBits.add("Piotroski F-Score ${it.piotroskiFScore}/9 (${it.earningsQualityGrade.name})") }
        val fvVal = valuationOnly?.blendedIntrinsicValueIdr ?: fairValue.fairValueIdr
        val mosVal = valuationOnly?.marginOfSafetyPct ?: fairValue.marginOfSafetyPct
        if (fvVal != null && mosVal != null) {
            instBits.add("Fair Value ${BeiPricing.formatPriceIdr(fvVal)} (MoS ${BeiPricing.formatPercent(mosVal)})")
        }
        instReport?.smcStructure?.let { smc ->
            instBits.add("Wyckoff ${smc.wyckoffPhase.labelId} & ${smc.structureBias.labelId}")
        }
        if (instBits.isNotEmpty()) {
            append("Audit kuantitatif: ${instBits.joinToString("; ")}. ")
        }
        regime?.let { r ->
            append("Rezim IHSG ${r.status ?: "-"} (eksposur ${((r.exposureScale ?: 0.5) * 100).roundToInt()}%).")
        }
    }.trim()

    val entryGuidance = buildString {
        if (entryPrice > 0.0) {
            val actionPrefix = when (rawVerdict) {
                AiVerdict.STRONG_BUY, AiVerdict.BUY -> "Area pullback MA20 ${BeiPricing.formatPriceIdr(entryPrice)}"
                AiVerdict.HOLD -> "Tunggu pullback ke ${BeiPricing.formatPriceIdr(entryPrice)} atau perbaikan R:R >= ${profile.minNetRiskReward}x"
                AiVerdict.TAKE_PROFIT -> "Tahan entry baru; fokus amankan profit di atas ${BeiPricing.formatPriceIdr(tp1Price)}"
                AiVerdict.SELL -> "Hindari entry baru; tunggu basis support kuat di atas ${BeiPricing.formatPriceIdr(lv?.swingSupport ?: slPrice)}"
            }
            append(actionPrefix)
            lv?.entryFillOdds?.probability?.takeIf { it.isNotBlank() }?.let { prob ->
                append(" (peluang tersentuh: $prob)")
            }
        } else {
            append("Menunggu data harga & fraksi BEI lengkap.")
        }
    }

    val slRiskPct = if (entryPrice > 0.0 && slPrice > 0.0) ((entryPrice - slPrice) / entryPrice) * 100.0 else null
    val stopLossGuidance = buildString {
        if (slPrice > 0.0) {
            append("Wajib SL 1x ATR di ${BeiPricing.formatPriceIdr(slPrice)}")
            if (slRiskPct != null && slRiskPct > 0.0) {
                append(" (-${fmt(slRiskPct, "%")} dari entry)")
            }
            if (chandelierPrice != null && chandelierPrice > 0.0) {
                append(" • Chandelier Trailing ${BeiPricing.formatPriceIdr(chandelierPrice)}")
            }
            if (lv?.arbGapRisk == true) {
                append(" • Waspadai risiko gap ARB (${fmt(lv.arbLimitPct, "%")})")
            }
        } else {
            append("Terapkan batas kerugian maksimal 1x ATR di bawah support terdekat.")
        }
    }

    val takeProfitGuidance = buildString {
        if (tp1Price > 0.0) {
            append("TP1 ${BeiPricing.formatPriceIdr(tp1Price)}")
            if (tp2Price > 0.0) append(" / TP2 ${BeiPricing.formatPriceIdr(tp2Price)}")
            if (netRr > 0.0) append(" (Net R:R ${BeiPricing.formatDecimal(netRr)}x pasca fee 0.40%)")
            if (bepPrice != null && bepPrice > 0.0) {
                append(" • Geser SL ke BEP ${BeiPricing.formatPriceIdr(bepPrice)} setelah TP1")
            }
        } else {
            append("Realisasi profit bertahap di resisten terdekat.")
        }
    }

    val buySellActionPlan = buildString {
        when (rawVerdict) {
            AiVerdict.STRONG_BUY, AiVerdict.BUY -> {
                append("Cicil beli bertahap di area ${BeiPricing.formatPriceIdr(entryPrice)} ")
                if (lotPlan.recommendedLots > 0) {
                    append("dengan ukuran posisi ${lotPlan.recommendedLots} lot (kas ${BeiPricing.formatIdr(lotPlan.totalCashRequiredIdr)}). ")
                } else {
                    append("sesuai alokasi risiko profil ${profile.label}. ")
                }
            }
            AiVerdict.HOLD -> {
                append("Tahan aksi beli agresif untuk profil ${profile.label} (standar min Net R:R ${profile.minNetRiskReward}x). ")
                append("Pantau pullback sehat menuju ${BeiPricing.formatPriceIdr(entryPrice)} atau konfirmasi volume breakout. ")
            }
            AiVerdict.TAKE_PROFIT -> {
                append("Amankan profit bertahap 50% posisi pada area ${BeiPricing.formatPriceIdr(price.takeIf { it > 0.0 } ?: tp1Price)}, ")
                append("lalu kawal sisa lot memakai Chandelier Trailing Stop ${BeiPricing.formatPriceIdr(chandelierPrice ?: bepPrice ?: slPrice)}. ")
            }
            AiVerdict.SELL -> {
                append("Hindari entry baru karena profil risiko/veto belum layak. ")
                append("Jika memegang posisi, disiplin amankan modal di bawah SL ${BeiPricing.formatPriceIdr(slPrice)}. ")
            }
        }
        instReport?.risk?.kellySizing?.let { kelly ->
            if (kelly.hasPositiveEdge && kelly.halfKellyPct > 0.0) {
                append("Half-Kelly optimal ${fmt(kelly.halfKellyPct, "%")} modal (batas ${fmt(kelly.cappedAllocationPct, "%")}). ")
            }
        }
        if (matchedPos != null && matchedPnl != null) {
            append(
                "Posisi Anda (${matchedPos.lots} lot @ ${BeiPricing.formatPriceIdr(matchedPos.entryPrice)}, " +
                    "Net P&L ${BeiPricing.formatPercent(matchedPnl.second)}): " +
                    "jaga SL ${BeiPricing.formatPriceIdr(matchedPos.stopLoss)} & TP1 ${BeiPricing.formatPriceIdr(matchedPos.takeProfit1)}."
            )
        }
    }.trim()

    val bullScenario = buildString {
        val pivotTarget = lv?.swingResistance ?: tp1Price
        append("Jika menembus ${BeiPricing.formatPriceIdr(pivotTarget)} dengan volume >1.5x rata-rata")
        if (vcpPivot?.isVcpSqueeze == true) append(" (ekspansi VCP Squeeze)")
        append(", peluang akselerasi menuju TP2 ${BeiPricing.formatPriceIdr(tp2Price)}.")
    }

    val partialExitPrice = if (entryPrice > 0.0 && tp1Price > 0.0) {
        BeiPricing.roundToBeiFraction(minOf(tp1Price, entryPrice * 1.04))
    } else tp1Price
    val baseScenario = buildString {
        append("Konsolidasi sehat di sekitar MA20/VWAP ${BeiPricing.formatPriceIdr(bandar?.vwap20 ?: entryPrice)} ")
        append("sebelum menguji TP1 ${BeiPricing.formatPriceIdr(tp1Price)} (exit parsial 50% di ${BeiPricing.formatPriceIdr(partialExitPrice)}, sisanya trail Chandelier).")
    }

    val bearScenario = buildString {
        append("Penutupan di bawah SL ${BeiPricing.formatPriceIdr(slPrice)} membatalkan skenario swing ")
        append("dan berisiko menguji support ${BeiPricing.formatPriceIdr(lv?.swingSupport ?: (slPrice * 0.96))}.")
    }

    val bullishDrivers = buildList {
        if (mtfAlignedBullish) {
            add("Konfluensi MTF 1W & 1D searah BULLISH (${mtf?.alignmentLabel ?: "Tren Searah"})")
        }
        if (bandarAccum || (bandar?.cmf20 ?: 0.0) > 0.05) {
            add("Bandarmologi Proxy ${bandar?.phase ?: "Positif"} (CMF20 ${fmt(bandar?.cmf20)}, Vol Spike ${fmt(bandar?.volumeSpikeRatio, "x")})")
        }
        qualityOnly?.takeIf { it.piotroskiFScore >= 6 }?.let {
            add("Kualitas Fundamental Solid: Piotroski F-Score ${it.piotroskiFScore}/9 (Grade ${it.earningsQualityGrade.name})")
        }
        if (valuationOnly?.valuationStatus in listOf("DEEP_VALUE", "UNDERVALUED")) {
            add("Valuasi Atraktif (${valuationOnly?.valuationStatus}): Fair Value ${BeiPricing.formatPriceIdr(valuationOnly?.blendedIntrinsicValueIdr)} (MoS ${BeiPricing.formatPercent(valuationOnly?.marginOfSafetyPct)})")
        } else if (fairValue.valuationStatus in listOf("DEEP_VALUE", "UNDERVALUED") && fairValue.fairValueIdr != null) {
            add("Diskon Nilai Wajar ${BeiPricing.formatPriceIdr(fairValue.fairValueIdr)} (MoS ${BeiPricing.formatPercent(fairValue.marginOfSafetyPct)})")
        }
        instReport?.smcStructure?.takeIf {
            it.structureBias == MarketStructureBias.BULLISH || it.wyckoffPhase == WyckoffPhase.MARKUP || it.wyckoffPhase == WyckoffPhase.ACCUMULATION
        }?.let { smc ->
            val evt = smc.latestStructureEvent?.takeIf { it.type != StructureEventType.NONE }?.type?.labelId
            add("SMC & Wyckoff: ${smc.wyckoffPhase.labelId}${evt?.let { " • $it" }.orEmpty()}")
        }
        if (tbPositiveExpectancy) {
            add(
                "Triple-Barrier 20H positif: Peluang TP ${tripleBarrier.probTpPct}% vs SL ${tripleBarrier.probSlPct}% " +
                    "(E[R] ${String.format(Locale.US, "%+.2fR", tripleBarrier.expectedR)}, N=${tripleBarrier.rawSampleCount})"
            )
        }
        if ((bt?.totalTrades ?: 0) >= 5 && (bt?.profitFactor ?: 0.0) >= 1.2) {
            add("Backtest Walk-Forward positif: Win Rate ${fmt(bt?.winRatePct, "%")}, Profit Factor ${fmt(bt?.profitFactor)}")
        }
        detail.cek?.bullPoints.orEmpty().forEach { add(it) }
    }.distinct().take(4).ifEmpty {
        listOf("PowerScore kuantitatif ${powerPct}/100 dengan rencana level fraksi BEI terukur.")
    }

    val riskWarnings = buildList {
        if (stockbitBigDist) {
            val distDetail = stockbit?.overlayWarning?.takeIf { it.isNotBlank() }
                ?: stockbit?.bandar?.brokerAccDist?.takeIf { it.isNotBlank() }
                ?: "Big Dist"
            add("Distribusi Bandar Stockbit (Big Dist): $distDetail")
        }
        if (defensiveWeeklyBearish) {
            add("Pengaman Profil/Rezim Defensif: Tren mingguan (1W) masih BEARISH/DOWNTREND — entry counter-trend ditahan.")
        }
        vetoReasons.forEach { add("Veto Aktif: $it") }
        if (netRr > 0.0 && netRr < profile.minNetRiskReward) {
            add("Net R:R ${BeiPricing.formatDecimal(netRr)}x di bawah ambang profil ${profile.label} (${profile.minNetRiskReward}x)")
        }
        if (vcpPivot != null && vcpPivot.trapWarning != TrapWarningType.NONE) {
            add("${vcpPivot.trapWarning.labelId}: ${vcpPivot.trapWarning.detailId}")
        }
        if (tbNegativeExpectancy) {
            add(
                "Ekspektasi Triple-Barrier 20H negatif: E[R] ${String.format(Locale.US, "%+.2fR", tripleBarrier.expectedR)} " +
                    "(TP ${tripleBarrier.probTpPct}% vs SL ${tripleBarrier.probSlPct}%, N=${tripleBarrier.rawSampleCount})"
            )
        }
        if (lv?.arbGapRisk == true) {
            add("Risiko gap ARB BEI (${fmt(lv.arbLimitPct, "%")}); hindari posisi terlalu besar.")
        }
        if (forensic.forensicPenaltyPts > 0 || forensic.redFlags.isNotEmpty()) {
            add(forensic.redFlags.firstOrNull() ?: "Penalti Forensik Arus Kas (${forensic.forensicPenaltyPts} poin)")
        }
        if (qualityOnly?.altmanZone == AltmanZone.DISTRESS) {
            add("Altman Z''-Score berada di Zona Tekanan (Distress) — waspadai leverage.")
        }
        if (isDefensiveRegime) {
            add("Rezim IHSG DEFENSIVE — kecilkan ukuran lot dan prioritaskan perlindungan modal.")
        }
        if (stochOverbought || osc?.stochZone.equals("OVERBOUGHT", ignoreCase = true)) {
            add("Pengaman Overbought: Stochastic %K >= 80 (%K ${fmt(latestStochK ?: osc?.stochK)}); rawan pullback jangka pendek.")
        }
        detail.cek?.warnings.orEmpty().forEach { add(it) }
        detail.cek?.bearPoints.orEmpty().forEach { add(it) }
        if (rawVerdict.name in setOf("STRONG_BUY", "BUY")) {
            val slLabel = if (slPrice > 0.0) BeiPricing.formatPriceIdr(slPrice) else "support terdekat"
            add("Skeptis (Pembatal Sinyal): Jika harga jebol $slLabel atau muncul distribusi volume besar, tesis beli otomatis batal — disiplin cut-loss tanpa averaging down.")
        }
    }.distinct().take(5)

    val rawDecision = AiStockDecision(
        ticker = ticker,
        verdict = rawVerdict,
        confidencePct = baseConfidence,
        horizonLabel = horizonLabel,
        executiveSummary = executiveSummary,
        buySellActionPlan = buySellActionPlan,
        entryGuidance = entryGuidance,
        stopLossGuidance = stopLossGuidance,
        takeProfitGuidance = takeProfitGuidance,
        bullScenario = bullScenario,
        baseScenario = baseScenario,
        bearScenario = bearScenario,
        bullishDrivers = bullishDrivers,
        riskWarnings = riskWarnings,
        generatedAtWib = "${nowWibLabel()} • $ON_DEVICE_MODEL_NAME"
    )
    return applyStrictGuardrails(rawDecision, detail, regime, userSettings, stockbit)
}

internal fun GeminiStockAnalyzer.synthesizeOnDeviceScreenerBriefingImpl(
    regime: RegimeResponse?,
    items: List<ScreenerItemDto>,
    syariahOnly: Boolean,
    portfolioPositions: List<PortfolioPositionEntity>,
    tradingProfile: TradingProfile
): AiScreenerBriefing {
    val isDefensive = isDefensiveOrBearishRegime(regime)
    val minScore = if (isDefensive) tradingProfile.minPowerScoreDefensive else tradingProfile.minPowerScoreRiskOn
    val heldTickers = portfolioPositions.map { normalizeTicker(it.ticker) }.toSet()

    val cleanItems = items.filter { normalizeTicker(it.ticker).isNotEmpty() }
    val strongCount = cleanItems.count { isItemEligibleForTopBuy(it, syariahOnly, minScore, tradingProfile.minNetRiskReward) }
    val vetoedCount = cleanItems.count { it.vetoCapped || isAvoidOrSellVerdict(it.verdict) }

    val sectorRows = SevenLayerProEngine.computeSectorRotation(cleanItems)
    val topSectors = sectorRows.take(2)
    val weakSector = sectorRows.lastOrNull()?.takeIf { sectorRows.size >= 3 }

    val marketTone = buildString {
        if (regime != null) {
            append("Rezim IHSG saat ini ${regime.status ?: "-"} (${regime.label ?: "-"}) ")
            regime.close?.let { append("di level ${fmt(it)} (gap SMA ${fmt(regime.gapPct, "%")}). ") } ?: append(". ")
        } else {
            append("Analisis lintas-sektor screener aktif untuk ${cleanItems.size} emiten")
            if (syariahOnly) append(" Syariah DES OJK")
            append(". ")
        }
        append("Ditemukan $strongCount kandidat memenuhi ambang PowerScore >= $minScore dan $vetoedCount emiten terkena Veto risiko.")
    }

    val regimeAdvice = buildString {
        val scalePct = ((regime?.exposureScale ?: 0.5) * 100).roundToInt()
        append("Profil ${tradingProfile.label}: gunakan eksposur maksimal $scalePct% modal dengan standar Net R:R >= ${tradingProfile.minNetRiskReward}x dan skala risiko ${(tradingProfile.riskScale * 100).roundToInt()}%. ")
        if (heldTickers.isNotEmpty()) {
            append("Portofolio aktif sudah memuat ${heldTickers.take(4).joinToString(", ")} — hindari konsentrasi berlebihan pada emiten/sektor yang sama.")
        } else {
            append("Prioritaskan entry pullback terukur dengan disiplin Stop Loss 1x ATR.")
        }
    }

    val sectorFocus = if (topSectors.isNotEmpty()) {
        val leaders = topSectors.joinToString(" & ") { "${it.sector.labelId} (avg skor ${it.avgPowerScore}, RS20H ${BeiPricing.formatPercent(it.avgRs20dPct)})" }
        val laggardNote = weakSector?.let { "; waspadai sektor tertinggal ${it.sector.labelId} (avg skor ${it.avgPowerScore})." } ?: "."
        "Rotasi sektor dipimpin $leaders$laggardNote"
    } else {
        "Rotasi sektor bersifat selektif; fokus pada emiten likuid ber-RS positif terhadap IHSG."
    }

    val eligibleBuys = cleanItems
        .filter { isItemEligibleForTopBuy(it, syariahOnly, minScore, tradingProfile.minNetRiskReward) }
        .sortedWith(
            compareBy<ScreenerItemDto> { normalizeTicker(it.ticker) in heldTickers }
                .thenByDescending { it.powerScore ?: Int.MIN_VALUE }
                .thenByDescending { it.rsIhsg20d ?: Double.NEGATIVE_INFINITY }
        )

    val topBuyItems = eligibleBuys.take(3)
    val pickedBuySet = topBuyItems.map { normalizeTicker(it.ticker) }.toSet()

    val topBuyPicks = topBuyItems.map { item ->
        val t = normalizeTicker(item.ticker)
        val tag = if ((item.powerScore ?: 0) >= 75 && (item.netRiskReward ?: 0.0) >= tradingProfile.minNetRiskReward) "STRONG BUY" else "BELI"
        val rrTxt = item.netRiskReward?.let { "Net R:R ${BeiPricing.formatDecimal(it)}x" } ?: "R:R terjaga"
        val rsTxt = item.rsIhsg20d?.let { "RS20H ${BeiPricing.formatPercent(it)}" } ?: ""
        val lvTxt = if (item.entryPrice != null && item.stopLoss != null && item.takeProfit1 != null) {
            " • Entry ${BeiPricing.formatPriceIdr(item.entryPrice)}, SL ${BeiPricing.formatPriceIdr(item.stopLoss)}, TP1 ${BeiPricing.formatPriceIdr(item.takeProfit1)}"
        } else ""
        AiScreenerPick(
            ticker = t,
            verdictTag = tag,
            rationale = "PowerScore ${item.powerScore ?: "-"}/100, $rrTxt${if (rsTxt.isNotEmpty()) ", $rsTxt" else ""}$lvTxt."
        )
    }

    val watchItems = cleanItems
        .filter {
            normalizeTicker(it.ticker) !in pickedBuySet &&
                (!syariahOnly || it.isSyariah) &&
                !it.vetoCapped &&
                !isAvoidOrSellVerdict(it.verdict)
        }
        .sortedByDescending { it.powerScore ?: Int.MIN_VALUE }
        .take(3)
    val watchSet = watchItems.map { normalizeTicker(it.ticker) }.toSet()

    val watchCandidates = watchItems.map { item ->
        val t = normalizeTicker(item.ticker)
        val rrNote = if ((item.netRiskReward ?: 0.0) < tradingProfile.minNetRiskReward) {
            "menunggu pullback agar Net R:R >= ${tradingProfile.minNetRiskReward}x"
        } else {
            "menunggu konfirmasi volume breakout di area ${BeiPricing.formatPriceIdr(item.entryPrice ?: item.price)}"
        }
        AiScreenerPick(
            ticker = t,
            verdictTag = "PANTAU",
            rationale = "PowerScore ${item.powerScore ?: "-"}/100 (RS20H ${BeiPricing.formatPercent(item.rsIhsg20d)}); $rrNote."
        )
    }

    val avoidItems = cleanItems
        .filter {
            normalizeTicker(it.ticker) !in pickedBuySet &&
                normalizeTicker(it.ticker) !in watchSet &&
                (!syariahOnly || it.isSyariah)
        }
        .filter { it.vetoCapped || isAvoidOrSellVerdict(it.verdict) || (it.powerScore ?: 0) <= -15 }
        .sortedBy { it.powerScore ?: Int.MAX_VALUE }
        .take(3)

    val avoidOrSellPicks = avoidItems.map { item ->
        val t = normalizeTicker(item.ticker)
        val reason = item.vetoReasons.takeIf { it.isNotEmpty() }?.joinToString(", ")
            ?: "PowerScore lemah (${item.powerScore ?: "-"}/100, RS20H ${BeiPricing.formatPercent(item.rsIhsg20d)})"
        AiScreenerPick(
            ticker = t,
            verdictTag = "HINDARI",
            rationale = "Diblokir manajemen risiko: $reason."
        )
    }

    return AiScreenerBriefing(
        marketTone = marketTone,
        regimeAdvice = regimeAdvice,
        sectorFocus = sectorFocus,
        topBuyPicks = topBuyPicks,
        watchCandidates = watchCandidates,
        avoidOrSellPicks = avoidOrSellPicks,
        generatedAtWib = "${nowWibLabel()} • $ON_DEVICE_MODEL_NAME"
    )
}

internal fun GeminiStockAnalyzer.synthesizeOnDevicePortfolioAuditImpl(
    summary: PortfolioSummary,
    regime: RegimeResponse?,
    screenerLookup: Map<String, ScreenerItemDto>,
    tradingProfile: TradingProfile
): AiPortfolioAudit {
    val matched = summary.matchedPositions
    val openOrders = summary.activeOpenOrders
    val isDefensive = isDefensiveOrBearishRegime(regime)

    val overallHealth = buildString {
        if (matched.isEmpty() && openOrders.isEmpty()) {
            append("Portofolio masih kosong (100% kas) sehingga fleksibilitas alokasi modal sangat tinggi. ")
        } else {
            append(
                "Portofolio aktif memuat ${matched.size} posisi MATCHED (modal ${BeiPricing.formatIdr(summary.totalInvestedIdr)}, " +
                    "floating Net P&L ${BeiPricing.formatPercent(summary.totalNetPnlPct)} / ${BeiPricing.formatIdr(summary.totalNetPnlIdr)}) " +
                    "dan ${openOrders.size} antrean OPEN. "
            )
        }
        if (summary.realizedWins + summary.realizedLosses > 0) {
            append("Rekam jejak realisasi: ${summary.realizedWins}W/${summary.realizedLosses}L (${BeiPricing.formatIdr(summary.totalRealizedPnlIdr)}). ")
        }
        append("Profil aktif ${tradingProfile.label} pada rezim IHSG ${regime?.status ?: "NETRAL"}.")
    }

    val nearSlTickers = mutableListOf<String>()
    val vetoedHeldTickers = mutableListOf<String>()
    var maxWeightTicker: String? = null
    var maxWeightPct = 0.0

    val advices = mutableListOf<AiPortfolioPositionAdvice>()

    matched.forEach { pos ->
        val t = normalizeTicker(pos.ticker).ifEmpty { pos.ticker.uppercase(Locale.US) }
        val latest = screenerLookup[t]
        val refPrice = latest?.price ?: pos.lastPrice ?: pos.entryPrice
        val (pnlIdr, pnlPct) = BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, refPrice)
        val posValue = pos.lots * 100.0 * pos.entryPrice
        if (summary.totalInvestedIdr > 0.0) {
            val wPct = (posValue / summary.totalInvestedIdr) * 100.0
            if (wPct > maxWeightPct) {
                maxWeightPct = wPct
                maxWeightTicker = t
            }
        }
        val distToSlPct = if (refPrice > 0.0 && pos.stopLoss > 0.0) ((refPrice - pos.stopLoss) / refPrice) * 100.0 else 99.0
        if (distToSlPct <= 2.5) nearSlTickers.add(t)
        if (latest?.vetoCapped == true) vetoedHeldTickers.add(t)

        val (action, rationale) = when {
            pos.stopLoss > 0.0 && refPrice <= pos.stopLoss -> "CUT_LOSS" to
                "Harga ${BeiPricing.formatPriceIdr(refPrice)} menyentuh/di bawah SL ${BeiPricing.formatPriceIdr(pos.stopLoss)} (Net P&L ${BeiPricing.formatPercent(pnlPct)}). Eksekusi cut-loss disiplin."
            latest?.vetoCapped == true && pnlPct <= -2.0 -> "CUT_LOSS" to
                "Terkena Veto (${latest.vetoReasons.joinToString(", ")}) dengan Net P&L ${BeiPricing.formatPercent(pnlPct)}. Kurangi eksposur sebelum mendekati SL ${BeiPricing.formatPriceIdr(pos.stopLoss)}."
            pos.takeProfit1 > 0.0 && refPrice >= pos.takeProfit1 -> "TAKE_PROFIT" to
                "Target TP1 ${BeiPricing.formatPriceIdr(pos.takeProfit1)} tercapai (Net P&L ${BeiPricing.formatPercent(pnlPct)} / ${BeiPricing.formatIdr(pnlIdr)}). Amankan sebagian profit & naikkan SL ke BEP."
            pnlPct >= 8.0 && (latest?.vetoCapped == true || (latest?.powerScore ?: 60) < 40) -> "TAKE_PROFIT" to
                "Profit solid ${BeiPricing.formatPercent(pnlPct)} saat momentum mulai melemah (PowerScore ${latest?.powerScore ?: "-"}). Pertimbangkan realisasi profit bertahap."
            else -> "HOLD" to
                "Net P&L ${BeiPricing.formatPercent(pnlPct)} (${BeiPricing.formatIdr(pnlIdr)}), harga ${BeiPricing.formatPriceIdr(refPrice)} masih aman di atas SL ${BeiPricing.formatPriceIdr(pos.stopLoss)} menuju TP1 ${BeiPricing.formatPriceIdr(pos.takeProfit1)}."
        }
        advices.add(AiPortfolioPositionAdvice(ticker = t, action = action, rationale = rationale))
    }

    openOrders.forEach { pos ->
        val t = normalizeTicker(pos.ticker).ifEmpty { pos.ticker.uppercase(Locale.US) }
        val latest = screenerLookup[t]
        val refPrice = latest?.price ?: pos.lastPrice ?: pos.entryPrice
        val shouldCancel = latest?.vetoCapped == true ||
            isAvoidOrSellVerdict(latest?.verdict) ||
            (isDefensive && (latest?.powerScore ?: 50) < tradingProfile.minPowerScoreDefensive)
        val (action, rationale) = if (shouldCancel) {
            "BATALKAN_ANTREAN" to
                "Antrean ${pos.orderValidity} @ ${BeiPricing.formatPriceIdr(pos.entryPrice)} sebaiknya dibatalkan: " +
                (latest?.vetoReasons?.takeIf { it.isNotEmpty() }?.joinToString(", ")
                    ?: "PowerScore ${latest?.powerScore ?: "-"} belum memenuhi standar profil ${tradingProfile.label} pada rezim ${regime?.status ?: "saat ini"}.")
        } else {
            "HOLD" to
                "Antrean ${pos.orderValidity} (${pos.lots} lot @ ${BeiPricing.formatPriceIdr(pos.entryPrice)}, harga pasar ${BeiPricing.formatPriceIdr(refPrice)}) masih valid. Pastikan SL ${BeiPricing.formatPriceIdr(pos.stopLoss)} siap jika tereksekusi."
        }
        advices.add(AiPortfolioPositionAdvice(ticker = t, action = action, rationale = rationale))
    }

    val riskAlert = when {
        nearSlTickers.isNotEmpty() ->
            "Peringatan Prioritas: ${nearSlTickers.distinct().joinToString(", ")} berada di/dekat batas Stop Loss (<=2.5%). Pantau ketat eksekusi proteksi modal."
        vetoedHeldTickers.isNotEmpty() ->
            "Peringatan Veto: Posisi ${vetoedHeldTickers.distinct().joinToString(", ")} memicu Veto teknikal/likuiditas. Pertimbangkan pengurangan lot."
        maxWeightTicker != null && maxWeightPct > 35.0 && matched.size >= 2 ->
            "Risiko Konsentrasi: $maxWeightTicker mendominasi ${fmt(maxWeightPct, "%")} modal tertanam. Jaga batas alokasi per saham agar drawdown terkendali."
        isDefensive && matched.isNotEmpty() ->
            "Rezim IHSG DEFENSIVE: Ketatkan trailing stop pada posisi profit dan hindari menambah posisi agresif baru."
        else ->
            "Eksposur risiko terkendali. Pertahankan disiplin SL 1x ATR dan geser SL ke BEP (+0.4% fee) setelah TP1 tersentuh."
    }

    return AiPortfolioAudit(
        overallHealth = overallHealth,
        riskAlert = riskAlert,
        positionAdvices = advices.distinctBy { it.ticker },
        generatedAtWib = "${nowWibLabel()} • $ON_DEVICE_MODEL_NAME"
    )
}

internal fun GeminiStockAnalyzer.answerStockQuestionOnDeviceImpl(
    question: String,
    detail: StockDetailResponse,
    regime: RegimeResponse?,
    decision: AiStockDecision?,
    portfolioPositions: List<PortfolioPositionEntity>,
    userSettings: UserSettings,
    stockbit: StockbitEnrichmentDto? = null
): String {
    val ticker = normalizeTicker(detail.ticker).ifEmpty { detail.ticker.uppercase(Locale.US) }
    val q = question.lowercase(Locale.US)
    val price = detail.price ?: detail.candles.lastOrNull()?.close ?: 0.0
    val lv = detail.levels
    val lotPlan = computeAutoLotPlan(detail, regime, userSettings)
    val bars = detail.candles.toRawBars()
    val sector = IdxIcSector.fromRawSector(detail.sector)
    val fairValue = SevenLayerProEngine.computeFairValue(price.takeIf { it > 0.0 }, detail.fundamental, sector)
    val instReport = if (bars.size >= 15) {
        runCatching {
            InstitutionalQuantEngine.analyze(
                ticker = ticker,
                bars = bars,
                fundamental = detail.fundamental,
                sector = sector,
                currentPrice = price.takeIf { it > 0.0 },
                capitalIdr = userSettings.defaultCapitalIdr,
                winRatePct = detail.backtest?.winRatePct,
                isFca = BeiPricing.isFcaBoard(detail.board)
            )
        }.getOrNull()
    } else null

    val asksTradePlan = q.containsAny("entry", "beli", "sl", "stop loss", "tp", "target", "lot", "r:r", "risk", "risiko", "cut loss", "jual", "chandelier", "kelly")
    val asksFundamental = q.containsAny("fundamental", "valuasi", "fair value", "nilai wajar", "murah", "mahal", "per", "pbv", "roe", "der", "dividen", "piotroski", "forensik", "keuangan")
    val asksTechnical = q.containsAny("smc", "wyckoff", "tren", "trend", "teknikal", "support", "resisten", "bandar", "volume", "vwap", "cmf", "rsi", "macd", "adx", "stoch", "bollinger", "vcp", "order block", "fvg")
    val asksSyariah = q.containsAny("syariah", "halal", "des", "ojk")
    val asksPortfolio = q.containsAny("portofolio", "posisi", "pegang", "hold", "average", "avg", "antrean")
    val asksRegime = q.containsAny("ihsg", "rezim", "regime", "pasar", "makro")

    val activeDecision = decision ?: synthesizeOnDeviceStockDecision(detail, regime, portfolioPositions, userSettings, stockbit)
    val sections = mutableListOf<String>()

    if (asksSyariah) {
        val statusTxt = if (detail.isSyariah) "YA — masuk Daftar Efek Syariah (DES) OJK" else "TIDAK — di luar DES OJK"
        val modeTxt = if (userSettings.syariahOnlyDefault) {
            if (detail.isSyariah) "Lolos filter Mode Syariah aktif Anda." else "Diblokir otomatis oleh Pengaman Syariah Anda (sinyal beli ditahan)."
        } else {
            "Mode Syariah saat ini tidak diaktifkan di pengaturan."
        }
        sections.add("Status Syariah $ticker: $statusTxt (Papan ${detail.board ?: "-"}). $modeTxt")
    }

    if (asksTradePlan) {
        val entry = lv?.entryPullbackMa20 ?: price
        val sl = lv?.sl1xAtr ?: (entry * 0.95)
        val tp1 = lv?.tp1 ?: (entry * 1.06)
        val tp2 = lv?.tp2 ?: (entry * 1.12)
        val netRr = lv?.netRiskRewardRatio ?: lotPlan.riskRewardRatio
        val kellyTxt = instReport?.risk?.kellySizing?.takeIf { it.hasPositiveEdge }?.let {
            " | Half-Kelly: ${fmt(it.halfKellyPct, "%")} (cap ${fmt(it.cappedAllocationPct, "%")})"
        }.orEmpty()
        sections.add(
            "Rencana Eksekusi $ticker (Profil ${userSettings.tradingProfile.label}):\n" +
                "• Verdict: ${activeDecision.verdict.label} (Keyakinan ${activeDecision.confidencePct}%)\n" +
                "• Entry MA20: ${BeiPricing.formatPriceIdr(entry)} | Harga Kini: ${BeiPricing.formatPriceIdr(price.takeIf { it > 0.0 })}\n" +
                "• Stop Loss Wajib (1x ATR): ${BeiPricing.formatPriceIdr(sl)}" +
                (lv?.trailingStopChandelier?.let { " | Chandelier Trailing: ${BeiPricing.formatPriceIdr(it)}" }.orEmpty()) + "\n" +
                "• Target TP1 / TP2: ${BeiPricing.formatPriceIdr(tp1)} / ${BeiPricing.formatPriceIdr(tp2)} (Net R:R ${BeiPricing.formatDecimal(netRr)}x pasca fee 0.40%)\n" +
                "• Sizing: ${activeDecision.recommendedLots} lot (kas ${BeiPricing.formatIdr(activeDecision.estimatedCapitalIdr)})$kellyTxt"
        )
    }

    if (asksFundamental) {
        val f = detail.fundamental
        val quality = instReport?.quality ?: f?.let { runCatching { InstitutionalQuantEngine.evaluateFundamentalQuality(it, sector) }.getOrNull() }
        val valRpt = instReport?.valuation ?: f?.let { runCatching { InstitutionalQuantEngine.evaluateIntrinsicValuation(price.takeIf { p -> p > 0.0 }, it, sector) }.getOrNull() }
        if (f != null) {
            val fvIdr = valRpt?.blendedIntrinsicValueIdr ?: fairValue.fairValueIdr
            val mosPct = valRpt?.marginOfSafetyPct ?: fairValue.marginOfSafetyPct
            val valStatus = valRpt?.valuationStatus ?: fairValue.valuationStatus
            sections.add(
                "Fundamental & Valuasi $ticker (${sector.labelId}):\n" +
                    "• PER ${fmt(f.per, "x")} | PBV ${fmt(f.pbv, "x")} | ROE ${fmt(f.roePct, "%")} | DER ${fmt(f.derRatio, "x")} | Div Yield ${fmt(f.dividendYieldPct, "%")}\n" +
                    (quality?.let { "• Piotroski F-Score: ${it.piotroskiFScore}/9 (${it.piotroskiLabel}) | Grade ${it.earningsQualityGrade.name} | Altman: ${it.altmanZone.labelId}\n" }.orEmpty()) +
                    "• Nilai Wajar: ${BeiPricing.formatPriceIdr(fvIdr)} (MoS ${BeiPricing.formatPercent(mosPct)}, status $valStatus)"
            )
        } else {
            sections.add("Data fundamental $ticker belum tersedia lengkap dari feed saat ini; prioritaskan disiplin teknikal dan SL ${BeiPricing.formatPriceIdr(lv?.sl1xAtr)}.")
        }
    }

    if (asksTechnical) {
        val mtf = detail.multiTimeframe
        val osc = detail.oscillators
        val b = detail.bandarmologi
        val smc = instReport?.smcStructure
        sections.add(
            "Teknikal, Bandarmologi & SMC $ticker:\n" +
                "• MTF: 1W=${mtf?.weeklyTrend ?: "-"}, 1D=${mtf?.dailyTrend ?: "-"} (${mtf?.alignmentLabel ?: mtf?.alignment ?: "-"})\n" +
                "• Osilator: ADX14=${fmt(osc?.adx14)} (${osc?.trendStrength ?: "-"}), Stoch %K=${fmt(osc?.stochK)} (${osc?.stochZone ?: "-"}), OBV=${osc?.obvTrend ?: "-"}\n" +
                "• Bandarmologi Proxy: ${b?.phase ?: "-"} | VWAP20=${BeiPricing.formatPriceIdr(b?.vwap20)} | CMF20=${fmt(b?.cmf20)} | Vol Spike=${fmt(b?.volumeSpikeRatio, "x")}\n" +
                (if (stockbit?.available == true) {
                    val sb = stockbit.bandar
                    val ob = stockbit.orderbook
                    val warnTxt = stockbit.overlayWarning?.takeIf { it.isNotBlank() }?.let { " | Warning: $it" }.orEmpty()
                    "• Live Stockbit: AccDist=${sb?.brokerAccDist ?: "-"} (Top1=${sb?.top1AccDist ?: "-"}, Top3=${sb?.top3AccDist ?: "-"}, Top5=${sb?.top5AccDist ?: "-"}) | NetForeign=${BeiPricing.formatIdr(sb?.netForeignValue ?: ob?.netForeign)}$warnTxt\n"
                } else "") +
                (smc?.let {
                    val ob = it.latestBullishOrderBlock?.let { z -> "Bullish OB ${BeiPricing.formatPriceIdr(z.lowPrice)}–${BeiPricing.formatPriceIdr(z.highPrice)}" } ?: "-"
                    "• SMC & Wyckoff: ${it.wyckoffPhase.labelId} | ${it.structureBias.labelId} | $ob\n"
                }.orEmpty()) +
                "• Support/Resisten: ${BeiPricing.formatPriceIdr(lv?.swingSupport)} / ${BeiPricing.formatPriceIdr(lv?.swingResistance)} | SL Wajib: ${BeiPricing.formatPriceIdr(lv?.sl1xAtr)}"
        )
    }

    if (asksPortfolio) {
        val held = portfolioPositions.filter { it.ticker.equals(ticker, ignoreCase = true) }
        if (held.isEmpty()) {
            sections.add("Anda belum memiliki posisi MATCHED atau antrean OPEN pada $ticker. Jika ingin masuk, gunakan area ${activeDecision.entryGuidance} dengan SL wajib ${BeiPricing.formatPriceIdr(lv?.sl1xAtr)}.")
        } else {
            val lines = held.joinToString("\n") { pos ->
                val ref = price.takeIf { it > 0.0 } ?: pos.lastPrice ?: pos.entryPrice
                val (pnlIdr, pnlPct) = if (pos.status.equals("MATCHED", ignoreCase = true)) {
                    BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, ref)
                } else 0.0 to 0.0
                "• ${pos.status} ${pos.lots} lot @ ${BeiPricing.formatPriceIdr(pos.entryPrice)} | Net P&L ${BeiPricing.formatPercent(pnlPct)} (${BeiPricing.formatIdr(pnlIdr)}) | SL ${BeiPricing.formatPriceIdr(pos.stopLoss)} | TP1 ${BeiPricing.formatPriceIdr(pos.takeProfit1)}"
            }
            sections.add("Posisi Portofolio Anda pada $ticker:\n$lines")
        }
    }

    if (asksRegime) {
        if (regime != null) {
            sections.add(
                "Rezim Pasar IHSG: ${regime.status ?: "-"} (${regime.label ?: "-"}) di level ${fmt(regime.close)} " +
                    "(eksposur ideal ${((regime.exposureScale ?: 0.5) * 100).roundToInt()}%). ${regime.reason.orEmpty()}"
            )
        } else {
            sections.add("Data rezim IHSG belum termuat penuh; gunakan alokasi modal konservatif dengan SL ketat ${BeiPricing.formatPriceIdr(lv?.sl1xAtr)}.")
        }
    }

    if (sections.isEmpty()) {
        sections.add(
            "Ringkasan Kuantitatif $ticker — Verdict ${activeDecision.verdict.label} (${activeDecision.confidencePct}%):\n" +
                "${activeDecision.executiveSummary}\n\n" +
                "Rencana Aksi: ${activeDecision.buySellActionPlan}\n" +
                "• Entry: ${activeDecision.entryGuidance}\n" +
                "• Stop Loss Wajib: ${activeDecision.stopLossGuidance}\n" +
                "• Take Profit: ${activeDecision.takeProfitGuidance}" +
                (activeDecision.riskWarnings.firstOrNull()?.let { "\n• Risiko Utama: $it" }.orEmpty())
        )
    }

    return sections.joinToString("\n\n") + "\n\n— $ON_DEVICE_MODEL_NAME"
}

internal fun buildConfidenceScore(
    powerPct: Int,
    pillars: PillarScoresDto?,
    instScore: Int?,
    mtfAlignedBullish: Boolean,
    mtfAlignedBearish: Boolean,
    winRatePct: Double?,
    hasAnyVeto: Boolean
): Int {
    var score = if (pillars != null) {
        val pillarAvg = (pillars.trendMtf + pillars.momentum + pillars.bandarmologi + pillars.fundamental + pillars.riskReward) / 5.0
        ((powerPct * 0.55) + (pillarAvg * 0.45)).roundToInt()
    } else {
        powerPct
    }
    if (instScore != null) {
        score = ((score * 0.7) + (instScore * 0.3)).roundToInt()
    }
    if (mtfAlignedBullish) score += 6
    if (mtfAlignedBearish) score -= 8
    if (winRatePct != null && winRatePct >= 58.0) score += 4
    if (hasAnyVeto) score = score.coerceAtMost(52)
    return score.coerceIn(35, 92)
}

internal fun List<CandleDto>.toRawBars(): List<RawBar> = mapNotNull { c ->
    val o = c.open ?: return@mapNotNull null
    val h = c.high ?: return@mapNotNull null
    val l = c.low ?: return@mapNotNull null
    val cl = c.close ?: return@mapNotNull null
    if (!o.isFinite() || !h.isFinite() || !l.isFinite() || !cl.isFinite() || cl <= 0.0) return@mapNotNull null
    RawBar(
        timestamp = c.timestamp,
        open = o,
        high = h,
        low = l,
        close = cl,
        volume = (c.volume ?: 0L).coerceAtLeast(0L)
    )
}

internal fun String.containsAny(vararg keywords: String): Boolean = keywords.any { this.contains(it) }
