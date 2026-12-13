package io.github.magisk317.xposed.install

/**
 * How an APK reaches the device, in the order the coordinator tries them.
 *
 * The order is deliberate and is the whole point of this module:
 *
 * 1. [THIRD_PARTY] — a non-system installer that holds root/Shizuku commits the
 *    install itself. The system confirmation surface is never shown, so a vendor
 *    skin's install guard (MIUI/HyperOS counts installs per requesting package
 *    and interposes a risk check) is never consulted, and a debug build's
 *    `testOnly` flag is accepted because the installer passes `-t`.
 * 2. [ROOT] — the same properties without depending on a foreign app.
 * 3. [SESSION] — the platform `PackageInstaller` session, with the flags that at
 *    least keep `testOnly` and version downgrades from failing outright. The
 *    confirmation UI is unavoidable here.
 */
enum class InstallStrategy { THIRD_PARTY, ROOT, SESSION }

/** Order and availability knobs for [ApkInstallCoordinator]. */
data class InstallPolicy(
    val allowThirdPartyInstaller: Boolean = true,
    val allowRoot: Boolean = true,
    val allowSessionFallback: Boolean = true,
    /**
     * Tried in order when several third-party installers are present. Anything
     * not listed still qualifies, after these.
     */
    val preferredInstallerPackages: List<String> = DEFAULT_PREFERRED_INSTALLERS,
    /**
     * Ask the third-party installer to hand its outcome back through
     * `Activity.RESULT_*` (InstallerX honours `Intent.EXTRA_RETURN_RESULT`).
     * Only meaningful for callers that start the intent from an Activity and
     * read the result; [ApkInstallCoordinator.install] ignores it.
     */
    val requestInstallerResult: Boolean = false,
) {
    companion object {
        /**
         * InstallerX first: it is the installer these builds are validated
         * against. Nothing else is hard-coded, because a fork would be listed
         * here by package name and that is a maintenance trap; unknown
         * third-party installers still qualify through discovery.
         */
        val DEFAULT_PREFERRED_INSTALLERS = listOf(
            "com.rosan.installer.x.revived",
            "com.rosan.installer.x",
        )
    }
}

/** Terminal outcome of one install attempt. */
sealed interface ApkInstallOutcome {

    /** The package is installed (root or session strategy confirmed it). */
    data class Installed(val strategy: InstallStrategy) : ApkInstallOutcome

    /**
     * A third-party installer accepted the APK and owns the rest. The outcome
     * cannot be observed from this process, so the caller must re-probe its own
     * state when it next resumes.
     */
    data class HandedOff(
        val installerPackage: String,
        val installerLabel: String,
    ) : ApkInstallOutcome

    data class Failed(
        val strategy: InstallStrategy,
        val message: String,
    ) : ApkInstallOutcome
}