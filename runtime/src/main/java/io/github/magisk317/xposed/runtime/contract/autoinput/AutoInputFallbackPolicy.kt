package io.github.magisk317.xposed.runtime.contract.autoinput

import java.util.Locale

object AutoInputFallbackPolicy {
    fun shouldRetryAccessibilityResult(
        success: Boolean,
        reason: String,
        windowPackage: String,
        modulePackage: String,
        homePackages: Set<String> = emptySet(),
    ): Boolean {
        if (success) return false
        return when (reason) {
            "no_active_window" -> true
            "no_editable_node" -> isFallbackUnsafeWindow(
                windowPackage = windowPackage,
                modulePackage = modulePackage,
                homePackages = homePackages,
            )
            else -> false
        }
    }

    fun shouldSkipFallbackAfterAccessibility(
        success: Boolean,
        reason: String,
        windowPackage: String,
        modulePackage: String,
        homePackages: Set<String> = emptySet(),
    ): Boolean {
        if (success) return true
        return when (reason) {
            "no_active_window" -> true
            "no_editable_node" -> isFallbackUnsafeWindow(
                windowPackage = windowPackage,
                modulePackage = modulePackage,
                homePackages = homePackages,
            )
            else -> false
        }
    }

    fun <T> runWithRetries(
        maxAttempts: Int,
        delayMs: Long,
        perform: (attemptIndex: Int) -> T,
        shouldRetry: (T) -> Boolean,
        sleeper: (Long) -> Unit,
    ): T {
        require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
        var lastResult = perform(0)
        for (attempt in 1 until maxAttempts) {
            if (!shouldRetry(lastResult)) {
                return lastResult
            }
            sleeper(delayMs)
            lastResult = perform(attempt)
        }
        return lastResult
    }

    /**
     * Gates the system-level key injection, which hands raw key events to
     * whichever window owns input focus. Launchers and the system shell do not
     * put those digits into a code field: MIUI's launcher for example opens its
     * global search with the verification code as the query, which the user
     * experiences as "the desktop randomly started searching".
     *
     * Unknown focus stays fail-open. Those windows are only a subset of what
     * can be focused, and refusing to inject on a guess would drop real codes.
     */
    fun shouldSkipSystemKeyInjection(
        focusedPackage: String?,
        homePackages: Set<String> = emptySet(),
    ): Boolean {
        val normalizedWindow = focusedPackage?.trim()?.lowercase(Locale.ROOT)
        if (normalizedWindow.isNullOrBlank()) return false
        return isHomeOrSystemShellWindow(normalizedWindow, homePackages)
    }

    /**
     * Windows that auto-input may not go hunting through for editable nodes.
     *
     * A launcher tree contains its search field, so "find something editable and
     * set the code on it" lands the code in the desktop search box. The
     * accessibility path may still fill a node the user focused itself, which is
     * what this predicate gates - unlike [shouldSkipSystemKeyInjection] an
     * unknown window counts as unsafe here, because searching an unidentified
     * window is the same guess the predicate exists to prevent.
     */
    fun isUnsafeAutoInputWindow(
        windowPackage: String,
        homePackages: Set<String> = emptySet(),
    ): Boolean {
        val normalizedWindow = windowPackage.trim().lowercase(Locale.ROOT)
        if (normalizedWindow.isBlank()) return true
        return isHomeOrSystemShellWindow(normalizedWindow, homePackages)
    }

    private fun isFallbackUnsafeWindow(
        windowPackage: String,
        modulePackage: String,
        homePackages: Set<String>,
    ): Boolean {
        return isUnsafeAutoInputWindow(windowPackage = windowPackage, homePackages = homePackages)
    }

    /**
     * [normalizedWindow] must already be trimmed and lower-cased. [homePackages]
     * comes from a live `CATEGORY_HOME` query, so third-party launchers are
     * covered by identity; the name markers only back it up for OEM shells that
     * answer focus under a helper package the home query does not list.
     */
    private fun isHomeOrSystemShellWindow(
        normalizedWindow: String,
        homePackages: Set<String>,
    ): Boolean {
        if (normalizedWindow in NON_INJECTABLE_SHELL_PACKAGES) return true
        if (homePackages.any { it.trim().lowercase(Locale.ROOT) == normalizedWindow }) return true
        return looksLikeShellPackageName(normalizedWindow)
    }

    private val NON_INJECTABLE_SHELL_PACKAGES = setOf(
        "android",
        "com.android.systemui",
    )

    /**
     * Name-marker backup for OEM shells that answer focus under a helper package
     * the `CATEGORY_HOME` query does not list.
     *
     * Matching is anchored on package name segments on purpose. A plain substring
     * test flags legitimate input targets whose names merely end in "home" -
     * `com.xiaomi.smarthome` is the Mi Home app and
     * `io.homeassistant.companion.android` is Home Assistant - and refusing those
     * windows drops codes a real input field would have accepted. Requiring the
     * whole "home" segment keeps the launchers
     * (`com.miui.home`, `com.huawei.android.launcher`) while letting those apps
     * through.
     */
    private fun looksLikeShellPackageName(normalizedWindow: String): Boolean {
        val segments = normalizedWindow.split('.')
        return segments.any { segment ->
            segment == HOME_SEGMENT || segment.contains(LAUNCHER_SEGMENT_MARKER)
        }
    }

    private const val HOME_SEGMENT = "home"
    private const val LAUNCHER_SEGMENT_MARKER = "launcher"
}
