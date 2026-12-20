package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ai.AiChatMessage
import com.example.ai.AiPortfolioAudit
import com.example.ai.AiScreenerBriefing
import com.example.ai.AiScreenerPick
import com.example.ai.AiStockDecision
import com.example.ai.AiUiState
import com.example.ai.AiVerdict
import com.example.data.local.TradingProfile
import com.example.domain.BeiPricing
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
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber

private val AI_HEADING_REGEX = Regex("^\\s*#{1,6}\\s+(.*)$")
private val AI_BULLET_REGEX = Regex("^\\s*[-*+]\\s+(.*)$")
private val AI_NUMBERED_REGEX = Regex("^\\s*(\\d+\\.)\\s+(.*)$")
private val AI_MULTI_NEWLINE_REGEX = Regex("\n{3,}")
private val AI_QUICK_CHAT_PROMPTS = listOf(
    "Layak beli di harga sekarang?",
    "Kapan wajib jual atau cut loss?",
    "Cocok untuk swing berapa hari?"
)

/**
 * Lightweight Compose Markdown renderer for Gemini AI prose.
 * Converts **bold**, *italic*, `inline code`, ### headings, and leading - / * bullets
 * into clean styled AnnotatedString with zero raw markdown stars (**) left visible.
 */
fun formatCleanAiMarkdown(raw: String): AnnotatedString {
    if (raw.isBlank()) return AnnotatedString("")
    val normalized = raw
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .replace(AI_MULTI_NEWLINE_REGEX, "\n\n")
        .trim()

    val lines = normalized.split("\n")
    return buildAnnotatedString {
        lines.forEachIndexed { index, rawLine ->
            val trimmedEnd = rawLine.trimEnd()
            val headingMatch = AI_HEADING_REGEX.matchEntire(trimmedEnd)
            val bulletMatch = AI_BULLET_REGEX.matchEntire(trimmedEnd)
            val numberedMatch = AI_NUMBERED_REGEX.matchEntire(trimmedEnd)

            when {
                headingMatch != null -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInlineAiMarkdown(headingMatch.groupValues[1].trim())
                    }
                }
                bulletMatch != null -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append("• ")
                    }
                    appendInlineAiMarkdown(bulletMatch.groupValues[1].trim())
                }
                numberedMatch != null -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append("${numberedMatch.groupValues[1]} ")
                    }
                    appendInlineAiMarkdown(numberedMatch.groupValues[2].trim())
                }
                else -> {
                    appendInlineAiMarkdown(trimmedEnd)
                }
            }

            if (index < lines.lastIndex) {
                append("\n")
            }
        }
    }
}

@Composable
private fun rememberCleanAiMarkdown(raw: String): AnnotatedString {
    return remember(raw) { formatCleanAiMarkdown(raw) }
}

private fun AnnotatedString.Builder.appendInlineAiMarkdown(text: String) {
    var i = 0
    val len = text.length
    while (i < len) {
        // Bold: **text** or __text__
        if (i + 1 < len && ((text[i] == '*' && text[i + 1] == '*') || (text[i] == '_' && text[i + 1] == '_'))) {
            val marker = text.substring(i, i + 2)
            val closeIdx = text.indexOf(marker, startIndex = i + 2)
            if (closeIdx > i + 2) {
                val inner = text.substring(i + 2, closeIdx)
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    appendInlineAiMarkdown(inner)
                }
                i = closeIdx + 2
                continue
            } else {
                // Strip stray unmatched ** so zero raw markdown stars remain visible
                i += 2
                continue
            }
        }

        // Inline code: `code`
        if (text[i] == '`') {
            val closeIdx = text.indexOf('`', startIndex = i + 1)
            if (closeIdx > i + 1) {
                val inner = text.substring(i + 1, closeIdx)
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                ) {
                    append(inner)
                }
                i = closeIdx + 1
                continue
            } else {
                i += 1
                continue
            }
        }

        // Italic: *text* (only when not followed by whitespace)
        if (text[i] == '*' && i + 1 < len && !text[i + 1].isWhitespace()) {
            val closeIdx = text.indexOf('*', startIndex = i + 1)
            if (closeIdx > i + 1 && !text[closeIdx - 1].isWhitespace()) {
                val inner = text.substring(i + 1, closeIdx)
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    appendInlineAiMarkdown(inner)
                }
                i = closeIdx + 1
                continue
            }
        }

        append(text[i])
        i += 1
    }
}

@Composable
private fun aiAccentBorder(): BorderStroke {
    return BorderStroke(
        width = 1.dp,
        color = ElectricCyan.copy(alpha = 0.28f)
    )
}

@Composable
private fun verdictColors(verdict: AiVerdict): Pair<Color, Color> {
    return when (verdict) {
        AiVerdict.STRONG_BUY, AiVerdict.BUY -> EmeraldBullish to EmeraldSurface
        AiVerdict.HOLD -> WarmAmber to AmberSurface
        AiVerdict.TAKE_PROFIT, AiVerdict.SELL -> CoralBearish to CoralSurface
    }
}

@Composable
private fun profileStyle(profile: TradingProfile): Pair<Color, ImageVector> = when (profile) {
    TradingProfile.DEFENSIVE -> EmeraldBullish to Icons.Rounded.Shield
    TradingProfile.SWING -> ElectricCyan to Icons.AutoMirrored.Rounded.ShowChart
    TradingProfile.AGGRESSIVE -> WarmAmber to Icons.Rounded.Bolt
}

@Composable
fun AiTradingProfileSelector(
    selectedProfile: TradingProfile,
    onSelectProfile: (TradingProfile) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val (activeAccent, _) = profileStyle(selectedProfile)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_trading_profile_selector"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (!compact) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Profil Risiko Gemini",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Text(
                    text = "R:R ≥ ${selectedProfile.minNetRiskReward}x • Risiko ${(selectedProfile.riskScale * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = activeAccent
                )
            }
        }

        val isDark = LocalTerminalColors.current.isDark
        Surface(
            color = if (isDark) SubtleSurface else ElevatedNavy.copy(alpha = 0.62f),
            shape = RoundedCornerShape(14.dp),
            border = null,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TradingProfile.entries.forEach { profile ->
                    val isSelected = profile == selectedProfile
                    val (accent, icon) = profileStyle(profile)
                    val bgColor by animateColorAsState(
                        targetValue = when {
                            !isSelected -> Color.Transparent
                            isDark -> accent.copy(alpha = 0.22f)
                            else -> SlateSurface
                        },
                        animationSpec = spring(),
                        label = "profile_bg_${profile.name}"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) accent else TextSecondary,
                        animationSpec = spring(),
                        label = "profile_content_${profile.name}"
                    )

                    Surface(
                        color = bgColor,
                        shape = RoundedCornerShape(10.dp),
                        shadowElevation = if (isSelected && !isDark) 1.5.dp else 0.dp,
                        border = if (isSelected) BorderStroke(1.dp, accent.copy(alpha = 0.45f)) else null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .semantics {
                                role = Role.Tab
                                selected = isSelected
                            }
                            .clickable { if (!isSelected) onSelectProfile(profile) }
                            .testTag("ai_profile_option_${profile.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(
                                text = profile.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (!compact) {
            Text(
                text = "Skor ≥ ${selectedProfile.minPowerScoreRiskOn}/${selectedProfile.minPowerScoreDefensive} · ${selectedProfile.shortDesc}",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiStockDecisionCard(
    ticker: String,
    decisionState: AiUiState<AiStockDecision>,
    chatMessages: List<AiChatMessage>,
    isChatStreaming: Boolean,
    chatError: String?,
    canRetryChat: Boolean = false,
    onRetryChat: () -> Unit = {},
    selectedProfile: TradingProfile = TradingProfile.SWING,
    onSelectProfile: ((TradingProfile) -> Unit)? = null,
    onAnalyzeClick: (forceRefresh: Boolean) -> Unit,
    onSendChatQuestion: (String) -> Unit,
    onOpenLotCalculator: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var chatInput by remember(ticker) { mutableStateOf("") }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_stock_decision_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = aiAccentBorder()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Card Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(
                                brush = Brush.linearGradient(
                                    listOf(CyanMuted, VioletPoc.copy(alpha = 0.35f))
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_ai_spark_mark),
                            contentDescription = "AI Analisator Gemini",
                            tint = ElectricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Analis AI • $ticker",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "5 Pilar • Teknikal • Fundamental",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }

                if (decisionState is AiUiState.Success) {
                    IconButton(
                        onClick = { onAnalyzeClick(true) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("ai_refresh_stock_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Perbarui analisis AI",
                            tint = ElectricCyan
                        )
                    }
                }
            }

            if (onSelectProfile != null) {
                AiTradingProfileSelector(
                    selectedProfile = selectedProfile,
                    onSelectProfile = onSelectProfile,
                    compact = false
                )
            }

            when (decisionState) {
                AiUiState.Idle -> {
                    Button(
                        onClick = { onAnalyzeClick(false) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("ai_analyze_stock_button")
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_ai_spark_mark),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = "Analisis Keputusan AI",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                AiUiState.Loading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LinearProgressIndicator(
                            color = ElectricCyan,
                            trackColor = ElevatedNavy,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Menganalisis $ticker...",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                is AiUiState.Error -> {
                    Surface(
                        color = CoralSurface.copy(alpha = 0.4f),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.5f))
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
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = CoralBearish,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Analisis Gemini Gagal",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = CoralBearish
                                )
                            }
                            Text(
                                text = decisionState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                            FilledTonalButton(
                                onClick = { onAnalyzeClick(true) },
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = SlateSurface,
                                    contentColor = ElectricCyan
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ai_retry_stock_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Coba Lagi", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                is AiUiState.Success -> {
                    val decision = decisionState.data
                    val (fg, bg) = verdictColors(decision.verdict)

                    // (a) Verdict + Confidence Header
                    Surface(
                        color = bg.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, fg.copy(alpha = 0.30f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = fg,
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = decision.verdict.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                        )
                                    }
                                    Surface(
                                        color = ElevatedNavy,
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = "Keyakinan ${decision.confidencePct}% • ${decision.profileLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricCyan,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${decision.horizonLabel} • ${decision.generatedAtWib}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    // (b) Ringkasan Eksekutif (Compact 3-line preview with expand toggle)
                    var expandAiSummary by remember(decision.executiveSummary) { mutableStateOf(false) }
                    val isLongSummary = decision.executiveSummary.length > 180
                    Surface(
                        color = SubtleSurface,
                        shape = MaterialTheme.shapes.medium,
                        border = null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Ringkasan",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                            Text(
                                text = rememberCleanAiMarkdown(decision.executiveSummary),
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                textAlign = TextAlign.Start,
                                color = TextPrimary,
                                maxLines = if (expandAiSummary || !isLongSummary) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (isLongSummary) {
                                Text(
                                    text = if (expandAiSummary) "Ringkas" else "Selengkapnya",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ElectricCyan,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { expandAiSummary = !expandAiSummary }
                                        .padding(vertical = 2.dp)
                                )
                            }
                        }
                    }

                    // Strict Guardrail Banner (when Veto / Syariah / Min R:R blocked a Buy signal)
                    if (decision.guardrailApplied && !decision.guardrailReason.isNullOrBlank()) {
                        Surface(
                            color = CoralSurface.copy(alpha = 0.72f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.40f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_guardrail_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = "Pengaman otomatis aktif",
                                    tint = CoralBearish,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(18.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Pengaman Ketat Aktif (Auto-Hold/Blokir)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = CoralBearish
                                    )
                                    Text(
                                        text = rememberCleanAiMarkdown(decision.guardrailReason),
                                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                        textAlign = TextAlign.Start,
                                        color = TextPrimary,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    // (c) Rencana Aksi (Entry / SL / TP Grid + Auto Lot Sizing)
                    Surface(
                        color = SubtleSurface,
                        shape = MaterialTheme.shapes.medium,
                        border = null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Rencana Aksi Beli / Jual",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                            Text(
                                text = rememberCleanAiMarkdown(decision.buySellActionPlan),
                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                                textAlign = TextAlign.Start,
                                color = TextPrimary,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val isLargeFont = LocalDensity.current.fontScale >= 1.4f
                            HorizontalDivider(color = HairlineBorder)
                            if (isLargeFont) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AiGuidanceCell("Area Beli", decision.entryGuidance, ElectricCyan, Modifier.weight(1f))
                                        AiGuidanceCell("Batas SL", decision.stopLossGuidance, CoralBearish, Modifier.weight(1f))
                                    }
                                    AiGuidanceCell("Target TP", decision.takeProfitGuidance, EmeraldBullish, Modifier.fillMaxWidth())
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AiGuidanceCell("Area Beli", decision.entryGuidance, ElectricCyan, Modifier.weight(1f))
                                    AiGuidanceCell("Batas SL", decision.stopLossGuidance, CoralBearish, Modifier.weight(1f))
                                    AiGuidanceCell("Target TP", decision.takeProfitGuidance, EmeraldBullish, Modifier.weight(1f))
                                }
                            }

                            if (decision.recommendedLots > 0 || decision.netRiskRewardRatio > 0.0) {
                                HorizontalDivider(color = HairlineBorder)
                                val lotsValue = if (decision.recommendedLots > 0) "${decision.recommendedLots} lot" else "0 lot (Tahan)"
                                val lotsColor = if (decision.recommendedLots > 0) EmeraldBullish else WarmAmber
                                val capitalValue = if (decision.estimatedCapitalIdr > 0.0) BeiPricing.formatIdr(decision.estimatedCapitalIdr) else "-"
                                val rrValue = if (decision.netRiskRewardRatio > 0.0) BeiPricing.formatDecimal(decision.netRiskRewardRatio, "x") else "n/a"
                                val rrColor = if (decision.netRiskRewardRatio >= 1.5) EmeraldBullish else WarmAmber
                                if (isLargeFont) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            AiGuidanceCell("Lot Otomatis", lotsValue, lotsColor, Modifier.weight(1f))
                                            AiGuidanceCell("Net R:R", rrValue, rrColor, Modifier.weight(1f))
                                        }
                                        AiGuidanceCell("Estimasi Kas", capitalValue, TextPrimary, Modifier.fillMaxWidth())
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AiGuidanceCell("Lot Otomatis", lotsValue, lotsColor, Modifier.weight(1f))
                                        AiGuidanceCell("Estimasi Kas", capitalValue, TextPrimary, Modifier.weight(1f))
                                        AiGuidanceCell("Net R:R", rrValue, rrColor, Modifier.weight(1f))
                                    }
                                }
                                if (onOpenLotCalculator != null) {
                                    FilledTonalButton(
                                        onClick = onOpenLotCalculator,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = CyanMuted,
                                            contentColor = ElectricCyan
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("ai_open_lot_calculator_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Calculate,
                                            contentDescription = null,
                                            tint = ElectricCyan,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(
                                            text = "Sesuaikan & Simpan di Kalkulator Lot BEI",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ElectricCyan
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bull / Base / Bear Scenario Matrix
                    if (decision.bullScenario.isNotBlank() || decision.baseScenario.isNotBlank() || decision.bearScenario.isNotBlank()) {
                        Surface(
                            color = SubtleSurface,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_scenarios_box")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Skenario Harga (Bull / Base / Bear)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary
                                )
                                if (decision.bullScenario.isNotBlank()) {
                                    ScenarioRow("BULL", decision.bullScenario, EmeraldBullish)
                                }
                                if (decision.baseScenario.isNotBlank()) {
                                    ScenarioRow("BASE", decision.baseScenario, ElectricCyan)
                                }
                                if (decision.bearScenario.isNotBlank()) {
                                    ScenarioRow("BEAR", decision.bearScenario, CoralBearish)
                                }
                            }
                        }
                    }

                    // (d) Alasan Utama & Peringatan Risiko (Subtle Tinted Sub-Containers)
                    if (decision.bullishDrivers.isNotEmpty()) {
                        Surface(
                            color = EmeraldSurface.copy(alpha = 0.28f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.24f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Alasan Utama & Faktor Pendukung (+)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldBullish
                                )
                                decision.bullishDrivers.forEach { bullet ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircleOutline,
                                            contentDescription = null,
                                            tint = EmeraldBullish,
                                            modifier = Modifier
                                                .padding(top = 3.dp)
                                                .size(15.dp)
                                        )
                                        Text(
                                            text = rememberCleanAiMarkdown(bullet),
                                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                            textAlign = TextAlign.Start,
                                            color = TextPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (decision.riskWarnings.isNotEmpty()) {
                        Surface(
                            color = AmberSurface.copy(alpha = 0.28f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Peringatan Risiko (!)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = WarmAmber
                                )
                                decision.riskWarnings.forEach { risk ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = WarmAmber,
                                            modifier = Modifier
                                                .padding(top = 3.dp)
                                                .size(15.dp)
                                        )
                                        Text(
                                            text = rememberCleanAiMarkdown(risk),
                                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                            textAlign = TextAlign.Start,
                                            color = TextPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Contextual Multi-Turn Chat Section (always usable once StockDetail is loaded)
            AnimatedVisibility(visible = decisionState is AiUiState.Success || chatMessages.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = HairlineBorder)
                    Text(
                        text = "Tanya Lanjut ke Analis AI",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AI_QUICK_CHAT_PROMPTS.forEach { promptText ->
                            FilterChip(
                                selected = false,
                                enabled = !isChatStreaming,
                                onClick = { onSendChatQuestion(promptText) },
                                label = { Text(promptText, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ElevatedNavy,
                                    labelColor = ElectricCyan
                                ),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }

                    chatMessages.forEach { msg ->
                        AiChatBubble(message = msg)
                    }

                    if (!chatError.isNullOrBlank()) {
                        Surface(
                            color = CoralSurface.copy(alpha = 0.45f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = CoralBearish,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = chatError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (canRetryChat && !isChatStreaming) {
                                    FilledTonalButton(
                                        onClick = onRetryChat,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = SlateSurface,
                                            contentColor = ElectricCyan
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("ai_chat_retry_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Kirim Ulang", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = chatInput,
                            onValueChange = { chatInput = it },
                            placeholder = {
                                Text("Tanya strategi $ticker (cth: entry bertahap?)", color = TextMuted)
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            enabled = !isChatStreaming,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (chatInput.isNotBlank() && !isChatStreaming) {
                                        val q = chatInput
                                        chatInput = ""
                                        onSendChatQuestion(q)
                                    }
                                }
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ElectricCyan,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = SubtleSurface,
                                unfocusedContainerColor = SubtleSurface
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ai_chat_input")
                        )
                        IconButton(
                            onClick = {
                                if (chatInput.isNotBlank() && !isChatStreaming) {
                                    val q = chatInput
                                    chatInput = ""
                                    onSendChatQuestion(q)
                                }
                            },
                            enabled = chatInput.isNotBlank() && !isChatStreaming,
                            modifier = Modifier
                                .size(48.dp)
                                .background(
                                    color = if (chatInput.isNotBlank() && !isChatStreaming) ElectricCyan else ElevatedNavy,
                                    shape = CircleShape
                                )
                                .testTag("ai_chat_send_button")
                        ) {
                            if (isChatStreaming) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Kirim pertanyaan ke AI",
                                    tint = if (chatInput.isNotBlank()) MaterialTheme.colorScheme.onPrimary else TextMuted
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = "Analisis kuantitatif • DYOR",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun AiGuidanceCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Text(text = value, style = MetricValueStyle, color = color)
    }
}

@Composable
private fun ScenarioRow(tag: String, description: String, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            color = accent.copy(alpha = 0.16f),
            shape = CircleShape
        ) {
            Text(
                text = tag,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        Text(
            text = rememberCleanAiMarkdown(description),
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
            textAlign = TextAlign.Start,
            color = TextSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AiChatBubble(message: AiChatMessage) {
    val bgColor = if (message.isUser) CyanMuted.copy(alpha = 0.65f) else ElevatedNavy
    val rawText = message.text.ifBlank { if (message.isStreaming) "Mengetik analisis..." else "" }
    Surface(
        color = bgColor,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = 1.dp,
            color = if (message.isUser) ElectricCyan.copy(alpha = 0.25f) else HairlineBorder.copy(alpha = 0.45f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = if (message.isUser) "Anda" else "Gemini AI",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (message.isUser) ElectricCyan else VioletPoc
            )
            if (message.isUser) {
                Text(
                    text = rawText,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    color = TextPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Text(
                    text = rememberCleanAiMarkdown(rawText),
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    textAlign = TextAlign.Start,
                    color = TextPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiScreenerBriefingCard(
    briefingState: AiUiState<AiScreenerBriefing>,
    canAnalyze: Boolean,
    selectedProfile: TradingProfile = TradingProfile.SWING,
    onSelectProfile: ((TradingProfile) -> Unit)? = null,
    onAnalyzeScreener: () -> Unit,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember(briefingState) { mutableStateOf(briefingState !is AiUiState.Idle) }
    val isDark = LocalTerminalColors.current.isDark
    val lightAiBrush = Brush.horizontalGradient(
        colors = listOf(CyanMuted.copy(alpha = 0.65f), VioletPoc.copy(alpha = 0.14f))
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_screener_briefing_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = if (isDark) 0.28f else 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!isDark) Modifier.background(lightAiBrush) else Modifier)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { base ->
                        if (briefingState is AiUiState.Success) {
                            base
                                .clip(MaterialTheme.shapes.medium)
                                .semantics {
                                    role = Role.Button
                                    stateDescription = if (expanded) "Terbuka" else "Tertutup"
                                }
                                .clickable { expanded = !expanded }
                        } else {
                            base
                        }
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(
                                brush = Brush.linearGradient(
                                    listOf(CyanMuted, VioletPoc.copy(alpha = 0.35f))
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_ai_spark_mark),
                            contentDescription = "Kurasi AI Gemini",
                            tint = ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = when (briefingState) {
                                is AiUiState.Success -> "Kurasi AI (${briefingState.data.topBuyPicks.size} Beli • ${briefingState.data.avoidOrSellPicks.size} Hindari)"
                                AiUiState.Loading -> "Menyaring kandidat..."
                                else -> "Kurasi AI"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        if (briefingState is AiUiState.Idle) {
                            Text(
                                text = if (canAnalyze) "Top picks & hindari otomatis" else "Menunggu pemindaian...",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }

                when (briefingState) {
                    AiUiState.Idle -> {
                        Button(
                            onClick = onAnalyzeScreener,
                            enabled = canAnalyze,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = ElevatedNavy,
                                disabledContentColor = TextMuted
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("ai_analyze_screener_button")
                        ) {
                            Text(
                                text = "Kurasi AI",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    is AiUiState.Success -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onAnalyzeScreener,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Perbarui kurasi AI screener",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { expanded = !expanded },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = if (expanded) "Tutup hasil kurasi AI" else "Buka hasil kurasi AI",
                                    tint = TextSecondary
                                )
                            }
                        }
                    }
                    else -> Unit
                }
            }

            if (onSelectProfile != null && (expanded || briefingState is AiUiState.Success)) {
                AiTradingProfileSelector(
                    selectedProfile = selectedProfile,
                    onSelectProfile = onSelectProfile,
                    compact = true
                )
            }

            AnimatedVisibility(
                visible = expanded && briefingState !is AiUiState.Idle,
                enter = expandVertically(animationSpec = spring()) + fadeIn(),
                exit = shrinkVertically(animationSpec = spring()) + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (briefingState) {
                        AiUiState.Idle -> Unit
                        AiUiState.Loading -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LinearProgressIndicator(
                                    color = ElectricCyan,
                                    trackColor = ElevatedNavy,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "Menyaring kandidat terbaik...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }

                        is AiUiState.Error -> {
                            Surface(
                                color = CoralSurface.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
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
                                            imageVector = Icons.Rounded.ErrorOutline,
                                            contentDescription = null,
                                            tint = CoralBearish,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = briefingState.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = onAnalyzeScreener,
                                        enabled = canAnalyze,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = SlateSurface,
                                            contentColor = ElectricCyan
                                        ),
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Coba Lagi", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        is AiUiState.Success -> {
                            val data = briefingState.data
                            Surface(
                                color = SubtleSurface,
                                shape = MaterialTheme.shapes.medium,
                                border = null
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Nada Pasar • ${data.generatedAtWib}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ElectricCyan
                                    )
                                    Text(
                                        text = rememberCleanAiMarkdown(data.marketTone),
                                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                                        textAlign = TextAlign.Start,
                                        color = TextPrimary,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = rememberCleanAiMarkdown(data.regimeAdvice),
                                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                        textAlign = TextAlign.Start,
                                        color = TextSecondary,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (data.sectorFocus.isNotBlank()) {
                                        HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))
                                        Text(
                                            text = rememberCleanAiMarkdown("Rotasi Sektor: ${data.sectorFocus}"),
                                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                            textAlign = TextAlign.Start,
                                            color = ElectricCyan,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }

                            ScreenerPickGroup(
                                title = "Prioritas Beli",
                                accentColor = EmeraldBullish,
                                picks = data.topBuyPicks,
                                onOpenTicker = onOpenTicker
                            )
                            ScreenerPickGroup(
                                title = "Pantau / Tunggu Konfirmasi",
                                accentColor = WarmAmber,
                                picks = data.watchCandidates,
                                onOpenTicker = onOpenTicker
                            )
                            ScreenerPickGroup(
                                title = "Hindari / Pertimbangkan Jual",
                                accentColor = CoralBearish,
                                picks = data.avoidOrSellPicks,
                                onOpenTicker = onOpenTicker
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenerPickGroup(
    title: String,
    accentColor: Color,
    picks: List<AiScreenerPick>,
    onOpenTicker: (String) -> Unit
) {
    if (picks.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = title, style = MaterialTheme.typography.labelLarge, color = accentColor)
        picks.forEach { pick ->
            Surface(
                onClick = { onOpenTicker(pick.ticker) },
                color = ElevatedNavy,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = accentColor.copy(alpha = 0.18f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = pick.ticker,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = pick.verdictTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = rememberCleanAiMarkdown(pick.rationale),
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                            textAlign = TextAlign.Start,
                            color = TextSecondary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPortfolioAuditCard(
    auditState: AiUiState<AiPortfolioAudit>,
    hasPositions: Boolean,
    selectedProfile: TradingProfile = TradingProfile.SWING,
    onSelectProfile: ((TradingProfile) -> Unit)? = null,
    onAnalyzePortfolio: () -> Unit,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!hasPositions) return

    var expanded by remember(auditState) { mutableStateOf(auditState !is AiUiState.Idle) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_portfolio_audit_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = aiAccentBorder()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { base ->
                        if (auditState is AiUiState.Success) {
                            base
                                .clip(MaterialTheme.shapes.medium)
                                .semantics {
                                    role = Role.Button
                                    stateDescription = if (expanded) "Terbuka" else "Tertutup"
                                }
                                .clickable { expanded = !expanded }
                        } else {
                            base
                        }
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .background(
                                brush = Brush.linearGradient(
                                    listOf(CyanMuted, VioletPoc.copy(alpha = 0.35f))
                                ),
                                shape = RoundedCornerShape(9.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_ai_spark_mark),
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = when (auditState) {
                                is AiUiState.Success -> "Audit AI (${auditState.data.positionAdvices.size} Posisi)"
                                AiUiState.Loading -> "Menganalisis Portofolio..."
                                else -> "Audit Portofolio AI"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (auditState is AiUiState.Idle) {
                            Text(
                                text = "Cek Hold, TP & Cut Loss",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                when (auditState) {
                    AiUiState.Idle -> {
                        FilledTonalButton(
                            onClick = onAnalyzePortfolio,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = CyanMuted,
                                contentColor = ElectricCyan
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("ai_analyze_portfolio_button")
                        ) {
                            Text(
                                text = "Audit AI",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    is AiUiState.Success -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onAnalyzePortfolio,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Perbarui audit AI portofolio",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { expanded = !expanded },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = if (expanded) "Tutup hasil audit AI" else "Buka hasil audit AI",
                                    tint = TextSecondary
                                )
                            }
                        }
                    }
                    else -> Unit
                }
            }

            if (onSelectProfile != null && (expanded || auditState is AiUiState.Success)) {
                AiTradingProfileSelector(
                    selectedProfile = selectedProfile,
                    onSelectProfile = onSelectProfile,
                    compact = true
                )
            }

            AnimatedVisibility(
                visible = expanded && auditState !is AiUiState.Idle,
                enter = expandVertically(animationSpec = spring()) + fadeIn(),
                exit = shrinkVertically(animationSpec = spring()) + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (auditState) {
                        AiUiState.Idle -> Unit

                        AiUiState.Loading -> {
                            LinearProgressIndicator(
                                color = ElectricCyan,
                                trackColor = ElevatedNavy,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "Mengevaluasi posisi & SL/TP...",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }

                        is AiUiState.Error -> {
                            Surface(
                                color = CoralSurface.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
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
                                            imageVector = Icons.Rounded.ErrorOutline,
                                            contentDescription = null,
                                            tint = CoralBearish,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = auditState.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = onAnalyzePortfolio,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = SlateSurface,
                                            contentColor = ElectricCyan
                                        ),
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Coba Lagi", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        is AiUiState.Success -> {
                            val audit = auditState.data
                            Surface(
                                color = SubtleSurface,
                                shape = MaterialTheme.shapes.medium,
                                border = null
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Kesehatan Portofolio • ${audit.generatedAtWib}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ElectricCyan
                                    )
                                    Text(
                                        text = rememberCleanAiMarkdown(audit.overallHealth),
                                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                                        textAlign = TextAlign.Start,
                                        color = TextPrimary,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = rememberCleanAiMarkdown("Risiko: ${audit.riskAlert}"),
                                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                        textAlign = TextAlign.Start,
                                        color = WarmAmber,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            audit.positionAdvices.forEach { advice ->
                                val actionColor = when (advice.action) {
                                    "HOLD" -> EmeraldBullish
                                    "TAKE_PROFIT" -> ElectricCyan
                                    else -> CoralBearish
                                }
                                Surface(
                                    onClick = { onOpenTicker(advice.ticker) },
                                    color = ElevatedNavy,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = advice.ticker,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary
                                            )
                                            Surface(
                                                color = actionColor.copy(alpha = 0.16f),
                                                shape = CircleShape
                                            ) {
                                                Text(
                                                    text = advice.action.replace("_", " "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = actionColor,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = rememberCleanAiMarkdown(advice.rationale),
                                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                            textAlign = TextAlign.Start,
                                            color = TextSecondary,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
