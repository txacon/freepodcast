package com.freepodcast.core.util

/**
 * Pure-Kotlin sanitizer and matcher for local search queries across Room SQLite
 * `LIKE` queries and in-memory field filtering.
 */
object LocalSearchQuerySanitizer {

    const val MIN_QUERY_LENGTH = 2

    private val WHITESPACE_REGEX = Regex("\\s+")

    /** Trims leading/trailing whitespace and collapses internal whitespace runs into single spaces. */
    fun normalizeQuery(raw: String): String =
        raw.trim().replace(WHITESPACE_REGEX, " ")

    /**
     * Escapes SQLite `LIKE` wildcards (`\`, `%`, `_`) with `\` and wraps the query
     * in `%...%`, or returns `null` if the normalized query is shorter than [MIN_QUERY_LENGTH].
     */
    fun toSqlLikePattern(raw: String): String? {
        val normalized = normalizeQuery(raw)
        if (normalized.length < MIN_QUERY_LENGTH) return null

        val escaped = buildString(normalized.length) {
            for (ch in normalized) {
                when (ch) {
                    '\\', '%', '_' -> append('\\').append(ch)
                    else -> append(ch)
                }
            }
        }
        return "%$escaped%"
    }

    /**
     * Returns `true` if the normalized [rawQuery] meets [MIN_QUERY_LENGTH] and
     * matches any non-null entry in [fields] case-insensitively.
     */
    fun matchesFields(rawQuery: String, vararg fields: String?): Boolean {
        val normalized = normalizeQuery(rawQuery)
        if (normalized.length < MIN_QUERY_LENGTH) return false
        return fields.any { field -> field != null && field.contains(normalized, ignoreCase = true) }
    }
}
