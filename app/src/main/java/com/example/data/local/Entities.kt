package com.example.data.local

import androidx.compose.runtime.Immutable

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "watchlist")
@Immutable
data class WatchlistEntity(
    @PrimaryKey val ticker: String,
    val name: String,
    val isSyariah: Boolean,
    val lastPrice: Double?,
    val changePercent: Double?,
    val verdict: String?,
    val powerScore: Int?,
    val asOf: String?,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "portfolio_positions",
    indices = [
        Index(value = ["ticker"], name = "index_portfolio_positions_ticker"),
        Index(value = ["status"], name = "index_portfolio_positions_status")
    ]
)
@Immutable
data class PortfolioPositionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ticker: String,
    val name: String,
    val isSyariah: Boolean,
    /** "MATCHED" or "OPEN" */
    val status: String,
    /** "DAY" or "GTC" (relevant when status == "OPEN") */
    val orderValidity: String,
    val lots: Int,
    val entryPrice: Double,
    val stopLoss: Double,
    val takeProfit1: Double,
    /** YYYY-MM-DD in Asia/Jakarta (WIB) */
    val orderDateWib: String,
    val lastPrice: Double? = null,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "cached_screener")
@Immutable
data class CachedScreenerEntity(
    @PrimaryKey val cacheKey: String,
    val jsonPayload: String,
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "cached_stock_detail")
@Immutable
data class CachedStockDetailEntity(
    @PrimaryKey val cacheKey: String,
    val jsonPayload: String,
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "cached_regime")
@Immutable
data class CachedRegimeEntity(
    @PrimaryKey val id: Int = 0,
    val jsonPayload: String,
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "backtest_runs",
    indices = [
        Index(value = ["strategyProfile"], name = "index_backtest_runs_strategyProfile"),
        Index(value = ["ticker", "strategyProfile"], name = "index_backtest_runs_ticker_strategyProfile")
    ]
)
@Immutable
data class BacktestRunEntity(
    @PrimaryKey val runId: String,
    val ticker: String,
    val strategyProfile: String,
    val sampleDays: Int,
    val totalTrades: Int,
    val wins: Int,
    val losses: Int,
    val winRatePct: Double,
    val profitFactor: Double,
    val avgReturnNetPct: Double,
    val cumulativeReturnPct: Double,
    val maxDrawdownPct: Double,
    val expectancyPct: Double,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "backtest_trades",
    indices = [
        Index(value = ["runId"], name = "index_backtest_trades_runId"),
        Index(value = ["strategyProfile"], name = "index_backtest_trades_strategyProfile"),
        Index(value = ["ticker", "strategyProfile"], name = "index_backtest_trades_ticker_strategyProfile")
    ]
)
@Immutable
data class BacktestTradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runId: String,
    val ticker: String,
    val strategyProfile: String,
    val entryDate: String,
    val exitDate: String,
    val entryPrice: Double,
    val stopLossPrice: Double,
    val takeProfitPrice: Double,
    val exitPrice: Double,
    val exitReason: String,
    val holdingDays: Int,
    val netReturnPct: Double,
    val isWin: Boolean,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * 9 Jenis Alert berbasis perubahan status:
 * PRICE_TARGET, SL_TP_BREACH, VERDICT_CHANGE, VCP_BREAKOUT, RSI_DIVERGENCE,
 * MA_CROSS, REGIME_SHIFT, CORPORATE_ACTION_NEWS, DIVIDEND_EX_DATE
 */
@Entity(
    tableName = "price_alerts",
    indices = [
        Index(value = ["ticker"], name = "index_price_alerts_ticker"),
        Index(value = ["isActive"], name = "index_price_alerts_isActive")
    ]
)
@Immutable
data class PriceAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ticker: String,
    val stockName: String,
    /** "ABOVE" (harga >= targetPrice) or "BELOW" (harga <= targetPrice) or rule condition */
    val condition: String,
    val targetPrice: Double,
    val isActive: Boolean = true,
    val triggeredAt: Long? = null,
    val triggeredPrice: Double? = null,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val alertType: String = "PRICE_TARGET",
    val lastKnownState: String = ""
)

@Entity(
    tableName = "realized_trades",
    indices = [
        Index(value = ["ticker"], name = "index_realized_trades_ticker"),
        Index(value = ["closedAt"], name = "index_realized_trades_closedAt")
    ]
)
@Immutable
data class RealizedTradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ticker: String,
    val name: String,
    val isSyariah: Boolean,
    val lots: Int,
    val entryPrice: Double,
    val exitPrice: Double,
    val buyCostIdr: Double,
    val sellProceedsNetIdr: Double,
    val realizedPnlIdr: Double,
    val realizedPnlPct: Double,
    val buyDateWib: String,
    val sellDateWib: String,
    val notes: String = "",
    val closedAt: Long = System.currentTimeMillis(),
    // Extended Execution Journal fields (Room v6)
    val signalPrice: Double? = null,
    val slippagePct: Double? = null,
    val maePct: Double? = null,
    val mfePct: Double? = null,
    val rMultiple: Double? = null,
    val alphaVsIhsgPct: Double? = null,
    val initialStopLoss: Double? = null,
    val thesisSummary: String = "",
    // Probabilistic Setup Calibration & Counterfactual Overlay Snapshot (Room v8)
    val setupType: String? = null,
    val verdictAtEntry: String? = null,
    val powerScoreAtEntry: Int? = null,
    val regimeAtEntry: String? = null,
    val activeOverlayWarningsJson: String? = null
)

@Entity(
    tableName = "dividends",
    indices = [
        Index(value = ["ticker"], name = "index_dividends_ticker"),
        Index(value = ["payDateWib"], name = "index_dividends_payDateWib")
    ]
)
@Immutable
data class DividendEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ticker: String,
    val name: String,
    val lots: Int,
    val dividendPerShare: Double,
    val grossAmountIdr: Double,
    val taxPct: Double = 0.0,
    val netAmountIdr: Double,
    /** YYYY-MM-DD in Asia/Jakarta (WIB) */
    val payDateWib: String,
    val notes: String = "",
    val recordedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "syariah_overrides")
@Immutable
data class SyariahOverrideEntity(
    @PrimaryKey val ticker: String,
    val isSyariah: Boolean,
    val desPeriod: String = "DES OJK Kustom",
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Scorecard Sinyal Live (/jejak) — menyimpan snapshot sinyal harian untuk dievaluasi otomatis
 * setelah 20 hari bursa XIDX (Win Rate Live, return 20H, Live IC & Newey-West t_hac).
 */
@Entity(
    tableName = "signal_history",
    indices = [
        Index(value = ["evaluatedAfter20d", "signalDateWib"], name = "index_signal_history_evaluatedAfter20d_signalDateWib"),
        Index(value = ["ticker"], name = "index_signal_history_ticker")
    ]
)
@Immutable
data class SignalHistoryEntity(
    /** Composite key: "${ticker}_${signalDateWib}" (maks 1 entri/emiten/hari) */
    @PrimaryKey val signalKey: String,
    val ticker: String,
    val signalDateWib: String,
    val verdict: String,
    val powerScore: Int,
    val relativeQuintile: String,
    val zScore12: Double,
    val entryPrice: Double,
    val evaluatedAfter20d: Boolean = false,
    val return20dPct: Double? = null,
    val ihsgReturn20dPct: Double? = null,
    /** "PENDING" or "EVALUATED" */
    val status: String = "PENDING",
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Riwayat perubahan status alert (9 jenis kondisi) agar notifikasi hanya terpicu saat status berubah.
 */
@Entity(
    tableName = "alert_status_log",
    indices = [
        Index(value = ["ticker"], name = "index_alert_status_log_ticker"),
        Index(value = ["updatedAt"], name = "index_alert_status_log_updatedAt")
    ]
)
@Immutable
data class AlertStatusLogEntity(
    @PrimaryKey val statusKey: String,
    val alertType: String,
    val ticker: String,
    val lastKnownState: String,
    val lastMessage: String,
    val updatedAt: Long = System.currentTimeMillis()
)
