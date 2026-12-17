package com.flymeclose.s24.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import com.flymeclose.s24.BuildConfig
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

object AppUpdateManager {

    const val REPO_OWNER = "blooflyrich"
    const val REPO_NAME = "flyme-freeform-close"
    const val API_LATEST_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    const val WEB_LATEST_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"

    private const val UPDATES_DIR_NAME = "updates"
    private const val MAX_APK_BYTES = 50L * 1024L * 1024L
    private const val MAX_REDIRECTS = 5
    private const val CHECK_CONNECT_TIMEOUT_MS = 10_000
    private const val CHECK_READ_TIMEOUT_MS = 15_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 25_000
    private const val BUFFER_SIZE = 16 * 1024

    fun isValidHttpsUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        return try {
            val parsed = URL(trimmed)
            parsed.protocol.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank()
        } catch (_: Throwable) {
            false
        }
    }

    fun buildMirrorUrl(mirrorPrefix: String, targetUrl: String): String {
        val cleanPrefix = mirrorPrefix.trim()
        if (cleanPrefix.isEmpty()) return targetUrl
        val separator = if (
            cleanPrefix.endsWith("/") ||
            cleanPrefix.endsWith("=") ||
            cleanPrefix.endsWith("?")
        ) {
            ""
        } else {
            "/"
        }
        return "$cleanPrefix$separator$targetUrl"
    }

    fun checkLatestUpdate(
        context: Context,
        currentVersionName: String,
        channel: UpdateChannel,
        customMirror: String
    ): UpdateCheckResult {
        val cleanMirror = customMirror.trim()
        if (channel == UpdateChannel.CUSTOM_MIRROR) {
            if (cleanMirror.isEmpty()) {
                return UpdateCheckResult.Error(UpdateErrorReason.MIRROR_NOT_CONFIGURED)
            }
            if (!isValidHttpsUrl(cleanMirror)) {
                return UpdateCheckResult.Error(UpdateErrorReason.INVALID_MIRROR_URL, cleanMirror)
            }
        }

        val fetchOutcome = if (channel == UpdateChannel.CUSTOM_MIRROR) {
            fetchReleaseWithFallback(
                primaryApiUrl = buildMirrorUrl(cleanMirror, API_LATEST_URL),
                secondaryWebUrl = buildMirrorUrl(cleanMirror, WEB_LATEST_URL),
                fallbackDirectApiUrl = API_LATEST_URL
            )
        } else {
            fetchReleaseWithFallback(
                primaryApiUrl = API_LATEST_URL,
                secondaryWebUrl = WEB_LATEST_URL,
                fallbackDirectApiUrl = null
            )
        }

        return when (fetchOutcome) {
            is FetchOutcome.Success -> {
                val release = fetchOutcome.release
                if (!UpdateVersionComparator.isRemoteNewer(release.versionName, currentVersionName)) {
                    UpdateCheckResult.UpToDate(
                        latestTagName = release.tagName,
                        currentVersionName = currentVersionName,
                        releaseUrl = release.htmlUrl.ifBlank { RELEASES_PAGE_URL }
                    )
                } else {
                    val cachedApk = findVerifiedCachedApk(context, release)
                    UpdateCheckResult.UpdateAvailable(
                        release = release,
                        isCachedApkReady = cachedApk != null,
                        usedMirror = channel == UpdateChannel.CUSTOM_MIRROR
                    )
                }
            }
            is FetchOutcome.Failure -> {
                UpdateCheckResult.Error(fetchOutcome.reason, fetchOutcome.detail)
            }
        }
    }

    fun downloadAndVerifyApk(
        context: Context,
        release: ReleaseInfo,
        channel: UpdateChannel,
        customMirror: String,
        isCancelled: () -> Boolean,
        onProgress: (DownloadProgress) -> Unit
    ): DownloadProgress {
        val rawUrl = if (channel == UpdateChannel.CUSTOM_MIRROR) {
            val cleanMirror = customMirror.trim()
            if (!isValidHttpsUrl(cleanMirror)) {
                return DownloadProgress.Failed(DownloadErrorReason.INVALID_URL, cleanMirror)
            }
            buildMirrorUrl(cleanMirror, release.apkDownloadUrl)
        } else {
            release.apkDownloadUrl
        }

        if (!isValidHttpsUrl(rawUrl)) {
            return DownloadProgress.Failed(DownloadErrorReason.INVALID_URL, rawUrl)
        }

        // Reuse valid cached APK if it already exists and passes verification.
        val targetFile = targetApkFile(context, release)
        if (verifyApkFile(context, targetFile, release.expectedSha256) == null) {
            val ready = DownloadProgress.ReadyToInstall(targetFile.absolutePath, release)
            onProgress(ready)
            return ready
        }

        val updatesDir = ensureUpdatesDir(context)
        val partFile = File(updatesDir, "${targetFile.name}.part")
        if (partFile.exists()) {
            partFile.delete()
        }

        var conn: HttpURLConnection? = null
        try {
            conn = openHttpsConnection(
                url = rawUrl,
                method = "GET",
                readTimeoutMs = DOWNLOAD_READ_TIMEOUT_MS,
                accept = "application/vnd.android.package-archive, application/octet-stream, */*"
            )
            val status = conn.responseCode
            if (status !in 200..299) {
                return DownloadProgress.Failed(DownloadErrorReason.NETWORK, "HTTP $status")
            }

            val contentType = conn.contentType.orEmpty().lowercase()
            if (contentType.contains("text/html")) {
                return DownloadProgress.Failed(
                    DownloadErrorReason.UNEXPECTED_CONTENT_TYPE,
                    contentType
                )
            }

            val reportedTotal = conn.contentLengthLong
            if (reportedTotal > MAX_APK_BYTES) {
                return DownloadProgress.Failed(
                    DownloadErrorReason.FILE_TOO_LARGE,
                    "$reportedTotal bytes"
                )
            }
            val expectedTotal = if (reportedTotal > 0L) reportedTotal else release.apkSizeBytes

            val digest = MessageDigest.getInstance("SHA-256")
            var downloadedBytes = 0L
            onProgress(DownloadProgress.Downloading(0L, expectedTotal))

            BufferedInputStream(conn.inputStream, BUFFER_SIZE).use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var lastEmitMs = 0L
                    while (true) {
                        if (isCancelled()) {
                            partFile.delete()
                            return DownloadProgress.Failed(DownloadErrorReason.CANCELLED)
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        downloadedBytes += read
                        if (downloadedBytes > MAX_APK_BYTES) {
                            partFile.delete()
                            return DownloadProgress.Failed(
                                DownloadErrorReason.FILE_TOO_LARGE,
                                "$downloadedBytes bytes"
                            )
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 120L || (expectedTotal > 0L && downloadedBytes >= expectedTotal)) {
                            lastEmitMs = now
                            onProgress(DownloadProgress.Downloading(downloadedBytes, expectedTotal))
                        }
                    }
                    output.flush()
                }
            }

            if (isCancelled()) {
                partFile.delete()
                return DownloadProgress.Failed(DownloadErrorReason.CANCELLED)
            }

            onProgress(DownloadProgress.Verifying)

            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            val expectedSha = release.expectedSha256
            if (!expectedSha.isNullOrBlank() && !actualSha256.equals(expectedSha, ignoreCase = true)) {
                partFile.delete()
                return DownloadProgress.Failed(
                    DownloadErrorReason.SHA256_MISMATCH,
                    "expected=$expectedSha actual=$actualSha256"
                )
            }

            if (!verifyPackageName(context, partFile)) {
                partFile.delete()
                return DownloadProgress.Failed(DownloadErrorReason.PACKAGE_MISMATCH)
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            val ready = DownloadProgress.ReadyToInstall(targetFile.absolutePath, release)
            onProgress(ready)
            return ready
        } catch (e: IOException) {
            partFile.delete()
            return DownloadProgress.Failed(
                DownloadErrorReason.NETWORK,
                e.message.orEmpty()
            )
        } catch (t: Throwable) {
            partFile.delete()
            return DownloadProgress.Failed(
                DownloadErrorReason.IO_ERROR,
                t.message.orEmpty()
            )
        } finally {
            conn?.disconnect()
        }
    }

    fun findVerifiedCachedApk(context: Context, release: ReleaseInfo): File? {
        val file = targetApkFile(context, release)
        return if (verifyApkFile(context, file, release.expectedSha256) == null) file else null
    }

    fun buildInstallIntent(context: Context, apkFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildBrowserReleaseIntent(releaseUrl: String?): Intent {
        val target = releaseUrl?.trim().takeIf { !it.isNullOrEmpty() && isValidHttpsUrl(it) }
            ?: RELEASES_PAGE_URL
        return Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun cleanupStaleUpdates(context: Context, currentVersionName: String) {
        val dir = File(context.cacheDir, UPDATES_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (name.endsWith(".part", ignoreCase = true) || !name.endsWith(".apk", ignoreCase = true)) {
                file.delete()
                continue
            }
            val versionMatch = Regex("""(\d+\.\d+\.\d+(?:[-+][0-9A-Za-z.-]+)?)""").find(name)
            val fileVersion = versionMatch?.groupValues?.getOrNull(1)
            if (fileVersion == null || !UpdateVersionComparator.isRemoteNewer(fileVersion, currentVersionName)) {
                file.delete()
            }
        }
    }

    private fun fetchReleaseWithFallback(
        primaryApiUrl: String,
        secondaryWebUrl: String,
        fallbackDirectApiUrl: String?
    ): FetchOutcome {
        val primaryOutcome = fetchReleaseJson(primaryApiUrl)
        if (primaryOutcome is FetchOutcome.Success ||
            (primaryOutcome is FetchOutcome.Failure && primaryOutcome.reason == UpdateErrorReason.NO_APK_ASSET)
        ) {
            return primaryOutcome
        }

        val redirectOutcome = fetchReleaseViaWebRedirect(secondaryWebUrl)
        if (redirectOutcome is FetchOutcome.Success) {
            return redirectOutcome
        }

        if (!fallbackDirectApiUrl.isNullOrBlank()) {
            val directOutcome = fetchReleaseJson(fallbackDirectApiUrl)
            if (directOutcome is FetchOutcome.Success) {
                return directOutcome
            }
        }

        return primaryOutcome
    }

    private fun fetchReleaseJson(apiUrl: String): FetchOutcome {
        var conn: HttpURLConnection? = null
        return try {
            conn = openHttpsConnection(
                url = apiUrl,
                method = "GET",
                readTimeoutMs = CHECK_READ_TIMEOUT_MS,
                accept = "application/vnd.github+json"
            )
            val code = conn.responseCode
            if (code !in 200..299) {
                return FetchOutcome.Failure(UpdateErrorReason.NETWORK, "HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val release = ReleaseUpdateParser.parseLatestReleaseJson(body)
            FetchOutcome.Success(release)
        } catch (e: ReleaseUpdateParser.NoApkAssetException) {
            FetchOutcome.Failure(UpdateErrorReason.NO_APK_ASSET, e.tagName.ifBlank { "latest" })
        } catch (e: IllegalArgumentException) {
            FetchOutcome.Failure(UpdateErrorReason.PARSE_ERROR, e.message.orEmpty())
        } catch (e: IllegalStateException) {
            FetchOutcome.Failure(UpdateErrorReason.PARSE_ERROR, e.message.orEmpty())
        } catch (e: IOException) {
            FetchOutcome.Failure(UpdateErrorReason.NETWORK, e.message.orEmpty())
        } catch (t: Throwable) {
            FetchOutcome.Failure(UpdateErrorReason.NETWORK, t.message.orEmpty())
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchReleaseViaWebRedirect(webLatestUrl: String): FetchOutcome {
        var currentUrl = webLatestUrl
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            if (!isValidHttpsUrl(currentUrl)) {
                return FetchOutcome.Failure(UpdateErrorReason.NETWORK, "Non-HTTPS redirect")
            }
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as? HttpsURLConnection)
                    ?: return FetchOutcome.Failure(UpdateErrorReason.NETWORK, "Not HTTPS")
                conn.instanceFollowRedirects = false
                conn.requestMethod = "HEAD"
                conn.connectTimeout = CHECK_CONNECT_TIMEOUT_MS
                conn.readTimeout = CHECK_READ_TIMEOUT_MS
                conn.setRequestProperty("User-Agent", userAgent())
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                if (code in 300..399 && !location.isNullOrBlank()) {
                    val nextUrl = URL(URL(currentUrl), location).toString()
                    val tagMatch = Regex("""/releases/tag/([^/?#]+)""").find(nextUrl)
                    if (tagMatch != null) {
                        val tagName = tagMatch.groupValues[1]
                        val assetName = "flyme-freeform-close-$tagName.apk"
                        return FetchOutcome.Success(
                            ReleaseInfo(
                                tagName = tagName,
                                versionName = UpdateVersionComparator.normalizeVersionName(tagName),
                                htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$tagName",
                                body = "",
                                publishedAt = "",
                                assetName = assetName,
                                apkDownloadUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/$tagName/$assetName",
                                apkSizeBytes = -1L,
                                expectedSha256 = null
                            )
                        )
                    }
                    currentUrl = nextUrl
                    redirects++
                } else {
                    return FetchOutcome.Failure(UpdateErrorReason.NETWORK, "HTTP $code")
                }
            } catch (t: Throwable) {
                return FetchOutcome.Failure(UpdateErrorReason.NETWORK, t.message.orEmpty())
            } finally {
                conn?.disconnect()
            }
        }
        return FetchOutcome.Failure(UpdateErrorReason.NETWORK, "Too many redirects")
    }

    private fun openHttpsConnection(
        url: String,
        method: String,
        readTimeoutMs: Int,
        accept: String?
    ): HttpURLConnection {
        var currentUrl = url
        var redirects = 0
        while (true) {
            if (!isValidHttpsUrl(currentUrl)) {
                throw IOException("Blocked non-HTTPS URL")
            }
            val conn = (URL(currentUrl).openConnection() as? HttpsURLConnection)
                ?: throw IOException("Connection is not HTTPS")
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            conn.connectTimeout = CHECK_CONNECT_TIMEOUT_MS
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("User-Agent", userAgent())
            if (!accept.isNullOrBlank()) {
                conn.setRequestProperty("Accept", accept)
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                    throw IOException("Invalid or excessive redirects ($code)")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
                continue
            }
            return conn
        }
    }

    private fun verifyApkFile(
        context: Context,
        file: File,
        expectedSha256: String?
    ): DownloadErrorReason? {
        if (!file.exists() || !file.isFile || file.length() <= 0L || file.length() > MAX_APK_BYTES) {
            return DownloadErrorReason.IO_ERROR
        }
        if (!expectedSha256.isNullOrBlank()) {
            val actual = computeFileSha256(file) ?: return DownloadErrorReason.IO_ERROR
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                return DownloadErrorReason.SHA256_MISMATCH
            }
        }
        if (!verifyPackageName(context, file)) {
            return DownloadErrorReason.PACKAGE_MISMATCH
        }
        return null
    }

    private fun verifyPackageName(context: Context, apkFile: File): Boolean {
        return try {
            val info = context.packageManager.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(0)
            )
            info?.packageName == context.packageName
        } catch (_: Throwable) {
            false
        }
    }

    private fun computeFileSha256(file: File): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Throwable) {
            null
        }
    }

    private fun targetApkFile(context: Context, release: ReleaseInfo): File {
        val rawName = release.assetName.ifBlank { "flyme-freeform-close-${release.tagName}.apk" }
        val sanitized = rawName.replace(Regex("""[^0-9A-Za-z._-]"""), "_")
        val apkName = if (sanitized.endsWith(".apk", ignoreCase = true)) sanitized else "$sanitized.apk"
        return File(ensureUpdatesDir(context), apkName)
    }

    private fun ensureUpdatesDir(context: Context): File {
        val dir = File(context.cacheDir, UPDATES_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun userAgent(): String {
        return "flyme-freeform-close/${BuildConfig.VERSION_NAME} (Android)"
    }

    private sealed interface FetchOutcome {
        data class Success(val release: ReleaseInfo) : FetchOutcome
        data class Failure(val reason: UpdateErrorReason, val detail: String) : FetchOutcome
    }
}
