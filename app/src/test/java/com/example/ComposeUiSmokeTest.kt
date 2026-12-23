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
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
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
import com.example.data.remote.MlShadowRankingItemDto
import com.example.data.remote.MlV3ReadinessDto
import com.example.data.remote.MlV3WarehouseCoverageDto
import com.example.data.remote.PostFreezeCheckDto
import com.example.data.remote.PostFreezeReadinessResponseDto
import com.example.data.local.PortfolioPositionEntity
import com.example.data.remote.CandleDto
import com.example.data.remote.CekDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.LevelsDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.ScreenerResponse
import com.example.data.remote.StockbitBandarDto
import com.example.data.remote.StockbitBrokerRowDto
import com.example.data.remote.StockbitEnrichmentDto
import com.example.data.remote.StockbitKeystatsDto
import com.example.data.remote.StockbitOrderbookDto
import com.example.data.remote.StockbitStatusDto
import com.example.data.remote.TripleBarrierForecastDto
import com.example.domain.AssistantAction
import com.example.domain.AssistantOverlayWarning
import com.example.domain.AssistantStockDirective
import com.example.domain.BandarOverlayResult
import com.example.domain.BandarTrendLabel
import com.example.domain.CalendarEventSeverity
import com.example.domain.CalendarRiskFlag
import com.example.domain.CalibrationConfidenceTier
import com.example.domain.PreTradeGuardWarning
import com.example.domain.PreTradePortfolioGuardResult
import com.example.domain.SetupCalibrationBucket
import com.example.domain.SetupCalibrationReport
import com.example.domain.DataAvailabilityStatus
import com.example.domain.EventCalendarRiskResult
import com.example.domain.ForensicGrade
import com.example.domain.ForensicMetricStatus
import com.example.domain.ForensicPillarCheck
import com.example.domain.ForensicQualityReport
import com.example.domain.DailyActionItem
import com.example.domain.DailyActionPlan
import com.example.domain.IdxIcSector
import com.example.domain.IdxMarketHours
import com.example.domain.InverseVolAllocation
import com.example.domain.SectorRegimeLabel
import com.example.domain.SectorRegimeSummary
import com.example.domain.TacticalCandidate
import com.example.domain.TacticalEvaluationSummary
import com.example.ui.components.BuyPackageSubTab
import com.example.ui.components.ExperienceModeSwitchStrip
import com.example.ui.components.PostFreezeReadinessCard
import com.example.ui.components.TerminalTopBar
import com.example.ui.components.FourPanelProChart
import com.example.ui.components.StockbitBandarCard
import com.example.ui.screens.MarketOverviewScreen
import com.example.ui.screens.PortfolioSubTab
import com.example.ui.screens.PortfolioTrackerScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.ResearchHubScreen
import com.example.ui.screens.ScreenerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StockDetailScreen
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.SahamBotTheme
import com.example.ui.viewmodel.DetailUiState
import com.example.ui.viewmodel.MuseSendUiState
import com.example.ui.viewmodel.PortfolioSummary
import com.example.ui.viewmodel.ScreenerUiState
import com.example.ui.viewmodel.SettingsUiState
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

        // Expand Ringkasan Eksekusi Bulanan card in Positions/Journal view (collapsed by default)
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("portfolio_monthly_summary_collapsible_header"))
        composeRule.onNodeWithTag("portfolio_monthly_summary_collapsible_header").performClick()
        composeRule.waitForIdle()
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
                    onSendToMuse = { sendClicks += 1 },
                    initialShowFullAnalysis = true
                )
            }
        }

        // Expand collapsible Muse send card
        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("detail_muse_collapsible_header"))
        composeRule.onNodeWithTag("detail_summary_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_muse_collapsible_header").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("muse_send_card"))
        composeRule.onNodeWithTag("muse_send_card").assertIsDisplayed()

        // 1. Ready state: enabled button triggers callback (scroll past BottomCenter sticky bar)
        composeRule.onNodeWithTag("detail_summary_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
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

    @Test
    fun `screener screen renders smart zero layak risk-off explanation with tactical candidates disclaimer and quick jump`() {
        var openedTicker: String? = null
        val regimeVeto = "Regime IHSG BEARISH: mode defensif, tahan beli agresif"

        val bbcaWait = ScreenerItemDto(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            isSyariah = false,
            price = 9750.0,
            changePercent = 1.56,
            verdict = "WAIT",
            powerScore = 54,
            rawPower = 78,
            vetoCapped = true,
            vetoReasons = listOf(regimeVeto),
            entryPrice = 9700.0,
            stopLoss = 9450.0,
            takeProfit1 = 10300.0,
            rsIhsg20d = 6.2,
            netRiskReward = 2.1
        )
        val brisWait = ScreenerItemDto(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk.",
            sector = "Financials",
            isSyariah = true,
            price = 2980.0,
            changePercent = 2.05,
            verdict = "WAIT",
            powerScore = 52,
            rawPower = 71,
            vetoCapped = true,
            vetoReasons = listOf(regimeVeto),
            entryPrice = 2950.0,
            stopLoss = 2860.0,
            takeProfit1 = 3200.0,
            rsIhsg20d = 4.1,
            netRiskReward = 1.9
        )
        val tlkmNearValid = ScreenerItemDto(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk.",
            sector = "Infrastructure",
            isSyariah = true,
            price = 3240.0,
            changePercent = 0.62,
            verdict = "WAIT",
            powerScore = 50,
            rawPower = 62,
            vetoCapped = true,
            vetoReasons = listOf(regimeVeto),
            entryPrice = 3200.0,
            stopLoss = 3080.0,
            takeProfit1 = 3500.0,
            rsIhsg20d = 1.4,
            netRiskReward = 1.8
        )
        val asiiFar = ScreenerItemDto(
            ticker = "ASII",
            name = "Astra International Tbk.",
            sector = "Industrials",
            isSyariah = true,
            price = 5200.0,
            changePercent = -0.95,
            verdict = "WAIT",
            powerScore = 44,
            rawPower = 55,
            vetoCapped = true,
            vetoReasons = listOf(regimeVeto),
            entryPrice = 4500.0,
            stopLoss = 4350.0,
            takeProfit1 = 5400.0,
            rsIhsg20d = -1.2,
            netRiskReward = 1.3
        )
        val allItems = listOf(bbcaWait, brisWait, tlkmNearValid, asiiFar)

        val tacticalSummary = TacticalEvaluationSummary(
            isRiskOffRegime = true,
            regimeStatus = "BEARISH",
            regimeLabel = "RISK-OFF",
            regimeExposureScale = 0.25,
            primaryRegimeVetoReason = regimeVeto,
            totalUniverseCount = allItems.size,
            regularBuyCount = 0,
            regimeVetoedHighPowerCount = 4,
            regimeOnlyVetoedHighPowerCount = 2,
            candidates = listOf(
                TacticalCandidate(
                    item = bbcaWait,
                    recommendedLotScale = 0.35,
                    lotScaleLabel = "35% LOT",
                    tightStopLossNote = "SL ketat Rp 9.450 (-3.1%)",
                    regimeVetoReason = regimeVeto,
                    effectiveRawPower = 78,
                    rsIhsg20d = 6.2
                ),
                TacticalCandidate(
                    item = brisWait,
                    recommendedLotScale = 0.25,
                    lotScaleLabel = "25% LOT",
                    tightStopLossNote = "SL ketat Rp 2.860 (-4.0%)",
                    regimeVetoReason = regimeVeto,
                    effectiveRawPower = 71,
                    rsIhsg20d = 4.1
                )
            )
        )

        val riskOffRegime = RegimeResponse(
            status = "BEARISH",
            label = "RISK-OFF",
            exposureScale = 0.25,
            close = 6850.0,
            sma50 = 7120.0,
            sma200 = 7200.0,
            gapPct = -3.8,
            asOf = "2026-12-08",
            reason = regimeVeto
        )

        composeRule.setContent {
            SahamBotTheme {
                var verdictFilter by remember { mutableStateOf("LAYAK") }
                var searchQuery by remember { mutableStateOf("") }
                val filteredItems = when (verdictFilter) {
                    "LAYAK" -> emptyList()
                    "TACTICAL" -> listOf(bbcaWait, brisWait)
                    else -> allItems
                }
                ScreenerScreen(
                    uiState = ScreenerUiState(
                        syariahOnly = false,
                        verdictFilter = verdictFilter,
                        searchQuery = searchQuery,
                        regimeState = UiLoadState.Ready(data = riskOffRegime),
                        screenerState = UiLoadState.Ready(
                            data = ScreenerResponse(
                                updatedAt = "2026-12-08 14:00 WIB",
                                regime = "BEARISH",
                                items = allItems
                            )
                        ),
                        sortedItems = filteredItems,
                        universeCount = allItems.size,
                        tacticalSummary = tacticalSummary
                    ),
                    selectedTicker = null,
                    watchlistedTickers = emptySet(),
                    onRefreshAll = {},
                    onToggleSyariah = {},
                    onSelectVerdict = { verdictFilter = it },
                    onQueryChanged = { searchQuery = it },
                    onSelectSort = {},
                    onOpenTicker = { openedTicker = it },
                    onToggleWatchlist = {},
                    onAnalyzeScreenerWithAi = {},
                    onOpenSettings = {}
                )
            }
        }

        // Non-0/0 universe counter must display 0/4 emiten
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_emiten_count"))
        composeRule.onNodeWithTag("screener_emiten_count")
            .assertIsDisplayed()
            .assertTextContains("0/4 emiten")

        // Smart '0 Layak' Risk-Off header card + server veto reason + count
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("smart_zero_layak_risk_off_card"))
        composeRule.onNodeWithTag("smart_zero_layak_risk_off_card").assertIsDisplayed()
        composeRule.onNodeWithText("0 Sinyal Layak — Mode Defensif IHSG").assertIsDisplayed()
        composeRule.onNodeWithText(regimeVeto).assertIsDisplayed()
        composeRule.onNodeWithText("4 saham ber-RawPower ≥65 tertahan veto rezim IHSG").assertIsDisplayed()

        // Tactical candidates section: disclaimer + amber badge + preserved WAIT verdict + click
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("tactical_candidates_section"))
        composeRule.onNodeWithTag("tactical_disclaimer_banner")
            .assertIsDisplayed()
            .assertTextContains(TacticalEvaluationSummary.DEFAULT_DISCLAIMER, substring = true)
        composeRule.onNodeWithTag("tactical_card_BBCA")
            .assertIsDisplayed()
            .assertTextContains("TAKTIS · 25-50% LOT", substring = true)
            .assertTextContains("35% LOT", substring = true)
            .assertTextContains("Verdict Asli: WAIT", substring = true)
            .assertTextContains("RawPower 78", substring = true)
            .assertTextContains("SL ketat Rp 9.450 (-3.1%)", substring = true)
            .performClick()
        assertEquals("BBCA", openedTicker)

        // Quick jump CTA switches to Hampir Valid <=3% & clears LAYAK to ALL
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("zero_layak_jump_near_valid"))
        composeRule.onNodeWithTag("zero_layak_jump_near_valid")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_emiten_count"))
        composeRule.onNodeWithTag("screener_emiten_count")
            .assertIsDisplayed()
            .assertTextContains("3/4 emiten")
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_card_TLKM"))
        composeRule.onNodeWithTag("screener_card_TLKM").assertIsDisplayed()
    }

    @Test
    fun `screener screen resolves layak and hampir valid filter conflict without 0 of 0 counter`() {
        val bbcaBuy = ScreenerItemDto(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            isSyariah = false,
            price = 9800.0,
            changePercent = 1.25,
            verdict = "BUY",
            powerScore = 76,
            rawPower = 76,
            entryPrice = 9750.0,
            rsIhsg20d = 5.4
        )
        val tlkmNear = ScreenerItemDto(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk.",
            isSyariah = true,
            price = 3240.0,
            changePercent = 0.50,
            verdict = "WAIT",
            powerScore = 58,
            rawPower = 62,
            entryPrice = 3200.0,
            rsIhsg20d = 1.2
        )
        val asiiFar = ScreenerItemDto(
            ticker = "ASII",
            name = "Astra International Tbk.",
            isSyariah = true,
            price = 5200.0,
            changePercent = -0.80,
            verdict = "WAIT",
            powerScore = 48,
            rawPower = 48,
            entryPrice = 4500.0,
            rsIhsg20d = -2.1
        )
        val allItems = listOf(bbcaBuy, tlkmNear, asiiFar)

        composeRule.setContent {
            SahamBotTheme {
                var verdictFilter by remember { mutableStateOf("ALL") }
                val filtered = when (verdictFilter) {
                    "LAYAK" -> allItems.filter { it.verdict == "BUY" }
                    "TUNGGU" -> allItems.filter { it.verdict == "WAIT" }
                    else -> allItems
                }
                ScreenerScreen(
                    uiState = ScreenerUiState(
                        syariahOnly = false,
                        verdictFilter = verdictFilter,
                        screenerState = UiLoadState.Ready(
                            data = ScreenerResponse(
                                updatedAt = "2026-12-08 14:05 WIB",
                                regime = "RISK_ON",
                                items = allItems
                            )
                        ),
                        sortedItems = filtered,
                        universeCount = allItems.size
                    ),
                    selectedTicker = null,
                    watchlistedTickers = emptySet(),
                    onRefreshAll = {},
                    onToggleSyariah = {},
                    onSelectVerdict = { verdictFilter = it },
                    onQueryChanged = {},
                    onSelectSort = {},
                    onOpenTicker = {},
                    onToggleWatchlist = {},
                    onAnalyzeScreenerWithAi = {},
                    onOpenSettings = {}
                )
            }
        }

        // 1. Activate Hampir Valid <=3% -> shows TLKM (1/3 emiten)
        composeRule.onNodeWithTag("screener_filter_row")
            .performScrollToNode(hasTestTag("filter_near_valid"))
        composeRule.onNodeWithTag("filter_near_valid").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_emiten_count"))
        composeRule.onNodeWithTag("screener_emiten_count")
            .assertIsDisplayed()
            .assertTextContains("1/3 emiten")
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_card_TLKM"))
        composeRule.onNodeWithTag("screener_card_TLKM").assertIsDisplayed()

        // 2. Tap Layak -> must clear nearValidOnly so BBCA shows (1/3 emiten, not 0/0)
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_filter_row"))
        composeRule.onNodeWithTag("screener_filter_row")
            .performScrollToNode(hasTestTag("verdict_filter_layak"))
        composeRule.onNodeWithTag("verdict_filter_layak").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_emiten_count"))
        composeRule.onNodeWithTag("screener_emiten_count")
            .assertIsDisplayed()
            .assertTextContains("1/3 emiten")
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_card_BBCA"))
        composeRule.onNodeWithTag("screener_card_BBCA").assertIsDisplayed()

        // 3. Tap Hampir Valid <=3% again -> must clear LAYAK back to ALL so TLKM shows (1/3 emiten)
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_filter_row"))
        composeRule.onNodeWithTag("screener_filter_row")
            .performScrollToNode(hasTestTag("filter_near_valid"))
        composeRule.onNodeWithTag("filter_near_valid").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_emiten_count"))
        composeRule.onNodeWithTag("screener_emiten_count")
            .assertIsDisplayed()
            .assertTextContains("1/3 emiten")
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_card_TLKM"))
        composeRule.onNodeWithTag("screener_card_TLKM").assertIsDisplayed()
    }

    @Test
    fun `screener screen empty state reset filter button is visible and clickable`() {
        val sampleItems = listOf(
            ScreenerItemDto(
                ticker = "BBCA",
                name = "Bank Central Asia Tbk.",
                price = 9800.0,
                verdict = "BUY",
                powerScore = 76
            )
        )
        var lastQuery = "ZZZZ"
        var lastVerdict = "LAYAK"

        composeRule.setContent {
            SahamBotTheme {
                var query by remember { mutableStateOf(lastQuery) }
                var verdict by remember { mutableStateOf(lastVerdict) }
                ScreenerScreen(
                    uiState = ScreenerUiState(
                        syariahOnly = false,
                        verdictFilter = verdict,
                        searchQuery = query,
                        screenerState = UiLoadState.Ready(
                            data = ScreenerResponse(
                                updatedAt = "2026-12-08 14:10 WIB",
                                items = sampleItems
                            )
                        ),
                        sortedItems = if (query.isBlank() && verdict == "ALL") sampleItems else emptyList(),
                        universeCount = sampleItems.size
                    ),
                    selectedTicker = null,
                    watchlistedTickers = emptySet(),
                    onRefreshAll = {},
                    onToggleSyariah = {},
                    onSelectVerdict = {
                        verdict = it
                        lastVerdict = it
                    },
                    onQueryChanged = {
                        query = it
                        lastQuery = it
                    },
                    onSelectSort = {},
                    onOpenTicker = {},
                    onToggleWatchlist = {},
                    onAnalyzeScreenerWithAi = {},
                    onOpenSettings = {}
                )
            }
        }

        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_reset_filter_button"))
        composeRule.onNodeWithTag("screener_reset_filter_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Reset Filter")
            .performClick()
        composeRule.waitForIdle()

        assertEquals("", lastQuery)
        assertEquals("ALL", lastVerdict)
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_card_BBCA"))
        composeRule.onNodeWithTag("screener_card_BBCA").assertIsDisplayed()
    }
    @Test
    fun `stock detail screen renders detail tactical banner when tacticalCandidate is provided`() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            asOf = "2026-12-08",
            price = 9800.0,
            changePercent = 1.25,
            cek = CekDto(verdict = "WAIT", points = 6),
            levels = LevelsDto(
                entryPullbackMa20 = 9750.0,
                sl1xAtr = 9450.0,
                tp1 = 10350.0,
                netRiskRewardRatio = 2.0
            )
        )
        val tacticalCandidate = TacticalCandidate(
            item = ScreenerItemDto(
                ticker = "BBCA",
                name = "Bank Central Asia Tbk.",
                isSyariah = false,
                price = 9800.0,
                changePercent = 1.25,
                verdict = "WAIT",
                powerScore = 52,
                rawPower = 78,
                rsIhsg20d = 6.4
            ),
            recommendedLotScale = 0.35,
            lotScaleLabel = "35% LOT",
            tightStopLossNote = "SL ketat Rp 9.450 (-3.1%)",
            regimeVetoReason = "Regime IHSG BEARISH / defensif (tahan beli)",
            effectiveRawPower = 78,
            rsIhsg20d = 6.4
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BBCA",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true,
                    tacticalCandidate = tacticalCandidate
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("detail_tactical_banner"))
        composeRule.onNodeWithTag("detail_tactical_banner")
            .assertIsDisplayed()
            .assertTextContains("Kandidat Taktis (Risk-Off)", substring = true)
            .assertTextContains("TAKTIS · 35% LOT", substring = true)
            .assertTextContains("Verdict Asli: WAIT", substring = true)
            .assertTextContains("RawPower 78", substring = true)
            .assertTextContains("RS20D +6.40%", substring = true)
            .assertTextContains("SL ketat Rp 9.450 (-3.1%)", substring = true)
            .assertTextContains("Bukan sinyal BUY reguler", substring = true)
    }

    @Test
    fun `stock detail screen omits detail tactical banner when tacticalCandidate is null`() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            asOf = "2026-12-08",
            price = 9800.0,
            changePercent = 1.25,
            cek = CekDto(verdict = "BUY", points = 8)
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BBCA",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_tactical_banner").assertDoesNotExist()
    }

    @Test
    fun `settings screen renders layak signal alarm and live background monitor controls with callbacks`() {
        val alarmToggles = mutableListOf<Boolean>()
        val insistentToggles = mutableListOf<Boolean>()
        val tacticalToggles = mutableListOf<Boolean>()
        val liveMonitorToggles = mutableListOf<Boolean>()
        var testAlarmClicks = 0

        composeRule.setContent {
            SahamBotTheme {
                var uiState by remember {
                    mutableStateOf(
                        SettingsUiState(
                            layakAlarmEnabled = true,
                            layakAlarmInsistent = true,
                            layakAlarmIncludeTactical = false,
                            liveMonitorServiceEnabled = false
                        )
                    )
                }
                SettingsScreen(
                    uiState = uiState,
                    onThemeModeSelected = {},
                    onDataSourceModeSelected = {},
                    onBaseUrlChanged = {},
                    onApiKeyChanged = {},
                    onCapitalChanged = {},
                    onRiskPctChanged = {},
                    onSyariahDefaultChanged = {},
                    onTradingProfileSelected = {},
                    onTestConnection = {},
                    onSaveSettings = {},
                    onClearCaches = {},
                    onLayakAlarmEnabledChanged = { next ->
                        alarmToggles += next
                        uiState = uiState.copy(layakAlarmEnabled = next)
                    },
                    onLayakAlarmInsistentChanged = { next ->
                        insistentToggles += next
                        uiState = uiState.copy(layakAlarmInsistent = next)
                    },
                    onLayakAlarmIncludeTacticalChanged = { next ->
                        tacticalToggles += next
                        uiState = uiState.copy(layakAlarmIncludeTactical = next)
                    },
                    onLiveMonitorServiceEnabledChanged = { next ->
                        liveMonitorToggles += next
                        uiState = uiState.copy(liveMonitorServiceEnabled = next)
                    },
                    onTestLayakAlarm = { testAlarmClicks += 1 }
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_group_notif_privacy"))
        composeRule.onNodeWithTag("settings_group_notif_privacy").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_layak_alarm_card"))
        composeRule.onNodeWithTag("settings_layak_alarm_card").assertIsDisplayed()
        composeRule.onNodeWithText("Alarm Sinyal & Pantau Latar Belakang").assertIsDisplayed()

        // Verify all 4 switches and their callbacks
        composeRule.onNodeWithTag("settings_layak_alarm_switch").performClick()
        composeRule.onNodeWithTag("settings_layak_alarm_insistent_switch").performClick()
        composeRule.onNodeWithTag("settings_layak_alarm_tactical_switch").performClick()
        composeRule.onNodeWithTag("settings_live_monitor_switch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(false), alarmToggles)
        assertEquals(listOf(false), insistentToggles)
        assertEquals(listOf(true), tacticalToggles)
        assertEquals(listOf(true), liveMonitorToggles)

        // Verify Test Alarm button & Battery/Channel shortcut buttons
        composeRule.onNodeWithTag("settings_test_layak_alarm_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Tes Bunyi Alarm")
            .performClick()
        assertEquals(1, testAlarmClicks)

        composeRule.onNodeWithTag("settings_battery_unrestricted_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Baterai Tanpa Pembatasan")
        composeRule.onNodeWithTag("settings_alarm_channel_sound_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Suara Channel Alarm")
    }

    @Test
    fun `stock detail screen renders personal assistant directive card with badge steps and reasons`() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            asOf = "2026-12-08",
            price = 9800.0,
            changePercent = 1.25,
            cek = CekDto(verdict = "BUY", points = 8)
        )
        val directive = AssistantStockDirective(
            ticker = "BBCA",
            action = AssistantAction.BELI,
            hasOpenPosition = false,
            headline = "Peluang beli valid sesuai profil risiko 1%",
            actionSteps = listOf(
                "Beli 5 lot di sekitar Rp 9.800",
                "Pasang Stop Loss disiplin di Rp 9.450"
            ),
            reasons = listOf(
                "Verdict BUY dengan skor kuat",
                "Risk/Reward bersih > 2.0x"
            ),
            recommendedLots = 5,
            entryPriceIdr = 9800.0,
            stopLossIdr = 9450.0,
            takeProfit1Idr = 10500.0,
            originalVerdict = "BUY"
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BBCA",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true,
                    assistantDirective = directive
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("assistant_directive_card"))
        composeRule.onNodeWithTag("assistant_directive_card").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_directive_badge")
            .assertIsDisplayed()
            .assertTextContains("BELI")
        composeRule.onNodeWithText("Ringkasan Keputusan").assertIsDisplayed()
        composeRule.onNodeWithText("Peluang beli valid sesuai profil risiko 1%").assertIsDisplayed()
        composeRule.onNodeWithText("Lot 5").assertIsDisplayed()
        composeRule.onNodeWithText("1. Beli 5 lot di sekitar Rp 9.800").assertIsDisplayed()
        composeRule.onNodeWithText("• Verdict BUY dengan skor kuat").assertIsDisplayed()
    }

    @Test
    fun `stock detail screen omits personal assistant directive card when assistantDirective is null`() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            asOf = "2026-12-08",
            price = 9800.0,
            changePercent = 1.25,
            cek = CekDto(verdict = "WAIT", points = 5)
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BBCA",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_directive_card").assertDoesNotExist()
    }

    @Test
    fun `market overview screen renders daily action plan card and opens ticker on row click`() {
        val clickedTickers = mutableListOf<String>()
        val plan = DailyActionPlan(
            regimeLabel = "RISK-ON",
            isRiskOff = false,
            summaryHeadline = "1 aksi portofolio mendesak & 1 peluang beli teratas",
            portfolioActions = listOf(
                DailyActionItem(
                    ticker = "TLKM",
                    name = "Telkom Indonesia Tbk.",
                    action = AssistantAction.JUAL_CUT_LOSS,
                    headline = "Harga menyentuh Stop Loss — eksekusi cut loss",
                    detailLine = "Posisi 10 lot • SL Rp 3.000",
                    priority = 1,
                    unrealizedPnlPct = -4.2
                )
            ),
            buyOpportunities = listOf(
                DailyActionItem(
                    ticker = "BBCA",
                    name = "Bank Central Asia Tbk.",
                    action = AssistantAction.BELI,
                    headline = "Sinyal BUY teratas dengan R/R kuat",
                    detailLine = "PowerScore 84 • R/R 2.3x",
                    priority = 4,
                    powerScore = 84
                )
            ),
            heldPositionsCount = 1
        )

        composeRule.setContent {
            SahamBotTheme {
                MarketOverviewScreen(
                    experienceMode = ExperienceMode.PRO,
                    activeCapitalIdr = 10_000_000.0,
                    regime = null,
                    breadth = null,
                    sectorRotation = emptyList(),
                    macroNews = null,
                    isLoadingMacroNews = false,
                    dividends = emptyList(),
                    onSelectCapitalPreset = {},
                    onRefreshMarket = {},
                    onRefreshMacroNews = {},
                    onOpenTicker = { clickedTickers += it },
                    onNavigateTab = {},
                    dailyActionPlan = plan
                )
            }
        }

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("daily_action_plan_card"))
        composeRule.onNodeWithTag("daily_action_plan_card").assertIsDisplayed()
        composeRule.onNodeWithText("Rencana Aksi Hari Ini").assertIsDisplayed()
        composeRule.onNodeWithTag("daily_action_item_TLKM").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("daily_action_item_BBCA").assertIsDisplayed().performClick()
        assertEquals(listOf("TLKM", "BBCA"), clickedTickers)
    }

    @Test
    fun `market overview screen renders calm empty state when daily action plan has no actions`() {
        composeRule.setContent {
            SahamBotTheme {
                MarketOverviewScreen(
                    experienceMode = ExperienceMode.PRO,
                    activeCapitalIdr = 10_000_000.0,
                    regime = null,
                    breadth = null,
                    sectorRotation = emptyList(),
                    macroNews = null,
                    isLoadingMacroNews = false,
                    dividends = emptyList(),
                    onSelectCapitalPreset = {},
                    onRefreshMarket = {},
                    onRefreshMacroNews = {},
                    onOpenTicker = {},
                    onNavigateTab = {},
                    dailyActionPlan = DailyActionPlan.EMPTY
                )
            }
        }

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("daily_action_plan_card"))
        composeRule.onNodeWithTag("daily_action_plan_card").assertIsDisplayed()
        composeRule.onNodeWithText("Rencana Aksi Hari Ini").assertIsDisplayed()
        composeRule.onNodeWithText("Belum ada aksi mendesak hari ini.").assertIsDisplayed()
    }

    @Test
    fun `stock detail screen renders forensic quality card with completeness grade checklist valuation and bandar trend chip`() {
        val sampleDetail = StockDetailResponse(
            ticker = "ASII",
            name = "Astra International Tbk.",
            sector = "Industrials",
            board = "Main",
            isSyariah = true,
            asOf = "2026-12-09",
            price = 5200.0,
            changePercent = 1.4,
            cek = CekDto(verdict = "BUY", points = 8)
        )
        val report = ForensicQualityReport(
            ticker = "ASII",
            sector = "Industrials",
            isFinancialSector = false,
            dataStatus = DataAvailabilityStatus.COMPLETE,
            availableMetricsCount = 5,
            totalMetricsCount = 5,
            grade = ForensicGrade.A,
            scorePct = 88,
            checks = listOf(
                ForensicPillarCheck("ocf_ni", "OCF / Laba Bersih", "1.12x", ForensicMetricStatus.HEALTHY, "Arus kas operasi mengonfirmasi laba."),
                ForensicPillarCheck("fcf", "Free Cash Flow", "Rp 18,4 T", ForensicMetricStatus.HEALTHY, "FCF positif & sehat."),
                ForensicPillarCheck("payout", "Payout Sustainability", "48%", ForensicMetricStatus.HEALTHY, "Dividen tertutup FCF."),
                ForensicPillarCheck("debt", "Debt Service", "IC 7.2x", ForensicMetricStatus.HEALTHY, "Beban bunga sangat aman."),
                ForensicPillarCheck("valuation", "Valuasi Relatif Sektor", "PER 6.8x", ForensicMetricStatus.HEALTHY, "Diskon 28% di bawah median sektor.")
            ),
            redFlags = emptyList(),
            positives = listOf("Arus kas kuat"),
            per = 6.8,
            pbv = 1.05,
            sectorMedianPer = 9.5,
            sectorMedianPbv = 1.45,
            relativePerDiscountPct = -28.0,
            relativePbvDiscountPct = -27.5,
            completenessLabel = "5/5 metrik tersedia",
            explanation = "Kualitas kas dan valuasi relatif sektor sangat solid."
        )
        val bandar = BandarOverlayResult(
            dataStatus = DataAvailabilityStatus.COMPLETE,
            trendLabel = BandarTrendLabel.AKUMULASI_KONSISTEN,
            sessionsAvailable = 5,
            daysRequested = 5,
            accSessionsCount = 4,
            distSessionsCount = 1,
            cumulativeNetForeignIdr = 42_000_000_000.0,
            top3ConsistencyPct = 72.0,
            statusBadgeText = "Akumulasi Konsisten (4/5)",
            explanation = "Broker top konsisten akumulasi dalam 4 dari 5 sesi terakhir."
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "ASII",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true,
                    bandarOverlay = bandar,
                    forensicReport = report
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("detail_forensic_collapsible_header"))
        composeRule.onNodeWithTag("detail_summary_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_forensic_collapsible_header").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("detail_forensic_quality_card"))
        composeRule.onNodeWithTag("detail_forensic_quality_card").assertIsDisplayed()
        composeRule.onNodeWithText("Kualitas & Forensik Fundamental").assertIsDisplayed()
        composeRule.onNodeWithText("Data: Lengkap").assertIsDisplayed()
        composeRule.onNodeWithText("Grade A • 88%").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_bandar_trend_chip").assertIsDisplayed()
        composeRule.onNodeWithText("OCF / Laba Bersih").assertIsDisplayed()
        composeRule.onNodeWithText("PER vs Median Sektor").assertIsDisplayed()
    }

    @Test
    fun `stock detail screen renders ordered overlay warnings with shadow mode badge inside personal assistant card`() {
        val sampleDetail = StockDetailResponse(
            ticker = "FREN",
            name = "Smartfren Telecom Tbk.",
            sector = "Infrastructures",
            board = "Watchlist",
            isSyariah = false,
            asOf = "2026-12-09",
            price = 52.0,
            changePercent = -3.7,
            cek = CekDto(verdict = "WAIT", points = 4)
        )
        val directive = AssistantStockDirective(
            ticker = "FREN",
            action = AssistantAction.TAHAN_TUNGGU,
            hasOpenPosition = false,
            headline = "Tunggu konfirmasi sebelum entry",
            actionSteps = listOf("Pantau likuiditas dan distribusi broker"),
            reasons = listOf("Verdict v1 masih WAIT"),
            originalVerdict = "WAIT",
            overlayWarnings = listOf(
                AssistantOverlayWarning(
                    level = 1,
                    severity = "CRITICAL",
                    category = "LIQUIDITY",
                    title = "Tidak Layak Ditradingkan",
                    explanation = "ADTV 20D di bawah Rp 2M dan berada di papan FCA/PPK."
                ),
                AssistantOverlayWarning(
                    level = 3,
                    severity = "HIGH",
                    category = "BANDAR",
                    title = "Distribusi Berat 5 Sesi",
                    explanation = "Broker top mengalami distribusi 4/5 sesi terakhir dengan net foreign negatif."
                )
            ),
            overlayShadowMode = true
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "FREN",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true,
                    assistantDirective = directive
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("assistant_directive_details_toggle"))
        composeRule.onNodeWithTag("detail_summary_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_directive_details_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_overlay_warnings_section").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_overlay_shadow_badge")
            .assertIsDisplayed()
            .assertTextContains("Shadow Mode", substring = true)
        composeRule.onNodeWithText("Tidak Layak Ditradingkan").assertIsDisplayed()
        composeRule.onNodeWithText("ADTV 20D di bawah Rp 2M dan berada di papan FCA/PPK.").assertExists()
        composeRule.onNodeWithText("Distribusi Berat 5 Sesi").assertExists()
    }

    @Test
    fun `settings screen renders overlay analysis and shadow mode kill-switch card with callbacks`() {
        val bandarEvents = mutableListOf<Boolean>()
        val forensicEvents = mutableListOf<Boolean>()
        val liquidityEvents = mutableListOf<Boolean>()
        val shadowEvents = mutableListOf<Boolean>()

        composeRule.setContent {
            SahamBotTheme {
                var uiState by remember {
                    mutableStateOf(
                        SettingsUiState(
                            overlayBandarEnabled = true,
                            overlayForensicEnabled = true,
                            experienceMode = ExperienceMode.PRO,
                            overlayLiquidityEnabled = true,
                            overlayShadowMode = true
                        )
                    )
                }
                SettingsScreen(
                    uiState = uiState,
                    onThemeModeSelected = {},
                    onDataSourceModeSelected = {},
                    onBaseUrlChanged = {},
                    onApiKeyChanged = {},
                    onCapitalChanged = {},
                    onRiskPctChanged = {},
                    onSyariahDefaultChanged = {},
                    onTradingProfileSelected = {},
                    onTestConnection = {},
                    onSaveSettings = {},
                    onClearCaches = {},
                    onOverlayBandarChanged = { next ->
                        bandarEvents += next
                        uiState = uiState.copy(overlayBandarEnabled = next)
                    },
                    onOverlayForensicChanged = { next ->
                        forensicEvents += next
                        uiState = uiState.copy(overlayForensicEnabled = next)
                    },
                    onOverlayLiquidityChanged = { next ->
                        liquidityEvents += next
                        uiState = uiState.copy(overlayLiquidityEnabled = next)
                    },
                    onOverlayShadowModeChanged = { next ->
                        shadowEvents += next
                        uiState = uiState.copy(overlayShadowMode = next)
                    }
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_group_strategy"))
        composeRule.onNodeWithTag("settings_group_strategy").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_overlay_flags_card"))
        composeRule.onNodeWithTag("settings_overlay_flags_card").assertIsDisplayed()
        composeRule.onNodeWithText("Overlay Analisis & Shadow Mode (v23.1)").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_overlay_bandar_switch").performClick()
        composeRule.onNodeWithTag("settings_overlay_forensic_switch").performClick()
        composeRule.onNodeWithTag("settings_overlay_liquidity_switch").performClick()
        composeRule.onNodeWithTag("settings_overlay_shadow_switch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(false), bandarEvents)
        assertEquals(listOf(false), forensicEvents)
        assertEquals(listOf(false), liquidityEvents)
        assertEquals(listOf(false), shadowEvents)
    }

    @Test
    fun `market overview screen renders pure-market sector regime map with small sample note`() {
        val regimes = listOf(
            SectorRegimeSummary(
                sector = IdxIcSector.FINANCIALS,
                dataStatus = DataAvailabilityStatus.COMPLETE,
                regime = SectorRegimeLabel.AKUMULASI,
                stockCount = 8,
                minSampleRequired = 5,
                pctAboveMa20 = 75.0,
                pctRs20dPositive = 75.0,
                medianRs20d = 4.2,
                note = "Mayoritas emiten keuangan di atas MA20."
            ),
            SectorRegimeSummary(
                sector = IdxIcSector.TECHNOLOGY,
                dataStatus = DataAvailabilityStatus.PARTIAL,
                regime = SectorRegimeLabel.DISTRIBUSI,
                stockCount = 3,
                minSampleRequired = 5,
                pctAboveMa20 = 33.0,
                pctRs20dPositive = 33.0,
                medianRs20d = -5.1,
                note = "Sampel kecil di sektor teknologi."
            )
        )

        composeRule.setContent {
            SahamBotTheme {
                MarketOverviewScreen(
                    experienceMode = ExperienceMode.PRO,
                    activeCapitalIdr = 25_000_000.0,
                    regime = RegimeResponse(status = "RISK_ON", label = "RISK-ON", close = 7350.0, gapPct = 0.85),
                    breadth = null,
                    sectorRotation = emptyList(),
                    macroNews = null,
                    isLoadingMacroNews = false,
                    dividends = emptyList(),
                    onSelectCapitalPreset = {},
                    onRefreshMarket = {},
                    onRefreshMacroNews = {},
                    onOpenTicker = {},
                    onNavigateTab = {},
                    sectorRegimeList = regimes,
                    showSectorRegime = true
                )
            }
        }

        composeRule.onNodeWithTag("market_overview_list")
            .performScrollToNode(hasTestTag("market_sector_regime_collapsible_header"))
        composeRule.onNodeWithTag("market_sector_regime_collapsible_header").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("market_overview_list")
            .performScrollToNode(hasTestTag("market_sector_regime_card"))
        composeRule.onNodeWithTag("market_sector_regime_card").assertIsDisplayed()
        composeRule.onNodeWithText("Peta Regime Sektor IDX").assertIsDisplayed()
        composeRule.onNodeWithTag("sector_regime_badge_FINANCIALS")
            .assertTextContains("AKUMULASI", substring = true)
        composeRule.onNodeWithTag("sector_regime_badge_TECHNOLOGY")
            .assertTextContains("DISTRIBUSI", substring = true)
        composeRule.onNodeWithText(">MA20 75% • Med RS20D +4.2%", substring = true).assertExists()
        composeRule.onNodeWithText("Sampel kecil", substring = true).assertExists()
    }

    @Test
    fun `stock detail screen renders entry refinement section with chasing badge and relative strength`() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            asOf = "2026-12-09",
            price = 10450.0,
            changePercent = 2.1,
            cek = CekDto(verdict = "BUY", points = 8)
        )
        val directive = AssistantStockDirective(
            ticker = "BBCA",
            action = AssistantAction.BELI,
            hasOpenPosition = false,
            headline = "Tren kuat, hindari kejar harga terlalu jauh",
            actionSteps = listOf("Antre di zona pullback MA20–VWAP20"),
            reasons = listOf("Momentum relatif unggul vs IHSG dan sektor"),
            originalVerdict = "BUY",
            entryZoneLowIdr = 9800.0,
            entryZoneHighIdr = 10050.0,
            priceVsVwap20Pct = 6.4,
            isChasingWarning = true,
            structuralInvalidationIdr = 9550.0,
            entryRefinementNote = "Harga sudah >+5% di atas VWAP20 — tunggu pullback.",
            rs60dVsIhsgPct = 9.5,
            rs20dVsSectorPct = 3.2,
            overlayShadowMode = true
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BBCA",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true,
                    assistantDirective = directive
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("assistant_directive_details_toggle"))
        composeRule.onNodeWithTag("detail_summary_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_directive_details_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_entry_refinement_section").assertExists()
        composeRule.onNodeWithTag("assistant_chasing_badge")
            .assertTextContains("Chasing", substring = true)
        composeRule.onNodeWithText("Zona Entry (MA20–VWAP20)", substring = true).assertExists()
        composeRule.onNodeWithText("Invalidasi", substring = true).assertExists()
        composeRule.onNodeWithText("RS 60D vs IHSG +9.5%", substring = true).assertExists()
        composeRule.onNodeWithText("RS vs Sektor +3.2%", substring = true).assertExists()
    }

    @Test
    fun `stock detail screen renders event calendar wib card with countdown and corporate actions`() {
        val sampleDetail = StockDetailResponse(
            ticker = "TLKM",
            name = "Telkom Indonesia (Persero) Tbk.",
            sector = "Infrastructures",
            board = "Main",
            isSyariah = true,
            asOf = "2026-12-09",
            price = 3120.0,
            changePercent = 0.6,
            cek = CekDto(verdict = "BUY", points = 7)
        )
        val calendarRisk = EventCalendarRiskResult(
            dataStatus = DataAvailabilityStatus.COMPLETE,
            hasHighRiskEvent = true,
            hasCautionEvent = true,
            exDividendDateWib = "2026-12-11",
            exDividendTradingDays = 2,
            earningsDateWib = "2026-12-15",
            earningsTradingDays = 4,
            flags = listOf(
                CalendarRiskFlag(
                    type = "HMETD",
                    title = "Rencana Rights Issue (HMETD)",
                    dateWib = "2026-12-18",
                    tradingDaysDelta = 7,
                    severity = CalendarEventSeverity.HIGH,
                    explanation = "Potensi dilusi kepemilikan jika tidak menebus hak."
                )
            ),
            statusNote = "Countdown dihitung berdasarkan hari bursa BEI (WIB)."
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "TLKM",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true,
                    eventCalendarRisk = calendarRisk
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("detail_calendar_collapsible_header"))
        composeRule.onNodeWithTag("detail_summary_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_calendar_collapsible_header").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("detail_event_calendar_card"))
        composeRule.onNodeWithTag("detail_event_calendar_card").assertIsDisplayed()
        composeRule.onNodeWithText("Kalender & Aksi Korporasi (WIB)").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_event_calendar_status_badge")
            .assertTextContains("Data: Lengkap", substring = true)
        composeRule.onNodeWithText("Ex-Date Dividen: 2026-12-11 (H-2 hari bursa WIB)", substring = true).assertExists()
        composeRule.onNodeWithText("Rilis Laba: 2026-12-15 (H-4 hari bursa WIB)", substring = true).assertExists()
        composeRule.onNodeWithText("Rencana Rights Issue (HMETD)").assertExists()
    }

    @Test
    fun `portfolio tracker screen renders setup calibration and counterfactual readiness card`() {
        val calibrationReport = SetupCalibrationReport(
            totalTradesEvaluated = 55,
            buckets = listOf(
                SetupCalibrationBucket(
                    setupType = "LAYAK",
                    sampleCount = 32,
                    wins = 20,
                    rawWinRate = 0.625,
                    winRateShrunk = 0.569,
                    rawAvgR = 0.85,
                    expectedRShrunk = 0.58,
                    confidenceTier = CalibrationConfidenceTier.CALIBRATED,
                    canAdjustSizing = true,
                    statusLabel = "Terkalibrasi (N=32) — sizing adaptif aktif"
                ),
                SetupCalibrationBucket(
                    setupType = "TAKTIS",
                    sampleCount = 18,
                    wins = 9,
                    rawWinRate = 0.50,
                    winRateShrunk = 0.477,
                    rawAvgR = 0.30,
                    expectedRShrunk = 0.16,
                    confidenceTier = CalibrationConfidenceTier.LOW_CONFIDENCE,
                    canAdjustSizing = false,
                    statusLabel = "Keyakinan rendah (N=18/30) — dilarang memperbesar lot"
                ),
                SetupCalibrationBucket(
                    setupType = "MANUAL",
                    sampleCount = 5,
                    wins = 2,
                    rawWinRate = 0.40,
                    winRateShrunk = 0.45,
                    rawAvgR = -0.10,
                    expectedRShrunk = 0.0,
                    confidenceTier = CalibrationConfidenceTier.INSUFFICIENT_SAMPLE,
                    canAdjustSizing = false,
                    statusLabel = "Sampel belum cukup (5/15) — kalibrasi belum aktif"
                )
            ),
            counterfactualObservedN = 12,
            minCounterfactualN = 30,
            isEnforcementReady = false,
            counterfactualStatusLabel = "Shadow Mode (12/30 observasi counterfactual)"
        )

        composeRule.setContent {
            SahamBotTheme {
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
                    onOpenSettings = {},
                    setupCalibrationReport = calibrationReport
                )
            }
        }

        composeRule.onNodeWithTag("portfolio_positions_list")
            .performScrollToNode(hasTestTag("portfolio_setup_calibration_collapsible_header"))
        composeRule.onNodeWithTag("portfolio_setup_calibration_collapsible_header").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("portfolio_positions_list")
            .performScrollToNode(hasTestTag("portfolio_setup_calibration_card"))
        composeRule.onNodeWithTag("portfolio_setup_calibration_card").assertExists()
        composeRule.onNodeWithText("Kalibrasi Setup & Counterfactual (v23.3)").assertExists()
        composeRule.onNodeWithTag("portfolio_counterfactual_readiness_badge")
            .assertTextContains("12/30", substring = true)
        composeRule.onNodeWithTag("calibration_tier_badge_LAYAK")
            .assertTextContains("Terkalibrasi", substring = true)
        composeRule.onNodeWithTag("calibration_tier_badge_TAKTIS")
            .assertTextContains("Keyakinan Rendah", substring = true)
        composeRule.onNodeWithTag("calibration_tier_badge_MANUAL")
            .assertTextContains("Sampel Belum Cukup", substring = true)
        composeRule.onNodeWithText("Win Rate (Shrunk): 56.9%", substring = true).assertExists()
        composeRule.onNodeWithText("E[R]: +0.58R", substring = true).assertExists()
    }

    @Test
    fun `stock detail screen renders pre-trade portfolio guard and setup calibration section inside directive card`() {
        val sampleDetail = StockDetailResponse(
            ticker = "BMRI",
            name = "Bank Mandiri (Persero) Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            asOf = "2026-12-09",
            price = 6200.0,
            changePercent = 1.2,
            cek = CekDto(verdict = "BUY", points = 8)
        )
        val portfolioGuard = PreTradePortfolioGuardResult(
            candidateTicker = "BMRI",
            candidateSector = IdxIcSector.FINANCIALS,
            isRiskOff = false,
            betaLimit = 1.0,
            currentInvestedPct = 70.0,
            currentBetaExposure = 0.95,
            marginalDeltaBeta = 0.30,
            postTradeBetaExposure = 1.25,
            isBetaExposureBreached = true,
            maxPairwiseCorrelation = 0.82,
            correlatedTicker = "BBRI",
            isCorrelationWarning = true,
            currentSectorWeightPct = 30.0,
            postTradeSectorWeightPct = 45.0,
            isSectorCapBreached = true,
            warnings = listOf(
                PreTradeGuardWarning(
                    code = "BETA_EXPOSURE",
                    title = "Beta-Adjusted Exposure Melebihi Batas",
                    explanation = "Eksposur beta pasca-entry 1.25x melebihi batas 1.0x.",
                    severity = "HIGH"
                )
            ),
            summaryLine = "Beta 1.25x/1.0x • Korelasi 0.82 (BBRI) • Sektor Keuangan 45.0%"
        )
        val directive = AssistantStockDirective(
            ticker = "BMRI",
            action = AssistantAction.BELI,
            hasOpenPosition = false,
            headline = "Setup valid, perhatikan risiko konsentrasi portofolio",
            actionSteps = listOf("Pertimbangkan ukuran lot konservatif"),
            reasons = listOf("Struktur tren sehat"),
            originalVerdict = "BUY",
            overlayShadowMode = true,
            portfolioGuardSummary = portfolioGuard.summaryLine,
            setupCalibrationSummary = "LAYAK: N=32, Win Rate 56.9%, E[R] +0.58R (Terkalibrasi)",
            shadowModeAdvisoryNote = "Shadow Mode aktif — lot v1 dipertahankan sampai counterfactual >=30."
        )

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BMRI",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true,
                    assistantDirective = directive,
                    portfolioGuard = portfolioGuard
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("assistant_directive_details_toggle"))
        composeRule.onNodeWithTag("detail_summary_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_directive_details_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_portfolio_guard_section").assertExists()
        composeRule.onNodeWithTag("assistant_portfolio_guard_status_badge")
            .assertTextContains("Waspada Risiko", substring = true)
        composeRule.onNodeWithText("Beta-Adjusted Exposure: 1.25x / 1.0x", substring = true).assertExists()
        composeRule.onNodeWithText("Max Pairwise Correlation: 0.82 (BBRI)", substring = true).assertExists()
        composeRule.onNodeWithText("Post-Trade Sector Weight: 45.0%", substring = true).assertExists()
        composeRule.onNodeWithText("Kalibrasi Setup:", substring = true).assertExists()
    }

    @Test
    fun `settings screen renders portfolio risk guard toggle and shadow counterfactual readiness status`() {
        val portfolioRiskEvents = mutableListOf<Boolean>()

        composeRule.setContent {
            SahamBotTheme {
                var uiState by remember {
                    mutableStateOf(
                        SettingsUiState(
                            overlayPortfolioRiskEnabled = true,
                            experienceMode = ExperienceMode.PRO,
                            overlayShadowMode = true
                        )
                    )
                }
                SettingsScreen(
                    uiState = uiState,
                    onThemeModeSelected = {},
                    onDataSourceModeSelected = {},
                    onBaseUrlChanged = {},
                    onApiKeyChanged = {},
                    onCapitalChanged = {},
                    onRiskPctChanged = {},
                    onSyariahDefaultChanged = {},
                    onTradingProfileSelected = {},
                    onTestConnection = {},
                    onSaveSettings = {},
                    onClearCaches = {},
                    onOverlayPortfolioRiskChanged = { next ->
                        portfolioRiskEvents += next
                        uiState = uiState.copy(overlayPortfolioRiskEnabled = next)
                    },
                    counterfactualObservedN = 14,
                    counterfactualMinN = 30
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_group_strategy"))
        composeRule.onNodeWithTag("settings_group_strategy").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_overlay_flags_card"))
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_group_notif_privacy"))
        composeRule.onNodeWithTag("settings_shadow_counterfactual_status").assertExists()
        composeRule.onNodeWithTag("settings_shadow_counterfactual_badge")
            .assertTextContains("14/30", substring = true)
        composeRule.onNodeWithTag("settings_overlay_portfolio_risk_switch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(false), portfolioRiskEvents)
    }

    @Test
    fun `stock detail screen in pemula mode hides quant tab and opens levels info tooltip dialog`() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            asOf = "2026-12-13",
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

        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BBCA",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(experienceMode = ExperienceMode.PEMULA),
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
                    onOpenSettings = {},
                    initialShowFullAnalysis = true
                )
            }
        }

        // True Pemula Mode hides the Quant tab while keeping Ringkasan, Grafik, Berita
        composeRule.onNodeWithTag("detail_tab_quant_pro").assertDoesNotExist()
        composeRule.onNodeWithText("Ringkasan").assertIsDisplayed()
        composeRule.onNodeWithText("Grafik").assertIsDisplayed()
        composeRule.onNodeWithText("Berita").assertIsDisplayed()

        // Scroll to contextual (i) tooltip in EligibilityAndLevelsCard and verify plain-Indonesian dialog
        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("detail_levels_info_button"))
        composeRule.onNodeWithTag("detail_levels_info_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Panduan Entry, SL, TP1 & Net R:R").assertIsDisplayed()
        composeRule.onNodeWithText("Entry adalah harga beli ideal", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Mengerti").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Panduan Entry, SL, TP1 & Net R:R").assertDoesNotExist()
    }

    @Test
    fun `screener screen in pemula mode hides ml jargon badge and shows expandable filter chip`() {
        val bbcaItem = ScreenerItemDto(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Financials",
            board = "Main",
            isSyariah = false,
            price = 9850.0,
            changePercent = 1.25,
            verdict = "BUY",
            powerScore = 82,
            entryPrice = 9750.0,
            stopLoss = 9450.0,
            takeProfit1 = 10350.0,
            netRiskReward = 2.0
        )
        val mlRanking = MlShadowRankingItemDto(
            ticker = "BBCA",
            csRankPct = 88.0,
            beatIhsgProbPct = 71.0,
            shadowTier = "HIGH"
        )
        val modeState = mutableStateOf(ExperienceMode.PEMULA)

        composeRule.setContent {
            SahamBotTheme {
                ScreenerScreen(
                    uiState = ScreenerUiState(
                        syariahOnly = false,
                        verdictFilter = "ALL",
                        screenerState = UiLoadState.Ready(
                            data = ScreenerResponse(
                                updatedAt = "2026-12-13 10:00 WIB",
                                regime = "RISK_ON",
                                items = listOf(bbcaItem)
                            )
                        ),
                        sortedItems = listOf(bbcaItem),
                        universeCount = 1,
                        mlShadowByTicker = mapOf("BBCA" to mlRanking)
                    ),
                    selectedTicker = null,
                    watchlistedTickers = emptySet(),
                    onRefreshAll = {},
                    onToggleSyariah = {},
                    onSelectVerdict = {},
                    onQueryChanged = {},
                    onSelectSort = {},
                    onOpenTicker = {},
                    onToggleWatchlist = {},
                    onAnalyzeScreenerWithAi = {},
                    onOpenSettings = {},
                    experienceMode = modeState.value
                )
            }
        }

        // In PEMULA mode: advanced filter bar is collapsed behind chip
        composeRule.onNodeWithTag("screener_advanced_filter_row").assertDoesNotExist()
        composeRule.onNodeWithTag("screener_expand_filters_chip").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("screener_advanced_filter_row").assertIsDisplayed()

        // Scroll to BBCA card so it is composed and verify ML jargon badge is hidden in PEMULA mode
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_card_BBCA"))
        composeRule.onNodeWithTag("screener_card_BBCA").assertIsDisplayed()
        composeRule.onNodeWithTag("screener_ml_badge_BBCA", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("ML 88% · P71%", substring = true).assertDoesNotExist()

        // Switching to PRO mode restores the ML badge on the BBCA card
        composeRule.runOnUiThread {
            modeState.value = ExperienceMode.PRO
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("screener_list")
            .performScrollToNode(hasTestTag("screener_card_BBCA"))
        composeRule.onNodeWithTag("screener_ml_badge_BBCA", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("ML 88% · P71%", substring = true).assertIsDisplayed()
    }

    @Test
    fun `portfolio tracker renders contextual benchmark and calm downside strip in pemula mode`() {
        val matchedPosition = PortfolioPositionEntity(
            id = 1L,
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            isSyariah = false,
            status = "MATCHED",
            orderValidity = "GTC",
            lots = 10,
            entryPrice = 10_000.0,
            stopLoss = 9_600.0,
            takeProfit1 = 10_800.0,
            orderDateWib = "2026-12-10",
            lastPrice = 9_880.0
        )
        val summary = PortfolioSummary(
            matchedPositions = listOf(matchedPosition),
            totalInvestedIdr = 10_000_000.0,
            totalMarketValueNetIdr = 9_880_000.0,
            totalNetPnlIdr = -120_000.0,
            totalNetPnlPct = -1.20
        )

        composeRule.setContent {
            SahamBotTheme {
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
                    experienceMode = ExperienceMode.PEMULA,
                    ihsgChangePct = -2.50
                )
            }
        }

        composeRule.onNodeWithTag("portfolio_benchmark_downside_strip").assertIsDisplayed()
        composeRule.onNodeWithText("Vs IHSG (-2.50%)").assertIsDisplayed()
        composeRule.onNodeWithText("Unggul +1.30%").assertIsDisplayed()
        composeRule.onNodeWithText("patuhi batas Stop Loss", substring = true).assertIsDisplayed()
    }

    @Test
    fun settingsScreen_pemulaMode_collapsesAdvancedOverlayFlagsUntilExpanded() {
        composeRule.setContent {
            SahamBotTheme {
                SettingsScreen(
                    uiState = SettingsUiState(
                        experienceMode = ExperienceMode.PEMULA,
                        dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER
                    ),
                    onThemeModeSelected = {},
                    onDataSourceModeSelected = {},
                    onBaseUrlChanged = {},
                    onApiKeyChanged = {},
                    onCapitalChanged = {},
                    onRiskPctChanged = {},
                    onSyariahDefaultChanged = {},
                    onTradingProfileSelected = {},
                    onTestConnection = {},
                    onSaveSettings = {},
                    onClearCaches = {}
                )
            }
        }

        // In PEMULA mode, Server & Stockbit and Strategy groups start collapsed; Quant Overlay flags are collapsed inside CollapsibleSectionCard
        composeRule.onNodeWithTag("settings_base_url_input").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_group_strategy"))
        composeRule.onNodeWithTag("settings_group_strategy").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_overlay_collapsible_header"))
        composeRule.onNodeWithTag("settings_overlay_collapsible_header").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_overlay_flags_card").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_overlay_collapsible_header").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_overlay_flags_card"))
        composeRule.onNodeWithTag("settings_overlay_flags_card").assertIsDisplayed()
    }

    @Test
    fun researchHubScreen_pemulaMode_hidesBacktestAndWalkForwardAndShowsCompactBanner() {
        composeRule.setContent {
            SahamBotTheme {
                ResearchHubScreen(
                    experienceMode = ExperienceMode.PEMULA,
                    liveScorecard = null,
                    signalHistory = emptyList(),
                    isLoadingScorecard = false,
                    onRefreshScorecard = {},
                    onNavigateTab = {},
                    backtestContent = { Text("Backtest Placeholder") }
                )
            }
        }

        composeRule.onNodeWithTag("research_pemula_compact_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("research_tab_glossary").assertIsDisplayed()
        composeRule.onNodeWithTag("research_tab_scorecard").assertIsDisplayed()
        composeRule.onNodeWithTag("research_tab_backtest").assertDoesNotExist()
        composeRule.onNodeWithTag("research_tab_walk_forward").assertDoesNotExist()
    }

    @Test
    fun terminalTopBar_compactExperienceTogglePillSwitchesPemulaToPro() {
        val toggled = mutableListOf<ExperienceMode>()
        composeRule.setContent {
            SahamBotTheme {
                TerminalTopBar(
                    title = "Riset",
                    dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
                    experienceMode = ExperienceMode.PEMULA,
                    onExperienceModeChange = { toggled += it }
                )
            }
        }

        composeRule.onNodeWithTag("topbar_experience_mode_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("topbar_experience_mode_toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(ExperienceMode.PRO), toggled)
    }

    @Test
    fun onboardingScreen_lastSlide_allowsQuickModeAndSyariahSelection() {
        val modeEvents = mutableListOf<ExperienceMode>()
        val syariahEvents = mutableListOf<Boolean>()
        composeRule.setContent {
            SahamBotTheme {
                OnboardingScreen(
                    onFinish = {},
                    experienceMode = ExperienceMode.PEMULA,
                    onExperienceModeSelected = { modeEvents += it },
                    syariahOnlyDefault = false,
                    onSyariahDefaultChanged = { syariahEvents += it }
                )
            }
        }

        // Advance to the last onboarding slide
        composeRule.onNodeWithTag("onboarding_next_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("onboarding_next_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("onboarding_quick_prefs_card").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_mode_PRO").performClick()
        composeRule.onNodeWithTag("onboarding_syariah_switch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(ExperienceMode.PRO), modeEvents)
        assertEquals(listOf(true), syariahEvents)
    }

    @Test
    fun stockDetailScreen_defaultsToCompactSignalViewAndExpandsFullAnalysisOnClick() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            price = 9500.0,
            changePercent = 1.6,
            isSyariah = false,
            cek = CekDto(verdict = "BUY"),
            levels = LevelsDto(
                entryPullbackMa20 = 9400.0,
                sl1xAtr = 8900.0,
                tp1 = 10400.0,
                netRiskRewardRatio = 2.0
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
                        )
                    ),
                    userSettings = UserSettings(experienceMode = ExperienceMode.PEMULA),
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
                    onOpenSettings = {}
                )
            }
        }

        // Default view is ultra-compact: only recommended signal + risky buy check + expand button
        composeRule.onNodeWithTag("detail_compact_signal_card").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_compact_signal_verdict").assertTextContains("BELI")
        composeRule.onNodeWithTag("detail_compact_list")
            .performScrollToNode(hasTestTag("detail_toggle_full_analysis_button"))
        composeRule.onNodeWithTag("detail_compact_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.onNodeWithTag("detail_compact_risky_buy_card").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_toggle_full_analysis_button").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_summary_list").assertDoesNotExist()

        // Tap "Lihat Analisis Lengkap" to reveal full tabs & detailed cards
        composeRule.onNodeWithTag("detail_toggle_full_analysis_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_summary_list").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_collapse_full_analysis_button").assertIsDisplayed()

        // Tap "Mode Ringkas" to collapse back cleanly
        composeRule.onNodeWithTag("detail_collapse_full_analysis_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_compact_signal_card").assertIsDisplayed()
    }

    @Test
    fun stockDetailScreen_rendersTripleBarrierProbabilityAndExpectedRStrip() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            price = 9500.0,
            changePercent = 1.6,
            isSyariah = false,
            cek = CekDto(verdict = "BUY"),
            levels = LevelsDto(
                entryPullbackMa20 = 9400.0,
                sl1xAtr = 8900.0,
                tp1 = 10400.0,
                netRiskRewardRatio = 2.0,
                tripleBarrier = TripleBarrierForecastDto(
                    horizonDays = 20,
                    probTpPct = 58,
                    probSlPct = 26,
                    probTimeoutPct = 16,
                    expectedR = 0.54,
                    rawSampleCount = 19,
                    medianResolveDays = 8,
                    matchTier = "STRICT",
                    confidenceTier = "TERKALIBRASI"
                )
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
                        )
                    ),
                    userSettings = UserSettings(experienceMode = ExperienceMode.PEMULA),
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
                    onOpenSettings = {}
                )
            }
        }

        composeRule.onNodeWithTag("detail_compact_list")
            .performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top * 0.2f) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_triple_barrier_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_triple_barrier_ev", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("TP 58% · SL 26%", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("E[R] +0.54R", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun stockDetailScreen_rendersLevel6TripleBarrierProbabilityWarningInFullAnalysis() {
        val sampleDetail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            sector = "Financials",
            board = "Main",
            isSyariah = true,
            price = 9500.0,
            changePercent = 0.8,
            powerScore = com.example.data.remote.PowerScoreDto(pct = 78, rating = "STRONG", vetoCapped = false),
            cek = CekDto(verdict = "BUY", points = 78),
            levels = LevelsDto(
                entryPullbackMa20 = 9450.0,
                sl1xAtr = 9000.0,
                tp1 = 10350.0,
                netRiskRewardRatio = 2.0,
                tripleBarrier = TripleBarrierForecastDto(
                    horizonDays = 20,
                    probTpPct = 26,
                    probSlPct = 56,
                    probTimeoutPct = 18,
                    expectedR = -0.32,
                    rawSampleCount = 22,
                    medianResolveDays = 9,
                    matchTier = "STRICT",
                    confidenceTier = "TERKALIBRASI"
                )
            )
        )
        val directive = com.example.domain.PersonalAssistantEngine.evaluateStockDirective(
            detail = sampleDetail,
            openPosition = null
        )
        composeRule.setContent {
            SahamBotTheme {
                StockDetailScreen(
                    uiState = DetailUiState(
                        selectedTicker = "BBCA",
                        detailState = UiLoadState.Ready(
                            data = sampleDetail,
                            sourceLabel = "SahamBot Server"
                        )
                    ),
                    userSettings = UserSettings(experienceMode = ExperienceMode.PRO),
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
                    onOpenSettings = {},
                    assistantDirective = directive,
                    initialShowFullAnalysis = true
                )
            }
        }

        composeRule.onNodeWithTag("detail_summary_list")
            .performScrollToNode(hasTestTag("assistant_directive_details_toggle"))
        composeRule.onNodeWithTag("detail_summary_list")
            .performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_directive_details_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_overlay_warnings_section").assertIsDisplayed()
        composeRule.onNodeWithText("Peluang Historis 20H Negatif (-0.32R)", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun postFreezeReadinessCard_rendersPromotionGateChecksAndMlV3WarehouseBars() {
        val sampleReadiness = PostFreezeReadinessResponseDto(
            readyForPostFreezePromotion = false,
            promotionChecks = listOf(
                PostFreezeCheckDto(
                    id = "v1_freeze_mature",
                    label = "v1 Freeze Mature",
                    passed = false,
                    current = 120.0,
                    target = 300.0
                ),
                PostFreezeCheckDto(
                    id = "shadow_v2_sample_gate",
                    label = "Shadow v2 Sample",
                    passed = true,
                    current = 42.0,
                    target = 30.0
                ),
                PostFreezeCheckDto(
                    id = "hybrid_beats_v1_rank_ic",
                    label = "Hybrid IC > v1",
                    passed = true,
                    current = 0.085,
                    target = 0.042
                ),
                PostFreezeCheckDto(
                    id = "rule_v1_2_non_negative_ic",
                    label = "Rule v1.2 IC >= 0",
                    passed = false,
                    current = -0.012,
                    target = 0.0
                )
            ),
            recommendedExitStandard = "hold_20d",
            mlV3WarehouseReadiness = MlV3ReadinessDto(
                readyToTrain = false,
                featureCount = 46,
                minTradingDaysRequired = 60,
                minFundamentalDaysRequired = 30,
                minMatureSamplesRequired = 500,
                matureMlShadowRows = 180,
                estimatedTradingDaysRemaining = 42,
                coverageDays = MlV3WarehouseCoverageDto(
                    brokerFlow = 18,
                    foreignFlow = 16,
                    marketExtremes = 22,
                    fundamentals = 12
                )
            )
        )

        composeRule.setContent {
            SahamBotTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PostFreezeReadinessCard(readiness = sampleReadiness)
                }
            }
        }

        composeRule.onNodeWithTag("research_post_freeze_readiness_card").assertIsDisplayed()
        composeRule.onNodeWithText("Gate Promosi (2/4)", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("TAHAP UJI", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("post_freeze_check_v1_freeze_mature").assertIsDisplayed()
        composeRule.onNodeWithTag("post_freeze_check_shadow_v2_sample_gate").assertIsDisplayed()
        composeRule.onNodeWithTag("ml_v3_readiness_badge")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("H-42 bursa", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Broker & Asing", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Sampel Matang", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
    }
}
