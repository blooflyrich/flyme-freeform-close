package com.flymeclose.s24.shizuku

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.res.Configuration
import android.graphics.Rect
import android.os.IBinder
import java.lang.reflect.Method

class FreeformProbeEngine {
    private var atmProxy: Any? = null
    private var amProxy: Any? = null
    private var initAttempted = false

    private var winConfigClass: Class<*>? = null
    private var getWinConfigMethod: Method? = null
    private var getWinModeMethod: Method? = null
    private var getWinBoundsMethod: Method? = null
    private var getAppBoundsMethod: Method? = null

    @SuppressLint("PrivateApi")
    fun ensureInitialized(log: (String) -> Unit): Any? {
        if (!initAttempted) {
            initAttempted = true
            runCatching {
                val smClass = Class.forName("android.os.ServiceManager")
                val getService = smClass.getMethod("getService", String::class.java)

                val atmBinder = getService.invoke(null, "activity_task") as? IBinder
                if (atmBinder != null) {
                    val atmStub = Class.forName("android.app.IActivityTaskManager\$Stub")
                    atmProxy = atmStub.getMethod("asInterface", IBinder::class.java)
                        .invoke(null, atmBinder)
                    log("Bound IActivityTaskManager proxy: ${atmProxy?.javaClass?.name}")
                    logAtmMethodSignatures(atmProxy!!, log)
                } else {
                    log("ServiceManager.getService(activity_task) returned null")
                }

                val amBinder = getService.invoke(null, "activity") as? IBinder
                if (amBinder != null) {
                    val amStub = Class.forName("android.app.IActivityManager\$Stub")
                    amProxy = amStub.getMethod("asInterface", IBinder::class.java)
                        .invoke(null, amBinder)
                }

                initWindowConfigReflection(log)
            }.onFailure {
                val cause = it.cause ?: it
                log("FreeformProbeEngine init failed: ${cause.javaClass.simpleName}: ${cause.message}")
            }
        }
        return atmProxy
    }

    @SuppressLint("PrivateApi")
    private fun initWindowConfigReflection(log: (String) -> Unit) {
        runCatching {
            val wcClass = Class.forName("android.app.WindowConfiguration")
            winConfigClass = wcClass
            getWinConfigMethod = Configuration::class.java.getField("windowConfiguration").let { null }
            getWinModeMethod = wcClass.getMethod("getWindowingMode")
            getWinBoundsMethod = wcClass.getMethod("getBounds")
            getAppBoundsMethod = runCatching { wcClass.getMethod("getAppBounds") }.getOrNull()
        }.onFailure {
            log("WindowConfiguration reflection init warning: ${it.message}")
        }
    }

    private fun logAtmMethodSignatures(atm: Any, log: (String) -> Unit) {
        val interesting = setOf(
            "getAllRootTaskInfos",
            "getAllRootTaskInfosOnDisplay",
            "getTasks",
            "removeTask",
            "registerTaskStackListener",
            "unregisterTaskStackListener"
        )
        atm.javaClass.methods
            .filter { it.name in interesting }
            .sortedBy { it.name }
            .forEach { m ->
                val params = m.parameterTypes.joinToString(",") { it.simpleName }
                log("ATM method: ${m.name}($params) -> ${m.returnType.simpleName}")
            }
    }

    fun queryActiveFreeform(log: (String) -> Unit): Pair<RawTaskSnapshot?, String> {
        val atm = ensureInitialized(log) ?: return null to "atm_null"
        val (rawList, sourceApi) = fetchTaskObjects(atm, log)
        if (rawList.isEmpty()) {
            return null to sourceApi
        }
        val snapshots = rawList.mapIndexedNotNull { idx, item ->
            extractSnapshot(item, idx, log)
        }
        return FreeformTaskSelector.selectTopFreeform(snapshots) to sourceApi
    }

    private fun fetchTaskObjects(atm: Any, log: (String) -> Unit): Pair<List<Any>, String> {
        val methods = atm.javaClass.methods

        // 1. Try getAllRootTaskInfosOnDisplay(int displayId)
        methods.firstOrNull {
            it.name == "getAllRootTaskInfosOnDisplay" &&
                it.parameterCount == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        }?.let { m ->
            val res = runCatching { m.invoke(atm, 0) as? List<*> }
            if (res.isSuccess) {
                val items = res.getOrNull()?.filterNotNull().orEmpty()
                return items to "getAllRootTaskInfosOnDisplay(0)"
            } else {
                val c = res.exceptionOrNull()?.cause ?: res.exceptionOrNull()
                log("getAllRootTaskInfosOnDisplay(0) error: ${c?.javaClass?.simpleName}: ${c?.message}")
            }
        }

        // 2. Try getAllRootTaskInfos()
        methods.firstOrNull {
            it.name == "getAllRootTaskInfos" && it.parameterCount == 0
        }?.let { m ->
            val res = runCatching { m.invoke(atm) as? List<*> }
            if (res.isSuccess) {
                val items = res.getOrNull()?.filterNotNull().orEmpty()
                return items to "getAllRootTaskInfos()"
            } else {
                val c = res.exceptionOrNull()?.cause ?: res.exceptionOrNull()
                log("getAllRootTaskInfos() error: ${c?.javaClass?.simpleName}: ${c?.message}")
            }
        }

        // 3. Try getTasks(...) across Android 13/14/15/16 signatures
        val getTasksCandidates = methods
            .filter { it.name == "getTasks" }
            .sortedByDescending { it.parameterCount }
        for (m in getTasksCandidates) {
            val args = buildGetTasksArgs(m.parameterTypes) ?: continue
            val res = runCatching { m.invoke(atm, *args) as? List<*> }
            if (res.isSuccess) {
                val sig = m.parameterTypes.joinToString(",") { it.simpleName }
                val items = res.getOrNull()?.filterNotNull().orEmpty()
                return items to "getTasks($sig)"
            } else {
                val c = res.exceptionOrNull()?.cause ?: res.exceptionOrNull()
                log("getTasks(${m.parameterCount}) error: ${c?.javaClass?.simpleName}: ${c?.message}")
            }
        }

        return emptyList<Any>() to "no_compatible_method"
    }

    private fun buildGetTasksArgs(paramTypes: Array<Class<*>>): Array<Any>? {
        val boolType = Boolean::class.javaPrimitiveType
        val intType = Int::class.javaPrimitiveType
        return when {
            paramTypes.size == 4 &&
                paramTypes[0] == intType &&
                paramTypes[1] == boolType &&
                paramTypes[2] == boolType &&
                paramTypes[3] == intType -> arrayOf(32, false, false, 0)

            paramTypes.size == 3 &&
                paramTypes[0] == intType &&
                paramTypes[1] == boolType &&
                paramTypes[2] == boolType -> arrayOf(32, false, false)

            paramTypes.size == 2 &&
                paramTypes[0] == intType &&
                paramTypes[1] == boolType -> arrayOf(32, false)

            paramTypes.size == 1 &&
                paramTypes[0] == intType -> arrayOf(32)

            else -> null
        }
    }

    private fun extractSnapshot(taskInfo: Any, zIndex: Int, log: (String) -> Unit): RawTaskSnapshot? {
        return runCatching {
            val taskId = readIntField(taskInfo, "taskId", -1)
            val displayId = readIntField(taskInfo, "displayId", 0)
            val visible = readBooleanField(taskInfo, "visible")
                ?: readBooleanField(taskInfo, "isVisible")
                ?: readBooleanMethod(taskInfo, "isVisible")
                ?: false
            val focused = readBooleanField(taskInfo, "isFocused") ?: false
            val numActivities = readIntField(taskInfo, "numActivities", 0)
            val childTaskIds = readField(taskInfo, "childTaskIds") as? IntArray ?: IntArray(0)

            val topActivity = (readField(taskInfo, "topActivity") as? ComponentName)
                ?: (readField(taskInfo, "realActivity") as? ComponentName)
                ?: (readField(taskInfo, "baseActivity") as? ComponentName)
            val packageName = topActivity?.packageName.orEmpty()
            val activityName = topActivity?.shortClassName.orEmpty()

            val rootBoundsRect = readField(taskInfo, "bounds") as? Rect ?: Rect()
            val config = readField(taskInfo, "configuration") as? Configuration

            var windowingMode = 0
            var configBoundsRect = Rect()
            var appBoundsRect = Rect()

            if (config != null) {
                val winCfg = readField(config, "windowConfiguration")
                if (winCfg != null) {
                    windowingMode = (getWinModeMethod?.invoke(winCfg) as? Int) ?: 0
                    configBoundsRect = (getWinBoundsMethod?.invoke(winCfg) as? Rect) ?: Rect()
                    appBoundsRect = (getAppBoundsMethod?.invoke(winCfg) as? Rect) ?: Rect()
                }
            }

            RawTaskSnapshot(
                taskId = taskId,
                childTaskIds = childTaskIds,
                packageName = packageName,
                activityName = activityName,
                windowingMode = windowingMode,
                displayId = displayId,
                visible = visible,
                focused = focused,
                numActivities = numActivities,
                bounds = configBoundsRect.toPixelRect(),
                rootBounds = rootBoundsRect.toPixelRect(),
                appBounds = appBoundsRect.toPixelRect(),
                zOrderIndex = zIndex
            )
        }.onFailure {
            log("extractSnapshot error at idx=$zIndex: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    fun closeTask(taskId: Int, log: (String) -> Unit): Boolean {
        if (taskId <= 0) return false
        val atm = ensureInitialized(log)
        if (atm != null) {
            val atmResult = invokeRemoveTask(atm, taskId, "IActivityTaskManager", log)
            if (atmResult == true) return true
        }
        val am = amProxy
        if (am != null) {
            val amResult = invokeRemoveTask(am, taskId, "IActivityManager", log)
            if (amResult == true) return true
        }
        return false
    }

    private fun invokeRemoveTask(proxy: Any, taskId: Int, label: String, log: (String) -> Unit): Boolean? {
        return runCatching {
            val method = proxy.javaClass.methods.firstOrNull {
                it.name == "removeTask" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType
            } ?: throw NoSuchMethodException("$label.removeTask(int)")
            val removed = (method.invoke(proxy, taskId) as? Boolean) ?: false
            log("$label.removeTask($taskId) -> $removed")
            removed
        }.getOrElse {
            val cause = it.cause ?: it
            log("$label.removeTask($taskId) failed: ${cause.javaClass.simpleName}: ${cause.message}")
            null
        }
    }

    fun dumpAllTasksSummary(log: (String) -> Unit): String {
        val atm = ensureInitialized(log) ?: return "ATM not bound"
        val sb = StringBuilder()
        val (rawList, sourceApi) = fetchTaskObjects(atm, log)
        sb.appendLine("sourceApi=$sourceApi, rawCount=${rawList.size}")
        rawList.forEachIndexed { idx, obj ->
            val snap = extractSnapshot(obj, idx, log)
            if (snap != null) {
                sb.appendLine(
                    "[$idx] taskId=${snap.taskId} mode=${snap.windowingMode} vis=${snap.visible} " +
                        "focus=${snap.focused} disp=${snap.displayId} pkg=${snap.packageName} " +
                        "bounds=[${snap.bounds.left},${snap.bounds.top},${snap.bounds.right},${snap.bounds.bottom}] " +
                        "rootBounds=[${snap.rootBounds.left},${snap.rootBounds.top},${snap.rootBounds.right},${snap.rootBounds.bottom}] " +
                        "children=${snap.childTaskIds.contentToString()}"
                )
            }
        }
        return sb.toString().trimEnd()
    }

    private fun readField(target: Any, name: String): Any? {
        var cls: Class<*>? = target.javaClass
        while (cls != null) {
            val field = runCatching { cls.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                return field.get(target)
            }
            cls = cls.superclass
        }
        return null
    }

    private fun readIntField(target: Any, name: String, default: Int): Int {
        return (readField(target, name) as? Int) ?: default
    }

    private fun readBooleanField(target: Any, name: String): Boolean? {
        return readField(target, name) as? Boolean
    }

    private fun readBooleanMethod(target: Any, name: String): Boolean? {
        return runCatching {
            val m = target.javaClass.getMethod(name)
            m.invoke(target) as? Boolean
        }.getOrNull()
    }

    private fun Rect.toPixelRect(): PixelRect = PixelRect(left, top, right, bottom)
}
