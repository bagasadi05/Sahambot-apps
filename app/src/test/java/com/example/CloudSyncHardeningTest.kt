package com.example

import com.example.data.cloud.CloudPayloadBuilder
import com.example.data.cloud.CloudPriceAlertItem
import com.example.data.cloud.CloudRealizedTradeItem
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.WatchlistEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncHardeningTest {

    @Test
    fun watchlistPayload_preservesNegativePowerScoreWithinRange() {
        val negativeItem = WatchlistEntity(
            ticker = "GOTO",
            name = "GoTo Gojek Tokopedia",
            isSyariah = true,
            lastPrice = 62.0,
            changePercent = -3.1,
            verdict = "HINDARI",
            powerScore = -45,
            asOf = "2026-12-06",
            addedAt = 1_700_000_000L
        )
        val createMap = CloudPayloadBuilder.watchlistCreateMap("uid_1", negativeItem)
        val updateMap = CloudPayloadBuilder.watchlistUpdateMap(negativeItem)
        assertEquals(-45, createMap["powerScore"])
        assertEquals(-45, updateMap["powerScore"])

        val clampedLow = CloudPayloadBuilder.watchlistUpdateMap(negativeItem.copy(powerScore = -180))
        val clampedHigh = CloudPayloadBuilder.watchlistUpdateMap(negativeItem.copy(powerScore = 180))
        assertEquals(-100, clampedLow["powerScore"])
        assertEquals(100, clampedHigh["powerScore"])
    }

    @Test
    fun realizedTradeCloudSync_preservesAllEightExecutionJournalFields() {
        val trade = RealizedTradeEntity(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia",
            isSyariah = true,
            lots = 10,
            entryPrice = 2800.0,
            exitPrice = 3080.0,
            buyCostIdr = 2_804_200.0,
            sellProceedsNetIdr = 3_072_300.0,
            realizedPnlIdr = 268_100.0,
            realizedPnlPct = 9.56,
            buyDateWib = "2026-11-20",
            sellDateWib = "2026-12-05",
            notes = "Breakout VCP rapi",
            closedAt = 1_765_000_000L,
            signalPrice = 2780.0,
            slippagePct = 0.72,
            maePct = -1.4,
            mfePct = 11.2,
            rMultiple = 2.15,
            alphaVsIhsgPct = 6.8,
            initialStopLoss = 2660.0,
            thesisSummary = "MTF 1W+1D searah naik + CMF positif"
        )

        val createMap = CloudPayloadBuilder.realizedTradeCreateMap("uid_1", trade)
        assertEquals(2780.0, createMap["signalPrice"])
        assertEquals(0.72, createMap["slippagePct"])
        assertEquals(-1.4, createMap["maePct"])
        assertEquals(11.2, createMap["mfePct"])
        assertEquals(2.15, createMap["rMultiple"])
        assertEquals(6.8, createMap["alphaVsIhsgPct"])
        assertEquals(2660.0, createMap["initialStopLoss"])
        assertEquals("MTF 1W+1D searah naik + CMF positif", createMap["thesisSummary"])

        val roundTrip = CloudRealizedTradeItem(
            userId = "uid_1",
            ticker = "BRIS",
            name = "Bank Syariah Indonesia",
            syariah = true,
            lots = 10L,
            entryPrice = 2800.0,
            exitPrice = 3080.0,
            buyCostIdr = 2_804_200.0,
            sellProceedsNetIdr = 3_072_300.0,
            realizedPnlIdr = 268_100.0,
            realizedPnlPct = 9.56,
            buyDateWib = "2026-11-20",
            sellDateWib = "2026-12-05",
            notes = "Breakout VCP rapi",
            closedAt = 1_765_000_000L,
            signalPrice = 2780.0,
            slippagePct = 0.72,
            maePct = -1.4,
            mfePct = 11.2,
            rMultiple = 2.15,
            alphaVsIhsgPct = 6.8,
            initialStopLoss = 2660.0,
            thesisSummary = "MTF 1W+1D searah naik + CMF positif"
        ).toEntity()

        assertEquals(trade.signalPrice, roundTrip.signalPrice)
        assertEquals(trade.slippagePct, roundTrip.slippagePct)
        assertEquals(trade.maePct, roundTrip.maePct)
        assertEquals(trade.mfePct, roundTrip.mfePct)
        assertEquals(trade.rMultiple, roundTrip.rMultiple)
        assertEquals(trade.alphaVsIhsgPct, roundTrip.alphaVsIhsgPct)
        assertEquals(trade.initialStopLoss, roundTrip.initialStopLoss)
        assertEquals(trade.thesisSummary, roundTrip.thesisSummary)
    }

    @Test
    fun priceAlertCloudSync_preservesAlertTypeAndLastKnownState() {
        val alert = PriceAlertEntity(
            ticker = "TLKM",
            stockName = "Telkom Indonesia",
            condition = "ABOVE",
            targetPrice = 3100.0,
            isActive = true,
            notes = "Pantau breakout",
            createdAt = 1_765_000_123L,
            alertType = "VCP_BREAKOUT",
            lastKnownState = "BELOW_PIVOT"
        )
        val createMap = CloudPayloadBuilder.priceAlertCreateMap("uid_1", alert)
        val updateMap = CloudPayloadBuilder.priceAlertUpdateMap(alert)
        assertEquals("VCP_BREAKOUT", createMap["alertType"])
        assertEquals("BELOW_PIVOT", createMap["lastKnownState"])
        assertEquals("VCP_BREAKOUT", updateMap["alertType"])
        assertEquals("BELOW_PIVOT", updateMap["lastKnownState"])

        val entity = CloudPriceAlertItem(
            userId = "uid_1",
            ticker = "TLKM",
            stockName = "Telkom Indonesia",
            condition = "ABOVE",
            targetPrice = 3100.0,
            active = true,
            alertType = "VCP_BREAKOUT",
            lastKnownState = "BELOW_PIVOT",
            notes = "Pantau breakout",
            localCreatedAt = 1_765_000_123L
        ).toEntity()
        assertEquals("VCP_BREAKOUT", entity.alertType)
        assertEquals("BELOW_PIVOT", entity.lastKnownState)
    }

    @Test
    fun hasRemoteDiff_skipsNoOpWritesAndDetectsRealChanges() {
        val alert = PriceAlertEntity(
            ticker = "BBCA",
            stockName = "Bank Central Asia",
            condition = "BELOW",
            targetPrice = 9500.0,
            isActive = true,
            triggeredAt = null,
            triggeredPrice = null,
            notes = "Support kuat",
            createdAt = 1_765_000_500L,
            alertType = "PRICE_TARGET",
            lastKnownState = "ARMED"
        )
        val updateMap = CloudPayloadBuilder.priceAlertUpdateMap(alert)

        // Exact match with Firestore numeric widening (Long / Double) and absent deleted fields -> no-op
        val unchangedRemote = mapOf<String, Any?>(
            "stockName" to "Bank Central Asia",
            "condition" to "BELOW",
            "targetPrice" to 9500L,
            "active" to true,
            "alertType" to "PRICE_TARGET",
            "lastKnownState" to "ARMED",
            "notes" to "Support kuat"
        )
        assertFalse(CloudPayloadBuilder.hasRemoteDiff(unchangedRemote, updateMap))

        // Changed targetPrice -> must write
        val changedPriceRemote = unchangedRemote + ("targetPrice" to 9400.0)
        assertTrue(CloudPayloadBuilder.hasRemoteDiff(changedPriceRemote, updateMap))

        // Remote still has triggeredAt while local cleared it (FieldValue.delete()) -> must write
        val staleTriggeredRemote = unchangedRemote + ("triggeredAt" to 1_765_000_999L)
        assertTrue(CloudPayloadBuilder.hasRemoteDiff(staleTriggeredRemote, updateMap))
    }
}
