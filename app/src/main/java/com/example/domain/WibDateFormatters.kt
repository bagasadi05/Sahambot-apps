package com.example.domain

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Thread-safe cached [SimpleDateFormat] provider for data/domain layers.
 * Avoids repeated per-call allocations during 60–242 ticker screening loops.
 */
object WibDateFormatters {
    val wibTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")

    private val threadCache: ThreadLocal<MutableMap<String, SimpleDateFormat>> =
        ThreadLocal.withInitial { HashMap(8) }

    fun get(
        pattern: String,
        timeZone: TimeZone = wibTimeZone,
        locale: Locale = Locale.US,
        lenient: Boolean = true
    ): SimpleDateFormat {
        val key = "$pattern|${timeZone.id}|${locale.toLanguageTag()}|$lenient"
        val map = threadCache.get()!!
        return map.getOrPut(key) {
            SimpleDateFormat(pattern, locale).apply {
                this.timeZone = timeZone
                this.isLenient = lenient
            }
        }
    }
}
