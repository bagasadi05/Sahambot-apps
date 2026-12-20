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

@Composable
internal fun CollapsibleSettingsGroupHeader(
    icon: ImageVector,
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        color = if (expanded) CyanMuted.copy(alpha = 0.55f) else SlateSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) ElectricCyan.copy(alpha = 0.45f) else HairlineBorder.copy(alpha = 0.65f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = if (expanded) ElectricCyan.copy(alpha = 0.16f) else ElevatedNavy,
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (expanded) ElectricCyan else TextSecondary,
                    modifier = Modifier
                        .padding(8.dp)
                        .size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (expanded) ElectricCyan else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "Tutup bagian" else "Buka bagian",
                tint = if (expanded) ElectricCyan else TextMuted,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

internal fun formatStockbitRemainingDuration(totalMinutes: Long): String {
    if (totalMinutes <= 0L) return "0 menit"
    val days = totalMinutes / (24L * 60L)
    val remAfterDays = totalMinutes % (24L * 60L)
    val hours = remAfterDays / 60L
    val mins = remAfterDays % 60L
    return when {
        days > 0L && hours > 0L -> "${days} hari ${hours} jam"
        days > 0L -> "${days} hari"
        hours > 0L -> "${hours}j ${mins}m"
        else -> "${mins} menit"
    }
}

internal fun formatStockbitCircuitLabel(status: StockbitStatusDto): String {
    val circuit = status.circuitState.uppercase(Locale.US)
    if (status.configured && status.valid && circuit == "CLOSED") {
        return "Terhubung & Siap"
    }
    return when {
        circuit == "TOKEN_EXPIRED" -> "Token Kadaluwarsa"
        circuit == "PAYMENT_REQUIRED" -> "Butuh Akun Pro / RDN (402)"
        circuit == "CLOUDFLARE_CHALLENGE" || circuit.contains("CLOUDFLARE") -> "Terbatas Cloudflare"
        circuit == "SERVER_REQUIRED" -> "Butuh Server Pribadi"
        circuit == "RATE_LIMITED" -> "Batas Permintaan Tercapai"
        circuit == "UNREACHABLE" -> "Server Tidak Terjangkau"
        circuit == "CLOSED" && !status.configured -> "Token Belum Diatur"
        circuit == "CLOSED" && !status.valid -> "Token Tidak Valid"
        else -> "Perlu Perhatian"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsThemeModeCard(
    selectedMode: AppThemeMode,
    onThemeModeSelected: (AppThemeMode) -> Unit
) {
    val haptic = LocalHapticFeedback.current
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
                    Text("Tema Aplikasi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val selected = selectedMode == mode
                            val icon = when (mode) {
                                AppThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                                AppThemeMode.DARK -> Icons.Rounded.DarkMode
                                AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                            }
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onThemeModeSelected(mode)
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
                                    selectedContainerColor = ElectricCyan,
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
                                    .testTag("settings_theme_${mode.name}")
                            )
                        }
                    }
                }
            }
}

@Composable
internal fun SettingsOverlayFlagsCard(
    uiState: SettingsUiState,
    counterfactualObservedN: Int,
    counterfactualMinN: Int,
    onOverlayBandarChanged: (Boolean) -> Unit,
    onOverlayForensicChanged: (Boolean) -> Unit,
    onOverlayLiquidityChanged: (Boolean) -> Unit,
    onOverlaySectorRegimeChanged: (Boolean) -> Unit,
    onOverlayCalendarChanged: (Boolean) -> Unit,
    onOverlayPortfolioRiskChanged: (Boolean) -> Unit,
    onOverlayShadowModeChanged: (Boolean) -> Unit
) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("settings_overlay_flags_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Overlay Analisis & Shadow Mode (v23.1)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )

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
                            Text("Bandarmologi 3D/5D", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Broker & asing 5 sesi",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = uiState.overlayBandarEnabled,
                            onCheckedChange = onOverlayBandarChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_overlay_bandar_switch")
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
                            Text("Forensik Fundamental", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Kas OCF/FCF, utang & valuasi",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = uiState.overlayForensicEnabled,
                            onCheckedChange = onOverlayForensicChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_overlay_forensic_switch")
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
                            Text("Guard Likuiditas", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "ADTV tipis, spread & FCA/UMA",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = uiState.overlayLiquidityEnabled,
                            onCheckedChange = onOverlayLiquidityChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_overlay_liquidity_switch")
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
                            Text("Shadow Mode", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Warning & log tanpa ubah v1",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = uiState.overlayShadowMode,
                            onCheckedChange = onOverlayShadowModeChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = WarmAmber,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_overlay_shadow_switch")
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
                            Text("Regime Sektor", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "MA20 & RS20D per sektor IDX",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = uiState.overlaySectorRegimeEnabled,
                            onCheckedChange = onOverlaySectorRegimeChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_overlay_sector_regime_switch")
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
                            Text("Kalender Event WIB", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Ex-Date dividen & rilis laba",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = uiState.overlayCalendarEnabled,
                            onCheckedChange = onOverlayCalendarChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_overlay_calendar_switch")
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
                            Text("Guard Portofolio", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Beta, korelasi ≥0.7 & sektor >40%",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = uiState.overlayPortfolioRiskEnabled,
                            onCheckedChange = onOverlayPortfolioRiskChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_overlay_portfolio_risk_switch")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))

                    val isCounterfactualReady = counterfactualObservedN >= counterfactualMinN
                    val readinessColor = if (isCounterfactualReady) EmeraldBullish else WarmAmber
                    val readinessSurface = if (isCounterfactualReady) EmeraldSurface.copy(alpha = 0.5f) else AmberSurface.copy(alpha = 0.55f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_shadow_counterfactual_status"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Kesiapan Counterfactual Shadow Mode",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (isCounterfactualReady) {
                                    "$counterfactualObservedN/$counterfactualMinN trade — enforcement defensif siap"
                                } else {
                                    "$counterfactualObservedN/$counterfactualMinN trade — butuh $counterfactualMinN untuk unlock"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Surface(
                            color = readinessSurface,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.75.dp, readinessColor.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .semantics(mergeDescendants = true) {}
                                .testTag("settings_shadow_counterfactual_badge")
                        ) {
                            Text(
                                text = if (isCounterfactualReady) {
                                    "Siap ($counterfactualObservedN/$counterfactualMinN)"
                                } else {
                                    "Shadow ($counterfactualObservedN/$counterfactualMinN)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = readinessColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
}

@Composable
internal fun SettingsPrivacySecurityCard(
    hidePortfolioBalance: Boolean,
    appLockEnabled: Boolean,
    isDeviceAuthReady: Boolean,
    onHideBalanceChanged: (Boolean) -> Unit,
    onAppLockChanged: (Boolean) -> Unit
) {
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
                    Text("Privasi & Keamanan", style = MaterialTheme.typography.titleMedium, color = TextPrimary)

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
                            Text("Sembunyikan Saldo", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "Samarkan nominal menjadi Rp ••••••",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = hidePortfolioBalance,
                            onCheckedChange = onHideBalanceChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = ElectricCyan,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_hide_balance_switch")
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
                            Text("Kunci Biometrik / PIN", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = if (isDeviceAuthReady) "Sidik jari, wajah, atau PIN" else "Aktifkan kunci layar Android dulu",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDeviceAuthReady) TextSecondary else WarmAmber
                            )
                        }
                        Switch(
                            checked = appLockEnabled,
                            enabled = isDeviceAuthReady || appLockEnabled,
                            onCheckedChange = onAppLockChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = EmeraldBullish,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ElevatedNavy,
                                uncheckedBorderColor = HairlineBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_app_lock_switch")
                        )
                    }
                }
            }
}

@Composable
internal fun SettingsBackupRestoreCard(
    isBackupBusy: Boolean,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onExportCsv: () -> Unit
) {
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
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Cadangkan & Pulihkan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(
                            text = "Watchlist, portofolio, jurnal & alert",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onExportJson() },
                            enabled = !isBackupBusy,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = ElevatedNavy,
                                contentColor = ElectricCyan
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_export_json_button")
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Ekspor JSON", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }

                        FilledTonalButton(
                            onClick = { onImportJson() },
                            enabled = !isBackupBusy,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = SubtleSurface,
                                contentColor = TextPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_import_json_button")
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Impor JSON", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    OutlinedButton(
                        onClick = { onExportCsv() },
                        enabled = !isBackupBusy,
                        shape = CircleShape,
                        border = BorderStroke(0.5.dp, HairlineBorder.copy(alpha = 0.38f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_export_csv_button")
                    ) {
                        Icon(Icons.Rounded.TableChart, contentDescription = null, tint = EmeraldBullish, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Ekspor CSV", style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
}

@Composable
internal fun SettingsOnboardingComplianceCard(
    onOpenOnboarding: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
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
                    Text("Panduan, Privasi & Diagnostik", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(
                        text = "Panduan PowerScore, privasi, OJK & diagnostik",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    OutlinedButton(
                        onClick = onOpenOnboarding,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_open_onboarding_button")
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Buka Panduan Aplikasi", style = MaterialTheme.typography.labelLarge, color = ElectricCyan, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { onOpenPrivacy() },
                        shape = CircleShape,
                        border = BorderStroke(0.5.dp, HairlineBorder.copy(alpha = 0.38f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_open_privacy_button")
                    ) {
                        Icon(Icons.Rounded.PrivacyTip, contentDescription = null, tint = EmeraldBullish, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Privasi, Data Safety & Penafian OJK", style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { onOpenDiagnostics() },
                        shape = CircleShape,
                        border = BorderStroke(0.5.dp, HairlineBorder.copy(alpha = 0.38f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_open_diagnostics_button")
                    ) {
                        Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, tint = WarmAmber, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Kesehatan & Diagnostik Rilis", style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
}
