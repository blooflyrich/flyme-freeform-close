package com.flymeclose.s24.shizuku

import android.annotation.SuppressLint
import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class OverlayRestrictionProbe {

    @Volatile
    private var windowBinder: IBinder? = null

    @Volatile
    private var initAttempted: Boolean = false

    private val readerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "OverlayRestrictReader").apply { isDaemon = true }
    }

    @SuppressLint("PrivateApi")
    private fun ensureInitialized(log: (String) -> Unit) {
        if (initAttempted) return
        initAttempted = true
        runCatching {
            val smClass = Class.forName("android.os.ServiceManager")
            val getService = smClass.getMethod("getService", String::class.java)
            windowBinder = getService.invoke(null, "window") as? IBinder
            if (windowBinder == null) {
                log("OverlayRestrictionProbe init: ServiceManager.getService(window) returned null")
            }
        }.onFailure {
            log("OverlayRestrictionProbe init failed: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    fun probe(log: (String) -> Unit): OverlayRestrictionState {
        ensureInitialized(log)
        val binder = windowBinder ?: return OverlayRestrictionState()
        var pipe: Array<ParcelFileDescriptor>? = null
        return try {
            pipe = ParcelFileDescriptor.createPipe()
            val readFd = pipe[0]
            val writeFd = pipe[1]
            val future = readerExecutor.submit<OverlayRestrictionState> {
                BufferedReader(
                    InputStreamReader(ParcelFileDescriptor.AutoCloseInputStream(readFd), Charsets.UTF_8),
                    8192
                ).use { reader ->
                    OverlayRestrictionParser.parseWindowDump(reader.lineSequence())
                }
            }
            try {
                binder.dump(writeFd.fileDescriptor, arrayOf("windows"))
            } finally {
                runCatching { writeFd.close() }
            }
            future.get(800L, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            log("OverlayRestrictionProbe error: ${t.javaClass.simpleName}: ${t.message}")
            OverlayRestrictionState()
        } finally {
            pipe?.forEach { pfd -> runCatching { pfd.close() } }
        }
    }

    fun shutdown() {
        runCatching { readerExecutor.shutdownNow() }
    }
}
