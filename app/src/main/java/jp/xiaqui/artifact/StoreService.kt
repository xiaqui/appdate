package jp.xiaqui.artifact

import android.content.Context
import java.io.File

internal fun storeError(e: Exception) = when {
    e is ForgejoEnumerationDenied -> e.message ?: "Forgejoのrepo一括取得を利用できません。"
    e is UpdateDeferred -> e.message ?: "取得を保留しました。"
    e is AssetConnectionFailure -> e.message.orEmpty()
    e is ImportFailure -> e.message ?: "APK取得失敗"
    e is java.util.zip.ZipException -> "破損APKです。"
    e is java.net.SocketTimeoutException || e is java.net.UnknownHostException -> "通信失敗。接続を確認し再試行してください。"
    e is java.io.IOException && e.message.orEmpty().contains("ENOSPC") -> "端末の空き容量が不足しています。"
    e is java.io.IOException -> "通信・ファイル読取に失敗しました。再試行してください。"
    else -> "APKまたはRelease情報を読み取れません。"
}
internal class ForgejoEnumerationDenied(message: String) : java.io.IOException(message)
internal data class ForgejoCandidate(val source: DistributionSource, val info: ApkInfo, val existingRepo: String?)
internal data class ForgejoDiscoveryReport(val candidates: List<ForgejoCandidate>, val held: List<String>, val fetched: Int) {
    val summary get() = "Forgejo repo取得 $fetched / 登録候補 ${candidates.size} / 保留 ${held.size}" +
        held.take(3).joinToString("") { "\n$it" }
}
internal data class ForgejoApprovalReport(val approved: List<Registration>, val failed: List<String>) {
    val summary get() = "Forgejo配布元 ${approved.size} 件を承認・初回確認 / ${failed.size} 件を保留" +
        failed.take(3).joinToString("") { "\n$it" }
}
internal class StoreService(private val context: Context, val catalog: Catalog,
    private val api: GitHubReleases = GitHubReleases(StoredAuth(context)),
    private val forgejoOverride: ReleaseProvider? = null,
    private val installed: (String) -> ApkInfo? = { Installation.installed(context,it) }) {
    private val vault = StoredAuth(context)
    private val githubProvider by lazy { GitHubProvider(api) }
    private val forgejoProvider by lazy { forgejoOverride ?: ForgejoProvider(vault::tokenForSource) }
    val shelf = SavedShelf(context)
    val integrity = ReleaseIntegrity(context)
    private val temp = File(context.cacheDir, "store-imports")
    init {
        synchronized(tempLock) {
            if (!cleaned) { temp.deleteRecursively(); cleaned = true }
            temp.mkdirs()
        }
    }
    private fun provider(source: DistributionSource): ReleaseProvider = when (source.provider) {
        PROVIDER_GITHUB -> githubProvider
        PROVIDER_FORGEJO -> forgejoProvider
        else -> throw ImportFailure("未対応の配布元です。")
    }
    private fun source(r: Registration, asset: ReleaseApk): DistributionSource = catalog.sources(r)
        .firstOrNull { it.key == asset.sourceKey || r.sources.isEmpty() && asset.sourceKey == "github" && it.provider == PROVIDER_GITHUB }
        ?: throw ImportFailure("APKの配布元を確認できません。更新確認をやり直してください。")

    private fun binding(origin: DistributionSource, asset: ReleaseApk) =
        ReleaseBinding(integrity.sourceKey(origin), asset.releaseId, asset.id, asset.name, asset.checksum,
            acceptance = asset.acceptance)

    private fun failedSourceProofs(r: Registration, origin: DistributionSource, asset: ReleaseApk): List<ReleaseBinding> {
        val digest = asset.digest ?: return emptyList()
        if (r.sources.isEmpty() || r.visible.firstOrNull()?.assets?.contains(asset) != true) return emptyList()
        return catalog.sources(r).mapNotNull { candidate ->
            if (!candidate.approved || candidate.key == origin.key || candidate.error.isEmpty() ||
                candidate.priority >= origin.priority && candidate.key != r.sourceChoice?.sourceKey) return@mapNotNull null
            val expected = candidate.history.normalReleases().firstOrNull { r.previews || !it.preview }?.assets?.singleOrNull()
                ?: return@mapNotNull null
            val prior = binding(candidate, expected)
            if (!digest.equals(expected.digest, true) ||
                prior.list == null && !integrity.needed(prior.source, prior.releaseId)) return@mapNotNull null
            integrity.offlineProof(prior, digest)
                ?: throw ChecksumFailure("予備配布元への切替に必要な元のAPKの期待値を確認できません。")
        }
    }

    private fun <T> fetch(r: Registration, asset: ReleaseApk, allowed: () -> Unit = {},
        apply: (File, ApkInfo, List<ReleaseBinding>) -> T): T {
        if (temp.usableSpace < asset.size + 4L * 1024 * 1024) throw ImportFailure("端末の空き容量が不足しています。")
        val staged = File.createTempFile("release-", ".apk", temp)
        try {
            val primary = source(r, asset)
            val requested = binding(primary, asset)
            if (asset.acceptance != null && asset.checksum == null)
                throw ChecksumFailure("検収版にはSHA256SUMSが必要です。")
            if (requested.list == null && integrity.needed(requested.source, requested.releaseId))
                throw ChecksumFailure("このReleaseには一覧が必要です。")
            val proofs = failedSourceProofs(r, primary, asset).toMutableList()
            var primaryProof: ReleaseBinding? = null
            fun verify(origin: DistributionSource, apk: ReleaseApk): ReleaseBinding =
                integrity.verify(integrity.sourceKey(origin), apk, staged) { provider(origin).checksum(origin, it, allowed) }
            try { provider(primary).download(primary, asset, staged, allowed) }
            catch (first: Exception) {
                if (first is InterruptedException || first is UpdateDeferred || first is ChecksumFailure) throw first
                val expected = asset.digest?.takeIf { it.length == 64 }
                val fallback = expected?.let { digest -> catalog.sources(r).asSequence()
                    .filter { it.approved && it.key != primary.key }
                    .sortedBy { it.priority }
                    .flatMap { candidate -> candidate.history.asSequence().flatMap { release -> release.assets.asSequence().map { candidate to it } } }
                    .firstOrNull { (_, other) -> other.digest?.equals(digest, true) == true }
                }
                if (fallback == null) throw first
                staged.delete(); staged.createNewFile()
                provider(fallback.first).download(fallback.first, fallback.second, staged, allowed)
                if (sha256File(staged) != expected) throw ImportFailure("予備配布元のAPKが選択済みのSHA-256と一致しません。")
                proofs += verify(fallback.first, fallback.second)
                primaryProof = expected?.let { integrity.offlineProof(requested, it) }
            }
            proofs += primaryProof ?: verify(primary, asset)
            val hashes = proofs.mapNotNull { it.expected }.distinct()
            if (hashes.size > 1 || hashes.singleOrNull()?.let { it != sha256File(staged) } == true)
                throw ChecksumFailure("配布元間で期待SHA-256が一致しません。")
            checkReleaseApk(staged)
            val info = Installation.describe(context, staged)
            if (info.signer.isEmpty()) throw ImportFailure("APKの署名を取得できません。")
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            integrity.remember(proofs)
            return apply(staged, info, proofs)
        } finally { staged.delete() }
    }

    fun refresh(r: Registration, inspectApks: Boolean = true, inspectAllowed: () -> Unit = {}) {
        if (r.sources.isNotEmpty()) { refreshSources(r, inspectApks, inspectAllowed); return }
        try {
            val history = retainRemovedAcceptance(api.history(r.link), r.history)
            integrity.observe(integrity.github(r.repo), history)
            val known = r.inspected.toMutableMap()
            val latest = history.normalReleases().firstOrNull { r.previews || !it.preview }
            val errors = mutableListOf<String>()
            if (inspectApks) for (a in latest?.assets.orEmpty().take(4)) {
                if (a.checksum == null && integrity.needed(integrity.github(r.repo), a.releaseId)) {
                    errors += "${a.name}: ${CHECKSUM_ERROR}このReleaseには一覧が必要です。"
                    continue
                }
                if (a.identity() in known && r.error.isEmpty() &&
                    r.history.any { prior -> prior.id == a.releaseId && prior.assets.any {
                        it.id == a.id && it.checksum == a.checksum
                    } }) continue
                try { known[a.identity()] = fetch(r, a, inspectAllowed) { _, meta, _ -> meta } }
                catch (e: Exception) {
                    if (e is InterruptedException) throw e
                    errors += "${a.name}: ${storeError(e)}"
                }
            }
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val now = System.currentTimeMillis()
            catalog.update(r) {
                val snapshot = if (errors.isEmpty() || it.fetched == 0L ||
                    errors.any { CHECKSUM_ERROR in it || CHECKSUM_UNAVAILABLE in it }) history else it.history
                val retained = snapshot.flatMap { release -> release.assets }.map { asset -> asset.identity() }.toSet()
                it.copy(history = snapshot, checked = now, fetched = if (errors.isEmpty()) now else it.fetched,
                    error = errors.joinToString("\n"), inspected = (it.inspected + known).filterKeys(retained::contains))
            }
        } catch (e: Exception) {
            if (e is InterruptedException) throw e
            catalog.update(r) { it.copy(error = storeError(e), checked = System.currentTimeMillis()) }
        }
    }

    fun discoverForgejo(connection: SourceConnection, token: String): ForgejoDiscoveryReport {
        if (connection.provider != PROVIDER_FORGEJO) throw ImportFailure("Forgejo接続先を確認してください。")
        val discovery = ForgejoDiscovery(connection.server, connection.owner, token)
        val repos = mutableListOf<RemoteRepo>()
        var page = 1
        while (true) {
            if (Thread.currentThread().isInterrupted || vault.tokenForSource(connection.key) != token) throw InterruptedException()
            val result = discovery.page(page)
            repos += result.repos
            if (!result.more) break
            if (page++ >= 10000) throw ImportFailure("Forgejo repo列挙を完了できませんでした。既存登録は保持しています。")
        }
        val candidates = mutableListOf<ForgejoCandidate>()
        val held = mutableListOf<String>()
        for (repo in repos.distinctBy { it.id }) {
            if (Thread.currentThread().isInterrupted || vault.tokenForSource(connection.key) != token) throw InterruptedException()
            try {
                candidateFor(connection, repo)?.let(candidates::add)
            } catch (e: Exception) {
                if (e is InterruptedException) throw e
                held += "${repo.name}: ${storeError(e)}"
            }
        }
        return ForgejoDiscoveryReport(candidates, held, repos.distinctBy { it.id }.size)
    }

    fun discoverForgejoRepo(connection: SourceConnection, token: String, raw: String): ForgejoDiscoveryReport {
        if (vault.tokenForSource(connection.key) != token) throw InterruptedException()
        val repo = ForgejoDiscovery(connection.server, connection.owner, token).repository(raw)
        return try {
            val candidate = candidateFor(connection, repo)
            ForgejoDiscoveryReport(candidate?.let(::listOf).orEmpty(), emptyList(), 1)
        } catch (e: Exception) {
            if (e is InterruptedException) throw e
            ForgejoDiscoveryReport(emptyList(), listOf("${repo.name}: ${storeError(e)}"), 1)
        }
    }

    private fun candidateFor(connection: SourceConnection, repo: RemoteRepo): ForgejoCandidate? {
        val identity = sourceIdentity(PROVIDER_FORGEJO, connection.server, repo.id)
        var source = DistributionSource(identity.key, PROVIDER_FORGEJO, connection.server, repo.id, repo.name,
            priority = 0, authKey = connection.key)
        var history = forgejoProvider.history(source)
        integrity.observe(integrity.sourceKey(source), history)
        val release = history.normalReleases().firstOrNull() ?: throw ImportFailure("通常APK配布履歴なし")
        val asset = release.assets.singleOrNull()
            ?: throw ImportFailure(if (release.assets.isEmpty()) "APK配布履歴なし" else "最新Releaseに複数APK")
        source = source.copy(history = history)
        val shadow = Registration("candidate", true, "candidate", sources = listOf(source))
        val parsed = fetch(shadow, asset) { file, info, _ -> info to sha256File(file) }
        val info = parsed.first
        if (info.signer.isBlank()) throw ImportFailure("APK署名を確認できません")
        val verified = asset.copy(digest = parsed.second)
        history = history.map { row -> row.copy(assets = row.assets.map { if (it.id == asset.id) verified else it }) }
        source = source.copy(inspected = mapOf(verified.identity() to info), checked = System.currentTimeMillis(),
            fetched = System.currentTimeMillis(), history = history)
        val existing = catalog.findSource(source.key) ?: catalog.findApp(info.pkg, info.signer)
        val knownSource = existing?.let { catalog.sources(it).firstOrNull { known -> known.key == source.key } }
        if (knownSource != null && knownSource.repository == source.repository && knownSource.authKey == source.authKey) return null
        return ForgejoCandidate(source, info, existing?.repo)
    }

    fun approveForgejo(candidates: List<ForgejoCandidate>): ForgejoApprovalReport {
        val approved = mutableListOf<Registration>()
        val failed = mutableListOf<String>()
        candidates.forEach { candidate ->
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            try {
                val existing = candidate.existingRepo?.let(catalog::get)
                approved += catalog.addSource(existing, candidate.source.copy(priority = 0, approved = true), candidate.info)
            } catch (e: ImportFailure) {
                failed += "${candidate.source.repository}: ${storeError(e)}"
            }
        }
        return ForgejoApprovalReport(approved, failed)
    }

    private fun refreshSources(r: Registration, inspectApks: Boolean, inspectAllowed: () -> Unit) {
        var current = catalog.get(r.repo) ?: r
        val keys = catalog.sources(current).filter { it.approved }.sortedBy { it.priority }.map { it.key }
        for (key in keys) {
            val original = catalog.sources(current).firstOrNull { it.key == key && it.approved } ?: continue
            var updated = original
            try {
                var history = retainRemovedAcceptance(provider(original).history(original), original.history)
                integrity.observe(integrity.sourceKey(original), history)
                val known = original.inspected.toMutableMap()
                val errors = mutableListOf<String>()
                history = history.map { release -> release.copy(assets = release.assets.map { asset ->
                    val previous = original.history.asSequence().flatMap { it.assets.asSequence() }
                        .firstOrNull { it.id == asset.id && it.size == asset.size && it.updated == asset.updated &&
                            it.releaseId == asset.releaseId && it.checksum == asset.checksum &&
                            (asset.digest == null || it.digest == asset.digest) && known[it.identity()] != null }
                    if (previous?.digest != null) asset.copy(digest = previous.digest) else asset
                }) }
                val latest = history.normalReleases().firstOrNull { current.previews || !it.preview }
                if (inspectApks) for (asset in latest?.assets.orEmpty().take(4)) {
                    val needsList = integrity.needed(integrity.sourceKey(original), asset.releaseId)
                    if (needsList && asset.checksum == null) {
                        errors += "${asset.name}: ${CHECKSUM_ERROR}このReleaseには一覧が必要です。"
                        continue
                    }
                    if (asset.identity() in known && original.error.isEmpty()) continue
                    try {
                        val shadow = current.copy(sources = catalog.sources(current).map { if (it.key == original.key) original.copy(history = history) else it })
                        val parsed = fetch(shadow, asset, inspectAllowed) { file, info, _ -> info to sha256File(file) }
                        val verified = asset.copy(digest = parsed.second)
                        history = history.map { release -> release.copy(assets = release.assets.map { if (it.id == asset.id) verified else it }) }
                        known.remove(asset.identity())
                        known[verified.identity()] = parsed.first
                    } catch (e: Exception) {
                        if (e is InterruptedException) throw e
                        errors += "${asset.name}: ${storeError(e)}"
                    }
                }
                val now = System.currentTimeMillis()
                updated = original.copy(history = history, inspected = known, checked = now,
                    fetched = if (errors.isEmpty()) now else original.fetched, error = errors.joinToString("\n"))
            } catch (e: Exception) {
                if (e is InterruptedException) throw e
                updated = original.copy(checked = System.currentTimeMillis(), error = storeError(e))
            }
            current = catalog.replaceSourceState(current, updated)
        }
    }

    fun inspect(r: Registration, a: ReleaseApk): ApkInfo = synchronized(transferLock) { fetch(r, a) { file, info, _ ->
        if (r.sources.isEmpty()) catalog.update(r) { it.copy(inspected = it.inspected + (a.identity() to info)) }
        else {
            val current = catalog.get(r.repo) ?: r
            val source = catalog.sources(current).first { it.key == a.sourceKey }
            val verified = a.copy(digest = sha256File(file))
            val history = source.history.map { release -> release.copy(assets = release.assets.map { if (it.id == a.id) verified else it }) }
            catalog.replaceSourceState(current, source.copy(history = history, inspected = source.inspected + (verified.identity() to info)))
        }
        info
    } }

    fun inspectAcceptances(r: Registration) = synchronized(transferLock) {
        var current = catalog.get(r.repo) ?: throw ImportFailure("登録が変更されました。開き直してください。")
        for (origin in catalog.sources(current).filter { it.approved }) {
            var history = origin.history
            val known = origin.inspected.toMutableMap()
            for (release in history.acceptanceReleases().filter { it.current && it.acceptance != null }) {
                val asset = release.assets.singleOrNull()
                if (asset == null) {
                    history = history.map { if (it.id == release.id) it.copy(acceptanceError = "検収ReleaseのAPKは1件である必要があります。") else it }
                    continue
                }
                if (asset.checksum == null) {
                    history = history.map { if (it.id == release.id) it.copy(acceptanceError = "検収版にSHA256SUMSがありません。") else it }
                    continue
                }
                try {
                    val shadow = current.copy(sources = catalog.sources(current).map {
                        if (it.key == origin.key) origin.copy(history = history) else it
                    })
                    val parsed = fetch(shadow, asset) { file, info, _ -> info to sha256File(file) }
                    val verified = asset.copy(digest = parsed.second)
                    known.remove(asset.identity())
                    known[verified.identity()] = parsed.first
                    history = history.map { row -> if (row.id == release.id) row.copy(
                        assets = listOf(verified), acceptanceError = "") else row }
                } catch (e: Exception) {
                    if (e is InterruptedException) throw e
                    history = history.map { if (it.id == release.id) it.copy(acceptanceError = storeError(e)) else it }
                }
            }
            if (r.sources.isEmpty()) {
                catalog.update(current) { it.copy(history = history, inspected = it.inspected + known) }
            } else {
                current = catalog.replaceSourceState(current, origin.copy(history = history, inspected = known))
            }
            current = catalog.get(r.repo) ?: current
        }
    }

    fun saved(r: Registration, a: ReleaseApk): File? {
        val origin = source(r, a)
        return shelf.verified(r.repo, a, binding = binding(origin, a),
            requiredProofs = failedSourceProofs(r, origin, a), expectedInfo = r.inspected[a.identity()])
    }
    fun save(r: Registration, release: StoreRelease, a: ReleaseApk, allowed: () -> Unit = {}): File = synchronized(transferLock) {
        if (catalog.get(r.repo)?.revision != r.revision)
            throw ImportFailure("登録が変更されたため、現在の配布物を確認してください。")
        saved(r, a)?.let { shelf.pin(it); return@synchronized it }
        fetch(r, a, allowed) { staged, info, proofs ->
            val expected = r.inspected[a.identity()]
            if (expected != null && (expected.pkg != info.pkg || expected.code != info.code || expected.signer != info.signer))
                throw ImportFailure("解析済みAPKと取得したpackageName・versionCode・署名が異なります。Release Assetを確認してください。")
            catalog.update(r) { it.copy(inspected = it.inspected + (a.identity() to info)) }
            synchronized(repoDataLock) {
                if (catalog.get(r.repo)?.revision != r.revision)
                    throw ImportFailure("登録が変更されたため保存を中止しました。現在の登録から再試行してください。")
                val providerName = if (source(r,a).provider == PROVIDER_GITHUB) "GitHub Release" else "Forgejo Release"
                shelf.save(staged, a.name, info, providerName, r.repo, release.tag, a, bindings = proofs)
            }
        }
    }
    fun prepareUpdate(r: Registration, allowed: () -> Unit): String = synchronized(transferLock) {
        if (r.error.isNotEmpty()) return@synchronized "保留（更新確認失敗）"
        if (r.sources.isNotEmpty() && !r.sourceSelectionCurrent) {
            return@synchronized if (r.sourceNotice.startsWith("全配布元の確認成功")) {
                "対象なし（今回の配布なし）"
            } else {
                "保留（今回の配布元候補を選択できません）"
            }
        }
        val release=r.visible.firstOrNull() ?: return@synchronized "対象なし"
        val asset=release.assets.singleOrNull() ?: return@synchronized "保留（複数APK・手動選択が必要）"
        val known=r.inspected[asset.identity()]
        fun local(info: ApkInfo) = runCatching { installed(info.pkg) }.getOrNull()
        if (known?.sdkChecked == true && known.sdk.min == 0) return@synchronized "保留（対応OS不明・APK詳細で再解析可能）"
        if (known != null && known.sdk.min > 0 && !updateEligible(known,local(known),android.os.Build.VERSION.SDK_INT))
            return@synchronized "対象なし（導入状態・署名・対応OS）"
        fun validate(info: ApkInfo) {
            if (known != null && (known.pkg!=info.pkg || known.code!=info.code || known.signer!=info.signer))
                throw ImportFailure("解析済みAPKと取得したパッケージ・版・署名が異なります。")
            if (catalog.get(r.repo)?.revision != r.revision) throw ImportFailure("登録設定が変更されたため取得を保留しました。")
            catalog.update(r) { it.copy(inspected=it.inspected+(asset.identity() to info)) }
        }
        saved(r,asset)?.let { file ->
            val info=Installation.describe(context,file); validate(info)
            if (updateEligible(info,local(info),android.os.Build.VERSION.SDK_INT)) {
                shelf.markPending(file)
                return@synchronized "保存済み"
            }
            return@synchronized "対象なし（保存済みAPKを照合）"
        }
        allowed()
        fetch(r,asset,allowed) { staged, info, proofs ->
            validate(info)
            if (!updateEligible(info,local(info),android.os.Build.VERSION.SDK_INT)) "対象なし（導入状態・署名・対応OS）"
            else {
                allowed()
                val providerName = if (source(r,asset).provider == PROVIDER_GITHUB) "GitHub Release" else "Forgejo Release"
                shelf.save(staged,asset.name,info,providerName,r.repo,release.tag,asset,automatic=true,bindings=proofs)
                "取得成功"
            }
        }
    }
    fun delete(file: File) = shelf.delete(file)
    companion object { private val transferLock = Any(); private val tempLock = Any(); private var cleaned = false }
}
