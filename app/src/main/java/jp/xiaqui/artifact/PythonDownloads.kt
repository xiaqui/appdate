package jp.xiaqui.artifact

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.Executors

internal data class PythonRegistration(val source: PythonSource, val uri: Uri,
    val commit: String = "", val digest: String = "", val recoveryPending: Boolean = false)

internal class PreparedPython(val source: PythonSource, val commit: String, val bytes: ByteArray)

internal const val PYTHON_GRANT = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
private const val PYTHON_CHANNEL = "python-acceptance"

internal fun isDownloadDocument(authority: String?, documentId: String, primaryDownload: String, name: String): Boolean =
    when (authority) {
        "com.android.externalstorage.documents" -> documentId == "primary:Download/$name"
        "com.android.providers.downloads.documents" -> documentId == "raw:$primaryDownload/$name"
        else -> false
    }

internal class PythonDownloads(context: Context,
    private val api: GitHubReleases = GitHubReleases(StoredAuth(context.applicationContext), GitHubRateLimits.app)) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val prefs = app.getSharedPreferences("python-acceptance-v1", Context.MODE_PRIVATE)

    fun observe(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener, enabled: Boolean) {
        if (enabled) prefs.registerOnSharedPreferenceChangeListener(listener)
        else prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun registrations(): List<PythonRegistration> = synchronized(lock) {
        prefs.all.keys.asSequence()
            .filter { it.startsWith("file:") }.mapNotNull { registration(it.removePrefix("file:")) }
            .map { entry ->
                val file = backupFile(entry.source)
                if (file.exists() || File("${file.path}.bak").exists())
                    entry.copy(commit = "", digest = "", recoveryPending = true)
                else entry
            }
            .sortedBy { it.source.key }.toList()
    }

    private fun registration(key: String): PythonRegistration? {
        val raw = prefs.getString("file:$key", null) ?: return null
        val info = JSONObject(raw)
        return PythonRegistration(PythonSource.parse(info.getString("repo"), info.getString("path")),
            Uri.parse(info.getString("uri")), info.optString("commit"), info.optString("sha256"))
    }

    private fun remember(entry: PythonRegistration) {
        val info = JSONObject().put("repo", entry.source.repo).put("path", entry.source.path)
            .put("uri", entry.uri.toString()).put("commit", entry.commit).put("sha256", entry.digest)
        val key = "file:${entry.source.key}"
        val old = prefs.getString(key, null)
        if (!prefs.edit().putString(key, info.toString()).commit()) {
            // SharedPreferences changes its in-memory map even on disk failure.
            prefs.edit().putString(key, old).commit()
            throw ImportFailure("Python検収の状態を保存できませんでした。")
        }
    }

    private fun requireAvailable(source: PythonSource) {
        if (registration(source.key) != null)
            throw ImportFailure("同名ファイルは登録済みです。登録一覧から取得または保存先の変更を行ってください。")
        if (backup(source).read() != null)
            throw ImportFailure("中断した保存の退避が残っています。上書きを中止しました。")
    }

    fun prepare(source: PythonSource, commit: String, cancellation: PythonCancellation): PreparedPython {
        cancellation.check()
        synchronized(lock) { requireAvailable(source) }
        val pinned = api.resolvePythonCommit(source, commit, cancellation::check)
        val bytes = api.python(source, pinned, cancellation::check)
        cancellation.check()
        return PreparedPython(source, pinned, bytes)
    }

    fun firstSave(prepared: PreparedPython, uri: Uri, flags: Int, create: Boolean): String = synchronized(lock) {
        val source = prepared.source
        requireAvailable(source)
        val target = DocumentPythonTarget(resolver, uri)
        val journal = backup(source)
        val entry = PythonRegistration(source, uri)
        acquire(source, uri, flags)
        try {
            verifyDocument(source, uri)
            val previous = target.read()
            if (create && previous.isNotEmpty())
                throw ImportFailure("同名ファイルがあります。「既存を上書き」で選んでください。")
            // Persist the recovery address before the first write. Never claim a SHA until read-back.
            remember(entry)
            val saved = entry.copy(commit = prepared.commit, digest = pythonDigest(prepared.bytes))
            replacePython(target, journal, previous, prepared.bytes, beforeRestore = {
                reconcileRestoredContent(entry, it)
            }) { remember(saved) }
            ready(saved, alreadySaved = false)
        } catch (error: Exception) {
            // Failed rollback must leave both the grant and the recovery row available.
            if (journal.read() == null && registration(source.key)?.commit.isNullOrEmpty() &&
                prefs.edit().remove("file:${source.key}").commit()) releaseGrant(uri)
            throw error
        }
    }

    private fun acquire(source: PythonSource, uri: Uri, flags: Int) {
        validateLocation(source, uri)
        if (flags and PYTHON_GRANT != PYTHON_GRANT)
            throw ImportFailure("ファイルの読み取りと書き込みを許可してください。")
        resolver.takePersistableUriPermission(uri, PYTHON_GRANT)
    }

    fun bind(source: PythonSource, uri: Uri, flags: Int) = synchronized(lock) {
        val prior = registration(source.key)
        if (prior != null && (prior.source.repo != source.repo || prior.source.path != source.path))
            throw ImportFailure("同名のDownloadファイルが別のPythonソースに登録済みです。")
        acquire(source, uri, flags)
        try {
            verifyDocument(source, uri)
            remember(prior?.copy(uri = uri) ?: PythonRegistration(source, uri))
        } catch (error: Exception) {
            if (prior?.uri != uri) releaseGrant(uri)
            throw error
        }
        if (prior != null && prior.uri != uri) releaseGrant(prior.uri)
    }

    fun remove(entry: PythonRegistration) = synchronized(lock) {
        val current = verifyCurrent(entry)
        if (backup(current.source).read() != null)
            throw ImportFailure("退避した内容があります。先に同じDownloadファイルを選び直して復旧してください。")
        if (!prefs.edit().remove("file:${current.source.key}").commit())
            throw ImportFailure("登録を解除できませんでした。")
        releaseGrant(current.uri)
    }

    private fun releaseGrant(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, PYTHON_GRANT) }
    }

    @Suppress("DEPRECATION") // Used only to compare the path reported by the system picker.
    private fun validateLocation(source: PythonSource, uri: Uri) {
        val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        if (!DocumentsContract.isDocumentUri(app, uri) ||
            !isDownloadDocument(uri.authority, DocumentsContract.getDocumentId(uri), root, source.name))
            throw ImportFailure("内部ストレージのDownload直下から ${source.name} を選択してください。")
    }

    private fun verifyDocument(source: PythonSource, uri: Uri) {
        validateLocation(source, uri)
        if (resolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission && it.isWritePermission })
            throw ImportFailure("Downloadファイルの許可が必要です。「保存先を選び直す」から再設定してください。")
        val nameColumn = DocumentsContract.Document.COLUMN_DISPLAY_NAME
        val flagsColumn = DocumentsContract.Document.COLUMN_FLAGS
        val valid = resolver.query(uri, arrayOf(nameColumn, flagsColumn), null, null, null)?.use { cursor ->
            cursor.moveToFirst() && cursor.getString(0) == source.name &&
                cursor.getInt(1) and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0
        } == true
        if (!valid) throw ImportFailure("Downloadの同名ファイルを確認できません。保存先を選び直してください。")
    }

    private fun backupFile(source: PythonSource): File = File(File(app.noBackupFilesDir, "python-recovery"),
        pythonDigest(source.key.toByteArray(Charsets.UTF_8)))

    private fun backup(source: PythonSource): PythonBackup {
        val destination = backupFile(source)
        val root = checkNotNull(destination.parentFile)
        val file = AtomicFile(destination)
        return object : PythonBackup {
            override fun read(): ByteArray? {
                val input = try {
                    file.openRead()
                } catch (missing: FileNotFoundException) {
                    if (file.baseFile.exists()) throw missing
                    return null
                }
                return input.use { readPythonBytes(it) }
            }

            override fun save(bytes: ByteArray) {
                if (!root.isDirectory && !root.mkdirs()) throw ImportFailure("既存ファイルの退避先を作成できません。")
                val stream = file.startWrite()
                try {
                    stream.write(bytes)
                    stream.fd.sync()
                    file.finishWrite(stream)
                } catch (error: Exception) {
                    file.failWrite(stream)
                    throw error
                }
                if (read()?.contentEquals(bytes) != true) throw ImportFailure("退避した内容を照合できません。")
            }

            override fun clear() {
                file.delete()
                if (read() != null) throw ImportFailure("復旧用の退避を解除できませんでした。")
            }
        }
    }

    fun recover(entry: PythonRegistration): Boolean = synchronized(lock) {
        val current = verifyCurrent(entry)
        verifyDocument(current.source, current.uri)
        recoverPython(DocumentPythonTarget(resolver, current.uri), backup(current.source)) { previous ->
            reconcileRestoredContent(current, previous)
        }
    }

    private fun reconcileRestoredContent(entry: PythonRegistration, previous: ByteArray) {
        val stored = verifyCurrent(entry)
        if (stored.commit.isEmpty() && stored.digest.isEmpty()) return
        if (stored.commit.isNotEmpty() && stored.digest == pythonDigest(previous)) return
        // Clear the claim durably before the file changes, even if recovery is interrupted again.
        NotificationManagerCompat.from(app).cancel("python:${stored.source.key}", 1)
        remember(stored.copy(commit = "", digest = ""))
    }

    fun fetch(entry: PythonRegistration, rawCommit: String, cancellation: PythonCancellation): String {
        // The operation worker is serial. Only local reads and commits hold the registration lock.
        val current = synchronized(lock) {
            cancellation.check()
            val registered = verifyCurrent(entry)
            verifyDocument(registered.source, registered.uri)
            registered
        }
        val target = DocumentPythonTarget(resolver, current.uri)
        val journal = backup(current.source)
        val previous = synchronized(lock) {
            verifyCurrent(current)
            if (journal.read() != null)
                throw ImportFailure("中断した保存があります。退避した内容の復旧を先に確認してください。")
            target.read()
        }
        val pinned = api.resolvePythonCommit(current.source, rawCommit, cancellation::check)
        if (current.commit == pinned && current.digest == pythonDigest(previous)) return synchronized(lock) {
            cancellation.check()
            verifyCurrent(current)
            if (!target.read().contentEquals(previous)) throw ImportFailure("Downloadファイルが変更されました。再試行してください。")
            ready(current, alreadySaved = true)
        }

        val verified = api.python(current.source, pinned, cancellation::check)
        return synchronized(lock) {
            verifyCurrent(current)
            verifyDocument(current.source, current.uri)
            cancellation.beginSave()
            val saved = current.copy(commit = pinned, digest = pythonDigest(verified))
            replacePython(target, journal, previous, verified, beforeRestore = {
                reconcileRestoredContent(current, it)
            }) { remember(saved) }
            ready(saved, alreadySaved = false)
        }
    }

    private fun verifyCurrent(entry: PythonRegistration): PythonRegistration {
        val current = registration(entry.source.key)
        if (current == null || current.uri != entry.uri ||
            current.source.repo != entry.source.repo || current.source.path != entry.source.path)
            throw ImportFailure("Python検収の登録が変更されました。再試行してください。")
        return current
    }

    private fun ready(entry: PythonRegistration, alreadySaved: Boolean): String {
        val body = "Download/${entry.source.name}\n${entry.commit}\nSHA-256: ${entry.digest}\nPydroidのRecentから開き直してください。"
        val title = if (alreadySaved) "保存済みの内容と一致しました。" else "Python検収の保存と照合が完了しました。"
        val target = entry.source
        val identity = pythonDigest("${target.repo}/${target.path}\n${entry.commit}".toByteArray(Charsets.UTF_8))
        val key = "notified:$identity"
        if (prefs.getBoolean(key, false)) return "$title\n$body"
        val delivered = runCatching { notifyOnce(key, target.key, body) }.getOrDefault(false)
        return "$title\n$body" + if (delivered) "" else "\n端末通知を表示できませんでした。"
    }

    private fun notifyOnce(key: String, tag: String, body: String): Boolean {
        val compat = NotificationManagerCompat.from(app)
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (!compat.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = app.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(PYTHON_CHANNEL, "Python検収", NotificationManager.IMPORTANCE_DEFAULT))
            if (manager.getNotificationChannel(PYTHON_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        val notification = NotificationCompat.Builder(app, PYTHON_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Python検収準備完了")
            .setContentText(body.substringBefore('\n')).setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOnlyAlertOnce(true).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        // Record first so a process death adjacent to notify cannot repeat an alert.
        if (!prefs.edit().putBoolean(key, true).commit()) return false
        return try {
            compat.notify("python:$tag", 1, notification)
            true
        } catch (_: SecurityException) {
            prefs.edit().remove(key).commit()
            false
        }
    }

    companion object {
        private val lock = Any()
        val worker = Executors.newSingleThreadExecutor()
    }
}

internal class DocumentPythonTarget(private val resolver: ContentResolver, private val uri: Uri) : PythonTarget {
    override fun read(): ByteArray = resolver.openInputStream(uri)?.use { readPythonBytes(it) }
        ?: throw ImportFailure("Downloadファイルを読み取れません。")

    override fun write(bytes: ByteArray) {
        val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw ImportFailure("Downloadファイルを書き込めません。")
        descriptor.use { file: ParcelFileDescriptor ->
            val fd = file.fileDescriptor
            if (!OsConstants.S_ISREG(Os.fstat(fd).st_mode)) throw ImportFailure("通常のDownloadファイルを選択してください。")
            var offset = 0
            while (offset < bytes.size) {
                val count = Os.pwrite(fd, bytes, offset, bytes.size - offset, offset.toLong())
                if (count <= 0) throw ImportFailure("Downloadファイルの書き込みが途中で終了しました。")
                offset += count
            }
            Os.ftruncate(fd, bytes.size.toLong())
            fd.sync()
        }
    }
}
