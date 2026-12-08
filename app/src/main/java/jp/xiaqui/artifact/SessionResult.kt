package jp.xiaqui.artifact

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast
import java.io.File

/** Android 6's stock UI does not accept a FileProvider URI. Stage with the public session API. */
internal fun stageMarshmallowInstall(context: Context, file: File): Int = stageInstall(context, file).id

private fun stageInstall(context: Context, file: File): StagedInstall = SavedShelf(context).forInstall(file) { target ->
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
    params.setSize(file.length())
    val id = installer.createSession(params)
    try {
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { transfer(it, out, MAX_INPUT) }
                session.fsync(out)
            }
        }
        StagedInstall(id, target)
    } catch (failure: Exception) {
        installer.abandonSession(id)
        throw failure
    }
}

@android.annotation.SuppressLint("UnspecifiedImmutableFlag")
internal fun requestMarshmallowInstall(context: Context, file: File, attempt: InstallAttempt) {
    val installer = context.packageManager.packageInstaller
    val staged = stageInstall(context, file)
    val id = staged.id
    try {
        installer.openSession(id).use { session ->
            // API 23 requires a mutable result PendingIntent so PackageInstaller can supply status.
            val callback = PendingIntent.getBroadcast(context, id, sessionCallback(context, attempt.callbackAction),
                PendingIntent.FLAG_UPDATE_CURRENT)
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            attempt.staged = staged
            session.commit(callback.intentSender)
        }
    } catch (failure: Exception) {
        attempt.staged = null
        installer.abandonSession(id)
        throw failure
    }
}

internal fun installStatus(status: Int) = when (status) {
    PackageInstaller.STATUS_SUCCESS -> "インストール完了。"
    PackageInstaller.STATUS_FAILURE_ABORTED -> "インストールをキャンセルしました。"
    PackageInstaller.STATUS_FAILURE_STORAGE -> "インストール先の容量が不足しています。"
    PackageInstaller.STATUS_FAILURE_BLOCKED -> "提供元の許可または端末ポリシーで拒否されました。"
    PackageInstaller.STATUS_FAILURE_CONFLICT -> "既存パッケージと競合しています。署名を確認してください。"
    PackageInstaller.STATUS_FAILURE_INVALID -> "OSがAPKを不正と判定しました。"
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "OS・端末と互換性がありません。"
    else -> "OSから詳しいインストール結果を取得できません。"
}

private fun sessionCallback(context: Context, action: String) =
    Intent(context, SessionResult::class.java).setAction(action)

class SessionResult : BroadcastReceiver() {
    companion object {
        // Accessed on the main thread. An Activity listens only while resumed.
        internal val attempts = mutableMapOf<String, InstallAttempt>()
    }

    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("UnspecifiedImmutableFlag")
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val action = intent.action
        if (action != null && status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Retire this callback on its first final result, including after process recreation.
            val callback = PendingIntent.getBroadcast(context, id, sessionCallback(context, action),
                PendingIntent.FLAG_NO_CREATE) ?: return
            callback.cancel()
        }
        val attempt = attempts[action]?.takeIf { it.staged?.id == id }
        val success = attempt?.sessionResult(id, status, intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)) == true
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val prompt = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            try { context.startActivity(prompt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (_: RuntimeException) { Toast.makeText(context, "OS確認画面を開けません。", Toast.LENGTH_LONG).show() }
        } else {
            if (attempt != null) attempts.remove(attempt.callbackAction)
            if (success && attempt != null) attempt.onSuccess?.invoke()
            else Toast.makeText(context, installStatus(status), Toast.LENGTH_LONG).show()
        }
    }
}
