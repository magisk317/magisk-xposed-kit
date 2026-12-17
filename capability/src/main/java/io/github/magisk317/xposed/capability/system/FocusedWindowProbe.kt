package io.github.magisk317.xposed.capability.system

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import io.github.magisk317.xposed.HookHelpers
import io.github.magisk317.xposed.logging.XLog
import io.github.magisk317.xposed.runNonFatalCatching
import io.github.magisk317.xposed.runNonFatalOrNull
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Answers "which package owns input focus right now" from inside system_server.
 *
 * The injection path hands raw key events to whatever window holds focus, so it
 * has to know that window before it types: a launcher turns stray digits into
 * its own search UI instead of a code field, and that is exactly what a user
 * sees as "the desktop opened global search".
 *
 * Candidates are ordered by how invasive they are. The window-manager chain is a
 * plain in-process field read — no binder round trip, no service lock. The
 * activity-manager top task is the fallback and is the only step that can wait
 * on a service lock, so it runs on a dedicated probe thread under a hard
 * deadline: this code executes on a broadcast receiver thread in system_server
 * and must never contribute to a watchdog timeout.
 *
 * An unresolved [Focus.packageName] means *unknown*, and unknown is not the same
 * as "unsafe": callers fail open and keep the historical inject-anyway
 * behaviour, because silently dropping a code is the worse failure.
 */
internal object FocusedWindowProbe {
    enum class Source {
        WINDOW_MANAGER,
        ACTIVITY_MANAGER,
        UNKNOWN,
    }

    data class Focus(val packageName: String?, val source: Source) {
        companion object {
            val UNKNOWN = Focus(packageName = null, source = Source.UNKNOWN)
        }
    }

    private const val WINDOW_MANAGER_INTERNAL_CLASS = "com.android.server.wm.WindowManagerInternal"
    private const val WINDOW_MANAGER_SERVICE_CLASS = "com.android.server.wm.WindowManagerService"
    private const val WINDOW_MANAGER_SERVICE_SIMPLE_NAME = "WindowManagerService"
    private const val LOCAL_SERVICES_CLASS = "com.android.server.LocalServices"
    private const val SERVICE_MANAGER_CLASS = "android.os.ServiceManager"
    private const val ACTIVITY_MANAGER_CLASS = "android.app.ActivityManager"
    private const val WINDOW_SERVICE = "window"
    private const val WINDOW_MANAGER_DESCRIPTOR = "android.view.IWindowManager"
    private const val TOP_TASK_LIMIT = 1
    private const val PROBE_DEADLINE_MS = 120L
    private const val FAILURE_LOG_COOLDOWN_MS = 60_000L
    private const val PROBE_THREAD_NAME = "xsmscode-focus-probe"

    private val rootContainerFields = listOf("mRoot", "mRootWindowContainer")
    private val rootContainerAccessors = listOf("getRootWindowContainer")
    private val focusedWindowAccessors = listOf("topFocusedWindow", "getTopFocusedWindow")
    private val focusedAppAccessors = listOf("getTopFocusedApp", "topFocusedApp")
    private val windowPackageAccessors = listOf("getOwningPackage")
    private val windowPackageFields = listOf("mPackageName", "mOwningPackage")
    private val activityPackageAccessors = listOf("getPackageName", "getPackage")
    private val activityPackageFields = listOf("packageName", "pkg")
    private val activityInfoFields = listOf("info", "mActivityInfo")
    // Older framework releases kept the focused activity on the window manager
    // service itself instead of answering it from the root container.
    private val focusedAppFields = listOf("mFocusedApp")
    private val taskComponentFields = listOf("topActivity", "baseActivity")
    // `getPackage` is the accessor every framework release exposes;
    // `getPackageName` is the one newer releases answer first.
    private val componentPackageAccessors = listOf("getPackageName", "getPackage")
    private val componentPackageFields = listOf("mPackage")

    @Volatile
    private var cachedWindowManagerService: Any? = null

    @Volatile
    private var probeHandler: Handler? = null

    @Volatile
    private var probeThread: HandlerThread? = null

    @Volatile
    private var lastFailureAtMs = 0L

    /** Never throws: every failure mode collapses into an unresolved [Focus.UNKNOWN]. */
    fun resolve(): Focus = resolveWindowManagerFocus() ?: resolveTopTaskFocus() ?: Focus.UNKNOWN

    fun onHotReloading() {
        cachedWindowManagerService = null
        runNonFatalCatching { probeThread?.quitSafely() }
        probeThread = null
        probeHandler = null
        lastFailureAtMs = 0L
    }

    private fun resolveWindowManagerFocus(): Focus? {
        val windowManagerService = resolveWindowManagerService()
            ?: return logUnresolved("window_manager_service_unresolved")
        val rootContainer = resolveRootContainer(windowManagerService)
            ?: return logUnresolved("window_manager_root_unresolved")
        readFocusedWindowPackage(rootContainer)?.let { return Focus(it, Source.WINDOW_MANAGER) }
        readFocusedActivityPackage(rootContainer)?.let { return Focus(it, Source.WINDOW_MANAGER) }
        readLegacyFocusedAppPackage(windowManagerService)?.let { return Focus(it, Source.WINDOW_MANAGER) }
        return logUnresolved("window_manager_focus_unreadable")
    }

    private fun resolveWindowManagerService(): Any? {
        cachedWindowManagerService?.let { return it }
        val resolved = resolveWindowManagerServiceViaLocalServices()
            ?: resolveWindowManagerServiceViaServiceManager()
            ?: return null
        cachedWindowManagerService = resolved
        return resolved
    }

    /**
     * `WindowManagerInternal` is registered in `LocalServices` by the window
     * manager's own lifecycle holder, so the service object is one hop away:
     * the holder keeps a reference to it, either as a declared field or as the
     * synthetic outer pointer of an inner class.
     */
    private fun resolveWindowManagerServiceViaLocalServices(): Any? = runNonFatalOrNull {
        val internalClass = HookHelpers.findClassIfExists(WINDOW_MANAGER_INTERNAL_CLASS, null)
            ?: return@runNonFatalOrNull null
        val localServicesClass = HookHelpers.findClassIfExists(LOCAL_SERVICES_CLASS, null)
            ?: return@runNonFatalOrNull null
        val internalService = HookHelpers.callStaticMethod(localServicesClass, "getService", internalClass)
            ?: return@runNonFatalOrNull null
        findWindowManagerServiceReference(internalService)
    }

    private fun findWindowManagerServiceReference(holder: Any): Any? {
        val field = generateSequence(holder.javaClass) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .firstOrNull { isWindowManagerService(it.type) }
            ?: return null
        return runNonFatalOrNull {
            field.isAccessible = true
            field.get(holder)
        }
    }

    private fun resolveWindowManagerServiceViaServiceManager(): Any? = runNonFatalOrNull {
        val serviceManagerClass = HookHelpers.findClassIfExists(SERVICE_MANAGER_CLASS, null)
            ?: return@runNonFatalOrNull null
        val binder = HookHelpers.callStaticMethod(serviceManagerClass, "getService", WINDOW_SERVICE)
            ?: return@runNonFatalOrNull null
        // In-process lookups hand back the local object, so the interface
        // already *is* the window manager service whenever it resolves.
        val localInterface = runNonFatalOrNull {
            HookHelpers.callMethod(binder, "queryLocalInterface", WINDOW_MANAGER_DESCRIPTOR)
        }
        (localInterface ?: binder).takeIf { isWindowManagerService(it.javaClass) }
    }

    private fun isWindowManagerService(candidate: Class<*>?): Boolean = candidate != null &&
        generateSequence(candidate) { it.superclass }.any {
            it.name == WINDOW_MANAGER_SERVICE_CLASS ||
                it.simpleName == WINDOW_MANAGER_SERVICE_SIMPLE_NAME
        }

    private fun resolveRootContainer(windowManagerService: Any): Any? {
        rootContainerFields.forEach { fieldName ->
            readField(windowManagerService, fieldName)?.let { return it }
        }
        return rootContainerAccessors.firstNotNullOfOrNull { callNoArgs(windowManagerService, it) }
    }

    private fun readFocusedWindowPackage(rootContainer: Any): String? {
        val window = focusedWindowAccessors.firstNotNullOfOrNull { callNoArgs(rootContainer, it) }
            ?: return null
        val viaAccessor = windowPackageAccessors.firstNotNullOfOrNull { callNoArgs(window, it) as? String }
        if (!viaAccessor.isNullOrBlank()) return viaAccessor
        return windowPackageFields
            .firstNotNullOfOrNull { readField(window, it) as? String }
            .orPackageName()
    }

    private fun readFocusedActivityPackage(rootContainer: Any): String? {
        return readActivityPackage(
            focusedAppAccessors.firstNotNullOfOrNull { callNoArgs(rootContainer, it) },
        )
    }

    /** Pre-Android-10 releases kept the focused activity on the service, not on the root. */
    private fun readLegacyFocusedAppPackage(windowManagerService: Any): String? {
        return readActivityPackage(
            focusedAppFields.firstNotNullOfOrNull { readField(windowManagerService, it) },
        )
    }

    private fun readActivityPackage(record: Any?): String? {
        record ?: return null
        val viaAccessor = activityPackageAccessors.firstNotNullOfOrNull { callNoArgs(record, it) as? String }
        if (!viaAccessor.isNullOrBlank()) return viaAccessor
        val viaField = activityPackageFields.firstNotNullOfOrNull { readField(record, it) as? String }
        if (!viaField.isNullOrBlank()) return viaField
        return activityInfoFields
            .firstNotNullOfOrNull { readField(record, it) }
            ?.let { info -> readField(info, "packageName") as? String }
            .orPackageName()
    }

    private fun resolveTopTaskFocus(): Focus? = runBounded { resolveTopTaskFocusDirectly() }

    private fun resolveTopTaskFocusDirectly(): Focus? = runNonFatalOrNull {
        val activityManagerClass = HookHelpers.findClassIfExists(ACTIVITY_MANAGER_CLASS, null)
            ?: return@runNonFatalOrNull null
        val activityManager = HookHelpers.callStaticMethod(activityManagerClass, "getService")
            ?: return@runNonFatalOrNull null
        val tasks = HookHelpers.callMethod(activityManager, "getTasks", TOP_TASK_LIMIT) as? List<*>
        val topTask = tasks?.firstOrNull() ?: return@runNonFatalOrNull null
        val component = taskComponentFields.firstNotNullOfOrNull { readField(topTask, it) }
            ?: return@runNonFatalOrNull null
        val packageName = componentPackageAccessors.firstNotNullOfOrNull { callNoArgs(component, it) as? String }
            ?: componentPackageFields.firstNotNullOfOrNull { readField(component, it) as? String }
        packageName.orPackageName()?.let { Focus(it, Source.ACTIVITY_MANAGER) }
    }

    /**
     * Runs [task] on the probe thread and gives up after [PROBE_DEADLINE_MS].
     * A timeout is deliberately reported as unresolved rather than retried
     * inline: the caller fails open, so a contended service lock costs one
     * skipped gate instead of a stalled system_server receiver.
     */
    private fun runBounded(task: () -> Focus?): Focus? {
        val handler = obtainProbeHandler() ?: return runNonFatalCatching(task).getOrNull()
        val finished = CountDownLatch(1)
        var outcome: Focus? = null
        val posted = handler.post {
            outcome = runNonFatalCatching(task).getOrNull()
            finished.countDown()
        }
        if (!posted) return runNonFatalCatching(task).getOrNull()
        val completed = runNonFatalOrNull {
            finished.await(PROBE_DEADLINE_MS, TimeUnit.MILLISECONDS)
        } ?: false
        if (!completed) return logUnresolved("activity_manager_probe_timeout")
        return outcome
    }

    private fun obtainProbeHandler(): Handler? {
        probeHandler?.let { return it }
        return synchronized(this) {
            probeHandler ?: runNonFatalOrNull {
                val thread = HandlerThread(PROBE_THREAD_NAME)
                thread.start()
                probeThread = thread
                Handler(thread.looper).also { probeHandler = it }
            }
        }
    }

    private fun readField(target: Any?, fieldName: String): Any? = target?.let { receiver ->
        runNonFatalOrNull { HookHelpers.getObjectField(receiver, fieldName) }
    }

    private fun callNoArgs(target: Any?, methodName: String): Any? = target?.let { receiver ->
        runNonFatalOrNull { HookHelpers.callMethod(receiver, methodName) }
    }

    private fun String?.orPackageName(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private fun logUnresolved(reason: String): Focus? {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFailureAtMs >= FAILURE_LOG_COOLDOWN_MS) {
            lastFailureAtMs = now
            XLog.w(message = "FocusedWindowProbe: focused window unresolved, reason=%s", reason)
        }
        return null
    }
}
