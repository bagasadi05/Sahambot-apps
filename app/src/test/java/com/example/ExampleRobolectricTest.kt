package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AlertStatusLogEntity
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.SahamBotDatabase
import com.example.data.local.SignalHistoryEntity
import com.example.data.local.WatchlistEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ExampleRobolectricTest {

    private lateinit var db: SahamBotDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SahamBotDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("SahamBot", appName)
    }

    @Test
    fun `room v6 watchlist portfolio signal_history and alert_status_log persistence works`() = runTest {
        db.watchlistDao().upsert(
            WatchlistEntity(
                ticker = "KLBF",
                name = "Kalbe Farma Tbk.",
                isSyariah = true,
                lastPrice = 795.0,
                changePercent = 2.58,
                verdict = "TUNGGU",
                powerScore = 39,
                asOf = "2026-11-26"
            )
        )
        val watchlist = db.watchlistDao().observeAll().first()
        assertEquals(1, watchlist.size)
        assertEquals("KLBF", watchlist.first().ticker)

        val insertedId = db.portfolioDao().insert(
            PortfolioPositionEntity(
                ticker = "BRIS",
                name = "Bank Syariah Indonesia Tbk.",
                isSyariah = true,
                status = "OPEN",
                orderValidity = "DAY",
                lots = 4,
                entryPrice = 1135.0,
                stopLoss = 1110.0,
                takeProfit1 = 1255.0,
                orderDateWib = "2026-11-25"
            )
        )
        db.portfolioDao().markAsMatched(insertedId, 1165.0)
        val positions = db.portfolioDao().observeAll().first()
        assertEquals(1, positions.size)
        assertEquals("MATCHED", positions.first().status)
        assertTrue((positions.first().lastPrice ?: 0.0) == 1165.0)

        // Verify Room v6 signal_history & alert_status_log tables
        db.signalHistoryDao().insertIfAbsent(
            SignalHistoryEntity(
                signalKey = "BBCA_2026-11-01",
                ticker = "BBCA",
                signalDateWib = "2026-11-01",
                verdict = "LAYAK",
                powerScore = 78,
                relativeQuintile = "Q5",
                zScore12 = 1.45,
                entryPrice = 9800.0
            )
        )
        db.signalHistoryDao().markEvaluated("BBCA_2026-11-01", 6.5, 1.8)
        val signals = db.signalHistoryDao().getAllOnce()
        assertEquals(1, signals.size)
        assertTrue(signals.first().evaluatedAfter20d)
        assertEquals(6.5, signals.first().return20dPct ?: 0.0, 0.001)

        db.alertStatusLogDao().upsert(
            AlertStatusLogEntity(
                statusKey = "REGIME_SHIFT_IHSG",
                alertType = "REGIME_SHIFT",
                ticker = "IHSG",
                lastKnownState = "RISK_ON",
                lastMessage = "Rezim IHSG menjadi RISK-ON"
            )
        )
        val savedLog = db.alertStatusLogDao().getByKey("REGIME_SHIFT_IHSG")
        assertEquals("RISK_ON", savedLog?.lastKnownState)
    }
}
