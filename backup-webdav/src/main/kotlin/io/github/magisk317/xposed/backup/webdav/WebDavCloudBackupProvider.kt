package io.github.magisk317.xposed.backup.webdav

import android.content.Context
import io.github.magisk317.xposed.backup.BackupSource
import io.github.magisk317.xposed.backup.CloudBackupMeta
import io.github.magisk317.xposed.backup.CloudBackupProvider
import io.github.magisk317.xposed.backup.CloudBackupSettingsStore
import io.github.magisk317.xposed.logging.XLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

open class WebDavCloudBackupProvider(
    private val context: Context,
    private val webDavBackupManager: WebDavBackupManager,
) : CloudBackupProvider {

    override fun isAvailable(): Boolean = true

    override fun getBackupSource(): BackupSource = BackupSource.WEBDAV

    override suspend open fun uploadBackup(): Result<String> = withContext(Dispatchers.IO) {
        webDavBackupManager.uploadBackup()
            .map { it.id }
            .logFailure("upload")
    }

    override suspend open fun listBackups(): Result<List<CloudBackupMeta>> = withContext(Dispatchers.IO) {
        webDavBackupManager.listBackups().logFailure("list")
    }

    override suspend open fun restoreFromBackup(backupId: String): Result<Unit> = withContext(Dispatchers.IO) {
        webDavBackupManager.restoreFromBackup(backupId).logFailure("restore")
    }

    override suspend open fun deleteBackup(backupId: String): Result<Unit> = withContext(Dispatchers.IO) {
        webDavBackupManager.deleteBackup(backupId).logFailure("delete")
    }

    override suspend open fun enableAutoBackup(enabled: Boolean) {
        CloudBackupSettingsStore.setAutoBackup(context, BackupSource.WEBDAV, enabled)
        XLog.i("WebDAV auto backup setting changed: enabled=$enabled")
    }

    override open fun isAutoBackupEnabled(): Boolean {
        return CloudBackupSettingsStore.isAutoBackupEnabled(context, BackupSource.WEBDAV)
    }

    suspend open fun testConnection(): Result<Unit> {
        return webDavBackupManager.testConnection()
    }

    open fun updateConfig(config: WebDavConfig) {
        webDavBackupManager.updateConfig(config)
    }

    private fun <T> Result<T>.logFailure(operation: String): Result<T> {
        return onFailure { throwable ->
            XLog.e(
                message = "WebDAV %s backup failed: %s",
                operation,
                throwable.message ?: throwable.javaClass.simpleName,
            )
        }
    }
}
