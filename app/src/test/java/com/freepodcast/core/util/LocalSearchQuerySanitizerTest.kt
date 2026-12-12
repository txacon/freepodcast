package com.freepodcast.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSearchQuerySanitizerTest {

    @Test
    fun normalizeQuery_trimsAndCollapsesWhitespace() {
        assertEquals("", LocalSearchQuerySanitizer.normalizeQuery(""))
        assertEquals("", LocalSearchQuerySanitizer.normalizeQuery("   \t\n  "))
        assertEquals("kotlin coroutines", LocalSearchQuerySanitizer.normalizeQuery("  kotlin   coroutines  "))
        assertEquals("a b c", LocalSearchQuerySanitizer.normalizeQuery("\ta\n\nb   c\t"))
    }

    @Test
    fun toSqlLikePattern_returnsNullForEmptyWhitespaceOrSingleChar() {
        assertNull(LocalSearchQuerySanitizer.toSqlLikePattern(""))
        assertNull(LocalSearchQuerySanitizer.toSqlLikePattern("    "))
        assertNull(LocalSearchQuerySanitizer.toSqlLikePattern("a"))
        assertNull(LocalSearchQuerySanitizer.toSqlLikePattern("  a  "))
    }

    @Test
    fun toSqlLikePattern_acceptsMinQueryLengthAndNormalizesWhitespace() {
        assertEquals(2, LocalSearchQuerySanitizer.MIN_QUERY_LENGTH)
        assertEquals("%ab%", LocalSearchQuerySanitizer.toSqlLikePattern("ab"))
        assertEquals("%a b%", LocalSearchQuerySanitizer.toSqlLikePattern("  a   b  "))
    }

    @Test
    fun toSqlLikePattern_escapesSqliteWildcardsAndBackslash() {
        assertEquals("%100\\%%", LocalSearchQuerySanitizer.toSqlLikePattern("100%"))
        assertEquals("%ep\\_01%", LocalSearchQuerySanitizer.toSqlLikePattern("ep_01"))
        assertEquals("%a\\\\b%", LocalSearchQuerySanitizer.toSqlLikePattern("a\\b"))
        assertEquals(
            "%100\\%\\_test\\\\path%",
            LocalSearchQuerySanitizer.toSqlLikePattern("  100%_test\\path  "),
        )
    }

    @Test
    fun matchesFields_returnsFalseWhenQueryTooShort() {
        assertFalse(LocalSearchQuerySanitizer.matchesFields("", "Podcast"))
        assertFalse(LocalSearchQuerySanitizer.matchesFields("   ", "Podcast"))
        assertFalse(LocalSearchQuerySanitizer.matchesFields("p", "Podcast"))
        assertFalse(LocalSearchQuerySanitizer.matchesFields("  p  ", "Podcast"))
    }

    @Test
    fun matchesFields_matchesCaseInsensitivelyAcrossMultipleFields() {
        assertTrue(
            LocalSearchQuerySanitizer.matchesFields(
                "TECH",
                null,
                "Weekly News",
                "Deep Tech Talk",
            ),
        )
        assertTrue(
            LocalSearchQuerySanitizer.matchesFields(
                "kotlin",
                "Kotlin Weekly",
                null,
            ),
        )
    }

    @Test
    fun matchesFields_usesNormalizedQueryForMatching() {
        assertTrue(
            LocalSearchQuerySanitizer.matchesFields(
                "  daily   news  ",
                "Morning Brief",
                "The Daily News Show",
            ),
        )
        assertFalse(
            LocalSearchQuerySanitizer.matchesFields(
                "daily news",
                "Daily   News",
            ),
        )
    }

    @Test
    fun matchesFields_returnsFalseWhenAllFieldsNullOrNonMatching() {
        assertFalse(LocalSearchQuerySanitizer.matchesFields("podcast"))
        assertFalse(LocalSearchQuerySanitizer.matchesFields("podcast", null, null))
        assertFalse(LocalSearchQuerySanitizer.matchesFields("podcast", "Radio", "Music"))
    }
}
