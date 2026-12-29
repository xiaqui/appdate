package jp.xiaqui.artifact

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest

internal data class ReleaseItem(val id: Long, val tag: String, val embeddedAssets: List<ReleaseApk>? = null)
internal data class ReleaseApk(val id: Long, val name: String, val size: Long, val digest: String?, val updated: String = "",
    val sourceKey: String = "github", val downloadUrl: String = "", val releaseId: Long = 0,
    val checksum: ChecksumAsset? = null, val acceptance: AcceptanceRef? = null, val checksumDownloadUrl: String = "", val checksumDownloadDigest: String? = null, val needsReleaseCheck: Boolean = false)

internal class AssetConnectionFailure(stage: String, cause: IOException) : IOException(
    "APK通信失敗（$stage・" + when (cause) {
        is javax.net.ssl.SSLException -> "TLS"
        is java.net.UnknownHostException -> "DNS"
        is java.net.SocketTimeoutException -> "タイムアウト"
        else -> "I/O"
    } + "）。", cause
)

private inline fun <T> assetNetworkOperation(stage: String, operation: () -> T): T = try {
    operation()
} catch (e: IOException) {
    throw AssetConnectionFailure(stage, e)
}

internal class GitHubRateLimitFailure(val primary: Boolean, message: String) : ImportFailure(message)

internal class GitHubRateLimits(private val now: () -> Long = System::currentTimeMillis) {
    private data class Limit(val status: Int, val reason: String, val until: Long, val knownUntil: Boolean,
        val primary: Boolean) {
        fun failure(stage: String, mode: String): GitHubRateLimitFailure {
            val advice = if (knownUntil) "${StoreTime.local(until)}以降に再試行してください。"
                else "時間をおいて再試行してください。"
            return GitHubRateLimitFailure(primary, "HTTP $status（$stage・$mode）。API利用制限（$reason）。$advice")
        }
    }
    private val blocked = mutableMapOf<Pair<String, Boolean>, Limit>()
    companion object { val app = GitHubRateLimits() }

    @Synchronized fun requireAvailable(scope: String, stage: String, mode: String) {
        val current = now()
        blocked.entries.removeAll { it.value.until <= current }
        currentLimit(scope, current)?.let { throw it.failure(stage, mode) }
    }

    // Overlapping responses may report both limits for the same scope.
    private fun currentLimit(scope: String, current: Long): Limit? =
        blocked["secondary" to false]?.takeIf { it.until > current } ?: blocked[scope to true]?.takeIf { it.until > current }

    fun checkResponse(scope: String, stage: String, mode: String, status: Int, connection: HttpURLConnection) {
        if (status != 403 && status != 429) return
        val exhausted = connection.getHeaderField("X-RateLimit-Remaining")?.trim() == "0"
        val retry = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE / 2000 }
        val secondary = retry != null && !exhausted || reportsSecondaryLimit(connection)
        if (!exhausted && !secondary && status != 429) return
        val primary = exhausted && retry == null && !secondary
        val current = now()
        val reset = if (exhausted) connection.getHeaderField("X-RateLimit-Reset")?.trim()?.toLongOrNull()
            ?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)?.takeIf { it > current } else null
        val retryAt = retry?.let { current + maxOf(1L, it) * 1000 }
        val knownUntil = listOfNotNull(reset, retryAt).maxOrNull()
        val reason = when {
            secondary -> "二次制限"
            primary -> "一次枠"
            exhausted -> "種別未確定"
            else -> "HTTP 429"
        }
        val limit = Limit(status, reason, knownUntil ?: current + 60_000, knownUntil != null, primary)
        val active = synchronized(this) {
            val key = (if (primary) scope else "secondary") to primary
            if ((blocked[key]?.until ?: 0) < limit.until) blocked[key] = limit
            currentLimit(scope, current) ?: limit
        }
        throw active.failure(stage, mode)
    }

    private fun reportsSecondaryLimit(connection: HttpURLConnection): Boolean = try {
        connection.errorStream?.use { input ->
            val data = ByteArray(4096)
            var count = 0
            while (count < data.size) {
                val read = input.read(data, count, data.size - count)
                if (read <= 0) break
                count += read
            }
            String(data, 0, count, Charsets.UTF_8).contains("secondary rate limit", ignoreCase = true)
        } == true
    } catch (_: IOException) { false }
}

private class DirectAssetUnavailable : ImportFailure("公開Assetの直接取得を利用できません。")

internal fun githubCredentialScope(token: String): String = sha256(token.toByteArray(Charsets.UTF_8))

private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
    .digest(bytes).joinToString("") { "%02x".format(it) }

private val sha256Pattern = Regex("[a-fA-F0-9]{64}")

internal class GitHubReleases(private val auth: ReleaseAuth,
    private val rateLimits: GitHubRateLimits = GitHubRateLimits(),
    private val connect: (URL) -> HttpURLConnection = TlsCompatibility::open) {

    private fun <T> read(link: ReleaseLink, endpoint: String, binary: Boolean, direct: Boolean = false,
        allowed: () -> Unit = {}, stageName: String? = null, accept: String? = null,
        consume: (InputStream) -> T): T {
        var url = URL(endpoint)
        check(url.protocol == "https" && url.host == (if (direct) "github.com" else "api.github.com") &&
            url.port == -1 && url.userInfo == null)
        var hop = 0
        val individual = if (direct) null else auth.tokenFor(link.repository)
        var common = if (direct || individual != null) null else auth.commonToken()
        while (hop <= 5) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            allowed()
            val api = hop == 0 && !direct
            val token = if (api) individual ?: common else null
            val path = URL(endpoint).path.removePrefix("/repos/${link.repository}/releases")
            val stage = stageName ?: when {
                hop > 0 -> "APK転送先"
                direct -> "公開Asset本体"
                binary -> "Release Asset本体"
                path.isEmpty() -> "Release一覧"
                path.endsWith("/assets") -> "Asset一覧"
                else -> "Release指定"
            }
            val mode = when {
                token == null -> "匿名"
                individual != null -> "認証付き・個別PAT"
                else -> "認証付き・共通PAT"
            }
            val scope = if (api) token?.let(::githubCredentialScope).orEmpty() else ""
            if (api) rateLimits.requireAvailable(scope, stage, mode)
            val connection = if (binary) assetNetworkOperation("$stage・接続") { connect(url) } else connect(url)
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = if (binary) 30000 else 15000
                connection.useCaches = false
                if (api) {
                    token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                    connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                }
                connection.setRequestProperty("Accept", accept ?: if (binary) "application/octet-stream" else "application/vnd.github+json")
                if (binary) assetNetworkOperation("$stage・接続") { connection.connect() }
                val status = if (binary) assetNetworkOperation("$stage・HTTP応答") { connection.responseCode }
                    else connection.responseCode
                when (status) {
                    200 -> {
                        if (!binary) return connection.inputStream.use(consume)
                        val input = assetNetworkOperation("$stage・本文") { connection.inputStream }
                        val stream = object : java.io.FilterInputStream(input) {
                            override fun read(b: ByteArray, off: Int, len: Int): Int {
                                allowed()
                                return assetNetworkOperation("$stage・本文") { super.read(b, off, len) }
                            }
                            override fun read(): Int {
                                allowed()
                                return assetNetworkOperation("$stage・本文") { super.read() }
                            }
                        }
                        return stream.use(consume)
                    }
                    301, 302, 303, 307, 308 -> {
                        if (!binary) throw ImportFailure(if (stageName != null)
                            "$stageName の転送が返されました。登録したGitHub repoを確認してください。"
                        else "repo移転の同一性を追跡できません。新しい名前で別登録してください。旧登録・履歴は保持しています。")
                        val location = connection.getHeaderField("Location") ?: throw ImportFailure("転送先がありません。")
                        hop++
                        url = try { URL(url, location) } catch (_: IOException) {
                            throw ImportFailure("安全なHTTPS転送先を取得できません。")
                        }
                        rejectCredentialUrl(url.toString(), signedRedirect = true)
                        if (url.protocol != "https" || url.userInfo != null || url.host.isEmpty() || url.port !in listOf(-1, 443))
                            throw ImportFailure("安全なHTTPS転送先を取得できません。")
                    }
                    else -> {
                        if (api) rateLimits.checkResponse(scope, stage, mode, status, connection)
                        if (direct && hop == 0 && status in listOf(401, 403, 404, 410)) throw DirectAssetUnavailable()
                        if (api && common != null && status in listOf(401, 403, 404)) {
                            common = null
                            continue
                        }
                        val reason = when {
                            hop > 0 -> "転送先で取得できませんでした。リンクを再取得してください。"
                            direct -> "公開Assetを取得できませんでした。時間をおいて再試行してください。"
                            status == 401 -> "認証が拒否されました。PATの有効期限を確認して再認証してください。"
                            status == 403 -> "Contents読み取り権限と組織の承認を確認してください。"
                            status == 404 -> "404だけでは不存在と閲覧権限不足を区別できません。repo・公開範囲・PAT対象repo・Release/Assetを確認してください。"
                            else -> "通信先と取得対象を確認してください。"
                        }
                        throw ImportFailure("HTTP $status（$stage・$mode）。$reason")
                    }
                }
            } finally { connection.disconnect() }
        }
        throw ImportFailure("転送回数の上限を超えました。")
    }

    private fun browserUrl(raw: String, link: ReleaseLink, name: String, tag: String?): String {
        if (raw.isBlank() || raw.length > 2048) return ""
        val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return ""
        if (uri.rawQuery != null || uri.rawFragment != null) return ""
        val parsed = runCatching { ReleaseLink.parse(raw) }.getOrNull() ?: return ""
        return raw.takeIf { parsed.repository.equals(link.repository, ignoreCase = true) &&
            parsed.name == name && parsed.tag != null && (tag == null || tag == parsed.tag) }.orEmpty()
    }

    private fun <T> readAsset(link: ReleaseLink, id: Long, browserUrl: String, allowed: () -> Unit,
        consume: (InputStream) -> T): T {
        if (browserUrl.isNotEmpty()) {
            try { return read(link, browserUrl, binary = true, direct = true, allowed = allowed, consume = consume) }
            catch (_: DirectAssetUnavailable) { /* Private or unavailable anonymous browser download. */ }
        }
        return read(link, "${link.apiBase}/assets/$id", binary = true, allowed = allowed, consume = consume)
    }

    private fun <T> json(link: ReleaseLink, endpoint: String, parse: (String) -> T) = read(link, endpoint, false) {
        val buffer = ByteArrayOutputStream()
        transfer(it, buffer, 4L * 1024 * 1024)
        parse(buffer.toString("UTF-8"))
    }

    fun resolvePythonCommit(source: PythonSource, raw: String, allowed: () -> Unit): String {
        val prefix = source.commitPrefix(raw)
        allowed()
        if (prefix.length == 40) return prefix
        val link = ReleaseLink(source.repo, null, null, true)
        val endpoint = "https://api.github.com/repos/${source.repo}/commits/$prefix"
        // Request only the object ID. Never follow links or use a tree from a ref lookup.
        val sha = read(link, endpoint, binary = false, allowed = allowed,
            stageName = "短縮SHAの照合（曖昧な場合は桁数を増やしてください）",
            accept = "application/vnd.github.sha") { input ->
            val out = ByteArrayOutputStream()
            transfer(input, out, 40L)
            out.toString("US-ASCII")
        }
        allowed()
        val pinned = pythonCommit(sha)
        if (!pinned.startsWith(prefix))
            throw ImportFailure("GitHubのコミットが短縮SHAと一致しません。指定を確認してください。")
        return pinned
    }

    fun python(source: PythonSource, commit: String, allowed: () -> Unit = {}): ByteArray {
        val pinned = pythonCommit(commit)
        val link = ReleaseLink(source.repo, null, null, true)
        val base = "https://api.github.com/repos/${source.repo}/git"
        fun objectJson(endpoint: String) = read(link, "$base/$endpoint", binary = false,
            allowed = allowed, stageName = "PythonのGit情報") { input ->
            val out = ByteArrayOutputStream()
            transfer(input, out, 4L * 1024 * 1024)
            JSONObject(out.toString("UTF-8"))
        }
        fun objectSha(row: JSONObject): String =
            row.optString("sha").takeIf { it.matches(Regex("[a-f0-9]{40}")) }
                ?: throw ImportFailure("GitオブジェクトのSHAを照合できません。")

        val commitObject = objectJson("commits/$pinned")
        if (objectSha(commitObject) != pinned) throw ImportFailure("GitHub応答のcommit SHAが指定と一致しません。")
        var treeSha = objectSha(commitObject.getJSONObject("tree"))
        val parts = source.path.split('/')
        for ((index, component) in parts.withIndex()) {
            val tree = objectJson("trees/$treeSha")
            if (objectSha(tree) != treeSha || tree.optBoolean("truncated", true))
                throw ImportFailure("指定commitのGit treeを照合できません。")
            val entries = tree.getJSONArray("tree")
            val match = (0 until entries.length()).asSequence().map(entries::getJSONObject)
                .filter { it.optString("path") == component }.singleOrNull()
                ?: throw ImportFailure("登録したパスが指定commitに見つかりません。")
            val objectId = objectSha(match)
            if (index < parts.lastIndex) {
                if (match.optString("type") != "tree" || match.optString("mode") != "040000")
                    throw ImportFailure("Git tree上の通常ディレクトリを指定してください。")
                treeSha = objectId
                continue
            }
            val size = match.optInt("size", -1)
            if (match.optString("type") != "blob" || match.optString("mode") !in setOf("100644", "100755") ||
                size !in 0..MAX_PYTHON_BYTES)
                throw ImportFailure("2 MiB以下の通常の.pyファイルを指定してください。")
            return read(link, "$base/blobs/$objectId", binary = false, allowed = allowed,
                stageName = "Pythonファイル", accept = "application/vnd.github.raw+json") { input ->
                readPythonBytes(input, allowed).also { verifyPythonBlob(it, size, objectId) }
            }
        }
        throw ImportFailure("Pythonファイルを特定できません。")
    }

    private fun releaseRows(link: ReleaseLink, visit: (JSONObject) -> Boolean) {
        var page = 1
        while (true) {
            val rows = json(link, "${link.apiBase}?per_page=30&page=$page", ::JSONArray)
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                if (!row.optBoolean("draft") && !visit(row)) return
            }
            if (rows.length() < 30) return
            page++
            if (page > 100) {
                if (json(link, "${link.apiBase}?per_page=30&page=$page", ::JSONArray).length() == 0) return
                throw ImportFailure("Release履歴が上限（3,000件）を超えています。")
            }
        }
    }

    fun confirmRelease(link: ReleaseLink, id: Long) {
        val row = json(link, "${link.apiBase}/$id", ::JSONObject)
        if (row.getLong("id") != id) throw ImportFailure("旧Release履歴との同一性を確認できません。移行を保留しました。")
    }

    fun releases(link: ReleaseLink): List<ReleaseItem> = buildList {
        releaseRows(link) { row ->
            val id = row.getLong("id")
            val tag = row.getString("tag_name")
            val embedded = row.optJSONArray("assets")?.takeIf { it.length() < 30 }
            add(ReleaseItem(id, tag, embedded?.let { apkRows((0 until it.length()).map(it::getJSONObject), id, link, tag) }))
            true
        }
    }

    private fun storeRelease(link: ReleaseLink, row: JSONObject, includeBody: Boolean, deferAssets: Boolean = false,
        keepEmpty: Boolean = false): StoreRelease? {
        val id = row.getLong("id")
        val tag = row.getString("tag_name")
        val embedded = row.optJSONArray("assets")
        val classification = classifyAcceptance(tag, row.optString("target_commitish"))
        val complete = !deferAssets || embedded != null && embedded.length() < 30
        val apks = if (!complete) emptyList() else
            (if (embedded == null || embedded.length() >= 30) assets(link.copy(tag = tag), id)
            else apkRows((0 until embedded.length()).map(embedded::getJSONObject), id, link, tag)
            ).map { it.copy(acceptance = classification.ref) }
        if (!keepEmpty && complete && apks.isEmpty() && classification.ref == null && classification.error.isEmpty()) return null
        return StoreRelease(id, tag, row.optString("published_at", row.optString("created_at")),
            row.optBoolean("prerelease"), apks,
            row.optString("target_commitish").takeIf { it.matches(Regex("[0-9a-fA-F]{40}")) }.orEmpty(),
            acceptance = classification.ref, acceptanceError = acceptanceContractError(classification, apks),
            body = if (includeBody) row.optString("body") else "", assetsComplete = complete,
            name = row.optString("name"))
    }

    fun current(link: ReleaseLink, includePreviews: Boolean, prior: List<StoreRelease> = emptyList(),
        tracked: Set<Long> = emptySet()): List<StoreRelease> {
        val selection = CurrentReleases(includePreviews, prior, tracked)
        releaseRows(link) { row ->
            selection.visit(row.getLong("id"), row.getString("tag_name"), row.optBoolean("prerelease")) {
                storeRelease(link, row, includeBody = false)?.copy(note = jsonReleaseNote(row))
            }
        }
        return selection.result(prior) { id ->
            val row = json(link, "${link.apiBase}/$id", ::JSONObject)
            if (row.optBoolean("draft") || row.getLong("id") != id) null
            else storeRelease(link, row, includeBody = false, keepEmpty = true)
        }
    }

    /** Full history is browsing-only; callers must not put its bodies into CatalogCodec. */
    fun history(link: ReleaseLink): List<StoreRelease> = buildList {
        releaseRows(link) { row ->
            storeRelease(link, row, includeBody = true)?.let(::add)
            true
        }
    }.distinctBy { it.id }.sortedByDescending { it.published }

    fun findAsset(link: ReleaseLink, excluded: Set<Long>, allowed: () -> Unit,
        matches: (ReleaseApk) -> Boolean): ReleaseApk? {
        var found: ReleaseApk? = null
        releaseRows(link) { row ->
            allowed()
            if (row.getLong("id") !in excluded && !row.getString("tag_name").startsWith(ACCEPTANCE_TAG_PREFIX)) {
                found = storeRelease(link, row, includeBody = false)?.assets?.firstOrNull(matches)
            }
            found == null
        }
        return found
    }

    fun browse(link: ReleaseLink): List<StoreRelease> = buildList {
        releaseRows(link) { row ->
            storeRelease(link, row, includeBody = true, deferAssets = true)?.let(::add)
            true
        }
    }.distinctBy { it.id }.sortedByDescending { it.published }

    fun browseDetails(link: ReleaseLink, release: StoreRelease): StoreRelease {
        val row = json(link, "${link.apiBase}/${release.id}", ::JSONObject)
        if (row.optBoolean("draft") || row.getLong("id") != release.id || row.getString("tag_name") != release.tag)
            throw ImportFailure("Releaseが変更されました。履歴を再取得してください。")
        val details = storeRelease(link, row, includeBody = true)
            ?: release.copy(assets = emptyList(), assetsComplete = true, body = row.optString("body"))
        if (details.legacyAcceptance)
            throw ImportFailure("Releaseの分類が変更されました。履歴を再取得してください。")
        return details
    }

    /** One metadata request for a saved APK note; never follows up with the paged Asset endpoint. */
    fun releaseNotes(link: ReleaseLink, releaseId: Long, tag: String, assetId: Long, assetName: String): StoreRelease {
        val row = json(link, "${link.apiBase}/$releaseId", ::JSONObject)
        if (row.optBoolean("draft") || row.getLong("id") != releaseId || row.getString("tag_name") != tag)
            throw ImportFailure("Releaseが変更されました。更新確認をやり直してください。")
        val embedded = row.optJSONArray("assets") ?: JSONArray()
        val exact = (0 until embedded.length()).map(embedded::getJSONObject).firstOrNull {
            it.optLong("id") == assetId && it.optString("name") == assetName
        }
        val assets = exact?.let {
            listOf(ReleaseApk(assetId, assetName, it.optLong("size"), null, releaseId = releaseId))
        }.orEmpty()
        return StoreRelease(releaseId, tag, row.optString("published_at", row.optString("created_at")),
            row.optBoolean("prerelease"), assets, body = row.optString("body"),
            name = row.optString("name"), note = jsonReleaseNote(row))
    }

    private fun apkRows(rows: List<JSONObject>, releaseId: Long, link: ReleaseLink, tag: String?) = rows.mapNotNull { row ->
        val name = row.getString("name")
        if (!name.endsWith(".apk", true) || link.name != null && name != link.name) return@mapNotNull null
        val id = row.getLong("id")
        val digest = row.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        val list = checksumAttachment(rows, name, id)
        val downloadUrl = if (tag == null) "" else browserUrl(row.optString("browser_download_url"), link, name, tag)
        val checksumUrl = if (tag == null) "" else browserUrl(list?.url.orEmpty(), link, "SHA256SUMS", tag)
        val checksumDigest = if (checksumUrl.isEmpty()) null else rows.firstOrNull { it.optLong("id") == list?.id }
            ?.optString("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
            ?.takeIf(sha256Pattern::matches)
        ReleaseApk(id, name, row.getLong("size"), digest, row.optString("updated_at"),
            downloadUrl = downloadUrl, releaseId = releaseId, checksum = list?.copy(url = ""),
            checksumDownloadUrl = checksumUrl, checksumDownloadDigest = checksumDigest)
    }

    fun enrich(link: ReleaseLink, cached: ReleaseApk): ReleaseApk {
        val row = json(link, "${link.apiBase}/${cached.releaseId}", ::JSONObject)
        val tag = row.getString("tag_name")
        if (row.getLong("id") != cached.releaseId || row.optBoolean("draft") || tag != link.tag)
            throw ImportFailure("保存済みReleaseが変更されました。更新確認してください。")
        val rows = row.optJSONArray("assets")
        val confirmed = if (rows != null && rows.length() < 30)
            apkRows((0 until rows.length()).map(rows::getJSONObject), cached.releaseId, link, tag)
        else assets(link, cached.releaseId)
        val classification = classifyAcceptance(tag, row.optString("target_commitish"))
        if (classification.ref != cached.acceptance || acceptanceContractError(classification, confirmed).isNotEmpty())
            throw ImportFailure("保存済みReleaseの分類が変更されました。更新確認してください。")
        val asset = confirmed.singleOrNull { it.id == cached.id && it.name == cached.name &&
            it.size == cached.size && it.updated == cached.updated &&
            (it.digest == null || cached.digest == null || it.digest.equals(cached.digest, true)) &&
            (cached.checksum == null || it.checksum?.copy(url = "") == cached.checksum.copy(url = "")) }
            ?: throw ImportFailure("保存済みAssetが変更されました。更新確認してください。")
        return asset.copy(sourceKey = cached.sourceKey, acceptance = cached.acceptance, digest = asset.digest ?: cached.digest)
    }

    fun assets(link: ReleaseLink, releaseId: Long? = null): List<ReleaseApk> {
        val metadata = if (releaseId == null) json(link, link.metadata, ::JSONObject) else null
        if (metadata?.optBoolean("draft") == true) throw ImportFailure("下書きReleaseは対象外です。")
        val id = releaseId ?: requireNotNull(metadata).getLong("id")
        val tag = metadata?.optString("tag_name")?.takeIf { it.isNotEmpty() } ?: link.tag
        val embedded = metadata?.optJSONArray("assets")
        if (embedded != null && embedded.length() < 30)
            return apkRows((0 until embedded.length()).map(embedded::getJSONObject), id, link, tag)
        val result = mutableListOf<JSONObject>()
        for (page in 1..10) {
            val rows = json(link, "${link.apiBase}/$id/assets?per_page=100&page=$page", ::JSONArray)
            for (index in 0 until rows.length()) {
                result.add(rows.getJSONObject(index))
            }
            if (rows.length() < 100) return apkRows(result, id, link, tag)
        }
        val overflow = json(link, "${link.apiBase}/$id/assets?per_page=100&page=11", ::JSONArray)
        if (overflow.length() == 0) return apkRows(result, id, link, tag)
        throw ImportFailure("このReleaseのAsset数が上限（1,000件）を超えています。")
    }

    fun checksum(link: ReleaseLink, attachment: ChecksumAsset, downloadUrl: String = "", digest: String? = null,
        allowed: () -> Unit): ByteArray {
        val expected = digest?.takeIf(sha256Pattern::matches)
        val directUrl = if (expected == null) "" else browserUrl(downloadUrl, link, "SHA256SUMS", link.tag)
        return readAsset(link, attachment.id, directUrl, allowed) {
            val bytes = readChecksumBytes(it, attachment, allowed)
            if (expected != null && !sha256(bytes).equals(expected, true))
                throw ChecksumFailure("SHA256SUMS自体のSHA-256がReleaseと一致しません。")
            bytes
        }
    }

    fun download(link: ReleaseLink, apk: ReleaseApk, target: File, allowed: () -> Unit = {}) {
        if (apk.size !in 1..MAX_INPUT) throw ImportFailure("APKがサイズ上限外です。")
        val sha = MessageDigest.getInstance("SHA-256")
        val directUrl = if (apk.digest?.matches(sha256Pattern) == true)
            browserUrl(apk.downloadUrl, link, apk.name, link.tag) else ""
        readAsset(link, apk.id, directUrl, allowed) { input ->
            val count = target.outputStream().use { transfer(DigestInputStream(input, sha), it, apk.size) }
            if (count != apk.size) throw ImportFailure("APKの取得が途中で終了しました。")
        }
        val digest = sha.digest().joinToString("") { "%02x".format(it) }
        if (apk.digest != null && !digest.equals(apk.digest, true)) throw ChecksumFailure("APKのSHA-256がReleaseと一致しません。")
    }
}
