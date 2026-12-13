package io.github.magisk317.xposed.install

import android.content.Context
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Installs through `pm install` executed as uid 0.
 *
 * Same two properties as the third-party handoff — no confirmation surface, no
 * vendor install guard, `testOnly` accepted — but with no dependency on a
 * foreign app. The flags matter:
 *
 * - `-t` accepts `android:testOnly="true"`, which is what CI debug builds are.
 *   Without it the platform fails the install with `INSTALL_FAILED_TEST_ONLY`
 *   (legacy code -15) before any policy is consulted.
 * - `-d` allows a version downgrade, needed when a rollout is rolled back.
 * - `-r` replaces an existing copy instead of failing on duplicate package.
 *
 * There is no `-g` here on purpose: granting runtime permissions at install time
 * is a separate decision and this module must not make it.
 */
class RootApkInstaller(
    private val context: Context,
    private val remotePath: String = DEFAULT_REMOTE_PATH,
) {

    fun isAvailable(): Boolean = runCatching { Shell.getShell().isRoot }.getOrDefault(false)

    suspend fun install(apk: File): ApkInstallOutcome = withContext(Dispatchers.IO) {
        if (!isAvailable()) {
            return@withContext ApkInstallOutcome.Failed(InstallStrategy.ROOT, "root unavailable")
        }
        if (!apk.exists()) {
            return@withContext ApkInstallOutcome.Failed(
                InstallStrategy.ROOT,
                "apk missing: ${apk.absolutePath}",
            )
        }
        val result = runCatching {
            Shell.cmd(
                "cp '${apk.absolutePath}' '$remotePath'",
                "pm install -r -t -d '$remotePath'",
            ).exec()
        }.getOrElse { error ->
            return@withContext ApkInstallOutcome.Failed(
                InstallStrategy.ROOT,
                error.message ?: error::class.java.simpleName,
            )
        }
        Shell.cmd("rm -f '$remotePath'").exec()

        val output = (result.out + result.err).joinToString("\n").trim()
        when {
            result.isSuccess && output.contains("Success") ->
                ApkInstallOutcome.Installed(InstallStrategy.ROOT)

            else -> ApkInstallOutcome.Failed(
                InstallStrategy.ROOT,
                output.ifBlank { "exit=${result.code}" },
            )
        }
    }

    companion object {
        const val DEFAULT_REMOTE_PATH = "/data/local/tmp/xposed-install.apk"
    }
}