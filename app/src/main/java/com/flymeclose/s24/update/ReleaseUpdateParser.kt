package com.flymeclose.s24.update

/**
 * Parses GitHub Releases API JSON and release body SHA-256 digests produced by .github/workflows/release.yml.
 */
object ReleaseUpdateParser {

    private val SHA256_LINE_REGEX = Regex(
        """SHA-?256\s*[:：]\s*`?([0-9a-fA-F]{64})`?""",
        RegexOption.IGNORE_CASE
    )
    private val HEX64_REGEX = Regex("""\b([0-9a-fA-F]{64})\b""")

    fun parseLatestReleaseJson(json: String): ReleaseInfo {
        val root = MinimalJsonParser.parseObject(json)
        val isDraft = root["draft"] as? Boolean ?: false
        val isPrerelease = root["prerelease"] as? Boolean ?: false
        if (isDraft || isPrerelease) {
            throw IllegalStateException("Latest release entry is draft or prerelease")
        }

        val tagName = (root["tag_name"] as? String)?.trim().orEmpty()
        if (tagName.isEmpty()) {
            throw IllegalArgumentException("Missing tag_name in release JSON")
        }
        val htmlUrl = (root["html_url"] as? String)?.trim().orEmpty()
        val body = (root["body"] as? String).orEmpty()
        val publishedAt = (root["published_at"] as? String)?.trim().orEmpty()

        val assets = root["assets"] as? List<*>
            ?: throw NoApkAssetException(tagName, "Release JSON has no assets array")
        val selectedAsset = selectApkAsset(assets)
            ?: throw NoApkAssetException(tagName, "No .apk asset found for $tagName")

        val assetName = (selectedAsset["name"] as? String)?.trim().orEmpty()
        val downloadUrl = (selectedAsset["browser_download_url"] as? String)?.trim().orEmpty()
        if (downloadUrl.isEmpty()) {
            throw NoApkAssetException(tagName, "Selected asset $assetName has empty download URL")
        }
        val sizeBytes = (selectedAsset["size"] as? Number)?.toLong() ?: -1L
        val expectedSha256 = extractExpectedSha256(body, assetName)

        return ReleaseInfo(
            tagName = tagName,
            versionName = UpdateVersionComparator.normalizeVersionName(tagName),
            htmlUrl = htmlUrl,
            body = body,
            publishedAt = publishedAt,
            assetName = assetName,
            apkDownloadUrl = downloadUrl,
            apkSizeBytes = sizeBytes,
            expectedSha256 = expectedSha256
        )
    }

    fun extractExpectedSha256(body: String, assetName: String? = null): String? {
        if (body.isBlank()) return null
        val lines = body.lines()
        if (!assetName.isNullOrBlank()) {
            for (line in lines) {
                if (line.contains(assetName, ignoreCase = true)) {
                    val match = SHA256_LINE_REGEX.find(line) ?: HEX64_REGEX.find(line)
                    if (match != null) {
                        return match.groupValues[1].lowercase()
                    }
                }
            }
        }
        val fallback = SHA256_LINE_REGEX.find(body)
        return fallback?.groupValues?.getOrNull(1)?.lowercase()
    }

    @Suppress("UNCHECKED_CAST")
    private fun selectApkAsset(assets: List<*>): Map<String, Any?>? {
        val maps = assets.mapNotNull { it as? Map<String, Any?> }
        return maps.firstOrNull { asset ->
            val name = (asset["name"] as? String).orEmpty()
            name.endsWith(".apk", ignoreCase = true) && !name.endsWith(".sha256", ignoreCase = true)
        }
    }

    class NoApkAssetException(val tagName: String, message: String) : IllegalStateException(message)
}
