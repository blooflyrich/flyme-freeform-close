package com.flymeclose.s24.shizuku

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.os.IBinder
import java.lang.reflect.Field
import java.lang.reflect.Method

class FreeformProbeEngine {

    private class FetchStrategy(
        val method: Method,
        val args: Array<Any>,
        val sourceApi: String
    )

    private class TaskFieldCache(cls: Class<*>) {
        val taskIdField: Field? = findField(cls, "taskId")
        val displayIdField: Field? = findField(cls, "displayId")
        val visibleField: Field? = findField(cls, "visible") ?: findField(cls, "isVisible")
        val isVisibleMethod: Method? = if (visibleField == null) {
            runCatching { cls.getMethod("isVisible") }.getOrNull()
        } else {
            null
        }
        val visibleRequestedField: Field? = findField(cls, "isVisibleRequested")
            ?: findField(cls, "visibleRequested")
        val focusedField: Field? = findField(cls, "isFocused")
        val numActivitiesField: Field? = findField(cls, "numActivities")
        val childTaskIdsField: Field? = findField(cls, "childTaskIds")
        val topActivityField: Field? = findField(cls, "topActivity")
        val realActivityField: Field? = findField(cls, "realActivity")
        val baseActivityField: Field? = findField(cls, "baseActivity")
        val boundsField: Field? = findField(cls, "bounds")
        val configurationField: Field? = findField(cls, "configuration")
        val tokenField: Field? = findField(cls, "token")

        private val displayIdIsPrimitiveInt = displayIdField?.type == Int::class.javaPrimitiveType
        private val visibleIsPrimitiveBool = visibleField?.type == Boolean::class.javaPrimitiveType
        private val visibleRequestedIsPrimitiveBool = visibleRequestedField?.type == Boolean::class.javaPrimitiveType
        private val taskIdIsPrimitiveInt = taskIdField?.type == Int::class.javaPrimitiveType
        private val focusedIsPrimitiveBool = focusedField?.type == Boolean::class.javaPrimitiveType
        private val numActivitiesIsPrimitiveInt = numActivitiesField?.type == Int::class.javaPrimitiveType

        fun readDisplayId(item: Any): Int {
            val f = displayIdField ?: return 0
            return if (displayIdIsPrimitiveInt) f.getInt(item) else (f.get(item) as? Int) ?: 0
        }

        fun readVisible(item: Any): Boolean {
            val f = visibleField
            if (f != null) {
                return if (visibleIsPrimitiveBool) f.getBoolean(item) else (f.get(item) as? Boolean) ?: false
            }
            return (isVisibleMethod?.invoke(item) as? Boolean) ?: false
        }

        fun readVisibleRequested(item: Any): Boolean {
            val f = visibleRequestedField ?: return false
            return if (visibleRequestedIsPrimitiveBool) f.getBoolean(item) else (f.get(item) as? Boolean) ?: false
        }

        fun readTaskId(item: Any): Int {
            val f = taskIdField ?: return -1
            return if (taskIdIsPrimitiveInt) f.getInt(item) else (f.get(item) as? Int) ?: -1
        }

        fun readFocused(item: Any): Boolean {
            val f = focusedField ?: return false
            return if (focusedIsPrimitiveBool) f.getBoolean(item) else (f.get(item) as? Boolean) ?: false
        }

        fun readNumActivities(item: Any): Int {
            val f = numActivitiesField ?: return 0
            return if (numActivitiesIsPrimitiveInt) f.getInt(item) else (f.get(item) as? Int) ?: 0
        }

        companion object {
            private fun findField(startClass: Class<*>, name: String): Field? {
                var cls: Class<*>? = startClass
                while (cls != null && cls != Any::class.java) {
                    val f = runCatching { cls.getDeclaredField(name) }.getOrNull()
                    if (f != null) {
                        f.isAccessible = true
                        return f
                    }
                    cls = cls.superclass
                }
                return null
            }
        }
    }

    private val initLock = Any()

    @Volatile
    private var atmProxy: Any? = null

    @Volatile
    private var amProxy: Any? = null

    @Volatile
    private var initAttempted = false

    private var cachedFetchStrategy: FetchStrategy? = null

    @Volatile
    private var cachedAtmRemoveTaskMethod: Method? = null

    @Volatile
    private var cachedAmRemoveTaskMethod: Method? = null

    @Volatile
    private var cachedAmMoveTaskToBackMethod: Method? = null

    @Volatile
    private var cachedGetMultiTaskingBinderMethod: Method? = null

    @Volatile
    private var cachedMultiTaskingBinder: Any? = null

    @Volatile
    private var cachedMinimizeTaskMethod: Method? = null

    @Volatile
    private var cachedTokenAsBinderMethod: Method? = null

    @Volatile
    private var cachedExitMultiWindowMethod: Method? = null

    @Volatile
    private var cachedStartActivityFromRecentsMethod: Method? = null

    @Volatile
    private var cachedSetLaunchWindowingModeMethod: Method? = null

    @Volatile
    private var cachedInDesktopWindowingMethod: Method? = null

    @Volatile
    private var windowConfigField: Field? = null

    @Volatile
    private var getWinModeMethod: Method? = null

    @Volatile
    private var getWinBoundsMethod: Method? = null

    @Volatile
    private var getAppBoundsMethod: Method? = null

    @Volatile
    private var getMaxBoundsMethod: Method? = null

    @Volatile
    private var displayProxy: Any? = null

    @Volatile
    private var getDisplayInfoMethod: Method? = null

    @Volatile
    private var displayLogicalWidthField: Field? = null

    private val taskFieldCache = HashMap<Class<*>, TaskFieldCache>(4)

    @SuppressLint("PrivateApi")
    fun ensureInitialized(log: (String) -> Unit): Any? {
        if (!initAttempted) {
            synchronized(initLock) {
                if (!initAttempted) {
                    try {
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

                            initDisplayManagerReflection(getService, log)
                            initWindowConfigReflection(log)
                        }.onFailure {
                            val cause = it.cause ?: it
                            log("FreeformProbeEngine init failed: ${cause.javaClass.simpleName}: ${cause.message}")
                        }
                    } finally {
                        initAttempted = true
                    }
                }
            }
        }
        return atmProxy
    }

    @SuppressLint("PrivateApi")
    private fun initDisplayManagerReflection(getService: Method, log: (String) -> Unit) {
        runCatching {
            val dmBinder = getService.invoke(null, "display") as? IBinder ?: return
            val dmStub = Class.forName("android.hardware.display.IDisplayManager\$Stub")
            val dm = dmStub.getMethod("asInterface", IBinder::class.java).invoke(null, dmBinder)
            val getInfo = dm?.javaClass?.getMethod("getDisplayInfo", Int::class.javaPrimitiveType)
            val displayInfoClass = Class.forName("android.view.DisplayInfo")
            val logicalWidthField = displayInfoClass.getField("logicalWidth")
            displayProxy = dm
            getDisplayInfoMethod = getInfo
            displayLogicalWidthField = logicalWidthField
        }.onFailure {
            log("DisplayManager reflection init warning: ${it.message}")
        }
    }

    private fun queryDisplayLogicalWidth(log: (String) -> Unit): Int {
        val dm = displayProxy ?: return 0
        val method = getDisplayInfoMethod ?: return 0
        val field = displayLogicalWidthField ?: return 0
        return runCatching {
            val info = method.invoke(dm, 0) ?: return 0
            (field.getInt(info)).coerceAtLeast(0)
        }.onFailure {
            val cause = it.cause ?: it
            log("IDisplayManager.getDisplayInfo(0) failed: ${cause.javaClass.simpleName}: ${cause.message}")
        }.getOrDefault(0)
    }

    @SuppressLint("PrivateApi", "BlockedPrivateApi")
    private fun initWindowConfigReflection(log: (String) -> Unit) {
        runCatching {
            val wcClass = Class.forName("android.app.WindowConfiguration")
            windowConfigField = Configuration::class.java.getDeclaredField("windowConfiguration").apply {
                isAccessible = true
            }
            getWinModeMethod = wcClass.getMethod("getWindowingMode")
            getWinBoundsMethod = wcClass.getMethod("getBounds")
            getAppBoundsMethod = runCatching { wcClass.getMethod("getAppBounds") }.getOrNull()
            getMaxBoundsMethod = runCatching { wcClass.getMethod("getMaxBounds") }.getOrNull()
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
        val (selection, sourceApi) = queryFreeformSelection(log)
        return selection.topFreeform to sourceApi
    }

    fun queryFreeformSelection(log: (String) -> Unit): Pair<FreeformSelectionResult, String> {
        val atm = ensureInitialized(log) ?: return FreeformSelectionResult() to "atm_null"
        val (rawList, sourceApi) = fetchTaskObjects(atm, log)
        if (rawList.isEmpty()) {
            return FreeformSelectionResult() to sourceApi
        }

        val freeformSnapshots = ArrayList<RawTaskSnapshot>(2)
        val backgroundPackages = ArrayList<String>(4)
        var fullscreenMaxW = 0
        var anyVisibleMaxW = 0
        var splitUnionRight = 0

        for (idx in rawList.indices) {
            val item = rawList[idx] ?: continue
            val fields = getTaskFieldCache(item.javaClass)

            if (fields.readDisplayId(item) != 0) continue
            val isVisible = fields.readVisible(item)
            val isVisibleRequested = if (isVisible) true else fields.readVisibleRequested(item)
            if (!isVisible && !isVisibleRequested) continue

            val config = fields.configurationField?.get(item) as? Configuration ?: continue
            val winCfg = windowConfigField?.get(config) ?: continue
            val windowingMode = (getWinModeMethod?.invoke(winCfg) as? Int) ?: 0

            if (windowingMode == FreeformTaskSelector.WINDOWING_MODE_FREEFORM) {
                extractFreeformSnapshot(
                    taskInfo = item,
                    zIndex = idx,
                    fields = fields,
                    winCfg = winCfg,
                    windowingMode = windowingMode,
                    visible = isVisible,
                    visibleRequested = isVisibleRequested,
                    log = log
                )?.let { snap ->
                    freeformSnapshots.add(snap)
                }
                continue
            }
            if (!isVisible) continue

            val bgActivity = (fields.topActivityField?.get(item) as? ComponentName)
                ?: (fields.realActivityField?.get(item) as? ComponentName)
                ?: (fields.baseActivityField?.get(item) as? ComponentName)
            val bgPkg = bgActivity?.packageName?.trim().orEmpty()
            if (bgPkg.isNotBlank() && bgPkg !in backgroundPackages) {
                backgroundPackages.add(bgPkg)
            }

            val maxW = (getMaxBoundsMethod?.invoke(winCfg) as? Rect)?.width() ?: 0
            if (maxW > anyVisibleMaxW) {
                anyVisibleMaxW = maxW
            }

            if (windowingMode == WINDOWING_MODE_FULLSCREEN && fullscreenMaxW == 0) {
                val w = if (maxW > 0) {
                    maxW
                } else {
                    (getWinBoundsMethod?.invoke(winCfg) as? Rect)?.width()
                        ?: (fields.boundsField?.get(item) as? Rect)?.width()
                        ?: 0
                }
                if (w > 0) {
                    fullscreenMaxW = w
                }
            } else if (windowingMode == WINDOWING_MODE_MULTI_WINDOW) {
                val winRect = (getWinBoundsMethod?.invoke(winCfg) as? Rect)
                    ?: (fields.boundsField?.get(item) as? Rect)
                if (winRect != null && winRect.left >= 0 && winRect.right > winRect.left) {
                    if (winRect.right > splitUnionRight) {
                        splitUnionRight = winRect.right
                    }
                }
            }
        }

        if (freeformSnapshots.isEmpty()) {
            return FreeformSelectionResult() to sourceApi
        }

        var fallbackScreenW = resolveFallbackScreenWidth(
            fullscreenMaxW = fullscreenMaxW,
            anyVisibleMaxW = anyVisibleMaxW,
            splitUnionRight = splitUnionRight
        )
        val needsColdFallback = freeformSnapshots.any { snap ->
            snap.screenWidth <= 0 ||
                (fallbackScreenW <= snap.screenWidth && snap.screenWidth == snap.effectiveBounds.width)
        }
        if (fallbackScreenW <= 0 && needsColdFallback) {
            fallbackScreenW = queryDisplayLogicalWidth(log)
        }

        val resolvedSnapshots = applyFallbackScreenWidth(freeformSnapshots, fallbackScreenW)
        val topBgPkg = backgroundPackages.firstOrNull {
            it != LAUNCHER_SAMSUNG_PKG && it != LAUNCHER_AOSP_PKG
        } ?: backgroundPackages.firstOrNull().orEmpty()
        val selection = FreeformTaskSelector.selectFreeforms(resolvedSnapshots).copy(
            topBackgroundPackage = topBgPkg,
            visibleBackgroundPackages = backgroundPackages
        )
        return selection to sourceApi
    }

    private fun fetchTaskObjects(atm: Any, log: (String) -> Unit): Pair<List<*>, String> {
        cachedFetchStrategy?.let { strategy ->
            val res = runCatching { strategy.method.invoke(atm, *strategy.args) as? List<*> }
            if (res.isSuccess) {
                return res.getOrNull().orEmpty() to strategy.sourceApi
            }
            val c = res.exceptionOrNull()?.cause ?: res.exceptionOrNull()
            log("${strategy.sourceApi} error, re-discovering: ${c?.javaClass?.simpleName}: ${c?.message}")
            cachedFetchStrategy = null
        }

        val methods = atm.javaClass.methods

        // 1. Try getAllRootTaskInfosOnDisplay(int displayId)
        methods.firstOrNull {
            it.name == "getAllRootTaskInfosOnDisplay" &&
                it.parameterCount == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        }?.let { m ->
            val args = arrayOf<Any>(0)
            val res = runCatching { m.invoke(atm, *args) as? List<*> }
            if (res.isSuccess) {
                val strategy = FetchStrategy(m, args, "getAllRootTaskInfosOnDisplay(0)")
                cachedFetchStrategy = strategy
                return res.getOrNull().orEmpty() to strategy.sourceApi
            } else {
                val c = res.exceptionOrNull()?.cause ?: res.exceptionOrNull()
                log("getAllRootTaskInfosOnDisplay(0) error: ${c?.javaClass?.simpleName}: ${c?.message}")
            }
        }

        // 2. Try getAllRootTaskInfos()
        methods.firstOrNull {
            it.name == "getAllRootTaskInfos" && it.parameterCount == 0
        }?.let { m ->
            val args = emptyArray<Any>()
            val res = runCatching { m.invoke(atm) as? List<*> }
            if (res.isSuccess) {
                val strategy = FetchStrategy(m, args, "getAllRootTaskInfos()")
                cachedFetchStrategy = strategy
                return res.getOrNull().orEmpty() to strategy.sourceApi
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
                val strategy = FetchStrategy(m, args, "getTasks($sig)")
                cachedFetchStrategy = strategy
                return res.getOrNull().orEmpty() to strategy.sourceApi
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

    private fun extractFreeformSnapshot(
        taskInfo: Any,
        zIndex: Int,
        fields: TaskFieldCache,
        winCfg: Any,
        windowingMode: Int,
        visible: Boolean,
        visibleRequested: Boolean,
        log: (String) -> Unit
    ): RawTaskSnapshot? {
        return runCatching {
            val taskId = fields.readTaskId(taskInfo)
            val focused = fields.readFocused(taskInfo)
            val numActivities = fields.readNumActivities(taskInfo)

            val topActivity = (fields.topActivityField?.get(taskInfo) as? ComponentName)
                ?: (fields.realActivityField?.get(taskInfo) as? ComponentName)
                ?: (fields.baseActivityField?.get(taskInfo) as? ComponentName)
            val packageName = topActivity?.packageName.orEmpty()
            val activityName = topActivity?.shortClassName.orEmpty()

            val rootBoundsRect = fields.boundsField?.get(taskInfo) as? Rect ?: Rect()
            val configBoundsRect = (getWinBoundsMethod?.invoke(winCfg) as? Rect) ?: Rect()
            val appBoundsRect = (getAppBoundsMethod?.invoke(winCfg) as? Rect) ?: Rect()
            val maxBoundsRect = getMaxBoundsMethod?.invoke(winCfg) as? Rect
            val screenWidth = maxBoundsRect?.width()?.coerceAtLeast(0) ?: 0

            RawTaskSnapshot(
                taskId = taskId,
                childTaskIds = EMPTY_INT_ARRAY,
                packageName = packageName,
                activityName = activityName,
                windowingMode = windowingMode,
                displayId = 0,
                visible = visible,
                visibleRequested = visibleRequested,
                focused = focused,
                numActivities = numActivities,
                bounds = configBoundsRect.toPixelRect(),
                rootBounds = rootBoundsRect.toPixelRect(),
                appBounds = appBoundsRect.toPixelRect(),
                zOrderIndex = zIndex,
                screenWidth = screenWidth
            )
        }.onFailure {
            log("extractFreeformSnapshot error at idx=$zIndex: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    private fun extractSnapshotFull(taskInfo: Any, zIndex: Int, log: (String) -> Unit): RawTaskSnapshot? {
        return runCatching {
            val fields = getTaskFieldCache(taskInfo.javaClass)
            val taskId = (fields.taskIdField?.get(taskInfo) as? Int) ?: -1
            val displayId = (fields.displayIdField?.get(taskInfo) as? Int) ?: 0
            val visible = (fields.visibleField?.get(taskInfo) as? Boolean)
                ?: (fields.isVisibleMethod?.invoke(taskInfo) as? Boolean)
                ?: false
            val visibleRequested = fields.readVisibleRequested(taskInfo)
            val focused = (fields.focusedField?.get(taskInfo) as? Boolean) ?: false
            val numActivities = (fields.numActivitiesField?.get(taskInfo) as? Int) ?: 0
            val childTaskIds = fields.childTaskIdsField?.get(taskInfo) as? IntArray ?: IntArray(0)

            val topActivity = (fields.topActivityField?.get(taskInfo) as? ComponentName)
                ?: (fields.realActivityField?.get(taskInfo) as? ComponentName)
                ?: (fields.baseActivityField?.get(taskInfo) as? ComponentName)
            val packageName = topActivity?.packageName.orEmpty()
            val activityName = topActivity?.shortClassName.orEmpty()

            val rootBoundsRect = fields.boundsField?.get(taskInfo) as? Rect ?: Rect()
            val config = fields.configurationField?.get(taskInfo) as? Configuration

            var windowingMode = 0
            var configBoundsRect = Rect()
            var appBoundsRect = Rect()
            var screenWidth = 0

            if (config != null) {
                val winCfg = windowConfigField?.get(config)
                if (winCfg != null) {
                    windowingMode = (getWinModeMethod?.invoke(winCfg) as? Int) ?: 0
                    configBoundsRect = (getWinBoundsMethod?.invoke(winCfg) as? Rect) ?: Rect()
                    appBoundsRect = (getAppBoundsMethod?.invoke(winCfg) as? Rect) ?: Rect()
                    val maxBoundsRect = getMaxBoundsMethod?.invoke(winCfg) as? Rect
                    if (maxBoundsRect != null && maxBoundsRect.width() > 0) {
                        screenWidth = maxBoundsRect.width()
                    }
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
                visibleRequested = visibleRequested,
                focused = focused,
                numActivities = numActivities,
                bounds = configBoundsRect.toPixelRect(),
                rootBounds = rootBoundsRect.toPixelRect(),
                appBounds = appBoundsRect.toPixelRect(),
                zOrderIndex = zIndex,
                screenWidth = screenWidth
            )
        }.onFailure {
            log("extractSnapshotFull error at idx=$zIndex: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    fun dismissTask(taskId: Int, actionCode: Int, log: (String) -> Unit): Boolean {
        if (taskId <= 0) return false
        return when (actionCode) {
            DISMISS_ACTION_MOVE_TO_BACK -> moveTaskToBack(taskId, log)
            DISMISS_ACTION_MINIMIZE_BUBBLE -> minimizeTaskToBubble(taskId, log)
            DISMISS_ACTION_EXPAND_FULLSCREEN -> expandTaskToFullscreen(taskId, log)
            else -> closeTask(taskId, log)
        }
    }

    private fun extractTokenBinder(wcToken: Any?): IBinder? {
        if (wcToken == null) return null
        if (wcToken is IBinder) return wcToken
        return runCatching {
            val method = cachedTokenAsBinderMethod ?: wcToken.javaClass.getMethod("asBinder").also {
                cachedTokenAsBinderMethod = it
            }
            method.invoke(wcToken) as? IBinder
        }.getOrNull()
    }

    private fun findTaskTokenBinderLive(taskId: Int, log: (String) -> Unit): IBinder? {
        val atm = ensureInitialized(log) ?: return null
        val (rawList, _) = fetchTaskObjects(atm, log)
        for (idx in rawList.indices) {
            val item = rawList[idx] ?: continue
            val fields = getTaskFieldCache(item.javaClass)
            if (fields.readTaskId(item) == taskId) {
                val tokenObj = runCatching { fields.tokenField?.get(item) }.getOrNull()
                return extractTokenBinder(tokenObj)
            }
        }
        return null
    }

    fun expandTaskToFullscreen(taskId: Int, log: (String) -> Unit): Boolean {
        if (taskId <= 0) return false
        val tokenBinder = findTaskTokenBinderLive(taskId, log)
        if (tokenBinder != null) {
            val binder = getMultiTaskingBinder(log)
            if (binder != null) {
                val primaryOk = runCatching {
                    val method = cachedExitMultiWindowMethod ?: binder.javaClass.methods.firstOrNull {
                        it.name == "exitMultiWindow" &&
                            it.parameterCount == 2 &&
                            it.parameterTypes[0] == IBinder::class.java &&
                            it.parameterTypes[1] == Boolean::class.javaPrimitiveType
                    }?.also { cachedExitMultiWindowMethod = it }
                        ?: throw NoSuchMethodException("IMultiTaskingBinder.exitMultiWindow(IBinder, boolean)")
                    val exited = (method.invoke(binder, tokenBinder, true) as? Boolean) ?: false
                    log("IMultiTaskingBinder.exitMultiWindow(taskId=$taskId, true) -> $exited")
                    exited
                }.getOrElse {
                    val cause = it.cause ?: it
                    log("IMultiTaskingBinder.exitMultiWindow($taskId) failed: ${cause.javaClass.simpleName}: ${cause.message}")
                    false
                }
                if (primaryOk) return true
            }
        } else {
            log("expandTaskToFullscreen($taskId): WindowContainerToken not found, trying recents fallback")
        }

        // Fallback: relaunch existing task from recents with WINDOWING_MODE_FULLSCREEN.
        val atm = ensureInitialized(log) ?: return false
        return runCatching {
            val opts = ActivityOptions.makeBasic()
            val setModeMethod = cachedSetLaunchWindowingModeMethod
                ?: ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                    .also { cachedSetLaunchWindowingModeMethod = it }
            setModeMethod.invoke(opts, WINDOWING_MODE_FULLSCREEN)
            val bundle = opts.toBundle()
            val startMethod = cachedStartActivityFromRecentsMethod ?: atm.javaClass.methods.firstOrNull {
                it.name == "startActivityFromRecents" &&
                    it.parameterCount == 2 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    it.parameterTypes[1] == Bundle::class.java
            }?.also { cachedStartActivityFromRecentsMethod = it }
                ?: throw NoSuchMethodException("IActivityTaskManager.startActivityFromRecents(int, Bundle)")
            val result = (startMethod.invoke(atm, taskId, bundle) as? Int) ?: -1
            log("IActivityTaskManager.startActivityFromRecents($taskId, fullscreen) -> $result")
            result >= 0
        }.getOrElse {
            val cause = it.cause ?: it
            log("expandTaskToFullscreen fallback($taskId) failed: ${cause.javaClass.simpleName}: ${cause.message}")
            false
        }
    }

    fun closeTask(taskId: Int, log: (String) -> Unit): Boolean {
        if (taskId <= 0) return false
        val atm = ensureInitialized(log)
        if (atm != null) {
            val atmResult = invokeRemoveTask(atm, taskId, isAtm = true, "IActivityTaskManager", log)
            if (atmResult == true) return true
        }
        val am = amProxy
        if (am != null) {
            val amResult = invokeRemoveTask(am, taskId, isAtm = false, "IActivityManager", log)
            if (amResult == true) return true
        }
        return false
    }

    fun moveTaskToBack(taskId: Int, log: (String) -> Unit): Boolean {
        if (taskId <= 0) return false
        ensureInitialized(log)
        val am = amProxy ?: run {
            log("IActivityManager proxy is null for moveTaskToBack($taskId)")
            return false
        }
        return runCatching {
            val method = cachedAmMoveTaskToBackMethod ?: am.javaClass.methods.firstOrNull {
                it.name == "moveTaskToBack" &&
                    it.parameterCount == 2 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }?.also { cachedAmMoveTaskToBackMethod = it }
                ?: throw NoSuchMethodException("IActivityManager.moveTaskToBack(int, boolean)")

            val moved = (method.invoke(am, taskId, true) as? Boolean) ?: false
            log("IActivityManager.moveTaskToBack($taskId, true) -> $moved")
            moved
        }.getOrElse {
            val cause = it.cause ?: it
            log("IActivityManager.moveTaskToBack($taskId) failed: ${cause.javaClass.simpleName}: ${cause.message}")
            false
        }
    }

    fun minimizeTaskToBubble(taskId: Int, log: (String) -> Unit): Boolean {
        if (taskId <= 0) return false
        val binder = getMultiTaskingBinder(log) ?: return false
        return runCatching {
            val method = cachedMinimizeTaskMethod ?: binder.javaClass.methods.firstOrNull {
                it.name == "minimizeTaskById" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType
            }?.also { cachedMinimizeTaskMethod = it }
                ?: throw NoSuchMethodException("IMultiTaskingBinder.minimizeTaskById(int)")

            val minimized = (method.invoke(binder, taskId) as? Boolean) ?: false
            log("IMultiTaskingBinder.minimizeTaskById($taskId) -> $minimized")
            minimized
        }.getOrElse {
            val cause = it.cause ?: it
            log("IMultiTaskingBinder.minimizeTaskById($taskId) failed: ${cause.javaClass.simpleName}: ${cause.message}")
            false
        }
    }

    private fun getMultiTaskingBinder(log: (String) -> Unit): Any? {
        cachedMultiTaskingBinder?.let { return it }
        val atm = ensureInitialized(log) ?: return null
        return runCatching {
            val method = cachedGetMultiTaskingBinderMethod ?: atm.javaClass.methods.firstOrNull {
                it.name == "getMultiTaskingBinder" && it.parameterCount == 0
            }?.also { cachedGetMultiTaskingBinderMethod = it }
                ?: throw NoSuchMethodException("IActivityTaskManager.getMultiTaskingBinder()")
            val binder = method.invoke(atm)
            if (binder != null) {
                cachedMultiTaskingBinder = binder
            } else {
                log("IActivityTaskManager.getMultiTaskingBinder() returned null")
            }
            binder
        }.getOrElse {
            val cause = it.cause ?: it
            log("getMultiTaskingBinder failed: ${cause.javaClass.simpleName}: ${cause.message}")
            null
        }
    }

    private fun queryInDesktopWindowing(log: (String) -> Unit): String {
        val binder = getMultiTaskingBinder(log) ?: return "unavailable"
        return runCatching {
            val method = cachedInDesktopWindowingMethod ?: binder.javaClass.methods.firstOrNull {
                it.name == "inDesktopWindowing" && it.parameterCount == 0
            }?.also { cachedInDesktopWindowingMethod = it }
                ?: return "unsupported"
            ((method.invoke(binder) as? Boolean) ?: false).toString()
        }.getOrElse {
            "error:${(it.cause ?: it).javaClass.simpleName}"
        }
    }

    private fun invokeRemoveTask(
        proxy: Any,
        taskId: Int,
        isAtm: Boolean,
        label: String,
        log: (String) -> Unit
    ): Boolean? {
        return runCatching {
            val cached = if (isAtm) cachedAtmRemoveTaskMethod else cachedAmRemoveTaskMethod
            val method = cached ?: proxy.javaClass.methods.firstOrNull {
                it.name == "removeTask" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType
            }?.also { resolved ->
                if (isAtm) cachedAtmRemoveTaskMethod = resolved else cachedAmRemoveTaskMethod = resolved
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
        var externalDisplayTasks = 0
        rawList.forEachIndexed { idx, obj ->
            val snap = obj?.let { extractSnapshotFull(it, idx, log) }
            if (snap != null) {
                if (snap.displayId != 0) externalDisplayTasks++
                sb.appendLine(
                    "[$idx] taskId=${snap.taskId} mode=${snap.windowingMode} vis=${snap.visible} " +
                        "visReq=${snap.visibleRequested} focus=${snap.focused} disp=${snap.displayId} pkg=${snap.packageName} " +
                        "bounds=[${snap.bounds.left},${snap.bounds.top},${snap.bounds.right},${snap.bounds.bottom}] " +
                        "rootBounds=[${snap.rootBounds.left},${snap.rootBounds.top},${snap.rootBounds.right},${snap.rootBounds.bottom}] " +
                        "children=${snap.childTaskIds.contentToString()}"
                )
            }
        }
        sb.appendLine(
            "multiDisplay: inDesktopWindowing=${queryInDesktopWindowing(log)}, externalDisplayTasks=$externalDisplayTasks"
        )
        return sb.toString().trimEnd()
    }

    private fun getTaskFieldCache(cls: Class<*>): TaskFieldCache {
        return taskFieldCache[cls] ?: TaskFieldCache(cls).also { taskFieldCache[cls] = it }
    }

    private fun Rect.toPixelRect(): PixelRect = PixelRect(left, top, right, bottom)

    companion object {
        private const val WINDOWING_MODE_FULLSCREEN = 1
        private const val WINDOWING_MODE_MULTI_WINDOW = 6
        internal const val DISMISS_ACTION_MOVE_TO_BACK = 1
        internal const val DISMISS_ACTION_MINIMIZE_BUBBLE = 2
        internal const val DISMISS_ACTION_EXPAND_FULLSCREEN = 3
        private const val LAUNCHER_SAMSUNG_PKG = "com.sec.android.app.launcher"
        private const val LAUNCHER_AOSP_PKG = "com.android.launcher"
        private val EMPTY_INT_ARRAY = IntArray(0)

        internal fun resolveFallbackScreenWidth(
            fullscreenMaxW: Int,
            anyVisibleMaxW: Int,
            splitUnionRight: Int,
            displayLogicalWidth: Int = 0
        ): Int {
            return when {
                fullscreenMaxW > 0 -> fullscreenMaxW
                anyVisibleMaxW > 0 -> anyVisibleMaxW
                splitUnionRight > 0 -> splitUnionRight
                displayLogicalWidth > 0 -> displayLogicalWidth
                else -> 0
            }
        }

        internal fun applyFallbackScreenWidth(
            snapshots: List<RawTaskSnapshot>,
            fallbackScreenW: Int
        ): List<RawTaskSnapshot> {
            if (fallbackScreenW <= 0) return snapshots
            var changed = false
            val mapped = snapshots.map { snap ->
                val needsFallback = snap.screenWidth <= 0 ||
                    (fallbackScreenW > snap.screenWidth && snap.screenWidth == snap.effectiveBounds.width)
                if (needsFallback) {
                    changed = true
                    snap.copy(screenWidth = fallbackScreenW)
                } else {
                    snap
                }
            }
            return if (changed) mapped else snapshots
        }
    }
}
