package io.github.magisk317.xposed.install

import android.content.Context
import android.content.Intent
import java.io.File

/**
 * Installs an APK with the strategy order the caller asked for: a third-party
 * installer that holds root/Shizuku first, `pm install` as root second, the
 * platform session only as a last resort.
 *
 * Why the order is not cosmetic:
 *
 * - Both preferred strategies commit the install under someone else's identity,
 *   so the vendor install guard's per-source "frequent installs" check never
 *   triggers, and both pass `-t`, so `testOnly` CI builds install.
 * - The session strategy is owned by this app. Its confirmation dialog and its
 *   risk check are unavoidable there, and a debug build still fails unless the
 *   session allows test packages. It exists so the feature degrades instead of
 *   hard-failing.
 *
 * Callers that can start an intent for result should use [handOffIntent] and
 * read `Activity.RESULT_*` — InstallerX reports the real install outcome that
 * way, which is the only way to know the handoff actually succeeded.
 */
class ApkInstallCoordinator(
    context: Context,
    val policy: InstallPolicy = InstallPolicy(),
) {

    private val appContext: Context = context.applicationContext
    private val thirdParty = ThirdPartyInstaller(appContext, policy)
    private val root = RootApkInstaller(appContext)
    private val session = SessionApkInstaller(appContext)

    fun thirdPartyTarget(): ThirdPartyInstaller.Target? = thirdParty.resolve()

    fun isRootAvailable(): Boolean = policy.allowRoot && root.isAvailable()

    fun availableStrategies(): List<InstallStrategy> = buildList {
        if (policy.allowThirdPartyInstaller && thirdParty.resolve() != null) add(InstallStrategy.THIRD_PARTY)
        if (isRootAvailable()) add(InstallStrategy.ROOT)
        if (policy.allowSessionFallback) add(InstallStrategy.SESSION)
    }

    /**
     * True when the install can complete without the user changing anything in
     * system settings — i.e. a third-party installer or root is present. UI uses
     * this to decide between "install now" and "open the setup guide".
     */
    fun canInstallWithoutSettings(): Boolean =
        (policy.allowThirdPartyInstaller && thirdParty.resolve() != null) || isRootAvailable()

    suspend fun install(apk: File): ApkInstallOutcome {
        if (policy.allowThirdPartyInstaller) {
            val target = thirdParty.resolve()
            if (target != null) {
                val outcome = runCatching {
                    appContext.startActivity(thirdParty.handOffIntent(apk, target))
                }
                if (outcome.isSuccess) {
                    return ApkInstallOutcome.HandedOff(target.packageName, target.label)
                }
            }
        }

        if (isRootAvailable()) {
            val result = root.install(apk)
            if (result is ApkInstallOutcome.Installed) return result
            if (!policy.allowSessionFallback) return result
        }

        return if (policy.allowSessionFallback) {
            session.install(apk)
        } else {
            ApkInstallOutcome.Failed(InstallStrategy.SESSION, "no install strategy available")
        }
    }

    /**
     * Root strategy on its own, for callers that have their own session
     * fallback and only want this module's `pm install` path. Null when root is
     * unavailable or disabled by [policy].
     */
    suspend fun installAsRoot(apk: File): ApkInstallOutcome? =
        if (isRootAvailable()) root.install(apk) else null

    /**
     * The handoff intent for callers that start it for result. Returns null when
     * no third-party installer exists.
     */
    fun handOffIntent(apk: File): Intent? {
        val target = thirdParty.resolve() ?: return null
        return thirdParty.handOffIntent(apk, target)
    }
}