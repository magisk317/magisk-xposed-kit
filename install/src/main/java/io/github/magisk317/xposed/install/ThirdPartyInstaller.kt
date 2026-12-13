package io.github.magisk317.xposed.install

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands an APK to a non-system installer app that holds root or Shizuku and
 * performs the install in its own UID.
 *
 * This is the preferred strategy because the resulting install records the
 * *installer* as `sourcePackageName`, not this app. Vendor install guards key
 * their "frequent installs" risk check on that field, so the check never fires;
 * and an installer that knows about `testOnly` passes `-t`, so CI debug builds
 * install instead of dying with `INSTALL_FAILED_TEST_ONLY`.
 *
 * Verified against InstallerX Revived (`com.rosan.installer.x.revived`): its
 * `InstallerActivity` declares both `ACTION_INSTALL_PACKAGE` and `ACTION_VIEW`
 * for `application/vnd.android.package-archive` with `content`/`file` schemes,
 * resolves the URI from data / `EXTRA_STREAM` / `ClipData`, and — when the
 * caller sets `Intent.EXTRA_RETURN_RESULT` and starts it for result — replies
 * with `RESULT_OK` plus `android.content.pm.extra.INSTALL_RESULT`, or
 * `RESULT_FIRST_USER` plus the legacy failure code.
 */
class ThirdPartyInstaller(
    private val context: Context,
    private val policy: InstallPolicy = InstallPolicy(),
) {

    data class Target(
        val packageName: String,
        val label: String,
        val activityName: String?,
    )

    /**
     * Picks the installer to use, or null when only system installers can handle
     * an APK. System installers are excluded on purpose — one of them *is* the
     * confirmation surface this strategy exists to avoid.
     */
    fun resolve(): Target? {
        if (!policy.allowThirdPartyInstaller) return null
        val pm = context.packageManager
        val probe = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("content://probe/p.apk"), APK_MIME)
        }
        val candidates = pm.queryIntentActivitiesCompat(probe)
            .filterNot { it.isSystemApp() }
            .distinctBy { it.activityInfo.packageName }
        if (candidates.isEmpty()) return null

        val chosen = candidates.minBy { info ->
            val index = policy.preferredInstallerPackages.indexOf(info.activityInfo.packageName)
            if (index >= 0) index else policy.preferredInstallerPackages.size
        }
        return Target(
            packageName = chosen.activityInfo.packageName,
            label = chosen.loadLabel(pm)?.toString() ?: chosen.activityInfo.packageName,
            activityName = chosen.activityInfo.name,
        )
    }

    /**
     * Copies [apk] into our cache and builds an intent that opens it in [target].
     * The copy is required because an APK in our private storage cannot be
     * handed to another app by path, and a `file://` URI has been rejected for
     * cross-app use since Android 7.
     *
     * Requires a `FileProvider` with authority `<packageName>.fileprovider` in
     * the host app; [FILE_PROVIDER_SNIPPET] is the manifest entry.
     */
    fun handOffIntent(apk: File, target: Target): Intent {
        val uri: Uri = FileProvider.getUriForFile(context, authority, stage(apk))
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME)
            setPackage(target.packageName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newRawUri("apk", uri)
            if (policy.requestInstallerResult) putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
    }

    fun stage(apk: File): File {
        val dir = File(context.cacheDir, HANDOFF_DIR).apply { mkdirs() }
        val staged = File(dir, apk.name)
        if (!staged.exists() || staged.length() != apk.length()) {
            apk.copyTo(staged, overwrite = true)
        }
        return staged
    }

    val authority: String get() = "${context.packageName}.fileprovider"

    private fun ResolveInfo.isSystemApp(): Boolean {
        val appInfo = activityInfo?.applicationInfo ?: return true
        val flags = appInfo.flags
        val system = (flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val updated = (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        return system && !updated
    }

    private fun PackageManager.queryIntentActivitiesCompat(intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            queryIntentActivities(intent, 0)
        }

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
        private const val HANDOFF_DIR = "install-handoff"

        val FILE_PROVIDER_SNIPPET = """
            <provider
                android:name="androidx.core.content.FileProvider"
                android:authorities="${'$'}{applicationId}.fileprovider"
                android:exported="false"
                android:grantUriPermissions="true">
                <meta-data
                    android:name="android.support.FILE_PROVIDER_PATHS"
                    android:resource="@xml/filepaths" />
            </provider>
        """.trimIndent()
    }
}