package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WatchlistEntity::class,
        PortfolioPositionEntity::class,
        CachedScreenerEntity::class,
        CachedStockDetailEntity::class,
        CachedRegimeEntity::class,
        BacktestRunEntity::class,
        BacktestTradeEntity::class,
        PriceAlertEntity::class,
        RealizedTradeEntity::class,
        DividendEntity::class,
        SyariahOverrideEntity::class,
        SignalHistoryEntity::class,
        AlertStatusLogEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class SahamBotDatabase : RoomDatabase() {
    abstract fun watchlistDao(): WatchlistDao
    abstract fun portfolioDao(): PortfolioDao
    abstract fun cacheDao(): CacheDao
    abstract fun backtestDao(): BacktestDao
    abstract fun priceAlertDao(): PriceAlertDao
    abstract fun realizedTradeDao(): RealizedTradeDao
    abstract fun dividendDao(): DividendDao
    abstract fun syariahOverrideDao(): SyariahOverrideDao
    abstract fun signalHistoryDao(): SignalHistoryDao
    abstract fun alertStatusLogDao(): AlertStatusLogDao

    companion object {
        @Volatile
        private var INSTANCE: SahamBotDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `backtest_runs` (
                        `runId` TEXT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `strategyProfile` TEXT NOT NULL,
                        `sampleDays` INTEGER NOT NULL,
                        `totalTrades` INTEGER NOT NULL,
                        `wins` INTEGER NOT NULL,
                        `losses` INTEGER NOT NULL,
                        `winRatePct` REAL NOT NULL,
                        `profitFactor` REAL NOT NULL,
                        `avgReturnNetPct` REAL NOT NULL,
                        `cumulativeReturnPct` REAL NOT NULL,
                        `maxDrawdownPct` REAL NOT NULL,
                        `expectancyPct` REAL NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`runId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `backtest_trades` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `runId` TEXT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `strategyProfile` TEXT NOT NULL,
                        `entryDate` TEXT NOT NULL,
                        `exitDate` TEXT NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `stopLossPrice` REAL NOT NULL,
                        `takeProfitPrice` REAL NOT NULL,
                        `exitPrice` REAL NOT NULL,
                        `exitReason` TEXT NOT NULL,
                        `holdingDays` INTEGER NOT NULL,
                        `netReturnPct` REAL NOT NULL,
                        `isWin` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `price_alerts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `stockName` TEXT NOT NULL,
                        `condition` TEXT NOT NULL,
                        `targetPrice` REAL NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `triggeredAt` INTEGER,
                        `triggeredPrice` REAL,
                        `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `realized_trades` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `isSyariah` INTEGER NOT NULL,
                        `lots` INTEGER NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `exitPrice` REAL NOT NULL,
                        `buyCostIdr` REAL NOT NULL,
                        `sellProceedsNetIdr` REAL NOT NULL,
                        `realizedPnlIdr` REAL NOT NULL,
                        `realizedPnlPct` REAL NOT NULL,
                        `buyDateWib` TEXT NOT NULL,
                        `sellDateWib` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `closedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dividends` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `lots` INTEGER NOT NULL,
                        `dividendPerShare` REAL NOT NULL,
                        `grossAmountIdr` REAL NOT NULL,
                        `taxPct` REAL NOT NULL,
                        `netAmountIdr` REAL NOT NULL,
                        `payDateWib` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `recordedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `syariah_overrides` (
                        `ticker` TEXT NOT NULL,
                        `isSyariah` INTEGER NOT NULL,
                        `desPeriod` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`ticker`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Extend price_alerts for 9 alert types & status-change tracking
                db.execSQL("ALTER TABLE `price_alerts` ADD COLUMN `alertType` TEXT NOT NULL DEFAULT 'PRICE_TARGET'")
                db.execSQL("ALTER TABLE `price_alerts` ADD COLUMN `lastKnownState` TEXT NOT NULL DEFAULT ''")

                // 2. Extend realized_trades for full Execution Journal (Slippage, MAE/MFE, R-Multiple, Alpha, Thesis)
                db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `signalPrice` REAL")
                db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `slippagePct` REAL")
                db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `maePct` REAL")
                db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `mfePct` REAL")
                db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `rMultiple` REAL")
                db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `alphaVsIhsgPct` REAL")
                db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `initialStopLoss` REAL")
                db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `thesisSummary` TEXT NOT NULL DEFAULT ''")

                // 3. Create signal_history table for Live Scorecard (/jejak)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `signal_history` (
                        `signalKey` TEXT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `signalDateWib` TEXT NOT NULL,
                        `verdict` TEXT NOT NULL,
                        `powerScore` INTEGER NOT NULL,
                        `relativeQuintile` TEXT NOT NULL,
                        `zScore12` REAL NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `evaluatedAfter20d` INTEGER NOT NULL,
                        `return20dPct` REAL,
                        `ihsgReturn20dPct` REAL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`signalKey`)
                    )
                    """.trimIndent()
                )

                // 4. Create alert_status_log table for 9-type status-change alerts
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `alert_status_log` (
                        `statusKey` TEXT NOT NULL,
                        `alertType` TEXT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `lastKnownState` TEXT NOT NULL,
                        `lastMessage` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`statusKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_portfolio_positions_ticker` ON `portfolio_positions` (`ticker`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_portfolio_positions_status` ON `portfolio_positions` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_runs_strategyProfile` ON `backtest_runs` (`strategyProfile`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_runs_ticker_strategyProfile` ON `backtest_runs` (`ticker`, `strategyProfile`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_trades_runId` ON `backtest_trades` (`runId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_trades_strategyProfile` ON `backtest_trades` (`strategyProfile`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_trades_ticker_strategyProfile` ON `backtest_trades` (`ticker`, `strategyProfile`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_price_alerts_ticker` ON `price_alerts` (`ticker`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_price_alerts_isActive` ON `price_alerts` (`isActive`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_realized_trades_ticker` ON `realized_trades` (`ticker`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_realized_trades_closedAt` ON `realized_trades` (`closedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dividends_ticker` ON `dividends` (`ticker`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dividends_payDateWib` ON `dividends` (`payDateWib`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_signal_history_evaluatedAfter20d_signalDateWib` ON `signal_history` (`evaluatedAfter20d`, `signalDateWib`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_signal_history_ticker` ON `signal_history` (`ticker`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_alert_status_log_ticker` ON `alert_status_log` (`ticker`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_alert_status_log_updatedAt` ON `alert_status_log` (`updatedAt`)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val existingColumns = mutableSetOf<String>()
                db.query("PRAGMA table_info(`realized_trades`)").use { cursor ->
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIndex >= 0) {
                            existingColumns += cursor.getString(nameIndex)
                        }
                    }
                }
                val columnsToAdd = listOf(
                    "setupType" to "TEXT",
                    "verdictAtEntry" to "TEXT",
                    "powerScoreAtEntry" to "INTEGER",
                    "regimeAtEntry" to "TEXT",
                    "activeOverlayWarningsJson" to "TEXT"
                )
                for ((colName, colType) in columnsToAdd) {
                    if (colName !in existingColumns) {
                        db.execSQL("ALTER TABLE `realized_trades` ADD COLUMN `$colName` $colType")
                    }
                }
            }
        }

        fun getInstance(context: Context): SahamBotDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SahamBotDatabase::class.java,
                    "sahambot_analytics.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
