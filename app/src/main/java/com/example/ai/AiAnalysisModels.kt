package com.example.ai

enum class AiVerdict(val label: String) {
    STRONG_BUY("STRONG BUY"),
    BUY("BELI"),
    HOLD("TAHAN"),
    TAKE_PROFIT("TAKE PROFIT"),
    SELL("JUAL / HINDARI");

    companion object {
        fun fromRaw(raw: String?): AiVerdict {
            return when (raw?.trim()?.uppercase()) {
                "STRONG_BUY" -> STRONG_BUY
                "BUY", "BELI" -> BUY
                "HOLD", "TAHAN" -> HOLD
                "TAKE_PROFIT" -> TAKE_PROFIT
                "SELL", "JUAL", "HINDARI", "AVOID" -> SELL
                else -> HOLD
            }
        }
    }
}

data class AiStockDecision(
    val ticker: String,
    val verdict: AiVerdict,
    val confidencePct: Int,
    val horizonLabel: String,
    val executiveSummary: String,
    val buySellActionPlan: String,
    val entryGuidance: String,
    val stopLossGuidance: String,
    val takeProfitGuidance: String,
    val bullScenario: String = "",
    val baseScenario: String = "",
    val bearScenario: String = "",
    val bullishDrivers: List<String>,
    val riskWarnings: List<String>,
    val recommendedLots: Int = 0,
    val estimatedCapitalIdr: Double = 0.0,
    val netRiskRewardRatio: Double = 0.0,
    val guardrailApplied: Boolean = false,
    val guardrailReason: String? = null,
    val profileLabel: String = "Swing",
    val generatedAtWib: String
)

data class AiScreenerPick(
    val ticker: String,
    val verdictTag: String,
    val rationale: String
)

data class AiScreenerBriefing(
    val marketTone: String,
    val regimeAdvice: String,
    val sectorFocus: String = "",
    val topBuyPicks: List<AiScreenerPick>,
    val watchCandidates: List<AiScreenerPick>,
    val avoidOrSellPicks: List<AiScreenerPick>,
    val generatedAtWib: String
)

data class AiPortfolioPositionAdvice(
    val ticker: String,
    val action: String,
    val rationale: String
)

data class AiPortfolioAudit(
    val overallHealth: String,
    val riskAlert: String,
    val positionAdvices: List<AiPortfolioPositionAdvice>,
    val generatedAtWib: String
)

data class AiChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isStreaming: Boolean = false
)

sealed interface AiUiState<out T> {
    data object Idle : AiUiState<Nothing>
    data object Loading : AiUiState<Nothing>
    data class Success<T>(val data: T) : AiUiState<T>
    data class Error(val message: String) : AiUiState<Nothing>
}
