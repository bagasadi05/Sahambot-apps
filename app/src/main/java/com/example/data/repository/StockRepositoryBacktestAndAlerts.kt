package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.cloud.CloudSyncRepository
import com.example.data.local.BacktestRunEntity
import com.example.data.local.BacktestTradeEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.TradingProfile
import com.example.data.remote.YahooFinanceClient
import com.example.data.remote.YahooFinanceMapper
import com.example.domain.LocalAnalyticsEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Local Room walk-forward backtest persistence and Price Alert CRUD helpers
 * extracted from [StockRepository].
 */
internal suspend fun StockRepository.runAndPersistBacktestImpl(
    rawTicker: String,
    profile: TradingProfile
): Result<BacktestRunEntity> = withContext(Dispatchers.IO) {
    val ticker = rawTicker.uppercase().trim().removeSuffix(".JK")
    if (ticker.length < 3) {
        return@withContext Result.failure(IllegalArgumentException("Kode saham tidak valid (cth: BRIS, TLKM)."))
    }
    if (!isNetworkAvailable()) {
        return@withContext Result.failure(IllegalStateException("Perangkat offline — koneksi internet diperlukan untuk mengunduh data historis 2 tahun."))
    }
    try {
        val symbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
        val payload = YahooFinanceClient.fetchHistoricalOhlcv(
            symbol = symbol,
            range = "2y",
            interval = "1d"
        )
        val dailyBars = YahooFinanceMapper.toRawBars(payload.candles)
        if (dailyBars.size < 75) {
            return@withContext Result.failure(IllegalStateException("Data historis $ticker terlalu pendek (${dailyBars.size} hari bursa, minimal 75 hari)."))
        }

        val sim = withContext(Dispatchers.Default) {
            LocalAnalyticsEngine.runDetailedWalkForwardBacktest(dailyBars, profile)
        }
        val now = System.currentTimeMillis()
        val runId = "${ticker}_${profile.name}_$now"
        val summary = sim.summary

        val runEntity = BacktestRunEntity(
            runId = runId,
            ticker = ticker,
            strategyProfile = profile.name,
            sampleDays = summary.sampleDays,
            totalTrades = summary.totalTrades,
            wins = summary.wins,
            losses = summary.losses,
            winRatePct = summary.winRatePct ?: 0.0,
            profitFactor = summary.profitFactor ?: 0.0,
            avgReturnNetPct = summary.avgReturnNetPct ?: 0.0,
            cumulativeReturnPct = summary.cumulativeReturnPct ?: 0.0,
            maxDrawdownPct = summary.maxDrawdownPct ?: 0.0,
            expectancyPct = summary.expectancyPct ?: 0.0,
            createdAt = now
        )

        val tradeEntities = sim.trades.map { t ->
            BacktestTradeEntity(
                runId = runId,
                ticker = ticker,
                strategyProfile = profile.name,
                entryDate = t.entryDate,
                exitDate = t.exitDate,
                entryPrice = t.entryPrice,
                stopLossPrice = t.stopLossPrice,
                takeProfitPrice = t.takeProfitPrice,
                exitPrice = t.exitPrice,
                exitReason = t.exitReason,
                holdingDays = t.holdingDays,
                netReturnPct = t.netReturnPct,
                isWin = t.isWin,
                createdAt = now
            )
        }

        // Replace prior simulation for the same ticker + strategy so aggregate metrics stay accurate
        database.withTransaction {
            backtestDao.deleteTradesForTickerAndStrategy(ticker, profile.name)
            backtestDao.deleteRunsForTickerAndStrategy(ticker, profile.name)
            backtestDao.insertRun(runEntity)
            if (tradeEntities.isNotEmpty()) {
                backtestDao.insertTrades(tradeEntities)
            }
        }
        Result.success(runEntity)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(
            IllegalStateException(e.message ?: "Gagal menjalankan simulasi backtest untuk $ticker.", e)
        )
    }
}

internal suspend fun StockRepository.runAndPersistBacktestAllProfilesImpl(
    rawTicker: String
): Result<List<BacktestRunEntity>> = withContext(Dispatchers.IO) {
    val ticker = rawTicker.uppercase().trim().removeSuffix(".JK")
    if (ticker.length < 3) {
        return@withContext Result.failure(IllegalArgumentException("Kode saham tidak valid (cth: BRIS, TLKM)."))
    }
    if (!isNetworkAvailable()) {
        return@withContext Result.failure(IllegalStateException("Perangkat offline — koneksi internet diperlukan untuk mengunduh data historis 2 tahun."))
    }
    try {
        val symbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
        val payload = YahooFinanceClient.fetchHistoricalOhlcv(
            symbol = symbol,
            range = "2y",
            interval = "1d"
        )
        val dailyBars = YahooFinanceMapper.toRawBars(payload.candles)
        if (dailyBars.size < 75) {
            return@withContext Result.failure(IllegalStateException("Data historis $ticker terlalu pendek (${dailyBars.size} hari bursa, minimal 75 hari)."))
        }

        val baseNow = System.currentTimeMillis()
        val pendingWrites = withContext(Dispatchers.Default) {
            TradingProfile.entries.mapIndexed { idx, profile ->
                val sim = LocalAnalyticsEngine.runDetailedWalkForwardBacktest(dailyBars, profile)
                val now = baseNow + idx
                val runId = "${ticker}_${profile.name}_$now"
                val summary = sim.summary

                val runEntity = BacktestRunEntity(
                    runId = runId,
                    ticker = ticker,
                    strategyProfile = profile.name,
                    sampleDays = summary.sampleDays,
                    totalTrades = summary.totalTrades,
                    wins = summary.wins,
                    losses = summary.losses,
                    winRatePct = summary.winRatePct ?: 0.0,
                    profitFactor = summary.profitFactor ?: 0.0,
                    avgReturnNetPct = summary.avgReturnNetPct ?: 0.0,
                    cumulativeReturnPct = summary.cumulativeReturnPct ?: 0.0,
                    maxDrawdownPct = summary.maxDrawdownPct ?: 0.0,
                    expectancyPct = summary.expectancyPct ?: 0.0,
                    createdAt = now
                )

                val tradeEntities = sim.trades.map { t ->
                    BacktestTradeEntity(
                        runId = runId,
                        ticker = ticker,
                        strategyProfile = profile.name,
                        entryDate = t.entryDate,
                        exitDate = t.exitDate,
                        entryPrice = t.entryPrice,
                        stopLossPrice = t.stopLossPrice,
                        takeProfitPrice = t.takeProfitPrice,
                        exitPrice = t.exitPrice,
                        exitReason = t.exitReason,
                        holdingDays = t.holdingDays,
                        netReturnPct = t.netReturnPct,
                        isWin = t.isWin,
                        createdAt = now
                    )
                }

                Triple(profile, runEntity, tradeEntities)
            }
        }

        database.withTransaction {
            pendingWrites.forEach { (profile, runEntity, tradeEntities) ->
                backtestDao.deleteTradesForTickerAndStrategy(ticker, profile.name)
                backtestDao.deleteRunsForTickerAndStrategy(ticker, profile.name)
                backtestDao.insertRun(runEntity)
                if (tradeEntities.isNotEmpty()) {
                    backtestDao.insertTrades(tradeEntities)
                }
            }
        }
        Result.success(pendingWrites.map { it.second })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(
            IllegalStateException(e.message ?: "Gagal menjalankan perbandingan 3 profil untuk $ticker.", e)
        )
    }
}

internal suspend fun StockRepository.deleteBacktestRunImpl(runId: String) {
    database.withTransaction {
        backtestDao.deleteTradesByRunId(runId)
        backtestDao.deleteRunById(runId)
    }
}

internal suspend fun StockRepository.clearStrategyBacktestsImpl(profile: TradingProfile) {
    database.withTransaction {
        backtestDao.clearTradesForStrategy(profile.name)
        backtestDao.clearRunsForStrategy(profile.name)
    }
}

internal suspend fun StockRepository.createPriceAlertImpl(
    rawTicker: String,
    stockName: String,
    condition: String,
    targetPrice: Double,
    notes: String
): Long {
    val cleanTicker = rawTicker.uppercase().trim().removeSuffix(".JK")
    val normalizedCond = if (condition.equals("BELOW", ignoreCase = true)) "BELOW" else "ABOVE"
    val entity = PriceAlertEntity(
        ticker = cleanTicker,
        stockName = stockName.ifBlank { cleanTicker },
        condition = normalizedCond,
        targetPrice = targetPrice,
        isActive = true,
        notes = notes.trim()
    )
    return priceAlertDao.insert(entity)
}

internal suspend fun StockRepository.togglePriceAlertImpl(id: Long, active: Boolean) {
    if (active) {
        val existing = priceAlertDao.getById(id)
        priceAlertDao.reactivate(id)
        if (existing != null) {
            val cleanTicker = existing.ticker.uppercase().trim().removeSuffix(".JK")
            runSuspendCatching {
                database.alertStatusLogDao().deleteByKey("PRICE_TARGET_${cleanTicker}_$id")
            }
        }
    } else {
        priceAlertDao.setActive(id, false)
    }
}

internal suspend fun StockRepository.deletePriceAlertImpl(id: Long) {
    val existing = priceAlertDao.getById(id)
    priceAlertDao.deleteById(id)
    if (existing != null) {
        val cleanTicker = existing.ticker.uppercase().trim().removeSuffix(".JK")
        runSuspendCatching {
            database.alertStatusLogDao().deleteByKey("PRICE_TARGET_${cleanTicker}_$id")
        }
        recordAndTryCloudDelete(CloudSyncRepository.COL_PRICE_ALERTS, "al_${existing.ticker}_${existing.createdAt}")
    }
}
