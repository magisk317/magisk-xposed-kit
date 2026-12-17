package io.github.magisk317.xposed.capability.system

import io.github.magisk317.xposed.runtime.contract.autoinput.AutoInputFallbackPolicy
import io.github.magisk317.xposed.runtime.contract.autoinput.AutoInputResultBroadcastContract

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AutoInputFallbackPolicyTest {

    @Test
    fun shouldSkipFallbackAfterAccessibility_skipsUnsafeWindows() {
        assertFalse(
            AutoInputFallbackPolicy.shouldSkipFallbackAfterAccessibility(
                success = false,
                reason = "no_editable_node",
                windowPackage = "io.github.magisk317.xinyi.relay",
                modulePackage = "io.github.magisk317.xinyi.relay",
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipFallbackAfterAccessibility(
                success = false,
                reason = "no_editable_node",
                windowPackage = "com.miui.home",
                modulePackage = "io.github.magisk317.xinyi.relay",
                homePackages = setOf("com.miui.home"),
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipFallbackAfterAccessibility(
                success = false,
                reason = "no_active_window",
                windowPackage = "",
                modulePackage = "io.github.magisk317.xinyi.relay",
            ),
        )
    }

    @Test
    fun shouldSkipFallbackAfterAccessibility_keepsAppFallbackForThirdPartyWindow() {
        assertFalse(
            AutoInputFallbackPolicy.shouldSkipFallbackAfterAccessibility(
                success = false,
                reason = "no_editable_node",
                windowPackage = "com.larus.nova",
                modulePackage = "io.github.magisk317.xinyi.relay",
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipFallbackAfterAccessibility(
                success = false,
                reason = "no_editable_node",
                windowPackage = "com.larus.nova",
                modulePackage = "io.github.magisk317.xinyi.relay",
                homePackages = setOf("com.larus.nova"),
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipFallbackAfterAccessibility(
                success = true,
                reason = "ok",
                windowPackage = "com.larus.nova",
                modulePackage = "io.github.magisk317.xinyi.relay",
            ),
        )
    }

    @Test
    fun runWithRetries_retriesLauncherUntilTargetWindowAppears() {
        data class Attempt(
            val success: Boolean,
            val reason: String,
            val windowPackage: String,
        )
        val attempts = listOf(
            Attempt(success = false, reason = "no_editable_node", windowPackage = "com.larus.nova"),
            Attempt(success = true, reason = "ok", windowPackage = "com.target.app"),
        )
        var invocation = 0

        val result = AutoInputFallbackPolicy.runWithRetries(
            maxAttempts = 3,
            delayMs = 1L,
            perform = { attempts[invocation++] },
            shouldRetry = { attempt ->
                AutoInputFallbackPolicy.shouldRetryAccessibilityResult(
                    success = attempt.success,
                    reason = attempt.reason,
                    windowPackage = attempt.windowPackage,
                    modulePackage = "io.github.magisk317.xinyi.relay",
                    homePackages = setOf("com.larus.nova"),
                )
            },
            sleeper = {},
        )

        assertTrue(result.success)
        assertEquals(2, invocation)
    }

    @Test
    fun normalizeIpcToken_trimsAndDropsBlankValues() {
        assertEquals("token", SystemInputInjectorHook.normalizeIpcToken(" token "))
        assertEquals(null, SystemInputInjectorHook.normalizeIpcToken(""))
        assertEquals(null, SystemInputInjectorHook.normalizeIpcToken("   "))
        assertEquals(null, SystemInputInjectorHook.normalizeIpcToken(null))
    }

    @Test
    fun shouldSkipSystemKeyInjection_refusesLauncherAndSystemShellWindows() {
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "com.miui.home",
                homePackages = setOf("com.miui.home"),
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "com.google.android.apps.nexuslauncher",
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "com.android.systemui",
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "  com.third.party.Launcher  ",
            ),
        )
    }

    @Test
    fun shouldSkipSystemKeyInjection_keepsInjectingIntoAppWindows() {
        assertFalse(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "com.larus.nova",
                homePackages = setOf("com.miui.home"),
            ),
        )
        assertFalse(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "io.github.magisk317.xinyi.relay",
            ),
        )
    }

    @Test
    fun shouldSkipSystemKeyInjection_staysFailOpenWhenFocusUnknown() {
        assertFalse(AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(focusedPackage = null))
        assertFalse(AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(focusedPackage = ""))
        assertFalse(AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(focusedPackage = "   "))
    }

    @Test
    fun isUnsafeAutoInputWindow_blocksEditableNodeHuntingOnShellWindows() {
        assertTrue(
            AutoInputFallbackPolicy.isUnsafeAutoInputWindow(
                windowPackage = "com.miui.home",
                homePackages = setOf("com.miui.home"),
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.isUnsafeAutoInputWindow(
                windowPackage = "app.lawnchair",
                homePackages = setOf("app.lawnchair"),
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.isUnsafeAutoInputWindow(windowPackage = "com.android.systemui"),
        )
        // An unidentified window is not a licence to search for editable nodes.
        assertTrue(AutoInputFallbackPolicy.isUnsafeAutoInputWindow(windowPackage = "   "))
    }

    @Test
    fun isUnsafeAutoInputWindow_allowsEditableNodeHuntingOnAppWindows() {
        assertFalse(
            AutoInputFallbackPolicy.isUnsafeAutoInputWindow(
                windowPackage = "com.larus.nova",
                homePackages = setOf("com.miui.home"),
            ),
        )
        assertFalse(
            AutoInputFallbackPolicy.isUnsafeAutoInputWindow(
                windowPackage = "com.ss.android.ugc.aweme",
            ),
        )
    }

    @Test
    fun isIntentionalSkipReason_classifiesOnlyDeliberateSkips() {
        assertTrue(
            AutoInputResultBroadcastContract.isIntentionalSkipReason(
                AutoInputResultBroadcastContract.REASON_NO_INJECTABLE_WINDOW,
            ),
        )
        assertFalse(AutoInputResultBroadcastContract.isIntentionalSkipReason("inject_failed"))
        assertFalse(AutoInputResultBroadcastContract.isIntentionalSkipReason("enter_failed"))
        assertFalse(AutoInputResultBroadcastContract.isIntentionalSkipReason(null))
    }

    @Test
    fun intentionalSkipReason_keepsTheValueStoredByTheFailureQueries() {
        // The reason lands in auto_input_event.fail_reason and old rows are never
        // rewritten, so both products' countFailed queries exclude exactly this
        // literal. Renaming it would silently start counting past refusals as
        // failures, so the value and the derived SQL fragment are pinned here.
        assertEquals("no_injectable_window", AutoInputResultBroadcastContract.REASON_NO_INJECTABLE_WINDOW)
        assertEquals(
            " AND (fail_reason IS NULL OR fail_reason <> 'no_injectable_window')",
            AutoInputResultBroadcastContract.EXCLUDE_INTENTIONAL_REFUSALS_SQL,
        )
    }

    @Test
    fun shellIdentity_letsAppsWhoseNamesMerelyEndInHomeThrough() {
        // A substring match on "home" used to refuse these: Mi Home and Home
        // Assistant are ordinary input targets, and a refused window means the
        // user has to type the code themselves.
        assertFalse(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "com.xiaomi.smarthome",
            ),
        )
        assertFalse(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "io.homeassistant.companion.android",
            ),
        )
        assertFalse(
            AutoInputFallbackPolicy.isUnsafeAutoInputWindow(
                windowPackage = "com.xiaomi.smarthome",
                homePackages = setOf("com.miui.home"),
            ),
        )
        assertFalse(
            AutoInputFallbackPolicy.isUnsafeAutoInputWindow(
                windowPackage = "io.homeassistant.companion.android",
            ),
        )
    }

    @Test
    fun shellIdentity_backsUpOemShellHelpersByNameWhenHomeQueryIsSilent() {
        // The name backup still has to catch shells the CATEGORY_HOME query does
        // not report, which is why it exists at all.
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "com.huawei.android.launcher",
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.shouldSkipSystemKeyInjection(
                focusedPackage = "com.miui.home",
            ),
        )
        assertTrue(
            AutoInputFallbackPolicy.isUnsafeAutoInputWindow(
                windowPackage = "com.hihonor.android.launcher",
            ),
        )
    }

    @Test
    fun shouldAllowAutoInputSenderUid_allowsScopedSmsPackages() {
        assertTrue(
            SystemInputInjectorHook.shouldAllowAutoInputSenderUid(
                sendingUid = 10148,
                systemContextUid = 1000,
                senderPackages = listOf("com.android.mms"),
                modulePackageName = "com.github.tianma8023.xposed.smscode",
            ),
        )
        assertTrue(
            SystemInputInjectorHook.shouldAllowAutoInputSenderUid(
                sendingUid = 10149,
                systemContextUid = 1000,
                senderPackages = listOf("com.xiaomi.phone"),
                modulePackageName = "com.github.tianma8023.xposed.smscode",
            ),
        )
        assertTrue(
            SystemInputInjectorHook.shouldAllowAutoInputSenderUid(
                sendingUid = 10150,
                systemContextUid = 1000,
                senderPackages = listOf("com.google.android.apps.messaging"),
                modulePackageName = "com.github.tianma8023.xposed.smscode",
            ),
        )
        assertTrue(
            SystemInputInjectorHook.shouldAllowAutoInputSenderUid(
                sendingUid = 10151,
                systemContextUid = 1000,
                senderPackages = listOf("com.github.tianma8023.xposed.smscode"),
                modulePackageName = "com.github.tianma8023.xposed.smscode",
            ),
        )
    }

    @Test
    fun shouldAllowAutoInputSenderUid_rejectsUnscopedPackages() {
        assertFalse(
            SystemInputInjectorHook.shouldAllowAutoInputSenderUid(
                sendingUid = 10148,
                systemContextUid = 1000,
                senderPackages = listOf("com.example.untrusted"),
                modulePackageName = "com.github.tianma8023.xposed.smscode",
            ),
        )
    }
}
