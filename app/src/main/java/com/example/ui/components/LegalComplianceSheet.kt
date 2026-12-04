package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ai.getAppCheckStatus
import com.example.data.remote.CircuitBreakerState
import com.example.data.remote.YahooFinanceClient
import com.example.security.ProductionDiagnostics
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import com.example.workers.PriceAlertWorkScheduler

enum class ComplianceSheetTab(val index: Int, val label: String) {
    PRIVACY(0, "Privasi"),
    DISCLAIMER(1, "Penafian OJK"),
    DIAGNOSTICS(2, "Diagnostik")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalComplianceSheet(
    initialTab: ComplianceSheetTab = ComplianceSheetTab.PRIVACY,
    onDismiss: () -> Unit,
    onOpenBatterySettings: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.index) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copiedNotice by remember { mutableStateOf(false) }
    var diagRefreshTick by remember { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = SlateSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Transparansi, Privasi & Kesehatan Rilis",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            // 3-tab segmented switcher
            val isDark = LocalTerminalColors.current.isDark
            Surface(
                color = if (isDark) SubtleSurface else ElevatedNavy.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ComplianceSheetTab.entries.forEach { tab ->
                        val active = selectedTab == tab.index
                        Surface(
                            color = when {
                                !active -> Color.Transparent
                                isDark -> ElectricCyan.copy(alpha = 0.22f)
                                else -> SlateSurface
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = if (active) BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)) else null,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .semantics {
                                    role = Role.Tab
                                    selected = active
                                }
                                .clickable { selectedTab = tab.index }
                                .testTag("compliance_tab_${tab.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) ElectricCyan else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            when (selectedTab) {
                ComplianceSheetTab.PRIVACY.index -> {
                    PrivacyAndDataSafetyContent()
                }
                ComplianceSheetTab.DISCLAIMER.index -> {
                    FinancialDisclaimerContent()
                }
                else -> {
                    val appCheckStatus = remember(context, diagRefreshTick) { getAppCheckStatus(context) }
                    val marketHealth = remember(diagRefreshTick) { YahooFinanceClient.diagnosticsSnapshot() }
                    val workerHealth = remember(context, diagRefreshTick) { PriceAlertWorkScheduler.getWorkerHealth(context) }
                    val recentEvents = remember(diagRefreshTick) { ProductionDiagnostics.getRecentEvents() }

                    DiagnosticsContent(
                        appCheckMode = appCheckStatus.modeLabel,
                        appCheckOk = appCheckStatus.isConfigured,
                        appCheckDetail = appCheckStatus.detail,
                        marketState = marketHealth.circuitState,
                        cacheHitRatePct = marketHealth.cacheHitRatePct,
                        cacheHits = marketHealth.cacheHits,
                        staleFallbacks = marketHealth.staleFallbacks,
                        networkErrors = marketHealth.networkErrors,
                        workerLastRun = workerHealth.lastRunLabel,
                        workerOutcome = workerHealth.lastOutcomeLabel,
                        isBatteryOptimized = workerHealth.isBatteryOptimized,
                        eventsCount = recentEvents.size,
                        crashCount = recentEvents.count { it.level == "CRASH" },
                        latestEventPreview = recentEvents.firstOrNull()?.let {
                            "[${it.timestampWib}] ${it.level}/${it.category}: ${it.message}"
                        },
                        copiedNotice = copiedNotice,
                        onOpenBatterySettings = onOpenBatterySettings,
                        onCopyReport = {
                            val report = ProductionDiagnostics.buildShareableReport(
                                appCheckStatus = appCheckStatus,
                                marketHealth = marketHealth,
                                workerHealth = workerHealth
                            )
                            clipboard.setText(AnnotatedString(report))
                            copiedNotice = true
                        },
                        onClearLogs = {
                            ProductionDiagnostics.clearLogs()
                            copiedNotice = false
                            diagRefreshTick++
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PrivacyAndDataSafetyContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ComplianceInfoCard(
            icon = Icons.Rounded.PrivacyTip,
            iconTint = ElectricCyan,
            title = "Kebijakan Privasi & Penyimpanan Lokal",
            bullets = listOf(
                "Data portofolio, watchlist, jurnal P&L, alert harga, dan catatan Anda disimpan lokal di perangkat (Room Database & DataStore).",
                "Sinkronisasi cloud ke Firebase Firestore bersifat opsional dan hanya aktif setelah Anda masuk secara eksplisit dengan akun Google.",
                "Aplikasi tidak meminta akses kontak, lokasi, kamera, galeri, maupun kredensial akun sekuritas/broker Anda."
            )
        )
        ComplianceInfoCard(
            icon = Icons.Rounded.HealthAndSafety,
            iconTint = EmeraldBullish,
            title = "Ringkasan Google Play Data Safety",
            bullets = listOf(
                "Enkripsi Transit: Seluruh lalu lintas API, AI, dan cloud menggunakan HTTPS/TLS terenkripsi.",
                "Penggunaan AI (Gemini via Firebase AI Logic): Hanya ringkasan angka indikator saham/posisi yang dikirim saat Anda menekan tombol analisis AI.",
                "Tanpa Iklan & Pelacak: Tidak ada SDK iklan, tidak ada penjualan data pribadi, dan Anda dapat mengekspor/menghapus seluruh data kapan saja."
            )
        )
    }
}

@Composable
private fun FinancialDisclaimerContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            color = AmberSurface.copy(alpha = 0.72f),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Gavel,
                        contentDescription = null,
                        tint = WarmAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Penafian Risiko & Status Regulasi",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                Text(
                    text = "SahamBot IDX adalah perangkat lunak edukasi & pendukung keputusan (decision-support) kuantitatif. SahamBot BUKAN Penasihat Investasi berizin OJK, BUKAN Perantara Pedagang Efek (broker), dan tidak pernah mengeksekusi order jual/beli otomatis.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary
                )
            }
        }

        ComplianceInfoCard(
            icon = Icons.Rounded.Gavel,
            iconTint = CoralBearish,
            title = "Batasan Data & Tanggung Jawab Pengguna",
            bullets = listOf(
                "Keterlambatan Data: Sumber data publik Yahoo Finance memiliki jeda ±15 menit pada jam perdagangan BEI dan dapat mengalami pembatasan laju (rate-limit).",
                "Kinerja Masa Lalu: Hasil backtest historis, PowerScore, dan ringkasan AI tidak menjamin imbal hasil di masa depan.",
                "DYOR (Do Your Own Research): Seluruh keputusan beli, jual, cut loss, serta pengelolaan risiko investasi sepenuhnya menjadi tanggung jawab pribadi pengguna."
            )
        )
    }
}

@Composable
private fun DiagnosticsContent(
    appCheckMode: String,
    appCheckOk: Boolean,
    appCheckDetail: String,
    marketState: CircuitBreakerState,
    cacheHitRatePct: Int,
    cacheHits: Int,
    staleFallbacks: Int,
    networkErrors: Int,
    workerLastRun: String,
    workerOutcome: String,
    isBatteryOptimized: Boolean,
    eventsCount: Int,
    crashCount: Int,
    latestEventPreview: String?,
    copiedNotice: Boolean,
    onOpenBatterySettings: (() -> Unit)?,
    onCopyReport: () -> Unit,
    onClearLogs: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            color = SubtleSurface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DiagRow(
                    label = "Versi & Build",
                    value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • ${if (BuildConfig.DEBUG) "Debug" else "Release"}",
                    valueColor = TextPrimary
                )
                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                DiagRow(
                    label = "Firebase App Check",
                    value = appCheckMode,
                    valueColor = if (appCheckOk) EmeraldBullish else WarmAmber
                )
                Text(
                    text = appCheckDetail,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                DiagRow(
                    label = "Status Feed Yahoo",
                    value = marketState.label,
                    valueColor = if (marketState == CircuitBreakerState.CLOSED) EmeraldBullish else WarmAmber
                )
                DiagRow(
                    label = "Efisiensi Cache",
                    value = "$cacheHitRatePct% hit ($cacheHits) • Fallback $staleFallbacks • Err $networkErrors",
                    valueColor = ElectricCyan
                )
                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                DiagRow(
                    label = "Alert Latar Belakang",
                    value = "$workerOutcome ($workerLastRun)",
                    valueColor = TextPrimary
                )
                DiagRow(
                    label = "Log Diagnostik Lokal",
                    value = "$eventsCount entri ($crashCount crash)",
                    valueColor = if (crashCount > 0) CoralBearish else EmeraldBullish
                )
            }
        }

        if (isBatteryOptimized && onOpenBatterySettings != null) {
            Surface(
                color = AmberSurface.copy(alpha = 0.65f),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f))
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
                            imageVector = Icons.Rounded.BatteryAlert,
                            contentDescription = null,
                            tint = WarmAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Pengoptimalan Baterai OS Aktif",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = "Android membatasi tugas latar belakang saat layar mati. Agar alert harga BEI tetap tepat waktu, pilih 'Tidak Dibatasi' di menu Baterai pada Info Aplikasi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedButton(
                        onClick = onOpenBatterySettings,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, tint = WarmAmber, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Buka Info Aplikasi & Baterai", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    }
                }
            }
        }

        if (!latestEventPreview.isNullOrBlank()) {
            Surface(
                color = CoralSurface.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.35f))
            ) {
                Text(
                    text = latestEventPreview,
                    style = MonoLabelSmallStyle,
                    color = TextPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp)
                )
            }
        }

        if (copiedNotice) {
            Surface(
                color = EmeraldSurface.copy(alpha = 0.65f),
                shape = MaterialTheme.shapes.small
            ) {
                Text(
                    text = "Laporan diagnostik (bebas PII/rahasia) disalin ke clipboard.",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldBullish,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = onCopyReport,
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = CyanMuted,
                    contentColor = ElectricCyan
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("copy_diagnostics_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Salin Laporan", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onClearLogs,
                enabled = eventsCount > 0,
                shape = CircleShape,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("clear_diagnostics_button")
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Bersihkan log diagnostik", modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Hapus Log", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
    }
}

@Composable
private fun ComplianceInfoCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    bullets: List<String>
) {
    Surface(
        color = SubtleSurface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
            bullets.forEach { line ->
                Text(
                    text = "• $line",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}
