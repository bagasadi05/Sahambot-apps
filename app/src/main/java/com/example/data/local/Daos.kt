package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchlistDao {
    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<WatchlistEntity>>

    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    suspend fun getAllOnce(): List<WatchlistEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM watchlist WHERE ticker = :ticker)")
    fun observeIsWatchlisted(ticker: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WatchlistEntity)

    @Query("DELETE FROM watchlist WHERE ticker = :ticker")
    suspend fun deleteByTicker(ticker: String)

    @Query(
        "UPDATE watchlist SET lastPrice = :price, changePercent = :changePct, verdict = :verdict, powerScore = :powerScore, asOf = :asOf WHERE ticker = :ticker"
    )
    suspend fun updateMarketSnapshot(
        ticker: String,
        price: Double?,
        changePct: Double?,
        verdict: String?,
        powerScore: Int?,
        asOf: String?
    )

    @Query(
        "UPDATE watchlist SET lastPrice = :price, changePercent = COALESCE(:changePct, changePercent) WHERE ticker = :ticker"
    )
    suspend fun updateLastPrice(
        ticker: String,
        price: Double,
        changePct: Double?
    )

    @Query("UPDATE portfolio_positions SET lastPrice = :price WHERE ticker = :ticker")
    suspend fun updatePortfolioTickerPriceInternal(ticker: String, price: Double)

    @Transaction
    suspend fun syncMarketSnapshotsBatch(updates: List<MarketSnapshotUpdate>) {
        for (update in updates) {
            updateMarketSnapshot(
                ticker = update.ticker,
                price = update.price,
                changePct = update.changePct,
                verdict = update.verdict,
                powerScore = update.powerScore,
                asOf = update.asOf
            )
            if (update.price != null && update.price > 0.0) {
                updatePortfolioTickerPriceInternal(update.ticker, update.price)
            }
        }
    }
}

data class MarketSnapshotUpdate(
    val ticker: String,
    val price: Double?,
    val changePct: Double?,
    val verdict: String?,
    val powerScore: Int?,
    val asOf: String?
)

@Dao
interface PortfolioDao {
    @Query("SELECT * FROM portfolio_positions ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PortfolioPositionEntity>>

    @Query("SELECT * FROM portfolio_positions ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<PortfolioPositionEntity>

    @Query("SELECT * FROM portfolio_positions WHERE id = :id")
    suspend fun getById(id: Long): PortfolioPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(position: PortfolioPositionEntity): Long

    @Update
    suspend fun update(position: PortfolioPositionEntity)

    @Query("UPDATE portfolio_positions SET status = 'MATCHED', lastPrice = COALESCE(:latestPrice, lastPrice) WHERE id = :id")
    suspend fun markAsMatched(id: Long, latestPrice: Double?)

    @Query("UPDATE portfolio_positions SET lastPrice = :price WHERE ticker = :ticker")
    suspend fun updateTickerPrice(ticker: String, price: Double)

    @Query("DELETE FROM portfolio_positions WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_regime WHERE id = 0")
    suspend fun getRegime(): CachedRegimeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveRegime(entity: CachedRegimeEntity)

    @Query("DELETE FROM cached_regime")
    suspend fun clearRegimeCache()

    @Query("SELECT * FROM cached_screener WHERE cacheKey = :key")
    suspend fun getScreener(key: String): CachedScreenerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveScreener(entity: CachedScreenerEntity)

    @Query("SELECT * FROM cached_stock_detail WHERE cacheKey = :key")
    suspend fun getStockDetail(key: String): CachedStockDetailEntity?

    @Query("SELECT * FROM cached_stock_detail WHERE cacheKey IN (:keys)")
    suspend fun getStockDetailsByKeys(keys: List<String>): List<CachedStockDetailEntity>

    @Query(
        "SELECT * FROM cached_stock_detail WHERE cacheKey LIKE 'standalone_' || :ticker || '_%' OR cacheKey LIKE 'server_%_' || :ticker || '_%' OR cacheKey LIKE :ticker || '_%' ORDER BY cachedAt DESC LIMIT 1"
    )
    suspend fun findLatestStockDetailForTicker(ticker: String): CachedStockDetailEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStockDetail(entity: CachedStockDetailEntity)

    @Query(
        "DELETE FROM cached_stock_detail WHERE cacheKey NOT IN (SELECT cacheKey FROM cached_stock_detail ORDER BY cachedAt DESC LIMIT :maxRows)"
    )
    suspend fun pruneStockDetails(maxRows: Int = 100)

    @Transaction
    suspend fun saveStockDetail(entity: CachedStockDetailEntity) {
        insertStockDetail(entity)
        pruneStockDetails(100)
    }

    @Query("DELETE FROM cached_screener")
    suspend fun clearScreenerCache()

    @Query("DELETE FROM cached_stock_detail")
    suspend fun clearDetailCache()
}

@Dao
interface BacktestDao {
    @Query("SELECT * FROM backtest_runs WHERE strategyProfile = :strategyProfile ORDER BY createdAt DESC")
    fun observeRunsByStrategy(strategyProfile: String): Flow<List<BacktestRunEntity>>

    @Query("SELECT * FROM backtest_runs ORDER BY createdAt DESC")
    fun observeAllRuns(): Flow<List<BacktestRunEntity>>

    @Query("SELECT * FROM backtest_trades WHERE strategyProfile = :strategyProfile ORDER BY exitDate DESC, id DESC")
    fun observeTradesByStrategy(strategyProfile: String): Flow<List<BacktestTradeEntity>>

    @Query("SELECT * FROM backtest_trades ORDER BY createdAt DESC, exitDate DESC")
    fun observeAllTrades(): Flow<List<BacktestTradeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: BacktestRunEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrades(trades: List<BacktestTradeEntity>)

    @Query("DELETE FROM backtest_trades WHERE ticker = :ticker AND strategyProfile = :strategyProfile")
    suspend fun deleteTradesForTickerAndStrategy(ticker: String, strategyProfile: String)

    @Query("DELETE FROM backtest_runs WHERE ticker = :ticker AND strategyProfile = :strategyProfile")
    suspend fun deleteRunsForTickerAndStrategy(ticker: String, strategyProfile: String)

    @Query("DELETE FROM backtest_trades WHERE runId = :runId")
    suspend fun deleteTradesByRunId(runId: String)

    @Query("DELETE FROM backtest_runs WHERE runId = :runId")
    suspend fun deleteRunById(runId: String)

    @Query("DELETE FROM backtest_trades WHERE strategyProfile = :strategyProfile")
    suspend fun clearTradesForStrategy(strategyProfile: String)

    @Query("DELETE FROM backtest_runs WHERE strategyProfile = :strategyProfile")
    suspend fun clearRunsForStrategy(strategyProfile: String)
}

@Dao
interface PriceAlertDao {
    @Query("SELECT * FROM price_alerts ORDER BY isActive DESC, triggeredAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<PriceAlertEntity>>

    @Query("SELECT * FROM price_alerts WHERE ticker = :ticker ORDER BY isActive DESC, createdAt DESC")
    fun observeByTicker(ticker: String): Flow<List<PriceAlertEntity>>

    @Query("SELECT COUNT(*) FROM price_alerts WHERE isActive = 1")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT * FROM price_alerts WHERE isActive = 1")
    suspend fun getActiveAlerts(): List<PriceAlertEntity>

    @Query("SELECT * FROM price_alerts ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<PriceAlertEntity>

    @Query("SELECT * FROM price_alerts WHERE id = :id")
    suspend fun getById(id: Long): PriceAlertEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alert: PriceAlertEntity): Long

    @Update
    suspend fun update(alert: PriceAlertEntity)

    @Query("UPDATE price_alerts SET isActive = :active WHERE id = :id")
    suspend fun setActive(id: Long, active: Boolean)

    @Query(
        "UPDATE price_alerts SET isActive = 0, triggeredAt = :triggeredAt, triggeredPrice = :triggeredPrice WHERE id = :id"
    )
    suspend fun markTriggered(id: Long, triggeredAt: Long, triggeredPrice: Double)

    @Query("UPDATE price_alerts SET lastKnownState = :state WHERE id = :id")
    suspend fun updateLastKnownState(id: Long, state: String)

    @Query("UPDATE price_alerts SET isActive = 1, triggeredAt = NULL, triggeredPrice = NULL, lastKnownState = '' WHERE id = :id")
    suspend fun reactivate(id: Long)

    @Query("DELETE FROM price_alerts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface RealizedTradeDao {
    @Query("SELECT * FROM realized_trades ORDER BY closedAt DESC")
    fun observeAll(): Flow<List<RealizedTradeEntity>>

    @Query("SELECT * FROM realized_trades ORDER BY closedAt DESC")
    suspend fun getAllOnce(): List<RealizedTradeEntity>

    @Query("SELECT * FROM realized_trades WHERE id = :id")
    suspend fun getById(id: Long): RealizedTradeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(trade: RealizedTradeEntity): Long

    @Query("DELETE FROM realized_trades WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface DividendDao {
    @Query("SELECT * FROM dividends ORDER BY payDateWib DESC, recordedAt DESC")
    fun observeAll(): Flow<List<DividendEntity>>

    @Query("SELECT * FROM dividends ORDER BY payDateWib DESC, recordedAt DESC")
    suspend fun getAllOnce(): List<DividendEntity>

    @Query("SELECT * FROM dividends WHERE id = :id")
    suspend fun getById(id: Long): DividendEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(dividend: DividendEntity): Long

    @Query("DELETE FROM dividends WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface SyariahOverrideDao {
    @Query("SELECT * FROM syariah_overrides ORDER BY ticker ASC")
    fun observeAll(): Flow<List<SyariahOverrideEntity>>

    @Query("SELECT * FROM syariah_overrides ORDER BY ticker ASC")
    suspend fun getAllOnce(): List<SyariahOverrideEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(override: SyariahOverrideEntity)

    @Query("DELETE FROM syariah_overrides WHERE ticker = :ticker")
    suspend fun deleteByTicker(ticker: String)

    @Query("DELETE FROM syariah_overrides")
    suspend fun clearAll()
}

@Dao
interface SignalHistoryDao {
    @Query("SELECT * FROM signal_history ORDER BY signalDateWib DESC, createdAt DESC")
    fun observeAll(): Flow<List<SignalHistoryEntity>>

    @Query("SELECT * FROM signal_history ORDER BY signalDateWib DESC, createdAt DESC")
    suspend fun getAllOnce(): List<SignalHistoryEntity>

    @Query("SELECT * FROM signal_history WHERE evaluatedAfter20d = 0 ORDER BY signalDateWib ASC")
    suspend fun getPendingSignals(): List<SignalHistoryEntity>

    @Query("SELECT * FROM signal_history WHERE ticker = :ticker AND signalDateWib <= :dateWib ORDER BY signalDateWib DESC LIMIT 1")
    suspend fun findLatestSignalOnOrBefore(ticker: String, dateWib: String): SignalHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(signal: SignalHistoryEntity): Long

    @Query(
        "UPDATE signal_history SET evaluatedAfter20d = 1, return20dPct = :return20dPct, ihsgReturn20dPct = :ihsgReturn20dPct, status = 'EVALUATED' WHERE signalKey = :signalKey"
    )
    suspend fun markEvaluated(signalKey: String, return20dPct: Double, ihsgReturn20dPct: Double)

    @Query("DELETE FROM signal_history")
    suspend fun clearAll()
}

@Dao
interface AlertStatusLogDao {
    @Query("SELECT * FROM alert_status_log ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<AlertStatusLogEntity>>

    @Query("SELECT * FROM alert_status_log WHERE statusKey = :statusKey")
    suspend fun getByKey(statusKey: String): AlertStatusLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: AlertStatusLogEntity)

    @Query("DELETE FROM alert_status_log WHERE statusKey = :statusKey")
    suspend fun deleteByKey(statusKey: String)
}
