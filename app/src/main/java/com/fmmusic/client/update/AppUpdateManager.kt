package com.fmmusic.client.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.fmmusic.client.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

@JvmField
val CURRENT_APP_VERSION: String = BuildConfig.VERSION_NAME

data class ReleaseUpdateInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Int?,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val releasePageUrl: String,
    val apkSizeBytes: Long,
    val publishedAt: String,
    val isMandatory: Boolean = false
) {
    val sizeFormatted: String
        get() {
            if (apkSizeBytes <= 0L) return "Unknown size"
            val mb = apkSizeBytes / (1024.0 * 1024.0)
            return String.format("%.1f MB", mb)
        }
}

data class AppUpdateUiState(
    val currentVersionName: String = AppUpdateManager.CURRENT_APP_VERSION,
    val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    val githubRepo: String = "",
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val availableUpdate: ReleaseUpdateInfo? = null,
    val showPromptDialog: Boolean = false,
    val upToDateMessage: String? = null,
    val errorMessage: String? = null,
    val needsInstallPermission: Boolean = false,
    val downloadedApkFile: File? = null
)

class AppUpdateManager(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val mutableState = MutableStateFlow(
        AppUpdateUiState(
            githubRepo = resolveInitialRepo()
        )
    )
    val state = mutableState.asStateFlow()

    private fun resolveInitialRepo(): String {
        if (BuildConfig.UPDATE_MANIFEST_URL.isNotBlank()) {
            return BuildConfig.UPDATE_MANIFEST_URL.trim()
        }
        return sanitizeRepoSlug(BuildConfig.GITHUB_REPO).ifBlank { OFFICIAL_GITHUB_REPO }
    }

    fun dismissPrompt() {
        mutableState.update { it.copy(showPromptDialog = false) }
    }

    fun skipUpdateVersion(tagName: String) {
        prefs.edit().putString(KEY_SKIPPED_TAG, tagName).apply()
        mutableState.update {
            it.copy(
                showPromptDialog = false
            )
        }
    }

    fun openPromptIfAvailable() {
        mutableState.update { cur ->
            if (cur.availableUpdate != null) cur.copy(showPromptDialog = true) else cur
        }
    }

    fun clearStatusMessages() {
        mutableState.update { it.copy(errorMessage = null, upToDateMessage = null) }
    }

    fun checkForUpdates(forceManual: Boolean = false, openPromptDialog: Boolean = true) {
        val source = resolveInitialRepo()
        val isDirectUrl = isDirectManifestUrl(source)

        if (mutableState.value.isChecking) return

        mutableState.update {
            it.copy(
                githubRepo = source,
                isChecking = true,
                errorMessage = null,
                upToDateMessage = null
            )
        }

        scope.launch {
            try {
                val release = withContext(Dispatchers.IO) {
                    if (isDirectUrl) {
                        fetchDirectManifest(source, fallbackRepo = null)
                    } else {
                        val latestManifestUrl = "https://github.com/$source/releases/latest/download/update-manifest.json"
                        runCatching { fetchDirectManifest(latestManifestUrl, fallbackRepo = source) }
                            .getOrNull()
                            ?: fetchLatestGithubRelease(source)
                    }
                }

                if (release == null) {
                    mutableState.update {
                        it.copy(
                            isChecking = false,
                            upToDateMessage = if (forceManual) "No APK updates published yet." else null
                        )
                    }
                    return@launch
                }

                val isNewer = isNewerVersion(
                    remoteVersionName = release.versionName,
                    remoteVersionCode = release.versionCode,
                    currentVersionName = CURRENT_APP_VERSION,
                    currentVersionCode = BuildConfig.VERSION_CODE
                )

                val skippedTag = prefs.getString(KEY_SKIPPED_TAG, null)

                if (isNewer) {
                    val shouldAutoShow = openPromptDialog &&
                        (forceManual || release.isMandatory || skippedTag != release.tagName)
                    mutableState.update {
                        it.copy(
                            isChecking = false,
                            availableUpdate = release,
                            showPromptDialog = shouldAutoShow,
                            upToDateMessage = null
                        )
                    }
                } else {
                    mutableState.update {
                        it.copy(
                            isChecking = false,
                            availableUpdate = null,
                            showPromptDialog = false,
                            upToDateMessage = if (forceManual) {
                                "You are on the latest version (v$CURRENT_APP_VERSION)."
                            } else null
                        )
                    }
                }
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(
                        isChecking = false,
                        errorMessage = if (forceManual) {
                            e.message ?: "Could not check for the latest update."
                        } else null
                    )
                }
            }
        }
    }

    fun downloadAndInstallUpdate(release: ReleaseUpdateInfo) {
        if (mutableState.value.isDownloading) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            mutableState.update {
                it.copy(
                    needsInstallPermission = true,
                    errorMessage = "Allow 'Install unknown apps' for FM Music, then tap Update Now again."
                )
            }
            openInstallPermissionSettings()
            return
        }

        mutableState.update {
            it.copy(
                isDownloading = true,
                downloadProgress = 0f,
                errorMessage = null,
                needsInstallPermission = false
            )
        }

        scope.launch {
            try {
                val apkFile = withContext(Dispatchers.IO) {
                    val updatesDir = File(context.cacheDir, "updates")
                    if (!updatesDir.exists()) updatesDir.mkdirs()
                    updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }
                    val safeVer = release.versionName.replace(Regex("[^A-Za-z0-9._-]"), "").ifBlank { "latest" }
                    val outFile = File(updatesDir, "FM-Music-v$safeVer.apk")

                    val conn = (URL(release.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 30000
                        useCaches = false
                        instanceFollowRedirects = true
                        setRequestProperty("Cache-Control", "no-cache")
                        setRequestProperty("Accept", "application/octet-stream")
                        setRequestProperty("User-Agent", "FM-Music-Android/$CURRENT_APP_VERSION")
                    }
                    conn.connect()

                    if (conn.responseCode !in 200..299) {
                        throw IllegalStateException("Download failed (HTTP ${conn.responseCode})")
                    }

                    val totalBytes = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSizeBytes
                    var downloaded = 0L
                    var lastReportedPct = -1

                    conn.inputStream.use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (totalBytes > 0L) {
                                    val progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    val pct = (progress * 100).toInt()
                                    if (pct != lastReportedPct) {
                                        lastReportedPct = pct
                                        mutableState.update { it.copy(downloadProgress = progress) }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }

                    if (!outFile.exists() || outFile.length() == 0L) {
                        throw IllegalStateException("Downloaded APK file was empty.")
                    }
                    outFile
                }

                mutableState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        downloadedApkFile = apkFile
                    )
                }

                launchApkInstaller(apkFile)
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 0f,
                        errorMessage = e.message ?: "Failed to download APK update."
                    )
                }
            }
        }
    }

    fun launchApkInstaller(apkFile: File) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            mutableState.update {
                it.copy(errorMessage = "No Android package installer available on this device.")
            }
        }
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                try {
                    val fallback = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                } catch (_: Exception) {}
            }
        }
    }

    fun openInBrowser(url: String) {
        if (url.isBlank()) return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            mutableState.update {
                it.copy(errorMessage = "No browser app found to open link.")
            }
        }
    }

    private fun fetchLatestGithubRelease(repo: String): ReleaseUpdateInfo? {
        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "FM-Music-Android/$CURRENT_APP_VERSION")
        }
        conn.connect()

        if (conn.responseCode == 404) return null
        if (conn.responseCode !in 200..299) {
            throw IllegalStateException("Update server returned HTTP ${conn.responseCode}")
        }

        val bodyText = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(bodyText)

        val tagName = json.optString("tag_name", "").trim()
        val releaseTitle = json.optString("name", tagName).ifBlank { tagName }
        val releaseBody = json.optString("body", "").trim()
        val releasePageUrl = json.optString("html_url", "https://github.com/$repo/releases")
        val publishedAt = json.optString("published_at", "")
        val assets = json.optJSONArray("assets")

        var apkUrl = ""
        var apkSize = 0L
        var manifestUrl = ""

        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val assetName = asset.optString("name", "")
                val downloadUrl = asset.optString("browser_download_url", "")
                if (assetName == "update-manifest.json" && downloadUrl.isNotBlank()) {
                    manifestUrl = downloadUrl
                } else if (assetName.endsWith(".apk", ignoreCase = true) && downloadUrl.isNotBlank()) {
                    // Prefer versioned APK over FM-Music-latest.apk if both exist
                    if (apkUrl.isBlank() || !assetName.contains("latest", ignoreCase = true)) {
                        apkUrl = downloadUrl
                        apkSize = asset.optLong("size", 0L)
                    }
                }
            }
        }

        var manifestVersionCode: Int? = null
        var manifestVersionName: String? = null
        var manifestNotes: String? = null
        var manifestMandatory = false

        if (manifestUrl.isNotBlank()) {
            try {
                val mConn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                    useCaches = false
                    instanceFollowRedirects = true
                    setRequestProperty("Cache-Control", "no-cache")
                }
                mConn.connect()
                if (mConn.responseCode in 200..299) {
                    val mJson = JSONObject(mConn.inputStream.bufferedReader().use { it.readText() })
                    if (mJson.has("versionCode")) {
                        manifestVersionCode = mJson.optInt("versionCode")
                    }
                    manifestVersionName = mJson.optString("versionName", "").takeIf { it.isNotBlank() }
                    manifestNotes = mJson.optString("releaseNotes", "").takeIf { it.isNotBlank() }
                    manifestMandatory = mJson.optBoolean("mandatory", false)
                    if (apkUrl.isBlank()) {
                        apkUrl = mJson.optString("apkUrl", "")
                    }
                    if (apkSize <= 0L && mJson.has("sizeBytes")) {
                        apkSize = mJson.optLong("sizeBytes", 0L)
                    }
                }
            } catch (_: Exception) {}
        }

        if (apkUrl.isBlank()) return null

        val cleanVersionName = (manifestVersionName ?: tagName).removePrefix("v").removePrefix("V")
        val cleanNotes = (manifestNotes ?: releaseBody)
            .ifBlank { "A newer FM Music update is ready to install." }

        return ReleaseUpdateInfo(
            tagName = tagName.ifBlank { "v$cleanVersionName" },
            versionName = cleanVersionName,
            versionCode = manifestVersionCode,
            releaseTitle = releaseTitle,
            releaseNotes = cleanNotes,
            apkDownloadUrl = apkUrl,
            releasePageUrl = releasePageUrl,
            apkSizeBytes = apkSize,
            publishedAt = publishedAt,
            isMandatory = manifestMandatory
        )
    }

    private fun fetchDirectManifest(manifestUrl: String, fallbackRepo: String?): ReleaseUpdateInfo? {
        val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Pragma", "no-cache")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "FM-Music-Android/$CURRENT_APP_VERSION")
        }
        conn.connect()

        if (conn.responseCode == 404) return null
        if (conn.responseCode !in 200..299) {
            throw IllegalStateException("Update server returned HTTP ${conn.responseCode}")
        }

        val mJson = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val rawApkUrl = mJson.optString("apkUrl", "").trim()
        val versionName = mJson.optString("versionName", "1.0.0").removePrefix("v").removePrefix("V")
        val versionCode = if (mJson.has("versionCode")) mJson.optInt("versionCode") else null
        val tagName = mJson.optString("tagName", "v$versionName").ifBlank { "v$versionName" }

        val resolvedApkUrl = when {
            rawApkUrl.startsWith("http://") || rawApkUrl.startsWith("https://") -> rawApkUrl
            rawApkUrl.isNotBlank() -> URL(URL(manifestUrl), rawApkUrl).toString()
            !fallbackRepo.isNullOrBlank() -> "https://github.com/$fallbackRepo/releases/latest/download/FM-Music-latest.apk"
            else -> return null
        }

        val releaseNotes = mJson.optString("releaseNotes", "").ifBlank {
            "A newer FM Music Android update is ready to install."
        }
        val sizeBytes = mJson.optLong("sizeBytes", 0L)
        val publishedAt = mJson.optString("publishedAt", "")
        val isMandatory = mJson.optBoolean("mandatory", false)
        val pageUrl = if (!fallbackRepo.isNullOrBlank()) {
            "https://github.com/$fallbackRepo/releases/tag/$tagName"
        } else {
            manifestUrl
        }

        return ReleaseUpdateInfo(
            tagName = tagName,
            versionName = versionName,
            versionCode = versionCode,
            releaseTitle = "FM Music $tagName",
            releaseNotes = releaseNotes,
            apkDownloadUrl = resolvedApkUrl,
            releasePageUrl = pageUrl,
            apkSizeBytes = sizeBytes,
            publishedAt = publishedAt,
            isMandatory = isMandatory
        )
    }

    companion object {
        @JvmField
        val CURRENT_APP_VERSION: String = BuildConfig.VERSION_NAME
        const val OFFICIAL_GITHUB_REPO = "AmRohanOnly/FM-Music-"

        private const val PREFS_NAME = "fm_music_prefs"
        private const val KEY_SKIPPED_TAG = "skipped_update_tag"

        fun isDirectManifestUrl(raw: String): Boolean {
            val t = raw.trim().lowercase()
            return t.startsWith("https://") && !t.startsWith("https://github.com/")
        }

        fun sanitizeRepoSlug(raw: String): String {
            val trimmed = raw.trim()
            if (isDirectManifestUrl(trimmed)) return trimmed
            val s = trimmed
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .removeSuffix(".git")
                .trim('/')
            val parts = s.split("/").filter { it.isNotBlank() }
            return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else s
        }

        fun compareSemanticVersions(remote: String, current: String): Int {
            val rParts = remote.removePrefix("v").removePrefix("V")
                .split(Regex("[^0-9]+"))
                .filter { it.isNotBlank() }
                .mapNotNull { it.toIntOrNull() }
            val cParts = current.removePrefix("v").removePrefix("V")
                .split(Regex("[^0-9]+"))
                .filter { it.isNotBlank() }
                .mapNotNull { it.toIntOrNull() }

            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r != c) return r.compareTo(c)
            }
            return 0
        }

        fun isNewerVersion(
            remoteVersionName: String,
            remoteVersionCode: Int?,
            currentVersionName: String,
            currentVersionCode: Int
        ): Boolean {
            if (remoteVersionCode != null && remoteVersionCode > currentVersionCode) {
                return true
            }
            return compareSemanticVersions(remoteVersionName, currentVersionName) > 0
        }
    }
}
