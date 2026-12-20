package jp.xiaqui.artifact

import android.content.Context
import java.io.File

internal const val APK_INSPECTION_FAILED = "APK検査失敗"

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
internal data class ReleaseBrowseResult(val releases: List<StoreRelease>, val errors: List<String>)
internal sealed interface InstalledAcceptance {
    data object Current : InstalledAcceptance
    data object Unconfirmed : InstalledAcceptance
    data class Saved(val file: File, val target: ReleaseNotesTarget) : InstalledAcceptance
}

internal class StoreService(private val context: Context, val catalog: Catalog,
    private val api: GitHubReleases = GitHubReleases(StoredAuth(context), GitHubRateLimits.app),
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
    private val installedBaseDigest by lazy {
        val app = context.applicationInfo
        if (app.splitSourceDirs.isNullOrEmpty()) runCatching { sha256File(File(app.sourceDir)) }.getOrNull() else null
    }

    internal class CheckedDownload : java.io.Closeable {
        internal data class Payload(val asset: ReleaseApk, val file: File, val info: ApkInfo,
            val proofs: List<ReleaseBinding>)
        internal var payload: Payload? = null
            private set

        fun keep(asset: ReleaseApk, staged: File, info: ApkInfo, proofs: List<ReleaseBinding>,
            choice: SourceChoice?) {
            val prior = payload
            if (prior != null && (prior.info.code > info.code || prior.info.code == info.code &&
                    !(choice?.sourceKey == asset.sourceKey && choice.versionCode == info.code &&
                        asset.digest.equals(choice.digest, true)))) return
            val file = File(staged.parentFile, "checked-${staged.name}")
            if (staged.renameTo(file)) {
                prior?.file?.delete()
                payload = Payload(asset, file, info, proofs)
            }
        }

        override fun close() {
            payload?.file?.delete()
            payload = null
        }
    }

    private fun keepForUpdate(checked: CheckedDownload?, asset: ReleaseApk, file: File, info: ApkInfo,
        proofs: List<ReleaseBinding>, choice: SourceChoice? = null) {
        val local = if (checked == null) return else runCatching { installed(info.pkg) }.getOrNull()
        if (updateEligible(info, local, android.os.Build.VERSION.SDK_INT)) checked.keep(asset, file, info, proofs, choice)
    }

    private fun provider(source: DistributionSource): ReleaseProvider = when (source.provider) {
        PROVIDER_GITHUB -> githubProvider
        PROVIDER_FORGEJO -> forgejoProvider
        else -> throw ImportFailure("未対応の配布元です。")
    }
    private fun source(r: Registration, asset: ReleaseApk): DistributionSource = catalog.sources(r)
        .firstOrNull { it.approved && (it.key == asset.sourceKey ||
            r.sources.isEmpty() && asset.sourceKey == "github" && it.provider == PROVIDER_GITHUB) }
        ?: throw ImportFailure("APKの配布元を確認できません。更新確認をやり直してください。")

    private fun trackedReleaseIds(source: DistributionSource): Set<Long> =
        shelf.trackedReleaseIds(integrity.sourceKey(source))

    private fun binding(origin: DistributionSource, asset: ReleaseApk) =
        ReleaseBinding(integrity.sourceKey(origin), asset.releaseId, asset.id, asset.name, asset.checksum,
            acceptance = asset.acceptance)

    private fun rememberChecksumChanges(source: DistributionSource, previous: List<StoreRelease>,
        fresh: List<StoreRelease>, includePreviews: Boolean, error: String) {
        val observed = fresh.associateBy { it.id }
        val failedRelease = if (CHECKSUM_ERROR in error) previous.normalReleases().firstOrNull { checkedPreviews(source.freshnessContext, includePreviews) || !it.preview } else null
        for (release in previous) for (asset in release.assets) {
            if (asset.checksum == null) continue
            val observedRelease = observed[release.id]
            val next = observedRelease?.assets?.firstOrNull { it.id == asset.id }
            val attachmentChanged = observedRelease?.assetsComplete == true &&
                (next?.checksum != asset.checksum || asset.checksumDownloadDigest != null &&
                    next?.checksumDownloadDigest != asset.checksumDownloadDigest)
            if (attachmentChanged || release == failedRelease && reportedChecksumFailure(error, asset.name)) {
                integrity.reject(binding(source, asset))
            }
        }
    }

    private fun failedSourceProofs(r: Registration, origin: DistributionSource, asset: ReleaseApk): List<ReleaseBinding> {
        val digest = asset.digest ?: return emptyList()
        if (r.sources.isEmpty() || r.visible.firstOrNull()?.assets?.contains(asset) != true) return emptyList()
        val ranked = catalog.sources(r).sortedBy { it.priority }
        val preferred = ranked.takeWhile { it.key != origin.key }.map { it.key }.toSet()
        return ranked.mapNotNull { candidate ->
            if (!candidate.approved || candidate.key == origin.key || candidate.error.isEmpty() ||
                candidate.key !in preferred && candidate.key != r.sourceChoice?.sourceKey) return@mapNotNull null
            val expected = candidate.history.normalReleases().firstOrNull { r.previews || !it.preview }?.assets?.singleOrNull()
                ?: return@mapNotNull null
            val prior = binding(candidate, expected)
            if (!digest.equals(expected.digest, true) ||
                prior.list == null && !integrity.needed(prior.source, prior.releaseId)) return@mapNotNull null
            integrity.offlineProof(prior, digest)
                ?: throw ChecksumFailure("予備配布元への切替に必要な元のAPKの期待値を確認できません。")
        }
    }

    private fun findFallback(r: Registration, primary: DistributionSource, asset: ReleaseApk,
        digest: String, allowed: () -> Unit): Pair<DistributionSource, ReleaseApk>? {
        if (asset.acceptance != null) return null
        val sources = catalog.sources(r)
        fallbackAsset(sources, primary.key, asset, digest)?.let { return it }
        for (origin in sources.filter { it.approved && it.key != primary.key }.sortedBy { it.priority }) {
            allowed()
            val match = try {
                provider(origin).findAsset(origin, allowed) { candidate ->
                    candidate.digest?.equals(digest, ignoreCase = true)
                        ?: (integrity.offlineProof(binding(origin, candidate), digest) != null)
                }
            } catch (e: Exception) {
                if (e is InterruptedException || e is UpdateDeferred) throw e
                continue
            }
            if (match != null) return origin to match
        }
        return null
    }

    private fun <T> fetch(r: Registration, asset: ReleaseApk, allowed: () -> Unit = {}, progress: (String) -> Unit = {},
        apply: (File, ApkInfo, List<ReleaseBinding>) -> T): T {
        if (temp.usableSpace < asset.size + 4L * 1024 * 1024) throw ImportFailure("端末の空き容量が不足しています。")
        val staged = File.createTempFile("release-", ".apk", temp)
        try {
            val primary = source(r, asset)
            val requested = binding(primary, asset)
            if (requested.list == null && integrity.needed(requested.source, requested.releaseId))
                throw ChecksumFailure("このReleaseには一覧が必要です。")
            val proofs = failedSourceProofs(r, primary, asset).toMutableList()
            var primaryProof: ReleaseBinding? = null
            fun verify(origin: DistributionSource, apk: ReleaseApk): ReleaseBinding =
                integrity.verify(integrity.sourceKey(origin), apk, staged) {
                    if (origin.provider == PROVIDER_GITHUB) githubProvider.checksum(origin, it, apk.checksumDownloadUrl, apk.checksumDownloadDigest, allowed)
                    else provider(origin).checksum(origin, it, allowed)
                }
            progress("APKを転送中…")
            try { provider(primary).download(primary, asset, staged, allowed) }
            catch (first: Exception) {
                if (first is InterruptedException || first is UpdateDeferred || first is ChecksumFailure) throw first
                val expected = asset.digest?.takeIf { it.length == 64 }
                val fallback = expected?.let { findFallback(r, primary, asset, it, allowed) }
                if (fallback == null) throw first
                staged.delete(); staged.createNewFile()
                provider(fallback.first).download(fallback.first, fallback.second, staged, allowed)
                if (sha256File(staged) != expected) throw ImportFailure("予備配布元のAPKが選択済みのSHA-256と一致しません。")
                proofs += verify(fallback.first, fallback.second)
                primaryProof = expected?.let { integrity.offlineProof(requested, it) }
            }
            progress("APKのハッシュ・署名・対応OSを確認中…")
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

    private fun retainedInspection(previous: List<StoreRelease>, history: List<StoreRelease>,
        inspected: Map<String, ApkInfo>, sameContext: Boolean, source: String): MutableMap<String, ApkInfo> {
        val old = previous.flatMap { it.assets }.associateBy { it.identity() }
        val retained = history.flatMap { it.assets }.filter { asset ->
            val prior = old[asset.identity()]
            val reusable = sameContext || asset.digest?.matches(Regex("[0-9a-fA-F]{64}")) == true &&
                asset.releaseId > 0 && asset.id > 0 &&
                (asset.checksum?.let { it.id > 0 } ?: !integrity.needed(source, asset.releaseId))
            reusable && prior != null && prior.acceptance == asset.acceptance && prior.name == asset.name && prior.releaseId == asset.releaseId &&
                prior.checksum == asset.checksum && prior.checksumDownloadDigest == asset.checksumDownloadDigest
        }.map { it.identity() }.toSet()
        return inspected.filterKeys(retained::contains).toMutableMap()
    }

    private fun noteAuthVersion(source: DistributionSource): String =
        if (source.provider == PROVIDER_GITHUB) vault.githubVersion(source.repository)
        else vault.recordVersion("@source:${source.authKey.ifBlank { source.key }}")

    private fun freshnessContext(r: Registration, source: DistributionSource): String =
        listOf(source.key, source.repository, source.authKey, r.previews, noteAuthVersion(source)).joinToString("|")

    fun refreshOnNetwork(r: Registration, checked: CheckedDownload? = null, progress: (String) -> Unit = {},
        network: () -> NetworkState = { networkState(context) }, checkActive: () -> Unit = {}) {
        refresh(r, inspectApks = downloadAllowed(network(), wifiOnly = true, override = false), checked = checked,
            progress = progress, checkActive = checkActive) {
            checkActive()
            val state = network()
            if (!downloadAllowed(state, wifiOnly = true, override = false))
                throw UpdateDeferred("APK解析を保留：${state.description}")
        }
    }

    fun refresh(r: Registration, inspectApks: Boolean = true, checked: CheckedDownload? = null,
        progress: (String) -> Unit = {}, checkActive: () -> Unit = {}, inspectAllowed: () -> Unit = {}) {
        if (r.sources.isNotEmpty()) { refreshSources(r, inspectApks, checked, progress, checkActive, inspectAllowed); return }
        try {
            val source = catalog.sources(r).single()
            val config = freshnessContext(r, source)
            val notesAuth = noteAuthVersion(source)
            val tracked = trackedReleaseIds(source)
            progress("Release一覧を取得中…")
            checkActive()
            val history = api.current(r.link, r.previews, r.history, tracked)
            rememberChecksumChanges(source, r.history, history, r.previews, r.error)
            integrity.observe(integrity.github(r.repo), history)
            val known = retainedInspection(r.history, history, r.inspected, r.freshnessContext == config, integrity.github(r.repo))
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
                try {
                    known[a.identity()] = fetch(r, a, inspectAllowed, progress) { file, info, proofs ->
                        if (latest?.assets?.size == 1) keepForUpdate(checked, a, file, info, proofs)
                        info
                    }
                }
                catch (e: Exception) {
                    if (e is InterruptedException) throw e
                    if (e is ChecksumFailure && CHECKSUM_ERROR in storeError(e)) integrity.reject(binding(source, a))
                    errors += "${a.name}: ${storeError(e)}"
                }
            }
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val now = System.currentTimeMillis()
            if (latest != null && catalog.get(r.repo)?.revision == r.revision)
                rememberReleaseNote(ReleaseNoteObservation(source, notesAuth, latest))
            catalog.update(r) {
                it.copy(history = history, checked = now, fetched = now, freshnessContext = config,
                    error = errors.joinToString("\n", prefix = if (errors.isEmpty()) "" else "$APK_INSPECTION_FAILED · "), inspected = known,
                    appIdentity = it.appIdentity ?: knownAppIdentity(known.values))
            }
        } catch (e: Exception) {
            if (e is InterruptedException) throw e
            catalog.update(r) { it.copy(error = storeError(e), checked = System.currentTimeMillis()) }
        }
    }

    fun discoverForgejo(connection: SourceConnection, token: String, allowed: () -> Unit): ForgejoDiscoveryReport {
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
                candidateFor(connection, repo, allowed)?.let(candidates::add)
            } catch (e: Exception) {
                if (e is InterruptedException) throw e
                held += "${repo.name}: ${storeError(e)}"
            }
        }
        return ForgejoDiscoveryReport(candidates, held, repos.distinctBy { it.id }.size)
    }

    fun discoverForgejoRepo(connection: SourceConnection, token: String, raw: String, allowed: () -> Unit): ForgejoDiscoveryReport {
        if (vault.tokenForSource(connection.key) != token) throw InterruptedException()
        val repo = ForgejoDiscovery(connection.server, connection.owner, token).repository(raw)
        return try {
            val candidate = candidateFor(connection, repo, allowed)
            ForgejoDiscoveryReport(candidate?.let(::listOf).orEmpty(), emptyList(), 1)
        } catch (e: Exception) {
            if (e is InterruptedException) throw e
            ForgejoDiscoveryReport(emptyList(), listOf("${repo.name}: ${storeError(e)}"), 1)
        }
    }

    private fun candidateFor(connection: SourceConnection, repo: RemoteRepo, allowed: () -> Unit): ForgejoCandidate? {
        val identity = sourceIdentity(PROVIDER_FORGEJO, connection.server, repo.id)
        var source = DistributionSource(identity.key, PROVIDER_FORGEJO, connection.server, repo.id, repo.name,
            priority = 0, authKey = connection.key)
        val registered = catalog.findSource(source.key)
        val prior = registered?.let { catalog.sources(it).firstOrNull { row -> row.key == source.key } }
        source = source.copy(history = prior?.history.orEmpty())
        var history = forgejoProvider.current(source, includePreviews = registered?.previews != false,
            tracked = trackedReleaseIds(source))
        integrity.observe(integrity.sourceKey(source), history)
        val release = history.normalReleases().firstOrNull { registered?.previews != false || !it.preview }
            ?: throw ImportFailure("通常APK配布履歴なし")
        val asset = release.assets.singleOrNull()
            ?: throw ImportFailure(if (release.assets.isEmpty()) "APK配布履歴なし" else "最新Releaseに複数APK")
        source = source.copy(history = history)
        val shadow = Registration("candidate", true, "candidate", sources = listOf(source))
        val parsed = fetch(shadow, asset, allowed) { file, info, _ -> info to sha256File(file) }
        val info = parsed.first
        if (info.signer.isBlank()) throw ImportFailure("APK署名を確認できません")
        val verified = asset.copy(digest = parsed.second)
        history = history.map { row -> row.copy(assets = row.assets.map { if (it.id == asset.id) verified else it }) }
        source = source.copy(inspected = mapOf(verified.identity() to info), checked = System.currentTimeMillis(),
            fetched = System.currentTimeMillis(), history = history)
        val existing = registered ?: catalog.findApp(info.pkg, info.signer)
        val knownSource = existing?.let { catalog.sources(it).firstOrNull { known -> known.key == source.key } }
        if (knownSource?.approved == true && knownSource.repository == source.repository && knownSource.authKey == source.authKey) return null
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

    private fun refreshSources(r: Registration, inspectApks: Boolean, checked: CheckedDownload?,
        progress: (String) -> Unit, checkActive: () -> Unit, inspectAllowed: () -> Unit) {
        var current = catalog.get(r.repo) ?: r
        val keys = catalog.sources(current).filter { it.approved }.sortedBy { it.priority }.map { it.key }
        val notes = mutableMapOf<String, ReleaseNoteObservation>()
        for (key in keys) {
            val original = catalog.sources(current).firstOrNull { it.key == key && it.approved } ?: continue
            var updated = original
            try {
                val config = freshnessContext(current, original)
                val notesAuth = noteAuthVersion(original)
                val tracked = trackedReleaseIds(original)
                progress("Release一覧を取得中…")
                checkActive()
                var history = provider(original).current(original, current.previews, tracked)
                rememberChecksumChanges(original, original.history, history, current.previews, original.error)
                integrity.observe(integrity.sourceKey(original), history)
                val sameContext = original.freshnessContext == config ||
                    (original.freshnessContext.isEmpty() && original.provider == PROVIDER_FORGEJO)
                val priorInfo = original.inspected
                val errors = mutableListOf<String>()
                history = history.map { release -> release.copy(assets = release.assets.map { asset ->
                    val previous = original.history.asSequence().flatMap { it.assets.asSequence() }
                        .firstOrNull { it.id == asset.id && it.size == asset.size && it.updated == asset.updated &&
                            it.releaseId == asset.releaseId && it.checksum == asset.checksum &&
                            (if (asset.digest == null) sameContext else it.digest == asset.digest) && priorInfo[it.identity()] != null && it.name == asset.name && it.checksumDownloadDigest == asset.checksumDownloadDigest }
                    if (previous?.digest != null) asset.copy(digest = previous.digest) else asset
                }) }
                val known = retainedInspection(original.history, history, priorInfo, sameContext, integrity.sourceKey(original))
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
                        val parsed = fetch(shadow, asset, inspectAllowed, progress) { file, info, proofs ->
                            val hash = sha256File(file)
                            if (latest?.assets?.size == 1) keepForUpdate(checked, asset.copy(digest = hash), file, info, proofs, current.sourceChoice)
                            info to hash
                        }
                        val verified = asset.copy(digest = parsed.second)
                        history = history.map { release -> release.copy(assets = release.assets.map { if (it.id == asset.id) verified else it }) }
                        known.remove(asset.identity())
                        known[verified.identity()] = parsed.first
                    } catch (e: Exception) {
                        if (e is InterruptedException) throw e
                        if (e is ChecksumFailure && CHECKSUM_ERROR in storeError(e)) integrity.reject(binding(original, asset))
                        errors += "${asset.name}: ${storeError(e)}"
                    }
                }
                val now = System.currentTimeMillis()
                val observed = history.normalReleases().firstOrNull { current.previews || !it.preview }
                if (observed?.note != null) notes[key] = ReleaseNoteObservation(original, notesAuth, observed)
                updated = original.copy(history = history, inspected = known, checked = now,
                    fetched = now, freshnessContext = config, error = errors.joinToString("\n", prefix = if (errors.isEmpty()) "" else "$APK_INSPECTION_FAILED · "))
            } catch (e: Exception) {
                if (e is InterruptedException) throw e
                updated = original.copy(checked = System.currentTimeMillis(), error = storeError(e))
            }
            current = catalog.replaceSourceState(current, updated)
        }
        val target = catalog.get(r.repo)?.let(::latestNotesTarget)
        val observation = target?.let { notes[it.source.key] }
        if (target != null && observation != null && releaseMatches(target.tag, target.binding, observation.release))
            rememberReleaseNote(observation)
    }

    private fun upgradeDescriptor(r: Registration, a: ReleaseApk, allowed: () -> Unit): Pair<Registration, ReleaseApk>? {
        if (!a.needsReleaseCheck) return null
        val origin = source(r, a)
        if (origin.provider != PROVIDER_GITHUB) return null
        val history = if (r.sources.isEmpty()) r.history else origin.history
        val release = history.singleOrNull { it.id == a.releaseId && a in it.assets }
            ?: throw ImportFailure("保存済みReleaseの同一性を確認できません。更新確認してください。")
        allowed()
        val fresh = try { api.enrich(ReleaseLink(origin.repository, release.tag, null, false), a) }
        catch (limit: GitHubRateLimitFailure) {
            // Keep the old descriptor pending. Its pinned download or a verified mirror can still work.
            return null
        }
        fun replace(rows: List<StoreRelease>) = rows.map { row ->
            if (row.id != release.id) row else row.copy(assets = row.assets.map { if (it == a) fresh else it })
        }
        return synchronized(repoDataLock) {
            val current = catalog.get(r.repo)
            if (current != r) throw UpdateDeferred("確認中に登録が変更されました。再試行してください。")
            val confirmedHistory = replace(history)
            integrity.observe(integrity.sourceKey(origin), confirmedHistory)
            val inspectionChanged = a.identity() != fresh.identity() || a.checksum != fresh.checksum ||
                a.checksumDownloadDigest != fresh.checksumDownloadDigest
            fun retained(info: Map<String, ApkInfo>) = if (inspectionChanged) info - a.identity() else info
            val updated = if (r.sources.isEmpty()) {
                catalog.update(r) { it.copy(history = confirmedHistory, inspected = retained(it.inspected)) }
                requireNotNull(catalog.get(r.repo))
            } else catalog.replaceSourceState(r, origin.copy(history = confirmedHistory, inspected = retained(origin.inspected)))
            updated to fresh
        }
    }

    /** Full history is fetched only for the detail screen and is never written to Catalog. */
    fun browseHistory(r: Registration): ReleaseBrowseResult {
        val releases = mutableListOf<StoreRelease>()
        val errors = mutableListOf<String>()
        catalog.sources(r).filter { it.approved }.sortedBy { it.priority }.forEach { source ->
            try {
                val noteContext = freshnessContext(r, source)
                val rows = if (source.provider == PROVIDER_GITHUB) githubProvider.browse(source) else provider(source).history(source)
                val reservedIds = source.history.filter { it.legacyAcceptance }.map { it.id }.toSet()
                releases += rows.normalReleases().filter { it.id !in reservedIds && (r.previews || !it.preview) }
                    .map { it.copy(viewedNoteContext = noteContext) }
            } catch (e: Exception) {
                if (e is InterruptedException) throw e
                errors += "${source.repository}: ${storeError(e)}"
            }
        }
        return ReleaseBrowseResult(releases.distinctBy { it.sourceKey to it.id }
            .sortedByDescending { it.published }, errors)
    }

    fun browseDetails(r: Registration, release: StoreRelease): StoreRelease {
        val source = catalog.sources(r).firstOrNull { it.approved && it.key == release.sourceKey }
            ?: throw ImportFailure("配布元が変更されました。履歴を再取得してください。")
        if (source.history.any { it.id == release.id && it.legacyAcceptance })
            throw ImportFailure("Releaseの分類が変更されました。履歴を再取得してください。")
        if (release.assetsComplete) return release
        val noteContext = freshnessContext(r, source)
        return githubProvider.browseDetails(source, release).copy(viewedNoteContext = noteContext)
    }

    private fun persistedAsset(r: Registration, a: ReleaseApk): Boolean {
        val history = if (r.sources.isEmpty()) r.history else r.sources.flatMap { it.history }
        return history.any { release -> release.id == a.releaseId && release.assets.any { it.identity() == a.identity() } }
    }

    fun inspect(r: Registration, a: ReleaseApk, progress: (String) -> Unit = {}, browsing: Boolean = false, allowed: () -> Unit = {}): ApkInfo =
        synchronized(transferLock) {
        if (!browsing) upgradeDescriptor(r, a, allowed)?.let { (updated, fresh) ->
            return@synchronized inspect(updated, fresh, progress, browsing, allowed)
        }
        fetch(r, a, allowed, progress) { file, info, _ ->
        val verified = a.copy(digest = sha256File(file))
        if (browsing || !persistedAsset(r, a)) return@fetch info
        if (r.sources.isEmpty()) catalog.update(r) { current ->
            val history = current.history.map { release -> release.copy(
                assets = release.assets.map { if (it.id == a.id) verified else it }) }
            current.copy(history = history, inspected = current.inspected - a.identity() + (verified.identity() to info),
                appIdentity = current.appIdentity ?: knownAppIdentity(listOf(info)))
        }
        else {
            val current = catalog.get(r.repo) ?: r
            val source = catalog.sources(current).first { it.key == a.sourceKey }
            val history = source.history.map { release -> release.copy(assets = release.assets.map { if (it.id == a.id) verified else it }) }
            catalog.replaceSourceState(current, source.copy(history = history, inspected = source.inspected + (verified.identity() to info)))
        }
        info
    } }

    fun saved(r: Registration, a: ReleaseApk): File? {
        val origin = source(r, a)
        return shelf.verified(r.repo, a, binding = binding(origin, a),
            requiredProofs = failedSourceProofs(r, origin, a), expectedInfo = r.inspected[a.identity()])
    }

    private data class ReleaseNoteObservation(val source: DistributionSource, val auth: String, val release: StoreRelease)

    private fun rememberReleaseNote(observation: ReleaseNoteObservation) {
        val (source, auth, release) = observation
        val note = release.note ?: return
        val asset = release.assets.singleOrNull() ?: return
        if (asset.releaseId != release.id || !source.approved || auth != noteAuthVersion(source)) return
        val key = releaseNoteKey(source, binding(source, asset), release.tag, auth)
        releaseNoteRequests.remember(key, NoteResult.Available(note))
    }

    fun latestNotesTarget(r: Registration): ReleaseNotesTarget? {
        if (!r.sourceSelectionCurrent) return null
        val release = r.visible.firstOrNull() ?: return null
        val asset = release.assets.singleOrNull() ?: return null
        if (asset.releaseId != release.id || release.id <= 0 || asset.id <= 0) return null
        val source = catalog.sources(r).singleOrNull {
            it.approved && (it.key == asset.sourceKey ||
                r.sources.isEmpty() && asset.sourceKey == PROVIDER_GITHUB && it.provider == PROVIDER_GITHUB)
        } ?: return null
        if (source.freshnessContext.isNotEmpty() && source.freshnessContext != freshnessContext(r, source)) return null
        return ReleaseNotesTarget(r.repo, source, binding(source, asset), release.tag, noteAuthVersion(source))
    }

    fun savedNotesTarget(file: File): ReleaseNotesTarget? {
        val reference = shelf.releaseReference(file) ?: return null
        val r = catalog.get(reference.repo) ?: return null
        val origin = catalog.sources(r).singleOrNull {
            it.approved && integrity.sameSource(integrity.sourceKey(it), reference.binding.source)
        } ?: return null
        return ReleaseNotesTarget(r.repo, origin, reference.binding, reference.tag, noteAuthVersion(origin))
    }

    fun installedAppDateAcceptance(r: Registration, installed: ApkInfo): InstalledAcceptance {
        if (installed.pkg != context.packageName || installed.signer.isBlank()) return InstalledAcceptance.Unconfirmed
        val digest = installedBaseDigest ?: return InstalledAcceptance.Unconfirmed
        val candidate = latestNotesTarget(r)
        val asset = r.visible.firstOrNull()?.assets?.singleOrNull()
        val info = asset?.let { r.inspected[it.identity()] }
        if (candidate != null && info != null && info.pkg == installed.pkg && info.code == installed.code &&
            info.signer == installed.signer && asset.digest.equals(digest, true)) return InstalledAcceptance.Current
        val file = shelf.installedReleaseFile(r.repo, installed, digest) ?: return InstalledAcceptance.Unconfirmed
        val target = savedNotesTarget(file) ?: return InstalledAcceptance.Unconfirmed
        if (target.source.freshnessContext.isNotEmpty() &&
            target.source.freshnessContext != freshnessContext(r, target.source)) return InstalledAcceptance.Unconfirmed
        if (candidate?.key == target.key) {
            return if (asset?.digest == null || asset.digest.equals(digest, true)) InstalledAcceptance.Current
            else InstalledAcceptance.Unconfirmed
        }
        return InstalledAcceptance.Saved(file, target)
    }

    fun rememberViewedNote(file: File, release: StoreRelease, asset: ReleaseApk) {
        val context = release.viewedNoteContext ?: return
        val body = release.body.takeIf { it.isNotBlank() } ?: return
        val target = savedNotesTarget(file) ?: return
        val registration = catalog.get(target.repo) ?: return
        if (release.sourceKey != target.source.key || asset.sourceKey != target.source.key ||
            asset.releaseId != target.binding.releaseId || asset.id != target.binding.assetId ||
            asset.name != target.binding.name || !releaseMatches(target.tag, target.binding, release) ||
            context != freshnessContext(registration, target.source) || target.auth != noteAuthVersion(target.source)) return
        val note = ReleaseNoteText(body.take(RELEASE_NOTE_LIMIT), body.length > RELEASE_NOTE_LIMIT)
        releaseNoteRequests.remember(target.key, NoteResult.Available(note)) { it is NoteResult.Available }
    }

    fun loadReleaseNote(target: ReleaseNotesTarget): NoteResult {
        fun stillAuthorized(): Boolean {
            val r = catalog.get(catalog.canonical(target.repo)) ?: return false
            val origin = catalog.sources(r).singleOrNull {
                it.approved && it.key == target.source.key && it.repository == target.source.repository &&
                    it.authKey == target.source.authKey
            } ?: return false
            return noteAuthVersion(origin) == target.auth
        }
        if (!stillAuthorized()) return NoteResult.Failed
        val release = try {
            provider(target.source).releaseNotes(target.source, target.binding, target.tag)
        } catch (e: Exception) {
            if (e is InterruptedException) throw e
            return NoteResult.Failed
        }
        if (!stillAuthorized()) return NoteResult.Failed
        if (!releaseMatches(target.tag, target.binding, release)) return NoteResult.Missing
        return release.note?.let { NoteResult.Available(it) } ?: NoteResult.Missing
    }

    fun savedReleaseNotes(file: File): String? {
        val target = savedNotesTarget(file) ?: return null
        return (releaseNoteRequests.value(target.key) as? NoteResult.Available
            ?: loadReleaseNote(target) as? NoteResult.Available)?.note?.text?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun save(r: Registration, release: StoreRelease, a: ReleaseApk, onCleanup: (Int) -> Unit = {}, progress: (String) -> Unit = {}, browsing: Boolean = false, allowed: () -> Unit = {}): File = synchronized(transferLock) {
        if (catalog.get(r.repo)?.revision != r.revision)
            throw ImportFailure("登録が変更されたため、現在の配布物を確認してください。")
        saved(r, a)?.let {
            shelf.pin(it)
            if (browsing) runCatching { rememberViewedNote(it, release, a) }
            return@synchronized it
        }
        if (!browsing) upgradeDescriptor(r, a, allowed)?.let { (updated, fresh) ->
            return@synchronized save(updated, release, fresh, onCleanup, progress, browsing, allowed)
        }
        fetch(r, a, allowed, progress) { staged, info, proofs ->
            val expected = r.inspected[a.identity()]
            if (expected != null && (expected.pkg != info.pkg || expected.code != info.code || expected.signer != info.signer))
                throw ImportFailure("解析済みAPKと取得したpackageName・versionCode・署名が異なります。Release Assetを確認してください。")
            if (!browsing && persistedAsset(r, a))
                catalog.update(r) { it.copy(inspected = it.inspected + (a.identity() to info)) }
            synchronized(repoDataLock) {
                if (catalog.get(r.repo)?.revision != r.revision)
                    throw ImportFailure("登録が変更されたため保存を中止しました。現在の登録から再試行してください。")
                val providerName = if (source(r,a).provider == PROVIDER_GITHUB) "GitHub Release" else "Forgejo Release"
                progress("検証済みAPKを保存中…")
                shelf.save(staged, a.name, info, providerName, r.repo, release.tag, a, bindings = proofs,
                    onCleanup = onCleanup).also { if (browsing) runCatching { rememberViewedNote(it, release, a) } }
            }
        }
    }
    fun manualCandidates(): List<ManualUpdate> = catalog.names().mapNotNull { repo ->
        val registration = catalog.get(repo) ?: return@mapNotNull null
        if (registration.paused) return@mapNotNull null
        val update = manualUpdate(registration, android.os.Build.VERSION.SDK_INT, installed) ?: return@mapNotNull null
        runCatching { update.takeIf { saved(registration, update.asset) == null } }.getOrNull()
    }

    private class ManualApprovalChanged : UpdateDeferred("承認した更新対象が変更または一時停止されました。")

    fun prepareUpdate(r: Registration, checked: CheckedDownload? = null, approval: ManualUpdate? = null,
        allowed: () -> Unit): String = try {
        prepareUpdateLocked(r, checked, approval, allowed)
    } catch (e: ManualApprovalChanged) {
        "保留（${e.message}）"
    }

    private fun prepareUpdateLocked(r: Registration, checked: CheckedDownload?, approval: ManualUpdate?,
        allowed: () -> Unit): String = synchronized(transferLock) {
        fun stillApproved(): Boolean = approval == null || catalog.get(r.repo)?.let {
            !it.paused && manualUpdate(it, android.os.Build.VERSION.SDK_INT, installed)?.matches(approval) == true
        } == true
        fun guardedAllowed() {
            if (!stillApproved()) throw ManualApprovalChanged()
            allowed()
        }
        if (!stillApproved()) return@synchronized "保留（承認した更新対象が変わりました）"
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
        upgradeDescriptor(r, asset, ::guardedAllowed)?.let { (updated, fresh) ->
            if (updated.sources.isEmpty()) return@synchronized prepareUpdate(updated, checked, approval, ::guardedAllowed)
            if (approval != null && !stillApproved()) return@synchronized "保留（承認した更新対象が変わりました）"
            if (!updated.sourceSelectionCurrent) inspect(updated, fresh, allowed = ::guardedAllowed)
            val current = catalog.get(r.repo)
            val candidate = current?.visible?.firstOrNull()?.assets?.singleOrNull()
            if (current == null || !unchangedRegistration(updated, current) || !current.sourceSelectionCurrent ||
                candidate?.sourceKey != fresh.sourceKey || candidate.releaseId != fresh.releaseId || candidate.id != fresh.id)
                return@synchronized "保留（配布元の選択結果を再確認してください）"
            return@synchronized prepareUpdate(current, checked, approval, ::guardedAllowed)
        }
        guardedAllowed()
        fun persist(staged: File, info: ApkInfo, proofs: List<ReleaseBinding>): String {
            if (!stillApproved()) return "保留（承認した更新対象が変わりました）"
            validate(info)
            return if (!updateEligible(info,local(info),android.os.Build.VERSION.SDK_INT)) "対象なし（導入状態・署名・対応OS）"
            else {
                guardedAllowed()
                val providerName = if (source(r,asset).provider == PROVIDER_GITHUB) "GitHub Release" else "Forgejo Release"
                synchronized(repoDataLock) {
                    if (catalog.get(r.repo)?.revision != r.revision) throw UpdateDeferred("登録設定が変更されました。")
                    var removed = 0
                    shelf.save(staged, asset.name, info, providerName, r.repo, release.tag, asset,
                        automatic = true, bindings = proofs, onCleanup = { removed = it })
                    if (removed == 0) "取得成功" else "取得成功（古いAPKを${removed}件整理）"
                }
            }
        }
        val payload = checked?.payload
        if (payload != null && payload.asset == asset && payload.file.isFile &&
            payload.proofs.all(integrity::permits)) {
            val origin = source(r, asset)
            val required = failedSourceProofs(r, origin, asset)
            if (payload.proofs.containsAll(required))
                return@synchronized persist(payload.file, payload.info, payload.proofs)
        }
        if (!stillApproved()) return@synchronized "保留（承認した更新対象が変わりました）"
        fetch(r, asset, ::guardedAllowed, apply = ::persist)
    }
    fun delete(file: File) = shelf.delete(file)
    companion object { private val transferLock = Any(); private val tempLock = Any(); private var cleaned = false }
}


internal fun releaseNotesFor(tag: String, binding: ReleaseBinding, release: StoreRelease): String? {
    if (!releaseMatches(tag, binding, release)) return null
    return release.body.trim().take(16384).takeIf { it.isNotEmpty() }
}

internal fun releaseMatches(tag: String, binding: ReleaseBinding, release: StoreRelease) =
    release.id == binding.releaseId && release.tag == tag &&
        release.assets.count { it.id == binding.assetId && it.name == binding.name } == 1
