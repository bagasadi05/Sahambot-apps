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
        orderDateWib = orderDateWib.ifBlank { "2026-01-01" },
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
        buyDateWib = buyDateWib.ifBlank { "2026-01-01" },
        sellDateWib = sellDateWib.ifBlank { "2026-01-01" },
        notes = notes,
        closedAt = if (closedAt > 0L) closedAt else System.currentTimeMillis()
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
        payDateWib = payDateWib.ifBlank { "2026-01-01" },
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
        createdAt = if (localCreatedAt > 0L) localCreatedAt else System.currentTimeMillis()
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
    fun sanitizeDocId(raw: String): String {
        val clean = raw.uppercase().replace(Regex("[^A-Z0-9_\\-]"), "_")
        return clean.take(120).ifBlank { "doc_${System.currentTimeMillis()}" }
    }

    fun sanitizeTicker(raw: String): String {
        return raw.uppercase().trim().removeSuffix(".JK")
            .replace(Regex("[^A-Z0-9\\-\\.]"), "")
            .take(12)
            .ifBlank { "IDX" }
    }

    fun watchlistCreateMap(uid: String, item: WatchlistEntity): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "ticker" to sanitizeTicker(item.ticker),
            "name" to item.name.ifBlank { item.ticker }.take(140),
            "syariah" to item.isSyariah,
            "lastPrice" to item.lastPrice?.takeIf { it >= 0.0 },
            "changePercent" to item.changePercent?.coerceIn(-100.0, 1000.0),
            "verdict" to item.verdict?.take(40),
            "powerScore" to item.powerScore?.coerceIn(0, 100),
            "asOf" to item.asOf?.take(40),
            "addedAt" to item.addedAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun watchlistUpdateMap(item: WatchlistEntity): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "name" to item.name.ifBlank { item.ticker }.take(140),
            "syariah" to item.isSyariah,
            "lastPrice" to item.lastPrice?.takeIf { it >= 0.0 },
            "changePercent" to item.changePercent?.coerceIn(-100.0, 1000.0),
            "verdict" to item.verdict?.take(40),
            "powerScore" to item.powerScore?.coerceIn(0, 100),
            "asOf" to item.asOf?.take(40),
            "addedAt" to item.addedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun positionCreateMap(uid: String, item: PortfolioPositionEntity): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "ticker" to sanitizeTicker(item.ticker),
            "name" to item.name.ifBlank { item.ticker }.take(140),
            "syariah" to item.isSyariah,
            "status" to if (item.status == "OPEN") "OPEN" else "MATCHED",
            "orderValidity" to if (item.orderValidity == "DAY") "DAY" else "GTC",
            "lots" to item.lots.coerceIn(1, 10_000_000),
            "entryPrice" to item.entryPrice.coerceAtLeast(1.0),
            "stopLoss" to item.stopLoss.coerceAtLeast(0.0),
            "takeProfit1" to item.takeProfit1.coerceAtLeast(0.0),
            "orderDateWib" to item.orderDateWib.ifBlank { "2026-01-01" }.take(24),
            "lastPrice" to item.lastPrice?.takeIf { it >= 0.0 },
            "notes" to item.notes.take(400),
            "localCreatedAt" to item.createdAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun positionUpdateMap(item: PortfolioPositionEntity): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "name" to item.name.ifBlank { item.ticker }.take(140),
            "syariah" to item.isSyariah,
            "status" to if (item.status == "OPEN") "OPEN" else "MATCHED",
            "orderValidity" to if (item.orderValidity == "DAY") "DAY" else "GTC",
            "lots" to item.lots.coerceIn(1, 10_000_000),
            "entryPrice" to item.entryPrice.coerceAtLeast(1.0),
            "stopLoss" to item.stopLoss.coerceAtLeast(0.0),
            "takeProfit1" to item.takeProfit1.coerceAtLeast(0.0),
            "orderDateWib" to item.orderDateWib.ifBlank { "2026-01-01" }.take(24),
            "lastPrice" to item.lastPrice?.takeIf { it >= 0.0 },
            "notes" to item.notes.take(400),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun realizedTradeCreateMap(uid: String, item: RealizedTradeEntity): Map<String, Any> = mapOf(
        "userId" to uid,
        "ticker" to sanitizeTicker(item.ticker),
        "name" to item.name.ifBlank { item.ticker }.take(140),
        "syariah" to item.isSyariah,
        "lots" to item.lots.coerceIn(1, 10_000_000),
        "entryPrice" to item.entryPrice.coerceAtLeast(1.0),
        "exitPrice" to item.exitPrice.coerceAtLeast(1.0),
        "buyCostIdr" to item.buyCostIdr.coerceAtLeast(0.0),
        "sellProceedsNetIdr" to item.sellProceedsNetIdr.coerceAtLeast(0.0),
        "realizedPnlIdr" to item.realizedPnlIdr,
        "realizedPnlPct" to item.realizedPnlPct,
        "buyDateWib" to item.buyDateWib.ifBlank { "2026-01-01" }.take(24),
        "sellDateWib" to item.sellDateWib.ifBlank { "2026-01-01" }.take(24),
        "notes" to item.notes.take(400),
        "closedAt" to item.closedAt.coerceAtLeast(0L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun dividendCreateMap(uid: String, item: DividendEntity): Map<String, Any> = mapOf(
        "userId" to uid,
        "ticker" to sanitizeTicker(item.ticker),
        "name" to item.name.ifBlank { item.ticker }.take(140),
        "lots" to item.lots.coerceIn(1, 10_000_000),
        "dividendPerShare" to item.dividendPerShare.coerceAtLeast(0.01),
        "grossAmountIdr" to item.grossAmountIdr.coerceAtLeast(0.0),
        "taxPct" to item.taxPct.coerceIn(0.0, 50.0),
        "netAmountIdr" to item.netAmountIdr.coerceAtLeast(0.0),
        "payDateWib" to item.payDateWib.ifBlank { "2026-01-01" }.take(24),
        "notes" to item.notes.take(400),
        "recordedAt" to item.recordedAt.coerceAtLeast(0L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun priceAlertCreateMap(uid: String, item: PriceAlertEntity): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "ticker" to sanitizeTicker(item.ticker),
            "stockName" to item.stockName.ifBlank { item.ticker }.take(140),
            "condition" to if (item.condition == "BELOW") "BELOW" else "ABOVE",
            "targetPrice" to item.targetPrice.coerceAtLeast(1.0),
            "active" to item.isActive,
            "triggeredAt" to item.triggeredAt?.takeIf { it >= 0L },
            "triggeredPrice" to item.triggeredPrice?.takeIf { it >= 0.0 },
            "notes" to item.notes.take(400),
            "localCreatedAt" to item.createdAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun priceAlertUpdateMap(item: PriceAlertEntity): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "stockName" to item.stockName.ifBlank { item.ticker }.take(140),
            "condition" to if (item.condition == "BELOW") "BELOW" else "ABOVE",
            "targetPrice" to item.targetPrice.coerceAtLeast(1.0),
            "active" to item.isActive,
            "triggeredAt" to item.triggeredAt?.takeIf { it >= 0L },
            "triggeredPrice" to item.triggeredPrice?.takeIf { it >= 0.0 },
            "notes" to item.notes.take(400),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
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
}
