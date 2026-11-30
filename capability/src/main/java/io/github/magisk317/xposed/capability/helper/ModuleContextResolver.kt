package io.github.magisk317.xposed.capability.helper

import android.content.Context

/**
 * Resolves the module's own [Context] from any process (app, system_server, telephony)
 * with caching. Uses the current application when available, falls back to the system
 * context, and creates a package context for the module package otherwise.
 */
object ModuleContextResolver {
    @Volatile
    private var cached: Context? = null

    fun resolve(applicationId: String, fallback: Context? = null): Context? {
        cached?.takeIf { isUsable(it, applicationId) }?.let { return it }
        val resolved = ProcessContextResolver.resolveForPackage(
            packageName = applicationId,
            fallback = fallback,
            requireAttributionPackage = false,
        )
            ?.takeIf { isUsable(it, applicationId) }
        return resolved?.also { cached = it }
    }

    private fun isUsable(context: Context, applicationId: String): Boolean =
        context.packageName == applicationId
}
