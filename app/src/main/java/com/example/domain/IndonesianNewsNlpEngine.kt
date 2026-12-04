package com.example.domain

import java.util.Locale
import kotlin.math.exp

enum class NewsSentimentLabel(val labelId: String) {
    POSITIF("POSITIF"),
    NEGATIF("NEGATIF"),
    CAMPURAN("CAMPURAN"),
    NETRAL("NETRAL")
}

enum class CorporateActionTag(val labelId: String, val isWarning: Boolean) {
    RIGHTS_ISSUE_HMETD("Rights Issue / HMETD", true),
    UMA_SUSPENSION("UMA / Suspensi BEI", true),
    RUPS("RUPS / RUPSLB / Ganti Pengurus", true),
    INDEX_REBALANCING("Rebalancing MSCI / LQ45", false),
    DIVIDEND("Dividen / Cum-Ex Date", false),
    BUYBACK_SPLIT("Buyback / Stock Split", false)
}

data class RawNewsArticle(
    val title: String,
    val source: String,
    val url: String,
    val publishedAtMillis: Long,
    val summary: String = ""
)

data class AnalyzedNewsArticle(
    val title: String,
    val source: String,
    val url: String,
    val publishedAtMillis: Long,
    val ageDays: Double,
    val decayWeight: Double,
    val rawPolarity: Double,
    val sentiment: NewsSentimentLabel,
    val matchedTerms: List<String>,
    val corporateActions: List<CorporateActionTag>
)

data class NewsSentimentSummary(
    val articles: List<AnalyzedNewsArticle>,
    val weightedScoreRaw: Double,
    /** Normalized 0..100 score for PowerScore Pin 3 (50 = neutral) */
    val newsPinScore: Int,
    val overallLabel: NewsSentimentLabel,
    val corporateActionTags: List<CorporateActionTag>,
    val hasNegativeCorporateAction: Boolean,
    val positiveCount: Int,
    val negativeCount: Int,
    val neutralCount: Int,
    val summaryNote: String
)

/**
 * Layer 4 — Mesin Sentimen NLP Lexicon Bahasa Indonesia & Deteksi Aksi Korporasi On-Device.
 * Mendukung frasa majemuk, jendela negasi 3-token, peluruhan waktu eksponensial 7 hari,
 * serta deteksi regex aksi korporasi (HMETD, UMA/Suspensi, MSCI/LQ45, Dividen, Buyback/Split).
 */
object IndonesianNewsNlpEngine {

    private val compoundPositivePhrases: Map<String, Double> = mapOf(
        "laba bersih naik" to 2.4,
        "laba melonjak" to 2.5,
        "laba tumbuh" to 2.0,
        "pendapatan naik" to 1.8,
        "pendapatan tumbuh" to 1.8,
        "kinerja melesat" to 2.3,
        "kinerja cemerlang" to 2.2,
        "cetak rekor" to 2.2,
        "rekor tertinggi" to 2.0,
        "dividen interim" to 1.8,
        "dividen jumbo" to 2.3,
        "tebar dividen" to 2.0,
        "bagikan dividen" to 1.9,
        "buyback saham" to 2.0,
        "pembelian kembali saham" to 2.0,
        "masuk indeks msci" to 2.4,
        "masuk lq45" to 2.0,
        "masuk idx30" to 2.0,
        "akuisisi strategis" to 1.8,
        "ekspansi bisnis" to 1.6,
        "kontrak baru" to 1.8,
        "proyek strategis" to 1.6,
        "arus kas kuat" to 1.9,
        "rating naik" to 1.8,
        "target harga naik" to 1.9,
        "rekomendasi beli" to 1.8,
        "akumulasi asing" to 1.9,
        "net buy asing" to 1.8,
        "margin meningkat" to 1.7,
        "beats estimates" to 2.0,
        "strong earnings" to 2.0,
        "profit jumps" to 2.2,
        "dividend hike" to 2.0
    )

    private val compoundNegativePhrases: Map<String, Double> = mapOf(
        "laba bersih turun" to -2.2,
        "laba anjlok" to -2.5,
        "laba merosot" to -2.3,
        "rugi bersih" to -2.6,
        "cetak rugi" to -2.6,
        "pendapatan turun" to -1.8,
        "gagal bayar" to -3.0,
        "pkpu" to -3.0,
        "pailit" to -3.0,
        "suspensi saham" to -2.8,
        "dihentikan sementara" to -2.6,
        "unusual market activity" to -2.2,
        "keluar dari msci" to -2.4,
        "keluar lq45" to -2.0,
        "keluar idx30" to -2.0,
        "rights issue dilutif" to -2.2,
        "dilusi saham" to -2.0,
        "margin tertekan" to -1.8,
        "beban membengkak" to -1.9,
        "utang membengkak" to -2.1,
        "kasus korupsi" to -3.0,
        "dugaan fraud" to -3.0,
        "sanksi ojk" to -2.5,
        "net sell asing" to -1.7,
        "distribusi asing" to -1.8,
        "auto reject bawah" to -2.2,
        "misses estimates" to -2.0,
        "profit plunges" to -2.3,
        "debt default" to -3.0
    )

    private val singlePositiveWords: Map<String, Double> = mapOf(
        "melonjak" to 1.4, "melesat" to 1.4, "menguat" to 1.1, "rebound" to 1.1,
        "bullish" to 1.3, "surplus" to 1.2, "tumbuh" to 1.0, "ekspansi" to 1.1,
        "dividen" to 1.1, "buyback" to 1.2, "upgrade" to 1.3, "outperform" to 1.3,
        "overweight" to 1.2, "breakout" to 1.2, "akumulasi" to 1.2, "prospektif" to 1.1,
        "solid" to 1.0, "positif" to 1.0, "optimis" to 1.0, "tertinggi" to 0.9,
        "rally" to 1.2, "surge" to 1.3, "soars" to 1.4, "growth" to 1.0, "profit" to 0.9
    )

    private val singleNegativeWords: Map<String, Double> = mapOf(
        "anjlok" to -1.6, "merosot" to -1.5, "ambruk" to -1.7, "melemah" to -1.1,
        "koreksi" to -0.9, "bearish" to -1.3, "rugi" to -1.6, "defisit" to -1.3,
        "suspensi" to -2.2, "suspen" to -2.2, "uma" to -1.8, "downgrade" to -1.4,
        "underperform" to -1.3, "underweight" to -1.2, "tertekan" to -1.2, "gugatan" to -1.5,
        "denda" to -1.4, "korupsi" to -2.4, "fraud" to -2.4, "batal" to -1.1,
        "pangkas" to -1.0, "phk" to -1.3, "risiko" to -0.7, "plunge" to -1.6,
        "slump" to -1.5, "loss" to -1.4, "drop" to -1.1, "decline" to -1.1
    )

    private val negationWords: Set<String> = setOf(
        "tidak", "tak", "bukan", "belum", "gagal", "batal", "tanpa", "kurang",
        "urung", "bantah", "menolak", "no", "not", "never", "fail", "failed"
    )

    private val caRightsIssueRegex = Regex(
        "\\b(rights?\\s+issue|hmetd|pmhmetd|penambahan\\s+modal|private\\s+placement|pmthmetd|dilusi)\\b",
        RegexOption.IGNORE_CASE
    )
    private val caUmaSuspensionRegex = Regex(
        "\\b(uma|unusual\\s+market\\s+activity|suspensi|suspen|dihentikan\\s+sementara|papan\\s+pemantauan\\s+khusus|notasi\\s+khusus|fca)\\b",
        RegexOption.IGNORE_CASE
    )
    private val caRebalancingRegex = Regex(
        "\\b(msci|lq45|idx30|idx80|ftse|rebalancing|kompas100|jii70|issi)\\b",
        RegexOption.IGNORE_CASE
    )
    private val caDividendRegex = Regex(
        "\\b(dividen|dividend|cum\\s*-?\\s*date|ex\\s*-?\\s*date|rups\\s+dividen|payout)\\b",
        RegexOption.IGNORE_CASE
    )
    private val caBuybackSplitRegex = Regex(
        "\\b(buyback|pembelian\\s+kembali|stock\\s+split|pemecahan\\s+saham|reverse\\s+split|saham\\s+bonus)\\b",
        RegexOption.IGNORE_CASE
    )
    private val caRupsRegex = Regex(
        "\\b(rups|rupslb|rapat\\s+umum\\s+pemegang\\s+saham|ganti\\s+(direksi|pengurus|komisaris)|perombakan\\s+(direksi|komisaris))\\b",
        RegexOption.IGNORE_CASE
    )

    fun detectCorporateActions(text: String): List<CorporateActionTag> {
        val tags = mutableListOf<CorporateActionTag>()
        if (caRightsIssueRegex.containsMatchIn(text)) tags.add(CorporateActionTag.RIGHTS_ISSUE_HMETD)
        if (caUmaSuspensionRegex.containsMatchIn(text)) tags.add(CorporateActionTag.UMA_SUSPENSION)
        if (caRupsRegex.containsMatchIn(text)) tags.add(CorporateActionTag.RUPS)
        if (caRebalancingRegex.containsMatchIn(text)) tags.add(CorporateActionTag.INDEX_REBALANCING)
        if (caDividendRegex.containsMatchIn(text)) tags.add(CorporateActionTag.DIVIDEND)
        if (caBuybackSplitRegex.containsMatchIn(text)) tags.add(CorporateActionTag.BUYBACK_SPLIT)
        return tags
    }

    /**
     * Menghitung bobot peluruhan waktu eksponensial 7 hari (half-life ~3.5 hari, lantai 0.15 untuk berita >14 hari).
     */
    fun computeTimeDecayWeight(ageDays: Double): Double {
        val safeAge = ageDays.coerceAtLeast(0.0)
        return exp(-safeAge / 7.0).coerceIn(0.15, 1.0)
    }

    fun analyzeArticle(article: RawNewsArticle, nowMillis: Long = System.currentTimeMillis()): AnalyzedNewsArticle {
        val combined = "${article.title} ${article.summary}".lowercase(Locale.forLanguageTag("id-ID"))
        val ageDays = ((nowMillis - article.publishedAtMillis).coerceAtLeast(0L)) / 86_400_000.0
        val decay = computeTimeDecayWeight(ageDays)

        var posSum = 0.0
        var negSum = 0.0
        val matched = mutableListOf<String>()
        var workingText = combined

        // 1. Compound phrases first (with preceding 3-token negation check; consume matched negation + insert clause boundary)
        for ((phrase, weight) in compoundPositivePhrases) {
            val idx = workingText.indexOf(phrase)
            if (idx >= 0) {
                val negRange = findNegationRangeBefore(workingText, idx)
                if (negRange != null) {
                    negSum += weight * 0.85
                    matched.add("¬$phrase")
                } else {
                    posSum += weight
                    matched.add(phrase)
                }
                workingText = consumePhraseAndNegation(workingText, idx, phrase.length, negRange)
            }
        }
        for ((phrase, weight) in compoundNegativePhrases) {
            val idx = workingText.indexOf(phrase)
            if (idx >= 0) {
                val negRange = findNegationRangeBefore(workingText, idx)
                if (negRange != null) {
                    posSum += kotlin.math.abs(weight) * 0.70
                    matched.add("¬$phrase")
                } else {
                    negSum += kotlin.math.abs(weight)
                    matched.add(phrase)
                }
                workingText = consumePhraseAndNegation(workingText, idx, phrase.length, negRange)
            }
        }

        // 2. Token-level lexicon with 3-token negation window scoped within each clause
        val clauses = workingText.split(Regex("[.,;:|!?]+"))
        for (clause in clauses) {
            val tokens = clause.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
            for (i in tokens.indices) {
                val token = tokens[i]
                // Avoid double-counting "batal" when it acts as a negation modifier for a following sentiment word
                if (token == "batal") {
                    val lookaheadEnd = minOf(tokens.lastIndex, i + 3)
                    val negatesFollowingSentiment = (i + 1..lookaheadEnd).any { j ->
                        val nextTok = tokens[j]
                        if (nextTok in clauseBreakWords) return@any false
                        singlePositiveWords.containsKey(nextTok) || singleNegativeWords.containsKey(nextTok)
                    }
                    if (negatesFollowingSentiment) continue
                }

                val windowStart = (i - 3).coerceAtLeast(0)
                var negated = false
                for (j in (i - 1) downTo windowStart) {
                    if (tokens[j] in clauseBreakWords) break
                    if (negationWords.contains(tokens[j])) {
                        negated = true
                        break
                    }
                }

                val posW = singlePositiveWords[token]
                if (posW != null) {
                    if (negated) {
                        negSum += posW * 0.85
                        matched.add("¬$token")
                    } else {
                        posSum += posW
                        matched.add(token)
                    }
                    continue
                }

                val negW = singleNegativeWords[token]
                if (negW != null) {
                    if (negated) {
                        posSum += kotlin.math.abs(negW) * 0.65
                        matched.add("¬$token")
                    } else {
                        negSum += kotlin.math.abs(negW)
                        matched.add(token)
                    }
                }
            }
        }

        val rawPolarity = posSum - negSum
        val sentiment = when {
            posSum >= 1.0 && negSum >= 1.0 && kotlin.math.abs(rawPolarity) < 1.0 -> NewsSentimentLabel.CAMPURAN
            rawPolarity >= 0.6 -> NewsSentimentLabel.POSITIF
            rawPolarity <= -0.6 -> NewsSentimentLabel.NEGATIF
            else -> NewsSentimentLabel.NETRAL
        }

        val caTags = detectCorporateActions("${article.title} ${article.summary}")

        return AnalyzedNewsArticle(
            title = article.title.trim(),
            source = article.source.trim().ifBlank { "Berita Pasar" },
            url = article.url.trim(),
            publishedAtMillis = article.publishedAtMillis,
            ageDays = ageDays,
            decayWeight = decay,
            rawPolarity = rawPolarity,
            sentiment = sentiment,
            matchedTerms = matched.distinct().take(5),
            corporateActions = caTags
        )
    }

    fun analyzeBatch(
        articles: List<RawNewsArticle>,
        nowMillis: Long = System.currentTimeMillis()
    ): NewsSentimentSummary {
        // Deduplicate by normalized title
        val deduped = LinkedHashMap<String, RawNewsArticle>()
        for (a in articles) {
            val key = a.title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), " ").trim().take(72)
            if (key.isNotBlank() && !deduped.containsKey(key)) {
                deduped[key] = a
            }
        }

        if (deduped.isEmpty()) {
            return NewsSentimentSummary(
                articles = emptyList(),
                weightedScoreRaw = 0.0,
                newsPinScore = 50,
                overallLabel = NewsSentimentLabel.NETRAL,
                corporateActionTags = emptyList(),
                hasNegativeCorporateAction = false,
                positiveCount = 0,
                negativeCount = 0,
                neutralCount = 0,
                summaryNote = "Belum ada berita terbaru dalam 14 hari terakhir (skor berita netral 50/100)."
            )
        }

        val analyzed = deduped.values
            .map { analyzeArticle(it, nowMillis) }
            .sortedByDescending { it.publishedAtMillis }

        var weightedNumerator = 0.0
        var weightDenominator = 0.0
        for (item in analyzed) {
            weightedNumerator += item.rawPolarity * item.decayWeight
            weightDenominator += item.decayWeight
        }

        val avgWeightedPolarity = if (weightDenominator > 0.0) weightedNumerator / weightDenominator else 0.0
        // Map roughly [-3.0 .. +3.0] -> [5 .. 95], with 0.0 = 50
        val pinScore = (50.0 + avgWeightedPolarity * 16.0).toInt().coerceIn(5, 95)

        val posCount = analyzed.count { it.sentiment == NewsSentimentLabel.POSITIF }
        val negCount = analyzed.count { it.sentiment == NewsSentimentLabel.NEGATIF }
        val neutCount = analyzed.size - posCount - negCount

        val allCa = analyzed.flatMap { it.corporateActions }.distinct()
        val hasWarningCa = allCa.any { it.isWarning }

        val overall = when {
            posCount > 0 && negCount > 0 && kotlin.math.abs(avgWeightedPolarity) < 0.45 -> NewsSentimentLabel.CAMPURAN
            avgWeightedPolarity >= 0.45 -> NewsSentimentLabel.POSITIF
            avgWeightedPolarity <= -0.45 -> NewsSentimentLabel.NEGATIF
            else -> NewsSentimentLabel.NETRAL
        }

        val caNote = if (allCa.isNotEmpty()) {
            " • Aksi Korporasi: ${allCa.joinToString(", ") { it.labelId }}"
        } else ""

        val note = "${analyzed.size} berita (${posCount} positif, ${negCount} negatif, ${neutCount} netral) • " +
            "Sentimen ${overall.labelId} (Skor Pin Berita $pinScore/100)$caNote"

        return NewsSentimentSummary(
            articles = analyzed,
            weightedScoreRaw = avgWeightedPolarity,
            newsPinScore = pinScore,
            overallLabel = overall,
            corporateActionTags = allCa,
            hasNegativeCorporateAction = hasWarningCa,
            positiveCount = posCount,
            negativeCount = negCount,
            neutralCount = neutCount,
            summaryNote = note
        )
    }

    private val clauseBreakWords: Set<String> = setOf(
        "namun", "tetapi", "tapi", "meski", "meskipun", "walau", "walaupun",
        "sedangkan", "sementara", "but", "however", "although", "though"
    )

    private val wordRegex = Regex("[a-z0-9]+")

    private fun findNegationRangeBefore(text: String, phraseStartIndex: Int): IntRange? {
        if (phraseStartIndex <= 0) return null
        val prefix = text.substring(0, phraseStartIndex)
        val lastBreak = prefix.lastIndexOfAny(charArrayOf('.', ',', ';', ':', '|', '!', '?'))
        val clauseStart = if (lastBreak >= 0) lastBreak + 1 else 0
        val clausePrefix = prefix.substring(clauseStart)
        val matches = wordRegex.findAll(clausePrefix).toList()
        if (matches.isEmpty()) return null
        val recent = matches.takeLast(3)
        for (i in recent.indices.reversed()) {
            val m = recent[i]
            if (m.value in clauseBreakWords) return null
            if (negationWords.contains(m.value)) {
                return (clauseStart + m.range.first)..(clauseStart + m.range.last)
            }
        }
        return null
    }

    private fun consumePhraseAndNegation(
        text: String,
        phraseStart: Int,
        phraseLength: Int,
        negRange: IntRange?
    ): String {
        val sb = StringBuilder(text)
        val phraseEnd = (phraseStart + phraseLength).coerceAtMost(sb.length)
        // Replace phrase with clause separator so negation never bridges across a removed phrase
        sb.replace(phraseStart, phraseEnd, " | ")
        if (negRange != null && negRange.first >= 0 && negRange.last < phraseStart) {
            val spaces = " ".repeat(negRange.last - negRange.first + 1)
            sb.replace(negRange.first, negRange.last + 1, spaces)
        }
        return sb.toString()
    }
}
