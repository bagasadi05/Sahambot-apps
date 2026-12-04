package com.example

import com.example.data.remote.YahooFinanceClient
import com.example.data.remote.YahooFinanceMapper
import com.example.data.remote.YahooFinanceService
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YahooFinanceServiceTest {

    private fun createMockService(
        handler: (Request) -> Pair<Int, String>
    ): YahooFinanceService {
        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val (code, body) = handler(request)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "Error")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()
        return YahooFinanceClient.createService(
            baseUrl = "https://mock.yahoo.local/",
            client = client
        )
    }

    @Test
    fun getRealTimeTicker_hitsChartEndpointAndMapsLiveQuote() = runTest {
        var capturedPath = ""
        var capturedRange = ""
        var capturedInterval = ""

        val json = """
            {
              "chart": {
                "result": [
                  {
                    "meta": {
                      "symbol": "BBCA.JK",
                      "shortName": "Bank Central Asia Tbk",
                      "longName": "PT Bank Central Asia Tbk",
                      "currency": "IDR",
                      "exchangeName": "JKT",
                      "marketState": "REGULAR",
                      "regularMarketTime": 1732605600,
                      "regularMarketPrice": 10250.0,
                      "regularMarketDayHigh": 10325.0,
                      "regularMarketDayLow": 10100.0,
                      "regularMarketVolume": 48210500,
                      "previousClose": 10050.0,
                      "chartPreviousClose": 10000.0,
                      "fiftyTwoWeekHigh": 10950.0,
                      "fiftyTwoWeekLow": 8700.0
                    },
                    "timestamp": [1732605300, 1732605600],
                    "indicators": {
                      "quote": [
                        {
                          "open": [10200.0, 10225.0],
                          "high": [10250.0, 10275.0],
                          "low": [10175.0, 10200.0],
                          "close": [10225.0, 10250.0],
                          "volume": [120000, 185000]
                        }
                      ]
                    }
                  }
                ],
                "error": null
              }
            }
        """.trimIndent()

        val service = createMockService { req ->
            capturedPath = req.url.encodedPath
            capturedRange = req.url.queryParameter("range").orEmpty()
            capturedInterval = req.url.queryParameter("interval").orEmpty()
            200 to json
        }

        val response = service.getRealTimeTicker(symbol = "BBCA.JK")
        val result = response.chart?.result?.firstOrNull()
        assertNotNull(result)

        val quote = YahooFinanceMapper.toRealTimeQuote(result!!, fallbackSymbol = "BBCA.JK")

        assertEquals("/v8/finance/chart/BBCA.JK", capturedPath)
        assertEquals("1d", capturedRange)
        assertEquals("1m", capturedInterval)
        assertEquals("BBCA.JK", quote.symbol)
        assertEquals("IDR", quote.currency)
        assertEquals("REGULAR", quote.marketState)
        assertEquals(10250.0, quote.lastPrice, 0.01)
        assertEquals(10050.0, quote.previousClose ?: 0.0, 0.01)
        assertEquals(200.0, quote.change ?: 0.0, 0.01)
        assertEquals((200.0 / 10050.0) * 100.0, quote.changePercent ?: 0.0, 0.001)
        assertEquals(10325.0, quote.dayHigh ?: 0.0, 0.01)
        assertEquals(10100.0, quote.dayLow ?: 0.0, 0.01)
        assertEquals(48210500L, quote.volume)
    }

    @Test
    fun getHistoricalOhlcvByPeriod_filtersNullBarsEnforcesOhlcAndSortsChronologically() = runTest {
        var capturedPeriod1 = ""
        var capturedPeriod2 = ""
        var capturedInterval = ""

        val json = """
            {
              "chart": {
                "result": [
                  {
                    "meta": {
                      "symbol": "BRIS.JK",
                      "shortName": "Bank Syariah Indonesia Tbk",
                      "regularMarketPrice": 2860.0,
                      "chartPreviousClose": 2750.0
                    },
                    "timestamp": [1732492800, 1732406400, 1732579200],
                    "indicators": {
                      "quote": [
                        {
                          "open": [null, 2750.0, 2810.0],
                          "high": [2800.0, 2790.0, 2840.0],
                          "low": [2740.0, 2760.0, 2790.0],
                          "close": [2780.0, 2780.0, 2860.0],
                          "volume": [1000000, 1500000, 2200000]
                        }
                      ],
                      "adjclose": [
                        {
                          "adjclose": [null, 2780.0, 2860.0]
                        }
                      ]
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val service = createMockService { req ->
            capturedPeriod1 = req.url.queryParameter("period1").orEmpty()
            capturedPeriod2 = req.url.queryParameter("period2").orEmpty()
            capturedInterval = req.url.queryParameter("interval").orEmpty()
            200 to json
        }

        val resp = service.getHistoricalOhlcvByPeriod(
            symbol = "BRIS.JK",
            period1 = 1732400000L,
            period2 = 1732600000L,
            interval = "1d"
        )
        val payload = YahooFinanceMapper.toPayload(resp.chart!!.result!!.first())

        assertEquals("1732400000", capturedPeriod1)
        assertEquals("1732600000", capturedPeriod2)
        assertEquals("1d", capturedInterval)
        // Null open bar filtered out -> 2 valid candles left, sorted chronologically
        assertEquals(2, payload.candles.size)
        assertTrue(payload.candles[0].timestampSec < payload.candles[1].timestampSec)
        // OHLC invariant: low <= min(open, close) and high >= max(open, close)
        assertEquals(2750.0, payload.candles[0].low, 0.01)
        assertEquals(2860.0, payload.candles[1].high, 0.01)
        assertEquals(2860.0, payload.candles[1].adjustedClose ?: 0.0, 0.01)

        val rawBars = YahooFinanceMapper.toRawBars(payload.candles)
        assertEquals(2, rawBars.size)
        assertEquals(2860.0, rawBars[1].close, 0.01)
    }

    @Test
    fun searchTickers_parsesYahooSearchQuotes() = runTest {
        val json = """
            {
              "quotes": [
                {
                  "symbol": "TLKM.JK",
                  "shortname": "Telkom Indonesia (Persero) Tbk",
                  "exchange": "JKT",
                  "quoteType": "EQUITY",
                  "sector": "Communication Services"
                }
              ]
            }
        """.trimIndent()

        val service = createMockService { req ->
            assertEquals("/v1/finance/search", req.url.encodedPath)
            assertEquals("TLKM", req.url.queryParameter("q"))
            200 to json
        }

        val result = service.searchTickers(query = "TLKM")
        assertEquals(1, result.quotes.size)
        assertEquals("TLKM.JK", result.quotes.first().symbol)
        assertEquals("^JKSE", YahooFinanceClient.toYahooIdxSymbol("^JKSE"))
        assertEquals("TLKM.JK", YahooFinanceClient.toYahooIdxSymbol("tlkm"))
    }

    @Test
    fun getQuoteSummary_hitsV10EndpointWithCrumbAndMapsFundamentals() = runTest {
        var capturedPath = ""
        var capturedCrumb = ""
        var capturedModules = ""

        val json = """
            {
              "quoteSummary": {
                "result": [
                  {
                    "assetProfile": {
                      "sector": "Financial Services",
                      "industry": "Banks - Regional"
                    },
                    "summaryDetail": {
                      "trailingPE": { "raw": 14.5, "fmt": "14.50" },
                      "forwardPE": { "raw": 12.1, "fmt": "12.10" },
                      "dividendYield": { "raw": 0.034, "fmt": "3.40%" },
                      "marketCap": { "raw": 130000000000000, "fmt": "130.0T" },
                      "currency": "IDR"
                    },
                    "defaultKeyStatistics": {
                      "priceToBook": { "raw": 2.35, "fmt": "2.35" },
                      "forwardPE": { "raw": 12.0, "fmt": "12.00" }
                    },
                    "financialData": {
                      "returnOnEquity": { "raw": 0.175, "fmt": "17.50%" },
                      "debtToEquity": { "raw": 42.0, "fmt": "42.00" },
                      "profitMargins": { "raw": 0.24, "fmt": "24.00%" },
                      "freeCashflow": { "raw": 6500000000000, "fmt": "6.5T" },
                      "revenueGrowth": { "raw": 0.14, "fmt": "14.00%" },
                      "earningsGrowth": { "raw": 0.18, "fmt": "18.00%" },
                      "financialCurrency": "IDR"
                    },
                    "incomeStatementHistoryQuarterly": {
                      "incomeStatementHistory": [
                        {
                          "endDate": { "raw": 1759190400, "fmt": "2025-09-30" },
                          "totalRevenue": { "raw": 6600000000000 },
                          "netIncome": { "raw": 1650000000000 }
                        },
                        {
                          "endDate": { "raw": 1751241600, "fmt": "2025-06-30" },
                          "totalRevenue": { "raw": 6000000000000 },
                          "netIncome": { "raw": 1500000000000 }
                        }
                      ]
                    },
                    "balanceSheetHistoryQuarterly": {
                      "balanceSheetStatements": [
                        {
                          "endDate": { "raw": 1759190400, "fmt": "2025-09-30" },
                          "totalStockholderEquity": { "raw": 42000000000000 },
                          "totalDebt": { "raw": 17640000000000 }
                        }
                      ]
                    }
                  }
                ],
                "error": null
              }
            }
        """.trimIndent()

        val service = createMockService { req ->
            capturedPath = req.url.encodedPath
            capturedCrumb = req.url.queryParameter("crumb").orEmpty()
            capturedModules = req.url.queryParameter("modules").orEmpty()
            200 to json
        }

        val resp = service.getQuoteSummary(symbol = "BRIS.JK", crumb = "testCrumb123")
        val summary = resp.quoteSummary?.result?.firstOrNull()
        assertNotNull(summary)

        val dto = YahooFinanceMapper.toFundamentalDto(summary!!, fallbackCurrency = "IDR")

        assertEquals("/v10/finance/quoteSummary/BRIS.JK", capturedPath)
        assertEquals("testCrumb123", capturedCrumb)
        assertTrue(capturedModules.contains("financialData"))
        assertEquals("IDR", dto.currency)
        assertEquals(14.5, dto.per ?: 0.0, 0.01)
        assertEquals(12.1, dto.forwardPer ?: 0.0, 0.01)
        assertEquals(2.35, dto.pbv ?: 0.0, 0.01)
        assertEquals(17.5, dto.roePct ?: 0.0, 0.01)
        assertEquals(0.42, dto.derRatio ?: 0.0, 0.01)
        assertEquals(3.4, dto.dividendYieldPct ?: 0.0, 0.01)
        assertEquals(24.0, dto.npmPct ?: 0.0, 0.01)
        assertEquals(5.0, dto.fcfYieldPct ?: 0.0, 0.01)
        assertTrue((dto.scorePct ?: 0) >= 80)
        assertEquals(2, dto.quarterly.size)
        assertEquals("2025-09-30", dto.quarterly[0].period)
        assertEquals(10.0, dto.quarterly[0].revenueGrowthPct ?: 0.0, 0.01)
        assertEquals(25.0, dto.quarterly[0].npmPct ?: 0.0, 0.01)
    }

    @Test
    fun getSparkQuotes_hitsV8SparkEndpointAndMapsBatchPrices() = runTest {
        var capturedPath = ""
        var capturedSymbols = ""

        val json = """
            {
              "BBCA.JK": {
                "symbol": "BBCA.JK",
                "timestamp": [1732492800, 1732579200],
                "close": [10000.0, 10250.0],
                "previousClose": 10000.0
              },
              "BRIS.JK": {
                "symbol": "BRIS.JK",
                "timestamp": [1732492800, 1732579200],
                "close": [2800.0, 2940.0],
                "previousClose": 2800.0
              }
            }
        """.trimIndent()

        val service = createMockService { req ->
            capturedPath = req.url.encodedPath
            capturedSymbols = req.url.queryParameter("symbols").orEmpty()
            200 to json
        }

        val resp = service.getSparkQuotes(symbols = "BBCA.JK,BRIS.JK")
        val quotes = YahooFinanceMapper.toSparkQuotes(resp)

        assertEquals("/v8/finance/spark", capturedPath)
        assertEquals("BBCA.JK,BRIS.JK", capturedSymbols)
        assertEquals(2, quotes.size)
        assertEquals(10250.0, quotes["BBCA"]!!.lastPrice, 0.01)
        assertEquals(2.5, quotes["BBCA"]!!.changePercent ?: 0.0, 0.01)
        assertEquals(2940.0, quotes["BRIS"]!!.lastPrice, 0.01)
        assertEquals(5.0, quotes["BRIS"]!!.changePercent ?: 0.0, 0.01)
    }

    @Test
    fun getChartEventsAndSearchNews_mapsDividendsSplitsAndNews() = runTest {
        val chartJson = """
            {
              "chart": {
                "result": [
                  {
                    "meta": { "symbol": "BBCA.JK", "regularMarketPrice": 10250.0 },
                    "events": {
                      "dividends": {
                        "1732000000": { "amount": 270.0, "date": 1732000000 }
                      },
                      "splits": {
                        "1634000000": { "date": 1634000000, "numerator": 5, "denominator": 1, "splitRatio": "5:1" }
                      }
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val chartService = createMockService { _ -> 200 to chartJson }
        val chartResp = chartService.getChart("BBCA.JK", range = "5y", interval = "1mo", events = "div,splits")
        val actions = YahooFinanceMapper.toCorporateActions(chartResp.chart!!.result!!.first())

        assertEquals(2, actions.size)
        assertEquals("DIVIDEN", actions[0].type)
        assertEquals(270.0, actions[0].dividendPerShareIdr ?: 0.0, 0.01)
        assertEquals("SPLIT", actions[1].type)
        assertEquals("5:1", actions[1].splitRatioLabel)

        val newsJson = """
            {
              "quotes": [],
              "news": [
                {
                  "uuid": "news-1",
                  "title": "BBCA Catat Pertumbuhan Kredit Solid",
                  "publisher": "Kontan",
                  "link": "https://finance.yahoo.com/news/bbca-solid",
                  "providerPublishTime": 1732605600
                }
              ]
            }
        """.trimIndent()

        val newsService = createMockService { _ -> 200 to newsJson }
        val searchResp = newsService.searchTickers(query = "BBCA.JK", quotesCount = 1, newsCount = 5)
        val articles = YahooFinanceMapper.toNewsArticles(searchResp.news)

        assertEquals(1, articles.size)
        assertEquals("BBCA Catat Pertumbuhan Kredit Solid", articles.first().title)
        assertEquals("Kontan", articles.first().publisher)
    }
}

