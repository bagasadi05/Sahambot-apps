package com.example.data.cloud

import androidx.annotation.Keep
import com.example.data.local.DividendEntity
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.SyariahOverrideEntity
import com.example.data.local.WatchlistEntity
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudWatchlistItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ticker: String = "",
    val name: String = "",
    val syariah: Boolean = true,
    val lastPrice: Double? = null,
    val changePercent: Double? = null,
    val verdict: String? = null,
    val powerScore: Int? = null,
    val asOf: String? = null,
    val addedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): WatchlistEntity = WatchlistEntity(
        ticker = ticker.uppercase().trim().removeSuffix(".JK"),
        name = name.ifBlank { ticker },
        isSyariah = syariah,
        lastPrice = lastPrice,
        changePercent = changePercent,
        verdict = verdict,
        powerScore = powerScore,
        asOf = asOf,
        addedAt = if (addedAt > 0L) addedAt else System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class CloudPositionItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ticker: String = "",
    val name: String = "",
    val syariah: Boolean = true,
    val status: String = "MATCHED",
    val orderValidity: String = "GTC",
    val lots: Long = 1L,
    val entryPrice: Double = 0.0,
    val stopLoss: Double = 0.0,
    val takeProfit1: Double = 0.0,
    val orderDateWib: String = "",
    val lastPrice: Double? = null,
    val notes: String = "",
    val localCreatedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): PortfolioPositionEntity = PortfolioPositionEntity(
        ticker = ticker.uppercase().trim().removeSuffix(".JK"),
        name = name.ifBlank { ticker },
        isSyariah = syariah,
        status = if (status == "OPEN") "OPEN" else "MATCHED",
        orderValidity = if (orderValidity == "DAY") "DAY" else "GTC",
        lots = lots.toInt().coerceAtLeast(1),
        entryPrice = entryPrice,
        stopLoss = stopLoss.coerceAtLeast(0.0),
        takeProfit1 = takeProfit1.coerceAtLeast(0.0),
        orderDateWib = orderDateWib.trim().takeIf { it.length >= 8 } ?: "2026-01-01",
        lastPrice = lastPrice,
        notes = notes,
        createdAt = if (localCreatedAt > 0L) localCreatedAt else System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class CloudRealizedTradeItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ticker: String = "",
    val name: String = "",
    val syariah: Boolean = true,
    val lots: Long = 1L,
    val entryPrice: Double = 0.0,
    val exitPrice: Double = 0.0,
    val buyCostIdr: Double = 0.0,
    val sellProceedsNetIdr: Double = 0.0,
    val realizedPnlIdr: Double = 0.0,
    val realizedPnlPct: Double = 0.0,
    val buyDateWib: String = "",
    val sellDateWib: String = "",
    val notes: String = "",
    val closedAt: Long = 0L,
    val signalPrice: Double? = null,
    val slippagePct: Double? = null,
    val maePct: Double? = null,
    val mfePct: Double? = null,
    val rMultiple: Double? = null,
    val alphaVsIhsgPct: Double? = null,
    val initialStopLoss: Double? = null,
    val thesisSummary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): RealizedTradeEntity = RealizedTradeEntity(
        ticker = ticker.uppercase().trim().removeSuffix(".JK"),
        name = name.ifBlank { ticker },
        isSyariah = syariah,
        lots = lots.toInt().coerceAtLeast(1),
        entryPrice = entryPrice,
        exitPrice = exitPrice,
        buyCostIdr = buyCostIdr,
        sellProceedsNetIdr = sellProceedsNetIdr,
        realizedPnlIdr = realizedPnlIdr,
        realizedPnlPct = realizedPnlPct,
        buyDateWib = buyDateWib.trim().takeIf { it.length >= 8 } ?: "2026-01-01",
        sellDateWib = sellDateWib.trim().takeIf { it.length >= 8 } ?: "2026-01-01",
        notes = notes,
        closedAt = if (closedAt > 0L) closedAt else System.currentTimeMillis(),
        signalPrice = signalPrice?.takeIf { it.isFinite() && it >= 0.0 },
        slippagePct = slippagePct?.takeIf { it.isFinite() },
        maePct = maePct?.takeIf { it.isFinite() },
        mfePct = mfePct?.takeIf { it.isFinite() },
        rMultiple = rMultiple?.takeIf { it.isFinite() },
        alphaVsIhsgPct = alphaVsIhsgPct?.takeIf { it.isFinite() },
        initialStopLoss = initialStopLoss?.takeIf { it.isFinite() && it >= 0.0 },
        thesisSummary = thesisSummary
    )
}

@Keep
@IgnoreExtraProperties
data class CloudDividendItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ticker: String = "",
    val name: String = "",
    val lots: Long = 1L,
    val dividendPerShare: Double = 0.0,
    val grossAmountIdr: Double = 0.0,
    val taxPct: Double = 0.0,
    val netAmountIdr: Double = 0.0,
    val payDateWib: String = "",
    val notes: String = "",
    val recordedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): DividendEntity = DividendEntity(
        ticker = ticker.uppercase().trim().removeSuffix(".JK"),
        name = name.ifBlank { ticker },
        lots = lots.toInt().coerceAtLeast(1),
        dividendPerShare = dividendPerShare,
        grossAmountIdr = grossAmountIdr,
        taxPct = taxPct.coerceIn(0.0, 50.0),
        netAmountIdr = netAmountIdr,
        payDateWib = payDateWib.trim().takeIf { it.length >= 8 } ?: "2026-01-01",
        notes = notes,
        recordedAt = if (recordedAt > 0L) recordedAt else System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class CloudPriceAlertItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ticker: String = "",
    val stockName: String = "",
    val condition: String = "ABOVE",
    val targetPrice: Double = 0.0,
    val active: Boolean = true,
    val triggeredAt: Long? = null,
    val triggeredPrice: Double? = null,
    val alertType: String = "PRICE_TARGET",
    val lastKnownState: String = "",
    val notes: String = "",
    val localCreatedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): PriceAlertEntity = PriceAlertEntity(
        ticker = ticker.uppercase().trim().removeSuffix(".JK"),
        stockName = stockName.ifBlank { ticker },
        condition = if (condition == "BELOW") "BELOW" else "ABOVE",
        targetPrice = targetPrice,
        isActive = active,
        triggeredAt = triggeredAt,
        triggeredPrice = triggeredPrice,
        notes = notes,
        createdAt = if (localCreatedAt > 0L) localCreatedAt else System.currentTimeMillis(),
        alertType = alertType.trim().ifBlank { "PRICE_TARGET" },
        lastKnownState = lastKnownState
    )
}

@Keep
@IgnoreExtraProperties
data class CloudSyariahOverrideItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ticker: String = "",
    val syariah: Boolean = true,
    val desPeriod: String = "DES OJK Kustom",
    val notes: String = "",
    val localUpdatedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): SyariahOverrideEntity = SyariahOverrideEntity(
        ticker = ticker.uppercase().trim().removeSuffix(".JK"),
        isSyariah = syariah,
        desPeriod = desPeriod.ifBlank { "DES OJK Kustom" },
        notes = notes,
        updatedAt = if (localUpdatedAt > 0L) localUpdatedAt else System.currentTimeMillis()
    )
}

internal object CloudPayloadBuilder {
    private const val FALLBACK_DATE_WIB = "2026-01-01"

    private fun finiteOr(value: Double, fallback: Double): Double =
        if (value.isFinite()) value else fallback

    private fun finiteOrNull(value: Double?): Double? =
        value?.takeIf { it.isFinite() }

    private fun sanitizeDateWib(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.length >= 8) trimmed.take(24) else FALLBACK_DATE_WIB
    }

    fun sanitizeDocId(raw: String): String {
        val clean = raw.uppercase().replace(Regex("[^A-Z0-9_\\-]"), "_")
        return clean.take(120).ifBlank { "doc_${System.currentTimeMillis()}" }
    }

    fun sanitizeTicker(raw: String): String {
        val cleaned = raw.uppercase().trim().removeSuffix(".JK")
            .replace(Regex("[^A-Z0-9\\-\\.]"), "")
            .take(12)
        return if (cleaned.length >= 2) cleaned else "IDX"
    }

    fun watchlistCreateMap(uid: String, item: WatchlistEntity): Map<String, Any> {
        val safeTicker = sanitizeTicker(item.ticker)
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "ticker" to safeTicker,
            "name" to item.name.trim().ifBlank { safeTicker }.take(140),
            "syariah" to item.isSyariah,
            "lastPrice" to finiteOrNull(item.lastPrice)?.takeIf { it >= 0.0 },
            "changePercent" to finiteOrNull(item.changePercent)?.coerceIn(-100.0, 1000.0),
            "verdict" to item.verdict?.take(40),
            "powerScore" to item.powerScore?.coerceIn(-100, 100),
            "asOf" to item.asOf?.take(40),
            "addedAt" to item.addedAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun watchlistUpdateMap(item: WatchlistEntity): Map<String, Any> {
        val safeTicker = sanitizeTicker(item.ticker)
        val raw = mutableMapOf<String, Any?>(
            "name" to item.name.trim().ifBlank { safeTicker }.take(140),
            "syariah" to item.isSyariah,
            "lastPrice" to finiteOrNull(item.lastPrice)?.takeIf { it >= 0.0 },
            "changePercent" to finiteOrNull(item.changePercent)?.coerceIn(-100.0, 1000.0),
            "verdict" to item.verdict?.take(40),
            "powerScore" to item.powerScore?.coerceIn(-100, 100),
            "asOf" to item.asOf?.take(40),
            "addedAt" to item.addedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun positionCreateMap(uid: String, item: PortfolioPositionEntity): Map<String, Any> {
        val safeTicker = sanitizeTicker(item.ticker)
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "ticker" to safeTicker,
            "name" to item.name.trim().ifBlank { safeTicker }.take(140),
            "syariah" to item.isSyariah,
            "status" to if (item.status == "OPEN") "OPEN" else "MATCHED",
            "orderValidity" to if (item.orderValidity == "DAY") "DAY" else "GTC",
            "lots" to item.lots.coerceIn(1, 10_000_000),
            "entryPrice" to finiteOr(item.entryPrice, 1.0).coerceAtLeast(1.0),
            "stopLoss" to finiteOr(item.stopLoss, 0.0).coerceAtLeast(0.0),
            "takeProfit1" to finiteOr(item.takeProfit1, 0.0).coerceAtLeast(0.0),
            "orderDateWib" to sanitizeDateWib(item.orderDateWib),
            "lastPrice" to finiteOrNull(item.lastPrice)?.takeIf { it >= 0.0 },
            "notes" to item.notes.take(400),
            "localCreatedAt" to item.createdAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun positionUpdateMap(item: PortfolioPositionEntity): Map<String, Any> {
        val safeTicker = sanitizeTicker(item.ticker)
        val raw = mutableMapOf<String, Any?>(
            "name" to item.name.trim().ifBlank { safeTicker }.take(140),
            "syariah" to item.isSyariah,
            "status" to if (item.status == "OPEN") "OPEN" else "MATCHED",
            "orderValidity" to if (item.orderValidity == "DAY") "DAY" else "GTC",
            "lots" to item.lots.coerceIn(1, 10_000_000),
            "entryPrice" to finiteOr(item.entryPrice, 1.0).coerceAtLeast(1.0),
            "stopLoss" to finiteOr(item.stopLoss, 0.0).coerceAtLeast(0.0),
            "takeProfit1" to finiteOr(item.takeProfit1, 0.0).coerceAtLeast(0.0),
            "orderDateWib" to sanitizeDateWib(item.orderDateWib),
            "lastPrice" to finiteOrNull(item.lastPrice)?.takeIf { it >= 0.0 },
            "notes" to item.notes.take(400),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun realizedTradeCreateMap(uid: String, item: RealizedTradeEntity): Map<String, Any> {
        val safeTicker = sanitizeTicker(item.ticker)
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "ticker" to safeTicker,
            "name" to item.name.trim().ifBlank { safeTicker }.take(140),
            "syariah" to item.isSyariah,
            "lots" to item.lots.coerceIn(1, 10_000_000),
            "entryPrice" to finiteOr(item.entryPrice, 1.0).coerceAtLeast(1.0),
            "exitPrice" to finiteOr(item.exitPrice, 1.0).coerceAtLeast(1.0),
            "buyCostIdr" to finiteOr(item.buyCostIdr, 0.0).coerceAtLeast(0.0),
            "sellProceedsNetIdr" to finiteOr(item.sellProceedsNetIdr, 0.0).coerceAtLeast(0.0),
            "realizedPnlIdr" to finiteOr(item.realizedPnlIdr, 0.0),
            "realizedPnlPct" to finiteOr(item.realizedPnlPct, 0.0),
            "buyDateWib" to sanitizeDateWib(item.buyDateWib),
            "sellDateWib" to sanitizeDateWib(item.sellDateWib),
            "notes" to item.notes.take(400),
            "closedAt" to item.closedAt.coerceAtLeast(0L),
            "signalPrice" to finiteOrNull(item.signalPrice)?.takeIf { it >= 0.0 },
            "slippagePct" to finiteOrNull(item.slippagePct),
            "maePct" to finiteOrNull(item.maePct),
            "mfePct" to finiteOrNull(item.mfePct),
            "rMultiple" to finiteOrNull(item.rMultiple),
            "alphaVsIhsgPct" to finiteOrNull(item.alphaVsIhsgPct),
            "initialStopLoss" to finiteOrNull(item.initialStopLoss)?.takeIf { it >= 0.0 },
            "thesisSummary" to item.thesisSummary.take(600),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun realizedTradeUpdateMap(item: RealizedTradeEntity): Map<String, Any> = mapOf(
        "notes" to item.notes.take(400),
        "signalPrice" to (finiteOrNull(item.signalPrice)?.takeIf { it >= 0.0 } ?: FieldValue.delete()),
        "slippagePct" to (finiteOrNull(item.slippagePct) ?: FieldValue.delete()),
        "maePct" to (finiteOrNull(item.maePct) ?: FieldValue.delete()),
        "mfePct" to (finiteOrNull(item.mfePct) ?: FieldValue.delete()),
        "rMultiple" to (finiteOrNull(item.rMultiple) ?: FieldValue.delete()),
        "alphaVsIhsgPct" to (finiteOrNull(item.alphaVsIhsgPct) ?: FieldValue.delete()),
        "initialStopLoss" to (finiteOrNull(item.initialStopLoss)?.takeIf { it >= 0.0 } ?: FieldValue.delete()),
        "thesisSummary" to item.thesisSummary.take(600),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun dividendCreateMap(uid: String, item: DividendEntity): Map<String, Any> {
        val safeTicker = sanitizeTicker(item.ticker)
        return mapOf(
            "userId" to uid,
            "ticker" to safeTicker,
            "name" to item.name.trim().ifBlank { safeTicker }.take(140),
            "lots" to item.lots.coerceIn(1, 10_000_000),
            "dividendPerShare" to finiteOr(item.dividendPerShare, 0.01).coerceAtLeast(0.01),
            "grossAmountIdr" to finiteOr(item.grossAmountIdr, 0.0).coerceAtLeast(0.0),
            "taxPct" to finiteOr(item.taxPct, 0.0).coerceIn(0.0, 50.0),
            "netAmountIdr" to finiteOr(item.netAmountIdr, 0.0).coerceAtLeast(0.0),
            "payDateWib" to sanitizeDateWib(item.payDateWib),
            "notes" to item.notes.take(400),
            "recordedAt" to item.recordedAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun dividendUpdateMap(item: DividendEntity): Map<String, Any> = mapOf(
        "lots" to item.lots.coerceIn(1, 10_000_000),
        "dividendPerShare" to finiteOr(item.dividendPerShare, 0.01).coerceAtLeast(0.01),
        "grossAmountIdr" to finiteOr(item.grossAmountIdr, 0.0).coerceAtLeast(0.0),
        "taxPct" to finiteOr(item.taxPct, 0.0).coerceIn(0.0, 50.0),
        "netAmountIdr" to finiteOr(item.netAmountIdr, 0.0).coerceAtLeast(0.0),
        "payDateWib" to sanitizeDateWib(item.payDateWib),
        "notes" to item.notes.take(400),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun priceAlertCreateMap(uid: String, item: PriceAlertEntity): Map<String, Any> {
        val safeTicker = sanitizeTicker(item.ticker)
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "ticker" to safeTicker,
            "stockName" to item.stockName.trim().ifBlank { safeTicker }.take(140),
            "condition" to if (item.condition == "BELOW") "BELOW" else "ABOVE",
            "targetPrice" to finiteOr(item.targetPrice, 1.0).coerceAtLeast(1.0),
            "active" to item.isActive,
            "triggeredAt" to item.triggeredAt?.takeIf { it >= 0L },
            "triggeredPrice" to finiteOrNull(item.triggeredPrice)?.takeIf { it >= 0.0 },
            "alertType" to item.alertType.trim().ifBlank { "PRICE_TARGET" }.take(40),
            "lastKnownState" to item.lastKnownState.take(200),
            "notes" to item.notes.take(400),
            "localCreatedAt" to item.createdAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun priceAlertUpdateMap(item: PriceAlertEntity): Map<String, Any> {
        val safeTicker = sanitizeTicker(item.ticker)
        val triggeredAtVal: Any = item.triggeredAt?.takeIf { it >= 0L } ?: FieldValue.delete()
        val triggeredPriceVal: Any = finiteOrNull(item.triggeredPrice)?.takeIf { it >= 0.0 } ?: FieldValue.delete()
        return mapOf(
            "stockName" to item.stockName.trim().ifBlank { safeTicker }.take(140),
            "condition" to if (item.condition == "BELOW") "BELOW" else "ABOVE",
            "targetPrice" to finiteOr(item.targetPrice, 1.0).coerceAtLeast(1.0),
            "active" to item.isActive,
            "triggeredAt" to triggeredAtVal,
            "triggeredPrice" to triggeredPriceVal,
            "alertType" to item.alertType.trim().ifBlank { "PRICE_TARGET" }.take(40),
            "lastKnownState" to item.lastKnownState.take(200),
            "notes" to item.notes.take(400),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun syariahOverrideCreateMap(uid: String, item: SyariahOverrideEntity): Map<String, Any> = mapOf(
        "userId" to uid,
        "ticker" to sanitizeTicker(item.ticker),
        "syariah" to item.isSyariah,
        "desPeriod" to item.desPeriod.take(60),
        "notes" to item.notes.take(300),
        "localUpdatedAt" to item.updatedAt.coerceAtLeast(0L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun syariahOverrideUpdateMap(item: SyariahOverrideEntity): Map<String, Any> = mapOf(
        "syariah" to item.isSyariah,
        "desPeriod" to item.desPeriod.take(60),
        "notes" to item.notes.take(300),
        "localUpdatedAt" to item.updatedAt.coerceAtLeast(0L),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    /**
     * Compares an existing Firestore document's data against a candidate update map.
     * Ignores server-managed timestamp keys (updatedAt/createdAt) and handles Firestore numeric
     * widening (Long vs Int, Double vs Long) plus FieldValue.delete() sentinels so unchanged
     * documents skip no-op writes.
     */
    fun hasRemoteDiff(remoteData: Map<String, Any?>?, updateMap: Map<String, Any>): Boolean {
        if (remoteData == null) return true
        for ((key, localVal) in updateMap) {
            if (key == "updatedAt" || key == "createdAt" || key == "userId") continue
            val remoteVal = remoteData[key]
            if (localVal is FieldValue) {
                // Non-timestamp FieldValue in updateMap is FieldValue.delete():
                // only a diff if the remote document currently holds a non-null value.
                if (remoteVal != null) return true
                continue
            }
            if (!valuesEqual(remoteVal, localVal)) return true
        }
        return false
    }

    private fun valuesEqual(remoteVal: Any?, localVal: Any?): Boolean {
        if (remoteVal == null && localVal == null) return true
        if (remoteVal == null || localVal == null) return false
        if (remoteVal is Number && localVal is Number) {
            val bothIntegral = (remoteVal is Long || remoteVal is Int || remoteVal is Short || remoteVal is Byte) &&
                (localVal is Long || localVal is Int || localVal is Short || localVal is Byte)
            return if (bothIntegral) {
                remoteVal.toLong() == localVal.toLong()
            } else {
                kotlin.math.abs(remoteVal.toDouble() - localVal.toDouble()) <= 1e-9
            }
        }
        return remoteVal == localVal
    }
}
