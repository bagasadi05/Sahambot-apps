package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.local.DividendEntity
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.SyariahOverrideEntity
import com.example.data.local.WatchlistEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

data class CloudSyncSnapshot(
    val watchlist: List<WatchlistEntity> = emptyList(),
    val positions: List<PortfolioPositionEntity> = emptyList(),
    val realizedTrades: List<RealizedTradeEntity> = emptyList(),
    val dividends: List<DividendEntity> = emptyList(),
    val priceAlerts: List<PriceAlertEntity> = emptyList(),
    val syariahOverrides: List<SyariahOverrideEntity> = emptyList(),
    val positionUpdatedAtMillis: Map<String, Long> = emptyMap(),
    val alertUpdatedAtMillis: Map<String, Long> = emptyMap(),
    val realizedTradeUpdatedAtMillis: Map<String, Long> = emptyMap(),
    val dividendUpdatedAtMillis: Map<String, Long> = emptyMap(),
    val remoteDocsByCollection: Map<String, Map<String, Map<String, Any?>>> = emptyMap()
) {
    /**
     * Highest Firestore server-clock timestamp (ms) observed across all pulled remote
     * updatedAt maps, or 0L if none exist.
     */
    val maxObservedRemoteUpdatedMs: Long
        get() {
            var maxTs = 0L
            for (ts in positionUpdatedAtMillis.values) if (ts > maxTs) maxTs = ts
            for (ts in alertUpdatedAtMillis.values) if (ts > maxTs) maxTs = ts
            for (ts in realizedTradeUpdatedAtMillis.values) if (ts > maxTs) maxTs = ts
            for (ts in dividendUpdatedAtMillis.values) if (ts > maxTs) maxTs = ts
            return maxTs
        }
}

internal data class PendingCloudWrite(
    val collection: String,
    val docId: String,
    val payload: Map<String, Any>,
    val merge: Boolean
)

data class CloudSyncResult(
    val pushedCount: Int,
    val pulledCount: Int,
    val syncedAtMillis: Long = System.currentTimeMillis()
)

class CloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        internal const val MAX_BATCH_OPS = 450
        internal const val COL_WATCHLIST = "watchlist"
        internal const val COL_POSITIONS = "positions"
        internal const val COL_REALIZED_TRADES = "realized_trades"
        internal const val COL_DIVIDENDS = "dividends"
        internal const val COL_PRICE_ALERTS = "price_alerts"
        internal const val COL_SYARIAH_OVERRIDES = "syariah_overrides"

        internal fun planPushWrites(
            uid: String,
            local: CloudSyncSnapshot,
            remoteDocs: Map<String, Map<String, Map<String, Any?>>>
        ): List<PendingCloudWrite> {
            val writes = mutableListOf<PendingCloudWrite>()

            fun enqueueIfChanged(
                collection: String,
                docId: String,
                createMap: Map<String, Any>,
                updateMap: Map<String, Any>
            ) {
                val existingRemote = remoteDocs[collection]?.get(docId)
                if (existingRemote == null) {
                    writes.add(
                        PendingCloudWrite(
                            collection = collection,
                            docId = docId,
                            payload = createMap,
                            merge = false
                        )
                    )
                } else if (CloudPayloadBuilder.hasRemoteDiff(existingRemote, updateMap)) {
                    writes.add(
                        PendingCloudWrite(
                            collection = collection,
                            docId = docId,
                            payload = updateMap,
                            merge = true
                        )
                    )
                }
            }

            for (item in local.watchlist) {
                enqueueIfChanged(
                    collection = COL_WATCHLIST,
                    docId = CloudPayloadBuilder.sanitizeDocId(item.ticker),
                    createMap = CloudPayloadBuilder.watchlistCreateMap(uid, item),
                    updateMap = CloudPayloadBuilder.watchlistUpdateMap(item)
                )
            }
            for (item in local.positions) {
                enqueueIfChanged(
                    collection = COL_POSITIONS,
                    docId = CloudPayloadBuilder.sanitizeDocId("pos_${item.ticker}_${item.createdAt}"),
                    createMap = CloudPayloadBuilder.positionCreateMap(uid, item),
                    updateMap = CloudPayloadBuilder.positionUpdateMap(item)
                )
            }
            for (item in local.realizedTrades) {
                enqueueIfChanged(
                    collection = COL_REALIZED_TRADES,
                    docId = CloudPayloadBuilder.sanitizeDocId("tr_${item.ticker}_${item.closedAt}"),
                    createMap = CloudPayloadBuilder.realizedTradeCreateMap(uid, item),
                    updateMap = CloudPayloadBuilder.realizedTradeUpdateMap(item)
                )
            }
            for (item in local.dividends) {
                enqueueIfChanged(
                    collection = COL_DIVIDENDS,
                    docId = CloudPayloadBuilder.sanitizeDocId("div_${item.ticker}_${item.recordedAt}"),
                    createMap = CloudPayloadBuilder.dividendCreateMap(uid, item),
                    updateMap = CloudPayloadBuilder.dividendUpdateMap(item)
                )
            }
            for (item in local.priceAlerts) {
                enqueueIfChanged(
                    collection = COL_PRICE_ALERTS,
                    docId = CloudPayloadBuilder.sanitizeDocId("al_${item.ticker}_${item.createdAt}"),
                    createMap = CloudPayloadBuilder.priceAlertCreateMap(uid, item),
                    updateMap = CloudPayloadBuilder.priceAlertUpdateMap(item)
                )
            }
            for (item in local.syariahOverrides) {
                enqueueIfChanged(
                    collection = COL_SYARIAH_OVERRIDES,
                    docId = CloudPayloadBuilder.sanitizeDocId(item.ticker),
                    createMap = CloudPayloadBuilder.syariahOverrideCreateMap(uid, item),
                    updateMap = CloudPayloadBuilder.syariahOverrideUpdateMap(item)
                )
            }
            return writes
        }

        internal fun chunkWrites(
            writes: List<PendingCloudWrite>,
            maxOpsPerBatch: Int = MAX_BATCH_OPS
        ): List<List<PendingCloudWrite>> {
            if (writes.isEmpty()) return emptyList()
            val safeLimit = maxOpsPerBatch.coerceIn(1, MAX_BATCH_OPS)
            return writes.chunked(safeLimit)
        }

        internal fun chunkDeleteEntries(
            entries: List<CloudDeletionTombstones.Entry>,
            maxOpsPerBatch: Int = MAX_BATCH_OPS
        ): List<List<CloudDeletionTombstones.Entry>> {
            if (entries.isEmpty()) return emptyList()
            val safeLimit = maxOpsPerBatch.coerceIn(1, MAX_BATCH_OPS)
            return entries.chunked(safeLimit)
        }

        internal suspend fun executeBatchDeletesWithFallback(
            entries: List<CloudDeletionTombstones.Entry>,
            maxOpsPerBatch: Int = MAX_BATCH_OPS,
            commitBatch: suspend (List<CloudDeletionTombstones.Entry>) -> Result<Unit>,
            deleteSingle: suspend (CloudDeletionTombstones.Entry) -> Result<Unit>
        ): Set<String> {
            if (entries.isEmpty()) return emptySet()
            val deletedKeys = LinkedHashSet<String>(entries.size)
            for (chunk in chunkDeleteEntries(entries, maxOpsPerBatch)) {
                val batchResult = commitBatch(chunk)
                if (batchResult.isSuccess) {
                    chunk.forEach { deletedKeys.add(it.key) }
                } else {
                    for (entry in chunk) {
                        if (deleteSingle(entry).isSuccess) {
                            deletedKeys.add(entry.key)
                        }
                    }
                }
            }
            return deletedKeys
        }
    }

    private data class PulledQuerySnapshots(
        val watchlist: QuerySnapshot,
        val positions: QuerySnapshot,
        val realized: QuerySnapshot,
        val dividends: QuerySnapshot,
        val alerts: QuerySnapshot,
        val overrides: QuerySnapshot
    )

    private suspend fun fetchAllSubcollectionsParallel(userDoc: DocumentReference): PulledQuerySnapshots =
        coroutineScope {
            val watchlistDeferred = async { userDoc.collection(COL_WATCHLIST).get().await() }
            val positionsDeferred = async { userDoc.collection(COL_POSITIONS).get().await() }
            val realizedDeferred = async { userDoc.collection(COL_REALIZED_TRADES).get().await() }
            val dividendsDeferred = async { userDoc.collection(COL_DIVIDENDS).get().await() }
            val alertsDeferred = async { userDoc.collection(COL_PRICE_ALERTS).get().await() }
            val overridesDeferred = async { userDoc.collection(COL_SYARIAH_OVERRIDES).get().await() }
            PulledQuerySnapshots(
                watchlist = watchlistDeferred.await(),
                positions = positionsDeferred.await(),
                realized = realizedDeferred.await(),
                dividends = dividendsDeferred.await(),
                alerts = alertsDeferred.await(),
                overrides = overridesDeferred.await()
            )
        }

    private fun extractRemoteDocMap(snapshot: QuerySnapshot): Map<String, Map<String, Any?>> =
        snapshot.documents.associate { doc -> doc.id to (doc.data ?: emptyMap()) }

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Silakan masuk dengan akun Google terlebih dahulu untuk sinkronisasi cloud.")
        }
        return uid
    }

    /**
     * Atomically creates or merge-updates a Firestore document inside a transaction,
     * eliminating get() -> set()/update() TOCTOU races and skipping no-op writes
     * whenever the remote document already matches the local payload.
     */
    private suspend fun upsertIfChanged(
        ref: DocumentReference,
        createMap: Map<String, Any>,
        updateMap: Map<String, Any>
    ): Boolean {
        return db.runTransaction { tx ->
            val snap = tx.get(ref)
            if (!snap.exists()) {
                tx.set(ref, createMap)
                true
            } else if (CloudPayloadBuilder.hasRemoteDiff(snap.data, updateMap)) {
                tx.set(ref, updateMap, SetOptions.merge())
                true
            } else {
                false
            }
        }.await()
    }

    suspend fun ensureUserProfile(): Result<Unit> {
        var path = "users/unauthenticated"
        return try {
            val user = auth.currentUser
                ?: throw IllegalStateException("Akun Google belum aktif.")
            val uid = user.uid
            val ref = db.collection("users").document(uid)
            path = ref.path
            val displayName = user.displayName?.take(120)?.takeIf { it.isNotBlank() }
            val email = user.email?.take(180)?.takeIf { it.isNotBlank() }

            @Suppress("UNCHECKED_CAST")
            val createMap = mutableMapOf<String, Any?>(
                "userId" to uid,
                "displayName" to displayName,
                "email" to email,
                "syncVersion" to 2,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            @Suppress("UNCHECKED_CAST")
            val updateMap = mutableMapOf<String, Any?>(
                "displayName" to displayName,
                "email" to email,
                "syncVersion" to 2,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            upsertIfChanged(ref, createMap, updateMap)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun pullAll(): Result<CloudSyncSnapshot> {
        var currentPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val userDoc = db.collection("users").document(uid)
            currentPath = "users/$uid/*"

            val snaps = fetchAllSubcollectionsParallel(userDoc)

            val watchlist = snaps.watchlist
                .toObjects(CloudWatchlistItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .map { it.toEntity() }

            val cloudPositions = snaps.positions
                .toObjects(CloudPositionItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val positionUpdatedAtMillis = HashMap<String, Long>(cloudPositions.size)
            val positions = cloudPositions.map { cloudItem ->
                val entity = cloudItem.toEntity()
                val remoteUpdatedMs = cloudItem.updatedAt?.toDate()?.time
                    ?: cloudItem.createdAt?.toDate()?.time
                    ?: 0L
                if (remoteUpdatedMs > 0L) {
                    positionUpdatedAtMillis["${entity.ticker}_${entity.createdAt}"] = remoteUpdatedMs
                }
                entity
            }

            val cloudRealized = snaps.realized
                .toObjects(CloudRealizedTradeItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val realizedTradeUpdatedAtMillis = HashMap<String, Long>(cloudRealized.size)
            val realized = cloudRealized.map { cloudItem ->
                val entity = cloudItem.toEntity()
                val remoteUpdatedMs = cloudItem.updatedAt?.toDate()?.time
                    ?: cloudItem.createdAt?.toDate()?.time
                    ?: 0L
                if (remoteUpdatedMs > 0L) {
                    realizedTradeUpdatedAtMillis["${entity.ticker}_${entity.closedAt}"] = remoteUpdatedMs
                }
                entity
            }

            val cloudDividends = snaps.dividends
                .toObjects(CloudDividendItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val dividendUpdatedAtMillis = HashMap<String, Long>(cloudDividends.size)
            val dividends = cloudDividends.map { cloudItem ->
                val entity = cloudItem.toEntity()
                val remoteUpdatedMs = cloudItem.updatedAt?.toDate()?.time
                    ?: cloudItem.createdAt?.toDate()?.time
                    ?: 0L
                if (remoteUpdatedMs > 0L) {
                    dividendUpdatedAtMillis["${entity.ticker}_${entity.recordedAt}"] = remoteUpdatedMs
                }
                entity
            }

            val cloudAlerts = snaps.alerts
                .toObjects(CloudPriceAlertItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val alertUpdatedAtMillis = HashMap<String, Long>(cloudAlerts.size)
            val alerts = cloudAlerts.map { cloudItem ->
                val entity = cloudItem.toEntity()
                val remoteUpdatedMs = cloudItem.updatedAt?.toDate()?.time
                    ?: cloudItem.createdAt?.toDate()?.time
                    ?: 0L
                if (remoteUpdatedMs > 0L) {
                    alertUpdatedAtMillis["${entity.ticker}_${entity.createdAt}"] = remoteUpdatedMs
                }
                entity
            }

            val overrides = snaps.overrides
                .toObjects(CloudSyariahOverrideItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .map { it.toEntity() }

            val remoteDocsByCollection = mapOf(
                COL_WATCHLIST to extractRemoteDocMap(snaps.watchlist),
                COL_POSITIONS to extractRemoteDocMap(snaps.positions),
                COL_REALIZED_TRADES to extractRemoteDocMap(snaps.realized),
                COL_DIVIDENDS to extractRemoteDocMap(snaps.dividends),
                COL_PRICE_ALERTS to extractRemoteDocMap(snaps.alerts),
                COL_SYARIAH_OVERRIDES to extractRemoteDocMap(snaps.overrides)
            )

            Result.success(
                CloudSyncSnapshot(
                    watchlist = watchlist,
                    positions = positions,
                    realizedTrades = realized,
                    dividends = dividends,
                    priceAlerts = alerts,
                    syariahOverrides = overrides,
                    positionUpdatedAtMillis = positionUpdatedAtMillis,
                    alertUpdatedAtMillis = alertUpdatedAtMillis,
                    realizedTradeUpdatedAtMillis = realizedTradeUpdatedAtMillis,
                    dividendUpdatedAtMillis = dividendUpdatedAtMillis,
                    remoteDocsByCollection = remoteDocsByCollection
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, currentPath)
            Result.failure(e)
        }
    }

    suspend fun pushAll(
        local: CloudSyncSnapshot,
        pulledRemoteDocs: Map<String, Map<String, Map<String, Any?>>>? = null
    ): Result<Int> {
        var currentPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val userDoc = db.collection("users").document(uid)
            currentPath = "users/$uid/*"

            val remoteDocs = pulledRemoteDocs ?: run {
                val snaps = fetchAllSubcollectionsParallel(userDoc)
                mapOf(
                    COL_WATCHLIST to extractRemoteDocMap(snaps.watchlist),
                    COL_POSITIONS to extractRemoteDocMap(snaps.positions),
                    COL_REALIZED_TRADES to extractRemoteDocMap(snaps.realized),
                    COL_DIVIDENDS to extractRemoteDocMap(snaps.dividends),
                    COL_PRICE_ALERTS to extractRemoteDocMap(snaps.alerts),
                    COL_SYARIAH_OVERRIDES to extractRemoteDocMap(snaps.overrides)
                )
            }

            val pendingWrites = planPushWrites(uid, local, remoteDocs)
            if (pendingWrites.isEmpty()) {
                return Result.success(0)
            }

            ensureUserProfile().getOrThrow()

            for (chunk in chunkWrites(pendingWrites, MAX_BATCH_OPS)) {
                val batch = db.batch()
                for (op in chunk) {
                    val ref = userDoc.collection(op.collection).document(op.docId)
                    currentPath = ref.path
                    if (op.merge) {
                        batch.set(ref, op.payload, SetOptions.merge())
                    } else {
                        batch.set(ref, op.payload)
                    }
                }
                batch.commit().await()
            }

            Result.success(pendingWrites.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudWatchlist(ticker: String): Result<Unit> = deleteDoc("watchlist", ticker)
    suspend fun deleteCloudPosition(ticker: String, createdAt: Long): Result<Unit> =
        deleteDoc("positions", "pos_${ticker}_$createdAt")
    suspend fun deleteCloudRealizedTrade(ticker: String, closedAt: Long): Result<Unit> =
        deleteDoc("realized_trades", "tr_${ticker}_$closedAt")
    suspend fun deleteCloudDividend(ticker: String, recordedAt: Long): Result<Unit> =
        deleteDoc("dividends", "div_${ticker}_$recordedAt")
    suspend fun deleteCloudAlert(ticker: String, createdAt: Long): Result<Unit> =
        deleteDoc("price_alerts", "al_${ticker}_$createdAt")
    suspend fun deleteCloudSyariahOverride(ticker: String): Result<Unit> =
        deleteDoc("syariah_overrides", ticker)

    /**
     * Deletes a specific cloud document by subcollection and raw docId.
     * Unlike best-effort [deleteDoc], this requires an active authenticated session
     * so offline/signed-out deletion tombstones are only cleared once confirmed on Firestore.
     */
    suspend fun deleteCloudDocument(collection: String, rawDocId: String): Result<Unit> {
        val normalizedCollection = collection.trim().lowercase()
        if (normalizedCollection !in CloudDeletionTombstones.ALLOWED_COLLECTIONS) {
            return Result.failure(IllegalArgumentException("Unsupported cloud collection: $collection"))
        }
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Akun Google belum aktif."))
        }
        val docId = CloudPayloadBuilder.sanitizeDocId(rawDocId)
        val ref = db.collection("users").document(uid).collection(normalizedCollection).document(docId)
        return try {
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }

    /**
     * Batch-deletes cloud documents in chunks of [MAX_BATCH_OPS] (450), falling back to
     * per-document [deleteCloudDocument] if a batch commit fails so one transient error
     * does not block the remaining deletions in the chunk.
     */
    suspend fun deleteCloudDocumentsBatch(
        entries: List<CloudDeletionTombstones.Entry>
    ): Set<String> {
        if (entries.isEmpty()) return emptySet()
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) return emptySet()
        val userDoc = db.collection("users").document(uid)
        return executeBatchDeletesWithFallback(
            entries = entries,
            maxOpsPerBatch = MAX_BATCH_OPS,
            commitBatch = { chunk ->
                var currentPath = "users/$uid/*"
                try {
                    val batch = db.batch()
                    for (entry in chunk) {
                        val normalizedCollection = entry.collection.trim().lowercase()
                        if (normalizedCollection !in CloudDeletionTombstones.ALLOWED_COLLECTIONS) {
                            throw IllegalArgumentException("Unsupported cloud collection: ${entry.collection}")
                        }
                        val docId = CloudPayloadBuilder.sanitizeDocId(entry.docId)
                        val ref = userDoc.collection(normalizedCollection).document(docId)
                        currentPath = ref.path
                        batch.delete(ref)
                    }
                    batch.commit().await()
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.DELETE, currentPath)
                    Result.failure(e)
                }
            },
            deleteSingle = { entry ->
                deleteCloudDocument(entry.collection, entry.docId)
            }
        )
    }

    private suspend fun deleteDoc(subcollection: String, rawId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val docId = CloudPayloadBuilder.sanitizeDocId(rawId)
        val ref = db.collection("users").document(uid).collection(subcollection).document(docId)
        return try {
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }
}

/**
 * Pure Kotlin codec and pruning helpers for lightweight offline deletion tombstones.
 * Stored as a JSON map of `"collection/sanitizedDocId" -> deletedAtMillis` in SettingsDataStore.
 */
object CloudDeletionTombstones {
    const val MAX_TOMBSTONES: Int = 500
    const val TOMBSTONE_TTL_MS: Long = 90L * 24L * 60L * 60L * 1000L

    val ALLOWED_COLLECTIONS: Set<String> = setOf(
        CloudSyncRepository.COL_WATCHLIST,
        CloudSyncRepository.COL_POSITIONS,
        CloudSyncRepository.COL_REALIZED_TRADES,
        CloudSyncRepository.COL_DIVIDENDS,
        CloudSyncRepository.COL_PRICE_ALERTS,
        CloudSyncRepository.COL_SYARIAH_OVERRIDES
    )

    data class Entry(
        val key: String,
        val collection: String,
        val docId: String,
        val deletedAtMillis: Long
    )

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapAdapter by lazy {
        val type = Types.newParameterizedType(
            Map::class.java,
            String::class.java,
            java.lang.Long::class.java
        )
        moshi.adapter<Map<String, Long>>(type)
    }

    fun makeKey(collection: String, rawDocId: String): String {
        val cleanCollection = collection.trim().lowercase()
        val cleanDocId = CloudPayloadBuilder.sanitizeDocId(rawDocId)
        return "$cleanCollection/$cleanDocId"
    }

    fun parseEntry(key: String, deletedAtMillis: Long): Entry? {
        val slash = key.indexOf('/')
        if (slash <= 0 || slash >= key.lastIndex) return null
        val collection = key.substring(0, slash).trim().lowercase()
        if (collection !in ALLOWED_COLLECTIONS) return null
        val docId = key.substring(slash + 1).trim()
        if (docId.isEmpty()) return null
        return Entry(
            key = "$collection/$docId",
            collection = collection,
            docId = docId,
            deletedAtMillis = deletedAtMillis.coerceAtLeast(0L)
        )
    }

    fun parseJson(rawJson: String?): Map<String, Long> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        val decoded = runCatching { mapAdapter.fromJson(rawJson) }.getOrNull() ?: return emptyMap()
        val cleaned = LinkedHashMap<String, Long>(decoded.size)
        for ((k, v) in decoded) {
            val parsed = parseEntry(k, v) ?: continue
            cleaned[parsed.key] = parsed.deletedAtMillis
        }
        return cleaned
    }

    fun serializeJson(entries: Map<String, Long>): String {
        if (entries.isEmpty()) return ""
        return mapAdapter.toJson(entries)
    }

    fun addTombstone(
        existing: Map<String, Long>,
        collection: String,
        rawDocId: String,
        deletedAtMillis: Long = System.currentTimeMillis()
    ): Map<String, Long> {
        val cleanCollection = collection.trim().lowercase()
        if (cleanCollection !in ALLOWED_COLLECTIONS) return existing
        val key = makeKey(cleanCollection, rawDocId)
        val merged = LinkedHashMap<String, Long>(existing.size + 1)
        val cutoff = (deletedAtMillis - TOMBSTONE_TTL_MS).coerceAtLeast(0L)
        for ((k, ts) in existing) {
            if (ts >= cutoff) {
                merged[k] = ts
            }
        }
        merged[key] = deletedAtMillis.coerceAtLeast(1L)
        if (merged.size <= MAX_TOMBSTONES) return merged
        return merged.entries
            .sortedByDescending { it.value }
            .take(MAX_TOMBSTONES)
            .associate { it.key to it.value }
    }

    fun removeTombstone(
        existing: Map<String, Long>,
        collection: String,
        rawDocId: String
    ): Map<String, Long> {
        if (existing.isEmpty()) return existing
        val key = makeKey(collection, rawDocId)
        if (!existing.containsKey(key)) return existing
        val copy = LinkedHashMap(existing)
        copy.remove(key)
        return copy
    }

    fun removeKeys(
        existing: Map<String, Long>,
        keysToRemove: Set<String>
    ): Map<String, Long> {
        if (existing.isEmpty() || keysToRemove.isEmpty()) return existing
        val copy = LinkedHashMap(existing)
        keysToRemove.forEach { copy.remove(it) }
        return copy
    }
}
