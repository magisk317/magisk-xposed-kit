package io.github.magisk317.xposed.capability.utils

import android.content.Context
import java.io.File

object ModuleActivationStore {
    private const val FILE_NAME = "module_activated"
    private const val MAX_ACTIVE_AGE_MS = 24 * 60 * 60 * 1000L

    fun markActivated(context: Context) {
        runCatching {
            val file = getStoreFile(context)
            file.parentFile?.mkdirs()
            file.writeText(System.currentTimeMillis().toString())
        }.onFailure {
            // Best-effort by design: a failed activation marker must never break the hook.
        }
    }

    fun isActivatedRecently(context: Context): Boolean {
        val last = getLastActivated(context)
        return last > 0L && System.currentTimeMillis() - last <= MAX_ACTIVE_AGE_MS
    }

    private fun getLastActivated(context: Context): Long {
        val current = runCatching {
            val file = getStoreFile(context)
            val text = file.readText().trim()
            text.toLongOrNull() ?: file.lastModified()
        }.getOrDefault(0L)
        if (current > 0L) return current
        return readLegacyActivation(context)
    }

    private fun getStoreFile(context: Context): File {
        return File(File(context.noBackupFilesDir, INTERNAL_DIR_NAME), FILE_NAME)
    }

    private fun readLegacyActivation(context: Context): Long {
        val file = runCatching {
            File(context.filesDir, FILE_NAME)
        }.getOrNull() ?: return 0L
        return runCatching {
            val text = file.readText().trim()
            text.toLongOrNull() ?: file.lastModified()
        }.getOrDefault(0L)
    }

    private const val INTERNAL_DIR_NAME = "runtime_diagnostics"
}
