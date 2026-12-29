package jp.xiaqui.artifact

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

internal const val MAX_PYTHON_BYTES = 2 * 1024 * 1024
private val gitObjectId = Regex("[0-9a-fA-F]{40}")

internal fun pythonCommit(raw: String): String = raw.trim().takeIf(gitObjectId::matches)?.lowercase()
    ?: throw ImportFailure("完全なコミットSHAを確認できませんでした。")

private val commitInput = Regex("(?:https://github[.]com/([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)/commit/)?([0-9a-fA-F]{7,40})")

internal fun PythonSource.commitPrefix(raw: String): String {
    val match = commitInput.matchEntire(if (raw.contains('/')) raw else raw.trim())
        ?: throw ImportFailure("7〜40桁の16進SHAか https://github.com/owner/repo/commit/SHA を指定してください。")
    val (slug, sha) = match.destructured
    if (slug.isNotEmpty() && slug.lowercase() != repo)
        throw ImportFailure("登録先と同じ $repo のコミットURLを指定してください。")
    return sha.lowercase()
}

internal class PythonSource private constructor(val repo: String, val path: String) {
    val name: String get() = path.substringAfterLast('/')
    val key: String get() = name.lowercase()

    companion object {
        fun parse(repo: String, path: String): PythonSource {
            val parts = path.split('/')
            if (!path.endsWith(".py") || path.length > 512 || parts.size > 16 ||
                parts.any { it.isBlank() || it == "." || it == ".." || it.toByteArray(Charsets.UTF_8).size > 255 } ||
                parts.last() == ".py" || path.any { it in "\\:<>\"|?*" || Character.isISOControl(it) ||
                    Character.getType(it) == Character.FORMAT.toInt() })
                throw ImportFailure("repo内の単一.py相対パスを指定してください。")
            return PythonSource(repoName(repo), path)
        }
    }
}

internal fun readPythonBytes(input: InputStream, allowed: () -> Unit = {}): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(32 * 1024)
    while (true) {
        allowed()
        val read = input.read(buffer)
        if (read < 0) return out.toByteArray()
        if (out.size() + read > MAX_PYTHON_BYTES) throw ImportFailure("Pythonファイルが2 MiBを超えています。")
        out.write(buffer, 0, read)
    }
}

internal fun pythonDigest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
    .digest(bytes).joinToString("") { "%02x".format(it) }

internal fun verifyPythonBlob(bytes: ByteArray, expectedSize: Int, expectedSha: String) {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("blob ${bytes.size}\u0000".toByteArray(Charsets.US_ASCII))
    val actual = digest.digest(bytes).joinToString("") { "%02x".format(it) }
    if (bytes.size != expectedSize || actual != expectedSha)
        throw ImportFailure("取得したPythonファイルがGit blobと一致しません。")
    val lfsMarker = "version https://git-lfs.github.com/spec/v1"
    if (String(bytes, 0, minOf(bytes.size, lfsMarker.length), Charsets.UTF_8) == lfsMarker)
        throw ImportFailure("Git LFSポインタはPython検収の対象外です。")
}

internal class PythonCancellation {
    private val state = AtomicInteger()
    val cancelled: Boolean get() = state.get() == 1
    fun cancel(): Boolean = state.compareAndSet(0, 1)
    fun check() { if (state.get() == 1) throw InterruptedException() }
    fun beginSave() { if (!state.compareAndSet(0, 2)) throw InterruptedException() }
}

internal interface PythonTarget {
    fun read(): ByteArray
    fun write(bytes: ByteArray)
}

internal interface PythonBackup {
    fun read(): ByteArray?
    fun save(bytes: ByteArray)
    fun clear()
}

internal fun recoverPython(target: PythonTarget, backup: PythonBackup,
    beforeRestore: (ByteArray) -> Unit = {}): Boolean {
    val previous = backup.read() ?: return false
    try {
        beforeRestore(previous)
        if (!target.read().contentEquals(previous)) {
            target.write(previous)
            if (!target.read().contentEquals(previous)) throw ImportFailure("退避内容と一致しません。")
        }
        backup.clear()
        return true
    } catch (_: Exception) {
        throw ImportFailure("以前の内容をアプリ内に保持しています。同じDownloadファイルの権限を確認し、復旧を再試行してください。")
    }
}

internal fun replacePython(target: PythonTarget, backup: PythonBackup, previous: ByteArray, verified: ByteArray,
    beforeRestore: (ByteArray) -> Unit = {}, remember: () -> Unit = {}) {
    if (!target.read().contentEquals(previous))
        throw ImportFailure("取得中にDownloadファイルが変更されました。内容を確認してから再試行してください。")
    if (previous.contentEquals(verified)) {
        remember()
        return
    }
    backup.save(previous)
    try {
        target.write(verified)
        if (!target.read().contentEquals(verified)) throw ImportFailure("保存した内容を照合できませんでした。")
        remember()
    } catch (error: Exception) {
        recoverPython(target, backup, beforeRestore)
        throw error
    }
    backup.clear()
}
