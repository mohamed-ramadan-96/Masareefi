package com.mohamedramadan.masareefi.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Date/time text for the UI and backup file names.
 *
 * Mohamed asked for the date separate from the time, and the time always
 * 12-hour with صباحًا/مساءً (24-hour confused him). Backup file names carry
 * an AM/PM marker for the same reason; old 24-hour names still parse, and
 * sorting is always by the parsed actual time, never by the raw string
 * (a 12-hour name does not sort correctly as text).
 */

private val WEEKDAYS_AR = arrayOf(
    "الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت"
)

private val MONTHS_AR = arrayOf(
    "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
    "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
)

/** e.g. "الجمعة 18 ديسمبر 2026" — date only, no time mixed in. */
fun formatDateArabic(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
    val cal = Calendar.getInstance(timeZone).apply { timeInMillis = millis }
    val weekday = WEEKDAYS_AR[cal.get(Calendar.DAY_OF_WEEK) - 1]
    val month = MONTHS_AR[cal.get(Calendar.MONTH)]
    return "$weekday ${cal.get(Calendar.DAY_OF_MONTH)} $month ${cal.get(Calendar.YEAR)}"
}

/** e.g. "10:30 مساءً" / "12:05 صباحًا" — always 12-hour. */
fun formatTime12h(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
    val cal = Calendar.getInstance(timeZone).apply { timeInMillis = millis }
    val hour24 = cal.get(Calendar.HOUR_OF_DAY)
    val hour12 = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    val minute = cal.get(Calendar.MINUTE).toString().padStart(2, '0')
    val marker = if (hour24 < 12) "صباحًا" else "مساءً"
    return "$hour12:$minute $marker"
}

/** Date and time on separate lines, e.g. for a backup list row. */
fun formatDateAndTimeLines(
    millis: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): Pair<String, String> =
    formatDateArabic(millis, timeZone) to "الساعة ${formatTime12h(millis, timeZone)}"

/**
 * New backup file name, 12-hour with AM/PM marker:
 * "Masareefi_2026-12-18_10-30-00-PM.zip".
 */
fun backupFileName(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
    val format = SimpleDateFormat("yyyy-MM-dd_hh-mm-ss-a", Locale.US)
    format.timeZone = timeZone
    return "Masareefi_${format.format(Date(millis))}.zip"
}

private val NEW_BACKUP_NAME = Regex(
    """Masareefi_(\d{4})-(\d{2})-(\d{2})_(\d{2})-(\d{2})-(\d{2})-(AM|PM)\.zip"""
)
private val OLD_BACKUP_NAME = Regex(
    """Masareefi_(\d{4})-(\d{2})-(\d{2})_(\d{2})-(\d{2})-(\d{2})\.zip"""
)

/**
 * The moment a backup file name says it was made, for both the new
 * 12-hour AM/PM names and the old 24-hour names. Null if the name is not
 * a Masareefi backup name or the date/time is impossible.
 */
fun parseBackupFileNameTime(
    name: String,
    timeZone: TimeZone = TimeZone.getDefault()
): Long? {
    NEW_BACKUP_NAME.matchEntire(name)?.let { match ->
        val (year, month, day, hour12, minute, second, marker) = match.destructured
        val hour = hour12.toInt()
        if (hour !in 1..12) return null
        val hour24 = when {
            marker == "AM" && hour == 12 -> 0
            marker == "PM" && hour != 12 -> hour + 12
            else -> hour
        }
        return calendarMillis(
            year.toInt(), month.toInt(), day.toInt(),
            hour24, minute.toInt(), second.toInt(), timeZone
        )
    }
    OLD_BACKUP_NAME.matchEntire(name)?.let { match ->
        val (year, month, day, hour, minute, second) = match.destructured
        return calendarMillis(
            year.toInt(), month.toInt(), day.toInt(),
            hour.toInt(), minute.toInt(), second.toInt(), timeZone
        )
    }
    return null
}

private fun calendarMillis(
    year: Int,
    month: Int,
    day: Int,
    hour: Int,
    minute: Int,
    second: Int,
    timeZone: TimeZone
): Long? = try {
    Calendar.getInstance(timeZone).apply {
        isLenient = false
        clear()
        set(year, month - 1, day, hour, minute, second)
    }.timeInMillis
} catch (_: IllegalArgumentException) {
    null
}

/** Drive's RFC 3339 modifiedTime, e.g. "2026-12-18T20:30:00.000Z". */
fun parseDriveModifiedTime(value: String): Long? {
    if (value.isBlank()) return null
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'"
    )
    for (pattern in patterns) {
        try {
            val format = SimpleDateFormat(pattern, Locale.US)
            format.timeZone = TimeZone.getTimeZone("UTC")
            format.isLenient = false
            return format.parse(value)?.time
        } catch (_: Exception) {
            // Try the next pattern.
        }
    }
    return null
}
