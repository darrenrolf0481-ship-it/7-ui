package com.seven.companion

import com.seven.companion.data.IsoDates
import com.seven.companion.data.SqlLike
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPoliciesTest {

    @Test
    fun likeEscapeTreatsWildcardsAsLiterals() {
        assertEquals("100\\% off", SqlLike.escape("100% off"))
        assertEquals("a\\_b", SqlLike.escape("a_b"))
        assertEquals("path\\\\name", SqlLike.escape("path\\name"))
        assertEquals("plain", SqlLike.escape("plain"))
    }

    @Test
    fun isoDateRejectsImpossibleCalendarDays() {
        assertTrue(IsoDates.isRealIsoDate("2026-12-12"))
        assertFalse(IsoDates.isRealIsoDate("2026-99-99"))
        assertFalse(IsoDates.isRealIsoDate("2026-02-31"))
        assertFalse(IsoDates.isRealIsoDate("12-12-2026"))
        assertFalse(IsoDates.isRealIsoDate(""))
    }
}
