package com.example.domain

import java.util.Locale

enum class NineTypeAlertType(val code: String, val labelId: String) {
    PRICE_TARGET("PRICE_TARGET", "Target Harga"),
    SL_TP_BREACH("SL_TP_BREACH", "Stop Loss / Take Profit"),
    VERDICT_CHANGE("VERDICT_CHANGE", "Perubahan Putusan"),
    VCP_BREAKOUT("VCP_BREAKOUT", "Breakout VCP"),
    RSI_DIVERGENCE("RSI_DIVERGENCE", "Divergensi RSI"),
    MA_CROSS("MA_CROSS", "Persilangan MA"),
    REGIME_SHIFT("REGIME_SHIFT", "Perubahan Rezim IHSG"),
    CORPORATE_ACTION_NEWS("CORPORATE_ACTION_NEWS", "Aksi Korporasi Berita"),
    DIVIDEND_EX_DATE("DIVIDEND_EX_DATE", "Pengingat Ex-Date Dividen")
}

data class EvaluatedAlertSignal(
    val statusKey: String,
    val alertType: NineTypeAlertType,
    val ticker: String,
    val state: String,
    val isActionable: Boolean,
    val notifyOnInitialBaseline: Boolean = false,
    val title: String,
    val body: String
)

/**
 * Pure Kotlin JVM evaluator for all 9 status-change alert types with deterministic state strings
 * designed for `alert_status_log` deduplication.
 */
object NineTypeAlertEvaluator {

    private val corporateActionPriority: List<CorporateActionTag> = listOf(
        CorporateActionTag.UMA_SUSPENSION,
        CorporateActionTag.RIGHTS_ISSUE_HMETD,
        CorporateActionTag.RUPS,
        CorporateActionTag.INDEX_REBALANCING,
        CorporateActionTag.DIVIDEND,
        CorporateActionTag.BUYBACK_SPLIT
    )

    fun normalizeTicker(rawTicker: String): String =
        rawTicker.trim().uppercase(Locale.US).removeSuffix(".JK")

    /**
     * Determines whether an evaluated signal should trigger a user notification given the
     * previously persisted state in `alert_status_log`.
     */
    fun shouldNotify(previousState: String?, signal: EvaluatedAlertSignal): Boolean {
        if (!signal.isActionable) return false
        if (previousState == signal.state) return false
        return if (previousState == null) signal.notifyOnInitialBaseline else true
    }

    /**
     * Determines whether the new state should be persisted into `alert_status_log`.
     * Avoids polluting the log with initial non-actionable states, while still recording
     * transitions back to normal/none after a previously persisted state.
     */
    fun shouldPersistState(previousState: String?, signal: EvaluatedAlertSignal): Boolean {
        if (signal.state == "INVALID" || signal.state == "UNKNOWN") return false
        if (previousState == signal.state) return false
        return previousState != null || signal.isActionable
    }

    /**
     * (1) PRICE_TARGET: ABOVE (current >= target) or BELOW (current <= target).
     * Deterministic states: "ABOVE", "BELOW", "PENDING", "INVALID".
     */
    fun evaluatePriceTarget(
        ticker: String,
        currentPrice: Double,
        targetPrice: Double,
        condition: String,
        alertId: Long = 0L,
        notes: String = ""
    ): EvaluatedAlertSignal {
        val cleanTicker = normalizeTicker(ticker)
        val normalizedCondition = if (condition.trim().equals("BELOW", ignoreCase = true)) "BELOW" else "ABOVE"
        val statusKey = if (alertId > 0L) {
            "PRICE_TARGET_${cleanTicker}_$alertId"
        } else {
            "PRICE_TARGET_${cleanTicker}_${normalizedCondition}_${targetPrice.toLong()}"
        }

        if (!currentPrice.isFinite() || currentPrice <= 0.0 || !targetPrice.isFinite() || targetPrice <= 0.0) {
            return EvaluatedAlertSignal(
                statusKey = statusKey,
                alertType = NineTypeAlertType.PRICE_TARGET,
                ticker = cleanTicker,
                state = "INVALID",
                isActionable = false,
                notifyOnInitialBaseline = true,
                title = "Target Harga $cleanTicker",
                body = "Data harga tidak valid untuk evaluasi target $cleanTicker."
            )
        }

        val isHit = if (normalizedCondition == "BELOW") {
            currentPrice <= targetPrice
        } else {
            currentPrice >= targetPrice
        }
        val state = if (isHit) normalizedCondition else "PENDING"
        val directionText = if (normalizedCondition == "BELOW") "turun menyentuh ≤" else "menembus naik ≥"
        val noteSuffix = if (notes.isNotBlank()) " • ${notes.trim()}" else ""
        val body = if (isHit) {
            "$cleanTicker (${BeiPricing.formatPriceIdr(currentPrice)}) $directionText target ${BeiPricing.formatPriceIdr(targetPrice)}$noteSuffix."
        } else {
            "$cleanTicker (${BeiPricing.formatPriceIdr(currentPrice)}) belum mencapai target $normalizedCondition ${BeiPricing.formatPriceIdr(targetPrice)}."
        }

        return EvaluatedAlertSignal(
            statusKey = statusKey,
            alertType = NineTypeAlertType.PRICE_TARGET,
            ticker = cleanTicker,
            state = state,
            isActionable = isHit,
            notifyOnInitialBaseline = true,
            title = "Alert Target Harga $cleanTicker ($normalizedCondition)",
            body = body
        )
    }

    /**
     * (2) SL_TP_BREACH: SL_BREACHED / TP1_REACHED / NORMAL / INVALID.
     */
    fun evaluateSlTpBreach(
        ticker: String,
        currentPrice: Double,
        stopLoss: Double,
        takeProfit1: Double,
        positionId: Long = 0L
    ): EvaluatedAlertSignal {
        val cleanTicker = normalizeTicker(ticker)
        val statusKey = if (positionId > 0L) "SL_TP_${cleanTicker}_$positionId" else "SL_TP_$cleanTicker"

        if (!currentPrice.isFinite() || currentPrice <= 0.0) {
            return EvaluatedAlertSignal(
                statusKey = statusKey,
                alertType = NineTypeAlertType.SL_TP_BREACH,
                ticker = cleanTicker,
                state = "INVALID",
                isActionable = false,
                notifyOnInitialBaseline = true,
                title = "Posisi $cleanTicker: INVALID",
                body = "Harga terkini $cleanTicker belum tersedia atau tidak valid."
            )
        }

        val state = when {
            stopLoss.isFinite() && stopLoss > 0.0 && currentPrice <= stopLoss -> "SL_BREACHED"
            takeProfit1.isFinite() && takeProfit1 > 0.0 && currentPrice >= takeProfit1 -> "TP1_REACHED"
            else -> "NORMAL"
        }

        val body = when (state) {
            "SL_BREACHED" ->
                "$cleanTicker (${BeiPricing.formatPriceIdr(currentPrice)}) menyentuh/jebol Stop Loss ${BeiPricing.formatPriceIdr(stopLoss)}."
            "TP1_REACHED" ->
                "$cleanTicker (${BeiPricing.formatPriceIdr(currentPrice)}) mencapai TP1 ${BeiPricing.formatPriceIdr(takeProfit1)}. Pertimbangkan scale-out 50%."
            else ->
                "$cleanTicker (${BeiPricing.formatPriceIdr(currentPrice)}) berada dalam rentang normal SL–TP1."
        }

        return EvaluatedAlertSignal(
            statusKey = statusKey,
            alertType = NineTypeAlertType.SL_TP_BREACH,
            ticker = cleanTicker,
            state = state,
            isActionable = state != "NORMAL",
            notifyOnInitialBaseline = true,
            title = "Alert Posisi $cleanTicker: $state",
            body = body
        )
    }

    /**
     * (3) VERDICT_CHANGE: LAYAK / TUNGGU / HINDARI.
     */
    fun evaluateVerdictChange(
        ticker: String,
        verdict: String?,
        powerScore: Int? = null
    ): EvaluatedAlertSignal {
        val cleanTicker = normalizeTicker(ticker)
        val normalized = when (verdict?.trim()?.uppercase(Locale.US)) {
            "LAYAK" -> "LAYAK"
            "BUY" -> "BUY"
            "ACCUMULATE" -> "ACCUMULATE"
            "TUNGGU" -> "TUNGGU"
            "WAIT" -> "WAIT"
            "HINDARI" -> "HINDARI"
            "AVOID" -> "AVOID"
            else -> "UNKNOWN"
        }
        val scoreSuffix = powerScore?.let { " (Skor $it)" } ?: ""
        return EvaluatedAlertSignal(
            statusKey = "VERDICT_$cleanTicker",
            alertType = NineTypeAlertType.VERDICT_CHANGE,
            ticker = cleanTicker,
            state = normalized,
            isActionable = normalized != "UNKNOWN",
            notifyOnInitialBaseline = false,
            title = "Status $cleanTicker: $normalized",
            body = "Sinyal $cleanTicker kini $normalized$scoreSuffix."
        )
    }

    /**
     * (4) VCP_BREAKOUT: VCP squeeze + close > 10D prior high + vol >= 1.3x vol20.
     * Deterministic states: "VCP_BREAKOUT", "VCP_SQUEEZE", "NONE", "UNKNOWN".
     */
    fun evaluateVcpBreakout(
        ticker: String,
        bars: List<RawBar>,
        isBollingerSqueeze: Boolean = false
    ): EvaluatedAlertSignal {
        val cleanTicker = normalizeTicker(ticker)
        val statusKey = "VCP_BREAKOUT_$cleanTicker"

        if (bars.size < 25) {
            return EvaluatedAlertSignal(
                statusKey = statusKey,
                alertType = NineTypeAlertType.VCP_BREAKOUT,
                ticker = cleanTicker,
                state = "UNKNOWN",
                isActionable = false,
                notifyOnInitialBaseline = true,
                title = "VCP Breakout $cleanTicker",
                body = "Histori bar $cleanTicker belum cukup (<25 hari) untuk deteksi VCP breakout."
            )
        }

        val n = bars.size
        val last = bars.last()
        val priorBars = bars.dropLast(1)
        val vcpPrior = if (priorBars.size >= 25) {
            SevenLayerProEngine.computeVcpAndPivot(priorBars, isBollingerSqueeze)
        } else {
            SevenLayerProEngine.computeVcpAndPivot(bars, isBollingerSqueeze)
        }
        val vcpCurrent = SevenLayerProEngine.computeVcpAndPivot(bars, isBollingerSqueeze)
        val hasVcpSqueeze = vcpPrior.isVcpSqueeze || vcpCurrent.isVcpSqueeze

        val prior10High = bars.subList(n - 11, n - 1).maxOf { it.high }
        val vol20Window = priorBars.takeLast(20)
        val vol20Avg = vol20Window.map { it.volume.toDouble() }.average()
        val volRatio = if (vol20Avg > 0.0) last.volume.toDouble() / vol20Avg else 0.0

        val isCloseBreakout = last.close > prior10High
        val isVolumeConfirmed = vol20Avg > 0.0 && last.volume.toDouble() >= vol20Avg * 1.3
        val isBreakout = hasVcpSqueeze && isCloseBreakout && isVolumeConfirmed

        val state = when {
            isBreakout -> "VCP_BREAKOUT"
            hasVcpSqueeze -> "VCP_SQUEEZE"
            else -> "NONE"
        }

        val body = when (state) {
            "VCP_BREAKOUT" ->
                "$cleanTicker breakout VCP! Close ${BeiPricing.formatPriceIdr(last.close)} > High 10H ${BeiPricing.formatPriceIdr(prior10High)} dengan volume ${String.format(Locale.US, "%.2fx", volRatio)} rata-rata 20H."
            "VCP_SQUEEZE" ->
                "$cleanTicker dalam fase VCP squeeze, memantau breakout di atas ${BeiPricing.formatPriceIdr(prior10High)}."
            else ->
                "$cleanTicker belum memenuhi syarat VCP breakout."
        }

        return EvaluatedAlertSignal(
            statusKey = statusKey,
            alertType = NineTypeAlertType.VCP_BREAKOUT,
            ticker = cleanTicker,
            state = state,
            isActionable = isBreakout,
            notifyOnInitialBaseline = true,
            title = "VCP Breakout $cleanTicker",
            body = body
        )
    }

    /**
     * (5) RSI_DIVERGENCE: BULLISH_DIV / BEARISH_DIV / NONE / UNKNOWN from 14D RSI vs price pivots.
     */
    fun evaluateRsiDivergence(
        ticker: String,
        bars: List<RawBar>
    ): EvaluatedAlertSignal {
        val cleanTicker = normalizeTicker(ticker)
        val statusKey = "RSI_DIV_$cleanTicker"

        if (bars.size < 25) {
            return EvaluatedAlertSignal(
                statusKey = statusKey,
                alertType = NineTypeAlertType.RSI_DIVERGENCE,
                ticker = cleanTicker,
                state = "UNKNOWN",
                isActionable = false,
                notifyOnInitialBaseline = true,
                title = "RSI Divergence $cleanTicker",
                body = "Histori bar $cleanTicker belum cukup (<25 hari) untuk deteksi RSI divergence."
            )
        }

        val closes = bars.map { it.close }
        val rsi14 = LocalAnalyticsEngine.computeRsi14(closes, period = 14)
        val (rawType, note) = LocalAnalyticsEngine.detectRsiDivergence(bars, rsi14)

        val state = when (rawType) {
            "BULLISH_DIVERGENCE" -> "BULLISH_DIV"
            "BEARISH_DIVERGENCE" -> "BEARISH_DIV"
            else -> "NONE"
        }

        val title = when (state) {
            "BULLISH_DIV" -> "Bullish RSI Divergence $cleanTicker"
            "BEARISH_DIV" -> "Bearish RSI Divergence $cleanTicker"
            else -> "RSI Divergence $cleanTicker"
        }
        val body = note ?: "Tidak ada divergensi RSI 14H aktif pada $cleanTicker."

        return EvaluatedAlertSignal(
            statusKey = statusKey,
            alertType = NineTypeAlertType.RSI_DIVERGENCE,
            ticker = cleanTicker,
            state = state,
            isActionable = state != "NONE",
            notifyOnInitialBaseline = true,
            title = title,
            body = body
        )
    }

    /**
     * (6) MA_CROSS pairs: evaluates both `MA_CROSS_50_200_<ticker>` and `MA_CROSS_20_50_<ticker>`
     * independently so both status keys reset cleanly to `NONE` when no cross is active.
     */
    fun evaluateMaCrossPairs(
        ticker: String,
        bars: List<RawBar>
    ): List<EvaluatedAlertSignal> {
        val cleanTicker = normalizeTicker(ticker)
        val key50_200 = "MA_CROSS_50_200_$cleanTicker"
        val key20_50 = "MA_CROSS_20_50_$cleanTicker"

        if (bars.size < 51) {
            return listOf(
                EvaluatedAlertSignal(
                    statusKey = key50_200,
                    alertType = NineTypeAlertType.MA_CROSS,
                    ticker = cleanTicker,
                    state = "UNKNOWN",
                    isActionable = false,
                    notifyOnInitialBaseline = true,
                    title = "MA Cross $cleanTicker (SMA50/SMA200)",
                    body = "Histori bar $cleanTicker belum cukup (<51 hari) untuk deteksi persilangan MA."
                ),
                EvaluatedAlertSignal(
                    statusKey = key20_50,
                    alertType = NineTypeAlertType.MA_CROSS,
                    ticker = cleanTicker,
                    state = "UNKNOWN",
                    isActionable = false,
                    notifyOnInitialBaseline = true,
                    title = "MA Cross $cleanTicker (SMA20/SMA50)",
                    body = "Histori bar $cleanTicker belum cukup (<51 hari) untuk deteksi persilangan MA."
                )
            )
        }

        val closes = bars.map { it.close }
        val lastIdx = closes.lastIndex
        val prevIdx = lastIdx - 1
        val sma50 = LocalAnalyticsEngine.computeSma(closes, 50)

        fun priorSignBeforeEquality(fast: List<Double?>, slow: List<Double?>, fromIdx: Int): Int {
            for (i in fromIdx downTo 0) {
                val f = fast[i] ?: break
                val s = slow[i] ?: break
                val diff = f - s
                if (diff > 1e-9) return 1
                if (diff < -1e-9) return -1
            }
            return 0
        }

        fun buildPairSignal(
            statusKey: String,
            pairLabel: String,
            fast: List<Double?>,
            slow: List<Double?>,
            hasEnoughBars: Boolean
        ): EvaluatedAlertSignal {
            if (!hasEnoughBars) {
                return EvaluatedAlertSignal(
                    statusKey = statusKey,
                    alertType = NineTypeAlertType.MA_CROSS,
                    ticker = cleanTicker,
                    state = "UNKNOWN",
                    isActionable = false,
                    notifyOnInitialBaseline = true,
                    title = "MA Cross $cleanTicker ($pairLabel)",
                    body = "Histori bar $cleanTicker belum cukup untuk deteksi persilangan $pairLabel."
                )
            }
            val prevFast = fast[prevIdx]
            val currFast = fast[lastIdx]
            val prevSlow = slow[prevIdx]
            val currSlow = slow[lastIdx]
            var state = "NONE"
            var fastVal = 0.0
            var slowVal = 0.0
            if (prevFast != null && currFast != null && prevSlow != null && currSlow != null &&
                prevFast.isFinite() && currFast.isFinite() && prevSlow.isFinite() && currSlow.isFinite()
            ) {
                val priorSign = priorSignBeforeEquality(fast, slow, prevIdx)
                when {
                    prevFast <= prevSlow && currFast > currSlow && priorSign <= 0 -> {
                        state = "GOLDEN_CROSS"
                        fastVal = currFast
                        slowVal = currSlow
                    }
                    prevFast >= prevSlow && currFast < currSlow && priorSign >= 0 -> {
                        state = "DEATH_CROSS"
                        fastVal = currFast
                        slowVal = currSlow
                    }
                }
            }
            val title = when (state) {
                "GOLDEN_CROSS" -> "Golden Cross $cleanTicker ($pairLabel)"
                "DEATH_CROSS" -> "Death Cross $cleanTicker ($pairLabel)"
                else -> "MA Cross $cleanTicker ($pairLabel)"
            }
            val body = when (state) {
                "GOLDEN_CROSS" ->
                    "$cleanTicker membentuk Golden Cross $pairLabel (${BeiPricing.formatPriceIdr(fastVal)} memotong naik ${BeiPricing.formatPriceIdr(slowVal)})."
                "DEATH_CROSS" ->
                    "$cleanTicker membentuk Death Cross $pairLabel (${BeiPricing.formatPriceIdr(fastVal)} memotong turun ${BeiPricing.formatPriceIdr(slowVal)})."
                else ->
                    "Tidak ada persilangan $pairLabel pada $cleanTicker."
            }
            return EvaluatedAlertSignal(
                statusKey = statusKey,
                alertType = NineTypeAlertType.MA_CROSS,
                ticker = cleanTicker,
                state = state,
                isActionable = state != "NONE",
                notifyOnInitialBaseline = true,
                title = title,
                body = body
            )
        }

        val sma200 = if (closes.size >= 201) LocalAnalyticsEngine.computeSma(closes, 200) else emptyList()
        val sma20 = LocalAnalyticsEngine.computeSma(closes, 20)

        val majorSignal = buildPairSignal(
            statusKey = key50_200,
            pairLabel = "SMA50/SMA200",
            fast = sma50,
            slow = sma200,
            hasEnoughBars = closes.size >= 201
        )
        val swingSignal = buildPairSignal(
            statusKey = key20_50,
            pairLabel = "SMA20/SMA50",
            fast = sma20,
            slow = sma50,
            hasEnoughBars = true
        )
        return listOf(majorSignal, swingSignal)
    }

    /**
     * (6) MA_CROSS: GOLDEN_CROSS / DEATH_CROSS / NONE / UNKNOWN for SMA50 vs SMA200 (priority 1)
     * or SMA20 vs SMA50 (priority 2). Uses distinct status keys (`MA_CROSS_50_200_<ticker>` vs
     * `MA_CROSS_20_50_<ticker>`) and strict crossing inequalities to avoid touch-and-bounce false positives.
     */
    fun evaluateMaCross(
        ticker: String,
        bars: List<RawBar>
    ): EvaluatedAlertSignal {
        val pairs = evaluateMaCrossPairs(ticker = ticker, bars = bars)
        val major = pairs[0]
        val swing = pairs[1]
        return when {
            major.isActionable -> major
            swing.isActionable -> swing
            bars.size >= 201 -> major
            else -> swing
        }
    }

    /**
     * (7) REGIME_SHIFT: RISK_ON / DEFENSIVE.
     */
    fun evaluateRegimeShift(
        regimeStatus: String?,
        regimeLabel: String? = null,
        ihsgClose: Double? = null
    ): EvaluatedAlertSignal {
        val raw = regimeStatus?.trim()?.uppercase(Locale.US).orEmpty()
        val state = when (raw) {
            "DEFENSIVE", "BEARISH", "RISK_OFF", "RISK-OFF" -> "DEFENSIVE"
            "RISK_ON", "RISK-ON", "BULLISH" -> "RISK_ON"
            "NEUTRAL", "NETRAL" -> "NEUTRAL"
            else -> "UNKNOWN"
        }
        val label = regimeLabel?.takeIf { it.isNotBlank() } ?: when (state) {
            "DEFENSIVE" -> "Pasar Turun"
            "RISK_ON" -> "Pasar Aman"
            "NEUTRAL" -> "Hati-hati"
            else -> "Netral"
        }
        val riskRule = when (state) {
            "DEFENSIVE" -> "Porsi kecil • Hati-hati"
            "NEUTRAL" -> "Pilih selektif (65%)"
            else -> "Porsi normal (100%)"
        }
        val ihsgNote = ihsgClose?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { " (IHSG ${String.format(Locale.US, "%.0f", it)})" }
            .orEmpty()

        return EvaluatedAlertSignal(
            statusKey = "REGIME_SHIFT_IHSG",
            alertType = NineTypeAlertType.REGIME_SHIFT,
            ticker = "IHSG",
            state = state,
            isActionable = state == "RISK_ON" || state == "DEFENSIVE" || state == "NEUTRAL",
            notifyOnInitialBaseline = false,
            title = "Kondisi IHSG: $label",
            body = "Pasar kini $label$ihsgNote • $riskRule."
        )
    }

    /**
     * (8) CORPORATE_ACTION_NEWS: UMA_SUSPENSION / RIGHTS_ISSUE_HMETD / INDEX_REBALANCING / DIVIDEND / BUYBACK_SPLIT
     * extracted from [NewsSentimentSummary].
     */
    fun evaluateCorporateActionNews(
        ticker: String,
        newsSummary: NewsSentimentSummary
    ): EvaluatedAlertSignal {
        val cleanTicker = normalizeTicker(ticker)
        val statusKey = "CA_NEWS_$cleanTicker"
        val presentSet = newsSummary.corporateActionTags.toSet()
        val ordered = corporateActionPriority.filter { it in presentSet }

        if (ordered.isEmpty()) {
            return EvaluatedAlertSignal(
                statusKey = statusKey,
                alertType = NineTypeAlertType.CORPORATE_ACTION_NEWS,
                ticker = cleanTicker,
                state = "NONE",
                isActionable = false,
                notifyOnInitialBaseline = true,
                title = "Aksi Korporasi $cleanTicker",
                body = "Tidak ada berita aksi korporasi signifikan untuk $cleanTicker."
            )
        }

        val state = ordered.joinToString("+") { it.name }
        val primary = ordered.first()
        val labelsText = ordered.joinToString(", ") { it.labelId }
        val headline = newsSummary.articles
            .firstOrNull { art -> art.corporateActions.any { it in presentSet } }
            ?.title
            ?.take(120)
        val headlineSuffix = if (!headline.isNullOrBlank()) " — \"$headline\"" else ""

        return EvaluatedAlertSignal(
            statusKey = statusKey,
            alertType = NineTypeAlertType.CORPORATE_ACTION_NEWS,
            ticker = cleanTicker,
            state = state,
            isActionable = true,
            notifyOnInitialBaseline = true,
            title = "Aksi Korporasi $cleanTicker: ${primary.labelId}",
            body = "Terdeteksi berita aksi korporasi $cleanTicker: $labelsText$headlineSuffix."
        )
    }

    /**
     * (9) DIVIDEND_EX_DATE: H-3 / H-1 via [IdxMarketHours.tradingDaysBetween].
     * Deterministic states: "H-3:<date>", "H-1:<date>", "NONE".
     */
    fun evaluateDividendExDate(
        ticker: String,
        exOrPayDateWib: String,
        dividendPerShare: Double,
        todayWib: String = IdxMarketHours.formatDateWib(),
        dividendId: Long = 0L
    ): EvaluatedAlertSignal {
        val cleanTicker = normalizeTicker(ticker)
        val cleanDate = exOrPayDateWib.trim()
        val statusKey = if (dividendId > 0L) {
            "DIV_EX_${cleanTicker}_$dividendId"
        } else {
            "DIV_EX_${cleanTicker}_$cleanDate"
        }

        val daysUntil = IdxMarketHours.tradingDaysBetween(todayWib, cleanDate)
        val isReminderDay = daysUntil == 3 || daysUntil == 1
        val state = if (isReminderDay) "H-$daysUntil:$cleanDate" else "NONE"

        val title = if (isReminderDay) {
            "Pengingat Dividen $cleanTicker (H-$daysUntil)"
        } else {
            "Dividen $cleanTicker"
        }
        val body = if (isReminderDay) {
            "Jadwal dividen $cleanTicker (${BeiPricing.formatPriceIdr(dividendPerShare)}/lbr) pada $cleanDate. Waspadai potensi gap ex-date."
        } else {
            "Jadwal dividen $cleanTicker ($cleanDate) berjarak $daysUntil hari bursa dari $todayWib."
        }

        return EvaluatedAlertSignal(
            statusKey = statusKey,
            alertType = NineTypeAlertType.DIVIDEND_EX_DATE,
            ticker = cleanTicker,
            state = state,
            isActionable = isReminderDay,
            notifyOnInitialBaseline = true,
            title = title,
            body = body
        )
    }

    /**
     * Convenience batch evaluator for the 3 OHLCV-based alert types (VCP_BREAKOUT, RSI_DIVERGENCE, MA_CROSS).
     * Emits both MA_CROSS pair keys (`MA_CROSS_50_200_<ticker>` and `MA_CROSS_20_50_<ticker>`) so
     * persisted cross states reset cleanly to `NONE` when no cross is active.
     */
    fun evaluateOhlcvSignals(
        ticker: String,
        bars: List<RawBar>,
        isBollingerSqueeze: Boolean = false
    ): List<EvaluatedAlertSignal> = listOf(
        evaluateVcpBreakout(ticker = ticker, bars = bars, isBollingerSqueeze = isBollingerSqueeze),
        evaluateRsiDivergence(ticker = ticker, bars = bars)
    ) + evaluateMaCrossPairs(ticker = ticker, bars = bars)
}
