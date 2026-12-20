package jp.xiaqui.artifact

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.DigestInputStream
import java.security.MessageDigest

internal const val PROVIDER_GITHUB = "github"
internal const val PROVIDER_FORGEJO = "forgejo"

internal data class ProviderIdentity(val provider: String, val server: String, val repositoryId: Long) {
    val key: String get() = "$provider|$server|$repositoryId"
}

internal fun normalizeServer(raw: String): String {
    rejectCredentialUrl(raw)
    val uri = runCatching { URI(raw.trim()) }.getOrNull()
        ?: throw ImportFailure("ForgejoのサーバーURLを確認してください。")
    if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.rawUserInfo != null ||
        uri.rawQuery != null || uri.rawFragment != null || uri.port !in listOf(-1, 443))
        throw ImportFailure("認証情報を含まないHTTPSのForgejoサーバーURLを指定してください。")
    val path = uri.rawPath.orEmpty().trimEnd('/').also { value ->
        if (value.split('/').any { it == "." || it == ".." } || value.contains('\\'))
            throw ImportFailure("Forgejoのサブパスを確認してください。")
    }
    return "https://${uri.host.lowercase()}$path"
}

internal fun sourceIdentity(provider: String, server: String, repositoryId: Long) =
    ProviderIdentity(provider, if (provider == PROVIDER_GITHUB) "https://github.com" else normalizeServer(server), repositoryId)

internal interface ReleaseProvider {
    fun current(source: DistributionSource, includePreviews: Boolean, tracked: Set<Long> = emptySet()): List<StoreRelease>
    fun history(source: DistributionSource): List<StoreRelease>
    fun details(source: DistributionSource, releaseId: Long, tag: String): StoreRelease =
        throw ImportFailure("Release詳細を個別取得できません。")
    fun releaseNotes(source: DistributionSource, binding: ReleaseBinding, tag: String): StoreRelease =
        details(source, binding.releaseId, tag)
    fun findAsset(source: DistributionSource, allowed: () -> Unit, matches: (ReleaseApk) -> Boolean): ReleaseApk?
    fun download(source: DistributionSource, apk: ReleaseApk, target: File, allowed: () -> Unit = {})
    fun checksum(source: DistributionSource, attachment: ChecksumAsset, allowed: () -> Unit): ByteArray
}

internal class GitHubProvider(private val api: GitHubReleases) : ReleaseProvider {
    override fun current(source: DistributionSource, includePreviews: Boolean, tracked: Set<Long>): List<StoreRelease> =
        withSource(source, api.current(ReleaseLink(source.repository, null, null, true), includePreviews,
            source.history.map { it.copy(sourceKey = PROVIDER_GITHUB) }, tracked))
    override fun history(source: DistributionSource): List<StoreRelease> =
        withSource(source, api.history(ReleaseLink(source.repository, null, null, true)))
    override fun details(source: DistributionSource, releaseId: Long, tag: String): StoreRelease =
        browseDetails(source, StoreRelease(releaseId, tag, "", false, emptyList(), assetsComplete = false))
    override fun releaseNotes(source: DistributionSource, binding: ReleaseBinding, tag: String): StoreRelease =
        withSource(source, listOf(api.releaseNotes(ReleaseLink(source.repository, null, null, true),
            binding.releaseId, tag, binding.assetId, binding.name))).single()
    override fun findAsset(source: DistributionSource, allowed: () -> Unit, matches: (ReleaseApk) -> Boolean): ReleaseApk? {
        val excluded = source.history.filter { it.legacyAcceptance }.map { it.id }.toSet()
        val link = ReleaseLink(source.repository, null, null, true)
        return api.findAsset(link, excluded, allowed) { matches(it.copy(sourceKey = source.key)) }
            ?.copy(sourceKey = source.key)
    }

    fun browse(source: DistributionSource): List<StoreRelease> =
        withSource(source, api.browse(ReleaseLink(source.repository, null, null, true)))

    fun browseDetails(source: DistributionSource, release: StoreRelease): StoreRelease =
        withSource(source, listOf(api.browseDetails(ReleaseLink(source.repository, null, null, true), release))).single()

    private fun withSource(source: DistributionSource, releases: List<StoreRelease>) =
        releases.map { release ->
            release.copy(sourceKey = source.key, assets = release.assets.map { it.copy(sourceKey = source.key) })
        }
    override fun download(source: DistributionSource, apk: ReleaseApk, target: File, allowed: () -> Unit) =
        api.download(ReleaseLink(source.repository, null, null, true), apk, target, allowed)
    override fun checksum(source: DistributionSource, attachment: ChecksumAsset, allowed: () -> Unit) =
        checksum(source, attachment, "", null, allowed)

    fun checksum(source: DistributionSource, attachment: ChecksumAsset, downloadUrl: String, digest: String?, allowed: () -> Unit) =
        api.checksum(ReleaseLink(source.repository, null, null, true), attachment, downloadUrl, digest, allowed)
}

/** Forgejo v1 API adapter. Tokens are scoped to one normalized server and are never sent to redirects. */
internal class ForgejoProvider(
    private val token: (String) -> String?,
    private val connect: (URL) -> HttpURLConnection = TlsCompatibility::open
) : ReleaseProvider {
    private fun api(source: DistributionSource) = normalizeServer(source.server) + "/api/v1/repos/" + source.repository

    private fun <T> read(source: DistributionSource, endpoint: String, binary: Boolean,
        headers: (HttpURLConnection) -> Unit = {}, consume: (InputStream) -> T): T {
        val expectedOrigin = URI(normalizeServer(source.server))
        val url = URL(endpoint)
        if (url.protocol != "https" || !url.host.equals(expectedOrigin.host, true) || url.port !in listOf(-1, 443) ||
            url.userInfo != null || !url.path.startsWith(expectedOrigin.path.trimEnd('/') + "/api/v1/"))
            throw ImportFailure("Forgejo APIの送信先を検証できません。")
        val connection = connect(url)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.useCaches = false
            token(source.authKey.ifBlank { source.key })?.let { connection.setRequestProperty("Authorization", "token $it") }
            connection.setRequestProperty("Accept", if (binary) "application/octet-stream" else "application/json")
            return when (val status = connection.responseCode) {
                200 -> { headers(connection); connection.inputStream.use(consume) }
                in 300..399 -> throw ImportFailure("Forgejo APIの転送を拒否しました。認証情報は別originへ転送しません。")
                401 -> throw ImportFailure("Forgejo認証が拒否されました。PATの期限とread権限を確認してください。")
                403 -> throw ImportFailure("Forgejoへのアクセスが拒否されました。read:repository権限と対象repoを確認してください。")
                404 -> throw ImportFailure("ForgejoのrepoまたはRelease Assetを確認できません。不存在と権限不足は区別できません。")
                429 -> throw ImportFailure("Forgejo API利用制限です。時間をおいて再試行してください。")
                else -> throw ImportFailure("Forgejoから取得できません（HTTP $status）。")
            }
        } finally { connection.disconnect() }
    }

    private fun json(source: DistributionSource, endpoint: String, headers: (HttpURLConnection) -> Unit = {}): String =
        read(source, endpoint, false, headers) {
            val out = ByteArrayOutputStream()
            transfer(it, out, 8L * 1024 * 1024)
            out.toString("UTF-8")
        }

    private fun storeRelease(source: DistributionSource, row: JSONObject, includeBody: Boolean,
        keepEmpty: Boolean = false): StoreRelease? {
        val assets = row.optJSONArray("assets") ?: JSONArray()
        val attachments = (0 until assets.length()).map(assets::getJSONObject)
        val releaseId = row.getLong("id")
        val tag = row.getString("tag_name")
        val target = row.optString("target_commitish")
        val classification = classifyAcceptance(tag, target)
        val apks = attachments.mapNotNull { asset ->
            val name = asset.optString("name")
            val size = asset.optLong("size")
            val id = asset.getLong("id")
            if (!name.endsWith(".apk", true) || size !in 1..MAX_INPUT) null else
                ReleaseApk(id, name, size, null, asset.optString("created_at"), source.key,
                    asset.optString("browser_download_url"), releaseId, checksumAttachment(attachments, name, id), classification.ref)
        }
        if (!keepEmpty && apks.isEmpty() && classification.ref == null && classification.error.isEmpty()) return null
        return StoreRelease(releaseId, tag, row.optString("published_at", row.optString("created_at")),
            row.optBoolean("prerelease"), apks, target, source.key, classification.ref,
            acceptanceContractError(classification, apks), body = if (includeBody) row.optString("body") else "",
            name = row.optString("name"))
    }

    private fun releaseRows(source: DistributionSource, visit: (JSONObject) -> Boolean) {
        var page = 1
        var consumed = 0L
        while (true) {
            var more = false
            var total: Long? = null
            val rows = JSONArray(json(source, "${api(source)}/releases?limit=50&page=$page") { connection ->
                more = hasNext(connection)
                total = connection.getHeaderField("X-Total-Count")?.toLongOrNull()
            })
            consumed += rows.length()
            if (rows.length() == 0 && (more || total?.let { consumed < it } == true))
                throw ImportFailure("Forgejo Release一覧の終端を確認できません。")
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                if (row.optBoolean("draft")) continue
                if (!visit(row)) return
            }
            if (!more && (total?.let { consumed >= it } ?: (rows.length() < 50))) break
            if (page++ >= 200) throw ImportFailure("Forgejo Release履歴が上限を超えています。")
        }
    }

    override fun current(source: DistributionSource, includePreviews: Boolean, tracked: Set<Long>): List<StoreRelease> {
        val selection = CurrentReleases(includePreviews, source.history, tracked)
        releaseRows(source) { row ->
            selection.visit(row.getLong("id"), row.getString("tag_name"), row.optBoolean("prerelease")) {
                storeRelease(source, row, includeBody = false)?.copy(note = jsonReleaseNote(row))
            }
        }
        return selection.result(source.history) { id ->
            val row = JSONObject(json(source, "${api(source)}/releases/$id"))
            if (row.optBoolean("draft") || row.getLong("id") != id || row.optJSONArray("assets") == null) null
            else storeRelease(source, row, includeBody = false, keepEmpty = true)
        }
    }

    override fun history(source: DistributionSource): List<StoreRelease> = buildList {
        releaseRows(source) { row ->
            storeRelease(source, row, includeBody = true)?.let(::add)
            true
        }
    }.distinctBy { it.id }.sortedByDescending { it.published }

    override fun details(source: DistributionSource, releaseId: Long, tag: String): StoreRelease {
        val row = JSONObject(json(source, "${api(source)}/releases/$releaseId"))
        if (row.optBoolean("draft") || row.getLong("id") != releaseId || row.getString("tag_name") != tag)
            throw ImportFailure("Releaseが変更されました。更新確認をやり直してください。")
        return storeRelease(source, row, includeBody = true, keepEmpty = true)?.copy(note = jsonReleaseNote(row))
            ?: throw ImportFailure("Release詳細を確認できません。")
    }

    override fun findAsset(source: DistributionSource, allowed: () -> Unit, matches: (ReleaseApk) -> Boolean): ReleaseApk? {
        val excluded = source.history.filter { it.legacyAcceptance }.map { it.id }.toSet()
        var found: ReleaseApk? = null
        releaseRows(source) { row ->
            allowed()
            if (row.getLong("id") !in excluded && !row.getString("tag_name").startsWith(ACCEPTANCE_TAG_PREFIX)) {
                found = storeRelease(source, row, includeBody = false)?.assets?.firstOrNull(matches)
            }
            found == null
        }
        return found
    }

    override fun download(source: DistributionSource, apk: ReleaseApk, target: File, allowed: () -> Unit) {
        if (apk.size !in 1..MAX_INPUT) throw ImportFailure("APKがサイズ上限外です。")
        val sha = MessageDigest.getInstance("SHA-256")
        allowed()
        attachment(source, apk.downloadUrl, "APK") { input ->
            val guarded = object : java.io.FilterInputStream(input) {
                override fun read(b: ByteArray, off: Int, len: Int): Int { allowed(); return super.read(b, off, len) }
                override fun read(): Int { allowed(); return super.read() }
            }
            val count = target.outputStream().use { transfer(DigestInputStream(guarded, sha), it, apk.size) }
            if (count != apk.size) throw ImportFailure("Forgejo APKの取得が途中で終了しました。")
            val digest = sha.digest().joinToString("") { "%02x".format(it) }
            if (apk.digest != null && !digest.equals(apk.digest, true))
                throw ChecksumFailure("Forgejo APKのSHA-256が確認済み内容と一致しません。")
        }
    }

    override fun checksum(source: DistributionSource, attachment: ChecksumAsset, allowed: () -> Unit): ByteArray {
        allowed()
        return attachment(source, attachment.url, CHECKSUM_NAME) { readChecksumBytes(it, attachment, allowed) }
    }

    private fun <T> attachment(source: DistributionSource, endpoint: String, name: String, consume: (InputStream) -> T): T {
        val url = URL(endpoint)
        rejectCredentialUrl(endpoint)
        val origin = URI(normalizeServer(source.server))
        val basePath = origin.path.trimEnd('/')
        val repositoryPath = source.repository.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val uri = runCatching { url.toURI() }.getOrNull()
            ?: throw ImportFailure("Forgejo ${name}の取得URLを検証できません。")
        val rawPath = uri.rawPath
        val allowedPaths = listOf(
            "$basePath/attachments/",
            "$basePath/$repositoryPath/releases/download/",
            "$basePath/api/v1/repos/$repositoryPath/releases/assets/"
        )
        if (url.protocol != "https" || !url.host.equals(origin.host, true) || url.port !in listOf(-1,443) ||
            url.userInfo != null || uri.rawQuery != null || uri.rawFragment != null || uri.path.contains("\\") ||
            uri.path.split('/').any { it in listOf(".", "..") } ||
            allowedPaths.none(rawPath::startsWith))
            throw ImportFailure("Forgejo ${name}の取得URLを検証できません。")
        val connection = connect(url)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.useCaches = false
            token(source.authKey.ifBlank { source.key })?.let { connection.setRequestProperty("Authorization", "token $it") }
            connection.setRequestProperty("Accept", "application/octet-stream")
            if (connection.responseCode != 200) throw ImportFailure("Forgejo ${name}を取得できません（HTTP ${connection.responseCode}）。")
            return connection.inputStream.use(consume)
        } finally { connection.disconnect() }
    }

}

internal data class SourceCandidate(
    val source: DistributionSource,
    val release: StoreRelease,
    val asset: ReleaseApk,
    val info: ApkInfo
)

internal data class SourceResolution(val selected: SourceCandidate?, val conflict: String = "",
    val partial: Boolean = false, val explicitChoice: Boolean = false, val notice: String = "")

internal fun sourceCandidates(sources: List<DistributionSource>, previews: Boolean): List<SourceCandidate> =
    sources.filter { it.approved }.mapNotNull { source ->
        val release = source.history.normalReleases().firstOrNull { previews || !it.preview } ?: return@mapNotNull null
        val asset = release.assets.singleOrNull() ?: return@mapNotNull null
        val info = source.inspected[asset.identity()] ?: return@mapNotNull null
        SourceCandidate(source, release, asset, info)
    }

/** Every approved source with a current APK participates, including sources still awaiting inspection. */
internal fun currentSourceIdentity(sources: List<DistributionSource>, previews: Boolean): AppIdentity? {
    val approved = sources.filter { it.approved }
    if (approved.any { it.error.isNotEmpty() || (it.history.isEmpty() && it.checked == 0L) }) return null
    val withApks = approved.filter { source ->
        source.history.normalReleases().firstOrNull { previews || !it.preview }?.assets?.isNotEmpty() == true
    }
    val candidates = sourceCandidates(withApks, previews)
    if (candidates.size != withApks.size) return null
    return candidates.map { AppIdentity(it.info.pkg, it.info.signer) }.distinct().singleOrNull()
        ?.takeIf { it.pkg.isNotBlank() && it.signer.isNotBlank() }
}

internal fun sourceConflictCandidates(sources: List<DistributionSource>, previews: Boolean): List<SourceCandidate> {
    val candidates = sourceCandidates(sources, previews)
    val identities = candidates.map { it.info.pkg to it.info.signer }.distinct()
    if (identities.size != 1 || identities.single().second.isBlank()) return emptyList()
    val latest = candidates.filter { it.info.code == candidates.maxOfOrNull { row -> row.info.code } }
    val digests = latest.map { it.asset.digest?.lowercase() }.distinct()
    return latest.takeIf { it.size > 1 && (digests.any { digest -> digest.isNullOrBlank() } || digests.size != 1) }.orEmpty()
}

/** Version is authoritative; priority only breaks ties. Equal code with unequal/unknown bytes stops automatically. */
internal fun resolveSources(sources: List<DistributionSource>, previews: Boolean,
    choice: SourceChoice? = null): SourceResolution {
    val approved = sources.filter { it.approved }
    val candidates = sourceCandidates(approved, previews)
    val incomplete = approved.filter { source ->
        val release = source.history.normalReleases().firstOrNull { previews || !it.preview } ?: return@filter false
        val asset = release.assets.singleOrNull() ?: return@filter release.assets.isNotEmpty()
        source.inspected[asset.identity()] == null
    }
    val noApk = approved.count { source ->
        val release = source.history.normalReleases().firstOrNull { previews || !it.preview }
        source.error.isEmpty() && (release == null || release.assets.isEmpty())
    }
    val failed = approved.count { it.error.isNotEmpty() }
    val notice = when {
        failed == approved.size && failed > 0 -> "全配布元の確認失敗。前回のアプリ情報を保持しています。"
        failed > 0 && noApk + failed == approved.size ->
            "一部配布元は確認失敗、確認成功した配布元は今回の対象APKなし。前回のアプリ情報を保持しています。"
        failed > 0 -> "一部配布元は確認失敗（失敗 $failed）。"
        noApk > 0 && candidates.isNotEmpty() -> "一部配布元は今回の対象APKなし（$noApk）。"
        noApk == approved.size && approved.isNotEmpty() && failed == 0 -> "全配布元の確認成功・今回の対象APKなし。前回のアプリ情報を保持しています。"
        else -> ""
    }
    if (approved.any { CHECKSUM_ERROR in it.error })
        return SourceResolution(null, "配布元のSHA256SUMSを確認できません。自動取得を停止しました。",
            partial = true, notice = notice)
    if (incomplete.isNotEmpty()) return SourceResolution(null,
        "配布元の最新APKを照合できません（未解析または複数APK）。自動取得を停止しました。",
        partial = failed > 0, notice = notice)
    if (candidates.isEmpty()) return SourceResolution(null, partial = failed > 0, notice = notice)
    val appIdentities = candidates.map { it.info.pkg to it.info.signer }.distinct()
    if (appIdentities.size != 1 || appIdentities.single().second.isBlank())
        return SourceResolution(null, "配布元間のpackageNameまたは署名が一致しません。", notice = notice)
    val maxCode = candidates.maxOf { it.info.code }
    val latest = candidates.filter { it.info.code == maxCode }
    val digests = latest.map { it.asset.digest?.lowercase() }.distinct()
    if (latest.size > 1 && (digests.any { it.isNullOrBlank() } || digests.size != 1)) {
        val chosen = choice?.let { saved -> latest.firstOrNull { candidate ->
            candidate.source.key == saved.sourceKey && candidate.info.code == saved.versionCode &&
                candidate.asset.digest?.equals(saved.digest, true) == true
        } }
        if (chosen != null) {
            val available = chosen.takeIf { it.source.error.isEmpty() } ?: latest.filter {
                it.source.error.isEmpty() && it.asset.digest.equals(chosen.asset.digest, true)
            }.minByOrNull { it.source.priority }
            return SourceResolution(available, partial = failed > 0, explicitChoice = true, notice = notice)
        }
        val reason = if (digests.any { it.isNullOrBlank() }) "SHA-256未確認" else "SHA-256不一致"
        return SourceResolution(null, "同じversionCodeのAPKが競合しています（$reason）。候補を明示選択するまで自動取得を停止しました。",
            partial = failed > 0, notice = notice)
    }
    return SourceResolution(latest.filter { it.source.error.isEmpty() }.minByOrNull { it.source.priority }, partial = failed > 0, notice = notice)
}

internal data class ForgejoRepoPage(val repos: List<RemoteRepo>, val more: Boolean)

internal class ForgejoDiscovery(
    private val server: String,
    private val owner: String,
    private val token: String,
    private val connect: (URL) -> HttpURLConnection = TlsCompatibility::open
) {
    private val base = normalizeServer(server)
    init {
        if (!owner.matches(Regex("[A-Za-z0-9_.-]{1,100}")) || owner in listOf(".", ".."))
            throw ImportFailure("Forgejoのowner名を確認してください。")
    }

    fun page(page: Int): RepoPage {
        val url = URL("$base/api/v1/user/repos?limit=50&page=$page")
        val connection = connect(url)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.useCaches = false
            connection.setRequestProperty("Authorization", "token $token")
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            if (status == 403) throw ForgejoEnumerationDenied(
                "Forgejoのrepo一括取得にはユーザー一覧の読取権限が必要です（HTTP 403）。" +
                    "限定repo PATは保存済みで、そのまま個別URL登録に利用できます。" +
                    "read:userや全repo権限の追加は必須ではありません。"
            )
            if (status == 401) throw ImportFailure("Forgejo認証が拒否されました（HTTP 401）。PATの期限・失効状態を確認してください。")
            if (status != 200) throw ImportFailure("Forgejo repo列挙に失敗しました（HTTP $status）。通信状態とサーバー設定を確認してください。")
            val rows = JSONArray(connection.inputStream.use { input ->
                val out = ByteArrayOutputStream(); transfer(input, out, 8L * 1024 * 1024); out.toString("UTF-8")
            })
            val repos = (0 until rows.length()).mapNotNull { index ->
                val row = rows.getJSONObject(index)
                val full = remoteRepoName(row.getString("full_name"))
                if (!full.substringBefore('/').equals(owner, true)) null else RemoteRepo(row.getLong("id"), full)
            }
            val more = rows.length() == 50 || connection.getHeaderField("Link").orEmpty().contains("rel=\"next\"")
            return RepoPage(repos, more)
        } finally { connection.disconnect() }
    }

    fun repository(raw: String): RemoteRepo {
        rejectCredentialUrl(raw)
        val name = if (raw.trim().startsWith("https://")) {
            val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: throw ImportFailure("Forgejo repo URLを確認してください。")
            val root = URI(base)
            if (!uri.host.equals(root.host, true) || uri.port !in listOf(-1,443) || uri.rawUserInfo != null ||
                uri.rawQuery != null || uri.rawFragment != null || !uri.rawPath.startsWith(root.rawPath.trimEnd('/') + "/"))
                throw ImportFailure("登録済みForgejo接続先のrepo URLを指定してください。")
            remoteRepoName(uri.rawPath.removePrefix(root.rawPath.trimEnd('/')).trim('/').split('/').take(2).joinToString("/"))
        } else remoteRepoName(raw.trim())
        if (!name.substringBefore('/').equals(owner, true)) throw ImportFailure("設定したowner配下のrepoを指定してください。")
        val connection = connect(URL("$base/api/v1/repos/$name"))
        try {
            connection.instanceFollowRedirects = false; connection.connectTimeout = 10000; connection.readTimeout = 15000
            connection.useCaches = false; connection.setRequestProperty("Authorization", "token $token")
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            if (status != 200) throw ImportFailure("Forgejo repoを確認できません（HTTP $status）。read:repository権限を確認してください。")
            val out = ByteArrayOutputStream(); connection.inputStream.use { transfer(it, out, 2L * 1024 * 1024) }
            val row = JSONObject(out.toString("UTF-8"))
            val actual = remoteRepoName(row.getString("full_name"))
            if (actual != name) throw ImportFailure("Forgejo repoの同一性を確認できません。")
            return RemoteRepo(row.getLong("id"), actual)
        } finally { connection.disconnect() }
    }
}
