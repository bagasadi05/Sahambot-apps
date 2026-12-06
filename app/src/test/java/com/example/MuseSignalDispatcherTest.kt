package com.example

import com.example.data.remote.ScreenerItemDto
import com.example.domain.MuseSignalDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MuseSignalDispatcherTest {

    private fun item(
        ticker: String,
        score: Int,
        verdict: String,
        price: Double = 1000.0,
        entry: Double = 980.0,
        sl: Double = 950.0,
        tp1: Double = 1040.0,
        asOf: String = "2026-12-05"
    ) = ScreenerItemDto(
        ticker = ticker,
        price = price,
        asOf = asOf,
        verdict = verdict,
        powerScore = score,
        entryPrice = entry,
        stopLoss = sl,
        takeProfit1 = tp1
    )

    @Test
    fun selectCandidates_returnsTop8AnyVerdictPlusAllBuyOutsideTop8() {
        val scan = listOf(
            item("T01", 92, "WAIT"),
            item("T02", 89, "ACCUMULATE"),
            item("T03", 85, "BUY"),
            item("T04", 82, "AVOID"),
            item("T05", 79, "TUNGGU"),
            item("T06", 76, "WAIT"),
            item("T07", 73, "HOLD"),
            item("T08", 70, "AVOID"),
            item("T09", 68, "WAIT"),
            item("T10", 65, "ACCUMULATE"),
            item("T11", 62, "BUY"),       // outside top 8, BUY -> MUST include
            item("T12", 55, "LAYAK"),     // outside top 8, LAYAK (BUY) -> MUST include
            item("T13", 50, "HINDARI"),
            item("T14", 44, "BELI")       // outside top 8, BELI (BUY) -> MUST include
        )

        val selected = MuseSignalDispatcher.selectCandidates(scan, topN = 8)
        val tickers = selected.map { it.ticker }

        assertEquals(
            listOf("T01", "T02", "T03", "T04", "T05", "T06", "T07", "T08", "T11", "T12", "T14"),
            tickers
        )
        assertFalse("T09" in tickers)
        assertFalse("T10" in tickers)
        assertFalse("T13" in tickers)
    }

    @Test
    fun filterNewOrChanged_skipsIdenticalScanAndDispatchesOnlyNewVerdictChangeOrNewDate() {
        val day1 = listOf(
            item("BBCA", 84, "WAIT", asOf = "2026-12-05"),
            item("ADRO", 80, "BUY", asOf = "2026-12-05"),
            item("BBRI", 75, "TUNGGU", asOf = "2026-12-05")
        )
        val t0 = 1_796_440_000_000L

        // First scan: all 3 are new
        val firstDispatch = MuseSignalDispatcher.filterNewOrChanged(day1, emptyMap())
        assertEquals(listOf("BBCA", "ADRO", "BBRI"), firstDispatch.map { it.ticker })

        val reqs = firstDispatch.map {
            MuseSignalDispatcher.buildRecordRequest(it, regime = "RISK_ON", nowMillis = t0)
        }
        val ledger1 = MuseSignalDispatcher.updateLedger(emptyMap(), reqs, nowMillis = t0)

        // Identical rescan same day -> 0 dispatched
        val dupDispatch = MuseSignalDispatcher.filterNewOrChanged(day1, ledger1)
        assertTrue(dupDispatch.isEmpty())

        // BBCA verdict changes WAIT -> BUY on same day -> only BBCA dispatched
        val changedVerdict = listOf(
            item("BBCA", 86, "BUY", asOf = "2026-12-05T14:30:00+07:00"),
            item("ADRO", 80, "BUY", asOf = "2026-12-05T14:30:00+07:00"),
            item("BBRI", 75, "TUNGGU", asOf = "2026-12-05T14:30:00+07:00")
        )
        val verdictDispatch = MuseSignalDispatcher.filterNewOrChanged(changedVerdict, ledger1)
        assertEquals(listOf("BBCA"), verdictDispatch.map { it.ticker })

        // Next trading day (2026-12-08) -> all 3 dispatched fresh
        val day2 = listOf(
            item("BBCA", 86, "BUY", asOf = "2026-12-08"),
            item("ADRO", 80, "BUY", asOf = "2026-12-08"),
            item("BBRI", 75, "TUNGGU", asOf = "2026-12-08")
        )
        val day2Dispatch = MuseSignalDispatcher.filterNewOrChanged(day2, ledger1)
        assertEquals(listOf("BBCA", "ADRO", "BBRI"), day2Dispatch.map { it.ticker })
    }

    @Test
    fun buildRecordRequest_populatesWibSignalTimePriceTimeAndCurrentPrice() {
        val sample = item(
            ticker = "BBCA.JK",
            score = 88,
            verdict = "BUY",
            price = 9550.0,
            entry = 9300.0,
            sl = 9020.0,
            tp1 = 9850.0,
            asOf = "2026-12-05"
        )
        val req = MuseSignalDispatcher.buildRecordRequest(
            item = sample,
            regime = "RISK_ON",
            nowMillis = 1_796_440_200_000L
        )
        assertEquals("BBCA", req.ticker)
        assertEquals("BUY", req.verdict)
        assertEquals(88, req.powerScore)
        assertEquals(9550.0, req.currentPrice!!, 0.01)
        assertEquals(9300.0, req.entryPrice!!, 0.01)
        assertEquals(9020.0, req.stopLoss!!, 0.01)
        assertEquals(9850.0, req.takeProfit1!!, 0.01)
        assertEquals("RISK_ON", req.regime)
        assertEquals("2026-12-05", req.priceTime)
        assertTrue(req.signalTime!!.endsWith("+07:00"))
    }

    @Test
    fun ledgerJsonRoundTrip_andPrunesEntriesOlderThan14Days() {
        val now = 1_796_440_200_000L
        val old = mapOf(
            "OLD1" to MuseSignalDispatcher.SentEntry("BUY", "2026-11-01", now - 20L * 86_400_000L),
            "KEEP" to MuseSignalDispatcher.SentEntry("WAIT", "2026-12-04", now - 86_400_000L)
        )
        val updated = MuseSignalDispatcher.updateLedger(
            previous = old,
            sentItems = listOf(
                MuseSignalDispatcher.buildRecordRequest(
                    item("BBCA", 81, "BUY", asOf = "2026-12-05"),
                    regime = "RISK_ON",
                    nowMillis = now
                )
            ),
            nowMillis = now
        )
        val json = MuseSignalDispatcher.serializeLedgerJson(updated)
        val parsed = MuseSignalDispatcher.parseLedgerJson(json)
        assertFalse("OLD1" in parsed)
        assertTrue("KEEP" in parsed)
        assertEquals("BUY", parsed["BBCA"]?.verdict)
        assertEquals("2026-12-05", parsed["BBCA"]?.priceDate)
    }

    @Test
    fun filterNewOrChanged_scopesByServerUrlSoSwitchingBackendsReDispatchesSameBar() {
        val scan = listOf(
            item("BUKA", 59, "WAIT", asOf = "2026-12-04"),
            item("BBTN", 59, "WAIT", asOf = "2026-12-04")
        )
        val t0 = 1_796_440_000_000L
        val oldServer = "https://old-tunnel.trycloudflare.com/"
        val flyServer = "https://sahambot-apps.fly.dev"

        val sentToOld = MuseSignalDispatcher.filterNewOrChanged(scan, emptyMap(), serverScope = oldServer)
        assertEquals(listOf("BUKA", "BBTN"), sentToOld.map { it.ticker })
        val reqs = sentToOld.map { MuseSignalDispatcher.buildRecordRequest(it, regime = "BEARISH", nowMillis = t0) }
        val ledgerAfterOld = MuseSignalDispatcher.updateLedger(emptyMap(), reqs, nowMillis = t0, serverScope = oldServer)

        // Same server (with/without trailing slash) -> deduplicated
        assertTrue(
            MuseSignalDispatcher.filterNewOrChanged(
                scan,
                ledgerAfterOld,
                serverScope = "https://old-tunnel.trycloudflare.com"
            ).isEmpty()
        )

        // Switching to Fly.io server -> must dispatch all candidates fresh for same bar date
        val sentToFly = MuseSignalDispatcher.filterNewOrChanged(scan, ledgerAfterOld, serverScope = flyServer)
        assertEquals(listOf("BUKA", "BBTN"), sentToFly.map { it.ticker })
    }
}
