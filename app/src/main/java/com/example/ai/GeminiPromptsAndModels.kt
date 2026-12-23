package com.example.ai

import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.StockbitEnrichmentDto
import com.example.domain.BeiPricing
import com.example.domain.WibDateFormatters
import com.example.ui.viewmodel.PortfolioSummary
import com.squareup.moshi.JsonClass
import java.util.Date
import java.util.Locale

internal const val ON_DEVICE_MODEL_NAME = "SahamBot Quant-AI Engine (On-Device)"

internal const val STOCK_PROXY_SYSTEM_PROMPT =
    "Anda adalah Senior Analis Kuantitatif saham BEI/IDX. " +
        "Sintesis data (Rezim IHSG, 5 Pilar, PowerScore, Veto, Entry/SL/TP BEI, MTF 1W+1D, Osilator, Bandarmologi Proxy & Live Stockbit, Fundamental/Keystats, Backtest, Portofolio) " +
        "menjadi satu objek JSON valid dengan key persis: verdict (STRONG_BUY|BUY|HOLD|TAKE_PROFIT|SELL), confidencePct (integer 0-100), " +
        "horizonLabel, executiveSummary, buySellActionPlan, entryGuidance, stopLossGuidance, takeProfitGuidance, " +
        "bullScenario, baseScenario, bearScenario, bullishDrivers (array maks 3 string), riskWarnings (array maks 3 string). " +
        "Gunakan bahasa Indonesia ringkas dan berbasis angka data. Patuhi Veto aktif dan aturan Syariah."

internal const val SCREENER_PROXY_SYSTEM_PROMPT =
    "Anda adalah Kepala Riset Ekuitas BEI. Kurasi daftar screener dan rezim IHSG menjadi satu objek JSON valid dengan key persis: " +
        "marketTone, regimeAdvice, sectorFocus, topBuyPicks, watchCandidates, avoidOrSellPicks " +
        "(masing-masing array maks 3 objek berisi ticker, verdictTag, rationale). Hanya gunakan ticker yang ada pada data masukan."

internal const val PORTFOLIO_PROXY_SYSTEM_PROMPT =
    "Anda adalah Manajer Risiko Portofolio BEI. Evaluasi posisi MATCHED dan antrean OPEN dibanding SL, TP1, P&L bersih, dan rezim IHSG " +
        "menjadi satu objek JSON valid dengan key persis: overallHealth, riskAlert, positionAdvices " +
        "(array objek berisi ticker, action [HOLD|TAKE_PROFIT|CUT_LOSS|BATALKAN_ANTREAN], rationale)."

internal const val CHAT_PROXY_SYSTEM_PROMPT =
    "Anda adalah AI Analisator Saham BEI di SahamBot. Jawab ringkas dan terstruktur dalam bahasa Indonesia " +
        "berdasarkan data aktual saham di konteks awal. Selalu sebutkan batas Stop Loss jika membahas aksi beli/jual."

@JsonClass(generateAdapter = true)
internal data class RawAiStockDecisionJson(
    val verdict: String? = null,
    val confidencePct: Double? = null,
    val horizonLabel: String? = null,
    val executiveSummary: String? = null,
    val buySellActionPlan: String? = null,
    val entryGuidance: String? = null,
    val stopLossGuidance: String? = null,
    val takeProfitGuidance: String? = null,
    val bullScenario: String? = null,
    val baseScenario: String? = null,
    val bearScenario: String? = null,
    val bullishDrivers: List<String>? = null,
    val riskWarnings: List<String>? = null
)

@JsonClass(generateAdapter = true)
internal data class RawAiScreenerPickJson(
    val ticker: String? = null,
    val verdictTag: String? = null,
    val rationale: String? = null
)

@JsonClass(generateAdapter = true)
internal data class RawAiScreenerBriefingJson(
    val marketTone: String? = null,
    val regimeAdvice: String? = null,
    val sectorFocus: String? = null,
    val topBuyPicks: List<RawAiScreenerPickJson>? = null,
    val watchCandidates: List<RawAiScreenerPickJson>? = null,
    val avoidOrSellPicks: List<RawAiScreenerPickJson>? = null
)

@JsonClass(generateAdapter = true)
internal data class RawAiPortfolioAdviceJson(
    val ticker: String? = null,
    val action: String? = null,
    val rationale: String? = null
)

@JsonClass(generateAdapter = true)
internal data class RawAiPortfolioAuditJson(
    val overallHealth: String? = null,
    val riskAlert: String? = null,
    val positionAdvices: List<RawAiPortfolioAdviceJson>? = null
)

internal data class StockChatContext(
    val detail: StockDetailResponse,
    val regime: RegimeResponse?,
    val decision: AiStockDecision?,
    val portfolioPositions: List<PortfolioPositionEntity>,
    val userSettings: UserSettings,
    val stockbit: StockbitEnrichmentDto? = null
)

internal fun GeminiStockAnalyzer.buildStockAnalysisPromptImpl(
    detail: StockDetailResponse,
    regime: RegimeResponse?,
    portfolioPositions: List<PortfolioPositionEntity>,
    userSettings: UserSettings,
    stockbit: StockbitEnrichmentDto? = null
): String = buildString {
    val profile = userSettings.tradingProfile
    val lotPlan = computeAutoLotPlan(detail, regime, userSettings)

    appendLine("=== PROFIL EMITEN & STRATEGI PENGGUNA ===")
    appendLine("Ticker: ${detail.ticker} | Nama: ${detail.name ?: "-"} | Sektor: ${detail.sector ?: "-"} | Papan: ${detail.board ?: "-"}")
    appendLine("Status Syariah DES OJK: ${if (detail.isSyariah) "YA (Syariah)" else "TIDAK (Non-Syariah)"} | Mode Syariah User: ${userSettings.syariahOnlyDefault}")
    appendLine("Profil Strategi Aktif: ${profile.label} (${profile.shortDesc})")
    appendLine("Parameter Risiko Profil: Min Net R:R=${profile.minNetRiskReward}x | Skala Risiko=${(profile.riskScale * 100).toInt()}% | Min PowerScore Risk-On=${profile.minPowerScoreRiskOn} / Defensif=${profile.minPowerScoreDefensive}")
    appendLine("Mandat Analisis Risiko Gemini: ${profileRiskDirective(profile)}")
    appendLine("Harga: ${detail.price ?: "n/a"} | Perubahan: ${fmt(detail.changePercent, "%")} | Data per: ${detail.asOf ?: "n/a"} | Intraday: ${detail.isIntradayBar}")
    if (detail.fiftyTwoWeekHigh != null && detail.fiftyTwoWeekLow != null) {
        appendLine("Rentang 52 Minggu: Low=${fmt(detail.fiftyTwoWeekLow)} | High=${fmt(detail.fiftyTwoWeekHigh)} | Jarak dari 52W High=${fmt(detail.distFrom52wHighPct, "%")}")
    }
    appendLine("Preferensi Modal User: Rp ${userSettings.defaultCapitalIdr.toLong()} | Risiko per Trade: ${userSettings.defaultRiskPct}% | Lot Rekomendasi Terskala Rezim: ${lotPlan.recommendedLots} lot (Kas Rp ${lotPlan.totalCashRequiredIdr.toLong()})")

    appendLine("\n=== REZIM PASAR IHSG ===")
    if (regime != null) {
        appendLine("Status: ${regime.status ?: "-"} (${regime.label ?: "-"}) | Skala Eksposur: ${fmt(regime.exposureScale)} | IHSG: ${fmt(regime.close)} (SMA50=${fmt(regime.sma50)}, SMA200=${fmt(regime.sma200)}, Gap=${fmt(regime.gapPct, "%")}, Vol20=${fmt(regime.vol20Pct, "%")})")
        appendLine("Catatan Rezim: ${regime.reason ?: "-"}")
    } else {
        appendLine("Data Rezim IHSG belum termuat.")
    }

    appendLine("\n=== SKOR 5 PILAR, POWERSCORE, VETO & AUDIT KELAYAKAN ===")
    val ps = detail.powerScore
    val cek = detail.cek
    appendLine("PowerScore: ${ps?.pct ?: "n/a"}/100 (${ps?.rating ?: "-"}) | Veto Capped: ${ps?.vetoCapped == true}")
    detail.pillarScores?.let { p ->
        appendLine("Skor 5 Pilar (0-100): Tren&MTF=${p.trendMtf} | Momentum=${p.momentum} | Bandarmologi=${p.bandarmologi} | Fundamental=${p.fundamental} | Risk/Reward=${p.riskReward} | Pilar Terkuat=${p.dominantSignal ?: "-"}")
    }
    ps?.vetoReasons?.takeIf { it.isNotEmpty() }?.let { appendLine("Alasan Veto: ${it.joinToString(" | ")}") }
    appendLine("Cek Verdict: ${cek?.verdict ?: "-"} (Points: ${cek?.points ?: "n/a"})")
    cek?.bullPoints?.takeIf { it.isNotEmpty() }?.let { appendLine("Poin Bullish: ${it.joinToString("; ")}") }
    cek?.bearPoints?.takeIf { it.isNotEmpty() }?.let { appendLine("Poin Bearish: ${it.joinToString("; ")}") }
    cek?.warnings?.takeIf { it.isNotEmpty() }?.let { appendLine("Warnings: ${it.joinToString("; ")}") }

    appendLine("\n=== LEVEL TRADE PLAN & FRAKSI BEI ===")
    detail.levels?.let { lv ->
        appendLine("Entry MA20: ${lv.entryPullbackMa20 ?: "n/a"} | SL 1xATR: ${lv.sl1xAtr ?: "n/a"} | BEP (+0.4% fee): ${lv.bepAfterTp1 ?: "n/a"} | Chandelier Trailing Stop: ${lv.trailingStopChandelier ?: "n/a"}")
        appendLine("TP1: ${lv.tp1 ?: "n/a"} | TP2: ${lv.tp2 ?: "n/a"} | Net R:R (setelah fee 0.40%): ${fmt(lv.netRiskRewardRatio, "x")} | POC 60H: ${lv.poc60d ?: "n/a"}")
        appendLine("Swing Support: ${lv.swingSupport ?: "n/a"} | Swing Resistance: ${lv.swingResistance ?: "n/a"} | Batas ARB BEI: ${fmt(lv.arbLimitPct, "%")} | ARB Gap Risk: ${lv.arbGapRisk}")
        lv.entryFillOdds?.let { odds ->
            appendLine("Peluang Entry Tersentuh: ${odds.probability ?: "-"} (Target ${odds.targetEntry ?: "n/a"}, Jarak ${fmt(odds.distAtr, " ATR")}, Berlaku ${odds.expiryDays ?: 5} hari)")
        }
        val entryRef = lv.entryPullbackMa20 ?: detail.price
        val tp1Ref = lv.tp1
        if (entryRef != null && entryRef > 0.0 && tp1Ref != null && tp1Ref > 0.0) {
            val partialTarget = BeiPricing.roundToBeiFraction(minOf(tp1Ref, entryRef * 1.04))
            appendLine("Standar Exit Parsial 2-Segmen (exit_partial): Jual 50% di ${BeiPricing.formatPriceIdr(partialTarget)} (min(TP1, Entry*1.04) fraksi BEI), trail sisa 50% dengan Chandelier Stop, evaluasi posisi >= 5 hari bursa.")
        }
        lv.tripleBarrier?.let { tb ->
            appendLine("\n=== KALIBRASI PROBABILITAS TRIPLE-BARRIER (${tb.horizonDays} HARI BURSA) ===")
            appendLine(
                "P(TP)=${tb.probTpPct}% | P(SL)=${tb.probSlPct}% | P(Timeout)=${tb.probTimeoutPct}% | " +
                    "E[R]=${String.format(Locale.US, "%+.2fR", tb.expectedR)} | Median Resolve=${tb.medianResolveDays}H | " +
                    "Sampel N=${tb.rawSampleCount} (Match=${tb.matchTier}, Kalibrasi=${tb.confidenceTier})"
            )
        }
    } ?: appendLine("Level teknikal tidak tersedia.")

    appendLine("\n=== MULTI-TIMEFRAME (1W + 1D) & DIVERGENCE ===")
    detail.multiTimeframe?.let { mtf ->
        appendLine("Weekly Trend: ${mtf.weeklyTrend ?: "-"} | Weekly RSI14: ${fmt(mtf.weeklyRsi14)} | Weekly MACD Hist: ${fmt(mtf.weeklyMacdHist)}")
        appendLine("Daily Trend: ${mtf.dailyTrend ?: "-"} | Alignment: ${mtf.alignment ?: "-"} (${mtf.alignmentLabel ?: "-"})")
        appendLine("Divergence: ${mtf.divergence ?: "NONE"} | Catatan: ${mtf.divergenceNote ?: "-"}")
    } ?: appendLine("Data MTF tidak tersedia.")

    appendLine("\n=== INDIKATOR PRO (ADX, STOCHASTIC, BOLLINGER, POLA CANDLE, OBV) ===")
    detail.oscillators?.let { osc ->
        appendLine("ADX14: ${fmt(osc.adx14)} (+DI=${fmt(osc.plusDi14)}, -DI=${fmt(osc.minusDi14)}, Kekuatan=${osc.trendStrength ?: "-"})")
        appendLine("Stochastic (14,3,3): %K=${fmt(osc.stochK)}, %D=${fmt(osc.stochD)}, Zona=${osc.stochZone ?: "-"}")
        appendLine("Bollinger (20,2): Upper=${fmt(osc.bbUpper)}, Mid=${fmt(osc.bbMiddle)}, Lower=${fmt(osc.bbLower)}, Width=${fmt(osc.bbWidthPct, "%")}, Posisi=${fmt(osc.bbPositionPct, "%")}, BB Squeeze=${osc.isBollingerSqueeze}")
        appendLine("Pola Candle Terkini: ${osc.candlePattern ?: "Tidak ada pola ekstrem"} (${osc.candlePatternBias ?: "-"}) | OBV Trend: ${osc.obvTrend ?: "-"}")
    } ?: appendLine("Data osilator pro tidak tersedia.")

    appendLine("\n=== BANDARMOLOGI PROXY (VWAP, CMF, VOLUME SPIKE) ===")
    detail.bandarmologi?.let { b ->
        appendLine("Fase: ${b.phase ?: "-"} | VWAP20: ${fmt(b.vwap20)} | VWAP60: ${fmt(b.vwap60)} | Harga vs VWAP20: ${fmt(b.priceVsVwapPct, "%")}")
        appendLine("CMF20: ${fmt(b.cmf20)} | Volume Spike Ratio: ${fmt(b.volumeSpikeRatio, "x")} | Up/Down Vol Ratio: ${fmt(b.upDownVolRatio)} | OBV: ${b.obvTrend ?: "-"}")
        appendLine("Ringkasan Aliran Dana: ${b.summaryNote ?: "-"}")
    } ?: appendLine("Data bandarmologi proxy tidak tersedia.")

    if (stockbit?.available == true) {
        appendLine("\n=== DATA LIVE STOCKBIT (BANDARMOLOGY, ORDERBOOK & KEYSTATS) ===")
        stockbit.bandar?.let { sb ->
            appendLine(
                "Broker AccDist: ${sb.brokerAccDist ?: "-"} | Top1=${sb.top1AccDist ?: "-"} | Top3=${sb.top3AccDist ?: "-"} | Top5=${sb.top5AccDist ?: "-"}"
            )
            appendLine(
                "Net Foreign Value: ${BeiPricing.formatIdr(sb.netForeignValue)} | Buyer=${sb.totalBuyer} vs Seller=${sb.totalSeller} | Avg=${fmt(sb.average)}"
            )
        }
        stockbit.orderbook?.let { ob ->
            appendLine(
                "Orderbook: Last=${fmt(ob.lastPrice)} | ARA=${fmt(ob.ara)} | ARB=${fmt(ob.arb)} | Net Foreign=${BeiPricing.formatIdr(ob.netForeign)}"
            )
        }
        stockbit.keystats?.let { ks ->
            appendLine(
                "Keystats Stockbit: PER=${fmt(ks.peRatio, "x")} | PBV=${fmt(ks.pbv, "x")} | ROE=${fmt(ks.roe, "%")} | DER=${fmt(ks.der, "x")}"
            )
        }
        stockbit.overlayWarning?.takeIf { it.isNotBlank() }?.let { warn ->
            appendLine("Peringatan Overlay Stockbit: $warn")
        }
    }

    appendLine("\n=== BACKTEST WALK-FORWARD HISTORIS (NET FEE BEI) ===")
    detail.backtest?.let { bt ->
        appendLine("Total Trade: ${bt.totalTrades} (Menang=${bt.wins}, Kalah=${bt.losses}) | Win Rate: ${fmt(bt.winRatePct, "%")} | Profit Factor: ${fmt(bt.profitFactor)} | Expectancy: ${fmt(bt.expectancyPct, "%")}/trade")
        appendLine("Avg Net Return: ${fmt(bt.avgReturnNetPct, "%")} | Kumulatif: ${fmt(bt.cumulativeReturnPct, "%")} | Max Drawdown: ${fmt(bt.maxDrawdownPct, "%")} | Sampel: ${bt.sampleDays} hari")
        appendLine("Catatan Strategi: ${bt.strategyNote ?: "-"}")
    } ?: appendLine("Data backtest tidak tersedia.")

    appendLine("\n=== FUNDAMENTAL & VALUASI ===")
    detail.fundamental?.let { f ->
        appendLine("Skor Fundamental: ${f.scorePct ?: "n/a"}% (Penalti Forensik: ${f.forensicPenalty ?: 0}) | Catatan: ${f.filingNote ?: "-"}")
        appendLine("PER TTM: ${fmt(f.per, "x")} | Forward PER: ${fmt(f.forwardPer, "x")} | PBV: ${fmt(f.pbv, "x")} | ROE: ${fmt(f.roePct, "%")}")
        appendLine("DER: ${fmt(f.derRatio, "x")} | Div Yield: ${fmt(f.dividendYieldPct, "%")} | NPM: ${fmt(f.npmPct, "%")} | FCF Yield: ${fmt(f.fcfYieldPct, "%")}")
        if (f.highlights.isNotEmpty()) appendLine("Highlights: ${f.highlights.joinToString("; ")}")
        f.bankRatios?.let { br ->
            appendLine("Rasio Bank OJK: NIM=${fmt(br.nimPct, "%")}, NPF=${fmt(br.npfGrossPct, "%")}, CAR=${fmt(br.carPct, "%")}, CASA=${fmt(br.casaPct, "%")}")
        }
    } ?: appendLine("Data fundamental tidak tersedia.")

    val matchingPositions = portfolioPositions.filter { it.ticker.equals(detail.ticker, ignoreCase = true) }
    appendLine("\n=== POSISI PORTOFOLIO PENGGUNA PADA ${detail.ticker} ===")
    if (matchingPositions.isEmpty()) {
        appendLine("Pengguna belum memiliki posisi atau antrean aktif pada ${detail.ticker}.")
    } else {
        matchingPositions.forEach { pos ->
            val refPrice = detail.price ?: pos.lastPrice ?: pos.entryPrice
            val (pnlIdr, pnlPct) = if (pos.status == "MATCHED") {
                BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, refPrice)
            } else 0.0 to 0.0
            appendLine(
                "Status=${pos.status} (${pos.orderValidity}) | Lot=${pos.lots} | Entry=${pos.entryPrice} | " +
                    "SL=${pos.stopLoss} | TP1=${pos.takeProfit1} | Net P&L=${fmt(pnlPct, "%")} (Rp ${pnlIdr.toLong()})"
            )
        }
    }

    val recentCandles = detail.candles.takeLast(3)
    if (recentCandles.isNotEmpty()) {
        appendLine("\n=== 3 BAR HARGA TERAKHIR ===")
        recentCandles.forEach { c ->
            appendLine("${c.timestamp}: O=${fmt(c.open)} H=${fmt(c.high)} L=${fmt(c.low)} C=${fmt(c.close)} Vol=${c.volume ?: 0} RSI14=${fmt(c.rsi14)}")
        }
    }

    appendLine("\n=== MANDAT HOSTILE QUANT REVIEWER (SKEPTIS) ===")
    appendLine("Pada bearScenario dan riskWarnings, wajib berperan sebagai manajer risiko skeptis: cari 1-2 alasan terkuat mengapa setup ini bisa gagal (mis. distribusi tersembunyi, R:R sempit, volatilitas tinggi, atau rezim pasar lemah) dan sebutkan level harga/kondisi pembatal spesifik.")
}

internal fun GeminiStockAnalyzer.buildScreenerBriefingPromptImpl(
    regime: RegimeResponse?,
    items: List<ScreenerItemDto>,
    syariahOnly: Boolean,
    portfolioPositions: List<PortfolioPositionEntity>,
    tradingProfile: TradingProfile
): String = buildString {
    appendLine("=== KONTEKS PASAR, PROFIL STRATEGI & FILTER ===")
    appendLine("Profil Strategi: ${tradingProfile.label} (${tradingProfile.shortDesc}) | Min Net R:R=${tradingProfile.minNetRiskReward}x | Skala Risiko=${(tradingProfile.riskScale * 100).toInt()}%")
    appendLine("Mandat Kurasi Profil: ${profileRiskDirective(tradingProfile)}")
    appendLine("Filter Syariah Only Aktif: $syariahOnly | Total Saham Lolos Filter: ${items.size}")
    if (regime != null) {
        appendLine("Rezim IHSG: ${regime.status ?: "-"} (${regime.label ?: "-"}) | Exposure Scale: ${fmt(regime.exposureScale)} | Catatan: ${regime.reason ?: "-"}")
    }

    val sectorStats = items
        .groupBy { it.sector?.takeIf { s -> s.isNotBlank() } ?: "Lainnya" }
        .mapValues { (_, list) ->
            val avgScore = list.mapNotNull { it.powerScore }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
            val avgRs = list.mapNotNull { it.rsIhsg20d }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
            Triple(list.size, avgScore, avgRs)
        }
        .entries
        .sortedByDescending { it.value.second }
    if (sectorStats.isNotEmpty()) {
        appendLine("\n=== RINGKASAN ROTASI SEKTOR ===")
        sectorStats.take(6).forEach { (sec, stats) ->
            appendLine("$sec (${stats.first} emiten): Avg PowerScore=${fmt(stats.second)} | Avg RS20H=${fmt(stats.third, "%")}")
        }
    }

    if (portfolioPositions.isNotEmpty()) {
        val heldSummary = portfolioPositions.joinToString(", ") { "${it.ticker}(${it.status} ${it.lots}L)" }
        appendLine("\n=== POSISI PORTOFOLIO AKTIF PENGGUNA (HINDARI OVER-CONCENTRATION) ===")
        appendLine(heldSummary)
    }

    val topCandidates = items
        .sortedByDescending { it.powerScore ?: Int.MIN_VALUE }
        .take(12)
    val vetoedOrWeak = items
        .filter { it.vetoCapped || isAvoidOrSellVerdict(it.verdict) }
        .take(5)
    val samplePool = (topCandidates + vetoedOrWeak).distinctBy { it.ticker }

    appendLine("\n=== DATA KANDIDAT SCREENER ===")
    samplePool.forEach { item ->
        appendLine(
            "${item.ticker} (${item.name ?: "-"} | ${item.sector ?: "-"}) | Syariah=${item.isSyariah} | Harga=${fmt(item.price)} (${fmt(item.changePercent, "%")}) | " +
                "Verdict=${item.verdict ?: "-"} | PowerScore=${item.powerScore ?: "n/a"} | RS20H=${fmt(item.rsIhsg20d, "%")} | " +
                "Net R:R=${fmt(item.netRiskReward, "x")} | Pattern=${item.candlePattern ?: "-"} | " +
                "Entry=${fmt(item.entryPrice)} SL=${fmt(item.stopLoss)} TP1=${fmt(item.takeProfit1)} | " +
                "Veto=${item.vetoCapped} [${item.vetoReasons.joinToString(", ")}]"
        )
    }
}

internal fun GeminiStockAnalyzer.buildPortfolioAuditPromptImpl(
    summary: PortfolioSummary,
    regime: RegimeResponse?,
    screenerLookup: Map<String, ScreenerItemDto>,
    tradingProfile: TradingProfile
): String = buildString {
    appendLine("=== RINGKASAN PORTOFOLIO, PROFIL STRATEGI & REZIM IHSG ===")
    appendLine("Profil Strategi Aktif: ${tradingProfile.label} (${tradingProfile.shortDesc}) | Skala Risiko=${(tradingProfile.riskScale * 100).toInt()}% | Min Net R:R=${tradingProfile.minNetRiskReward}x")
    appendLine("Mandat Risiko Audit: ${profileRiskDirective(tradingProfile)}")
    appendLine("Modal Tertanam (MATCHED): Rp ${summary.totalInvestedIdr.toLong()} | Floating Net P&L: Rp ${summary.totalNetPnlIdr.toLong()} (${fmt(summary.totalNetPnlPct, "%")})")
    if (regime != null) {
        appendLine("Rezim IHSG: ${regime.status ?: "-"} (${regime.label ?: "-"}) | Exposure Scale: ${fmt(regime.exposureScale)}")
    }

    appendLine("\n=== DAFTAR POSISI AKTIF (MATCHED) ===")
    if (summary.matchedPositions.isEmpty()) {
        appendLine("Tidak ada posisi MATCHED.")
    } else {
        summary.matchedPositions.forEach { pos ->
            val latest = screenerLookup[pos.ticker.uppercase()]
            val refPrice = latest?.price ?: pos.lastPrice ?: pos.entryPrice
            val (pnlIdr, pnlPct) = BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, refPrice)
            appendLine(
                "MATCHED ${pos.ticker} | ${pos.lots} lot | Avg Beli=${pos.entryPrice} | Harga Skrg=$refPrice | " +
                    "Net P&L=${fmt(pnlPct, "%")} (Rp ${pnlIdr.toLong()}) | SL=${pos.stopLoss} | TP1=${pos.takeProfit1} | " +
                    "Verdict=${latest?.verdict ?: "-"} | PowerScore=${latest?.powerScore ?: "n/a"} | Net R:R=${fmt(latest?.netRiskReward, "x")} | " +
                    "Pattern=${latest?.candlePattern ?: "-"} | Veto=${latest?.vetoReasons?.joinToString(",") ?: "-"}"
            )
        }
    }

    appendLine("\n=== ANTREAN ORDER OPEN ===")
    if (summary.activeOpenOrders.isEmpty()) {
        appendLine("Tidak ada antrean order OPEN.")
    } else {
        summary.activeOpenOrders.forEach { pos ->
            val latest = screenerLookup[pos.ticker.uppercase()]
            appendLine(
                "OPEN (${pos.orderValidity}) ${pos.ticker} | ${pos.lots} lot | Target Entry=${pos.entryPrice} | Harga Skrg=${latest?.price ?: pos.lastPrice ?: "n/a"} | " +
                    "SL=${pos.stopLoss} | TP1=${pos.takeProfit1} | Verdict=${latest?.verdict ?: "-"} | PowerScore=${latest?.powerScore ?: "n/a"} | Veto=${latest?.vetoReasons?.joinToString(",") ?: "-"}"
            )
        }
    }
}

internal fun fmt(value: Double?, suffix: String = ""): String {
    return if (value == null || !value.isFinite()) "n/a"
    else String.format(Locale.US, "%.2f%s", value, suffix)
}

internal fun profileRiskDirective(profile: TradingProfile): String = when (profile) {
    TradingProfile.DEFENSIVE ->
        "Prioritaskan perlindungan modal secara ketat. Wajibkan konfluensi tren mingguan (1W) & harian (1D) bullish, fundamental sehat, dan Net R:R >= 1.8x. Hindari entry counter-trend atau mengejar breakout yang sudah jauh dari MA20; lebih baik sarankan HOLD/TAKE_PROFIT jika sinyal meragukan."
    TradingProfile.SWING ->
        "Gunakan pendekatan seimbang berbasis konfluensi 5 pilar (Tren MTF, Momentum, Bandarmologi, Fundamental, Risk/Reward) dengan Net R:R >= 1.5x. Fokus pada area pullback dekat MA20/VWAP20 dengan invalidasi Stop Loss 1x ATR yang disiplin."
    TradingProfile.AGGRESSIVE ->
        "Fokus pada akselerasi momentum jangka pendek, breakout volume, ekspansi Bollinger Squeeze, dan lonjakan akumulasi Bandarmologi dengan ambang Net R:R >= 1.2x. Tetap tegaskan Stop Loss ketat untuk membatasi risiko whipsaw dan patuhi aturan Veto/Syariah."
}

internal fun nowWibLabel(): String {
    return WibDateFormatters.get("HH:mm 'WIB'").format(Date())
}
