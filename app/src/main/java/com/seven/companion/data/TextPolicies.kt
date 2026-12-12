package com.seven.companion.data

import java.time.LocalDate
import java.time.format.DateTimeParseException

object IsoDates {
    fun isRealIsoDate(raw: String): Boolean {
        val trimmed = raw.trim()
        if (!trimmed.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) return false
        return try {
            LocalDate.parse(trimmed)
            true
        } catch (_: DateTimeParseException) {
            false
        }
    }
}

object SqlLike {
    /** Escapes `\`, `%`, and `_` so a user query is a literal LIKE pattern. */
    fun escape(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '\\', '%', '_' -> {
                    append('\\')
                    append(ch)
                }
                else -> append(ch)
            }
        }
    }
}
