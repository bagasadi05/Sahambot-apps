package com.example.ui.screens

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CandlestickChart
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.security.DeviceAuthHelper
import com.example.data.local.ExperienceMode
import com.example.ui.components.ComplianceSheetTab
import com.example.ui.components.LegalComplianceSheet
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.OnboardingHeroScrim
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import kotlinx.coroutines.launch

private data class OnboardingSlide(
    val icon: ImageVector,
    val illustrationRes: Int,
    val accent: Color,
    val badge: String,
    val title: String,
    val description: String,
    val bullets: List<String>
)

@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    experienceMode: ExperienceMode = ExperienceMode.PEMULA,
    onExperienceModeSelected: (ExperienceMode) -> Unit = {},
    syariahOnlyDefault: Boolean = false,
    onSyariahDefaultChanged: (Boolean) -> Unit = {}
) {
    val cyanAccent = ElectricCyan
    val emeraldAccent = EmeraldBullish
    val amberAccent = WarmAmber
    val slides = remember(cyanAccent, emeraldAccent, amberAccent) {
        listOf(
            OnboardingSlide(
                icon = Icons.Rounded.QueryStats,
                illustrationRes = R.drawable.img_fresh_onboarding_screener_1795834260336,
                accent = cyanAccent,
                badge = "1/3 • Screener",
                title = "Saring Saham Lebih Cepat",
                description = "Peringkat emiten BEI lewat 5 pilar kuantitatif yang transparan.",
                bullets = listOf(
                    "PowerScore 0–100 untuk tren, volume & risiko",
                    "Label Layak, Tunggu, atau Hindari",
                    "Filter Syariah DES & veto likuiditas"
                )
            ),
            OnboardingSlide(
                icon = Icons.Rounded.CandlestickChart,
                illustrationRes = R.drawable.img_fresh_onboarding_portfolio_1795834261670,
                accent = emeraldAccent,
                badge = "2/3 • Grafik & Alert",
                title = "Grafik, Jurnal & Alert",
                description = "Pantau candlestick, catat posisi, dan terima alert di HP.",
                bullets = listOf(
                    "Candlestick, RSI(14), MA & level SL/TP",
                    "Alert otomatis jam bursa 09.00–16.15 WIB",
                    "Jurnal P&L + backup JSON / CSV"
                )
            ),
            OnboardingSlide(
                icon = Icons.Rounded.VerifiedUser,
                illustrationRes = R.drawable.img_fresh_risk_shield_1795834291393,
                accent = amberAccent,
                badge = "3/3 • Risiko",
                title = "Jelas Data & Risikonya",
                description = "Alat bantu riset mandiri dengan data terbuka sebelum transaksi.",
                bullets = listOf(
                    "Data Yahoo Finance jeda ±15 menit",
                    "Alat edukasi, bukan saran investasi OJK",
                    "Keputusan transaksi di tangan Anda"
                )
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    val scope = rememberCoroutineScope()
    val isLastPage = pagerState.currentPage == slides.lastIndex
    var showComplianceSheet by remember { mutableStateOf(false) }

    Surface(
        color = ObsidianBg,
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ElevatedNavy,
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_sahambot_mark),
                                contentDescription = null,
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = "SahamBot IDX",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                if (!isLastPage) {
                    TextButton(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(slides.lastIndex) }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("onboarding_skip_button")
                    ) {
                        Text("Ke Disclaimer", color = TextSecondary)
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
            ) { page ->
                val slide = slides[page]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Clean Rounded-24dp Illustration Frame with Soft Border
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.25.dp, HairlineBorder.copy(alpha = 0.7f)),
                        colors = CardDefaults.cardColors(containerColor = SlateSurface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(208.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Image(
                                painter = painterResource(id = slide.illustrationRes),
                                contentDescription = slide.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(72.dp)
                                    .align(Alignment.BottomCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, OnboardingHeroScrim)
                                        )
                                    )
                            )
                            Surface(
                                color = SlateSurface.copy(alpha = 0.94f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, slide.accent.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = slide.icon,
                                        contentDescription = null,
                                        tint = slide.accent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = slide.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Text(
                        text = slide.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = slide.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = SlateSurface),
                        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            slide.bullets.forEach { point ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 6.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(slide.accent)
                                    )
                                    Text(
                                        text = point,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(slides.size) { idx ->
                        val active = pagerState.currentPage == idx
                        val dotWidth by animateDpAsState(
                            targetValue = if (active) 28.dp else 8.dp,
                            animationSpec = spring(),
                            label = "onboarding_dot_width"
                        )
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(if (active) ElectricCyan else HairlineBorder)
                        )
                    }
                }

                if (isLastPage) {
                    Surface(
                        color = SlateSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_quick_prefs_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Mode Tampilan",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ExperienceMode.entries.forEach { mode ->
                                        val selected = experienceMode == mode
                                        val accent = if (mode == ExperienceMode.PEMULA) EmeraldBullish else ElectricCyan
                                        Surface(
                                            onClick = { onExperienceModeSelected(mode) },
                                            color = if (selected) accent.copy(alpha = 0.20f) else SubtleSurface,
                                            shape = CircleShape,
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) accent else HairlineBorder.copy(alpha = 0.6f)
                                            ),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("onboarding_mode_${mode.name}")
                                        ) {
                                            Text(
                                                text = if (mode == ExperienceMode.PEMULA) "Pemula" else "Pro",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) accent else TextSecondary,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Filter Syariah (DES OJK)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Switch(
                                    checked = syariahOnlyDefault,
                                    onCheckedChange = onSyariahDefaultChanged,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                        checkedTrackColor = EmeraldBullish
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("onboarding_syariah_switch")
                                )
                            }
                        }
                    }

                    TextButton(
                        onClick = { showComplianceSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("onboarding_read_legal_button")
                    ) {
                        Text(
                            text = "Baca Kebijakan Privasi & Penafian OJK",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ElectricCyan
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isLastPage) {
                            onFinish()
                        } else {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLastPage) EmeraldBullish else ElectricCyan,
                        contentColor = if (isLastPage) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag(if (isLastPage) "onboarding_accept_button" else "onboarding_next_button")
                ) {
                    Text(
                        text = if (isLastPage) "Saya Mengerti & Mulai" else "Lanjut",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (showComplianceSheet) {
            LegalComplianceSheet(
                initialTab = ComplianceSheetTab.DISCLAIMER,
                onDismiss = { showComplianceSheet = false }
            )
        }
    }
}

@Composable
fun BiometricLockScreen(
    onUnlocked: () -> Unit,
    autoPrompt: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = LocalTerminalColors.current.isDark
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val pulseTransition = rememberInfiniteTransition(label = "lock_ring_pulse")
    val ringScaleState = pulseTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lock_ring_scale"
    )
    val ringAlphaState = pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lock_ring_alpha"
    )

    val keyguardLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onUnlocked()
        } else {
            errorMessage = "Verifikasi PIN/pola dibatalkan."
        }
    }

    val triggerUnlock: () -> Unit = {
        errorMessage = null
        val launchedBiometric = DeviceAuthHelper.authenticate(
            context = context,
            onSuccess = onUnlocked,
            onError = { err -> errorMessage = err }
        )
        if (!launchedBiometric) {
            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            @Suppress("DEPRECATION")
            val intent = km?.createConfirmDeviceCredentialIntent(
                "Buka SahamBot",
                "Verifikasi PIN, pola, atau sandi perangkat Anda"
            )
            if (intent != null) {
                keyguardLauncher.launch(intent)
            } else {
                // Device has no screen lock configured; allow access gracefully
                onUnlocked()
            }
        }
    }

    LaunchedEffect(autoPrompt) {
        if (autoPrompt) {
            triggerUnlock()
        }
    }

    Surface(
        color = ObsidianBg,
        modifier = modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(
                    id = if (isDark) R.drawable.img_market_hero_1795830468498
                    else R.drawable.img_header_fresh_bg_1795834258906
                ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (isDark) 0.22f else 0.72f,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = SlateSurface.copy(alpha = 0.96f)),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.30f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Brand chip header
                        Surface(
                            color = ElevatedNavy,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_sahambot_mark),
                                    contentDescription = null,
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "SahamBot Security",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary
                                )
                            }
                        }

                        // Pulsing lock emblem
                        val cyanColor = ElectricCyan
                        Box(
                            modifier = Modifier.size(94.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val scale = ringScaleState.value
                                        scaleX = scale
                                        scaleY = scale
                                        alpha = ringAlphaState.value
                                    }
                            ) {
                                drawCircle(
                                    color = cyanColor,
                                    radius = size.minDimension * 0.42f,
                                    style = Stroke(width = 2.dp.toPx())
                                )
                            }
                            Surface(
                                color = ElectricCyan.copy(alpha = 0.14f),
                                shape = CircleShape,
                                border = BorderStroke(1.2.dp, ElectricCyan.copy(alpha = 0.48f)),
                                modifier = Modifier.size(72.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Aplikasi terkunci",
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = "SahamBot Terkunci",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )

                        Text(
                            text = "Verifikasi sidik jari, wajah, atau PIN.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )

                        if (!errorMessage.isNullOrBlank()) {
                            Surface(
                                color = SubtleSurface,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CoralBearish,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }

                        Button(
                            onClick = triggerUnlock,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("unlock_biometric_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Buka Kunci",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
