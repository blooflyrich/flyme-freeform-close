package com.flymeclose.s24.shizuku

data class OverlayRestrictionState(
    val restricted: Boolean = false,
    val hidingPackage: String = ""
)

object OverlayRestrictionParser {
    const val SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS = 0x00080000L

    private const val OWN_MASK_PREFIX = "FlymeCloseMask_"
    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

    private val displayIdRegex = Regex("""\bmDisplayId=(\d+)\b""")
    private val packageAttrRegex = Regex("""\bpackage=([^\s]+)""")
    private val headerPkgRegex = Regex("""\bu\d+\s+([^/\s:}]+)""")
    private val pflRegex = Regex("""\bpfl=([0-9a-fA-F]+)\b""")

    private class WindowBlock {
        var active = false
        var isOwnMask = false
        var displayId = 0
        var packageName = ""
        var headerPackage = ""
        var sawIsVisibleTrue = false
        var sawIsVisibleFalse = false
        var sawIsOnScreenTrue = false
        var forceHidden = false
        var hasHideOverlayPfl = false

        fun reset() {
            active = false
            isOwnMask = false
            displayId = 0
            packageName = ""
            headerPackage = ""
            sawIsVisibleTrue = false
            sawIsVisibleFalse = false
            sawIsOnScreenTrue = false
            forceHidden = false
            hasHideOverlayPfl = false
        }

        fun resolvedPackage(): String = packageName.ifBlank { headerPackage }

        fun isEffectivelyVisible(): Boolean {
            if (sawIsVisibleFalse) return false
            return sawIsVisibleTrue || sawIsOnScreenTrue
        }
    }

    /**
     * Parses `dumpsys window windows` in a single streaming pass and always drains
     * the full sequence to EOF so binder.dump() never hits Broken Pipe.
     */
    fun parseWindowDump(lines: Sequence<String>): OverlayRestrictionState {
        var ownMaskForceHidden = false
        var nonSystemUiHidingPackage = ""
        var fallbackHidingPackage = ""

        val current = WindowBlock()

        fun flushCurrent() {
            if (!current.active) return
            if (current.displayId != 0) {
                current.reset()
                return
            }
            if (current.isOwnMask && current.forceHidden) {
                ownMaskForceHidden = true
            }
            if (current.isEffectivelyVisible() && current.hasHideOverlayPfl) {
                val pkg = current.resolvedPackage()
                if (pkg.isNotBlank()) {
                    if (pkg == SYSTEM_UI_PACKAGE) {
                        if (fallbackHidingPackage.isBlank()) {
                            fallbackHidingPackage = pkg
                        }
                    } else if (nonSystemUiHidingPackage.isBlank()) {
                        nonSystemUiHidingPackage = pkg
                    }
                }
            }
            current.reset()
        }

        for (line in lines) {
            val trimmed = line.trimStart()
            if (trimmed.startsWith("Window #")) {
                flushCurrent()
                current.active = true
                current.isOwnMask = trimmed.contains(OWN_MASK_PREFIX)
                current.headerPackage = headerPkgRegex.find(trimmed)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.trim()
                    .orEmpty()
                continue
            }
            if (!current.active) continue

            if (line.contains("mDisplayId=")) {
                displayIdRegex.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                    current.displayId = it
                }
            }
            if (current.packageName.isBlank() && line.contains("package=")) {
                packageAttrRegex.find(line)?.groupValues?.getOrNull(1)?.trim()?.let {
                    current.packageName = it
                }
            }
            if (line.contains("mIsForceHiddenNonSystemOverlayWindow=true")) {
                current.forceHidden = true
            }
            if (line.contains("isVisible=true")) {
                current.sawIsVisibleTrue = true
            }
            if (line.contains("isVisible=false")) {
                current.sawIsVisibleFalse = true
            }
            if (line.contains("isOnScreen=true")) {
                current.sawIsOnScreenTrue = true
            }
            if (!current.hasHideOverlayPfl && line.contains("pfl=")) {
                val hex = pflRegex.find(line)?.groupValues?.getOrNull(1)
                val flags = hex?.toLongOrNull(16) ?: 0L
                if ((flags and SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS) != 0L) {
                    current.hasHideOverlayPfl = true
                }
            }
        }
        flushCurrent()

        val hidingPkg = nonSystemUiHidingPackage.ifBlank { fallbackHidingPackage }
        return OverlayRestrictionState(
            restricted = ownMaskForceHidden || hidingPkg.isNotEmpty(),
            hidingPackage = hidingPkg
        )
    }
}
