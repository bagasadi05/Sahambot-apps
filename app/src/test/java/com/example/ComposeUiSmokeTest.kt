package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.ai.AiUiState
import com.example.data.local.AppThemeMode
import com.example.data.local.DataSourceMode
import com.example.data.local.UserSettings
import com.example.data.local.DividendEntity
import com.example.data.local.ExperienceMode
import com.example.data.local.RealizedTradeEntity
import com.example.data.remote.CandleDto
import com.example.data.remote.CekDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.LevelsDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.StockbitBandarDto
import com.example.data.remote.StockbitBrokerRowDto
import com.example.data.remote.StockbitEnrichmentDto
import com.example.data.remote.StockbitKeystatsDto
import com.example.data.remote.StockbitOrderbookDto
import com.example.data.remote.StockbitStatusDto
import com.example.domain.IdxIcSector
import com.example.domain.IdxMarketHours
import com.example.domain.InverseVolAllocation
import com.example.ui.components.BuyPackageSubTab
import com.example.ui.components.ExperienceModeSwitchStrip
import com.example.ui.components.FourPanelProChart
import com.example.ui.components.StockbitBandarCard
import com.example.ui.screens.MarketOverviewScreen
import com.example.ui.screens.PortfolioSubTab
import com.example.ui.screens.PortfolioTrackerScreen
import com.example.ui.screens.ResearchHubScreen
import com.example.ui.screens.StockDetailScreen
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.SahamBotTheme
import com.example.ui.viewmodel.DetailUiState
import com.example.ui.viewmodel.MuseSendUiState
import com.example.ui.viewmodel.PortfolioSummary
import com.example.ui.viewmodel.UiLoadState
import com.example.ui.viewmodel.TrackerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ComposeUiSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `experience mode switch strip toggles between pemula and pro callbacks`() {
        val selectedModes = mutableListOf<ExperienceMode>()

        composeRule.setContent {
            SahamBotTheme {
                var mode by remember { mutableStateOf(ExperienceMode.PEMULA) }
                ExperienceModeSwitchStrip(
                    mode = mode,
                    onModeChange = { next ->
                        selectedModes += next
                        mode = next
                    }
                )
            }
        }

        composeRule.onNodeWithText("Mode Pemula").assertIsDisplayed()

        composeRule.onNodeWithText("Pro").performClick()
        assertEquals(listOf(ExperienceMode.PRO), selectedModes)
        composeRule.onNodeWithText("Mode Pro").assertIsDisplayed()

        composeRule.onNodeWithText("Pemula").performClick()
        assertEquals(listOf(ExperienceMode.PRO, ExperienceMode.PEMULA), selectedModes)
        composeRule.onNodeWithText("Mode Pemula").assertIsDisplayed()
    }

    @Test
    fun `market overview screen renders ihsg regime beginner guide capital presets and upcoming dividends`() {
        val todayWib = IdxMarketHours.formatDateWib()
        var selectedCapitalPreset: Double? = null
        var openedTicker: String? = null

        val regime = RegimeResponse(
            status = "RISK_ON",
            label = "RISK-ON",
            exposureScale = 1.0,
            close = 7325.5,
            sma50 = 7210.0,
            sma200 = 7040.0,
            gapPct = 2.41,
            asOf = todayWib
        )
        val dividends = listOf(
            DividendEntity(
                id = 1L,
                ticker = "BBCA",
                name = "Bank Central Asia Tbk.",
                lots = 10,
                dividendPerShare = 270.0,
                grossAmountIdr = 270_000.0,
                taxPct = 0.0,
                netAmountIdr = 270_000.0,
                payDateWib = todayWib
            )
        )

        composeRule.setContent {
            SahamBotTheme {
                MarketOverviewScreen(
                    experienceMode = ExperienceMode.PEMULA,
                    activeCapitalIdr = 5_000_000.0,
                    regime = regime,
                    breadth = null,
                    sectorRotation = emptyList(),
                    macroNews = null,
                    isLoadingMacroNews = false,
                    dividends = dividends,
                    onSelectCapitalPreset = { selectedCapitalPreset = it },
                    onRefreshMarket = {},
                    onRefreshMacroNews = {},
                    onOpenTicker = { openedTicker = it },
                    onNavigateTab = {}
                )
            }
        }

        // 1. IHSG regime card
        composeRule.onNodeWithText("IHSG •", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("RISK-ON").assertIsDisplayed()
        composeRule.onNodeWithText("7,325.5").assertIsDisplayed()

        // 2. Beginner 5-step guide + capital presets in PEMULA mode (collapsed by default in v15)
        composeRule.onNodeWithText("Panduan Pemula & Modal").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Cek Pasar (IHSG & Sektor)").assertIsDisplayed()
        composeRule.onNodeWithText("Rp10jt").performClick()
        assertEquals(10_000_000.0, selectedCapitalPreset ?: 0.0, 0.01)

        // 3. Scroll vertical LazyColumn to upcoming dividends card and verify non-empty item + click
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Dividen 14 Hari"))
        composeRule.onNodeWithText("Dividen 14 Hari").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("BBCA • $todayWib"))
        composeRule.onNodeWithText("BBCA • $todayWib").assertIsDisplayed()
        composeRule.onNodeWithText("HARI INI").assertIsDisplayed()
        composeRule.onNodeWithText("BBCA • $todayWib").performClick()
        assertEquals("BBCA", openedTicker)
    }

    @Test
    fun `research hub screen switches to kamus belajar sub tab and filters glossary by VCP`() {
        composeRule.setContent {
            SahamBotTheme {
                ResearchHubScreen(
                    experienceMode = ExperienceMode.PRO,
                    liveScorecard = null,
                    signalHistory = emptyList(),
                    isLoadingScorecard = false,
                    onRefreshScorecard = {},
                    onNavigateTab = {},
                    backtestContent = { Text("Backtest Placeholder") }
                )
            }
        }

        composeRule.onNodeWithText("Backtest Placeholder").assertIsDisplayed()

        // Switch to Kamus / Belajar sub-tab
        composeRule.onNodeWithText("Kamus / Belajar").performClick()
        composeRule.onNodeWithText("SMA50 & SMA200 (Rezim IHSG)").assertIsDisplayed()

        // Filter glossary entries by query 'VCP'
        composeRule.onNode(hasSetTextAction()).performTextInput("VCP")
        composeRule.onNodeWithText("VCP (Volatility Contraction Pattern)").assertIsDisplayed()
        composeRule.onNodeWithText("SMA50 & SMA200 (Rezim IHSG)").assertDoesNotExist()
    }

    @Test
    fun `buy package sub tab renders allocations and stockbit copy button`() {
        var openedTicker: String? = null
        var copiedMessage: String? = null

        val allocations = listOf(
            InverseVolAllocation(
                ticker = "BBCA",
                sector = IdxIcSector.FINANCIALS,
                annualizedVolPct = 18.0,
                targetWeightPct = 55.0,
                allocationIdr = 13_750_000.0,
                recommendedLots = 14,
                entryPrice = 9800.0,
                stopLoss = 9450.0,
                takeProfit1 = 10500.0
            ),
            InverseVolAllocation(
                ticker = "TLKM",
                sector = IdxIcSector.INFRASTRUCTURE,
                annualizedVolPct = 22.0,
                targetWeightPct = 45.0,
                allocationIdr = 11_250_000.0,
                recommendedLots = 35,
                entryPrice = 3200.0,
                stopLoss = 3050.0,
                takeProfit1 = 3500.0
            )
        )

        composeRule.setContent {
            SahamBotTheme {
                BuyPackageSubTab(
                    allocations = allocations,
                    capitalIdr = 25_000_000.0,
                    onOpenTicker = { openedTicker = it },
                    onCopiedTicket = { copiedMessage = it }
                )
            }
        }

        composeRule.onNodeWithText("Paket Beli Inverse-Volatility").assertIsDisplayed()
        composeRule.onNodeWithText("BBCA • Keuangan").assertIsDisplayed()
        composeRule.onNodeWithText("TLKM • Infrastruktur").assertIsDisplayed()

        val copyButton = composeRule.onNodeWithText("Salin Tiket Paket Beli (Siap Stockbit)")
        copyButton.assertIsDisplayed()
        copyButton.assertIsEnabled()
        copyButton.performClick()

        assertNotNull(copiedMessage)
        assertTrue(copiedMessage!!.contains("Stockbit", ignoreCase = true))

        composeRule.onNodeWithText("BBCA • Keuangan").performClick()
        assertEquals("BBCA", openedTicker)
    }

    @Test
    fun `four panel pro chart renders safely with 60 synthetic candles and levels`() {
        val candles = List(60) { idx ->
            val base = 9000.0 + idx * 10.0 + sin(idx / 4.0) * 120.0
            val open = base - 25.0
            val close = base + 30.0
            val high = maxOf(open, close) + 45.0
            val low = minOf(open, close) - 40.0
            val month = if (idx < 30) 9 else 10
            val day = (idx % 30) + 1
            CandleDto(
                timestamp = String.format("2026-%02d-%02d", month, day),
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 12_000_000L + (idx * 250_000L)
            )
        }

        val levels = LevelsDto(
            swingSupport = 9100.0,
            swingResistance = 9750.0,
            poc60d = 9350.0,
            entryPullbackMa20 = 9450.0,
            sl1xAtr = 9200.0,
            tp1 = 9950.0,
            tp2 = 10300.0,
            trailingStopChandelier = 9300.0
        )

        composeRule.setContent {
            SahamBotTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    FourPanelProChart(
                        candles = candles,
                        levels = levels,
                        initialRangeDays = 60
                    )
                }
            }
        }

        composeRule.onNodeWithTag("four_panel_pro_chart").assertIsDisplayed()
        composeRule.onNodeWithText("Grafik Harga").assertIsDisplayed()
        composeRule.onNodeWithTag("pro_chart_readout_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("pro_chart_panel_price").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pro_chart_panel_volume").assertDoesNotExist()

        // Expand progressive-disclosure 4-Panel Pro Chart
        composeRule.onNodeWithTag("pro_chart_toggle_advanced").performScrollTo().performClick()
        composeRule.onNodeWithText("Pro Chart (4-Panel)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pro_chart_readout_strip").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pro_chart_panel_price").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pro_chart_panel_volume").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pro_chart_panel_rsi").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pro_chart_panel_macd").performScrollTo().assertIsDisplayed()

        // Verify range selector interactions work without crashing
        composeRule.onNodeWithTag("pro_chart_range_30d").performScrollTo().performClick()
        composeRule.onNodeWithTag("pro_chart_range_120d").performScrollTo().performClick()
        composeRule.onNodeWithTag("four_panel_pro_chart").assertIsDisplayed()
    }

    @Test
    fun `portfolio tracker preserves selected subtab and displays monthly execution summary with csv export`() {
        val selectedHistory = mutableListOf<PortfolioSubTab>()
        val realizedTrades = listOf(
            RealizedTradeEntity(
                id = 1L,
                ticker = "BBCA",
                name = "Bank Central Asia Tbk.",
                isSyariah = false,
                lots = 10,
                entryPrice = 9500.0,
                exitPrice = 10000.0,
                buyCostIdr = 9_514_250.0,
                sellProceedsNetIdr = 9_975_000.0,
                realizedPnlIdr = 460_750.0,
                realizedPnlPct = 4.84,
                buyDateWib = "2026-12-01",
                sellDateWib = "2026-12-05",
                notes = "[PATUH] Breakout",
                signalPrice = 9480.0,
                slippagePct = 0.21,
                maePct = -1.1,
                mfePct = 5.4,
                rMultiple = 1.9,
                alphaVsIhsgPct = 2.8,
                initialStopLoss = 9250.0,
                thesisSummary = "VCP breakout"
            )
        )
        val summary = PortfolioSummary(
            realizedTrades = realizedTrades,
            totalRealizedPnlIdr = 460_750.0,
            realizedWins = 1,
            realizedLosses = 0
        )

        composeRule.setContent {
            SahamBotTheme {
                var activeSubTab by remember { mutableStateOf(PortfolioSubTab.POSITIONS) }
                PortfolioTrackerScreen(
                    watchlist = emptyList(),
                    portfolioSummary = summary,
                    trackerState = TrackerUiState(),
                    aiAuditState = AiUiState.Idle,
                    onAnalyzePortfolioWithAi = {},
                    onOpenTicker = {},
                    onRemoveWatchlist = {},
                    onAddManualPosition = { _, _, _, _, _, _, _, _, _, _ -> },
                    onMarkMatched = {},
                    onDeletePosition = {},
                    onRefreshTracker = {},
                    onEvaluateTracker = {},
                    onOpenSettings = {},
                    riskAndJournalContent = { Text("Panel Risiko & Jurnal Aktif") },
                    selectedSubTab = activeSubTab,
                    onSelectSubTab = { next ->
                        selectedHistory += next
                        activeSubTab = next
                    }
                )
            }
        }

        // Scroll to Ringkasan Eksekusi Bulanan card in Positions/Journal view
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Ringkasan Eksekusi Bulanan"))
        composeRule.onNodeWithTag("monthly_execution_summary_card").assertIsDisplayed()
        composeRule.onNodeWithText("Ringkasan Eksekusi Bulanan").assertIsDisplayed()
        composeRule.onNodeWithTag("export_journal_csv_button").assertIsDisplayed().assertIsEnabled()

        // Switch sub-tab to Risiko & Jurnal and back to Posisi; verify state preservation
        composeRule.onNodeWithTag("subtab_risk_journal").performClick()
        composeRule.onNodeWithText("Panel Risiko & Jurnal Aktif").assertIsDisplayed()
        composeRule.onNodeWithTag("subtab_portfolio").performClick()
        composeRule.onNodeWithText("Nilai Portofolio").assertIsDisplayed()
        assertEquals(
            listOf(PortfolioSubTab.RISK_JOURNAL, PortfolioSubTab.POSITIONS),
            selectedHistory
        )
    }

    @Test
    fun `stockbit bandar card handles HTTP 402 payment required and NaN numeric payloads safely`() {
        val paymentRequiredPayload = StockbitEnrichmentDto(
            ticker = "BBCA",
            available = false,
            reason = "HTTP_402",
            status = StockbitStatusDto(
                configured = true,
                valid = true,
                circuitState = "PAYMENT_REQUIRED",
                message = "Akses butuh paket Pro"
            )
        )
        val nanRichPayload = StockbitEnrichmentDto(
            ticker = "BBCA",
            available = true,
            status = StockbitStatusDto(configured = true, valid = true, circuitState = "CLOSED"),
            bandar = StockbitBandarDto(
                sessionDate = "2026-12-06",
                brokerAccDist = "Big Acc",
                top1AccDist = "Big Acc",
                top3AccDist = "Normal Acc",
                top5AccDist = "Neutral",
                totalBuyer = 12,
                totalSeller = 8,
                average = Double.NaN,
                netForeignValue = Double.POSITIVE_INFINITY,
                brokersBuy = listOf(
                    StockbitBrokerRowDto(
                        code = "YP",
                        lots = Double.NaN,
                        value = Double.POSITIVE_INFINITY,
                        avgPrice = Double.NaN
                    )
                )
            ),
            orderbook = StockbitOrderbookDto(
                lastPrice = Double.NaN,
                netForeign = Double.NEGATIVE_INFINITY
            ),
            keystats = StockbitKeystatsDto(
                peRatio = Double.NaN,
                pbv = 2.45,
                roe = Double.POSITIVE_INFINITY
            )
        )

        val currentPayload = mutableStateOf(paymentRequiredPayload)
        composeRule.setContent {
            SahamBotTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    StockbitBandarCard(
                        enrichment = currentPayload.value,
                        isLoading = false,
                        onRefresh = {}
                    )
                }
            }
        }

        // Verify HTTP 402 banner rendering
        composeRule.onNodeWithTag("stockbit_unavailable_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Butuh Akun Pro / RDN (402)").assertIsDisplayed()
        composeRule.onNodeWithText("Token Stockbit valid", substring = true).assertIsDisplayed()

        // Switch to available payload containing NaN/Infinity values and confirm crash-free render
        composeRule.runOnUiThread {
            currentPayload.value = nanRichPayload
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stockbit_bandar_card").assertIsDisplayed()
        composeRule.onNodeWithText("Stockbit Bandarmology & Orderbook").assertIsDisplayed()
        composeRule.onNodeWithText("Sesi 2026-12-06 • On-demand").assertIsDisplayed()
    }

    @Test
    fun `light mode theme applies non-dark terminal palette and renders core portfolio UI`() {
        var observedIsDark: Boolean? = null
        val themeState = mutableStateOf(AppThemeMode.LIGHT)

        composeRule.setContent {
            SahamBotTheme(themeMode = themeState.value) {
                observedIsDark = LocalTerminalColors.current.isDark
                Column {
                    ExperienceModeSwitchStrip(
                        mode = ExperienceMode.PEMULA,
                        onModeChange = {}
                    )
                    PortfolioTrackerScreen(
                        watchlist = emptyList(),
                        portfolioSummary = PortfolioSummary(),
                        trackerState = TrackerUiState(),
                        aiAuditState = AiUiState.Idle,
                        onAnalyzePortfolioWithAi = {},
                        onOpenTicker = {},
                        onRemoveWatchlist = {},
                        onAddManualPosition = { _, _, _, _, _, _, _, _, _, _ -> },
                        onMarkMatched = {},
                        onDeletePosition = {},
                        onRefreshTracker = {},
                        onEvaluateTracker = {},
                        onOpenSettings = {}
                    )
                }
            }
        }

        assertEquals(false, observedIsDark)
        composeRule.onNodeWithText("Mode Pemula").assertIsDisplayed()
        composeRule.onNodeWithText("Nilai Portofolio").assertIsDisplayed()

        // Toggle to DARK mode and verify theme token switches cleanly
        composeRule.runOnUiThread {
            themeState.value = AppThemeMode.DARK
        }
        composeRule.waitForIdle()
        assertEquals(true, observedIsDark)
        assertFalse(observedIsDark == false)
    }

    @Test
    fun `stock detail screen Kirim ke Muse button renders ready sending alreadySent unavailable and error states`() {
        var sendClicks = 0
        var openSettingsClicks = 0

        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            asOf = "2026-12-07",
            price = 9850.0,
            changePercent = 1.55,
            cek = CekDto(verdict = "BUY", points = 8),
            levels = LevelsDto(
                entryPullbackMa20 = 9750.0,
                sl1xAtr = 9450.0,
                tp1 = 10350.0,
                netRiskRewardRatio = 2.0
            )
        )

        val museState = mutableStateOf<MuseSendUiState>(MuseSendUiState.Ready)
        val settingsState = mutableStateOf(
            UserSettings(
                dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
                baseUrl = "https://sahambot.example.com"
            )
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BBCA",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        ),
                        museSendState = museState.value
                    ),
                    userSettings = settingsState.value,
                    isWatchlisted = false,
                    showBackButton = false,
                    onBack = {},
                    onSearchTicker = {},
                    onSelectTimeframe = {},
                    onUpdateOverlays = {},
                    onRefresh = {},
                    onToggleWatchlist = {},
                    onRecordToTracker = {},
                    onSaveOrderToPortfolio = { _, _, _, _, _ -> },
                    onAnalyzeWithAi = {},
                    onSendAiChat = {},
                    onSelectTradingProfile = {},
                    onOpenSettings = { openSettingsClicks += 1 },
                    onSendToMuse = { sendClicks += 1 }
                )
            }
        }

        // Scroll to dedicated Muse send card
        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("muse_send_card"))
        composeRule.onNodeWithTag("muse_send_card").assertIsDisplayed()

        // 1. Ready state: enabled button triggers callback
        composeRule.onNodeWithTag("kirim_ke_muse_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Kirim ke Muse")
            .performClick()
        assertEquals(1, sendClicks)

        // 2. Sending state: disabled button with progress label
        composeRule.runOnUiThread {
            museState.value = MuseSendUiState.Sending
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kirim_ke_muse_button")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertTextContains("Mengirim ke Muse...")

        // 3. AlreadySent state: disabled button + verdict, WIB timestamp & priceDate shown
        composeRule.runOnUiThread {
            museState.value = MuseSendUiState.AlreadySent(
                verdict = "BUY",
                priceDate = "2026-12-07",
                sentAtMillis = 1_765_084_200_000L,
                sentAtWibLabel = "07 Dec 14:30 WIB",
                justSent = false
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kirim_ke_muse_button")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertTextContains("Sudah Dikirim ke Muse")
        composeRule.onNodeWithTag("muse_send_status_text")
            .assertIsDisplayed()
            .assertTextContains("BUY", substring = true)
            .assertTextContains("07 Dec 14:30 WIB", substring = true)
            .assertTextContains("2026-12-07", substring = true)
        assertEquals(1, sendClicks)

        // 4. Unavailable state (Standalone mode): card stays visible, button disabled, Pengaturan shortcut works
        composeRule.runOnUiThread {
            settingsState.value = UserSettings(dataSourceMode = DataSourceMode.STANDALONE_YAHOO)
            museState.value = MuseSendUiState.Unavailable(
                message = "Mode Standalone aktif. Hubungkan Server SahamBot untuk kirim ke Muse.",
                requiresServerSetup = true
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("muse_send_card").assertIsDisplayed()
        composeRule.onNodeWithTag("kirim_ke_muse_button")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertTextContains("Kirim ke Muse")
        composeRule.onNodeWithTag("muse_send_status_text")
            .assertIsDisplayed()
            .assertTextContains("Mode Standalone aktif", substring = true)
        composeRule.onNodeWithTag("muse_send_settings_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Pengaturan")
            .performClick()
        assertEquals(1, openSettingsClicks)

        // 5. Error state: retry button enabled + error message shown
        composeRule.runOnUiThread {
            settingsState.value = UserSettings(
                dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
                baseUrl = "https://sahambot.example.com"
            )
            museState.value = MuseSendUiState.Error(message = "Server timeout — coba kirim ulang")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("muse_send_status_text")
            .assertIsDisplayed()
            .assertTextContains("Server timeout — coba kirim ulang", substring = true)
        composeRule.onNodeWithTag("kirim_ke_muse_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Kirim ke Muse")
            .performClick()
        assertEquals(2, sendClicks)
    }
}
