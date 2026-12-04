package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.local.DataSourceMode
import com.example.domain.IdxMarketHours
import com.example.notifications.SahamBotMessagingService
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import kotlinx.coroutines.launch

private data class QaChecklistItem(
    val id: String,
    val title: String,
    val subtitle: String
)

private val DefaultIdxQaChecklist = listOf(
    QaChecklistItem(
        id = "scan_290_4g",
        title = "Scan 290 Saham 4G",
        subtitle = "Uji screener penuh di jaringan seluler 4G tanpa timeout atau lag"
    ),
    QaChecklistItem(
        id = "chart_scrub_4panel",
        title = "Scrubbing Grafik 4-Panel",
        subtitle = "Geser crosshair Harga, Volume, RSI & MACD mulus di layar sentuh"
    ),
    QaChecklistItem(
        id = "theme_light_dark",
        title = "Mode Terang & Gelap",
        subtitle = "Pastikan kontras teks, chip & warna sinyal tajam di kedua tema"
    ),
    QaChecklistItem(
        id = "notif_0830_wib",
        title = "Notifikasi 08:30 WIB",
        subtitle = "Verifikasi Laporan Pagi & kandidat Q5 sebelum Sesi I BEI"
    ),
    QaChecklistItem(
        id = "notif_1615_wib",
        title = "Notifikasi 16:15 WIB",
        subtitle = "Verifikasi Laporan Penutupan & Scorecard pasca tutup bursa"
    ),
    QaChecklistItem(
        id = "doze_battery",
        title = "Doze Mode/Baterai",
        subtitle = "Cek keandalan alert latar belakang saat layar terkunci / hemat daya"
    )
)

private val ProxySetupSteps = listOf(
    "Jalankan FastAPI Backend Proxy bawaan (uvicorn main:app --host 0.0.0.0 --port 8000) dan pastikan endpoint /health merespons 200 OK.",
    "Ubah Sumber Data ke \"Server Pribadi\", lalu isi Alamat Server (HTTPS atau http://<IP-LAN>:8000) serta Kunci API bila diaktifkan.",
    "Ketuk \"Uji Koneksi Server\" untuk verifikasi latensi, lalu tekan \"Simpan Pengaturan\" agar screener & grafik memakai proxy."
)

private fun isCrashlyticsSdkAvailable(): Boolean = runCatching {
    Class.forName("com.google.firebase.crashlytics.FirebaseCrashlytics")
    true
}.getOrDefault(false)

/**
 * Collapsible QA & real-device diagnostics card rendered in SettingsScreen.
 * Displays live runtime telemetry badges, FCM push sync control, an interactive 6-item
 * 2-day IDX field-test checklist, and a 3-step FastAPI Backend Proxy setup tip.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RealDeviceQaCard(
    dataSourceMode: DataSourceMode,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val marketSession = remember { IdxMarketHours.currentSession() }
    val crashlyticsSdkReady = remember { isCrashlyticsSdkAvailable() }

    var isSyncingFcm by remember { mutableStateOf(false) }
    var fcmSyncStatus by rememberSaveable { mutableStateOf<String?>(null) }
    var fcmSyncSuccess by rememberSaveable { mutableStateOf(false) }

    val checkedState = rememberSaveable(
        saver = listSaver(
            save = { state -> state.value.toList() },
            restore = { saved -> mutableStateOf(saved.toSet()) }
        )
    ) {
        mutableStateOf(emptySet<String>())
    }

    val completedCount = checkedState.value.size
    val totalCount = DefaultIdxQaChecklist.size
    val allChecked = completedCount == totalCount

    val isServerMode = dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER
    val dataSourceLabel = when (dataSourceMode) {
        DataSourceMode.STANDALONE_YAHOO -> "Standalone (HP)"
        DataSourceMode.SAHAM_BOT_SERVER -> "Server Pribadi"
    }
    val dataSourceAccent = when (dataSourceMode) {
        DataSourceMode.STANDALONE_YAHOO -> EmeraldBullish
        DataSourceMode.SAHAM_BOT_SERVER -> ElectricCyan
    }
    val appVersionLabel = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • ${if (BuildConfig.DEBUG) "DEBUG" else "REL"}"
    val sessionAccent = if (marketSession.isOpen) EmeraldBullish else WarmAmber
    val crashlyticsValue = if (crashlyticsSdkReady) "Firebase + Lokal" else "Telemetri Lokal"
    val fcmPushValue = if (isServerMode) "Siap (Server)" else "Lokal (HP)"
    val fcmPushAccent = if (isServerMode) EmeraldBullish else WarmAmber

    CollapsibleProSection(
        title = "Diagnostik & Uji HP Fisik (QA)",
        badge = "$completedCount/$totalCount QA",
        badgeColor = if (allChecked) EmeraldBullish else ElectricCyan,
        initiallyExpanded = initiallyExpanded,
        modifier = modifier.testTag("settings_real_device_qa_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Status Runtime Langsung",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("qa_runtime_badges_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QaRuntimeBadge(
                    icon = Icons.Rounded.CloudQueue,
                    label = "Mode Sumber Data",
                    value = dataSourceLabel,
                    accentColor = dataSourceAccent,
                    modifier = Modifier.testTag("qa_badge_data_source")
                )
                QaRuntimeBadge(
                    icon = Icons.Rounded.Info,
                    label = "Versi App",
                    value = appVersionLabel,
                    accentColor = ElectricCyan,
                    modifier = Modifier.testTag("qa_badge_app_version")
                )
                QaRuntimeBadge(
                    icon = Icons.Rounded.Schedule,
                    label = "Status Sesi BEI/XIDX",
                    value = marketSession.label,
                    accentColor = sessionAccent,
                    modifier = Modifier.testTag("qa_badge_idx_session")
                )
                QaRuntimeBadge(
                    icon = Icons.Rounded.BugReport,
                    label = "Crashlytics Aktif",
                    value = crashlyticsValue,
                    accentColor = EmeraldBullish,
                    modifier = Modifier.testTag("qa_badge_crashlytics")
                )
                QaRuntimeBadge(
                    icon = Icons.Rounded.NotificationsActive,
                    label = "Push FCM",
                    value = fcmPushValue,
                    accentColor = fcmPushAccent,
                    modifier = Modifier.testTag("qa_badge_fcm_push")
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (!isSyncingFcm) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isSyncingFcm = true
                            fcmSyncStatus = null
                            coroutineScope.launch {
                                val result = SahamBotMessagingService.syncCurrentTokenToServer(context)
                                fcmSyncSuccess = result.isSuccess
                                fcmSyncStatus = result.fold(
                                    onSuccess = { it },
                                    onFailure = { it.message ?: "Gagal sinkronisasi token Push FCM." }
                                )
                                isSyncingFcm = false
                            }
                        }
                    },
                    enabled = isServerMode && !isSyncingFcm,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isServerMode) ElectricCyan.copy(alpha = 0.55f) else HairlineBorder.copy(alpha = 0.5f)
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isServerMode) ElectricCyan.copy(alpha = 0.10f) else SubtleSurface,
                        contentColor = ElectricCyan,
                        disabledContainerColor = SubtleSurface.copy(alpha = 0.6f),
                        disabledContentColor = TextMuted
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .testTag("qa_fcm_sync_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isSyncingFcm) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = ElectricCyan
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = if (isSyncingFcm) {
                                "Menyinkronkan Token Push FCM..."
                            } else {
                                "Sinkronkan Token Push FCM ke Server"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                fcmSyncStatus?.let { statusMessage ->
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (fcmSyncSuccess) EmeraldBullish else WarmAmber,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .testTag("qa_fcm_sync_status")
                    )
                }
            }

            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Checklist Uji Lapangan 2 Hari BEI",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Ketuk setiap skenario setelah diverifikasi di HP fisik",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }

                if (completedCount > 0) {
                    Surface(
                        color = SubtleSurface,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                checkedState.value = emptySet()
                            }
                            .testTag("qa_checklist_reset_button")
                    ) {
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DefaultIdxQaChecklist.forEach { item ->
                    val isChecked = checkedState.value.contains(item.id)
                    QaChecklistRow(
                        item = item,
                        checked = isChecked,
                        onToggle = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            checkedState.value = if (isChecked) {
                                checkedState.value - item.id
                            } else {
                                checkedState.value + item.id
                            }
                        }
                    )
                }
            }

            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))

            Surface(
                color = ElevatedNavy,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("qa_proxy_tip_card")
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
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Hubungkan FastAPI Backend Proxy (3 Langkah)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }

                    ProxySetupSteps.forEachIndexed { index, stepText ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Surface(
                                color = ElectricCyan.copy(alpha = 0.16f),
                                shape = CircleShape,
                                border = BorderStroke(0.75.dp, ElectricCyan.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = ElectricCyan,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = stepText,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QaRuntimeBadge(
    icon: ImageVector,
    label: String,
    value: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val containerColor = when (accentColor) {
        EmeraldBullish -> EmeraldSurface.copy(alpha = 0.42f)
        WarmAmber -> AmberSurface.copy(alpha = 0.42f)
        else -> ElevatedNavy
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(0.85.dp, accentColor.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(15.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun QaChecklistRow(
    item: QaChecklistItem,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        color = if (checked) EmeraldSurface.copy(alpha = 0.32f) else SubtleSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (checked) EmeraldBullish.copy(alpha = 0.45f) else HairlineBorder.copy(alpha = 0.65f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onToggle)
            .minimumInteractiveComponentSize()
            .semantics {
                role = Role.Checkbox
                stateDescription = if (checked) "Selesai" else "Belum dicek"
            }
            .testTag("qa_checklist_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (checked) "Terverifikasi" else "Belum terverifikasi",
                tint = if (checked) EmeraldBullish else TextMuted,
                modifier = Modifier.size(20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (checked) TextSecondary else TextPrimary,
                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}
