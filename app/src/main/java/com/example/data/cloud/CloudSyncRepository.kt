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
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

data class CloudSyncSnapshot(
    val watchlist: List<WatchlistEntity> = emptyList(),
    val positions: List<PortfolioPositionEntity> = emptyList(),
    val realizedTrades: List<RealizedTradeEntity> = emptyList(),
    val dividends: List<DividendEntity> = emptyList(),
    val priceAlerts: List<PriceAlertEntity> = emptyList(),
    val syariahOverrides: List<SyariahOverrideEntity> = emptyList(),
    val positionUpdatedAtMillis: Map<String, Long> = emptyMap(),
    val alertUpdatedAtMillis: Map<String, Long> = emptyMap()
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

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Silakan masuk dengan akun Google terlebih dahulu untuk sinkronisasi cloud.")
        }
        return uid
    }

    suspend fun ensureUserProfile(): Result<Unit> {
        var path = "users/unauthenticated"
        return try {
            val user = auth.currentUser
                ?: throw IllegalStateException("Akun Google belum aktif.")
            val uid = user.uid
            val ref = db.collection("users").document(uid)
            path = ref.path
            val existing = ref.get().await()
            val displayName = user.displayName?.take(120)?.takeIf { it.isNotBlank() }
            val email = user.email?.take(180)?.takeIf { it.isNotBlank() }

            if (!existing.exists()) {
                val createMap = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "displayName" to displayName,
                    "email" to email,
                    "syncVersion" to 2,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                @Suppress("UNCHECKED_CAST")
                ref.set(createMap.filterValues { it != null } as Map<String, Any>).await()
            } else {
                val updateMap = mutableMapOf<String, Any?>(
                    "displayName" to displayName,
                    "email" to email,
                    "syncVersion" to 2,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                @Suppress("UNCHECKED_CAST")
                ref.update(updateMap.filterValues { it != null } as Map<String, Any>).await()
            }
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

            currentPath = "users/$uid/watchlist"
            val watchlist = userDoc.collection("watchlist").get().await()
                .toObjects(CloudWatchlistItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .map { it.toEntity() }

            currentPath = "users/$uid/positions"
            val cloudPositions = userDoc.collection("positions").get().await()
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

            currentPath = "users/$uid/realized_trades"
            val realized = userDoc.collection("realized_trades").get().await()
                .toObjects(CloudRealizedTradeItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .map { it.toEntity() }

            currentPath = "users/$uid/dividends"
            val dividends = userDoc.collection("dividends").get().await()
                .toObjects(CloudDividendItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .map { it.toEntity() }

            currentPath = "users/$uid/price_alerts"
            val cloudAlerts = userDoc.collection("price_alerts").get().await()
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

            currentPath = "users/$uid/syariah_overrides"
            val overrides = userDoc.collection("syariah_overrides").get().await()
                .toObjects(CloudSyariahOverrideItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .map { it.toEntity() }

            Result.success(
                CloudSyncSnapshot(
                    watchlist = watchlist,
                    positions = positions,
                    realizedTrades = realized,
                    dividends = dividends,
                    priceAlerts = alerts,
                    syariahOverrides = overrides,
                    positionUpdatedAtMillis = positionUpdatedAtMillis,
                    alertUpdatedAtMillis = alertUpdatedAtMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, currentPath)
            Result.failure(e)
        }
    }

    suspend fun pushAll(local: CloudSyncSnapshot): Result<Int> {
        var currentPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            ensureUserProfile().getOrThrow()
            val userDoc = db.collection("users").document(uid)
            var count = 0

            for (item in local.watchlist) {
                val docId = CloudPayloadBuilder.sanitizeDocId(item.ticker)
                val ref = userDoc.collection("watchlist").document(docId)
                currentPath = ref.path
                val snap = ref.get().await()
                if (snap.exists()) {
                    ref.update(CloudPayloadBuilder.watchlistUpdateMap(item)).await()
                } else {
                    ref.set(CloudPayloadBuilder.watchlistCreateMap(uid, item)).await()
                }
                count++
            }

            for (item in local.positions) {
                val docId = CloudPayloadBuilder.sanitizeDocId("pos_${item.ticker}_${item.createdAt}")
                val ref = userDoc.collection("positions").document(docId)
                currentPath = ref.path
                val snap = ref.get().await()
                if (snap.exists()) {
                    ref.update(CloudPayloadBuilder.positionUpdateMap(item)).await()
                } else {
                    ref.set(CloudPayloadBuilder.positionCreateMap(uid, item)).await()
                }
                count++
            }

            for (item in local.realizedTrades) {
                val docId = CloudPayloadBuilder.sanitizeDocId("tr_${item.ticker}_${item.closedAt}")
                val ref = userDoc.collection("realized_trades").document(docId)
                currentPath = ref.path
                val snap = ref.get().await()
                if (snap.exists()) {
                    val remoteNotes = snap.getString("notes").orEmpty()
                    val localNotes = item.notes.take(400)
                    if (remoteNotes != localNotes) {
                        ref.update(CloudPayloadBuilder.realizedTradeUpdateMap(item)).await()
                        count++
                    }
                } else {
                    ref.set(CloudPayloadBuilder.realizedTradeCreateMap(uid, item)).await()
                    count++
                }
            }

            for (item in local.dividends) {
                val docId = CloudPayloadBuilder.sanitizeDocId("div_${item.ticker}_${item.recordedAt}")
                val ref = userDoc.collection("dividends").document(docId)
                currentPath = ref.path
                val snap = ref.get().await()
                if (snap.exists()) {
                    val updateMap = CloudPayloadBuilder.dividendUpdateMap(item)
                    val changed = (snap.getLong("lots")?.toInt() != (updateMap["lots"] as Int)) ||
                        (snap.getDouble("dividendPerShare") != (updateMap["dividendPerShare"] as Double)) ||
                        (snap.getDouble("grossAmountIdr") != (updateMap["grossAmountIdr"] as Double)) ||
                        (snap.getDouble("taxPct") != (updateMap["taxPct"] as Double)) ||
                        (snap.getDouble("netAmountIdr") != (updateMap["netAmountIdr"] as Double)) ||
                        (snap.getString("payDateWib") != (updateMap["payDateWib"] as String)) ||
                        (snap.getString("notes").orEmpty() != (updateMap["notes"] as String))
                    if (changed) {
                        ref.update(updateMap).await()
                        count++
                    }
                } else {
                    ref.set(CloudPayloadBuilder.dividendCreateMap(uid, item)).await()
                    count++
                }
            }

            for (item in local.priceAlerts) {
                val docId = CloudPayloadBuilder.sanitizeDocId("al_${item.ticker}_${item.createdAt}")
                val ref = userDoc.collection("price_alerts").document(docId)
                currentPath = ref.path
                val snap = ref.get().await()
                if (snap.exists()) {
                    ref.update(CloudPayloadBuilder.priceAlertUpdateMap(item)).await()
                } else {
                    ref.set(CloudPayloadBuilder.priceAlertCreateMap(uid, item)).await()
                }
                count++
            }

            for (item in local.syariahOverrides) {
                val docId = CloudPayloadBuilder.sanitizeDocId(item.ticker)
                val ref = userDoc.collection("syariah_overrides").document(docId)
                currentPath = ref.path
                val snap = ref.get().await()
                if (snap.exists()) {
                    ref.update(CloudPayloadBuilder.syariahOverrideUpdateMap(item)).await()
                } else {
                    ref.set(CloudPayloadBuilder.syariahOverrideCreateMap(uid, item)).await()
                }
                count++
            }

            Result.success(count)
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
