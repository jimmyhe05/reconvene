package com.reconvene.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderMinutesTest {

    @Test
    fun acceptsWholeMinutesInRange() {
        assertEquals(1, parseReminderMinutes("1"))
        assertEquals(45, parseReminderMinutes("45"))
        assertEquals(45, parseReminderMinutes(" 45 "))
        assertEquals(1440, parseReminderMinutes("1440"))
        assertEquals(5, parseReminderMinutes("05"))
    }

    @Test
    fun rejectsOutOfRange() {
        assertNull(parseReminderMinutes("0"))
        assertNull(parseReminderMinutes("1441"))
        assertNull(parseReminderMinutes("99999"))
    }

    @Test
    fun rejectsAnythingButDigits() {
        assertNull(parseReminderMinutes(""))
        assertNull(parseReminderMinutes("   "))
        assertNull(parseReminderMinutes("-5"))
        assertNull(parseReminderMinutes("+5"))
        assertNull(parseReminderMinutes("4.5"))
        assertNull(parseReminderMinutes("45 min"))
        assertNull(parseReminderMinutes("4 5"))
    }
}
