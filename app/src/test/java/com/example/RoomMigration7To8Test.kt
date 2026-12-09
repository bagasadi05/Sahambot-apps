package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.SahamBotDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RoomMigration7To8Test {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var dbFile: File
    private var migratedDb: SahamBotDatabase? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "test_migration_7_to_8_${System.nanoTime()}.db"
        dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()
    }

    @After
    fun tearDown() {
        migratedDb?.close()
        migratedDb = null
        context.deleteDatabase(dbName)
        File("${dbFile.absolutePath}-wal").delete()
        File("${dbFile.absolutePath}-shm").delete()
    }

    @Test
    fun migration7To8_preservesAllUserTablesAndIsIdempotent() = runTest {
        createSeededV7Database(dbFile)

        val db = Room.databaseBuilder(context, SahamBotDatabase::class.java, dbName)
            .addMigrations(
                SahamBotDatabase.MIGRATION_1_2,
                SahamBotDatabase.MIGRATION_2_3,
                SahamBotDatabase.MIGRATION_3_4,
                SahamBotDatabase.MIGRATION_4_5,
                SahamBotDatabase.MIGRATION_5_6,
                SahamBotDatabase.MIGRATION_6_7,
                SahamBotDatabase.MIGRATION_7_8
            )
            .allowMainThreadQueries()
            .build()
        migratedDb = db

        // 1. Verify all pre-existing v7 rows survived migration with zero data loss
        val watchlist = db.watchlistDao().observeAll().first()
        assertEquals(1, watchlist.size)
        assertEquals("BBCA", watchlist.first().ticker)

        val positions = db.portfolioDao().observeAll().first()
        assertEquals(1, positions.size)
        assertEquals("BRIS", positions.first().ticker)
        assertEquals(10, positions.first().lots)

        val dividends = db.dividendDao().observeAll().first()
        assertEquals(1, dividends.size)
        assertEquals("TLKM", dividends.first().ticker)
        assertEquals(180_000.0, dividends.first().netAmountIdr, 0.01)

        val realizedBefore = db.realizedTradeDao().observeAll().first()
        assertEquals(1, realizedBefore.size)
        val migratedTrade = realizedBefore.first()
        assertEquals("ANTM", migratedTrade.ticker)
        assertEquals(250_000.0, migratedTrade.realizedPnlIdr, 0.01)
        assertEquals(1.6, migratedTrade.rMultiple!!, 0.001)
        assertNull(migratedTrade.setupType)
        assertNull(migratedTrade.verdictAtEntry)
        assertNull(migratedTrade.powerScoreAtEntry)
        assertNull(migratedTrade.regimeAtEntry)
        assertNull(migratedTrade.activeOverlayWarningsJson)

        // 2. Verify idempotent re-run of MIGRATION_7_8 does not throw duplicate column error
        SahamBotDatabase.MIGRATION_7_8.migrate(db.openHelper.writableDatabase)

        // 3. Verify inserting & reading a new v8 RealizedTradeEntity with all 5 additive columns
        db.realizedTradeDao().insert(
            RealizedTradeEntity(
                ticker = "ASII",
                name = "Astra International Tbk.",
                isSyariah = true,
                lots = 5,
                entryPrice = 5000.0,
                exitPrice = 5400.0,
                buyCostIdr = 2_503_750.0,
                sellProceedsNetIdr = 2_693_250.0,
                realizedPnlIdr = 189_500.0,
                realizedPnlPct = 7.57,
                buyDateWib = "2026-12-01",
                sellDateWib = "2026-12-08",
                rMultiple = 1.85,
                setupType = "LAYAK",
                verdictAtEntry = "LAYAK BELI",
                powerScoreAtEntry = 81,
                regimeAtEntry = "RISK_ON",
                activeOverlayWarningsJson = """[{"level":5,"category":"PORTFOLIO"}]"""
            )
        )

        val realizedAfter = db.realizedTradeDao().observeAll().first()
        assertEquals(2, realizedAfter.size)
        val insertedV8 = realizedAfter.first { it.ticker == "ASII" }
        assertEquals("LAYAK", insertedV8.setupType)
        assertEquals("LAYAK BELI", insertedV8.verdictAtEntry)
        assertEquals(81, insertedV8.powerScoreAtEntry)
        assertEquals("RISK_ON", insertedV8.regimeAtEntry)
        assertTrue(insertedV8.activeOverlayWarningsJson!!.contains("PORTFOLIO"))
    }

    private fun createSeededV7Database(file: File) {
        val rawDb = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `watchlist` (
                    `ticker` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `isSyariah` INTEGER NOT NULL,
                    `lastPrice` REAL,
                    `changePercent` REAL,
                    `verdict` TEXT,
                    `powerScore` INTEGER,
                    `asOf` TEXT,
                    `addedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`ticker`)
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `portfolio_positions` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `ticker` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `isSyariah` INTEGER NOT NULL,
                    `status` TEXT NOT NULL,
                    `orderValidity` TEXT NOT NULL,
                    `lots` INTEGER NOT NULL,
                    `entryPrice` REAL NOT NULL,
                    `stopLoss` REAL NOT NULL,
                    `takeProfit1` REAL NOT NULL,
                    `orderDateWib` TEXT NOT NULL,
                    `lastPrice` REAL,
                    `notes` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_portfolio_positions_ticker` ON `portfolio_positions` (`ticker`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_portfolio_positions_status` ON `portfolio_positions` (`status`)")

            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `cached_screener` (
                    `cacheKey` TEXT NOT NULL,
                    `jsonPayload` TEXT NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`cacheKey`)
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `cached_stock_detail` (
                    `cacheKey` TEXT NOT NULL,
                    `jsonPayload` TEXT NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`cacheKey`)
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `cached_regime` (
                    `id` INTEGER NOT NULL,
                    `jsonPayload` TEXT NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            rawDb.execSQL(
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
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_runs_strategyProfile` ON `backtest_runs` (`strategyProfile`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_runs_ticker_strategyProfile` ON `backtest_runs` (`ticker`, `strategyProfile`)")

            rawDb.execSQL(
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
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_trades_runId` ON `backtest_trades` (`runId`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_trades_strategyProfile` ON `backtest_trades` (`strategyProfile`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_backtest_trades_ticker_strategyProfile` ON `backtest_trades` (`ticker`, `strategyProfile`)")

            rawDb.execSQL(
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
                    `createdAt` INTEGER NOT NULL,
                    `alertType` TEXT NOT NULL,
                    `lastKnownState` TEXT NOT NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_price_alerts_ticker` ON `price_alerts` (`ticker`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_price_alerts_isActive` ON `price_alerts` (`isActive`)")

            rawDb.execSQL(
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
                    `closedAt` INTEGER NOT NULL,
                    `signalPrice` REAL,
                    `slippagePct` REAL,
                    `maePct` REAL,
                    `mfePct` REAL,
                    `rMultiple` REAL,
                    `alphaVsIhsgPct` REAL,
                    `initialStopLoss` REAL,
                    `thesisSummary` TEXT NOT NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_realized_trades_ticker` ON `realized_trades` (`ticker`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_realized_trades_closedAt` ON `realized_trades` (`closedAt`)")

            rawDb.execSQL(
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
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dividends_ticker` ON `dividends` (`ticker`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dividends_payDateWib` ON `dividends` (`payDateWib`)")

            rawDb.execSQL(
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
            rawDb.execSQL(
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
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_signal_history_evaluatedAfter20d_signalDateWib` ON `signal_history` (`evaluatedAfter20d`, `signalDateWib`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_signal_history_ticker` ON `signal_history` (`ticker`)")

            rawDb.execSQL(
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
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_alert_status_log_ticker` ON `alert_status_log` (`ticker`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_alert_status_log_updatedAt` ON `alert_status_log` (`updatedAt`)")

            // Seed rows into all 4 critical user tables
            rawDb.execSQL(
                """
                INSERT INTO `watchlist` (`ticker`, `name`, `isSyariah`, `lastPrice`, `changePercent`, `verdict`, `powerScore`, `asOf`, `addedAt`)
                VALUES ('BBCA', 'Bank Central Asia Tbk.', 0, 9950.0, 1.2, 'LAYAK', 79, '2026-12-08', 1700000000000)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `portfolio_positions` (`ticker`, `name`, `isSyariah`, `status`, `orderValidity`, `lots`, `entryPrice`, `stopLoss`, `takeProfit1`, `orderDateWib`, `lastPrice`, `notes`, `createdAt`)
                VALUES ('BRIS', 'Bank Syariah Indonesia Tbk.', 1, 'MATCHED', 'DAY', 10, 2500.0, 2380.0, 2800.0, '2026-12-02', 2610.0, '[PATUH] Breakout', 1700000000000)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `realized_trades` (`ticker`, `name`, `isSyariah`, `lots`, `entryPrice`, `exitPrice`, `buyCostIdr`, `sellProceedsNetIdr`, `realizedPnlIdr`, `realizedPnlPct`, `buyDateWib`, `sellDateWib`, `notes`, `closedAt`, `signalPrice`, `slippagePct`, `maePct`, `mfePct`, `rMultiple`, `alphaVsIhsgPct`, `initialStopLoss`, `thesisSummary`)
                VALUES ('ANTM', 'Aneka Tambang Tbk.', 1, 10, 1500.0, 1755.0, 1502250.0, 1752250.0, 250000.0, 16.64, '2026-11-10', '2026-11-24', 'TP1', 1700000005000, 1495.0, 0.33, -1.5, 18.0, 1.6, 12.4, 1400.0, 'Momentum emas')
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `dividends` (`ticker`, `name`, `lots`, `dividendPerShare`, `grossAmountIdr`, `taxPct`, `netAmountIdr`, `payDateWib`, `notes`, `recordedAt`)
                VALUES ('TLKM', 'Telkom Indonesia Tbk.', 10, 180.0, 180000.0, 0.0, 180000.0, '2026-06-15', 'Dividen tahunan', 1700000010000)
                """.trimIndent()
            )

            rawDb.version = 7
        } finally {
            rawDb.close()
        }
    }
}
