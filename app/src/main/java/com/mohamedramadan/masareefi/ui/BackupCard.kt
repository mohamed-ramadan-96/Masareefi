package com.mohamedramadan.masareefi.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.mohamedramadan.masareefi.backup.BackupEngine
import com.mohamedramadan.masareefi.backup.BackupFrequency
import com.mohamedramadan.masareefi.backup.DriveBackupItem
import com.mohamedramadan.masareefi.backup.DriveBackupScheduler
import com.mohamedramadan.masareefi.domain.backupFileName
import com.mohamedramadan.masareefi.domain.formatDateAndTimeLines
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.findActivity(): Activity {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    error("No activity found")
}

/** Date line and time line for a backup, newest-format, 12-hour. */
private fun backupDateTimeLines(item: DriveBackupItem): Pair<String, String>? {
    val millis = BackupEngine.backupTimeMillis(item)
    if (millis <= 0L) return null
    return formatDateAndTimeLines(millis)
}

/**
 * Backup card in settings: Google Drive (manual + automatic (daily or weekly) + restore)
 * and manual file export/import that works without any Google setup.
 */
@Composable
fun BackupCard(onRestored: () -> Unit) {
    val context = LocalContext.current
    val activity = remember { context.findActivity() }
    val prefs = remember {
        context.getSharedPreferences(DriveBackupScheduler.PREFS, Context.MODE_PRIVATE)
    }
    val scope = rememberCoroutineScope()

    var autoEnabled by remember {
        mutableStateOf(prefs.getBoolean(DriveBackupScheduler.KEY_ENABLED, false))
    }
    var autoFrequency by remember {
        mutableStateOf(DriveBackupScheduler.frequency(context))
    }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lastBackupAt by remember {
        mutableLongStateOf(prefs.getLong(DriveBackupScheduler.KEY_LAST_BACKUP, 0L))
    }
    var lastError by remember {
        mutableStateOf(prefs.getString(DriveBackupScheduler.KEY_LAST_ERROR, null))
    }
    var driveBackups by remember { mutableStateOf<List<DriveBackupItem>?>(null) }
    var restoreCandidate by remember { mutableStateOf<DriveBackupItem?>(null) }
    var deleteCandidate by remember { mutableStateOf<DriveBackupItem?>(null) }
    var importCandidate by remember { mutableStateOf<Uri?>(null) }
    var pendingAction by remember { mutableStateOf<((String) -> Unit)?>(null) }

    fun showError(message: String) {
        errorMessage = message
    }

    fun markBackupDone() {
        lastBackupAt = System.currentTimeMillis()
        lastError = null
        prefs.edit()
            .putLong(DriveBackupScheduler.KEY_LAST_BACKUP, lastBackupAt)
            .remove(DriveBackupScheduler.KEY_LAST_ERROR)
            .apply()
    }

    val authorizationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            try {
                val authorization = Identity.getAuthorizationClient(activity)
                    .getAuthorizationResultFromIntent(result.data!!)
                val access = authorization.accessToken
                if (!access.isNullOrBlank()) {
                    pendingAction?.also { action ->
                        pendingAction = null
                        action(access)
                    }
                } else {
                    showError("Google Drive ما رجّعش تصريح دخول.")
                }
            } catch (error: Exception) {
                showError(
                    "تعذر ربط Google Drive: " +
                        (error.localizedMessage ?: error.javaClass.simpleName)
                )
            }
        }
    }

    fun authorize(after: (String) -> Unit) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DriveBackupScheduler.DRIVE_SCOPE)))
            .build()
        Identity.getAuthorizationClient(activity).authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pending = result.pendingIntent
                    if (pending != null) {
                        pendingAction = after
                        authorizationLauncher.launch(
                            IntentSenderRequest.Builder(pending.intentSender).build()
                        )
                    } else {
                        showError("تعذر بدء طلب إذن Google Drive.")
                    }
                } else {
                    val access = result.accessToken
                    if (!access.isNullOrBlank()) {
                        after(access)
                    } else {
                        showError("Google Drive ما رجّعش تصريح دخول.")
                    }
                }
            }
            .addOnFailureListener { error ->
                showError(
                    "فشل ربط Google Drive: " +
                        (error.localizedMessage ?: error.javaClass.simpleName)
                )
            }
    }

    fun backupNow() {
        authorize { token ->
            scope.launch {
                busy = true
                try {
                    withContext(Dispatchers.IO) {
                        val file = BackupEngine.createLocalBackup(context)
                        try {
                            BackupEngine.uploadAndRetain(context, token, file)
                        } finally {
                            file.delete()
                        }
                    }
                    markBackupDone()
                    context.confirmSaved("تم حفظ النسخة على Google Drive")
                } catch (error: Exception) {
                    showError(
                        "النسخ الاحتياطي فشل: " +
                            (error.localizedMessage ?: error.javaClass.simpleName)
                    )
                } finally {
                    busy = false
                }
            }
        }
    }

    fun loadDriveBackups() {
        authorize { token ->
            scope.launch {
                busy = true
                try {
                    driveBackups = withContext(Dispatchers.IO) { BackupEngine.list(token) }
                } catch (error: Exception) {
                    showError(
                        "تعذر تحميل نسخ Drive: " +
                            (error.localizedMessage ?: error.javaClass.simpleName)
                    )
                } finally {
                    busy = false
                }
            }
        }
    }

    fun restoreFromDrive(item: DriveBackupItem) {
        authorize { token ->
            scope.launch {
                busy = true
                try {
                    withContext(Dispatchers.IO) { BackupEngine.restore(context, token, item) }
                    driveBackups = null
                    // The data layer already rebound to the restored
                    // database in place; just refresh the period and
                    // confirm, with no restart and no flash.
                    onRestored()
                    context.confirmSaved("تمت الاستعادة بنجاح")
                } catch (error: Exception) {
                    showError(
                        "الاستعادة فشلت: " +
                            (error.localizedMessage ?: error.javaClass.simpleName)
                    )
                } finally {
                    busy = false
                }
            }
        }
    }

    fun deleteDriveBackup(item: DriveBackupItem) {
        authorize { token ->
            scope.launch {
                busy = true
                try {
                    driveBackups = withContext(Dispatchers.IO) {
                        BackupEngine.delete(token, item)
                        BackupEngine.list(token)
                    }
                    context.confirmSaved("اتحذفت النسخة من Google Drive")
                } catch (error: Exception) {
                    showError(
                        "حذف النسخة فشل: " +
                            (error.localizedMessage ?: error.javaClass.simpleName)
                    )
                } finally {
                    busy = false
                }
            }
        }
    }

    // ---- Manual file export / import (works without Google) ----

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                try {
                    withContext(Dispatchers.IO) {
                        val file = BackupEngine.createLocalBackup(context)
                        try {
                            val out = context.contentResolver.openOutputStream(uri)
                                ?: error("تعذر فتح الملف للحفظ.")
                            out.use { output ->
                                file.inputStream().use { it.copyTo(output) }
                            }
                        } finally {
                            file.delete()
                        }
                    }
                    markBackupDone()
                    context.confirmSaved("تم حفظ ملف النسخة الاحتياطية")
                } catch (error: Exception) {
                    showError(
                        "حفظ الملف فشل: " +
                            (error.localizedMessage ?: error.javaClass.simpleName)
                    )
                } finally {
                    busy = false
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importCandidate = uri
    }

    fun restoreFromFile(uri: Uri) {
        scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val temp = File(context.cacheDir, "import-backup.zip")
                    val input = context.contentResolver.openInputStream(uri)
                        ?: error("تعذر قراءة الملف.")
                    input.use { stream ->
                        FileOutputStream(temp).use { stream.copyTo(it) }
                    }
                    try {
                        BackupEngine.restoreFromLocalFile(context, temp)
                    } finally {
                        temp.delete()
                    }
                }
                onRestored()
                context.confirmSaved("تمت الاستعادة بنجاح")
            } catch (error: Exception) {
                showError(
                    "الاستعادة فشلت: " +
                        (error.localizedMessage ?: error.javaClass.simpleName)
                )
            } finally {
                busy = false
            }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "النسخ الاحتياطي",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                "احفظ نسخة من بياناتك على Google Drive أو في ملف، " +
                    "عشان لو التطبيق اتمسح تقدر ترجعها.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (lastBackupAt > 0) {
                val (dateLine, timeLine) = formatDateAndTimeLines(lastBackupAt)
                Text(
                    "آخر نسخة: $dateLine",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    timeLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            lastError?.let { error ->
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (busy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator()
                    Text("شغال…")
                }
            }

            Button(
                onClick = { backupNow() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("انسخ دلوقتي على Google Drive") }

            OutlinedButton(
                onClick = { loadDriveBackups() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("استعادة من Google Drive") }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("نسخ تلقائي", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (autoFrequency == BackupFrequency.WEEKLY) {
                            "نسخة كل أسبوع على Drive لوحده."
                        } else {
                            "نسخة كل يوم على Drive لوحده."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoEnabled,
                    onCheckedChange = { enabled ->
                        autoEnabled = enabled
                        DriveBackupScheduler.configure(context, enabled, autoFrequency)
                        if (enabled) {
                            // Link the account now so the worker can run.
                            authorize { }
                        }
                        context.confirmSaved(
                            if (enabled) "النسخ التلقائي اتفعّل" else "النسخ التلقائي اتوقف"
                        )
                    }
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = autoFrequency == BackupFrequency.DAILY,
                    onClick = {
                        if (autoFrequency != BackupFrequency.DAILY) {
                            autoFrequency = BackupFrequency.DAILY
                            DriveBackupScheduler.setFrequency(
                                context,
                                BackupFrequency.DAILY
                            )
                            context.confirmSaved("النسخ التلقائي بقى يومي")
                        }
                    },
                    label = { Text("يومي") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = autoFrequency == BackupFrequency.WEEKLY,
                    onClick = {
                        if (autoFrequency != BackupFrequency.WEEKLY) {
                            autoFrequency = BackupFrequency.WEEKLY
                            DriveBackupScheduler.setFrequency(
                                context,
                                BackupFrequency.WEEKLY
                            )
                            context.confirmSaved("النسخ التلقائي بقى أسبوعي")
                        }
                    },
                    label = { Text("أسبوعي") },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        exportLauncher.launch(
                            backupFileName(System.currentTimeMillis())
                        )
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) { Text("حفظ في ملف") }
                OutlinedButton(
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/zip", "application/octet-stream")
                        )
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) { Text("استعادة من ملف") }
            }
        }
    }

    // Drive backup list
    driveBackups?.let { backups ->
        AlertDialog(
            onDismissRequest = { driveBackups = null },
            title = { Text("نسخ Google Drive") },
            text = {
                if (backups.isEmpty()) {
                    Text("مفيش نسخ على Drive لسه.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // Newest on top, by actual backup time.
                        BackupEngine.sortedNewestFirst(backups)
                            .forEachIndexed { index, item ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = {
                                        driveBackups = null
                                        restoreCandidate = item
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        val lines = backupDateTimeLines(item)
                                        if (lines != null) {
                                            Text(
                                                "نسخة ${lines.first}" +
                                                    if (index == 0) " • الأحدث" else "",
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                lines.second,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme
                                                    .colorScheme.onSurfaceVariant
                                            )
                                        } else {
                                            Text(item.name)
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { deleteCandidate = item },
                                    enabled = !busy
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "احذف النسخة ${item.name}",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { driveBackups = null }) { Text("إلغاء") }
            }
        )
    }

    // Delete warning (Drive backup)
    deleteCandidate?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("حذف النسخة؟") },
            text = {
                val lines = backupDateTimeLines(item)
                Text(
                    if (lines != null) {
                        "نسخة ${lines.first}\n${lines.second}\n\n" +
                            "هتتحذف من Google Drive نهائيًا، ومش هتقدر ترجعها."
                    } else {
                        "النسخة «${item.name}» هتتحذف من Google Drive " +
                            "نهائيًا، ومش هتقدر ترجعها."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteCandidate = null
                    deleteDriveBackup(item)
                }) { Text("احذف") }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("إلغاء") }
            }
        )
    }

    // Restore warning (Drive)
    restoreCandidate?.let { item ->
        AlertDialog(
            onDismissRequest = { restoreCandidate = null },
            title = { Text("استعادة النسخة؟") },
            text = {
                val lines = backupDateTimeLines(item)
                Text(
                    if (lines != null) {
                        "بياناتك الحالية هتتستبدل ببيانات نسخة " +
                            "${lines.first}\n${lines.second}\n\n" +
                            "اللي سجلته بعد النسخة دي هيضيع."
                    } else {
                        "بياناتك الحالية هتتستبدل ببيانات النسخة «${item.name}». " +
                            "اللي سجلته بعد النسخة دي هيضيع."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    restoreCandidate = null
                    restoreFromDrive(item)
                }) { Text("استعيد") }
            },
            dismissButton = {
                TextButton(onClick = { restoreCandidate = null }) { Text("إلغاء") }
            }
        )
    }

    // Restore warning (file)
    importCandidate?.let { uri ->
        AlertDialog(
            onDismissRequest = { importCandidate = null },
            title = { Text("استعادة من الملف؟") },
            text = {
                Text(
                    "بياناتك الحالية هتتستبدل ببيانات الملف اللي اخترته. " +
                        "اللي سجلته بعد النسخة دي هيضيع."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    importCandidate = null
                    restoreFromFile(uri)
                }) { Text("استعيد") }
            },
            dismissButton = {
                TextButton(onClick = { importCandidate = null }) { Text("إلغاء") }
            }
        )
    }

    errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("حصلت مشكلة") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) { Text("تمام") }
            }
        )
    }
}
