package com.mohamedramadan.masareefi

import com.mohamedramadan.masareefi.backup.BackupEngine
import com.mohamedramadan.masareefi.backup.DriveBackupItem
import com.mohamedramadan.masareefi.domain.backupFileName
import com.mohamedramadan.masareefi.domain.formatDateArabic
import com.mohamedramadan.masareefi.domain.formatTime12h
import com.mohamedramadan.masareefi.domain.parseBackupFileNameTime
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DateTimeTextTest {

    private val cairo: TimeZone = TimeZone.getTimeZone("Africa/Cairo")

    private fun millis(
        year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0
    ): Long = Calendar.getInstance(cairo).apply {
        clear()
        set(year, month - 1, day, hour, minute, second)
    }.timeInMillis

    @Test
    fun `time is 12-hour with arabic marker`() {
        assertEquals("10:30 مساءً", formatTime12h(millis(2026, 12, 18, 22, 30), cairo))
        assertEquals("9:05 صباحًا", formatTime12h(millis(2026, 12, 18, 9, 5), cairo))
        assertEquals("12:00 صباحًا", formatTime12h(millis(2026, 12, 18, 0, 0), cairo))
        assertEquals("12:00 مساءً", formatTime12h(millis(2026, 12, 18, 12, 0), cairo))
        assertEquals("1:15 مساءً", formatTime12h(millis(2026, 12, 18, 13, 15), cairo))
    }

    @Test
    fun `date is separate arabic weekday day month year`() {
        // 18 December 2026 is a Friday.
        assertEquals(
            "الجمعة 18 ديسمبر 2026",
            formatDateArabic(millis(2026, 12, 18, 22, 30), cairo)
        )
    }

    @Test
    fun `new backup name carries AM PM and round-trips`() {
        val evening = millis(2026, 12, 18, 22, 30, 5)
        assertEquals("Masareefi_2026-12-18_10-30-05-PM.zip", backupFileName(evening, cairo))
        assertEquals(evening, parseBackupFileNameTime(backupFileName(evening, cairo), cairo))

        val midnight = millis(2026, 12, 18, 0, 5, 0)
        assertEquals("Masareefi_2026-12-18_12-05-00-AM.zip", backupFileName(midnight, cairo))
        assertEquals(midnight, parseBackupFileNameTime(backupFileName(midnight, cairo), cairo))

        val noon = millis(2026, 12, 18, 12, 5, 0)
        assertEquals("Masareefi_2026-12-18_12-05-00-PM.zip", backupFileName(noon, cairo))
        assertEquals(noon, parseBackupFileNameTime(backupFileName(noon, cairo), cairo))
    }

    @Test
    fun `old 24-hour backup names still parse`() {
        assertEquals(
            millis(2026, 12, 18, 22, 30, 0),
            parseBackupFileNameTime("Masareefi_2026-12-18_22-30-00.zip", cairo)
        )
        assertEquals(
            millis(2026, 12, 18, 9, 5, 0),
            parseBackupFileNameTime("Masareefi_2026-12-18_09-05-00.zip", cairo)
        )
    }

    @Test
    fun `impossible or foreign names do not parse`() {
        assertNull(parseBackupFileNameTime("Masareefi_2026-13-40_10-00-00-PM.zip", cairo))
        assertNull(parseBackupFileNameTime("Masareefi_2026-12-18_13-00-00-PM.zip", cairo))
        assertNull(parseBackupFileNameTime("other_2026-12-18_10-00-00.zip", cairo))
        assertNull(parseBackupFileNameTime("Masareefi_2026-12-18.zip", cairo))
    }

    @Test
    fun `mixed old and new names sort by actual time newest first`() {
        // As raw text, "10-30-PM" < "09-00-AM" and the old "22-00" name
        // would beat both; by actual time the order is PM, then 22:00 old
        // is earlier than 10:30 PM, then morning.
        val items = listOf(
            DriveBackupItem("morning", "Masareefi_2026-12-18_09-00-00-AM.zip", ""),
            DriveBackupItem("old-evening", "Masareefi_2026-12-18_22-00-00.zip", ""),
            DriveBackupItem("new-evening", "Masareefi_2026-12-18_10-30-00-PM.zip", ""),
            DriveBackupItem("yesterday", "Masareefi_2026-12-17_11-59-00-PM.zip", "")
        )
        assertEquals(
            listOf("new-evening", "old-evening", "morning", "yesterday"),
            BackupEngine.sortedNewestFirst(items).map { it.id }
        )
    }

    @Test
    fun `pruning keeps newest two across mixed name formats`() {
        val items = listOf(
            DriveBackupItem("a", "Masareefi_2026-12-18_09-00-00-AM.zip", ""),
            DriveBackupItem("b", "Masareefi_2026-12-18_10-30-00-PM.zip", ""),
            DriveBackupItem("c", "Masareefi_2026-12-18_22-00-00.zip", "")
        )
        // Newest two are b (22:30) and c (22:00); the morning one goes,
        // even though its name sorts first as text.
        assertEquals(
            listOf("a"),
            BackupEngine.backupsToDelete(items, uploadedId = "b").map { it.id }
        )
    }

    @Test
    fun `unparseable name falls back to drive modified time`() {
        val items = listOf(
            DriveBackupItem("named", "Masareefi_2026-12-18_09-00-00-AM.zip", ""),
            DriveBackupItem("renamed", "my-backup.zip", "2026-12-18T21:00:00.000Z")
        )
        // 21:00 UTC is after 09:00 Cairo on the same day.
        assertEquals(
            listOf("renamed", "named"),
            BackupEngine.sortedNewestFirst(items).map { it.id }
        )
    }
}
