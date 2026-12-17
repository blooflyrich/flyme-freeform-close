package com.flymeclose.s24.update

/**
 * Compares version strings like "v1.6.0", "1.5.2", "1.6.0-rc1".
 * Numeric core versions outrank pre-release versions with the same numeric core (1.6.0 > 1.6.0-rc1).
 */
object UpdateVersionComparator {

    private val CORE_REGEX = Regex("""^v?(\d+(?:\.\d+)*)(?:[-+].*)?$""", RegexOption.IGNORE_CASE)
    private val PRERELEASE_REGEX = Regex("""^v?\d+(?:\.\d+)*-([0-9A-Za-z.-]+)(?:\+.*)?$""", RegexOption.IGNORE_CASE)

    fun normalizeVersionName(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V")
    }

    fun isRemoteNewer(remoteVersion: String, currentVersion: String): Boolean {
        return compareVersions(remoteVersion, currentVersion) > 0
    }

    fun compareVersions(a: String, b: String): Int {
        val partsA = parseCoreParts(a)
        val partsB = parseCoreParts(b)
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        val preA = parsePreRelease(a)
        val preB = parsePreRelease(b)
        return when {
            preA == null && preB == null -> 0
            preA == null -> 1
            preB == null -> -1
            else -> preA.compareTo(preB, ignoreCase = true)
        }
    }

    private fun parseCoreParts(raw: String): List<Int> {
        val trimmed = raw.trim()
        val match = CORE_REGEX.matchEntire(trimmed)
        if (match != null) {
            return match.groupValues[1].split('.').map { it.toIntOrNull() ?: 0 }
        }
        val fallbackDigits = Regex("""\d+""").findAll(trimmed).mapNotNull { it.value.toIntOrNull() }.toList()
        return fallbackDigits.ifEmpty { listOf(0) }
    }

    private fun parsePreRelease(raw: String): String? {
        return PRERELEASE_REGEX.matchEntire(raw.trim())?.groupValues?.getOrNull(1)
    }
}
