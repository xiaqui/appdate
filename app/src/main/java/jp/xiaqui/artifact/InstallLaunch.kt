package jp.xiaqui.artifact

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import java.util.UUID

private const val LEGACY_RESULT = "android.intent.extra.INSTALL_RESULT"

internal class InstallerResult(private val code: Int, data: Intent?) {
    private val status = data?.takeIf { it.hasExtra(PackageInstaller.EXTRA_STATUS) }
        ?.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
    private val legacy = data?.takeIf { it.hasExtra(LEGACY_RESULT) }?.getIntExtra(LEGACY_RESULT, Int.MIN_VALUE)

    val packageName = data?.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)

    // Android 7 puts the public status (0) in this extra. Other installers use INSTALL_SUCCEEDED (1).
    val succeeded = code == Activity.RESULT_OK &&
        (status == null || status == PackageInstaller.STATUS_SUCCESS) &&
        (legacy == null || legacy == PackageInstaller.STATUS_SUCCESS || legacy == 1)

    val message: String get() = when {
        succeeded -> installStatus(PackageInstaller.STATUS_SUCCESS)
        status != null && status != PackageInstaller.STATUS_SUCCESS -> installStatus(status)
        legacy == -4 -> "インストール先の容量が不足しています。"
        legacy == -7 -> "既存パッケージと署名が一致しません。"
        legacy == -25 -> "OSが旧版への更新を拒否しました。"
        code == Activity.RESULT_CANCELED -> "OS画面を閉じました（キャンセルまたは結果通知なし）。"
        else -> "OSがインストールを拒否しました。署名・容量・端末互換性を確認してください。"
    }
}

internal data class StagedInstall(val id: Int, val target: ApkInfo)

internal class InstallAttempt(val fileName: String, val requestCode: Int? = null, target: ApkInfo? = null) {
    val callbackAction = "jp.xiaqui.artifact.install." + UUID.randomUUID()
    // The staging worker publishes the session and its verified metadata together, before commit.
    @Volatile var staged: StagedInstall? = null
    var onSuccess: (() -> Unit)? = null
    private var expected = target
    private var leftForInstaller = requestCode != null
    private var awaitingSessionUi = false
    private var foreground = true
    private var finished = false
    private var succeeded = false

    fun activityResult(requestCode: Int, success: Boolean, packageName: String? = null): Boolean {
        if (requestCode != this.requestCode || finished) return false
        finished = true
        succeeded = success && (packageName == null || packageName == expected?.pkg)
        return succeeded
    }

    fun sessionResult(id: Int, status: Int, packageName: String?): Boolean {
        val session = staged ?: return false
        if (session.id != id || finished) return false
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            awaitingSessionUi = true
            if (!foreground) leftForInstaller = true
            return false
        }
        finished = true
        expected = session.target
        succeeded = status == PackageInstaller.STATUS_SUCCESS &&
            (packageName == null || packageName == session.target.pkg)
        return succeeded
    }

    fun updateForeground(visible: Boolean) {
        foreground = visible
        if (!visible && awaitingSessionUi) leftForInstaller = true
    }

    fun takeLaunchTarget(foreground: Boolean): ApkInfo? {
        if (!foreground || !leftForInstaller || !succeeded) return null
        succeeded = false
        return expected
    }
}

internal fun ApkInfo.matchesInstalled(installed: ApkInfo?) =
    installed != null && pkg == installed.pkg && code == installed.code &&
        signer.isNotBlank() && signer == installed.signer

internal fun ApkInfo.launchIntent(context: Context): Intent? {
    if (!matchesInstalled(Installation.installed(context, pkg))) return null
    return context.packageManager.getLaunchIntentForPackage(pkg)?.takeIf { it.component?.packageName == pkg }
}
