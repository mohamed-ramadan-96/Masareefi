package com.mohamedramadan.masareefi.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.mohamedramadan.masareefi.data.AppDatabase
import com.mohamedramadan.masareefi.domain.backupFileName
import com.mohamedramadan.masareefi.domain.parseBackupFileNameTime
import com.mohamedramadan.masareefi.domain.parseDriveModifiedTime
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

data class DriveBackupItem(
    val id: String,
    val name: String,
    val modifiedTime: String
)

/**
 * Backup/restore for مصاريفي, following the same approach as Medical Rep
 * Manager: a zip holding a consistent snapshot of the Room database plus a
 * small manifest, uploaded to a "Masareefi" folder in the user's own Google
 * Drive (drive.file scope via the Identity Authorization API), or exported
 * to / imported from a local file through the Storage Access Framework.
 */
object BackupEngine {

    // Mohamed asked to keep only the newest 2 backups on Drive: each new
    // upload deletes the oldest ones beyond that.
    private const val MAX_BACKUPS = 2
    private const val DRIVE = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    private const val FOLDER_NAME = "Masareefi"
    private const val MANIFEST = "backup-manifest.json"
    private const val DB_ENTRY = "db/${AppDatabase.DB_NAME}"

    private val REQUIRED_TABLES = listOf(
        "settings", "bill_templates", "months", "month_bills",
        "variable_expenses", "flows"
    )

    // ------------------------------------------------------------ local zip

    /** SQL for a consistent snapshot copy; the target file must not exist. */
    internal fun vacuumIntoSql(path: String): String =
        "VACUUM INTO '${path.replace("'", "''")}'"

    /**
     * Creates a validated backup zip in the cache dir and returns it.
     *
     * The database is never closed here: closing Room and reopening a new
     * instance stranded the UI on the old, closed DAO, so every add/edit/
     * delete after a backup silently failed until the process restarted
     * (the automatic backup worker runs in the same process, so it could
     * freeze the app too). VACUUM INTO takes a consistent snapshot while
     * the database stays open.
     */
    fun createLocalBackup(context: Context): File {
        val database = AppDatabase.get(context)
        val snapshot = File(context.cacheDir, "masareefi-snapshot-${UUID.randomUUID()}.db")
        try {
            database.openHelper.writableDatabase.execSQL(vacuumIntoSql(snapshot.path))
        } catch (_: Exception) {
            // VACUUM INTO needs SQLite 3.27+ (Android 11+); minSdk is 24.
            // Fallback: flush the WAL, then copy the file while Room stays
            // open. A write landing mid-copy can tear the snapshot, but
            // validateDatabaseFile below catches that and the backup fails
            // loudly instead of freezing the app.
            snapshot.delete()
            database.openHelper.writableDatabase
                .query("PRAGMA wal_checkpoint(FULL)").use { cursor ->
                    check(cursor.moveToFirst() && cursor.getInt(0) == 0) {
                        "تعذر تجهيز قاعدة البيانات للنسخ الاحتياطي."
                    }
                }
            val dbFile = context.getDatabasePath(AppDatabase.DB_NAME)
            check(dbFile.isFile && dbFile.length() > 0) { "ملف قاعدة البيانات مش موجود." }
            FileInputStream(dbFile).use { input ->
                FileOutputStream(snapshot).use { output -> input.copyTo(output) }
            }
        }

        try {
            validateDatabaseFile(snapshot)
            // 12-hour name with AM/PM, e.g. Masareefi_2026-12-18_10-30-00-PM.zip.
            // Old 24-hour names still parse and sort by actual time below.
            val output = File(context.cacheDir, backupFileName(System.currentTimeMillis()))
            val manifest = JSONObject()
                .put("app", "masareefi")
                .put("version", 1)
                .put("schemaVersion", AppDatabase.SCHEMA_VERSION)
                .put("createdAt", System.currentTimeMillis())
            ZipOutputStream(FileOutputStream(output)).use { zip ->
                zip.putNextEntry(ZipEntry(DB_ENTRY))
                FileInputStream(snapshot).use { it.copyTo(zip) }
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            return output
        } finally {
            snapshot.delete()
        }
    }

    /** Restores a backup zip chosen by the user (SAF import). */
    fun restoreFromLocalFile(context: Context, archive: File) {
        require(archive.isFile && archive.length() > 0) { "ملف النسخة الاحتياطية فاضي." }
        restoreArchive(context, archive)
    }

    private fun validateDatabaseFile(file: File) {
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            REQUIRED_TABLES.forEach { table ->
                db.rawQuery(
                    "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
                    arrayOf(table)
                ).use { cursor ->
                    check(cursor.moveToFirst()) { "النسخة الاحتياطية ناقصة جدول: $table" }
                }
            }
            db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                check(cursor.moveToFirst() && cursor.getString(0) == "ok") {
                    "فحص سلامة النسخة الاحتياطية فشل."
                }
            }
        } finally {
            db.close()
        }
    }

    private fun restoreArchive(context: Context, archive: File) {
        require(archive.length() <= 100L * 1024L * 1024L) { "ملف النسخة الاحتياطية كبير زيادة." }
        val staging = File(context.cacheDir, "restore-stage-${UUID.randomUUID()}").apply { mkdirs() }
        val dbTarget = context.getDatabasePath(AppDatabase.DB_NAME)
        val dbPrepared = File(dbTarget.parentFile, "${AppDatabase.DB_NAME}.restore-new")
        val dbOld = File(context.cacheDir, "restore-rollback-${UUID.randomUUID()}.db")
        var oldMoved = false
        var newInstalled = false
        var roomClosed = false
        try {
            // Extract only the two expected entries, rejecting anything else.
            var extracted = 0L
            ZipInputStream(FileInputStream(archive)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    check(name == DB_ENTRY || name == MANIFEST) {
                        "الملف ده مش نسخة احتياطية من مصاريفي."
                    }
                    val target = File(staging, name)
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            extracted += count
                            check(extracted <= 100L * 1024L * 1024L) {
                                "ملف النسخة الاحتياطية كبير زيادة."
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                    zip.closeEntry()
                }
            }

            val dbSource = File(staging, DB_ENTRY)
            val manifestFile = File(staging, MANIFEST)
            check(dbSource.isFile && dbSource.length() > 0 && manifestFile.isFile) {
                "النسخة الاحتياطية ناقصة."
            }
            val manifest = JSONObject(manifestFile.readText())
            check(manifest.optString("app") == "masareefi") {
                "الملف ده مش نسخة احتياطية من مصاريفي."
            }
            val schemaVersion = manifest.optInt("schemaVersion", 0)
            check(schemaVersion in 1..AppDatabase.SCHEMA_VERSION) {
                if (schemaVersion > AppDatabase.SCHEMA_VERSION) {
                    "النسخة دي من إصدار أحدث من التطبيق. حدّث التطبيق وحاول تاني."
                } else {
                    "النسخة الاحتياطية دي مش صالحة للاستعادة."
                }
            }

            // Validate the replacement before touching the installed data.
            dbPrepared.delete()
            dbSource.copyTo(dbPrepared, overwrite = true)
            validateDatabaseFile(dbPrepared)

            AppDatabase.closeForRestore()
            roomClosed = true
            dbTarget.parentFile?.mkdirs()
            if (dbTarget.exists()) {
                check(dbTarget.renameTo(dbOld)) { "تعذر حفظ البيانات الحالية قبل الاستعادة." }
                oldMoved = true
            }
            listOf("-wal", "-shm").forEach { suffix ->
                File(dbTarget.path + suffix).delete()
            }
            check(dbPrepared.renameTo(dbTarget)) { "تعذر تثبيت النسخة المستعادة." }
            newInstalled = true
            validateDatabaseFile(dbTarget)
            // Rebind the whole app to the restored file in place: the
            // instanceFlow emission recollects every flow, no restart.
            AppDatabase.reopenAfterRestore(context)
            roomClosed = false
        } catch (error: Exception) {
            // Roll back to the previous database.
            try {
                if (roomClosed) AppDatabase.closeForRestore()
                if (newInstalled) dbTarget.delete()
                listOf("-wal", "-shm").forEach { suffix ->
                    File(dbTarget.path + suffix).delete()
                }
                if (oldMoved && dbOld.exists()) {
                    check(dbOld.renameTo(dbTarget)) { "rollback failed" }
                }
            } catch (rollbackError: Exception) {
                throw java.io.IOException(
                    "الاستعادة فشلت والرجوع للبيانات القديمة ما كملش.",
                    error
                )
            }
            throw error
        } finally {
            dbPrepared.delete()
            dbOld.delete()
            staging.deleteRecursively()
            if (roomClosed) runCatching { AppDatabase.reopenAfterRestore(context) }
        }
    }

    // ------------------------------------------------------------- Drive API

    fun upload(context: Context, token: String, backup: File): DriveBackupItem {
        val folderId = getOrCreateFolder(token)
        val metadata = JSONObject()
            .put("name", backup.name)
            .put("mimeType", "application/zip")
            .put("parents", JSONArray().put(folderId))

        val init = URL("$UPLOAD/files?uploadType=resumable&fields=id,name,modifiedTime")
            .openConnection() as HttpURLConnection
        init.connectTimeout = 20_000
        init.readTimeout = 30_000
        init.requestMethod = "POST"
        init.doOutput = true
        init.setRequestProperty("Authorization", "Bearer $token")
        init.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        init.setRequestProperty("X-Upload-Content-Type", "application/zip")
        init.setRequestProperty("X-Upload-Content-Length", backup.length().toString())
        init.outputStream.use { it.write(metadata.toString().toByteArray(Charsets.UTF_8)) }
        check(init.responseCode in 200..299) { "تعذر بدء الرفع على Drive: ${responseText(init)}" }
        val uploadUrl = init.getHeaderField("Location")
            ?: error("Drive ما رجّعش رابط رفع.")
        init.disconnect()
        require(URL(uploadUrl).protocol == "https") { "رابط الرفع مش آمن." }

        val put = URL(uploadUrl).openConnection() as HttpURLConnection
        put.connectTimeout = 20_000
        put.readTimeout = 120_000
        put.requestMethod = "PUT"
        put.doOutput = true
        put.setRequestProperty("Authorization", "Bearer $token")
        put.setRequestProperty("Content-Type", "application/zip")
        put.setFixedLengthStreamingMode(backup.length())
        FileInputStream(backup).use { input ->
            put.outputStream.use { output -> input.copyTo(output) }
        }
        check(put.responseCode in 200..299) { "رفع النسخة على Drive فشل: ${responseText(put)}" }
        val result = JSONObject(put.inputStream.bufferedReader().use { it.readText() })
        put.disconnect()
        return DriveBackupItem(
            result.getString("id"),
            result.optString("name", backup.name),
            result.optString("modifiedTime", "")
        )
    }

    /**
     * When a backup was actually made: from its file name (new 12-hour
     * AM/PM names and old 24-hour names both parse), falling back to
     * Drive's modifiedTime. Sorting must use this, never the raw name —
     * "10-30-PM" sorts before "09-00-AM" as text but is later in the day.
     */
    internal fun backupTimeMillis(item: DriveBackupItem): Long =
        parseBackupFileNameTime(item.name)
            ?: parseDriveModifiedTime(item.modifiedTime)
            ?: 0L

    /** Newest backup first, by actual time. */
    internal fun sortedNewestFirst(items: List<DriveBackupItem>): List<DriveBackupItem> =
        items.sortedWith(
            compareByDescending<DriveBackupItem> { backupTimeMillis(it) }
                .thenByDescending { parseDriveModifiedTime(it.modifiedTime) ?: 0L }
                .thenByDescending { it.name }
        )

    /**
     * Backups beyond the newest [MAX_BACKUPS], to delete. The just-uploaded
     * backup is never deleted.
     */
    internal fun backupsToDelete(
        items: List<DriveBackupItem>,
        uploadedId: String
    ): List<DriveBackupItem> =
        sortedNewestFirst(items)
            .drop(MAX_BACKUPS)
            .filter { it.id != uploadedId }

    /** Uploads, then best-effort keeps only the newest [MAX_BACKUPS] backups. */
    fun uploadAndRetain(context: Context, token: String, backup: File): DriveBackupItem {
        val uploaded = upload(context, token, backup)
        runCatching {
            backupsToDelete(list(token), uploaded.id)
                .forEach { runCatching { delete(token, it) } }
        }
        return uploaded
    }

    fun list(token: String): List<DriveBackupItem> {
        val folder = findFolder(token) ?: return emptyList()
        val q = URLEncoder.encode("'$folder' in parents and trashed = false", "UTF-8")
        val url = URL(
            "$DRIVE/files?q=$q&orderBy=modifiedTime%20desc&pageSize=100" +
                "&fields=files(id,name,modifiedTime)"
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        try {
            check(connection.responseCode in 200..299) {
                "تعذر قراءة نسخ Drive: ${responseText(connection)}"
            }
            val files = JSONObject(
                connection.inputStream.bufferedReader().use { it.readText() }
            ).optJSONArray("files") ?: JSONArray()
            // Newest first by actual backup time, so the top row of the
            // list is always the latest backup.
            return sortedNewestFirst(
                (0 until files.length()).map { index ->
                    val item = files.getJSONObject(index)
                    DriveBackupItem(
                        item.getString("id"),
                        item.optString("name"),
                        item.optString("modifiedTime")
                    )
                }
            )
        } finally {
            connection.disconnect()
        }
    }

    fun delete(token: String, item: DriveBackupItem) {
        val connection = URL("$DRIVE/files/${URLEncoder.encode(item.id, "UTF-8")}")
            .openConnection() as HttpURLConnection
        connection.requestMethod = "DELETE"
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        try {
            check(connection.responseCode in 200..299) {
                "تعذر حذف النسخة من Drive: ${responseText(connection)}"
            }
        } finally {
            connection.disconnect()
        }
    }

    fun restore(context: Context, token: String, item: DriveBackupItem) {
        val zipFile = File(context.cacheDir, "restore-${System.currentTimeMillis()}.zip")
        val connection = URL("$DRIVE/files/${item.id}?alt=media")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 120_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        check(connection.responseCode in 200..299) {
            "تعذر تنزيل النسخة من Drive: ${responseText(connection)}"
        }
        connection.inputStream.use { input ->
            FileOutputStream(zipFile).use { input.copyTo(it) }
        }
        connection.disconnect()
        try {
            restoreArchive(context, zipFile)
        } finally {
            zipFile.delete()
        }
    }

    private fun findFolder(token: String): String? {
        val q = URLEncoder.encode(
            "name = '$FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' " +
                "and trashed = false",
            "UTF-8"
        )
        val connection = URL("$DRIVE/files?q=$q&pageSize=10&fields=files(id,name)")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        check(connection.responseCode in 200..299) {
            "تعذر الوصول لمجلد Drive: ${responseText(connection)}"
        }
        val files = JSONObject(
            connection.inputStream.bufferedReader().use { it.readText() }
        ).optJSONArray("files") ?: JSONArray()
        connection.disconnect()
        return if (files.length() == 0) null else files.getJSONObject(0).getString("id")
    }

    private fun getOrCreateFolder(token: String): String {
        findFolder(token)?.let { return it }
        val connection = URL("$DRIVE/files?fields=id").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        val body = JSONObject()
            .put("name", FOLDER_NAME)
            .put("mimeType", "application/vnd.google-apps.folder")
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        check(connection.responseCode in 200..299) {
            "تعذر إنشاء مجلد Drive: ${responseText(connection)}"
        }
        val id = JSONObject(
            connection.inputStream.bufferedReader().use { it.readText() }
        ).getString("id")
        connection.disconnect()
        return id
    }

    private fun responseText(connection: HttpURLConnection): String =
        try {
            connection.errorStream?.bufferedReader()?.use { it.readText() }
                ?: "HTTP ${connection.responseCode}"
        } catch (_: Exception) {
            "HTTP ${connection.responseCode}"
        }
}
