package com.mohamedramadan.masareefi.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.mohamedramadan.masareefi.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** One published GitHub release that is newer than the installed app. */
data class UpdateInfo(
    val versionName: String,
    val downloadUrl: String,
    val releaseUrl: String,
    val notes: String
)

/** What happened when we handed the APK to Android. */
enum class InstallResult { STARTED, NEEDS_PERMISSION, WRONG_SIGNER }

/**
 * Checks the public Masareefi GitHub repository for a newer release, downloads the
 * APK and hands it to the system installer. No library needed: GitHub's REST API
 * and a plain HttpURLConnection are enough, and the app stays as small as it is.
 */
object UpdateChecker {

    private const val REPO = "mohamed-ramadan-96/Masareefi"
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/$REPO/releases/latest"
    private const val PREFS = "update"
    private const val KEY_SKIPPED = "skipped_version"

    /** Returns the newer release, or null when this install is already the latest. */
    suspend fun latest(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = httpGet(LATEST_RELEASE_URL)
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim().removePrefix("v").removePrefix("V")
            if (tag.isBlank() || !isNewer(tag, BuildConfig.VERSION_NAME)) {
                return@runCatching null
            }
            val apkUrl = apkAssetUrl(json, tag) ?: return@runCatching null
            UpdateInfo(
                versionName = tag,
                downloadUrl = apkUrl,
                releaseUrl = json.optString("html_url"),
                notes = json.optString("body").trim()
            )
        }
    }

    /**
     * Only the asset this app's own release job publishes, named exactly
     * Masareefi-<version>.apk. Anything else on the release is ignored.
     */
    private fun apkAssetUrl(json: JSONObject, version: String): String? {
        val expected = "Masareefi-$version.apk"
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (!asset.optString("name").equals(expected, ignoreCase = true)) continue
            val url = asset.optString("browser_download_url")
            if (url.isNotBlank()) return url
        }
        return null
    }

    /** Downloads the APK into cacheDir and reports progress from 0f to 1f. */
    suspend fun download(
        context: Context,
        info: UpdateInfo,
        onProgress: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val target = File(dir, "Masareefi-${info.versionName}.apk")

        var connection = open(info.downloadUrl)
        var redirects = 0
        while (connection.responseCode in 300..399 && redirects < 5) {
            val location = connection.getHeaderField("Location") ?: break
            connection.disconnect()
            connection = open(URL(location).toString())
            redirects++
        }
        if (connection.responseCode !in 200..299) {
            connection.disconnect()
            error("HTTP ${connection.responseCode}")
        }
        val total = connection.contentLengthLong
        connection.inputStream.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var written = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    written += read
                    if (total > 0) onProgress((written.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        connection.disconnect()
        if (target.length() <= 0L) error("empty download")
        target
    }

    /**
     * Opens the system installer for the downloaded APK, but only after checking
     * that the file is signed with the same key as the app already installed.
     * That way a replaced or foreign APK never reaches the installer.
     */
    fun install(context: Context, apk: File): InstallResult {
        if (!signedLikeThisApp(context, apk)) return InstallResult.WRONG_SIGNER
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return InstallResult.NEEDS_PERMISSION
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        return InstallResult.STARTED
    }

    /** Compares the downloaded APK's signing certificate with the installed app's. */
    private fun signedLikeThisApp(context: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            // No archive signing info before Android 9; the system installer still
            // refuses any update signed with a different key.
            return true
        }
        val manager = context.packageManager
        val archive = manager.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            ?.signingInfo ?: return false
        val installed = manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo ?: return false
        val archiveHashes = certificateHashes(archive)
        val installedHashes = certificateHashes(installed)
        return archiveHashes.isNotEmpty() && archiveHashes == installedHashes
    }

    private fun certificateHashes(info: SigningInfo): Set<String> {
        val signatures = runCatching { info.apkContentsSigners }.getOrNull() ?: return emptySet()
        return signatures.mapTo(mutableSetOf()) { signature ->
            val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
            digest.joinToString("") { byte -> "%02x".format(byte) }
        }
    }

    /** Version the user said "بعدين" to, so the launch check doesn't nag. */
    fun skippedVersion(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SKIPPED, "").orEmpty()

    fun markSkipped(context: Context, version: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_SKIPPED, version).apply()
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Masareefi-Android")
            setRequestProperty("Accept", "application/vnd.github+json")
        }

    private fun httpGet(url: String): String {
        val connection = open(url)
        try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    /** True when [candidate] is a strictly higher dotted version than [installed]. */
    fun isNewer(candidate: String, installed: String): Boolean {
        val a = candidate.split('.').map { it.toIntOrNull() ?: 0 }
        val b = installed.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
