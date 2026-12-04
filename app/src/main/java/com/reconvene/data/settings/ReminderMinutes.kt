package com.reconvene.data.settings

// How far ahead a reminder can be: at least a minute, at most a day.
val REMINDER_LEAD_MINUTES: IntRange = 1..1440

// The minutes typed for a reminder, or null if it isn't a whole number in range. Spaces around it are
// fine; signs, decimals and letters aren't.
fun parseReminderMinutes(text: String): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.length > 4) return null
    for (character in trimmed) {
        if (character !in '0'..'9') return null
    }
    val minutes = trimmed.toInt()
    if (minutes !in REMINDER_LEAD_MINUTES) return null
    return minutes
}
