package com.example.overbolt.network

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * =========================================================================================
 * GITHUB RELEASES IN-APP SELF-UPDATER (SELF-DISTRIBUTED OPEN-SOURCE EDITION)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Because OverBolt OS is distributed directly via GitHub Releases (not Google Play), this
 * updater lets users:
 *  1. Query the public GitHub Releases REST API (`GET /repos/{owner}/{repo}/releases`) to
 *     find the newest APK build (including our rolling `latest` pre-release from CI).
 *  2. Stream the `.apk` directly into `cacheDir/updates/` with live download progress,
 *     verifying that the download URL belongs strictly to an HTTPS GitHub domain.
 *  3. Hand the downloaded APK to Android's native system package installer via `FileProvider`,
 *     triggering an in-place update that preserves all Room trips, charges, and settings.
 */
data class GitHubReleaseUpdateInfo(
    val repoSlug: String,
    val tagName: String,
    val releaseTitle: String,
    val publishedAt: String,
    val isPreRelease: Boolean,
    val releaseNotes: String,
    val releasePageUrl: String,
    val preferredApkName: String?,
    val preferredApkDownloadUrl: String?,
    val watchZpkDownloadUrl: String?,
    val remoteVersionCode: Int?,
    val currentVersionCode: Int,
    val currentVersionName: String,
    val isUpdateAvailable: Boolean
)

sealed class GitHubUpdateUiState {
    data object Idle : GitHubUpdateUiState()
    data object Checking : GitHubUpdateUiState()
    data class Success(val info: GitHubReleaseUpdateInfo) : GitHubUpdateUiState()
    data class Error(val message: String) : GitHubUpdateUiState()
}

class GitHubReleaseUpdater {

    private val apiClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    // Separate client with generous read timeout for multi-megabyte APK downloads
    private val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Normalizes either `"owner/repo"` or `"https://github.com/owner/repo(.git)"` into `"owner/repo"`.
     */
    fun normalizeRepoSlug(rawInput: String): String? {
        val cleaned = rawInput.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .removeSuffix(".git")
            .trim('/')
        val parts = cleaned.split("/").filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1]
        val valid = Regex("^[A-Za-z0-9._-]+$")
        return if (valid.matches(owner) && valid.matches(repo)) "$owner/$repo" else null
    }

    suspend fun checkLatestRelease(
        rawRepoSlug: String,
        currentVersionCode: Int,
        currentVersionName: String
    ): Result<GitHubReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        val slug = normalizeRepoSlug(rawRepoSlug)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Enter a valid GitHub repository as owner/repo (e.g. yourname/Overbolt-OS-Bolt-EV).")
            )

        runCatching {
            val apiUrl = "https://api.github.com/repos/$slug/releases?per_page=5"
            val request = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "OverBolt-OS-Android/$currentVersionName")
                .build()

            apiClient.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> error("Repository or releases not found for '$slug'. Confirm the repo is public and has at least one GitHub Release.")
                    403 -> error("GitHub API rate limit reached. Try again in a few minutes or open GitHub directly.")
                }
                if (!response.isSuccessful) {
                    error("GitHub API returned HTTP ${response.code}.")
                }
                val body = response.body?.string().orEmpty()
                val arr = JSONArray(body)
                if (arr.length() == 0) {
                    error("No GitHub Releases published yet for '$slug'. Push a commit to main to trigger the auto-build workflow.")
                }

                // Prefer the first non-draft release (GitHub returns newest first, including rolling `latest` pre-release)
                var chosen: JSONObject? = null
                for (i in 0 until arr.length()) {
                    val candidate = arr.optJSONObject(i) ?: continue
                    if (!candidate.optBoolean("draft", false)) {
                        chosen = candidate
                        break
                    }
                }
                val release = chosen ?: error("Only draft releases exist for '$slug'.")

                val tagName = release.optString("tag_name", "latest")
                val title = release.optString("name", tagName).ifBlank { tagName }
                val publishedAt = release.optString("published_at", "").take(10)
                val isPreRelease = release.optBoolean("prerelease", false)
                val notes = release.optString("body", "").trim()
                val htmlUrl = release.optString("html_url", "https://github.com/$slug/releases")

                // Locate best APK asset (release APK preferred, then debug APK, then any APK) + optional watch ZPK
                val assets = release.optJSONArray("assets") ?: JSONArray()
                var releaseApk: Pair<String, String>? = null
                var debugApk: Pair<String, String>? = null
                var anyApk: Pair<String, String>? = null
                var watchZpkUrl: String? = null

                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    val url = asset.optString("browser_download_url", "")
                    if (!url.startsWith("https://")) continue
                    val lower = name.lowercase()
                    when {
                        lower.endsWith(".apk") && lower.contains("release") -> releaseApk = name to url
                        lower.endsWith(".apk") && lower.contains("debug") -> debugApk = name to url
                        lower.endsWith(".apk") && anyApk == null -> anyApk = name to url
                        lower.endsWith(".zip") && lower.contains("zpk") -> watchZpkUrl = url
                    }
                }
                val bestApk = releaseApk ?: debugApk ?: anyApk

                // Parse versionCode emitted by our GitHub Actions workflow (`versionCode: 1005`)
                val versionCodeRegex = Regex("versionCode\\s*[:=]\\s*(\\d+)", RegexOption.IGNORE_CASE)
                val remoteCode = versionCodeRegex.find(notes)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: versionCodeRegex.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()

                val isNewer = when {
                    remoteCode != null -> remoteCode > currentVersionCode
                    else -> {
                        val normalizedRemote = title.lowercase()
                        val normalizedLocal = currentVersionName.lowercase()
                        normalizedRemote.isNotBlank() && !normalizedRemote.contains(normalizedLocal)
                    }
                }

                GitHubReleaseUpdateInfo(
                    repoSlug = slug,
                    tagName = tagName,
                    releaseTitle = title,
                    publishedAt = publishedAt,
                    isPreRelease = isPreRelease,
                    releaseNotes = notes.take(420),
                    releasePageUrl = htmlUrl,
                    preferredApkName = bestApk?.first,
                    preferredApkDownloadUrl = bestApk?.second,
                    watchZpkDownloadUrl = watchZpkUrl,
                    remoteVersionCode = remoteCode,
                    currentVersionCode = currentVersionCode,
                    currentVersionName = currentVersionName,
                    isUpdateAvailable = isNewer
                )
            }
        }
    }

    /**
     * Streams a verified GitHub Release `.apk` into `cacheDir/updates/` with live 0..100% progress.
     * Clears any previously cached update APK first so phone storage never grows over time.
     */
    suspend fun downloadApkToCache(
        context: Context,
        apkUrl: String,
        fileName: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val parsedHost = runCatching { Uri.parse(apkUrl).host.orEmpty().lowercase() }.getOrDefault("")
        val isTrustedGithubHost = apkUrl.startsWith("https://") && (
            parsedHost == "github.com" ||
                parsedHost.endsWith(".githubusercontent.com")
            )
        if (!isTrustedGithubHost) {
            return@withContext Result.failure(
                SecurityException("Refused APK download from non-GitHub host: $parsedHost")
            )
        }

        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Remove older cached APKs before writing the new update
            updatesDir.listFiles()?.forEach { it.delete() }

            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
            val targetFile = File(updatesDir, safeName)

            val request = Request.Builder()
                .url(apkUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "OverBolt-OS-Android-Updater")
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("APK download failed (HTTP ${response.code}).")
                }
                val body = response.body ?: error("Empty response body from GitHub.")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                var lastReportedPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }
            if (!targetFile.exists() || targetFile.length() < 1024L) {
                error("Downloaded APK file appears incomplete.")
            }
            onProgress(100)
            targetFile
        }
    }

    /**
     * Hands a cached `.apk` to Android's native Package Installer via `FileProvider`.
     * First verifies package ID, versionCode, and SHA-256 signing certificate match so any
     * signing key mismatch produces a clear backup-and-reinstall guide instead of Android's
     * cryptic "App not installed" dialog.
     */
    fun launchSystemApkInstaller(context: Context, apkFile: File): Result<String> = runCatching {
        if (!apkFile.exists()) {
            error("Update APK is no longer in cache. Please download again.")
        }

        // Pre-flight check: verify package ID, versionCode, and signing certificate match installed app
        checkApkUpdateCompatibility(context, apkFile)?.let { mismatchReason ->
            error(mismatchReason)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            return@runCatching "Enable 'Allow from this source' for OverBolt OS, then tap Install Downloaded APK."
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        "Launching Android installer for ${apkFile.name} (in-place update)..."
    }

    /**
     * Inspects the downloaded APK's manifest & SHA-256 signing certificate against the currently
     * installed OverBolt OS package. Returns null if compatible, or a plain-English reason if
     * Android's Package Installer would reject it with "App not installed".
     */
    private fun checkApkUpdateCompatibility(context: Context, apkFile: File): String? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } ?: return "Downloaded APK could not be parsed (file may be corrupted). Try downloading again."

        if (archiveInfo.packageName != context.packageName) {
            return "APK package mismatch (${archiveInfo.packageName} != ${context.packageName})."
        }

        val installedInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, flags)
        }

        val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installedInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            installedInfo.versionCode.toLong()
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }
        if (archiveCode < installedCode) {
            return "Cannot downgrade from versionCode $installedCode to $archiveCode."
        }

        val installedCerts = extractSignerSha256Set(installedInfo)
        val archiveCerts = extractSignerSha256Set(archiveInfo)
        if (installedCerts.isNotEmpty() && archiveCerts.isNotEmpty() && installedCerts != archiveCerts) {
            val curShort = installedCerts.first().take(10)
            val newShort = archiveCerts.first().take(10)
            return "Signing key changed ($curShort... -> $newShort...). Export your Vault JSON backup first, uninstall old OverBolt OS once, then install the new APK from GitHub Releases. Future updates will install in-place automatically."
        }
        return null
    }

    private fun extractSignerSha256Set(info: PackageInfo): Set<String> {
        val rawSigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return rawSigs.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02X".format(it) }
        }.toSet()
    }
}
