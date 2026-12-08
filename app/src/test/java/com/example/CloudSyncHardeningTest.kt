package com.example

import com.example.data.cloud.CloudDeletionTombstones
import com.example.data.cloud.CloudPayloadBuilder
import com.example.data.cloud.CloudPriceAlertItem
import com.example.data.cloud.CloudRealizedTradeItem
import com.example.data.cloud.CloudSyncRepository
import com.example.data.cloud.CloudSyncSnapshot
import com.example.data.cloud.PendingCloudWrite
import com.example.data.local.DividendEntity
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.WatchlistEntity
import com.example.data.repository.CloudSyncCoordinator
import kotlinx.coroutines.runBlocking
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

    @Test
    fun planPushWrites_skipsUnchangedDocsAndPreservesCreatedAtOnMergeUpdates() {
        val unchangedItem = WatchlistEntity(
            ticker = "BBCA",
            name = "Bank Central Asia",
            isSyariah = false,
            lastPrice = 9600.0,
            changePercent = 1.25,
            verdict = "BUY",
            powerScore = 82,
            asOf = "2026-12-08",
            addedAt = 1_765_000_000L
        )
        val modifiedItem = WatchlistEntity(
            ticker = "ADRO",
            name = "Alamtri Resources",
            isSyariah = true,
            lastPrice = 2450.0,
            changePercent = 2.5,
            verdict = "BUY",
            powerScore = 88,
            asOf = "2026-12-08",
            addedAt = 1_765_000_100L
        )
        val newItem = WatchlistEntity(
            ticker = "TLKM",
            name = "Telkom Indonesia",
            isSyariah = true,
            lastPrice = 3100.0,
            changePercent = 0.5,
            verdict = "WAIT",
            powerScore = 64,
            asOf = "2026-12-08",
            addedAt = 1_765_000_200L
        )

        val remoteDocs = mapOf(
            CloudSyncRepository.COL_WATCHLIST to mapOf(
                "BBCA" to mapOf<String, Any?>(
                    "name" to "Bank Central Asia",
                    "syariah" to false,
                    "lastPrice" to 9600L,
                    "changePercent" to 1.25,
                    "verdict" to "BUY",
                    "powerScore" to 82L,
                    "asOf" to "2026-12-08",
                    "addedAt" to 1_765_000_000L
                ),
                "ADRO" to mapOf<String, Any?>(
                    "name" to "Alamtri Resources",
                    "syariah" to true,
                    "lastPrice" to 2300.0,
                    "changePercent" to 0.0,
                    "verdict" to "WAIT",
                    "powerScore" to 70L,
                    "asOf" to "2026-12-07",
                    "addedAt" to 1_765_000_100L
                )
            )
        )

        val snapshot = CloudSyncSnapshot(watchlist = listOf(unchangedItem, modifiedItem, newItem))
        val planned = CloudSyncRepository.planPushWrites("uid_1", snapshot, remoteDocs)

        // BBCA unchanged -> skipped; ADRO modified -> merge=true without createdAt; TLKM new -> merge=false with createdAt
        assertEquals(2, planned.size)
        val adroOp = planned.first { it.docId == "ADRO" }
        assertTrue(adroOp.merge)
        assertFalse(adroOp.payload.containsKey("createdAt"))
        assertEquals(2450.0, adroOp.payload["lastPrice"])

        val tlkmOp = planned.first { it.docId == "TLKM" }
        assertFalse(tlkmOp.merge)
        assertTrue(tlkmOp.payload.containsKey("createdAt"))
        assertEquals("uid_1", tlkmOp.payload["userId"])

        // All unchanged -> 0 writes
        val zeroWrites = CloudSyncRepository.planPushWrites(
            "uid_1",
            CloudSyncSnapshot(watchlist = listOf(unchangedItem)),
            remoteDocs
        )
        assertTrue(zeroWrites.isEmpty())
    }

    @Test
    fun chunkWrites_splitsBatchesAt450OpsLimit() {
        val writes = (1..901).map { idx ->
            PendingCloudWrite(
                collection = CloudSyncRepository.COL_WATCHLIST,
                docId = "T$idx",
                payload = mapOf("ticker" to "T$idx"),
                merge = false
            )
        }
        val chunks = CloudSyncRepository.chunkWrites(writes)
        assertEquals(3, chunks.size)
        assertEquals(450, chunks[0].size)
        assertEquals(450, chunks[1].size)
        assertEquals(1, chunks[2].size)
        assertTrue(CloudSyncRepository.chunkWrites(emptyList()).isEmpty())
    }

    @Test
    fun realizedTradeConflictSafety_onlyOverwritesWhenRemoteUpdatedAtExceedsLastSync() {
        val local = RealizedTradeEntity(
            id = 7L,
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
            notes = "Catatan lokal terbaru",
            closedAt = 1_765_000_000L,
            alphaVsIhsgPct = 6.8
        )
        val remote = local.copy(id = 0L, notes = "Catatan remote berbeda", alphaVsIhsgPct = 7.2)

        // Remote older than or equal to lastSyncAtMs -> do NOT overwrite local edits
        assertFalse(
            CloudSyncCoordinator.shouldApplyRemoteRealizedTrade(
                local = local,
                remote = remote,
                remoteUpdatedMs = 1_765_100_000L,
                lastSyncAtMs = 1_765_200_000L
            )
        )
        assertFalse(
            CloudSyncCoordinator.shouldApplyRemoteRealizedTrade(
                local = local,
                remote = remote,
                remoteUpdatedMs = 1_765_200_000L,
                lastSyncAtMs = 1_765_200_000L
            )
        )

        // Remote strictly newer than lastSyncAtMs -> apply remote update
        assertTrue(
            CloudSyncCoordinator.shouldApplyRemoteRealizedTrade(
                local = local,
                remote = remote,
                remoteUpdatedMs = 1_765_300_000L,
                lastSyncAtMs = 1_765_200_000L
            )
        )

        // First sync (lastSyncAtMs == 0): only overwrite if remoteUpdatedMs > local.closedAt
        assertFalse(
            CloudSyncCoordinator.shouldApplyRemoteRealizedTrade(
                local = local,
                remote = remote,
                remoteUpdatedMs = 1_765_000_000L,
                lastSyncAtMs = 0L
            )
        )
        assertTrue(
            CloudSyncCoordinator.shouldApplyRemoteRealizedTrade(
                local = local,
                remote = remote,
                remoteUpdatedMs = 1_765_000_500L,
                lastSyncAtMs = 0L
            )
        )
    }

    @Test
    fun dividendConflictSafety_onlyOverwritesWhenRemoteUpdatedAtExceedsLastSync() {
        val local = DividendEntity(
            id = 4L,
            ticker = "BBCA",
            name = "Bank Central Asia",
            lots = 20,
            dividendPerShare = 250.0,
            grossAmountIdr = 500_000.0,
            taxPct = 10.0,
            netAmountIdr = 450_000.0,
            payDateWib = "2026-12-01",
            notes = "Dividen interim lokal",
            recordedAt = 1_765_000_000L
        )
        val remote = local.copy(id = 0L, notes = "Dividen interim remote")

        // Stale remote <= lastSyncAtMs -> preserve local
        assertFalse(
            CloudSyncCoordinator.shouldApplyRemoteDividend(
                local = local,
                remote = remote,
                remoteUpdatedMs = 1_765_100_000L,
                lastSyncAtMs = 1_765_200_000L
            )
        )
        // Fresh remote > lastSyncAtMs -> apply
        assertTrue(
            CloudSyncCoordinator.shouldApplyRemoteDividend(
                local = local,
                remote = remote,
                remoteUpdatedMs = 1_765_250_000L,
                lastSyncAtMs = 1_765_200_000L
            )
        )
        // Identical content even when remote is newer -> no-op
        assertFalse(
            CloudSyncCoordinator.shouldApplyRemoteDividend(
                local = local,
                remote = local.copy(id = 0L),
                remoteUpdatedMs = 1_765_250_000L,
                lastSyncAtMs = 1_765_200_000L
            )
        )
    }

    @Test
    fun deletionTombstones_roundTripJsonAndReAddCancellation() {
        var map = emptyMap<String, Long>()
        map = CloudDeletionTombstones.addTombstone(
            existing = map,
            collection = CloudSyncRepository.COL_WATCHLIST,
            rawDocId = "bbca",
            deletedAtMillis = 1_765_000_000L
        )
        map = CloudDeletionTombstones.addTombstone(
            existing = map,
            collection = CloudSyncRepository.COL_POSITIONS,
            rawDocId = "pos_ADRO_1765000000",
            deletedAtMillis = 1_765_000_100L
        )
        val json = CloudDeletionTombstones.serializeJson(map)
        val restored = CloudDeletionTombstones.parseJson(json)
        assertEquals(2, restored.size)
        assertEquals(1_765_000_000L, restored["watchlist/BBCA"])
        assertEquals(1_765_000_100L, restored["positions/POS_ADRO_1765000000"])

        // Re-adding watchlist ticker cancels its pending tombstone
        val afterReAdd = CloudDeletionTombstones.removeTombstone(
            existing = restored,
            collection = CloudSyncRepository.COL_WATCHLIST,
            rawDocId = "BBCA"
        )
        assertEquals(1, afterReAdd.size)
        assertFalse(afterReAdd.containsKey("watchlist/BBCA"))
        assertTrue(afterReAdd.containsKey("positions/POS_ADRO_1765000000"))
    }

    @Test
    fun deletionTombstones_flushBeforePullClearsSucceededAndBlocksFailedResurrection() = runBlocking {
        val tombstones = linkedMapOf(
            CloudDeletionTombstones.makeKey(CloudSyncRepository.COL_WATCHLIST, "GOTO") to 1_765_000_000L,
            CloudDeletionTombstones.makeKey(CloudSyncRepository.COL_POSITIONS, "pos_BBCA_1765000001") to 1_765_000_050L,
            CloudDeletionTombstones.makeKey(CloudSyncRepository.COL_PRICE_ALERTS, "al_TLKM_1765000002") to 1_765_000_100L
        )
        val deletedRemote = mutableListOf<Pair<String, String>>()
        val flushResult = CloudSyncCoordinator.flushTombstones(tombstones) { collection, docId ->
            if (collection == CloudSyncRepository.COL_POSITIONS) {
                Result.failure(IllegalStateException("Transient Firestore error"))
            } else {
                deletedRemote.add(collection to docId)
                Result.success(Unit)
            }
        }

        // Watchlist & alert succeeded -> flushed; position failed -> retained
        assertEquals(2, flushResult.flushedKeys.size)
        assertEquals(1, flushResult.remaining.size)
        assertTrue(flushResult.remaining.containsKey("positions/POS_BBCA_1765000001"))
        assertEquals(
            listOf("watchlist" to "GOTO", "price_alerts" to "AL_TLKM_1765000002"),
            deletedRemote
        )

        // Even if the failed position delete is still returned by pullAll(), filterTombstonedSnapshot blocks resurrection
        val rawSnapshot = CloudSyncSnapshot(
            positions = listOf(
                PortfolioPositionEntity(
                    ticker = "BBCA",
                    name = "Bank Central Asia",
                    isSyariah = false,
                    status = "MATCHED",
                    orderValidity = "GTC",
                    lots = 5,
                    entryPrice = 9500.0,
                    stopLoss = 9100.0,
                    takeProfit1 = 10200.0,
                    orderDateWib = "2026-12-01",
                    createdAt = 1_765_000_001L
                ),
                PortfolioPositionEntity(
                    ticker = "BRIS",
                    name = "Bank Syariah Indonesia",
                    isSyariah = true,
                    status = "MATCHED",
                    orderValidity = "GTC",
                    lots = 10,
                    entryPrice = 2800.0,
                    stopLoss = 2660.0,
                    takeProfit1 = 3100.0,
                    orderDateWib = "2026-12-02",
                    createdAt = 1_765_000_999L
                )
            )
        )
        val filtered = CloudSyncCoordinator.filterTombstonedSnapshot(rawSnapshot, flushResult.remaining.keys)
        assertEquals(1, filtered.positions.size)
        assertEquals("BRIS", filtered.positions.first().ticker)
    }

    @Test
    fun serverClockWatermark_usesMaxObservedRemoteTimestampInsteadOfSkewedDeviceClock() {
        val snapshot = CloudSyncSnapshot(
            positionUpdatedAtMillis = mapOf("BBCA_1" to 1_765_010_000L),
            alertUpdatedAtMillis = mapOf("TLKM_2" to 1_765_050_000L),
            realizedTradeUpdatedAtMillis = mapOf("BRIS_3" to 1_765_030_000L),
            dividendUpdatedAtMillis = mapOf("ADRO_4" to 1_765_020_000L)
        )
        assertEquals(1_765_050_000L, snapshot.maxObservedRemoteUpdatedMs)

        // Device clock is 5 minutes behind server clock -> watermark must use server max, not device time
        val skewedDeviceNowMs = 1_764_750_000L
        val watermark = CloudSyncCoordinator.computeNextSyncWatermarkMs(
            previousWatermarkMs = 0L,
            observedRemoteMaxMs = snapshot.maxObservedRemoteUpdatedMs,
            deviceNowMs = skewedDeviceNowMs
        )
        assertEquals(1_765_050_000L, watermark)

        // With server watermark persisted, a previously synced remote doc (<= watermark) cannot revert local edits
        assertFalse(
            CloudSyncCoordinator.isRemoteNewerThanLocal(
                remoteUpdatedMs = 1_765_050_000L,
                lastSyncAtMs = watermark,
                localBaselineMs = 1_764_700_000L
            )
        )
        assertTrue(
            CloudSyncCoordinator.isRemoteNewerThanLocal(
                remoteUpdatedMs = 1_765_050_001L,
                lastSyncAtMs = watermark,
                localBaselineMs = 1_764_700_000L
            )
        )

        // Watermark never moves backwards when a subsequent sync observes no remote timestamps
        assertEquals(
            1_765_050_000L,
            CloudSyncCoordinator.computeNextSyncWatermarkMs(
                previousWatermarkMs = watermark,
                observedRemoteMaxMs = 0L,
                deviceNowMs = skewedDeviceNowMs
            )
        )

        // Missing/zero remoteUpdatedMs never overwrites local even on first sync (lastSyncAtMs == 0L)
        assertFalse(
            CloudSyncCoordinator.isRemoteNewerThanLocal(
                remoteUpdatedMs = 0L,
                lastSyncAtMs = 0L,
                localBaselineMs = 0L
            )
        )
    }

    @Test
    fun inFlightDeletionTombstones_excludedFromRemoteAndMergedLocalBeforePush() {
        val inFlightDeletedKey = CloudDeletionTombstones.makeKey(
            CloudSyncRepository.COL_WATCHLIST,
            "GOTO"
        )
        val activeTombstones = setOf(inFlightDeletedKey)
        val mergedLocal = CloudSyncSnapshot(
            watchlist = listOf(
                WatchlistEntity(ticker = "GOTO", name = "GoTo", isSyariah = true, lastPrice = null, changePercent = null, verdict = null, powerScore = null, asOf = null, addedAt = 1_765_000_000L),
                WatchlistEntity(ticker = "BRIS", name = "BRIS", isSyariah = true, lastPrice = null, changePercent = null, verdict = null, powerScore = null, asOf = null, addedAt = 1_765_000_100L)
            )
        )
        val filteredLocal = CloudSyncCoordinator.filterTombstonedSnapshot(mergedLocal, activeTombstones)
        assertEquals(1, filteredLocal.watchlist.size)
        assertEquals("BRIS", filteredLocal.watchlist.first().ticker)
    }

    @Test
    fun batchTombstoneDelete_chunksAt450AndFallsBackPerDocOnBatchFailure() = runBlocking {
        val entries = (1..901).map { idx ->
            CloudDeletionTombstones.Entry(
                key = "watchlist/T$idx",
                collection = CloudSyncRepository.COL_WATCHLIST,
                docId = "T$idx",
                deletedAtMillis = 1_765_000_000L + idx
            )
        }
        val chunks = CloudSyncRepository.chunkDeleteEntries(entries)
        assertEquals(3, chunks.size)
        assertEquals(450, chunks[0].size)
        assertEquals(450, chunks[1].size)
        assertEquals(1, chunks[2].size)

        // Batch 0 succeeds; Batch 1 fails -> per-doc fallback deletes all except T452
        val smallEntries = (1..5).map { idx ->
            CloudDeletionTombstones.Entry(
                key = "watchlist/T$idx",
                collection = CloudSyncRepository.COL_WATCHLIST,
                docId = "T$idx",
                deletedAtMillis = 1_765_000_000L + idx
            )
        }
        var batchCalls = 0
        val singleFallbackDocs = mutableListOf<String>()
        val deletedKeys = CloudSyncRepository.executeBatchDeletesWithFallback(
            entries = smallEntries,
            maxOpsPerBatch = 2,
            commitBatch = { chunk ->
                val callIdx = batchCalls++
                if (callIdx == 1) {
                    Result.failure(IllegalStateException("Simulated batch failure"))
                } else {
                    Result.success(Unit)
                }
            },
            deleteSingle = { entry ->
                singleFallbackDocs.add(entry.docId)
                if (entry.docId == "T4") {
                    Result.failure(IllegalStateException("Doc T4 failed"))
                } else {
                    Result.success(Unit)
                }
            }
        )
        assertEquals(3, batchCalls)
        assertEquals(listOf("T3", "T4"), singleFallbackDocs)
        assertEquals(setOf("watchlist/T1", "watchlist/T2", "watchlist/T3", "watchlist/T5"), deletedKeys)

        // Verify batch overload of CloudSyncCoordinator.flushTombstones wires remaining cleanly
        val tombstonesMap = smallEntries.associate { it.key to it.deletedAtMillis }
        val flushResult = CloudSyncCoordinator.flushTombstones(tombstonesMap) { _ -> deletedKeys }
        assertEquals(4, flushResult.flushedKeys.size)
        assertEquals(setOf("watchlist/T4"), flushResult.remaining.keys)
    }
}
