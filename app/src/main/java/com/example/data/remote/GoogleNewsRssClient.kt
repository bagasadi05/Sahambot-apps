package com.example.data.remote

import com.example.domain.RawNewsArticle
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Klien RSS Berita Standalone On-Device:
 * - Utama: Google News RSS Bahasa Indonesia (hl=id&gl=ID&ceid=ID:id)
 * - Cadangan: Yahoo Finance RSS Headline per emiten (.JK)
 * Menggunakan parser XML pure-Kotlin agar cepat, bebas ketergantungan Android, dan 100% dapat diuji di JVM.
 */
class GoogleNewsRssClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    suspend fun fetchTickerNews(ticker: String, companyName: String? = null, maxItems: Int = 12): List<RawNewsArticle> =
        withContext(Dispatchers.IO) {
            val clean = ticker.trim().uppercase().removeSuffix(".JK")
            val query = if (!companyName.isNullOrBlank()) {
                "$clean OR \"${companyName.substringBefore(" Tbk").trim()}\" saham BEI"
            } else {
                "$clean saham BEI IDX"
            }
            val googleArticles = fetchRssUrl(buildGoogleNewsUrl(query))
            val yahooArticles = if (googleArticles.size < 4) {
                fetchRssUrl("https://feeds.finance.yahoo.com/rss/2.0/headline?s=$clean.JK&region=ID&lang=id-ID")
            } else emptyList()

            (googleArticles + yahooArticles)
                .distinctBy { it.title.lowercase(Locale.US).take(60) }
                .sortedByDescending { it.publishedAtMillis }
                .take(maxItems)
        }

    suspend fun fetchMacroMarketNews(maxItems: Int = 12): List<RawNewsArticle> =
        withContext(Dispatchers.IO) {
            val query = "IHSG OR \"Bursa Efek Indonesia\" OR \"Bank Indonesia\" saham"
            fetchRssUrl(buildGoogleNewsUrl(query))
                .sortedByDescending { it.publishedAtMillis }
                .take(maxItems)
        }

    private fun buildGoogleNewsUrl(query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        return "https://news.google.com/rss/search?q=$encoded&hl=id&gl=ID&ceid=ID:id"
    }

    private fun fetchRssUrl(url: String): List<RawNewsArticle> {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .header("Accept", "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val xml = resp.body?.string().orEmpty()
                parseRssXml(xml)
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private val itemRegex = Regex("<item\\b[^>]*>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val titleRegex = Regex("<title\\b[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val linkRegex = Regex("<link\\b[^>]*>(.*?)</link>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val pubDateRegex = Regex("<pubDate\\b[^>]*>(.*?)</pubDate>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val sourceRegex = Regex("<source\\b[^>]*>(.*?)</source>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val descRegex = Regex("<description\\b[^>]*>(.*?)</description>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

        fun parseRssXml(xml: String, fallbackNowMillis: Long = System.currentTimeMillis()): List<RawNewsArticle> {
            if (xml.isBlank()) return emptyList()
            val results = mutableListOf<RawNewsArticle>()
            for (match in itemRegex.findAll(xml)) {
                val block = match.groupValues[1]
                val rawTitle = cleanXmlText(titleRegex.find(block)?.groupValues?.getOrNull(1).orEmpty())
                if (rawTitle.isBlank()) continue
                val link = cleanXmlText(linkRegex.find(block)?.groupValues?.getOrNull(1).orEmpty())
                val pubDateStr = cleanXmlText(pubDateRegex.find(block)?.groupValues?.getOrNull(1).orEmpty())
                val sourceTag = cleanXmlText(sourceRegex.find(block)?.groupValues?.getOrNull(1).orEmpty())
                val desc = cleanXmlText(descRegex.find(block)?.groupValues?.getOrNull(1).orEmpty())
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()

                // Google News titles often end with " - Source Name"
                val (cleanTitle, inferredSource) = if (sourceTag.isBlank() && rawTitle.contains(" - ")) {
                    val idx = rawTitle.lastIndexOf(" - ")
                    rawTitle.substring(0, idx).trim() to rawTitle.substring(idx + 3).trim()
                } else {
                    rawTitle to sourceTag.ifBlank { "Google News" }
                }

                val publishedMs = parseRfc822Date(pubDateStr) ?: fallbackNowMillis
                results.add(
                    RawNewsArticle(
                        title = cleanTitle,
                        source = inferredSource,
                        url = link,
                        publishedAtMillis = publishedMs,
                        summary = desc.take(260)
                    )
                )
            }
            return results
        }

        private fun cleanXmlText(raw: String): String {
            return raw
                .replace("<![CDATA[", "")
                .replace("]]>", "")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .trim()
        }

        private fun parseRfc822Date(raw: String): Long? {
            if (raw.isBlank()) return null
            val patterns = listOf(
                "EEE, dd MMM yyyy HH:mm:ss Z" to null,
                "EEE, dd MMM yyyy HH:mm:ss zzz" to null,
                "yyyy-MM-dd'T'HH:mm:ss'Z'" to java.util.TimeZone.getTimeZone("UTC")
            )
            for ((p, tz) in patterns) {
                val parsed = runCatching {
                    SimpleDateFormat(p, Locale.US).apply {
                        if (tz != null) timeZone = tz
                    }.parse(raw.trim())?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }
    }
}
