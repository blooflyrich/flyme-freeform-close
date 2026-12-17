package com.flymeclose.s24.update

enum class UpdateChannel(val prefValue: String) {
    GITHUB_DIRECT("github_direct"),
    CUSTOM_MIRROR("custom_mirror");

    companion object {
        fun fromPrefValue(raw: String?): UpdateChannel {
            return entries.firstOrNull { it.prefValue == raw } ?: GITHUB_DIRECT
        }
    }
}

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val htmlUrl: String,
    val body: String,
    val publishedAt: String,
    val assetName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(
        val release: ReleaseInfo,
        val isCachedApkReady: Boolean,
        val usedMirror: Boolean
    ) : UpdateCheckResult

    data class UpToDate(
        val latestTagName: String,
        val currentVersionName: String,
        val releaseUrl: String
    ) : UpdateCheckResult

    data class Error(
        val reason: UpdateErrorReason,
        val detail: String = ""
    ) : UpdateCheckResult
}

enum class UpdateErrorReason {
    NETWORK,
    MIRROR_NOT_CONFIGURED,
    INVALID_MIRROR_URL,
    PARSE_ERROR,
    NO_APK_ASSET
}

sealed interface DownloadProgress {
    data object Idle : DownloadProgress

    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : DownloadProgress

    data object Verifying : DownloadProgress

    data class ReadyToInstall(
        val apkFilePath: String,
        val release: ReleaseInfo
    ) : DownloadProgress

    data class Failed(
        val reason: DownloadErrorReason,
        val detail: String = ""
    ) : DownloadProgress
}

enum class DownloadErrorReason {
    NETWORK,
    INVALID_URL,
    UNEXPECTED_CONTENT_TYPE,
    FILE_TOO_LARGE,
    SHA256_MISMATCH,
    PACKAGE_MISMATCH,
    CANCELLED,
    IO_ERROR
}
