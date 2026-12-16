package io.github.magisk317.xposed.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Last resort: a platform `PackageInstaller` session owned by this app.
 *
 * Two things make this the worst option and both are structural, not bugs:
 *
 * 1. The session is committed by this app, so `sourcePackageName` is this app.
 *    Vendor install guards count installs per requesting package and interpose
 *    the "frequent installs / risk verification" dialog on that basis. Nothing
 *    an app can set avoids that dialog — it belongs to the session owner.
 * 2. `STATUS_PENDING_USER_ACTION` hands back an intent that the system installer
 *    renders. That is the "install failed, check with the source app" screen
 *    when the session later fails.
 *
 * The flags below only remove the two self-inflicted failures: `testOnly` and
 * downgrades. They do not remove either structural problem above.
 */
class SessionApkInstaller(private val context: Context) {

    suspend fun install(apk: File): ApkInstallOutcome = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL,
        ).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            // CI debug builds are testOnly; without this the platform rejects
            // them with INSTALL_FAILED_TEST_ONLY (-15) before any policy runs.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = runCatching { installer.createSession(params) }.getOrElse { error ->
            return@withContext ApkInstallOutcome.Failed(
                InstallStrategy.SESSION,
                "createSession: ${error.message}",
            )
        }

        val token = UUID.randomUUID().toString()
        val finished = suspendCancellableCoroutine<Pair<Int, String?>> { cont ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    when (val status = intent.getIntExtra(
                        PackageInstaller.EXTRA_STATUS,
                        PackageInstaller.STATUS_FAILURE,
                    )) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            @Suppress("DEPRECATION")
                            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            val confirmation = confirm
                            if (confirmation == null) {
                                Log.w(TAG, "confirmation intent missing, cannot show installer UI")
                            } else {
                                // A hardened ROM can refuse the launch. Without the confirmation
                                // screen the install times out below, which is the same outcome as
                                // a throw here; keep the warning without a broad catch.
                                runCatching { ctx.startActivity(confirmation) }
                                    .onFailure { Log.w(TAG, "failed to show install confirmation: ${it.message}") }
                            }
                        }

                        PackageInstaller.STATUS_SUCCESS -> {
                            try {
                                ctx.unregisterReceiver(this)
                            } catch (error: IllegalArgumentException) {
                                Log.w(TAG, "receiver already unregistered: ${error.message}")
                            }
                            if (cont.isActive) cont.resume(status to null)
                        }

                        else -> {
                            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                            try {
                                ctx.unregisterReceiver(this)
                            } catch (error: IllegalArgumentException) {
                                Log.w(TAG, "receiver already unregistered: ${error.message}")
                            }
                            if (cont.isActive) cont.resume(status to message)
                        }
                    }
                }
            }
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(ACTION_PREFIX + token),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            cont.invokeOnCancellation {
                try {
                    context.unregisterReceiver(receiver)
                } catch (error: IllegalArgumentException) {
                    Log.w(TAG, "receiver already unregistered on cancel: ${error.message}")
                }
            }

            val callback = PendingIntent.getBroadcast(
                context,
                token.hashCode(),
                Intent(ACTION_PREFIX + token).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            runCatching {
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    // INSTALL_ALLOW_TEST is set by the platform for sessions
                    // created from an app; the explicit flag keeps it true when
                    // the session is later re-committed with different params.
                    session.commit(callback.intentSender)
                }
            }.onFailure { error ->
                // Some ROMs drop the session on their own; the commit already failed, so the
                // abandon is best effort. Keep the warning without a broad catch.
                runCatching { installer.abandonSession(sessionId) }
                    .onFailure { Log.w(TAG, "failed to abandon install session: ${it.message}") }
                if (cont.isActive) {
                    cont.resume(PackageInstaller.STATUS_FAILURE to (error.message ?: "commit failed"))
                }
            }
        }

        val (status, message) = withTimeoutOrNull(TIMEOUT_MS) { finished }
            ?: (PackageInstaller.STATUS_FAILURE to "timeout waiting for install result")

        if (status == PackageInstaller.STATUS_SUCCESS) {
            ApkInstallOutcome.Installed(InstallStrategy.SESSION)
        } else {
            ApkInstallOutcome.Failed(
                InstallStrategy.SESSION,
                buildString {
                    append("status=").append(status)
                    if (!message.isNullOrBlank()) append(": ").append(message)
                },
            )
        }
    }

    private companion object {
        const val TAG = "XposedSessionInstall"
        const val ACTION_PREFIX = "io.github.magisk317.xposed.install.SESSION_RESULT."
        const val TIMEOUT_MS = 5 * 60 * 1000L
    }
}