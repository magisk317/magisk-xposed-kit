package io.github.magisk317.xposed

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Source-text guards for [BaseLibXposedEntry]'s hot-reload wiring.
 *
 * These assertions live in the kit (rather than as behaviour tests) because the
 * wiring depends on exact libxposed parameter interplay that the JVM test doubles
 * cannot exercise end to end: a refactor that drops a step - restoring saved
 * instance state before re-hooking, aborting on fatal phases, resolving hook
 * classloaders from the declaring class - keeps compiling and stays invisible to
 * the runtime tests, but silently breaks hot reload on device.
 *
 * The guards were written in MiPush's MipushManifestContractTest and XSC's
 * LibXposedEntryContractTest while this repository was a gitlink there; Wave 1
 * of the artifact-first rollout moved them here, next to the source they pin.
 * XSC's superset assertions (dispatch phases, parcelable-only state payload)
 * are folded in below.
 */
class BaseLibXposedEntryHotReloadTest {

    @Test
    fun `base entry hot reload wiring keeps its required steps`() {
        val source = File("src/main/java/io/github/magisk317/xposed/BaseLibXposedEntry.kt")
        assertTrue(source.isFile, "expected kit source at $source (test workingDir must be the module dir)")
        val baseEntrySource = source.readText()
        assertTrue("HotReloadingParam" in baseEntrySource)
        assertTrue("HotReloadedParam" in baseEntrySource)
        assertTrue("param.setSavedInstanceState(createHotReloadState())" in baseEntrySource)
        assertTrue("cleanupForHotReload()" in baseEntrySource)
        assertTrue("putStringArrayList(STATE_LOADED_PACKAGES" in baseEntrySource)
        assertTrue("val oldHookHandles = param.oldHookHandles" in baseEntrySource)
        assertTrue("hookApi.beginHotReload(oldHookHandles)" in baseEntrySource)
        assertTrue("restoreHotReloadState(param.savedInstanceState, oldHookHandles)" in baseEntrySource)
        assertTrue("resolveCurrentProcessTargets(param, oldHookHandles)" in baseEntrySource)
        assertTrue("handle.executable.declaringClass.classLoader" in baseEntrySource)
        assertTrue("canLoadSystemServerHooks" in baseEntrySource)
        assertTrue("SYSTEM_SERVER_SENTINEL_CLASSES" in baseEntrySource)
        assertTrue("hookApi.finishHotReload()" in baseEntrySource)
        assertTrue("hookApi.abortHotReload()" in baseEntrySource)
        assertTrue("packages[packageName] as? WeakReference<*>" in baseEntrySource)
        assertTrue("com.google.android.apps.messaging" in baseEntrySource)
        assertTrue("dispatchCurrentLoadedTargets(param, phase = \"moduleLoadedCurrentProcess\")" in baseEntrySource)
        assertTrue("phase = \"hotReload\"" in baseEntrySource)
        assertTrue("fun resolveCurrentLoadedTargets(param: ModuleLoadedParam)" in baseEntrySource)
        assertTrue("putString(STATE_PROCESS_NAME" in baseEntrySource)
        assertTrue("dispatchCurrentLoadedTargets(param, phase = \"packageReady\")" in baseEntrySource
            || "packageReady" in baseEntrySource)
        assertFalse("setSavedInstanceState(Pair(" in baseEntrySource)
        assertFalse("HashMap(loadedPackages)" in baseEntrySource)
        assertFalse("savedInstanceState as? Pair" in baseEntrySource)
        assertFalse("?.get() ?: loadedApkRef" in baseEntrySource)
        assertFalse(
            "return resolveContextClassLoader()\n    }\n\n    private fun resolveContextClassLoader" in baseEntrySource,
        )
        // XSC's guard additionally pins the hot-reload state payload to parcelable-only data.
        val hotReloadFun = baseEntrySource.substringAfter("fun createHotReloadState()").substringBefore("\n    private fun ")
        assertFalse("ClassLoader)" in hotReloadFun)
    }
}
