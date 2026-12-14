package jp.xiaqui.artifact

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest

internal const val CHECKSUM_NAME = "SHA256SUMS"
internal const val MAX_CHECKSUM_BYTES = 64L * 1024
internal const val CHECKSUM_ERROR = "SHA256SUMS検証："
internal const val CHECKSUM_UNAVAILABLE = "SHA256SUMS取得："
internal fun reportedChecksumFailure(message: String, name: String): Boolean =
    message.lineSequence().any { it.removePrefix("$APK_INSPECTION_FAILED · ").startsWith("$name: $CHECKSUM_ERROR") }

internal fun checkedPreviews(freshnessContext: String, fallback: Boolean): Boolean =
    freshnessContext.substringBeforeLast('|').substringAfterLast('|').toBooleanStrictOrNull() ?: fallback

internal class ChecksumFailure(reason: String, unavailable: Boolean = false) :
    ImportFailure((if (unavailable) CHECKSUM_UNAVAILABLE else CHECKSUM_ERROR) + reason)
internal data class ChecksumAsset(val id: Long, val size: Long, val url: String, val updated: String)
internal val invalidChecksumAsset = ChecksumAsset(0, 0, "", "")

internal fun checksumAttachment(rows: List<JSONObject>, name: String, id: Long): ChecksumAsset? {
    val checksums = rows.filter { it.optString("name").equals(CHECKSUM_NAME, ignoreCase = true) }
    if (checksums.isEmpty()) return null
    val row = checksums.singleOrNull() ?: return invalidChecksumAsset
    val checksumId = row.optLong("id")
    val size = row.optLong("size")
    if (row.optString("name") != CHECKSUM_NAME || checksumId <= 0 || size !in 1..MAX_CHECKSUM_BYTES ||
        rows.count { it.optLong("id") == checksumId } != 1 ||
        rows.count { it.optLong("id") == id } != 1 || rows.count { it.optString("name") == name } != 1)
        return invalidChecksumAsset
    return ChecksumAsset(checksumId, size, row.optString("browser_download_url"),
        row.optString("updated_at", row.optString("created_at")))
}

private val checksumLine = Regex("([0-9a-f]{64})  (.+)")
private fun safeChecksumName(name: String) =
    name.length in 1..255 && name == name.trim() && name.endsWith(".apk", true) &&
        name.all { it in ' '..'~' && it !in "/\\:*?\"<>|" }

internal fun parseExpectedChecksum(bytes: ByteArray, apkName: String): String {
    fun invalid(): Nothing = throw ImportFailure("SHA256SUMSの書式・ファイル名を確認できません。")
    if (bytes.isEmpty() || bytes.size > MAX_CHECKSUM_BYTES || bytes.last() != 10.toByte() ||
        bytes.any { it != 10.toByte() && it.toInt() !in 32..126 } || !safeChecksumName(apkName)) invalid()
    val seen = mutableSetOf<String>()
    var expected: String? = null
    for (line in bytes.toString(Charsets.US_ASCII).dropLast(1).split('\n')) {
        val match = checksumLine.matchEntire(line) ?: invalid()
        val (sha, name) = match.destructured
        if (!safeChecksumName(name) || !seen.add(name)) invalid()
        if (name == apkName) expected = sha
    }
    return expected ?: throw ImportFailure("SHA256SUMSに対象APKの記載がありません。")
}

internal fun sha256File(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(file.inputStream(), digest).use { transfer(it, null, MAX_INPUT) }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun readChecksumBytes(input: InputStream, attachment: ChecksumAsset, allowed: () -> Unit): ByteArray {
    val output = ByteArrayOutputStream()
    val guarded = object : FilterInputStream(input) {
        override fun read(b: ByteArray, off: Int, len: Int): Int { allowed(); return super.read(b, off, len) }
        override fun read(): Int { allowed(); return super.read() }
    }
    if (attachment.size !in 1..MAX_CHECKSUM_BYTES) throw ChecksumFailure("一覧のサイズが上限外です。")
    val size = try { transfer(guarded, output, attachment.size) }
    catch (_: ImportFailure) { throw ChecksumFailure("一覧が添付サイズを超えています。") }
    if (size != attachment.size) throw ChecksumFailure("一覧の取得が途中で終了しました。", unavailable = true)
    return output.toByteArray()
}

internal data class ReleaseBinding(val source: String, val releaseId: Long, val assetId: Long,
    val name: String, val list: ChecksumAsset?, val expected: String? = null,
    val acceptance: AcceptanceRef? = null) {
    val key get() = "$source|$releaseId|$assetId"
    fun json() = JSONObject().put("source", source).put("releaseId", releaseId).put("assetId", assetId)
        .put("name", name).put("list", list?.json()).put("expected", expected)
        .put("acceptance", acceptance?.let { JSONObject().put("pullRequest", it.pullRequest).put("sourceSha", it.sourceSha) })
    companion object {
        fun read(json: JSONObject) = ReleaseBinding(json.getString("source"), json.getLong("releaseId"),
            json.getLong("assetId"), json.getString("name"), json.optJSONObject("list")?.let(::checksumAsset),
            json.optString("expected").takeIf { it.isNotEmpty() }, json.optJSONObject("acceptance")?.let {
                AcceptanceRef(it.getLong("pullRequest"), it.getString("sourceSha"))
            })
    }
}

internal fun ChecksumAsset.json() = JSONObject().put("id", id).put("size", size).put("url", url).put("updated", updated)
internal fun checksumAsset(json: JSONObject) =
    ChecksumAsset(json.getLong("id"), json.getLong("size"), json.getString("url"), json.getString("updated"))

internal class ReleaseIntegrity(context: Context) {
    private val prefs = context.getSharedPreferences("release-integrity-v1", Context.MODE_PRIVATE)
    private val catalog = Catalog(context)

    fun github(repo: String): String {
        val name = catalog.canonical(repo.lowercase())
        val id = catalog.get(name)?.githubId?.takeIf { it > 0 } ?: catalog.rememberedId(name)
        return if (id > 0) "github-id|$id" else "github|$name"
    }
    fun sourceKey(source: DistributionSource) = when {
        source.provider != PROVIDER_GITHUB -> source.key
        source.repositoryId > 0 -> "github-id|${source.repositoryId}"
        else -> github(source.repository)
    }
    private fun canonical(source: String) = if (source.startsWith("github|") && !source.startsWith("github|https://"))
        github(source.removePrefix("github|")) else source
    fun required(source: String): Boolean {
        val key = canonical(source)
        val setting = "required|$key"
        if (prefs.contains(setting)) return prefs.getBoolean(setting, false)
        return key.startsWith("github-id|") && prefs.all.any { (marker, enabled) ->
            marker.startsWith("required|github|") && enabled == true && canonical(marker.removePrefix("required|")) == key
        }
    }
    fun setRequired(source: String, required: Boolean) = synchronized(repoDataLock) {
        if (!prefs.edit().putBoolean("required|${canonical(source)}", required).commit())
            throw ImportFailure("配布元のSHA256SUMS設定を保存できません。")
    }

    fun observe(source: String, releases: List<StoreRelease>) = synchronized(repoDataLock) {
        val edit = prefs.edit()
        var changed = false
        for (release in releases) {
            if (release.assets.none { it.checksum != null }) continue
            val key = canonical(source)
            val markers = listOf("release|$key|${release.id}") +
                release.tag.takeIf { it.isNotEmpty() }?.let { listOf("tag|$key|$it") }.orEmpty()
            for (marker in markers) {
                if (!prefs.getBoolean(marker, false)) { edit.putBoolean(marker, true); changed = true }
            }
        }
        if (changed && !edit.commit()) throw ImportFailure("SHA256SUMSの検証条件を保存できません。")
    }

    fun needed(source: String, releaseId: Long, tag: String? = null): Boolean {
        val key = canonical(source)
        return required(key) || (releaseId > 0 && prefs.getBoolean("release|$key|$releaseId", false)) ||
            (tag != null && prefs.getBoolean("tag|$key|$tag", false)) ||
            key.startsWith("github-id|") && prefs.all.any { (marker, enabled) ->
            if (enabled != true || !(marker.startsWith("release|github|") || marker.startsWith("tag|github|"))) return@any false
            val parts = marker.split('|', limit = 4)
            parts.size == 4 && canonical("${parts[1]}|${parts[2]}") == key &&
                (parts[0] == "release" && releaseId > 0 && parts[3] == releaseId.toString() ||
                    parts[0] == "tag" && tag != null && parts[3] == tag)
        }
    }

    fun sameSource(left: String, right: String) = canonical(left) == canonical(right)

    fun checkUnboundUrl(url: URL) {
        val uri = url.toURI().normalize()
        val githubApi = uri.host.equals("api.github.com", true) &&
            uri.path.matches(Regex("/repos/[^/]+/[^/]+/releases/assets/[0-9]+/?"))
        val githubDownload = uri.host.equals("github.com", true) &&
            uri.path.matches(Regex("/[^/]+/[^/]+/releases/(latest/)?download/.+"))
        val githubStorage = uri.host.equals("release-assets.githubusercontent.com", true) ||
            uri.host.equals("github-releases.githubusercontent.com", true) ||
            uri.host.equals("objects.githubusercontent.com", true) && uri.path.startsWith("/github-production-release-asset-")
        val sources = catalog.names().asSequence().mapNotNull(catalog::get).flatMap { catalog.sources(it).asSequence() }
        val managedForgeAttachment = sources.filter { it.provider == PROVIDER_FORGEJO }.any { source ->
            val server = URI(source.server)
            if (!uri.host.equals(server.host, true)) return@any false
            val path = server.path.trimEnd('/')
            uri.path.startsWith("$path/attachments/") ||
                uri.path.startsWith("$path/${source.repository}/releases/download/", ignoreCase = true) ||
                uri.path.startsWith("$path/api/v1/repos/${source.repository}/releases/assets/", ignoreCase = true)
        }
        if (githubApi || githubDownload || githubStorage || managedForgeAttachment)
            throw ImportFailure("Release APKはAppDateの配布元一覧またはGitHub Releaseページから取得してください。")
    }

    fun trackedReleaseIds(source: String): Set<Long> = prefs.all.asSequence()
        .filter { it.key.startsWith("proof|") }.mapNotNull {
            runCatching { ReleaseBinding.read(JSONObject(it.value as String)) }.getOrNull()
        }.filter { it.releaseId > 0 && sameSource(it.source, source) }.map { it.releaseId }.toSet()

    fun reject(binding: ReleaseBinding) = synchronized(repoDataLock) {
        if (!prefs.edit().putBoolean("rejected|${proofKey(binding)}", true).commit())
            throw ChecksumFailure("照合の拒否状態を保存できません。")
    }

    fun permits(binding: ReleaseBinding): Boolean {
        if (prefs.getBoolean("rejected|${proofKey(binding)}", false)) return false
        if (binding.list == null && (binding.expected != null || needed(binding.source, binding.releaseId))) return false
        if (binding.list != null && (binding.list.id <= 0 ||
                binding.expected?.matches(Regex("[0-9a-f]{64}")) != true)) return false
        if (binding.list != null) {
            val latest = prefs.getString(proofKey(binding), null)
            if (latest != null) {
                val confirmed = runCatching { ReleaseBinding.read(JSONObject(latest)) }.getOrNull() ?: return false
                if (confirmed.copy(source = binding.source) != binding) return false
            }
        }
        val sources = catalog.names().asSequence().mapNotNull(catalog::get).flatMap { registration ->
            catalog.sources(registration).asSequence().map { it to registration.previews }
        }.filter { (source, _) -> sameSource(sourceKey(source), binding.source) }.toList()
        if (binding.list != null && sources.any { (source, previews) ->
                source.history.normalReleases().firstOrNull {
                    checkedPreviews(source.freshnessContext, previews) || !it.preview
                }?.id == binding.releaseId &&
                    reportedChecksumFailure(source.error, binding.name)
            }) return false
        val observed = sources.flatMap { (source, _) -> source.history.filter { it.id == binding.releaseId } }
        if (observed.isEmpty()) return binding.acceptance == null
        return observed.all { release ->
            release.acceptance == binding.acceptance &&
                (if (binding.acceptance == null) !release.legacyAcceptance else release.current && release.acceptanceError.isEmpty()) &&
                release.assets.any { it.id == binding.assetId && it.name == binding.name && it.checksum == binding.list }
        }
    }

    fun remember(proofs: List<ReleaseBinding>) = synchronized(repoDataLock) {
        val checked = proofs.filter { it.expected != null }
        if (checked.isEmpty()) return@synchronized
        val edit = prefs.edit()
        checked.forEach {
            edit.putString(proofKey(it), it.json().toString()).remove("rejected|${proofKey(it)}")
        }
        if (!edit.commit()) throw ChecksumFailure("照合済みの期待値を保存できません。")
    }

    fun offlineProof(binding: ReleaseBinding, digest: String): ReleaseBinding? {
        if (binding.list == null) return null
        val raw = prefs.getString(proofKey(binding), null) ?: return null
        val known = runCatching { ReleaseBinding.read(JSONObject(raw)) }.getOrNull() ?: return null
        return known.takeIf { it == binding.copy(expected = digest.lowercase()) && permits(it) }
    }

    private fun proofKey(binding: ReleaseBinding) =
        "proof|${canonical(binding.source)}|${binding.releaseId}|${binding.assetId}"

    fun verify(source: String, apk: ReleaseApk, staged: File, load: (ChecksumAsset) -> ByteArray): ReleaseBinding {
        val list = apk.checksum
        if (list == null && needed(source, apk.releaseId))
            throw ChecksumFailure("このReleaseには一覧が必要です。")
        if (list == null) return ReleaseBinding(source, apk.releaseId, apk.id, apk.name, null, acceptance = apk.acceptance)
        if (list.id <= 0 || apk.releaseId <= 0) throw ChecksumFailure("Release添付が重複・不正です。")
        val bytes = try { load(list) }
        catch (failure: Exception) {
            if (failure is InterruptedException || failure is UpdateDeferred || failure is ChecksumFailure) throw failure
            throw ChecksumFailure(storeError(failure), unavailable = true)
        }
        val expected = try { parseExpectedChecksum(bytes, apk.name) }
        catch (failure: ImportFailure) { throw ChecksumFailure(storeError(failure)) }
        if (sha256File(staged) != expected) throw ChecksumFailure("保存したAPKのSHA-256が一覧と一致しません。")
        return ReleaseBinding(source, apk.releaseId, apk.id, apk.name, list, expected, apk.acceptance)
    }
}
