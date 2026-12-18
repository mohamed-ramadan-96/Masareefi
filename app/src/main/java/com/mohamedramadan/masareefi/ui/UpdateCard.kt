package com.mohamedramadan.masareefi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mohamedramadan.masareefi.BuildConfig
import com.mohamedramadan.masareefi.update.InstallResult
import com.mohamedramadan.masareefi.update.UpdateChecker
import com.mohamedramadan.masareefi.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Found(val info: UpdateInfo) : UpdateState
    data object Failed : UpdateState
}

/** Settings card: current version, a "search for update" button, and the result. */
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    var installing by remember { mutableStateOf<UpdateInfo?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp, pressedElevation = 0.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("التحديث", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "النسخة الحالية ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when (val current = state) {
                UpdateState.Idle -> Text(
                    "التطبيق بيدور على تحديث لوحده كل مرة تفتحه.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("بيدور على تحديث…", style = MaterialTheme.typography.bodyMedium)
                }
                UpdateState.UpToDate -> Text("انت على آخر نسخة.")
                UpdateState.Failed -> Text(
                    "معرفتش أوصل لجيت هاب. اتأكد من النت وجرب تاني.",
                    color = MaterialTheme.colorScheme.error
                )
                is UpdateState.Found -> {
                    Text(
                        "فيه نسخة جديدة ${current.info.versionName}",
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = { installing = current.info },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("نزّل وثبّت") }
                }
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        state = UpdateState.Checking
                        val result = UpdateChecker.latest()
                        state = result.fold(
                            onSuccess = { info ->
                                if (info == null) UpdateState.UpToDate else UpdateState.Found(info)
                            },
                            onFailure = { UpdateState.Failed }
                        )
                    }
                },
                enabled = state != UpdateState.Checking,
                modifier = Modifier.fillMaxWidth()
            ) { Text("ابحث عن تحديث") }
        }
    }

    installing?.let { info ->
        UpdateInstallDialog(info = info, onDismiss = { installing = null })
    }
}

/**
 * Runs once when the app opens. Shows a small prompt only when GitHub has a newer
 * release, and stays quiet after "بعدين" for that same version.
 */
@Composable
fun LaunchUpdateCheck() {
    val context = LocalContext.current
    var found by remember { mutableStateOf<UpdateInfo?>(null) }
    var installing by remember { mutableStateOf<UpdateInfo?>(null) }

    LaunchedEffect(Unit) {
        val info = UpdateChecker.latest().getOrNull() ?: return@LaunchedEffect
        if (info.versionName == UpdateChecker.skippedVersion(context)) return@LaunchedEffect
        found = info
    }

    found?.let { info ->
        AlertDialog(
            onDismissRequest = {
                UpdateChecker.markSkipped(context, info.versionName)
                found = null
            },
            title = { Text("فيه تحديث جديد ${info.versionName}") },
            text = {
                Text(
                    if (info.notes.isBlank()) "نسخة جديدة من مصاريفي جاهزة."
                    else info.notes.take(400)
                )
            },
            confirmButton = {
                TextButton(onClick = { found = null; installing = info }) { Text("حدّث") }
            },
            dismissButton = {
                TextButton(onClick = {
                    UpdateChecker.markSkipped(context, info.versionName)
                    found = null
                }) { Text("بعدين") }
            }
        )
    }

    installing?.let { info ->
        UpdateInstallDialog(info = info, onDismiss = { installing = null })
    }
}

/** Downloads the APK with a progress bar, then opens the system installer. */
@Composable
private fun UpdateInstallDialog(info: UpdateInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var progress by remember { mutableStateOf(0f) }
    var message by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(true) }

    LaunchedEffect(info) {
        try {
            val apk = withContext(Dispatchers.IO) {
                UpdateChecker.download(context, info) { value -> progress = value }
            }
            progress = 1f
            val result = withContext(Dispatchers.Main) { UpdateChecker.install(context, apk) }
            downloading = false
            message = when (result) {
                InstallResult.STARTED -> null
                InstallResult.NEEDS_PERMISSION ->
                    "فعّل «تثبيت تطبيقات مجهولة» لمصاريفي، وبعدين اضغط تحديث تاني."
                InstallResult.WRONG_SIGNER ->
                    "الملف اللي نزل مش متوقع (توقيع مختلف)، فمش هيتثبت."
            }
        } catch (t: Throwable) {
            downloading = false
            message = "التنزيل مكملش. اتأكد من النت وجرب تاني."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تحديث ${info.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    message != null -> Text(message.orEmpty())
                    downloading -> {
                        Text("بينزّل النسخة الجديدة…")
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> Text("خلص التنزيل. لو التثبيت مفتحش، افتح التطبيق تاني.")
                }
            }
        },
        confirmButton = {
            if (downloading) {
                TextButton(onClick = onDismiss) { Text("إلغاء") }
            } else {
                TextButton(onClick = onDismiss) { Text("تمام") }
            }
        }
    )
}
