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
    private var listenerProxy: Any? = null
    private var registeredAtm: Any? = null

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
        return runCatching {
            val listenerClass = Class.forName(DESCRIPTOR)
            val proxy = Proxy.newProxyInstance(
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
            }
            val regMethod = atm.javaClass.methods.firstOrNull {
                it.name == "registerTaskStackListener" && it.parameterCount == 1
            } ?: throw NoSuchMethodException("registerTaskStackListener(ITaskStackListener)")
            regMethod.invoke(atm, proxy)
            listenerProxy = proxy
            registeredAtm = atm
            log("ITaskStackListener registered via ${regMethod.name}")
            true
        }.getOrElse {
            val cause = it.cause ?: it
            log("registerTaskStackListener failed: ${cause.javaClass.simpleName}: ${cause.message}")
            false
        }
    }

    fun unregister(log: (String) -> Unit) {
        val atm = registeredAtm ?: return
        val proxy = listenerProxy ?: return
        runCatching {
            val unregMethod = atm.javaClass.methods.firstOrNull {
                it.name == "unregisterTaskStackListener" && it.parameterCount == 1
            }
            unregMethod?.invoke(atm, proxy)
            log("ITaskStackListener unregistered")
        }.onFailure {
            log("unregisterTaskStackListener failed: ${it.message}")
        }
        registeredAtm = null
        listenerProxy = null
    }

    companion object {
        private const val DESCRIPTOR = "android.app.ITaskStackListener"
    }
}
