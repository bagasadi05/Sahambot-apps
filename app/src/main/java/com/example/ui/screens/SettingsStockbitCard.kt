package com.example.ui.screens

import kotlinx.coroutines.CancellationException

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

@Composable
internal fun SettingsStockbitIntegrationCard(
    uiState: SettingsUiState,
    stockbitStatus: StockbitStatusDto?,
    isCheckingStockbit: Boolean,
    onSaveStockbitToken: ((String) -> Unit)?,
    onSaveStockbitRefreshToken: ((String) -> Unit)?,
    onClearStockbitToken: (() -> Unit)?,
    onCheckStockbitStatus: (() -> Unit)?,
    onRefreshStockbitSession: (() -> Unit)?
) {
    var showStockbitToken by remember { mutableStateOf(false) }
    var showStockbitRefreshToken by remember { mutableStateOf(false) }
    var showStockbitGuide by remember { mutableStateOf(false) }
    var stockbitTokenInput by remember(uiState.stockbitAccessToken) {
        mutableStateOf(uiState.stockbitAccessToken)
    }
    var stockbitRefreshInput by remember(uiState.stockbitRefreshToken) {
        mutableStateOf(uiState.stockbitRefreshToken)
    }
    var localStockbitStatus by remember { mutableStateOf<StockbitStatusDto?>(null) }
    var localIsCheckingStockbit by remember { mutableStateOf(false) }
    var localStockbitBanner by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current

    val effectiveStatus = stockbitStatus ?: localStockbitStatus
    val effectiveChecking = isCheckingStockbit || localIsCheckingStockbit
    val remainingMinutes = remember(uiState.stockbitAccessToken) {
        StockbitJwtHelper.remainingMinutes(uiState.stockbitAccessToken)
    }
    val refreshRemainingMinutes = remember(uiState.stockbitRefreshToken) {
        StockbitJwtHelper.remainingMinutes(uiState.stockbitRefreshToken)
    }
    val appRepo = (context.applicationContext as? SahamBotApplication)?.repository

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f)),
        modifier = Modifier.testTag("settings_stockbit_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Integrasi Stockbit (Bandarmology & Orderbook)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }

            if (uiState.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
                Surface(
                    color = AmberSurface.copy(alpha = 0.65f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_stockbit_standalone_warning")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = WarmAmber,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Butuh Mode Server Pribadi",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = WarmAmber
                            )
                            Text(
                                text = "Aktifkan Server Pribadi di atas untuk Bandarmology & Orderbook.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            if (uiState.stockbitAccessToken.isNotBlank()) {
                val (expiryText, expiryColor, expiryBg) = when {
                    remainingMinutes == null -> Triple(
                        "Access Token tersimpan • format JWT tidak terbaca",
                        WarmAmber,
                        AmberSurface.copy(alpha = 0.55f)
                    )
                    remainingMinutes <= 0L -> Triple(
                        if (uiState.stockbitRefreshToken.isNotBlank()) {
                            "Access Token habis — auto-refresh saat dipakai"
                        } else {
                            "Access Token habis — perbarui Bearer JWT"
                        },
                        if (uiState.stockbitRefreshToken.isNotBlank()) WarmAmber else CoralBearish,
                        if (uiState.stockbitRefreshToken.isNotBlank()) AmberSurface.copy(alpha = 0.55f) else CoralSurface.copy(alpha = 0.55f)
                    )
                    remainingMinutes < 30L -> Triple(
                        "Sisa Access Token: ${formatStockbitRemainingDuration(remainingMinutes)} (segera habis)",
                        WarmAmber,
                        AmberSurface.copy(alpha = 0.55f)
                    )
                    else -> Triple(
                        "Sisa Access Token: ${formatStockbitRemainingDuration(remainingMinutes)}",
                        EmeraldBullish,
                        EmeraldSurface.copy(alpha = 0.5f)
                    )
                }
                Surface(
                    color = expiryBg,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, expiryColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_stockbit_expiry_badge")
                ) {
                    Text(
                        text = expiryText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = expiryColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (uiState.stockbitRefreshToken.isNotBlank()) {
                val serverRejectedToken = effectiveStatus != null &&
                    !effectiveStatus.valid &&
                    effectiveStatus.circuitState.uppercase(Locale.US) == "TOKEN_EXPIRED"
                val (refreshText, refreshColor, refreshBg) = when {
                    serverRejectedToken -> Triple(
                        "Refresh Token ditolak — ambil token baru di Incognito",
                        CoralBearish,
                        CoralSurface.copy(alpha = 0.55f)
                    )
                    refreshRemainingMinutes == null -> Triple(
                        "Refresh Token tersimpan • format JWT tidak terbaca",
                        WarmAmber,
                        AmberSurface.copy(alpha = 0.55f)
                    )
                    refreshRemainingMinutes <= 0L -> Triple(
                        "Refresh Token kedaluwarsa — ambil pasangan token baru",
                        CoralBearish,
                        CoralSurface.copy(alpha = 0.55f)
                    )
                    refreshRemainingMinutes < 24L * 60L -> Triple(
                        "Sisa Refresh Token: ${formatStockbitRemainingDuration(refreshRemainingMinutes)} (segera habis)",
                        WarmAmber,
                        AmberSurface.copy(alpha = 0.55f)
                    )
                    else -> Triple(
                        "Refresh Token: ${formatStockbitRemainingDuration(refreshRemainingMinutes)} • Keep-Alive 6j aktif",
                        EmeraldBullish,
                        EmeraldSurface.copy(alpha = 0.5f)
                    )
                }
                val keepAliveSnap = remember(uiState.stockbitRefreshToken, uiState.stockbitAccessToken, effectiveStatus) {
                    StockbitKeepAliveScheduler.getSnapshot(context)
                }
                Surface(
                    color = refreshBg,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, refreshColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_stockbit_refresh_expiry_badge")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = refreshText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = refreshColor
                        )
                        if (keepAliveSnap.lastRunMillis != null) {
                            Text(
                                text = "Keep-Alive terakhir: ${keepAliveSnap.lastRunLabel} • ${keepAliveSnap.lastOutcomeLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            val serverSource = effectiveStatus?.source?.trim()?.lowercase(Locale.US).orEmpty()
            val isServerManagedActive = uiState.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER &&
                effectiveStatus?.valid == true &&
                serverSource in setOf("env", "cron", "server", "server_session")
            val hasLocalTokens = uiState.stockbitAccessToken.isNotBlank() ||
                uiState.stockbitRefreshToken.isNotBlank()
            var showManualTokenOverride by rememberSaveable(isServerManagedActive) {
                mutableStateOf(!isServerManagedActive)
            }

            if (isServerManagedActive) {
                Surface(
                    color = EmeraldSurface.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.48f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_stockbit_server_auto_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = EmeraldBullish,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Terkoneksi Otomatis via Server",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldBullish
                            )
                            Text(
                                text = "Token & auto-refresh dikelola server Fly.io.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (hasLocalTokens) {
                    Surface(
                        color = AmberSurface.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_stockbit_local_conflict_warning")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = WarmAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Token lokal terisi — dapat bentrok dengan server.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    stockbitTokenInput = ""
                                    stockbitRefreshInput = ""
                                    if (onClearStockbitToken != null) {
                                        onClearStockbitToken()
                                    } else if (appRepo != null) {
                                        coroutineScope.launch {
                                            appRepo.clearStockbitTokens()
                                            localStockbitBanner = "Token lokal dikosongkan — menggunakan sesi server otomatis."
                                        }
                                    }
                                },
                                shape = CircleShape,
                                border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .testTag("settings_stockbit_clear_local_conflict_button")
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = WarmAmber, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Kosongkan Token Lokal", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = WarmAmber)
                            }
                        }
                    }
                }

                Surface(
                    color = ElevatedNavy.copy(alpha = 0.50f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showManualTokenOverride = !showManualTokenOverride }
                        .testTag("settings_stockbit_advanced_override_toggle")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Override Token Lokal (Advanced)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )
                        Icon(
                            imageVector = if (showManualTokenOverride) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (showManualTokenOverride) "Tutup override lokal" else "Buka override lokal",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showManualTokenOverride) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = stockbitTokenInput,
                        onValueChange = {
                            stockbitTokenInput = it
                            localStockbitBanner = null
                        },
                        label = { Text("Bearer JWT Stockbit") },
                        placeholder = { Text("Tempel token JWT (dengan/tanpa awalan Bearer)", color = TextMuted) },
                        singleLine = true,
                        visualTransformation = if (showStockbitToken) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { showStockbitToken = !showStockbitToken },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (showStockbitToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showStockbitToken) "Sembunyikan token Stockbit" else "Tampilkan token Stockbit",
                                    tint = TextSecondary
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_stockbit_token_input")
                    )

                    OutlinedTextField(
                        value = stockbitRefreshInput,
                        onValueChange = {
                            stockbitRefreshInput = it
                            localStockbitBanner = null
                        },
                        label = { Text("Refresh Token (Opsional · Auto-Refresh 7 Hari)") },
                        placeholder = { Text("Tempel refresh_token JWT Stockbit", color = TextMuted) },
                        singleLine = true,
                        visualTransformation = if (showStockbitRefreshToken) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { showStockbitRefreshToken = !showStockbitRefreshToken },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (showStockbitRefreshToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showStockbitRefreshToken) "Sembunyikan refresh token Stockbit" else "Tampilkan refresh token Stockbit",
                                    tint = TextSecondary
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_stockbit_refresh_token_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val cleanAccess = StockbitJwtHelper.stripBearerPrefix(stockbitTokenInput)
                                val cleanRefresh = StockbitJwtHelper.stripBearerPrefix(stockbitRefreshInput)
                                stockbitTokenInput = cleanAccess
                                stockbitRefreshInput = cleanRefresh
                                localStockbitStatus = null
                                val accessChanged = cleanAccess != uiState.stockbitAccessToken
                                val refreshChanged = cleanRefresh != uiState.stockbitRefreshToken
                                if (onSaveStockbitToken != null || onSaveStockbitRefreshToken != null) {
                                    coroutineScope.launch {
                                        if (appRepo != null) {
                                            appRepo.updateStockbitTokens(cleanAccess, cleanRefresh)
                                        } else {
                                            if (accessChanged || !refreshChanged) {
                                                onSaveStockbitToken?.invoke(cleanAccess)
                                            }
                                            if (refreshChanged) {
                                                onSaveStockbitRefreshToken?.invoke(cleanRefresh)
                                            }
                                        }
                                        localStockbitBanner = if (cleanAccess.isBlank() && cleanRefresh.isBlank()) {
                                            "Token Stockbit dihapus."
                                        } else {
                                            "Token Stockbit baru tersimpan terenkripsi."
                                        }
                                        if (cleanAccess.isNotBlank() || cleanRefresh.isNotBlank()) {
                                            onCheckStockbitStatus?.invoke()
                                        }
                                    }
                                } else if (appRepo != null) {
                                    coroutineScope.launch {
                                        appRepo.updateStockbitTokens(cleanAccess, cleanRefresh)
                                        localStockbitBanner = if (cleanAccess.isBlank() && cleanRefresh.isBlank()) {
                                            "Token Stockbit dihapus."
                                        } else {
                                            "Token Stockbit baru tersimpan terenkripsi."
                                        }
                                        if (cleanAccess.isNotBlank() || cleanRefresh.isNotBlank()) {
                                            localIsCheckingStockbit = true
                                            try {
                                                localStockbitStatus = appRepo.checkStockbitStatus()
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                localStockbitStatus = null
                                            } finally {
                                                localIsCheckingStockbit = false
                                            }
                                        }
                                    }
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_stockbit_save_button")
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Simpan", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                stockbitTokenInput = ""
                                stockbitRefreshInput = ""
                                localStockbitStatus = null
                                if (onClearStockbitToken != null) {
                                    onClearStockbitToken()
                                } else if (appRepo != null) {
                                    coroutineScope.launch {
                                        appRepo.clearStockbitTokens()
                                        localStockbitBanner = "Token Stockbit dihapus."
                                    }
                                }
                            },
                            enabled = uiState.stockbitAccessToken.isNotBlank() ||
                                stockbitTokenInput.isNotBlank() ||
                                uiState.stockbitRefreshToken.isNotBlank() ||
                                stockbitRefreshInput.isNotBlank(),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_stockbit_clear_button")
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CoralBearish, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Hapus", style = MaterialTheme.typography.labelLarge, color = CoralBearish, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val cleanAccess = StockbitJwtHelper.stripBearerPrefix(stockbitTokenInput)
                        val cleanRefresh = StockbitJwtHelper.stripBearerPrefix(stockbitRefreshInput)
                        val hasPendingEdit = cleanAccess != uiState.stockbitAccessToken ||
                            cleanRefresh != uiState.stockbitRefreshToken
                        coroutineScope.launch {
                            if (hasPendingEdit) {
                                stockbitTokenInput = cleanAccess
                                stockbitRefreshInput = cleanRefresh
                                if (appRepo != null) {
                                    appRepo.updateStockbitTokens(cleanAccess, cleanRefresh)
                                } else {
                                    if (cleanAccess != uiState.stockbitAccessToken) onSaveStockbitToken?.invoke(cleanAccess)
                                    if (cleanRefresh != uiState.stockbitRefreshToken) onSaveStockbitRefreshToken?.invoke(cleanRefresh)
                                }
                            }
                            if (onCheckStockbitStatus != null) {
                                onCheckStockbitStatus()
                            } else if (appRepo != null) {
                                localIsCheckingStockbit = true
                                localStockbitBanner = null
                                try {
                                    localStockbitStatus = appRepo.checkStockbitStatus()
                                    if (localStockbitStatus == null) {
                                        localStockbitBanner = "Server belum terhubung atau gagal memeriksa status Stockbit."
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    localStockbitStatus = null
                                    localStockbitBanner = "Server belum terhubung atau gagal memeriksa status Stockbit."
                                } finally {
                                    localIsCheckingStockbit = false
                                }
                            }
                        }
                    },
                    enabled = !effectiveChecking,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_stockbit_check_button")
                ) {
                    if (effectiveChecking) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = ElectricCyan, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Memeriksa...", style = MaterialTheme.typography.labelLarge, color = ElectricCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Icon(Icons.Rounded.NetworkCheck, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Cek Koneksi", style = MaterialTheme.typography.labelLarge, color = ElectricCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (uiState.stockbitRefreshToken.isNotBlank() || stockbitRefreshInput.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val cleanAccess = StockbitJwtHelper.stripBearerPrefix(stockbitTokenInput)
                            val cleanRefresh = StockbitJwtHelper.stripBearerPrefix(stockbitRefreshInput)
                            val hasPendingEdit = cleanAccess != uiState.stockbitAccessToken ||
                                cleanRefresh != uiState.stockbitRefreshToken
                            coroutineScope.launch {
                                if (hasPendingEdit) {
                                    stockbitTokenInput = cleanAccess
                                    stockbitRefreshInput = cleanRefresh
                                    if (appRepo != null) {
                                        appRepo.updateStockbitTokens(cleanAccess, cleanRefresh)
                                    } else {
                                        if (cleanAccess != uiState.stockbitAccessToken) onSaveStockbitToken?.invoke(cleanAccess)
                                        if (cleanRefresh != uiState.stockbitRefreshToken) onSaveStockbitRefreshToken?.invoke(cleanRefresh)
                                    }
                                }
                                if (onRefreshStockbitSession != null) {
                                    onRefreshStockbitSession()
                                } else if (appRepo != null) {
                                    localIsCheckingStockbit = true
                                    localStockbitBanner = null
                                    try {
                                        val refreshed = appRepo.refreshStockbitSessionNow()
                                        if (refreshed?.refreshed == true) {
                                            localStockbitStatus = refreshed.status
                                            localStockbitBanner = refreshed.message ?: "Sesi Stockbit berhasil diperbarui."
                                        } else {
                                            localStockbitBanner = refreshed?.message ?: "Gagal memperbarui sesi Stockbit."
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        localStockbitBanner = "Gagal memperbarui sesi Stockbit."
                                    } finally {
                                        localIsCheckingStockbit = false
                                    }
                                }
                            }
                        },
                        enabled = !effectiveChecking,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("settings_stockbit_refresh_session_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = EmeraldBullish, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Perbarui Sesi", style = MaterialTheme.typography.labelLarge, color = EmeraldBullish, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            localStockbitBanner?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            effectiveStatus?.let { status ->
                val circuit = status.circuitState.uppercase(Locale.US)
                val isHealthy = status.configured && status.valid && circuit == "CLOSED"
                val statusColor = when {
                    isHealthy -> EmeraldBullish
                    circuit == "TOKEN_EXPIRED" -> CoralBearish
                    else -> WarmAmber
                }
                val statusBg = when {
                    isHealthy -> EmeraldSurface.copy(alpha = 0.45f)
                    circuit == "TOKEN_EXPIRED" -> CoralSurface.copy(alpha = 0.45f)
                    else -> AmberSurface.copy(alpha = 0.55f)
                }
                Surface(
                    color = statusBg,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_stockbit_status_box")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isHealthy) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = formatStockbitCircuitLabel(status),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = statusColor
                            )
                        }
                        val detailParts = buildList {
                            add(if (status.configured) "Token terpasang" else "Token belum diatur")
                            add(if (status.valid) "Valid" else "Tidak valid")
                            status.expiresInSeconds?.takeIf { it > 0 }?.let { sec ->
                                add("Sisa ${formatStockbitRemainingDuration(sec / 60L)}")
                            }
                            status.retryAfterSeconds?.takeIf { it > 0 }?.let { sec ->
                                add("Retry ${(sec + 59) / 60}m")
                            }
                        }
                        Text(
                            text = detailParts.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                        status.message?.takeIf { it.isNotBlank() }?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(14.dp)
                )
                Text(
                    text = "Tersimpan terenkripsi di perangkat dan tidak ikut diekspor ke Backup JSON.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showStockbitGuide = !showStockbitGuide }
                            .testTag("settings_stockbit_guide_toggle"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Cara Ambil Token (4 Langkah)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = ElectricCyan
                            )
                        }
                        Icon(
                            imageVector = if (showStockbitGuide) {
                                Icons.Rounded.KeyboardArrowUp
                            } else {
                                Icons.Rounded.KeyboardArrowDown
                            },
                            contentDescription = if (showStockbitGuide) "Tutup panduan" else "Buka panduan",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    AnimatedVisibility(visible = showStockbitGuide) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                            Text(
                                text = "1. Login stockbit.com di browser desktop (tab Incognito).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "2. F12 → Application → Cookies → stockbit.com.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "3. Salin sb_social_access_token & sb_social_refresh_token.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "4. Tutup tab tanpa Logout, lalu Simpan & Cek Koneksi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
