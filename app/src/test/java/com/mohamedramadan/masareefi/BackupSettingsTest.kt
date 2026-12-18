package com.mohamedramadan.masareefi

import com.mohamedramadan.masareefi.backup.BackupEngine
import com.mohamedramadan.masareefi.backup.BackupFrequency
import com.mohamedramadan.masareefi.backup.DriveBackupItem
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupSettingsTest {

    @Test
    fun `frequency defaults to daily for unknown values`() {
        assertEquals(BackupFrequency.DAILY, BackupFrequency.fromDays(1))
        assertEquals(BackupFrequency.WEEKLY, BackupFrequency.fromDays(7))
        assertEquals(BackupFrequency.DAILY, BackupFrequency.fromDays(0))
        assertEquals(BackupFrequency.DAILY, BackupFrequency.fromDays(30))
    }

    @Test
    fun `only newest two backups are kept`() {
        val items = listOf(
            DriveBackupItem("1", "Masareefi_2026-12-15_10-00-00.zip", ""),
            DriveBackupItem("3", "Masareefi_2026-12-17_10-00-00.zip", ""),
            DriveBackupItem("2", "Masareefi_2026-12-16_10-00-00.zip", ""),
            DriveBackupItem("4", "Masareefi_2026-12-18_10-00-00.zip", "")
        )
        val toDelete = BackupEngine.backupsToDelete(items, uploadedId = "4")
        assertEquals(listOf("2", "1"), toDelete.map { it.id })
    }

    @Test
    fun `nothing deleted when two or fewer backups`() {
        val items = listOf(
            DriveBackupItem("1", "Masareefi_2026-12-17_10-00-00.zip", ""),
            DriveBackupItem("2", "Masareefi_2026-12-18_10-00-00.zip", "")
        )
        assertEquals(emptyList<DriveBackupItem>(), BackupEngine.backupsToDelete(items, "2"))
    }

    @Test
    fun `just uploaded backup is never deleted`() {
        // Clock skew: the new upload has the oldest-looking name.
        val items = listOf(
            DriveBackupItem("new", "Masareefi_2026-12-10_10-00-00.zip", ""),
            DriveBackupItem("a", "Masareefi_2026-12-18_10-00-00.zip", ""),
            DriveBackupItem("b", "Masareefi_2026-12-17_10-00-00.zip", "")
        )
        assertEquals(
            emptyList<DriveBackupItem>(),
            BackupEngine.backupsToDelete(items, uploadedId = "new")
        )
    }

    @Test
    fun `vacuum into quotes the snapshot path`() {
        assertEquals(
            "VACUUM INTO '/data/cache/snapshot.db'",
            BackupEngine.vacuumIntoSql("/data/cache/snapshot.db")
        )
        // A quote in the path is escaped by doubling, never breaking out.
        assertEquals(
            "VACUUM INTO '/data/it''s.db'",
            BackupEngine.vacuumIntoSql("/data/it's.db")
        )
    }
}
