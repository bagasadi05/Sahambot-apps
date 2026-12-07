package com.example

import com.example.data.remote.CekDto
import com.example.data.remote.LevelsDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.data.repository.StockRepository
import com.example.domain.MuseSignalDispatcher
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private fun detail(
        ticker: String,
        verdict: String? = "BUY",
        powerScorePct: Int? = 84,
        price: Double? = 9550.0,
        entryPullbackMa20: Double? = 9300.0,
        sl1xAtr: Double? = 9020.0,
        tp1: Double? = 9850.0,
        asOf: String? = "2026-12-07"
    ) = StockDetailResponse(
        ticker = ticker,
        asOf = asOf,
        price = price,
        powerScore = powerScorePct?.let { PowerScoreDto(pct = it) },
        cek = verdict?.let { CekDto(verdict = it) },
        levels = LevelsDto(
            entryPullbackMa20 = entryPullbackMa20,
            sl1xAtr = sl1xAtr,
            tp1 = tp1
        )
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

    @Test
    fun evaluateDetailDispatch_handlesNewDuplicateVerdictChangeNewDateAndIntradayJitter() {
        val t0 = 1_796_613_300_000L
        val initial = detail(ticker = "BBCA.JK", verdict = "WAIT", asOf = "2026-12-07")

        // 1) New ticker -> Dispatch(NEW_TICKER)
        val newDecision = MuseSignalDispatcher.evaluateDetailDispatch(initial, emptyMap())
        assertEquals(
            MuseSignalDispatcher.DetailDedupDecision.Dispatch(
                reason = MuseSignalDispatcher.DispatchReason.NEW_TICKER,
                previousEntry = null
            ),
            newDecision
        )

        val req = MuseSignalDispatcher.buildRecordRequest(initial, regime = "RISK_ON", nowMillis = t0)
        val ledger = MuseSignalDispatcher.updateLedger(emptyMap(), listOf(req), nowMillis = t0)
        val sentEntry = ledger["BBCA"]!!

        // 2) Exact duplicate -> AlreadySent
        val dupDecision = MuseSignalDispatcher.evaluateDetailDispatch(initial, ledger)
        assertEquals(MuseSignalDispatcher.DetailDedupDecision.AlreadySent(sentEntry), dupDecision)

        // 3) Intraday same-day timestamp jitter -> AlreadySent (no duplicate POST)
        val sameDayJitter = detail(
            ticker = "bbca",
            verdict = " wait ",
            asOf = "2026-12-07T14:45:00+07:00"
        )
        val jitterDecision = MuseSignalDispatcher.evaluateDetailDispatch(sameDayJitter, ledger)
        assertEquals(MuseSignalDispatcher.DetailDedupDecision.AlreadySent(sentEntry), jitterDecision)

        // 4) Verdict changed on same day -> Dispatch(VERDICT_CHANGED, previousEntry)
        val verdictChanged = detail(
            ticker = "BBCA",
            verdict = "BUY",
            asOf = "2026-12-07T15:00:00+07:00"
        )
        val verdictDecision = MuseSignalDispatcher.evaluateDetailDispatch(verdictChanged, ledger)
        assertEquals(
            MuseSignalDispatcher.DetailDedupDecision.Dispatch(
                reason = MuseSignalDispatcher.DispatchReason.VERDICT_CHANGED,
                previousEntry = sentEntry
            ),
            verdictDecision
        )

        // 5) New trading bar date with same verdict -> Dispatch(NEW_PRICE_DATE, previousEntry)
        val nextDay = detail(
            ticker = "BBCA",
            verdict = "WAIT",
            asOf = "2026-12-08"
        )
        val dateDecision = MuseSignalDispatcher.evaluateDetailDispatch(nextDay, ledger)
        assertEquals(
            MuseSignalDispatcher.DetailDedupDecision.Dispatch(
                reason = MuseSignalDispatcher.DispatchReason.NEW_PRICE_DATE,
                previousEntry = sentEntry
            ),
            dateDecision
        )
    }

    @Test
    fun buildRecordRequest_fromStockDetailResponse_mapsLevelsAndFallbacksCleanly() {
        val t0 = 1_796_613_300_000L
        val fullDetail = detail(
            ticker = "tlkm.jk",
            verdict = " BUY ",
            powerScorePct = 87,
            price = 3120.0,
            entryPullbackMa20 = 3050.0,
            sl1xAtr = 2940.0,
            tp1 = 3280.0,
            asOf = "2026-12-07T10:15:00+07:00"
        )
        val req = MuseSignalDispatcher.buildRecordRequest(
            detail = fullDetail,
            regime = " RISK_ON ",
            nowMillis = t0
        )
        assertEquals("TLKM", req.ticker)
        assertEquals("BUY", req.verdict)
        assertEquals(87, req.powerScore)
        assertEquals(3120.0, req.currentPrice!!, 0.01)
        assertEquals(3050.0, req.entryPrice!!, 0.01)
        assertEquals(2940.0, req.stopLoss!!, 0.01)
        assertEquals(3280.0, req.takeProfit1!!, 0.01)
        assertEquals("RISK_ON", req.regime)
        assertEquals("2026-12-07T10:15:00+07:00", req.priceTime)
        assertTrue(req.signalTime!!.endsWith("+07:00"))

        // Fallback entryPrice -> detail.price, fallbackPriceTime when asOf is blank, invalid <=0 filtered out
        val partialDetail = detail(
            ticker = "ASII",
            verdict = " ",
            powerScorePct = null,
            price = 5000.0,
            entryPullbackMa20 = null,
            sl1xAtr = 0.0,
            tp1 = Double.NaN,
            asOf = "   "
        )
        val partialReq = MuseSignalDispatcher.buildRecordRequest(
            detail = partialDetail,
            regime = " ",
            fallbackPriceTime = "2026-12-07",
            nowMillis = t0
        )
        assertEquals("ASII", partialReq.ticker)
        assertNull(partialReq.verdict)
        assertNull(partialReq.powerScore)
        assertEquals(5000.0, partialReq.currentPrice!!, 0.01)
        assertEquals(5000.0, partialReq.entryPrice!!, 0.01)
        assertNull(partialReq.stopLoss)
        assertNull(partialReq.takeProfit1)
        assertNull(partialReq.regime)
        assertEquals("2026-12-07", partialReq.priceTime)
    }

    @Test
    fun formatWibDisplay_formatsJakartaTimezoneHumanReadableLabel() {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.DECEMBER, 7, 3, 15, 0) // 03:15 UTC == 10:15 WIB
        }
        assertEquals("07 Dec 10:15 WIB", MuseSignalDispatcher.formatWibDisplay(utcCal.timeInMillis))
    }

    @Test
    fun buildRecordRequest_forwardsRawPowerVetoReasonsAppRegimeAndSchemaVersionOnBothOverloads() {
        val t0 = 1_796_613_300_000L
        val bearReasons = listOf("Regime IHSG BEARISH: mode defensif, tahan beli agresif")

        val listItem = ScreenerItemDto(
            ticker = "KLBF.JK",
            price = 1480.0,
            asOf = "2026-12-07",
            verdict = "WAIT",
            powerScore = 59,
            rawPower = 74,
            vetoCapped = true,
            vetoReasons = bearReasons,
            entryPrice = 1450.0,
            stopLoss = 1390.0,
            takeProfit1 = 1560.0
        )
        val fromList = MuseSignalDispatcher.buildRecordRequest(
            item = listItem,
            regime = " BEARISH ",
            nowMillis = t0
        )
        assertEquals("KLBF", fromList.ticker)
        assertEquals(59, fromList.powerScore)
        assertEquals(74, fromList.rawPower)
        assertEquals(bearReasons, fromList.vetoReasons)
        assertEquals("BEARISH", fromList.regime)
        assertEquals("BEARISH", fromList.appRegime)
        assertEquals("1.1", fromList.schemaVersion)

        val detailResp = StockDetailResponse(
            ticker = "KLBF.JK",
            asOf = "2026-12-07",
            price = 1480.0,
            powerScore = PowerScoreDto(
                pct = 59,
                rawPower = 74,
                rating = "NEUTRAL",
                vetoCapped = true,
                vetoReasons = bearReasons
            ),
            cek = CekDto(verdict = "WAIT"),
            levels = LevelsDto(
                entryPullbackMa20 = 1450.0,
                sl1xAtr = 1390.0,
                tp1 = 1560.0
            )
        )
        val fromDetail = MuseSignalDispatcher.buildRecordRequest(
            detail = detailResp,
            regime = "BEARISH",
            nowMillis = t0
        )
        assertEquals("KLBF", fromDetail.ticker)
        assertEquals(59, fromDetail.powerScore)
        assertEquals(74, fromDetail.rawPower)
        assertEquals(bearReasons, fromDetail.vetoReasons)
        assertEquals("BEARISH", fromDetail.regime)
        assertEquals("BEARISH", fromDetail.appRegime)
        assertEquals("1.1", fromDetail.schemaVersion)
    }

    @Test
    fun canonicalServerScope_matchesAcrossUrlVariantsSoAlreadySentIsNeverOverwritten() {
        val t0 = 1_796_700_000_000L
        val scopeFromRaw = StockRepository.museServerScope("sahambot-apps.fly.dev")
        val scopeFromHttpsSlash = StockRepository.museServerScope("https://sahambot-apps.fly.dev/")
        val scopeFromUpper = StockRepository.museServerScope("  HTTPS://SAHAMBOT-APPS.FLY.DEV/  ")

        assertEquals("https://sahambot-apps.fly.dev", scopeFromRaw)
        assertEquals(scopeFromRaw, scopeFromHttpsSlash)
        assertEquals(scopeFromRaw, scopeFromUpper)

        val d = detail(ticker = "BBCA.JK", verdict = "BUY", asOf = "2026-12-08")
        val req = MuseSignalDispatcher.buildRecordRequest(d, regime = "RISK_ON", nowMillis = t0)
        val ledger = MuseSignalDispatcher.updateLedger(
            previous = emptyMap(),
            sentItems = listOf(req),
            nowMillis = t0,
            serverScope = scopeFromRaw
        )

        val decision = MuseSignalDispatcher.evaluateDetailDispatch(
            detail = d,
            ledger = ledger,
            serverScope = scopeFromHttpsSlash
        )
        assertTrue(decision is MuseSignalDispatcher.DetailDedupDecision.AlreadySent)
        assertEquals(t0, (decision as MuseSignalDispatcher.DetailDedupDecision.AlreadySent).entry.sentAtMillis)

        val listFiltered = MuseSignalDispatcher.filterNewOrChanged(
            candidates = listOf(item("BBCA", 84, "BUY", asOf = "2026-12-08")),
            ledger = ledger,
            serverScope = scopeFromUpper
        )
        assertTrue(listFiltered.isEmpty())
    }

    @Test
    fun priceDateComparison_skipsStaleOlderBarsAndDispatchesEmptyToDatedTransition() {
        val t0 = 1_796_700_000_000L
        val scope = StockRepository.museServerScope("https://sahambot-apps.fly.dev")

        // 1) Ledger has 2026-12-08 -> stale older bar 2026-12-07 must NOT re-dispatch
        val latestDetail = detail(ticker = "BBCA", verdict = "WAIT", asOf = "2026-12-08")
        val latestReq = MuseSignalDispatcher.buildRecordRequest(latestDetail, regime = "RISK_ON", nowMillis = t0)
        val ledgerWithDate = MuseSignalDispatcher.updateLedger(
            previous = emptyMap(),
            sentItems = listOf(latestReq),
            nowMillis = t0,
            serverScope = scope
        )

        val staleDetail = detail(ticker = "BBCA", verdict = "WAIT", asOf = "2026-12-07")
        val staleDetailDecision = MuseSignalDispatcher.evaluateDetailDispatch(staleDetail, ledgerWithDate, serverScope = scope)
        assertTrue(staleDetailDecision is MuseSignalDispatcher.DetailDedupDecision.AlreadySent)

        val staleList = MuseSignalDispatcher.filterNewOrChanged(
            candidates = listOf(item("BBCA", 80, "WAIT", asOf = "2026-12-07")),
            ledger = ledgerWithDate,
            serverScope = scope
        )
        assertTrue(staleList.isEmpty())

        // Dated -> empty priceDate must NOT re-dispatch either
        val emptyDateDetail = detail(ticker = "BBCA", verdict = "WAIT", asOf = "")
        val emptyDateDecision = MuseSignalDispatcher.evaluateDetailDispatch(emptyDateDetail, ledgerWithDate, serverScope = scope)
        assertTrue(emptyDateDecision is MuseSignalDispatcher.DetailDedupDecision.AlreadySent)

        // 2) Ledger has empty priceDate -> dated bar 2026-12-08 MUST dispatch
        val undatedReq = MuseSignalDispatcher.buildRecordRequest(
            detail = detail(ticker = "ADRO", verdict = "BUY", asOf = ""),
            regime = "RISK_ON",
            nowMillis = t0
        )
        val ledgerUndated = MuseSignalDispatcher.updateLedger(
            previous = emptyMap(),
            sentItems = listOf(undatedReq),
            nowMillis = t0,
            serverScope = scope
        )

        val datedDetail = detail(ticker = "ADRO", verdict = "BUY", asOf = "2026-12-08")
        val emptyToDatedDetail = MuseSignalDispatcher.evaluateDetailDispatch(datedDetail, ledgerUndated, serverScope = scope)
        assertTrue(emptyToDatedDetail is MuseSignalDispatcher.DetailDedupDecision.Dispatch)
        assertEquals(
            MuseSignalDispatcher.DispatchReason.NEW_PRICE_DATE,
            (emptyToDatedDetail as MuseSignalDispatcher.DetailDedupDecision.Dispatch).reason
        )

        val emptyToDatedList = MuseSignalDispatcher.filterNewOrChanged(
            candidates = listOf(item("ADRO", 85, "BUY", asOf = "2026-12-08")),
            ledger = ledgerUndated,
            serverScope = scope
        )
        assertEquals(listOf("ADRO"), emptyToDatedList.map { it.ticker })
    }
}
