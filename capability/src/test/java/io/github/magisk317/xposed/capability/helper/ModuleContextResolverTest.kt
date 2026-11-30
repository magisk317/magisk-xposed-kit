package io.github.magisk317.xposed.capability.helper

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ModuleContextResolverTest {
    @Test
    fun resolve_acceptsModuleResourcesContextWithHostAttribution() {
        val phoneContext = mockk<Context>(relaxed = true)
        val moduleContext = mockk<Context>(relaxed = true)
        every { phoneContext.packageName } returns "com.android.phone"
        every { moduleContext.packageName } returns "io.github.magisk317.test"
        every { moduleContext.opPackageName } returns "com.android.phone"
        every {
            phoneContext.createPackageContext(
                "io.github.magisk317.test",
                Context.CONTEXT_IGNORE_SECURITY,
            )
        } returns moduleContext

        val resolved = ModuleContextResolver.resolve("io.github.magisk317.test", phoneContext)

        assertEquals(moduleContext, resolved)
    }

    @Test
    fun resolve_rejectsContextWithWrongPackageIdentity() {
        val phoneContext = mockk<Context>(relaxed = true)
        val wrongContext = mockk<Context>(relaxed = true)
        every { phoneContext.packageName } returns "com.android.phone"
        every { wrongContext.packageName } returns "com.example.other"
        every { wrongContext.opPackageName } returns "com.example.other"
        every {
            phoneContext.createPackageContext(
                "io.github.magisk317.test",
                Context.CONTEXT_IGNORE_SECURITY,
            )
        } returns wrongContext

        assertNull(ModuleContextResolver.resolve("io.github.magisk317.test", phoneContext))
    }
}
