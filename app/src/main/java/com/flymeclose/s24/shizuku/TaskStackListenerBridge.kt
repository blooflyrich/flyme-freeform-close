package com.flymeclose.s24.shizuku

import android.annotation.SuppressLint
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import java.lang.reflect.Proxy

/**
 * Version-agnostic binder bridge for android.app.ITaskStackListener.
 * Handles all oneway transaction codes safely across Android 14/15/16 without
 * relying on compile-time hidden AIDL stubs whose transaction ordinals vary by OEM/API.
 */
class TaskStackListenerBridge(private val onStackEvent: (Int) -> Unit) {
    private var cachedListenerClass: Class<*>? = null
    private var cachedRegisterMethod: java.lang.reflect.Method? = null
    private var cachedUnregisterMethod: java.lang.reflect.Method? = null
    private var cachedProxy: Any? = null

    private var registeredAtm: Any? = null
    @Volatile
    private var isRegistered: Boolean = false

    private val rawBinder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(DESCRIPTOR)
                return true
            }
            if (code in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION) {
                runCatching {
                    data.enforceInterface(DESCRIPTOR)
                }
                onStackEvent(code)
                return true
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    @SuppressLint("PrivateApi")
    fun register(atm: Any, log: (String) -> Unit): Boolean {
        if (isRegistered && registeredAtm === atm) {
            return true
        }
        return runCatching {
            val listenerClass = cachedListenerClass
                ?: Class.forName(DESCRIPTOR).also { cachedListenerClass = it }
            val proxy = cachedProxy ?: Proxy.newProxyInstance(
                listenerClass.classLoader,
                arrayOf(listenerClass)
            ) { _, method, _ ->
                when (method.name) {
                    "asBinder" -> rawBinder
                    "toString" -> "TaskStackListenerBridgeProxy"
                    "hashCode" -> rawBinder.hashCode()
                    "equals" -> false
                    else -> null
                }
            }.also { cachedProxy = it }

            val regMethod = cachedRegisterMethod ?: atm.javaClass.methods.firstOrNull {
                it.name == "registerTaskStackListener" && it.parameterCount == 1
            }?.also { cachedRegisterMethod = it }
                ?: throw NoSuchMethodException("registerTaskStackListener(ITaskStackListener)")

            regMethod.invoke(atm, proxy)
            registeredAtm = atm
            isRegistered = true
            log("ITaskStackListener registered via ${regMethod.name}")
            true
        }.getOrElse {
            isRegistered = false
            val cause = it.cause ?: it
            log("registerTaskStackListener failed: ${cause.javaClass.simpleName}: ${cause.message}")
            false
        }
    }

    fun unregister(log: (String) -> Unit) {
        if (!isRegistered) {
            registeredAtm = null
            return
        }
        val atm = registeredAtm
        val proxy = cachedProxy
        isRegistered = false
        registeredAtm = null
        if (atm == null || proxy == null) return
        runCatching {
            val unregMethod = cachedUnregisterMethod ?: atm.javaClass.methods.firstOrNull {
                it.name == "unregisterTaskStackListener" && it.parameterCount == 1
            }?.also { cachedUnregisterMethod = it }
            unregMethod?.invoke(atm, proxy)
            log("ITaskStackListener unregistered")
        }.onFailure {
            log("unregisterTaskStackListener failed: ${it.message}")
        }
    }

    companion object {
        private const val DESCRIPTOR = "android.app.ITaskStackListener"
    }
}
