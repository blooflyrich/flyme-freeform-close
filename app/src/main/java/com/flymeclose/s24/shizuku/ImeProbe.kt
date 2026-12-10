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
    val source: String = "none"
)

class ImeProbe {
    private enum class DumpFilterMode {
        INPUT_METHOD_LINES,
        IME_WINDOW_BLOCK
    }

    private var immBinder: IBinder? = null
    private var windowBinder: IBinder? = null
    private var immProxy: Any? = null

    private var visibleHeightMethod: Method? = null
    private var visibleHeightArgCount: Int = -1
    private var visibleHeightBlocked: Boolean = false
    private var initAttempted: Boolean = false

    private var lastImmHeight: Int = 0
    private val cachedImmBounds = Rect()
    private var lastDumpImeShown: Boolean = false
    private val cachedDumpImeBounds = Rect()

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
                    log("IME probe init: visibleHeightMethod=${visibleHeightMethod?.name}(args=$visibleHeightArgCount)")
                }
            } else {
                log("IME probe init: ServiceManager.getService(input_method) returned null")
            }
        }.onFailure {
            log("IME probe init failed: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    fun probeIme(log: (String) -> Unit): ImeProbeResult {
        ensureInitialized(log)

        // Path 1: Direct IInputMethodManager reflection (fast, zero dump overhead)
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
                if (h > 0) {
                    if (h == lastImmHeight && !cachedImmBounds.isEmpty) {
                        return ImeProbeResult(
                            visible = true,
                            height = cachedImmBounds.height().takeIf { it > 0 } ?: h,
                            bounds = Rect(cachedImmBounds),
                            source = "IMM.cached($h)"
                        )
                    }
                    val winDump = windowBinder?.let {
                        dumpBinderFiltered(it, arrayOf("windows"), DumpFilterMode.IME_WINDOW_BLOCK, log)
                    }
                    val parsedWin = if (!winDump.isNullOrEmpty()) {
                        ImeDumpParser.parseWindowDumpForImeBounds(winDump)
                    } else {
                        null
                    }
                    val rect = if (parsedWin != null && parsedWin.visible && parsedWin.height > 0) {
                        Rect(parsedWin.left, parsedWin.top, parsedWin.right, parsedWin.bottom)
                    } else {
                        Rect(0, 0, 0, h)
                    }
                    lastImmHeight = h
                    if (parsedWin != null && parsedWin.visible && parsedWin.height > 0) {
                        cachedImmBounds.set(rect)
                    } else {
                        cachedImmBounds.setEmpty()
                    }
                    return ImeProbeResult(
                        visible = true,
                        height = if (parsedWin != null && parsedWin.height > 0) parsedWin.height else h,
                        bounds = rect,
                        source = "IMM.getVisibleHeight($h)"
                    )
                }
                lastImmHeight = 0
                cachedImmBounds.setEmpty()
                return ImeProbeResult(
                    visible = false,
                    height = 0,
                    bounds = Rect(),
                    source = "IMM.getVisibleHeight(0)"
                )
            } else {
                val cause = heightResult.exceptionOrNull()?.cause ?: heightResult.exceptionOrNull()
                visibleHeightBlocked = true
                log("IMM.getInputMethodWindowVisibleHeight blocked, switching to IBinder.dump fallback: ${cause?.javaClass?.simpleName}: ${cause?.message}")
            }
        }

        // Path 2: Deadlock-safe streaming IBinder.dump() fallback
        val imm = immBinder ?: return ImeProbeResult(source = "imm_binder_null")
        val immDump = dumpBinderFiltered(imm, emptyArray(), DumpFilterMode.INPUT_METHOD_LINES, log)
            ?: return ImeProbeResult(source = "imm_dump_failed")
        val isShown = ImeDumpParser.parseInputMethodDump(immDump)
        if (!isShown) {
            lastDumpImeShown = false
            cachedDumpImeBounds.setEmpty()
            return ImeProbeResult(visible = false, height = 0, bounds = Rect(), source = "IBinder.dump(input_method=false)")
        }

        if (lastDumpImeShown && !cachedDumpImeBounds.isEmpty) {
            return ImeProbeResult(
                visible = true,
                height = cachedDumpImeBounds.height(),
                bounds = Rect(cachedDumpImeBounds),
                source = "IBinder.dump(cached)"
            )
        }

        val win = windowBinder
        if (win != null) {
            val winDump = dumpBinderFiltered(win, arrayOf("windows"), DumpFilterMode.IME_WINDOW_BLOCK, log)
            if (!winDump.isNullOrEmpty()) {
                val parsed = ImeDumpParser.parseWindowDumpForImeBounds(winDump)
                val rect = Rect(parsed.left, parsed.top, parsed.right, parsed.bottom)
                lastDumpImeShown = true
                if (parsed.visible && parsed.height > 0) {
                    cachedDumpImeBounds.set(rect)
                } else {
                    cachedDumpImeBounds.setEmpty()
                }
                return ImeProbeResult(
                    visible = true,
                    height = parsed.height,
                    bounds = rect,
                    source = "IBinder.dump(window)"
                )
            }
        }
        lastDumpImeShown = true
        cachedDumpImeBounds.setEmpty()
        return ImeProbeResult(visible = true, height = 0, bounds = Rect(), source = "IBinder.dump(input_method=true)")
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

    fun resetCache() {
        lastImmHeight = 0
        cachedImmBounds.setEmpty()
        lastDumpImeShown = false
        cachedDumpImeBounds.setEmpty()
    }

    fun shutdown() {
        runCatching { dumpReaderExecutor.shutdownNow() }
    }
}
