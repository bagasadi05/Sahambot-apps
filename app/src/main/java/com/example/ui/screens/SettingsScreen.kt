package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AppThemeMode
import com.example.data.local.DataSourceMode
import com.example.data.local.ExperienceMode
import com.example.SahamBotApplication
import com.example.data.local.StockbitJwtHelper
import com.example.data.local.TradingProfile
import com.example.data.remote.StockbitStatusDto
import com.example.domain.SetupCalibrationEngine
import kotlinx.coroutines.launch
import com.example.notifications.PriceAlertNotifier
import com.example.security.DeviceAuthHelper
import com.example.ui.components.CollapsibleSectionCard
import com.example.ui.components.ComplianceSheetTab
import com.example.ui.components.LegalComplianceSheet
import com.example.ui.components.OfflineCacheBanner
import com.example.ui.components.RealDeviceQaCard
import com.example.workers.PriceAlertWorkScheduler
import com.example.workers.StockbitKeepAliveScheduler
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.HealthTestState
import com.example.ui.viewmodel.SettingsUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    onDataSourceModeSelected: (DataSourceMode) -> Unit,
    onBaseUrlChanged: (String) -> Unit,
    onApiKeyChanged: (String) -> Unit,
    onBackupBaseUrlChanged: (String) -> Unit = {},
    onBackupApiKeyChanged: (String) -> Unit = {},
    onCapitalChanged: (String) -> Unit,
    onRiskPctChanged: (String) -> Unit,
    onFreeBalanceChanged: (String) -> Unit = {},
    onSyariahDefaultChanged: (Boolean) -> Unit,
    onTradingProfileSelected: (TradingProfile) -> Unit,
    onTestConnection: () -> Unit,
    onSaveSettings: () -> Unit,
    onClearCaches: () -> Unit,
    modifier: Modifier = Modifier,
    onHideBalanceChanged: (Boolean) -> Unit = {},
    onAppLockChanged: (Boolean) -> Unit = {},
    onBackgroundAlertsChanged: (Boolean) -> Unit = {},
    onBackgroundAlertsMarketHoursChanged: (Boolean) -> Unit = {},
    onExportBackupJson: (Uri) -> Unit = {},
    onImportBackupJson: (Uri) -> Unit = {},
    onExportPortfolioCsv: (Uri) -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    onExperienceModeSelected: (ExperienceMode) -> Unit = {},
    onAutoMorningReportChanged: (Boolean) -> Unit = {},
    onAutoClosingReportChanged: (Boolean) -> Unit = {},
    onDividendExDateReminderChanged: (Boolean) -> Unit = {},
    onLayakAlarmEnabledChanged: (Boolean) -> Unit = {},
    onLayakAlarmInsistentChanged: (Boolean) -> Unit = {},
    onLayakAlarmIncludeTacticalChanged: (Boolean) -> Unit = {},
    onLiveMonitorServiceEnabledChanged: (Boolean) -> Unit = {},
    onTestLayakAlarm: () -> Unit = {},
    onOverlayBandarChanged: (Boolean) -> Unit = {},
    onOverlayForensicChanged: (Boolean) -> Unit = {},
    onOverlayLiquidityChanged: (Boolean) -> Unit = {},
    onOverlayShadowModeChanged: (Boolean) -> Unit = {},
    onOverlaySectorRegimeChanged: (Boolean) -> Unit = {},
    onOverlayCalendarChanged: (Boolean) -> Unit = {},
    onOverlayPortfolioRiskChanged: (Boolean) -> Unit = {},
    counterfactualObservedN: Int = 0,
    counterfactualMinN: Int = SetupCalibrationEngine.MIN_COUNTERFACTUAL_N,
    stockbitStatus: StockbitStatusDto? = uiState.stockbitStatus,
    isCheckingStockbit: Boolean = uiState.isCheckingStockbit,
    onSaveStockbitToken: ((String) -> Unit)? = null,
    onSaveStockbitRefreshToken: ((String) -> Unit)? = null,
    onClearStockbitToken: (() -> Unit)? = null,
    onCheckStockbitStatus: (() -> Unit)? = null,
    onRefreshStockbitSession: (() -> Unit)? = null,
    initialExpandServerStockbit: Boolean = false
) {
    var showApiKey by remember { mutableStateOf(false) }
    var activeComplianceTab by remember { mutableStateOf<ComplianceSheetTab?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val isDeviceAuthReady = remember(context) { DeviceAuthHelper.isDeviceAuthAvailable(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isBatteryOptimized by remember(context, uiState.backgroundAlertsEnabled) {
        mutableStateOf(PriceAlertWorkScheduler.isBatteryOptimizationActive(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryOptimized = PriceAlertWorkScheduler.isBatteryOptimizationActive(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val openBatterySettings = remember(context) {
        {
            runCatching {
                context.startActivity(PriceAlertWorkScheduler.openAppBatterySettingsIntent(context))
            }
            Unit
        }
    }
    val openAlarmChannelSettings = remember(context) {
        {
            runCatching {
                context.startActivity(PriceAlertNotifier.openAlarmChannelSettingsIntent(context))
            }
            Unit
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onExportBackupJson(uri) }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportBackupJson(uri) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) onExportPortfolioCsv(uri) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Background alerts remain enabled and still evaluate in-app even if system notifications are declined
    }

    val fileDateStamp = remember {
        SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    }

    var expandAppearance by rememberSaveable { mutableStateOf(true) }
    var expandServerStockbit by rememberSaveable {
        mutableStateOf(
            initialExpandServerStockbit ||
                (uiState.experienceMode == ExperienceMode.PRO && uiState.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER)
        )
    }
    LaunchedEffect(uiState.dataSourceMode, uiState.experienceMode, initialExpandServerStockbit) {
        if (initialExpandServerStockbit ||
            (uiState.experienceMode == ExperienceMode.PRO && uiState.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER)
        ) {
            expandServerStockbit = true
        }
    }
    var expandStrategy by rememberSaveable { mutableStateOf(true) }
    // Kept true alongside expandStrategy so ComposeUiSmokeTest (settings_layak_alarm_card) stays immediately visible
    var expandNotifPrivacy by rememberSaveable { mutableStateOf(true) }
    var expandDataGuide by rememberSaveable { mutableStateOf(false) }

    val appearanceSummary = buildString {
        append(
            when (uiState.themeMode) {
                AppThemeMode.SYSTEM -> "Sistem"
                AppThemeMode.DARK -> "Gelap"
                AppThemeMode.LIGHT -> "Terang"
            }
        )
        append(" • ")
        append(if (uiState.experienceMode == ExperienceMode.PEMULA) "Pemula" else "Pro")
    }
    val serverSummary = if (uiState.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER) {
        "Server Pribadi • Stockbit"
    } else {
        "Standalone (HP) • Yahoo & RSS"
    }
    val strategySummary = "${uiState.tradingProfile.label} • Risiko ${uiState.riskPctInput.ifBlank { "1.0" }}%"
    val notifSummary = buildString {
        append(if (uiState.layakAlarmEnabled) "Alarm Layak Aktif" else "Alarm Nonaktif")
        if (uiState.liveMonitorServiceEnabled) append(" • Pantau Live")
        if (uiState.backgroundAlertsEnabled) append(" • Alert Harga")
        if (uiState.appLockEnabled) append(" • Kunci Aktif")
        if (uiState.hidePortfolioBalance) append(" • Saldo Disamarkan")
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("settings_list"),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (uiState.savedBanner != null) {
            item(key = "settings_saved_banner", contentType = "settings_banner") { OfflineCacheBanner(message = uiState.savedBanner) }
        }

        item(key = "settings_header_appearance", contentType = "settings_header") {
            CollapsibleSettingsGroupHeader(
                icon = Icons.Rounded.DarkMode,
                title = "Tampilan & Pengalaman",
                summary = appearanceSummary,
                expanded = expandAppearance,
                onToggle = { expandAppearance = !expandAppearance },
                testTag = "settings_group_appearance"
            )
        }

        if (expandAppearance) {
            // Theme Mode Card (System / Dark / Light)
            item(key = "settings_card_theme_mode", contentType = "settings_appearance") {
                SettingsThemeModeCard(
                    selectedMode = uiState.themeMode,
                    onThemeModeSelected = onThemeModeSelected
                )
            }

        // Experience Mode (Pemula / Pro) & WIB Schedule Automation Card
        item(key = "settings_card_experience_schedule", contentType = "settings_appearance_schedule") {
            val requestNotifIfNeeded = { enabled: Boolean ->
                if (enabled &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !PriceAlertNotifier.hasNotificationPermission(context)
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            val alertStatusChangeTypes = remember {
                listOf(
                    "Target Harga",
                    "Jebol SL/TP",
                    "Ubah Verdict",
                    "VCP Breakout",
                    "RSI Divergensi",
                    "MA Cross",
                    "Rezim IHSG",
                    "Berita Korporasi",
                    "Ex-Date Dividen"
                )
            }
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("settings_experience_automation_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Mode Pengalaman & Jadwal WIB",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExperienceMode.entries.forEach { mode ->
                            val selected = uiState.experienceMode == mode
                            val icon = when (mode) {
                                ExperienceMode.PEMULA -> Icons.Rounded.School
                                ExperienceMode.PRO -> Icons.Rounded.Tune
                            }
                            val selectedColor = if (mode == ExperienceMode.PRO) ElectricCyan else EmeraldBullish
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onExperienceModeSelected(mode)
                                },
                                shape = CircleShape,
                                leadingIcon = {
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text(
                                        mode.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = SubtleSurface,
                                    labelColor = TextSecondary,
                                    iconColor = TextSecondary,
                                    selectedContainerColor = selectedColor,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = HairlineBorder.copy(alpha = 0.8f),
                                    selectedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_experience_${mode.name}")
                            )
                        }
                    }

                    Text(
                        text = uiState.experienceMode.shortDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Laporan Pagi 08:30 WIB", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Ringkasan IHSG & kandidat Q5 hari bursa",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.autoMorningReportEnabled,
                            onCheckedChange = { enabled ->
                                requestNotifIfNeeded(enabled)
                                onAutoMorningReportChanged(enabled)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_auto_morning_switch")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Laporan Penutupan 16:15 WIB", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Evaluasi posisi aktif & Scorecard pasca bursa",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.autoClosingReportEnabled,
                            onCheckedChange = { enabled ->
                                requestNotifIfNeeded(enabled)
                                onAutoClosingReportChanged(enabled)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = ElectricCyan,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_auto_closing_switch")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Pengingat Ex-Date Dividen H-3 & H-1", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Pengingat jadwal dividen & gap ex-date",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.dividendExDateReminderEnabled,
                            onCheckedChange = { enabled ->
                                requestNotifIfNeeded(enabled)
                                onDividendExDateReminderChanged(enabled)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = WarmAmber,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_dividend_reminder_switch")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))

                    // Summary badge of the 9 Alert Status-Change types
                    Surface(
                        color = ElevatedNavy,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_9_alert_types_badge")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    color = ElectricCyan.copy(alpha = 0.18f),
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.NotificationsActive,
                                            contentDescription = null,
                                            tint = ElectricCyan,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "9 Jenis Alert",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = ElectricCyan
                                        )
                                    }
                                }
                                Text(
                                    text = "Perubahan Status (Anti-Spam)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                alertStatusChangeTypes.forEach { label ->
                                    Surface(
                                        color = SubtleSurface,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.65f))
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "Kirim saat status berubah di hari bursa BEI.",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }
        }

        item(key = "settings_header_server_stockbit", contentType = "settings_header") {
            CollapsibleSettingsGroupHeader(
                icon = Icons.Rounded.Dns,
                title = "Sumber Data, Server & Stockbit",
                summary = serverSummary,
                expanded = expandServerStockbit,
                onToggle = { expandServerStockbit = !expandServerStockbit },
                testTag = "settings_group_server"
            )
        }

        if (expandServerStockbit) {
        // Data Source Mode Selector Card
        item(key = "settings_card_data_source", contentType = "settings_data_source") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Sumber Data Analisis", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isStandalone = uiState.dataSourceMode == DataSourceMode.STANDALONE_YAHOO
                        FilterChip(
                            selected = isStandalone,
                            onClick = { onDataSourceModeSelected(DataSourceMode.STANDALONE_YAHOO) },
                            shape = CircleShape,
                            leadingIcon = {
                                Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    "Standalone (HP)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isStandalone) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = SubtleSurface,
                                labelColor = TextSecondary,
                                iconColor = EmeraldBullish,
                                selectedContainerColor = EmeraldBullish,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isStandalone,
                                borderColor = HairlineBorder.copy(alpha = 0.8f),
                                selectedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("mode_standalone_chip")
                        )
                        val isServer = uiState.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER
                        FilterChip(
                            selected = isServer,
                            onClick = { onDataSourceModeSelected(DataSourceMode.SAHAM_BOT_SERVER) },
                            shape = CircleShape,
                            leadingIcon = {
                                Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    "Server Pribadi",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isServer) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = SubtleSurface,
                                labelColor = TextSecondary,
                                iconColor = TextSecondary,
                                selectedContainerColor = ElectricCyan,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isServer,
                                borderColor = HairlineBorder.copy(alpha = 0.8f),
                                selectedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("mode_server_chip")
                        )
                    }

                    if (uiState.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
                        Surface(
                            color = EmeraldSurface.copy(alpha = 0.65f),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text(
                                text = "Yahoo Finance langsung di perangkat • Jeda ±15 menit.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }
        }

        // Optional Server Connection Card (shown when Server mode selected)
        if (uiState.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER) {
            item(key = "settings_card_server_connection", contentType = "settings_server_connection") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Koneksi Server Analis", style = MaterialTheme.typography.titleMedium, color = TextPrimary)

                        OutlinedTextField(
                            value = uiState.baseUrlInput,
                            onValueChange = onBaseUrlChanged,
                            label = { Text("Alamat Server (URL)") },
                            placeholder = { Text("https://api-saham.domain.com", color = TextMuted) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_base_url_input")
                        )

                        OutlinedTextField(
                            value = uiState.apiKeyInput,
                            onValueChange = onApiKeyChanged,
                            label = { Text("Kunci API (Opsional)") },
                            placeholder = { Text("Kosongkan jika server tidak memakai kunci", color = TextMuted) },
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(
                                    onClick = { showApiKey = !showApiKey },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (showApiKey) "Sembunyikan kunci API" else "Tampilkan kunci API",
                                        tint = TextSecondary
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_api_key_input")
                        )

                        OutlinedTextField(
                            value = uiState.backupBaseUrlInput,
                            onValueChange = onBackupBaseUrlChanged,
                            label = { Text("URL Server Cadangan (Auto-Failover)") },
                            placeholder = { Text("https://sahambot-backend.onrender.com", color = TextMuted) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_backup_base_url_input")
                        )

                        OutlinedTextField(
                            value = uiState.backupApiKeyInput,
                            onValueChange = onBackupApiKeyChanged,
                            label = { Text("Kunci API Cadangan (Opsional)") },
                            placeholder = { Text("Kosongkan jika sama dengan kunci utama", color = TextMuted) },
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_backup_api_key_input")
                        )

                        Text(
                            text = "Auto-failover ke server cadangan saat server utama down.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )

                        OutlinedButton(
                            onClick = onTestConnection,
                            enabled = uiState.healthTestState !is HealthTestState.Testing,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("test_connection_button")
                        ) {
                            if (uiState.healthTestState is HealthTestState.Testing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = ElectricCyan, strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Menguji koneksi...", style = MaterialTheme.typography.labelLarge, color = ElectricCyan, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            } else {
                                Icon(Icons.Rounded.NetworkCheck, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Uji Koneksi Server", style = MaterialTheme.typography.labelLarge, color = ElectricCyan, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        when (val hState = uiState.healthTestState) {
                            is HealthTestState.Connected -> {
                                val resp = hState.result.response
                                Surface(
                                    color = EmeraldSurface.copy(alpha = 0.45f),
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.5f))
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldBullish, modifier = Modifier.size(18.dp))
                                            Text(
                                                text = "Terhubung (${hState.result.latencyMs} ms)",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = EmeraldBullish
                                            )
                                        }
                                        Text(
                                            text = "Service: ${resp.service ?: "saham-bot"} v${resp.version ?: "?"} • Syariah: ${resp.syariahCount ?: "-"} emiten",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary
                                        )
                                        if (!resp.serverTimeWib.isNullOrBlank()) {
                                            Text(
                                                text = "Waktu Server: ${resp.serverTimeWib}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                            is HealthTestState.Failed -> {
                                Surface(
                                    color = CoralSurface.copy(alpha = 0.45f),
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.5f))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = CoralBearish, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = hState.errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }

        // Stockbit Integration (Bandarmology & Orderbook) Card
        item(key = "settings_card_stockbit_integration", contentType = "settings_stockbit") {
            SettingsStockbitIntegrationCard(
                uiState = uiState,
                stockbitStatus = stockbitStatus,
                isCheckingStockbit = isCheckingStockbit,
                onSaveStockbitToken = onSaveStockbitToken,
                onSaveStockbitRefreshToken = onSaveStockbitRefreshToken,
                onClearStockbitToken = onClearStockbitToken,
                onCheckStockbitStatus = onCheckStockbitStatus,
                onRefreshStockbitSession = onRefreshStockbitSession
            )
        }
        }

        item(key = "settings_header_strategy", contentType = "settings_header") {
            CollapsibleSettingsGroupHeader(
                icon = Icons.Rounded.Tune,
                title = "Strategi & Manajemen Risiko",
                summary = strategySummary,
                expanded = expandStrategy,
                onToggle = { expandStrategy = !expandStrategy },
                testTag = "settings_group_strategy"
            )
        }

        if (expandStrategy) {
        // BEI Risk & Preferences Card
        item(key = "settings_card_bei_risk", contentType = "settings_strategy") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Preferensi BEI & Syariah", style = MaterialTheme.typography.titleMedium, color = TextPrimary)

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = uiState.capitalInput,
                            onValueChange = onCapitalChanged,
                            label = { Text("Modal Awal (Rp)") },
                            textStyle = MetricValueStyle,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = uiState.riskPctInput,
                            onValueChange = onRiskPctChanged,
                            label = { Text("Risiko (%)") },
                            textStyle = MetricValueStyle,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = uiState.freeBalanceInput,
                            onValueChange = onFreeBalanceChanged,
                            label = { Text("Saldo Bebas Tersedia (Rp · Opsional)") },
                            placeholder = { Text("Kosongkan / 0 = pakai Modal Awal", color = TextMuted) },
                            textStyle = MetricValueStyle,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_free_balance_input")
                        )
                        Text(
                            text = "Maks 25% modal & tidak melebihi saldo bebas (0 = Modal Awal).",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Profil Strategi", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TradingProfile.entries.forEach { profile ->
                                val selected = uiState.tradingProfile == profile
                                FilterChip(
                                    selected = selected,
                                    onClick = { onTradingProfileSelected(profile) },
                                    shape = CircleShape,
                                    label = {
                                        Text(
                                            profile.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = SubtleSurface,
                                        labelColor = TextSecondary,
                                        selectedContainerColor = ElectricCyan,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = HairlineBorder.copy(alpha = 0.8f),
                                        selectedBorderColor = Color.Transparent
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("settings_profile_${profile.name}")
                                )
                            }
                        }
                        Text(
                            text = uiState.tradingProfile.shortDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Filter Syariah (DES OJK)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Aktif otomatis di Screener",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.syariahOnlyDefault,
                            onCheckedChange = onSyariahDefaultChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }

                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSaveSettings()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("save_settings_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Simpan Pengaturan", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }

                    OutlinedButton(
                        onClick = onClearCaches,
                        shape = CircleShape,
                        border = BorderStroke(0.5.dp, HairlineBorder.copy(alpha = 0.38f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Bersihkan Cache Data", style = MaterialTheme.typography.labelLarge, color = TextSecondary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        item(key = "settings_card_overlay_flags", contentType = "settings_overlay") {
            if (uiState.experienceMode == ExperienceMode.PEMULA) {
                CollapsibleSectionCard(
                    title = "Pengaturan Lanjutan (Overlay Quant)",
                    icon = Icons.Rounded.Tune,
                    subtitle = "Bandar, forensik, likuiditas, & shadow mode — opsional untuk pemula",
                    badgeText = "PRO",
                    initiallyExpanded = false,
                    saveKey = "settings_overlay_flags_pemula",
                    headerTestTag = "settings_overlay_collapsible_header"
                ) {
                    SettingsOverlayFlagsCard(
                        uiState = uiState,
                        counterfactualObservedN = counterfactualObservedN,
                        counterfactualMinN = counterfactualMinN,
                        onOverlayBandarChanged = onOverlayBandarChanged,
                        onOverlayForensicChanged = onOverlayForensicChanged,
                        onOverlayLiquidityChanged = onOverlayLiquidityChanged,
                        onOverlaySectorRegimeChanged = onOverlaySectorRegimeChanged,
                        onOverlayCalendarChanged = onOverlayCalendarChanged,
                        onOverlayPortfolioRiskChanged = onOverlayPortfolioRiskChanged,
                        onOverlayShadowModeChanged = onOverlayShadowModeChanged
                    )
                }
            } else {
                SettingsOverlayFlagsCard(
                    uiState = uiState,
                    counterfactualObservedN = counterfactualObservedN,
                    counterfactualMinN = counterfactualMinN,
                    onOverlayBandarChanged = onOverlayBandarChanged,
                    onOverlayForensicChanged = onOverlayForensicChanged,
                    onOverlayLiquidityChanged = onOverlayLiquidityChanged,
                    onOverlaySectorRegimeChanged = onOverlaySectorRegimeChanged,
                    onOverlayCalendarChanged = onOverlayCalendarChanged,
                    onOverlayPortfolioRiskChanged = onOverlayPortfolioRiskChanged,
                    onOverlayShadowModeChanged = onOverlayShadowModeChanged
                )
            }
        }
        }

        item(key = "settings_header_notif_privacy", contentType = "settings_header") {
            CollapsibleSettingsGroupHeader(
                icon = Icons.Rounded.NotificationsActive,
                title = "Notifikasi & Privasi",
                summary = notifSummary,
                expanded = expandNotifPrivacy,
                onToggle = { expandNotifPrivacy = !expandNotifPrivacy },
                testTag = "settings_group_notif_privacy"
            )
        }

        if (expandNotifPrivacy) {
        // Layak Signal Alarm & Live Background Monitor Card
        item(key = "settings_card_layak_alarm", contentType = "settings_notif_alarm") {
            val requestAlarmNotifIfNeeded = { enabled: Boolean ->
                if (enabled &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !PriceAlertNotifier.hasNotificationPermission(context)
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("settings_layak_alarm_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Alarm Sinyal & Pantau Latar Belakang",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Alarm saham baru LAYAK & pantau jam bursa Sen–Jum 08:45–16:15 WIB.",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Alarm Sinyal Layak", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Bunyi alarm saat kandidat baru masuk BUY/ACCUMULATE",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.layakAlarmEnabled,
                            onCheckedChange = { enabled ->
                                requestAlarmNotifIfNeeded(enabled)
                                onLayakAlarmEnabledChanged(enabled)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_layak_alarm_switch")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Bunyi Berulang (Insistent)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Berbunyi terus hingga ketuk 'Matikan' pada notifikasi",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.layakAlarmInsistent,
                            onCheckedChange = onLayakAlarmInsistentChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = WarmAmber,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_layak_alarm_insistent_switch")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Ikutkan Kandidat Taktis", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Sertakan kandidat Taktis (Risk-Off) saat rezim IHSG defensif",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.layakAlarmIncludeTactical,
                            onCheckedChange = onLayakAlarmIncludeTacticalChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = ElectricCyan,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_layak_alarm_tactical_switch")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Mode Pantau Live", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Aktif tiap 15 mnt jam bursa BEI (jeda di luar jam bursa)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.liveMonitorServiceEnabled,
                            onCheckedChange = { enabled ->
                                requestAlarmNotifIfNeeded(enabled)
                                onLiveMonitorServiceEnabledChanged(enabled)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = ElectricCyan,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_live_monitor_switch")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))

                    FilledTonalButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            requestAlarmNotifIfNeeded(true)
                            onTestLayakAlarm()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = ElectricCyan.copy(alpha = 0.16f),
                            contentColor = ElectricCyan
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_test_layak_alarm_button")
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Tes Bunyi Alarm", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = openBatterySettings,
                            shape = CircleShape,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isBatteryOptimized) WarmAmber.copy(alpha = 0.75f) else HairlineBorder.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_battery_unrestricted_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BatteryAlert,
                                contentDescription = null,
                                tint = if (isBatteryOptimized) WarmAmber else TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Baterai Tanpa Pembatasan",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = openAlarmChannelSettings,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_alarm_channel_sound_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Suara Channel Alarm",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Background Price Alerts Card
        item(key = "settings_card_price_alerts", contentType = "settings_notif_alerts") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Notifikasi Harga Otomatis", style = MaterialTheme.typography.titleMedium, color = TextPrimary)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Pantau di Latar Belakang", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Cek otomatis tiap ±15 menit",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = uiState.backgroundAlertsEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !PriceAlertNotifier.hasNotificationPermission(context)
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                onBackgroundAlertsChanged(enabled)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_bg_alerts_switch")
                        )
                    }

                    if (uiState.backgroundAlertsEnabled) {
                        HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("Khusus Jam Bursa BEI", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    text = "Senin–Jumat, 09.00–16.15 WIB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = uiState.backgroundAlertsMarketHoursOnly,
                                onCheckedChange = onBackgroundAlertsMarketHoursChanged,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                    checkedTrackColor = ElectricCyan,
                                    uncheckedThumbColor = TextMuted,
                                    uncheckedTrackColor = ElevatedNavy,
                                    uncheckedBorderColor = HairlineBorder
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_bg_alerts_hours_switch")
                            )
                        }

                        if (isBatteryOptimized) {
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                            Surface(
                                color = AmberSurface.copy(alpha = 0.65f),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.BatteryAlert,
                                            contentDescription = null,
                                            tint = WarmAmber,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Pengoptimalan baterai Android aktif",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary
                                        )
                                    }
                                    Text(
                                        text = "Atur baterai ke Tidak Dibatasi agar alert tepat waktu.",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                    OutlinedButton(
                                        onClick = openBatterySettings,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_battery_guidance_button")
                                    ) {
                                        Text(
                                            text = "Atur Baterai Aplikasi",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Privacy & Security Card
        item(key = "settings_card_privacy_security", contentType = "settings_privacy") {
            SettingsPrivacySecurityCard(
                hidePortfolioBalance = uiState.hidePortfolioBalance,
                appLockEnabled = uiState.appLockEnabled,
                isDeviceAuthReady = isDeviceAuthReady,
                onHideBalanceChanged = onHideBalanceChanged,
                onAppLockChanged = onAppLockChanged
            )
        }
        }

        item(key = "settings_header_data_guide", contentType = "settings_header") {
            CollapsibleSettingsGroupHeader(
                icon = Icons.Rounded.School,
                title = "Backup, Panduan & Diagnostik",
                summary = "Ekspor/Impor JSON • Panduan • OJK",
                expanded = expandDataGuide,
                onToggle = { expandDataGuide = !expandDataGuide },
                testTag = "settings_group_data_guide"
            )
        }

        if (expandDataGuide) {
        // Local Backup & Restore (SAF JSON / CSV) Card
        item(key = "settings_card_backup_restore", contentType = "settings_data_backup") {
            SettingsBackupRestoreCard(
                isBackupBusy = uiState.isBackupBusy,
                onExportJson = { exportJsonLauncher.launch("sahambot_backup_$fileDateStamp.json") },
                onImportJson = { importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                onExportCsv = { exportCsvLauncher.launch("sahambot_portofolio_$fileDateStamp.csv") }
            )
        }

        // Onboarding, Legal Compliance & Release Diagnostics Card
        item(key = "settings_card_onboarding_compliance", contentType = "settings_data_guide") {
            SettingsOnboardingComplianceCard(
                onOpenOnboarding = onOpenOnboarding,
                onOpenPrivacy = { activeComplianceTab = ComplianceSheetTab.PRIVACY },
                onOpenDiagnostics = { activeComplianceTab = ComplianceSheetTab.DIAGNOSTICS }
            )
        }

        // Real-Device QA Diagnostics & 2-Day IDX Field-Test Checklist Card (Debug builds only)
        if (com.example.BuildConfig.DEBUG) {
            item(key = "settings_card_debug_qa", contentType = "settings_debug_qa") {
                RealDeviceQaCard(
                    dataSourceMode = uiState.dataSourceMode
                )
            }
        }
        }
    }

    activeComplianceTab?.let { tab ->
        LegalComplianceSheet(
            initialTab = tab,
            onDismiss = { activeComplianceTab = null },
            onOpenBatterySettings = openBatterySettings
        )
    }
}
