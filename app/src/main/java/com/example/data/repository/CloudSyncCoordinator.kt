package com.example.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.example.data.cloud.CloudDeletionTombstones
import com.example.data.cloud.CloudSyncRepository
import com.example.data.cloud.CloudSyncResult
import com.example.data.cloud.CloudSyncSnapshot
import com.example.data.local.SettingsDataStore
import com.example.data.local.DividendDao
import com.example.data.local.DividendEntity
import com.example.data.local.PortfolioDao
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertDao
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeDao
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.SahamBotDatabase
import com.example.data.local.SyariahOverrideDao
import com.example.data.local.SyariahOverrideEntity
import com.example.data.local.WatchlistDao
import com.example.data.local.WatchlistEntity
import com.example.widget.SahamBotWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Internal coordinator for two-way idempotent Cloud Sync between local Room database
 * and Firebase Firestore. Guarded by [cloudSyncMutex] to prevent overlapping pull/push runs.
 */
internal class CloudSyncCoordinator(
    private val context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val watchlistDao: WatchlistDao,
    private val portfolioDao: PortfolioDao,
    private val realizedTradeDao: RealizedTradeDao,
    private val dividendDao: DividendDao,
    private val syariahOverrideDao: SyariahOverrideDao,
    private val priceAlertDao: PriceAlertDao,
    private val cloudSyncRepository: CloudSyncRepository?,
    private val database: SahamBotDatabase,
    private val isNetworkAvailable: () -> Boolean,
    private val onSyariahOverridesUpdated: suspend () -> Unit
) {
    private val cloudSyncMutex = Mutex()

    internal data class TombstoneFlushResult(
        val flushedKeys: Set<String>,
        val remaining: Map<String, Long>
    )

    companion object {
        private const val PREFS_CLOUD_SYNC_META = "sahambot_cloud_sync_meta"
        private const val KEY_LAST_CLOUD_SYNC_MS = "last_cloud_sync_ms"

        internal suspend fun flushTombstones(
            tombstones: Map<String, Long>,
            deleteRemote: suspend (collection: String, docId: String) -> Result<Unit>
        ): TombstoneFlushResult {
            if (tombstones.isEmpty()) {
                return TombstoneFlushResult(flushedKeys = emptySet(), remaining = emptyMap())
            }
            val flushedKeys = LinkedHashSet<String>()
            val remaining = LinkedHashMap<String, Long>()
            for ((key, deletedAtMs) in tombstones) {
                val parsed = CloudDeletionTombstones.parseEntry(key, deletedAtMs)
                if (parsed == null) {
                    flushedKeys.add(key)
                    continue
                }
                val result = deleteRemote(parsed.collection, parsed.docId)
                if (result.isSuccess) {
                    flushedKeys.add(key)
                } else {
                    remaining[key] = deletedAtMs
                }
            }
            return TombstoneFlushResult(flushedKeys = flushedKeys, remaining = remaining)
        }

        internal suspend fun flushTombstones(
            tombstones: Map<String, Long>,
            deleteBatch: suspend (List<CloudDeletionTombstones.Entry>) -> Set<String>
        ): TombstoneFlushResult {
            if (tombstones.isEmpty()) {
                return TombstoneFlushResult(flushedKeys = emptySet(), remaining = emptyMap())
            }
            val flushedKeys = LinkedHashSet<String>()
            val remaining = LinkedHashMap<String, Long>()
            val validEntries = ArrayList<CloudDeletionTombstones.Entry>(tombstones.size)
            val originalKeysByParsedKey = LinkedHashMap<String, MutableList<String>>(tombstones.size)

            for ((key, deletedAtMs) in tombstones) {
                val parsed = CloudDeletionTombstones.parseEntry(key, deletedAtMs)
                if (parsed == null) {
                    flushedKeys.add(key)
                    continue
                }
                validEntries.add(parsed)
                originalKeysByParsedKey.getOrPut(parsed.key) { mutableListOf() }.add(key)
            }

            if (validEntries.isNotEmpty()) {
                val deletedParsedKeys = deleteBatch(validEntries)
                for (entry in validEntries) {
                    val originalKeys = originalKeysByParsedKey[entry.key].orEmpty()
                    if (entry.key in deletedParsedKeys) {
                        flushedKeys.addAll(originalKeys)
                    } else {
                        for (origKey in originalKeys) {
                            remaining[origKey] = tombstones[origKey] ?: entry.deletedAtMillis
                        }
                    }
                }
            }
            return TombstoneFlushResult(flushedKeys = flushedKeys, remaining = remaining)
        }

        internal fun computeNextSyncWatermarkMs(
            previousWatermarkMs: Long,
            observedRemoteMaxMs: Long,
            deviceNowMs: Long
        ): Long = when {
            observedRemoteMaxMs > 0L -> maxOf(previousWatermarkMs, observedRemoteMaxMs)
            previousWatermarkMs > 0L -> previousWatermarkMs
            else -> deviceNowMs.coerceAtLeast(1L)
        }

        internal fun isRemoteNewerThanLocal(
            remoteUpdatedMs: Long,
            lastSyncAtMs: Long,
            localBaselineMs: Long
        ): Boolean {
            if (remoteUpdatedMs <= 0L) return false
            return if (lastSyncAtMs > 0L) {
                remoteUpdatedMs > lastSyncAtMs
            } else {
                remoteUpdatedMs > localBaselineMs
            }
        }

        internal fun filterTombstonedSnapshot(
            snapshot: CloudSyncSnapshot,
            activeTombstoneKeys: Set<String>
        ): CloudSyncSnapshot {
            if (activeTombstoneKeys.isEmpty()) return snapshot
            return snapshot.copy(
                watchlist = snapshot.watchlist.filterNot { item ->
                    CloudDeletionTombstones.makeKey(CloudSyncRepository.COL_WATCHLIST, item.ticker) in activeTombstoneKeys
                },
                positions = snapshot.positions.filterNot { item ->
                    CloudDeletionTombstones.makeKey(
                        CloudSyncRepository.COL_POSITIONS,
                        "pos_${item.ticker}_${item.createdAt}"
                    ) in activeTombstoneKeys
                },
                realizedTrades = snapshot.realizedTrades.filterNot { item ->
                    CloudDeletionTombstones.makeKey(
                        CloudSyncRepository.COL_REALIZED_TRADES,
                        "tr_${item.ticker}_${item.closedAt}"
                    ) in activeTombstoneKeys
                },
                dividends = snapshot.dividends.filterNot { item ->
                    CloudDeletionTombstones.makeKey(
                        CloudSyncRepository.COL_DIVIDENDS,
                        "div_${item.ticker}_${item.recordedAt}"
                    ) in activeTombstoneKeys
                },
                priceAlerts = snapshot.priceAlerts.filterNot { item ->
                    CloudDeletionTombstones.makeKey(
                        CloudSyncRepository.COL_PRICE_ALERTS,
                        "al_${item.ticker}_${item.createdAt}"
                    ) in activeTombstoneKeys
                },
                syariahOverrides = snapshot.syariahOverrides.filterNot { item ->
                    CloudDeletionTombstones.makeKey(
                        CloudSyncRepository.COL_SYARIAH_OVERRIDES,
                        item.ticker
                    ) in activeTombstoneKeys
                }
            )
        }

        internal fun mergeRealizedTrade(
            local: RealizedTradeEntity,
            remote: RealizedTradeEntity
        ): RealizedTradeEntity = remote.copy(
            id = local.id,
            signalPrice = remote.signalPrice ?: local.signalPrice,
            slippagePct = remote.slippagePct ?: local.slippagePct,
            maePct = remote.maePct ?: local.maePct,
            mfePct = remote.mfePct ?: local.mfePct,
            rMultiple = remote.rMultiple ?: local.rMultiple,
            alphaVsIhsgPct = remote.alphaVsIhsgPct ?: local.alphaVsIhsgPct,
            initialStopLoss = remote.initialStopLoss ?: local.initialStopLoss,
            thesisSummary = remote.thesisSummary.ifBlank { local.thesisSummary }
        )

        internal fun shouldApplyRemoteRealizedTrade(
            local: RealizedTradeEntity,
            remote: RealizedTradeEntity,
            remoteUpdatedMs: Long,
            lastSyncAtMs: Long
        ): Boolean {
            if (!isRemoteNewerThanLocal(remoteUpdatedMs, lastSyncAtMs, local.closedAt)) return false
            return mergeRealizedTrade(local, remote) != local
        }

        internal fun shouldApplyRemoteDividend(
            local: DividendEntity,
            remote: DividendEntity,
            remoteUpdatedMs: Long,
            lastSyncAtMs: Long
        ): Boolean {
            if (!isRemoteNewerThanLocal(remoteUpdatedMs, lastSyncAtMs, local.recordedAt)) return false
            return remote.copy(id = local.id) != local
        }
    }

    private fun getLastCloudSyncAtMillis(): Long = runCatching {
        context.applicationContext.getSharedPreferences(
            PREFS_CLOUD_SYNC_META,
            Context.MODE_PRIVATE
        ).getLong(KEY_LAST_CLOUD_SYNC_MS, 0L)
    }.getOrDefault(0L)

    private fun setLastCloudSyncAtMillis(millis: Long) {
        runCatching {
            context.applicationContext.getSharedPreferences(
                PREFS_CLOUD_SYNC_META,
                Context.MODE_PRIVATE
            ).edit().putLong(KEY_LAST_CLOUD_SYNC_MS, millis).apply()
        }
    }

    /**
     * Two-way idempotent Cloud Sync between local Room database and Firebase Firestore.
     * Requires an active Google Sign-In session (enforced by CloudSyncRepository).
     */
    suspend fun syncWithCloud(): Result<CloudSyncResult> = cloudSyncMutex.withLock {
        val cloud = cloudSyncRepository
            ?: return@withLock Result.failure(IllegalStateException("Layanan sinkronisasi cloud belum aktif."))
        if (!isNetworkAvailable()) {
            return@withLock Result.failure(IllegalStateException("Perangkat offline — tidak dapat menyinkronkan ke cloud."))
        }
        try {
            // Flush offline deletion tombstones to Firestore BEFORE pullAll() so locally deleted
            // records cannot resurrect on sync.
            val pendingTombstones = CloudDeletionTombstones.parseJson(
                settingsDataStore.getCloudDeletionTombstonesJson()
            )
            val flushResult = flushTombstones(pendingTombstones) { entries ->
                cloud.deleteCloudDocumentsBatch(entries)
            }
            if (flushResult.flushedKeys.isNotEmpty()) {
                settingsDataStore.removeCloudDeletionTombstoneKeys(flushResult.flushedKeys)
            }

            val rawRemoteSnapshot = cloud.pullAll().getOrElse { return@withLock Result.failure(it) }
            val inFlightTombstoneKeys = CloudDeletionTombstones.parseJson(
                settingsDataStore.getCloudDeletionTombstonesJson()
            ).keys
            val activeTombstoneKeys = flushResult.remaining.keys + inFlightTombstoneKeys
            val remoteSnapshot = filterTombstonedSnapshot(rawRemoteSnapshot, activeTombstoneKeys)
            val lastSyncAtMs = getLastCloudSyncAtMillis()
            var pulledCount = 0

            database.withTransaction {
                pulledCount += reconcileWatchlist(remoteSnapshot.watchlist)
                pulledCount += reconcilePositions(
                    remotePositions = remoteSnapshot.positions,
                    remoteUpdatedAtMap = remoteSnapshot.positionUpdatedAtMillis,
                    lastSyncAtMs = lastSyncAtMs
                )
                pulledCount += reconcileRealizedTrades(
                    remoteTrades = remoteSnapshot.realizedTrades,
                    remoteUpdatedAtMap = remoteSnapshot.realizedTradeUpdatedAtMillis,
                    lastSyncAtMs = lastSyncAtMs
                )
                pulledCount += reconcileDividends(
                    remoteDividends = remoteSnapshot.dividends,
                    remoteUpdatedAtMap = remoteSnapshot.dividendUpdatedAtMillis,
                    lastSyncAtMs = lastSyncAtMs
                )
                pulledCount += reconcilePriceAlerts(
                    remoteAlerts = remoteSnapshot.priceAlerts,
                    remoteUpdatedAtMap = remoteSnapshot.alertUpdatedAtMillis,
                    lastSyncAtMs = lastSyncAtMs
                )
                pulledCount += reconcileSyariahOverrides(remoteSnapshot.syariahOverrides)
            }
            onSyariahOverridesUpdated()

            // Push merged local state back to Firestore, excluding any tombstoned keys
            // (including deletions recorded while pullAll() or Room reconcile was in-flight).
            val postReconcileTombstoneKeys = activeTombstoneKeys + CloudDeletionTombstones.parseJson(
                settingsDataStore.getCloudDeletionTombstonesJson()
            ).keys
            val rawMergedLocal = CloudSyncSnapshot(
                watchlist = watchlistDao.getAllOnce(),
                positions = portfolioDao.getAllOnce(),
                realizedTrades = realizedTradeDao.getAllOnce(),
                dividends = dividendDao.getAllOnce(),
                priceAlerts = priceAlertDao.getAllOnce(),
                syariahOverrides = syariahOverrideDao.getAllOnce()
            )
            val mergedLocal = filterTombstonedSnapshot(rawMergedLocal, postReconcileTombstoneKeys)
            val pushedCount = cloud.pushAll(mergedLocal, remoteSnapshot.remoteDocsByCollection).getOrElse { return@withLock Result.failure(it) }
            val syncedAtMillis = System.currentTimeMillis()
            val nextWatermarkMs = computeNextSyncWatermarkMs(
                previousWatermarkMs = lastSyncAtMs,
                observedRemoteMaxMs = rawRemoteSnapshot.maxObservedRemoteUpdatedMs,
                deviceNowMs = syncedAtMillis
            )
            setLastCloudSyncAtMillis(nextWatermarkMs)
            SahamBotWidgetProvider.requestUpdate(context)

            Result.success(
                CloudSyncResult(
                    pushedCount = pushedCount,
                    pulledCount = pulledCount,
                    syncedAtMillis = syncedAtMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun reconcileWatchlist(remoteWatchlist: List<WatchlistEntity>): Int {
        var pulled = 0
        val localWatchlistMap = watchlistDao.getAllOnce().associateBy { it.ticker }
        remoteWatchlist.forEach { remote ->
            val local = localWatchlistMap[remote.ticker]
            if (local == null || remote.addedAt > local.addedAt) {
                watchlistDao.upsert(remote)
                pulled++
            }
        }
        return pulled
    }

    private suspend fun reconcilePositions(
        remotePositions: List<PortfolioPositionEntity>,
        remoteUpdatedAtMap: Map<String, Long>,
        lastSyncAtMs: Long
    ): Int {
        var pulled = 0
        val localPositionsByKey = portfolioDao.getAllOnce()
            .associateBy { "${it.ticker}_${it.createdAt}" }
            .toMutableMap()
        remotePositions.forEach { remote ->
            val key = "${remote.ticker}_${remote.createdAt}"
            val local = localPositionsByKey[key]
            if (local == null) {
                val insertedId = portfolioDao.insert(remote)
                localPositionsByKey[key] = remote.copy(id = insertedId)
                pulled++
            } else {
                val remoteUpdatedMs = remoteUpdatedAtMap[key] ?: 0L
                val isRemoteNewer = isRemoteNewerThanLocal(
                    remoteUpdatedMs = remoteUpdatedMs,
                    lastSyncAtMs = lastSyncAtMs,
                    localBaselineMs = local.createdAt
                )
                val differs = local.status != remote.status ||
                    local.orderValidity != remote.orderValidity ||
                    local.lots != remote.lots ||
                    local.entryPrice != remote.entryPrice ||
                    local.stopLoss != remote.stopLoss ||
                    local.takeProfit1 != remote.takeProfit1 ||
                    local.orderDateWib != remote.orderDateWib ||
                    local.lastPrice != remote.lastPrice ||
                    local.notes != remote.notes ||
                    local.name != remote.name ||
                    local.isSyariah != remote.isSyariah
                if (isRemoteNewer && differs) {
                    val updated = remote.copy(id = local.id)
                    portfolioDao.update(updated)
                    localPositionsByKey[key] = updated
                    pulled++
                }
            }
        }
        return pulled
    }

    private suspend fun reconcileRealizedTrades(
        remoteTrades: List<RealizedTradeEntity>,
        remoteUpdatedAtMap: Map<String, Long>,
        lastSyncAtMs: Long
    ): Int {
        var pulled = 0
        val localRealizedByKey = realizedTradeDao.getAllOnce()
            .associateBy { "${it.ticker}_${it.closedAt}" }
            .toMutableMap()
        remoteTrades.forEach { remote ->
            val key = "${remote.ticker}_${remote.closedAt}"
            val local = localRealizedByKey[key]
            if (local == null) {
                val insertedId = realizedTradeDao.insert(remote)
                localRealizedByKey[key] = remote.copy(id = insertedId)
                pulled++
            } else {
                val remoteUpdatedMs = remoteUpdatedAtMap[key] ?: 0L
                if (shouldApplyRemoteRealizedTrade(local, remote, remoteUpdatedMs, lastSyncAtMs)) {
                    val merged = mergeRealizedTrade(local, remote)
                    realizedTradeDao.insert(merged)
                    localRealizedByKey[key] = merged
                    pulled++
                }
            }
        }
        return pulled
    }

    private suspend fun reconcileDividends(
        remoteDividends: List<DividendEntity>,
        remoteUpdatedAtMap: Map<String, Long>,
        lastSyncAtMs: Long
    ): Int {
        var pulled = 0
        val localDividendsByKey = dividendDao.getAllOnce()
            .associateBy { "${it.ticker}_${it.recordedAt}" }
            .toMutableMap()
        remoteDividends.forEach { remote ->
            val key = "${remote.ticker}_${remote.recordedAt}"
            val local = localDividendsByKey[key]
            if (local == null) {
                val insertedId = dividendDao.insert(remote)
                localDividendsByKey[key] = remote.copy(id = insertedId)
                pulled++
            } else {
                val remoteUpdatedMs = remoteUpdatedAtMap[key] ?: 0L
                if (shouldApplyRemoteDividend(local, remote, remoteUpdatedMs, lastSyncAtMs)) {
                    val updated = remote.copy(id = local.id)
                    dividendDao.insert(updated)
                    localDividendsByKey[key] = updated
                    pulled++
                }
            }
        }
        return pulled
    }

    private suspend fun reconcilePriceAlerts(
        remoteAlerts: List<PriceAlertEntity>,
        remoteUpdatedAtMap: Map<String, Long>,
        lastSyncAtMs: Long
    ): Int {
        var pulled = 0
        val localAlertsByKey = priceAlertDao.getAllOnce()
            .associateBy { "${it.ticker}_${it.createdAt}" }
            .toMutableMap()
        remoteAlerts.forEach { remote ->
            val key = "${remote.ticker}_${remote.createdAt}"
            val local = localAlertsByKey[key]
            if (local == null) {
                val insertedId = priceAlertDao.insert(remote)
                localAlertsByKey[key] = remote.copy(id = insertedId)
                pulled++
            } else {
                val remoteUpdatedMs = remoteUpdatedAtMap[key] ?: 0L
                val isRemoteNewer = isRemoteNewerThanLocal(
                    remoteUpdatedMs = remoteUpdatedMs,
                    lastSyncAtMs = lastSyncAtMs,
                    localBaselineMs = local.createdAt
                ) || (lastSyncAtMs == 0L && (remote.triggeredAt ?: 0L) > (local.triggeredAt ?: 0L))
                val differs = local.stockName != remote.stockName ||
                    local.condition != remote.condition ||
                    local.targetPrice != remote.targetPrice ||
                    local.isActive != remote.isActive ||
                    local.triggeredAt != remote.triggeredAt ||
                    local.triggeredPrice != remote.triggeredPrice ||
                    local.notes != remote.notes
                if (isRemoteNewer && differs) {
                    val updated = remote.copy(
                        id = local.id,
                        alertType = local.alertType,
                        lastKnownState = if (remote.isActive) "" else local.lastKnownState
                    )
                    priceAlertDao.update(updated)
                    localAlertsByKey[key] = updated
                    pulled++
                }
            }
        }
        return pulled
    }

    private suspend fun reconcileSyariahOverrides(remoteOverrides: List<SyariahOverrideEntity>): Int {
        var pulled = 0
        val localOverrides = syariahOverrideDao.getAllOnce().associateBy { it.ticker }
        remoteOverrides.forEach { remote ->
            val local = localOverrides[remote.ticker]
            if (local == null || remote.updatedAt > local.updatedAt) {
                syariahOverrideDao.upsert(remote)
                pulled++
            }
        }
        return pulled
    }
}
