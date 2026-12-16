package io.github.magisk317.xposed.capability.helper

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import io.github.magisk317.xposed.logging.XLog

/**
 * Resolves the context that belongs to the process currently making an IPC call.
 *
 * Provider authorities identify the module, but Binder still validates the calling package
 * carried by [Context.getContentResolver] against the caller UID. Creating a package context for
 * the module inside phone/MMS/system_server therefore produces an impossible identity pair
 * (`android` or module package + phone UID). Provider clients must use this resolver, while code
 * that actually needs module resources keeps using [ModuleContextResolver].
 */
object ProcessContextResolver {
    @Volatile
    private var reflected: Context? = null

    fun resolve(fallback: Context? = null): Context? {
        // Keep the supplied package context: ContentResolver uses its attribution package when it
        // validates the IPC caller UID. `applicationContext` can collapse a phone/MMS package
        // context back to the `android` system context and recreate the exact mismatch we avoid.
        fallback?.let { return it }
        reflected?.let { return it }
        val resolved = resolveCurrentApplication() ?: resolveSystemContext() ?: return null
        return resolved.also { reflected = it }
    }

    fun resolveForPackage(
        packageName: String,
        fallback: Context? = null,
        requireAttributionPackage: Boolean = true,
    ): Context? {
        val base = resolve(fallback) ?: return null
        if (packageName.isBlank() ||
            (base.packageName == packageName &&
                (!requireAttributionPackage || attributionPackage(base) == packageName))
        ) {
            return base
        }

        val packageContext = attempt("create_package_context", packageName) {
            base.createPackageContext(packageName, Context.CONTEXT_IGNORE_SECURITY)
        }
        packageContext?.takeIf { isUsableForPackage(it, packageName, requireAttributionPackage) }?.let {
            return it
        }

        // Keep code loading opt-in. The hidden ContextImpl paths enter LoadedApk class loading
        // while a package can still be initializing, which is fragile with Xposed classloader
        // hooks. They remain diagnostic fallbacks for ROMs where createPackageContext cannot
        // produce a module resource context.
        val applicationContext = attempt("create_application_context", packageName) {
            val applicationInfo = base.packageManager.getApplicationInfo(packageName, 0)
            val method = Context::class.java.getDeclaredMethod(
                "createApplicationContext",
                ApplicationInfo::class.java,
                Int::class.javaPrimitiveType,
            ).apply {
                isAccessible = true
            }
            method.invoke(base, applicationInfo, Context.CONTEXT_IGNORE_SECURITY) as? Context
        }
        applicationContext?.takeIf { isUsableForPackage(it, packageName, requireAttributionPackage) }?.let {
            return it
        }

        return createAppContextWithAttribution(packageName)?.takeIf {
            isUsableForPackage(it, packageName, requireAttributionPackage)
        }
            ?: packageContext?.takeIf { isUsableForPackage(it, packageName, requireAttributionPackage) }
            ?: applicationContext?.takeIf { isUsableForPackage(it, packageName, requireAttributionPackage) }
            ?: base.takeIf { isUsableForPackage(it, packageName, requireAttributionPackage) }
    }

    /**
     * Android 17's ContextImpl#createPackageContext inherits the container's mOpPackageName, so a
     * phone package context created from the system context still reports `android` to
     * ContentResolver. ContextImpl#createAppContext has an explicit op-package parameter and is the
     * framework's own path for constructing an app attribution source.
     */
    private fun createAppContextWithAttribution(packageName: String): Context? = attempt(
        "create_attributed_context",
        packageName,
    ) {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val activityThread = activityThreadClass.getDeclaredMethod("currentActivityThread").apply {
            isAccessible = true
        }.invoke(null) ?: return@attempt null
        val compatibilityInfoClass = Class.forName("android.content.res.CompatibilityInfo")
        val compatibilityInfo = compatibilityInfoClass.getDeclaredField("DEFAULT_COMPATIBILITY_INFO").apply {
            isAccessible = true
        }.get(null)
        val loadedApkClass = Class.forName("android.app.LoadedApk")
        val loadedApk = activityThreadClass.getDeclaredMethod(
            "getPackageInfo",
            String::class.java,
            compatibilityInfoClass,
            Int::class.javaPrimitiveType,
        ).apply {
            isAccessible = true
        }.invoke(
            activityThread,
            packageName,
            compatibilityInfo,
            Context.CONTEXT_IGNORE_SECURITY,
        ) ?: return@attempt null
        Class.forName("android.app.ContextImpl").getDeclaredMethod(
            "createAppContext",
            activityThreadClass,
            loadedApkClass,
            String::class.java,
        ).apply {
            isAccessible = true
        }.invoke(null, activityThread, loadedApk, packageName) as? Context
    }

    /**
     * The attribution package the platform reports for a context. The op-package accessor only
     * exists on API 29 and above; on the API 28 floor the framework carries no narrower identity
     * than the package name, so that is what the attribution comparison falls back to.
     */
    private fun attributionPackage(context: Context): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) context.opPackageName else context.packageName

    private fun isUsableForPackage(
        context: Context,
        packageName: String,
        requireAttributionPackage: Boolean,
    ): Boolean {
        return context.packageName == packageName &&
            (!requireAttributionPackage || attributionPackage(context) == packageName)
    }

    private fun resolveCurrentApplication(): Context? = attempt("current_application", "<current>") {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val currentApplication = activityThreadClass.getDeclaredMethod("currentApplication")
        currentApplication.isAccessible = true
        currentApplication.invoke(null) as? Context
    }

    private fun resolveSystemContext(): Context? = attempt("system_context", "<current>") {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val currentActivityThread = activityThreadClass.getDeclaredMethod("currentActivityThread")
        currentActivityThread.isAccessible = true
        val thread = currentActivityThread.invoke(null) ?: return@attempt null
        val getSystemContext = activityThreadClass.getDeclaredMethod("getSystemContext")
        getSystemContext.isAccessible = true
        getSystemContext.invoke(thread) as? Context
    }

    private fun <T> attempt(stage: String, packageName: String, block: () -> T): T? {
        return try {
            block()
        } catch (error: ReflectiveOperationException) {
            logAttemptFailure(stage, packageName, error)
            null
        } catch (error: PackageManager.NameNotFoundException) {
            logAttemptFailure(stage, packageName, error)
            null
        } catch (error: SecurityException) {
            logAttemptFailure(stage, packageName, error)
            null
        }
    }

    private fun logAttemptFailure(stage: String, packageName: String, error: Exception) {
        XLog.e(
            message = "ProcessContextResolver failed: stage=%s package=%s error=%s message=%s",
            stage,
            packageName,
            error.javaClass.name,
            error.message ?: "<no-message>",
            error,
        )
    }
}
