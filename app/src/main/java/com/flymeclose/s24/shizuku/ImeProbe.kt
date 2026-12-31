package com.flymeclose.s24.shizuku

import android.annotation.SuppressLint
import android.graphics.Rect
import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.io.BufferedReader
import java.io.InputStreamReader
import java.lang.reflect.Method
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class ImeProbeResult(
    val visible: Boolean = false,
    val height: Int = 0,
    val bounds: Rect = Rect(),
    val touchableBounds: Rect = Rect(),
    val source: String = "none"
)

class ImeProbe {
    private enum class DumpFilterMode {
        INPUT_METHOD_LINES,
        IME_WINDOW_BLOCK,
        DISPLAY_IME_LINES
    }

    private var immBinder: IBinder? = null
    private var windowBinder: IBinder? = null
    private var immProxy: Any? = null

    private var visibleHeightMethod: Method? = null
    private var visibleHeightArgCount: Int = -1
    private var visibleHeightBlocked: Boolean = false
    private var isInputMethodShownMethod: Method? = null
    private var isInputMethodShownBlocked: Boolean = false
    private var hideSoftInputFromServerForTestMethod: Method? = null
    private var hideSoftInputFromServerForTestBlocked: Boolean = false
    private var forceHideSoftInputMethod: Method? = null
    private var forceHideSoftInputBlocked: Boolean = false
    private var initAttempted: Boolean = false

    private var lastImmHeight: Int = 0
    private val cachedImmBounds = Rect()
    private val cachedImmTouchableBounds = Rect()
    private var lastImmBoundsUpdatedNs: Long = 0L
    private var lastDumpImeShown: Boolean = false
    private val cachedDumpImeBounds = Rect()
    private val cachedDumpImeTouchableBounds = Rect()
    private var lastDumpBoundsUpdatedNs: Long = 0L
    private var cachedTouchableForInsets = PixelRect()
    private val cachedTouchableBounds = Rect()
    private var lastTouchableUpdatedNs: Long = 0L
    private var lastTouchableCacheTtlMs: Long = TOUCHABLE_CACHE_TTL_MS
    private var imeWindowFilterSupported: Boolean = true

    private val dumpReaderExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ImeDumpReader").apply { isDaemon = true }
    }

    @SuppressLint("PrivateApi")
    private fun ensureInitialized(log: (String) -> Unit) {
        if (initAttempted) return
        initAttempted = true
        runCatching {
            val smClass = Class.forName("android.os.ServiceManager")
            val getService = smClass.getMethod("getService", String::class.java)
            immBinder = getService.invoke(null, "input_method") as? IBinder
            windowBinder = getService.invoke(null, "window") as? IBinder

            val binder = immBinder
            if (binder != null) {
                val stubClass = Class.forName("com.android.internal.view.IInputMethodManager\$Stub")
                val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
                immProxy = asInterface.invoke(null, binder)
                val proxyClass = immProxy?.javaClass
                if (proxyClass != null) {
                    val m1 = runCatching {
                        proxyClass.getMethod("getInputMethodWindowVisibleHeight", Int::class.javaPrimitiveType)
                    }.getOrNull()
                    val m0 = runCatching {
                        proxyClass.getMethod("getInputMethodWindowVisibleHeight")
                    }.getOrNull()
                    if (m1 != null) {
                        visibleHeightMethod = m1
                        visibleHeightArgCount = 1
                    } else if (m0 != null) {
                        visibleHeightMethod = m0
                        visibleHeightArgCount = 0
                    }
                    isInputMethodShownMethod = runCatching {
                        proxyClass.getMethod("isInputMethodShown")
                    }.getOrNull()
                    hideSoftInputFromServerForTestMethod = runCatching {
                        proxyClass.getMethod("hideSoftInputFromServerForTest")
                    }.getOrNull()
                    forceHideSoftInputMethod = runCatching {
                        proxyClass.getMethod("forceHideSoftInput")
                    }.getOrNull()
                    log(
                        "IME probe init: visibleHeightMethod=${visibleHeightMethod?.name}(args=$visibleHeightArgCount), " +
                            "isInputMethodShown=${isInputMethodShownMethod != null}, " +
                            "hideSoftInputFromServerForTest=${hideSoftInputFromServerForTestMethod != null}, " +
                            "forceHideSoftInput=${forceHideSoftInputMethod != null}"
                    )
                }
            } else {
                log("IME probe init: ServiceManager.getService(input_method) returned null")
            }
        }.onFailure {
            log("IME probe init failed: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /**
     * Non-blocking IME check for mount critical path: uses direct IInputMethodManager reflection
     * (<1ms) and returns null whenever a pipe-backed IBinder.dump() would be required.
     */
    fun probeImeFastPathOnly(log: (String) -> Unit): ImeProbeResult? {
        ensureInitialized(log)
        val proxy = immProxy ?: return null
        val method = visibleHeightMethod ?: return null
        if (visibleHeightBlocked) return null
        val heightResult = runCatching {
            val res = if (visibleHeightArgCount == 1) {
                method.invoke(proxy, 0)
            } else {
                method.invoke(proxy)
            }
            (res as? Int) ?: 0
        }
        if (heightResult.isSuccess) {
            val h = heightResult.getOrDefault(0)
            if (h <= 0) {
                resetCache()
                return ImeProbeResult(
                    visible = false,
                    height = 0,
                    bounds = Rect(),
                    source = "IMM.getVisibleHeight(0)"
                )
            }
            // IME appears visible; let async full probe resolve exact display/window bounds.
            return null
        }
        val cause = heightResult.exceptionOrNull()?.cause ?: heightResult.exceptionOrNull()
        visibleHeightBlocked = true
        log("IMM.getInputMethodWindowVisibleHeight blocked, switching to IBinder.dump fallback: ${cause?.javaClass?.simpleName}: ${cause?.message}")
        return null
    }

    fun probeIme(log: (String) -> Unit): ImeProbeResult {
        ensureInitialized(log)

        // Path 1: Direct IInputMethodManager reflection (fast, zero dump overhead when hidden)
        val proxy = immProxy
        val method = visibleHeightMethod
        if (proxy != null && method != null && !visibleHeightBlocked) {
            val heightResult = runCatching {
                val res = if (visibleHeightArgCount == 1) {
                    method.invoke(proxy, 0)
                } else {
                    method.invoke(proxy)
                }
                (res as? Int) ?: 0
            }
            if (heightResult.isSuccess) {
                val h = heightResult.getOrDefault(0)
                if (h <= 0) {
                    resetCache()
                    return ImeProbeResult(
                        visible = false,
                        height = 0,
                        bounds = Rect(),
                        source = "IMM.getVisibleHeight(0)"
                    )
                }

                // Always check display insets first while IME is active: IMM height lags ~400ms
                // behind requestedVisibleTypes/InsetsSource during hide animations.
                val displayIme = probeDisplayIme(log)
                if (displayIme?.hasImeSource == true) {
                    if (!displayIme.imeSourceVisible && displayIme.imeRequestedVisible != true) {
                        resetCache()
                        return ImeProbeResult(
                            visible = false,
                            height = 0,
                            bounds = Rect(),
                            source = "WindowDisplay.imeHidden"
                        )
                    }
                    if (displayIme.imeSourceVisible && displayIme.height > 0 && displayIme.right > displayIme.left) {
                        val rect = Rect(displayIme.left, displayIme.top, displayIme.right, displayIme.bottom)
                        val insetsPixelRect = PixelRect(
                            displayIme.left,
                            displayIme.top,
                            displayIme.right,
                            displayIme.bottom
                        )
                        val touchableRect = resolveTouchableBoundsCached(insetsPixelRect, log)
                        lastImmHeight = h
                        cachedImmBounds.set(rect)
                        cachedImmTouchableBounds.set(touchableRect)
                        lastImmBoundsUpdatedNs = System.nanoTime()
                        return ImeProbeResult(
                            visible = true,
                            height = displayIme.height,
                            bounds = rect,
                            touchableBounds = touchableRect,
                            source = "WindowDisplay.imeInsets"
                        )
                    }
                }

                if (h == lastImmHeight &&
                    isBoundsCacheValid(!cachedImmBounds.isEmpty, System.nanoTime(), lastImmBoundsUpdatedNs)
                ) {
                    return ImeProbeResult(
                        visible = true,
                        height = cachedImmBounds.height().takeIf { it > 0 } ?: h,
                        bounds = Rect(cachedImmBounds),
                        touchableBounds = Rect(cachedImmTouchableBounds),
                        source = "IMM.cached($h)"
                    )
                }

                val winDump = windowBinder?.let { dumpImeWindowBlock(it, log) }
                val parsedWin = if (!winDump.isNullOrEmpty()) {
                    ImeDumpParser.parseWindowDumpForImeBounds(winDump)
                } else {
                    null
                }
                if (!winDump.isNullOrEmpty() && parsedWin != null && !parsedWin.visible) {
                    resetCache()
                    return ImeProbeResult(
                        visible = false,
                        height = 0,
                        bounds = Rect(),
                        source = "Window.imeHidden"
                    )
                }

                val suspiciousFullscreenContainer = parsedWin != null &&
                    parsedWin.height > (h * 1.4f).toInt() &&
                    parsedWin.top < 300
                val rect = if (parsedWin != null &&
                    parsedWin.visible &&
                    parsedWin.height > 0 &&
                    !suspiciousFullscreenContainer
                ) {
                    Rect(parsedWin.left, parsedWin.top, parsedWin.right, parsedWin.bottom)
                } else {
                    Rect()
                }
                val touchableRect = if (!winDump.isNullOrEmpty() && parsedWin != null && parsedWin.visible) {
                    ImeDumpParser.parseWindowDumpForImeTouchableBounds(winDump)?.let {
                        Rect(it.left, it.top, it.right, it.bottom)
                    } ?: Rect()
                } else {
                    Rect()
                }
                lastImmHeight = h
                if (!rect.isEmpty) {
                    cachedImmBounds.set(rect)
                    cachedImmTouchableBounds.set(touchableRect)
                    lastImmBoundsUpdatedNs = System.nanoTime()
                } else {
                    cachedImmBounds.setEmpty()
                    cachedImmTouchableBounds.setEmpty()
                    lastImmBoundsUpdatedNs = 0L
                }
                return ImeProbeResult(
                    visible = true,
                    height = if (!rect.isEmpty) parsedWin!!.height else h,
                    bounds = rect,
                    touchableBounds = touchableRect,
                    source = "IMM.getVisibleHeight($h)"
                )
            } else {
                val cause = heightResult.exceptionOrNull()?.cause ?: heightResult.exceptionOrNull()
                visibleHeightBlocked = true
                log("IMM.getInputMethodWindowVisibleHeight blocked, switching to IBinder.dump fallback: ${cause?.javaClass?.simpleName}: ${cause?.message}")
            }
        }

        // Path 2: Prefer lightweight `window displays` (~31KB) to detect IME bounds and instant hide
        val displayIme = probeDisplayIme(log)
        if (displayIme?.hasImeSource == true) {
            if (displayIme.imeSourceVisible) {
                if (displayIme.height > 0 && displayIme.right > displayIme.left) {
                    val rect = Rect(displayIme.left, displayIme.top, displayIme.right, displayIme.bottom)
                    val insetsPixelRect = PixelRect(
                        displayIme.left,
                        displayIme.top,
                        displayIme.right,
                        displayIme.bottom
                    )
                    val touchableRect = resolveTouchableBoundsCached(insetsPixelRect, log)
                    lastDumpImeShown = true
                    cachedDumpImeBounds.set(rect)
                    cachedDumpImeTouchableBounds.set(touchableRect)
                    lastDumpBoundsUpdatedNs = System.nanoTime()
                    return ImeProbeResult(
                        visible = true,
                        height = displayIme.height,
                        bounds = rect,
                        touchableBounds = touchableRect,
                        source = "WindowDisplay.imeInsets"
                    )
                }
                return probeWindowImeBlockFallback(log, fallbackHeight = 0)
            } else if (displayIme.imeRequestedVisible == true) {
                val rect = if (displayIme.height > 0 && displayIme.right > displayIme.left) {
                    Rect(displayIme.left, displayIme.top, displayIme.right, displayIme.bottom)
                } else {
                    Rect()
                }
                return ImeProbeResult(
                    visible = true,
                    height = displayIme.height,
                    bounds = rect,
                    source = "WindowDisplay.imeRequested"
                )
            } else {
                resetCache()
                return ImeProbeResult(
                    visible = false,
                    height = 0,
                    bounds = Rect(),
                    source = "WindowDisplay.imeHidden"
                )
            }
        }

        // Path 3: Deadlock-safe streaming `input_method` + `window` IBinder.dump() fallback
        val imm = immBinder ?: return ImeProbeResult(source = "imm_binder_null")
        val immDump = dumpBinderFiltered(imm, emptyArray(), DumpFilterMode.INPUT_METHOD_LINES, log)
            ?: return ImeProbeResult(source = "imm_dump_failed")
        val isShown = ImeDumpParser.parseInputMethodDump(immDump)
        if (!isShown) {
            resetCache()
            return ImeProbeResult(visible = false, height = 0, bounds = Rect(), source = "IBinder.dump(input_method=false)")
        }

        if (lastDumpImeShown &&
            isBoundsCacheValid(!cachedDumpImeBounds.isEmpty, System.nanoTime(), lastDumpBoundsUpdatedNs)
        ) {
            return ImeProbeResult(
                visible = true,
                height = cachedDumpImeBounds.height(),
                bounds = Rect(cachedDumpImeBounds),
                touchableBounds = Rect(cachedDumpImeTouchableBounds),
                source = "IBinder.dump(cached)"
            )
        }

        return probeWindowImeBlockFallback(log, fallbackHeight = 0)
    }

    private fun resolveTouchableBoundsCached(
        insetsRect: PixelRect,
        log: (String) -> Unit
    ): Rect {
        val nowNs = System.nanoTime()
        if (isTouchableBoundsCacheValid(
                cachedForInsets = cachedTouchableForInsets,
                currentInsets = insetsRect,
                nowNs = nowNs,
                updatedAtNs = lastTouchableUpdatedNs,
                ttlMs = lastTouchableCacheTtlMs
            )
        ) {
            return Rect(cachedTouchableBounds)
        }

        val winDump = windowBinder?.let { dumpImeWindowBlock(it, log) }
        val fetchedNs = System.nanoTime()
        if (winDump.isNullOrEmpty()) {
            cachedTouchableForInsets = insetsRect
            cachedTouchableBounds.setEmpty()
            lastTouchableUpdatedNs = fetchedNs
            lastTouchableCacheTtlMs = TOUCHABLE_RETRY_TTL_MS
            return Rect()
        }

        val state = ImeDumpParser.parseWindowDumpForImeTouchableState(winDump)
        cachedTouchableForInsets = insetsRect
        lastTouchableUpdatedNs = fetchedNs
        val bounds = state.bounds
        if (bounds != null && bounds.isValidPositive) {
            cachedTouchableBounds.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
            lastTouchableCacheTtlMs = TOUCHABLE_CACHE_TTL_MS
            return Rect(cachedTouchableBounds)
        }
        cachedTouchableBounds.setEmpty()
        lastTouchableCacheTtlMs = if (state.isTransient) TOUCHABLE_RETRY_TTL_MS else TOUCHABLE_CACHE_TTL_MS
        return Rect()
    }

    private fun dumpImeWindowBlock(win: IBinder, log: (String) -> Unit): String? {
        if (imeWindowFilterSupported) {
            val filtered = dumpBinderFiltered(win, arrayOf("InputMethod"), DumpFilterMode.IME_WINDOW_BLOCK, log)
            if (!filtered.isNullOrEmpty()) {
                return filtered
            }
            val full = dumpBinderFiltered(win, arrayOf("windows"), DumpFilterMode.IME_WINDOW_BLOCK, log)
            if (!full.isNullOrEmpty()) {
                imeWindowFilterSupported = false
                log("WindowManager name-filtered dump returned empty; falling back to 'windows' dump")
                return full
            }
            return filtered ?: full
        }
        return dumpBinderFiltered(win, arrayOf("windows"), DumpFilterMode.IME_WINDOW_BLOCK, log)
    }

    private fun probeDisplayIme(log: (String) -> Unit): ParsedDisplayImeState? {
        val win = windowBinder ?: return null
        val displayDump = dumpBinderFiltered(win, arrayOf("displays"), DumpFilterMode.DISPLAY_IME_LINES, log)
            ?: return null
        return ImeDumpParser.parseDisplayImeDump(displayDump)
    }

    private fun probeWindowImeBlockFallback(log: (String) -> Unit, fallbackHeight: Int): ImeProbeResult {
        val win = windowBinder
        if (win != null) {
            val winDump = dumpImeWindowBlock(win, log)
            if (!winDump.isNullOrEmpty()) {
                val parsed = ImeDumpParser.parseWindowDumpForImeBounds(winDump)
                if (!parsed.visible) {
                    resetCache()
                    return ImeProbeResult(visible = false, height = 0, bounds = Rect(), source = "IBinder.dump(window=false)")
                }
                val rect = Rect(parsed.left, parsed.top, parsed.right, parsed.bottom)
                val touchableRect = ImeDumpParser.parseWindowDumpForImeTouchableBounds(winDump)?.let {
                    Rect(it.left, it.top, it.right, it.bottom)
                } ?: Rect()
                lastDumpImeShown = true
                if (parsed.height > 0) {
                    cachedDumpImeBounds.set(rect)
                    cachedDumpImeTouchableBounds.set(touchableRect)
                    lastDumpBoundsUpdatedNs = System.nanoTime()
                } else {
                    cachedDumpImeBounds.setEmpty()
                    cachedDumpImeTouchableBounds.setEmpty()
                    lastDumpBoundsUpdatedNs = 0L
                }
                return ImeProbeResult(
                    visible = true,
                    height = if (parsed.height > 0) parsed.height else fallbackHeight,
                    bounds = rect,
                    touchableBounds = touchableRect,
                    source = "IBinder.dump(window)"
                )
            }
        }
        lastDumpImeShown = true
        cachedDumpImeBounds.setEmpty()
        cachedDumpImeTouchableBounds.setEmpty()
        lastDumpBoundsUpdatedNs = 0L
        return ImeProbeResult(visible = true, height = fallbackHeight, bounds = Rect(), source = "IBinder.dump(input_method=true)")
    }

    private fun dumpBinderFiltered(
        binder: IBinder,
        args: Array<String>,
        mode: DumpFilterMode,
        log: (String) -> Unit
    ): String? {
        var pipe: Array<ParcelFileDescriptor>? = null
        return try {
            pipe = ParcelFileDescriptor.createPipe()
            val readFd = pipe[0]
            val writeFd = pipe[1]
            val future = dumpReaderExecutor.submit<String> {
                BufferedReader(
                    InputStreamReader(ParcelFileDescriptor.AutoCloseInputStream(readFd), Charsets.UTF_8),
                    8192
                ).use { reader ->
                    val lines = reader.lineSequence()
                    when (mode) {
                        DumpFilterMode.INPUT_METHOD_LINES -> ImeDumpParser.extractInputMethodLines(lines)
                        DumpFilterMode.IME_WINDOW_BLOCK -> ImeDumpParser.extractImeWindowBlock(lines)
                        DumpFilterMode.DISPLAY_IME_LINES -> ImeDumpParser.extractDisplayImeLines(lines)
                    }
                }
            }
            try {
                binder.dump(writeFd.fileDescriptor, args)
            } finally {
                runCatching { writeFd.close() }
            }
            future.get(800, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            log("dumpBinderFiltered error: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            pipe?.forEach { pfd -> runCatching { pfd.close() } }
        }
    }

    fun isServerImeReportedShown(
        allowDumpFallback: Boolean,
        log: (String) -> Unit
    ): Boolean {
        ensureInitialized(log)
        val proxy = immProxy
        val method = isInputMethodShownMethod
        if (proxy != null && method != null && !isInputMethodShownBlocked) {
            val result = runCatching { (method.invoke(proxy) as? Boolean) ?: false }
            if (result.isSuccess) {
                return result.getOrDefault(false)
            }
            val cause = result.exceptionOrNull()?.cause ?: result.exceptionOrNull()
            isInputMethodShownBlocked = true
            log("IMM.isInputMethodShown blocked, falling back to dump when allowed: ${cause?.javaClass?.simpleName}: ${cause?.message}")
        }
        if (!allowDumpFallback) {
            return false
        }
        val imm = immBinder ?: return false
        val immDump = dumpBinderFiltered(imm, emptyArray(), DumpFilterMode.INPUT_METHOD_LINES, log)
            ?: return false
        return ImeDumpParser.parseInputMethodDump(immDump)
    }

    /**
     * Detects and clears a One UI / Android 16 post-dismiss zombie IME state where
     * IMMS remains stuck at mInputShown=true / mImeWindowVis=3 even though WindowManager's
     * IME InsetsSource is hidden and unrequested.
     */
    fun healZombieImeIfStuck(
        allowImmDumpFallback: Boolean,
        log: (String) -> Unit
    ): Boolean {
        if (!isServerImeReportedShown(allowImmDumpFallback, log)) {
            return false
        }
        val displayIme = probeDisplayIme(log)
        if (!isZombieImeState(immReportsShown = true, displayIme = displayIme)) {
            return false
        }
        return forceHideWedgedIme(displayIme, log)
    }

    private fun forceHideWedgedIme(
        displayIme: ParsedDisplayImeState?,
        log: (String) -> Unit
    ): Boolean {
        val proxy = immProxy ?: return false
        val primary = hideSoftInputFromServerForTestMethod
        if (primary != null && !hideSoftInputFromServerForTestBlocked) {
            val result = runCatching { primary.invoke(proxy) }
            if (result.isSuccess) {
                resetCache()
                log(
                    "Healed wedged zombie IME via hideSoftInputFromServerForTest " +
                        "(displayVisible=${displayIme?.imeSourceVisible}, req=${displayIme?.imeRequestedVisible})"
                )
                return true
            }
            val cause = result.exceptionOrNull()?.cause ?: result.exceptionOrNull()
            if (cause is SecurityException) {
                hideSoftInputFromServerForTestBlocked = true
            }
            log("IMM.hideSoftInputFromServerForTest failed: ${cause?.javaClass?.simpleName}: ${cause?.message}")
        }

        val fallback = forceHideSoftInputMethod
        if (fallback != null && !forceHideSoftInputBlocked) {
            val result = runCatching { fallback.invoke(proxy) }
            if (result.isSuccess) {
                resetCache()
                log("Healed wedged zombie IME via forceHideSoftInput fallback")
                return true
            }
            val cause = result.exceptionOrNull()?.cause ?: result.exceptionOrNull()
            if (cause is SecurityException) {
                forceHideSoftInputBlocked = true
            }
            log("IMM.forceHideSoftInput fallback failed: ${cause?.javaClass?.simpleName}: ${cause?.message}")
        }
        return false
    }

    fun diagnosticsSummary(log: (String) -> Unit): String {
        val immShown = isServerImeReportedShown(allowDumpFallback = false, log = log)
        val hasImmShownApi = isInputMethodShownMethod != null && !isInputMethodShownBlocked
        val hasServerHideApi = hideSoftInputFromServerForTestMethod != null && !hideSoftInputFromServerForTestBlocked
        return "immShown=$immShown, hasImmShownApi=$hasImmShownApi, hasServerHideApi=$hasServerHideApi"
    }

    fun resetCache() {
        lastImmHeight = 0
        cachedImmBounds.setEmpty()
        cachedImmTouchableBounds.setEmpty()
        lastImmBoundsUpdatedNs = 0L
        lastDumpImeShown = false
        cachedDumpImeBounds.setEmpty()
        cachedDumpImeTouchableBounds.setEmpty()
        lastDumpBoundsUpdatedNs = 0L
        cachedTouchableForInsets = PixelRect()
        cachedTouchableBounds.setEmpty()
        lastTouchableUpdatedNs = 0L
        lastTouchableCacheTtlMs = TOUCHABLE_CACHE_TTL_MS
    }

    fun shutdown() {
        runCatching { dumpReaderExecutor.shutdownNow() }
    }

    companion object {
        internal const val BOUNDS_CACHE_TTL_MS = 1000L
        internal const val TOUCHABLE_CACHE_TTL_MS = 5000L
        internal const val TOUCHABLE_RETRY_TTL_MS = 200L

        internal fun isZombieImeState(
            immReportsShown: Boolean,
            displayIme: ParsedDisplayImeState?
        ): Boolean {
            if (!immReportsShown) return false
            if (displayIme == null || !displayIme.hasImeSource) return false
            return !displayIme.imeSourceVisible && displayIme.imeRequestedVisible != true
        }

        internal fun isBoundsCacheValid(
            hasCachedBounds: Boolean,
            nowNs: Long,
            updatedAtNs: Long,
            ttlMs: Long = BOUNDS_CACHE_TTL_MS
        ): Boolean {
            if (!hasCachedBounds || updatedAtNs <= 0L) return false
            val ageNs = nowNs - updatedAtNs
            return ageNs in 0L until (ttlMs * 1_000_000L)
        }

        internal fun isTouchableBoundsCacheValid(
            cachedForInsets: PixelRect,
            currentInsets: PixelRect,
            nowNs: Long,
            updatedAtNs: Long,
            ttlMs: Long = TOUCHABLE_CACHE_TTL_MS
        ): Boolean {
            if (!cachedForInsets.isValidPositive || cachedForInsets != currentInsets) return false
            return isBoundsCacheValid(
                hasCachedBounds = true,
                nowNs = nowNs,
                updatedAtNs = updatedAtNs,
                ttlMs = ttlMs
            )
        }
    }
}
