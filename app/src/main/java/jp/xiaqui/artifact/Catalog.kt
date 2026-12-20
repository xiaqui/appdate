package jp.xiaqui.artifact

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.util.UUID

internal data class StoreRelease(val id: Long, val tag: String, val published: String,
    val preview: Boolean, val assets: List<ReleaseApk>, val commit: String = "", val sourceKey: String = "github",
    val acceptance: AcceptanceRef? = null, val acceptanceError: String = "", val current: Boolean = true,
    /** Browsing-only release notes. CatalogCodec deliberately does not persist this field. */
    val body: String = "", val assetsComplete: Boolean = true, val name: String = "",
    val note: ReleaseNoteText? = null, val viewedNoteContext: String? = null)
internal data class ApkInfo(val pkg: String, val label: String, val version: String, val code: Long, val signer: String, val sdk: ApkSdk = ApkSdk(), val sdkChecked: Boolean = false) {
    val summary get() = "$label · $pkg\n$version ($code)"
}
internal data class AppIdentity(val pkg: String, val signer: String)
internal fun knownAppIdentity(infos: Collection<ApkInfo>): AppIdentity? = infos
    .map { AppIdentity(it.pkg, it.signer) }.filter { it.signer.isNotBlank() }.distinct().singleOrNull()
internal data class DistributionSource(
    val key: String,
    val provider: String,
    val server: String,
    val repositoryId: Long,
    val repository: String,
    val priority: Int,
    val authKey: String = "",
    val approved: Boolean = true,
    val fetched: Long = 0,
    val checked: Long = 0,
    val error: String = "",
    val history: List<StoreRelease> = emptyList(),
    val inspected: Map<String, ApkInfo> = emptyMap(),
    val freshnessContext: String = ""
)

internal data class SourceChoice(val sourceKey: String, val versionCode: Long, val digest: String)

internal data class Registration(val repo: String, val previews: Boolean, val revision: String,
    val fetched: Long = 0, val error: String = "", val history: List<StoreRelease> = emptyList(),
    val inspected: Map<String, ApkInfo> = emptyMap(), val checked: Long = 0, val githubId: Long = 0,
    val sources: List<DistributionSource> = emptyList(), val sourceChoice: SourceChoice? = null,
    val sourceNotice: String = "", val sourceSelectionCurrent: Boolean = true, val refreshBaseRevision: String? = null,
    val appIdentity: AppIdentity? = null, val freshnessContext: String = "", val paused: Boolean = false) {
    val link get() = ReleaseLink(repo, null, null, true)
    val visible get() = history.normalReleases().filter { previews || !it.preview }
}
internal fun ReleaseApk.legacyIdentity() = "$id:$size:${digest.orEmpty()}:$updated"
internal fun ReleaseApk.identity() = "${sourceKey.ifBlank { "github" }}:${legacyIdentity()}"

internal fun repoName(raw: String): String {
    rejectCredentialUrl(raw)
    val value = raw.trim()
    val slug = if (value.startsWith("https://")) {
        val uri = runCatching { URI(value) }.getOrNull() ?: throw ImportFailure("GitHub URLを確認してください。")
        if (!uri.host.equals("github.com", true) || uri.rawUserInfo != null || uri.port != -1)
            throw ImportFailure("github.comのURLを指定してください。")
        uri.rawPath.trim('/').split('/').take(2).joinToString("/")
    } else value
    val parts = slug.split('/')
    if (parts.size != 2 || parts.any { !it.matches(Regex("[A-Za-z0-9_.-]{1,100}")) || it in listOf(".", "..") })
        throw ImportFailure("owner/repo または GitHub URLを指定してください。")
    return slug.lowercase()
}

internal fun compareInstalled(candidate: ApkInfo, installed: ApkInfo?, absenceKnown: Boolean): String = when {
    installed == null -> if (absenceKnown) "未導入" else "判定不能"
    candidate.pkg != installed.pkg -> "判定不能"
    candidate.signer.isBlank() || installed.signer.isBlank() -> "判定不能（署名を取得できません）"
    candidate.signer != installed.signer -> "署名不一致の可能性"
    candidate.code > installed.code -> "更新候補"
    candidate.code == installed.code -> "同一版"
    else -> "旧版（ダウングレード制限）"
}

private fun <T> JSONArray.mapRows(read: (JSONObject) -> T) = (0 until length()).map { read(getJSONObject(it)) }
private fun ApkInfo.json() = JSONObject().put("package", pkg).put("label", label).put("version", version)
    .put("code", code).put("signer", signer).put("sdkChecked",sdkChecked).put("minSdk",sdk.min).put("targetSdk",sdk.target).put("maxSdk",sdk.max)
private fun metadata(j: JSONObject) = ApkInfo(j.getString("package"), j.getString("label"),
    j.getString("version"), j.getLong("code"), j.getString("signer"), ApkSdk(j.optInt("minSdk"),j.optInt("targetSdk"),j.optInt("maxSdk")),j.optBoolean("sdkChecked"))

private fun releaseJson(release: StoreRelease): JSONObject {
    val assets = JSONArray()
    release.assets.forEach { a -> assets.put(JSONObject().put("id", a.id).put("name", a.name)
        .put("size", a.size).put("digest", a.digest).put("updated", a.updated).put("sourceKey", a.sourceKey)
        .put("needsReleaseCheck", a.needsReleaseCheck).put("downloadUrl", a.downloadUrl).put("checksumDownloadUrl", a.checksumDownloadUrl)
        .put("checksumDownloadDigest", a.checksumDownloadDigest).put("releaseId", a.releaseId).put("checksum", a.checksum?.json())
        .put("acceptance", a.acceptance?.let { JSONObject().put("pullRequest", it.pullRequest).put("sourceSha", it.sourceSha) })) }
    return JSONObject().put("id", release.id).put("tag", release.tag).put("published", release.published)
        .put("commit", release.commit).put("preview", release.preview).put("sourceKey", release.sourceKey).put("assets", assets)
        .put("acceptance", release.acceptance?.let { JSONObject().put("pullRequest", it.pullRequest).put("sourceSha", it.sourceSha) })
        .put("acceptanceError", release.acceptanceError).put("current", release.current)
        .apply { if (!release.assetsComplete) put("assetsComplete", false) }
}

private fun release(j: JSONObject): StoreRelease {
    val sourceKey = j.optString("sourceKey", "github")
    val tag = j.getString("tag")
    val commit = j.optString("commit")
    val storedAcceptance = j.optJSONObject("acceptance")?.let {
        AcceptanceRef(it.getLong("pullRequest"), it.getString("sourceSha"))
    }
    val migratedClassification = if (storedAcceptance == null) classifyAcceptance(tag, commit)
        else AcceptanceClassification(storedAcceptance)
    val acceptance = storedAcceptance ?: migratedClassification.ref
    val assets = j.getJSONArray("assets").mapRows { a -> ReleaseApk(a.getLong("id"), a.getString("name"),
            a.getLong("size"), a.optString("digest").ifEmpty { null }, a.optString("updated"),
            a.optString("sourceKey", sourceKey), a.optString("downloadUrl"), a.optLong("releaseId").let { if (it == 0L && !a.has("needsReleaseCheck")) j.getLong("id") else it },
            a.optJSONObject("checksum")?.let(::checksumAsset), a.optJSONObject("acceptance")?.let {
                AcceptanceRef(it.getLong("pullRequest"), it.getString("sourceSha"))
            } ?: acceptance, a.optString("checksumDownloadUrl"), a.optString("checksumDownloadDigest").ifBlank { null },
            a.optBoolean("needsReleaseCheck", a.optString("downloadUrl").isBlank() || a.optString("digest").isBlank() ||
                a.optJSONObject("checksum") != null && (a.optString("checksumDownloadDigest").isBlank() ||
                    a.optString("checksumDownloadUrl").isBlank()))) }
    val storedError = j.optString("acceptanceError")
    val acceptanceError = storedError.ifEmpty { acceptanceContractError(migratedClassification, assets) }
    return StoreRelease(j.getLong("id"), tag, j.getString("published"), j.getBoolean("preview"),
        assets, commit, sourceKey, acceptance, acceptanceError, j.optBoolean("current", true), assetsComplete = j.optBoolean("assetsComplete", true))
}

internal object CatalogCodec {
    fun encode(r: Registration): String {
        val primary = r.history.firstOrNull()
        val shared = primary?.let { first ->
            r.sources.firstOrNull { source ->
                source.key == first.sourceKey && source.inspected == r.inspected &&
                    first in source.history && listOf(first) + source.history.filter { it.id != first.id } == r.history
            }
        }
        val histories = JSONArray()
        val inspected = JSONObject()
        if (shared == null) {
            r.history.forEach { histories.put(releaseJson(it)) }
            r.inspected.forEach { (key, info) -> inspected.put(key, info.json()) }
        }
        val sources = JSONArray()
        r.sources.forEach { source ->
            val sourceHistory = JSONArray(); source.history.forEach { sourceHistory.put(releaseJson(it)) }
            val sourceInspected = JSONObject(); source.inspected.forEach { (key, info) -> sourceInspected.put(key, info.json()) }
            sources.put(JSONObject().put("key", source.key).put("provider", source.provider).put("server", source.server)
                .put("repositoryId", source.repositoryId).put("repository", source.repository).put("priority", source.priority)
                .put("authKey", source.authKey).put("freshnessContext", source.freshnessContext)
                .put("approved", source.approved).put("fetched", source.fetched).put("checked", source.checked)
                .put("error", source.error).put("history", sourceHistory).put("inspected", sourceInspected))
        }
        return JSONObject().put("repo", r.repo).put("previews", r.previews).put("revision", r.revision)
            .put("freshnessContext", r.freshnessContext).put("githubId", r.githubId).put("checked", r.checked).put("fetched", r.fetched).put("error", r.error)
            .put("history", histories).put("inspected", inspected).put("sources", sources)
            .put("historySource", shared?.key).put("historyFirstId", if (shared == null) null else primary?.id)
            .put("sourceChoice", r.sourceChoice?.let { JSONObject().put("sourceKey", it.sourceKey)
                .put("versionCode", it.versionCode).put("digest", it.digest) })
            .put("sourceNotice", r.sourceNotice).put("sourceSelectionCurrent", r.sourceSelectionCurrent)
            .put("paused", r.paused)
            .put("refreshBaseRevision", r.refreshBaseRevision).put("appIdentity", r.appIdentity?.let {
                JSONObject().put("package", it.pkg).put("signer", it.signer)
            }).toString()
    }
    fun decode(raw: String): Registration {
        val j = JSONObject(raw)
        val sourceRows = j.optJSONArray("sources")
        val sources = sourceRows?.mapRows { s ->
            val sourceHistory = s.optJSONArray("history")?.mapRows(::release).orEmpty()
            DistributionSource(s.getString("key"), s.getString("provider"), s.getString("server"),
                s.getLong("repositoryId"), s.getString("repository"), s.getInt("priority"), s.optString("authKey"), s.optBoolean("approved", true),
                s.optLong("fetched"), s.optLong("checked"), s.optString("error"), sourceHistory,
                inspected(s.optJSONObject("inspected") ?: JSONObject(), sourceHistory, legacy = s.getString("provider") == PROVIDER_GITHUB), s.optString("freshnessContext"))
        }.orEmpty()
        val shared = j.optString("historySource").takeIf { it.isNotEmpty() }?.let { key -> sources.firstOrNull { it.key == key } }
        val first = shared?.history?.firstOrNull { it.id == j.optLong("historyFirstId") }
        val history = if (shared != null && first != null) listOf(first) + shared.history.filter { it.id != first.id }
            else j.getJSONArray("history").mapRows(::release)
        val registrationInspected = if (shared != null && first != null) shared.inspected
            else inspected(j.getJSONObject("inspected"), history, legacy = sources.isEmpty())
        val appIdentity = j.optJSONObject("appIdentity")?.let {
            AppIdentity(it.getString("package"), it.getString("signer"))
        } ?: knownAppIdentity(registrationInspected.values + sources.flatMap { it.inspected.values })
        return Registration(j.getString("repo"), j.getBoolean("previews"), j.getString("revision"),
            j.getLong("fetched"), j.getString("error"), history, registrationInspected, j.optLong("checked", 0), j.optLong("githubId", 0),
            sources, j.optJSONObject("sourceChoice")?.let { choice -> SourceChoice(
                choice.getString("sourceKey"), choice.getLong("versionCode"), choice.getString("digest")) },
            j.optString("sourceNotice"), j.optBoolean("sourceSelectionCurrent", true),
            j.optString("refreshBaseRevision").takeIf { it.isNotEmpty() }, appIdentity, j.optString("freshnessContext"),
            j.optBoolean("paused", false))
    }

    private fun inspected(json: JSONObject, history: List<StoreRelease>, legacy: Boolean): Map<String, ApkInfo> {
        val entries = json.keys().asSequence().associateWith { metadata(json.getJSONObject(it)) }.toMutableMap()
        if (legacy) history.forEach { release -> release.assets.forEach { asset ->
            val old = entries.remove(asset.legacyIdentity())
            if (old != null && asset.identity() !in entries) entries[asset.identity()] = old
        } }
        return entries
    }
}

internal val repoDataLock = Any()

internal class Catalog(context: Context) {
    private val prefs = context.getSharedPreferences("store-v1", Context.MODE_PRIVATE)
    fun get(repo: String) = prefs.getString(repo, null)?.let(CatalogCodec::decode)
    fun names() = prefs.all.keys.filter { !it.startsWith("@") }.sorted()
    fun canonical(repo: String): String = synchronized(lock) {
        val aliases = JSONObject(prefs.getString("@aliases", "{}")!!)
        aliases.optString(repo, repo)
    }
    fun rememberedId(repo: String): Long = JSONObject(prefs.getString("@identities", "{}")!!).optLong(repo, 0)
    private fun legacySource(r: Registration): DistributionSource {
        val key = sourceIdentity(PROVIDER_GITHUB, "https://github.com", r.githubId).key
        val history = r.history.map { release -> release.copy(sourceKey = key,
            assets = release.assets.map { it.copy(sourceKey = key) }) }
        val inspected = r.inspected.mapKeys { (identity, _) ->
            when {
                identity.startsWith("github:") -> "$key:${identity.removePrefix("github:")}"
                identity.substringBefore(':').toLongOrNull() != null -> "$key:$identity"
                else -> identity
            }
        }
        return DistributionSource(key, PROVIDER_GITHUB, "https://github.com", r.githubId, r.repo, 100,
            fetched = r.fetched, checked = r.checked, error = r.error, history = history, inspected = inspected,
            freshnessContext = r.freshnessContext)
    }

    fun sources(r: Registration): List<DistributionSource> = if (r.sources.isNotEmpty()) r.sources else listOf(legacySource(r))

    fun findApp(pkg: String, signer: String): Registration? = synchronized(lock) {
        val identity = AppIdentity(pkg, signer)
        val matches = names().mapNotNull(::get).filter { currentSourceIdentity(sources(it), it.previews) == identity }
        if (matches.size > 1) throw ImportFailure("同じアプリの登録が複数あり、統合先を特定できません。")
        matches.singleOrNull()
    }

    fun findSource(key: String): Registration? = names().mapNotNull(::get)
        .firstOrNull { registration -> sources(registration).any { it.key == key } }

    private fun retainChoice(choice: SourceChoice, rows: List<DistributionSource>, candidates: List<SourceCandidate>): Boolean {
        val chosen = candidates.firstOrNull { it.source.key == choice.sourceKey }
        return rows.any { it.approved && it.key == choice.sourceKey } &&
            candidates.none { it.info.code > choice.versionCode } &&
            (chosen == null || (chosen.info.code == choice.versionCode &&
                chosen.asset.digest?.equals(choice.digest, true) != false))
    }

    private fun aggregate(current: Registration, rows: List<DistributionSource>, choice: SourceChoice?): Registration {
        val resolved = resolveSources(rows, current.previews, choice)
        val selected = resolved.selected
        val error = when {
            resolved.conflict.isNotEmpty() -> resolved.conflict
            selected == null && rows.filter { it.approved }.all { it.error.isNotEmpty() } ->
                rows.filter { it.approved }.joinToString("\n") { "${it.repository}: ${it.error}" }
            else -> ""
        }
        val previous = if (resolved.notice.startsWith("全配布元の確認成功"))
            listOfNotNull(current.visible.firstOrNull()) else current.history
        val previousAssets = previous.flatMap { it.assets }.map { it.identity() }.toSet()
        return current.copy(
            revision = UUID.randomUUID().toString(), refreshBaseRevision = null, sources = rows,
            history = selected?.let { candidate -> listOf(candidate.release) +
                candidate.source.history.filter { it.id != candidate.release.id } } ?: previous,
            inspected = selected?.source?.inspected ?: current.inspected.filterKeys(previousAssets::contains),
            fetched = rows.maxOfOrNull { it.fetched } ?: current.fetched,
            checked = rows.maxOfOrNull { it.checked } ?: current.checked,
            error = error, sourceChoice = choice?.takeIf { retainChoice(it, rows, sourceCandidates(rows, current.previews)) },
            sourceNotice = resolved.notice, sourceSelectionCurrent = selected != null,
            appIdentity = current.appIdentity ?: knownAppIdentity(rows.flatMap { it.inspected.values })
        )
    }

    private fun withHistory(latest: DistributionSource, prior: DistributionSource): DistributionSource {
        val history = retainRemovedAcceptance(latest.history, prior.history)
        val present = history.flatMap { it.assets }.map { it.identity() }.toSet()
        return latest.copy(history = history,
            inspected = (prior.inspected + latest.inspected).filterKeys(present::contains))
    }

    fun addSource(existing: Registration?, source: DistributionSource, app: ApkInfo, previews: Boolean = true): Registration = synchronized(lock) {
        requireIdle()
        val identity = AppIdentity(app.pkg, app.signer)
        if (identity.pkg.isBlank() || identity.signer.isBlank()) throw ImportFailure("APKの同一性を確認できません。")
        if (existing != null && get(existing.repo)?.revision != existing.revision)
            throw ImportFailure("統合先が変更されました。候補を再取得してください。")
        val owner = findSource(source.key)
        val matching = if (owner == null) findApp(app.pkg, app.signer) else null
        val target = owner ?: matching?.takeIf {
            currentSourceIdentity(listOf(source), it.previews) == identity
        }
        if (target != null) {
            val rows = sources(target)
            val prior = rows.firstOrNull { it.key == source.key }
            if (prior != null && currentSourceIdentity(rows.filter { it.key != source.key }, target.previews)
                    ?.let { it != identity } == true)
                throw ImportFailure("確認したAPKが既存登録と一致しないため、配布元の設定を保持しました。")
            val replacement = when {
                prior == null -> source
                prior.checked > source.checked -> prior.copy(authKey = source.authKey, approved = source.approved)
                else -> withHistory(source.copy(priority = prior.priority), prior)
            }
            val updatedRows = if (prior == null) rows + replacement else rows.map { if (it.key == source.key) replacement else it }
            val updated = aggregate(target, updatedRows, target.sourceChoice)
            if (!prefs.edit().putString(target.repo, CatalogCodec.encode(updated)).commit())
                throw ImportFailure("配布元を保存できません。既存登録は保持しています。")
            return@synchronized updated
        }
        fun appKey(identity: String) = "app-" + MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        val preferred = appKey(app.pkg + "\u0000" + app.signer)
        val key = if (canonical(preferred) == preferred && get(preferred) == null) preferred else appKey(source.key)
        if (canonical(key) != key || get(key) != null) throw ImportFailure("既存の配布元登録を保持しました。更新確認をやり直してください。")
        val baseline = Registration(key, matching?.previews ?: previews, UUID.randomUUID().toString(),
            fetched = source.fetched, error = source.error, history = source.history,
            inspected = source.inspected, checked = source.checked, sources = listOf(source),
            appIdentity = identity)
        val created = aggregate(baseline, listOf(source), null)
        if (!prefs.edit().putString(key, CatalogCodec.encode(created)).commit())
            throw ImportFailure("Forgejoアプリ登録を保存できません。")
        created
    }

    /** Run between checks. Each pair, its aliases and its old key change in one store-v1 commit. */
    fun convergeSources() = synchronized(lock) {
        if (pendingAuth() != null) return@synchronized
        val groups = names().mapNotNull(::get).groupBy { currentSourceIdentity(sources(it), it.previews) }
        for ((identity, matches) in groups) {
            if (identity == null || matches.size != 2) continue
            val github = matches.singleOrNull { '/' in it.repo && sources(it).any { s -> s.approved && s.provider == PROVIDER_GITHUB } } ?: continue
            val company = matches.singleOrNull { it.repo.startsWith("app-") && '/' !in it.repo &&
                sources(it).any { s -> s.approved && s.provider == PROVIDER_FORGEJO } } ?: continue
            if (github.previews != company.previews) continue
            val rows = sources(github).associateByTo(linkedMapOf()) { it.key }
            var conflict = false
            for (source in sources(company)) {
                val prior = rows[source.key]
                if (prior == null) rows[source.key] = source
                else if (prior.authKey != source.authKey || prior.approved != source.approved ||
                    prior.provider != source.provider || prior.server != source.server || prior.repositoryId != source.repositoryId) {
                    conflict = true
                    break
                } else {
                    val newer = if (source.checked > prior.checked) withHistory(source, prior) else withHistory(prior, source)
                    rows[source.key] = newer.copy(priority = prior.priority)
                }
            }
            if (conflict) continue
            val ordered = rows.values.sortedBy { it.priority }
            val candidates = sourceCandidates(ordered, github.previews)
            val choices = listOfNotNull(github.sourceChoice, company.sourceChoice).distinct().filter { choice ->
                retainChoice(choice, ordered, candidates)
            }
            if (choices.size > 1) continue
            val united = aggregate(github, ordered, choices.singleOrNull()).copy(
                appIdentity = identity, paused = github.paused || company.paused)
            val aliases = JSONObject(prefs.getString("@aliases", "{}")!!)
            aliases.keys().asSequence().toList().filter { aliases.getString(it) == company.repo }
                .forEach { aliases.put(it, github.repo) }
            aliases.put(company.repo, github.repo)
            if (!prefs.edit().putString(github.repo, CatalogCodec.encode(united)).remove(company.repo)
                    .putString("@aliases", aliases.toString()).commit())
                throw ImportFailure("配布元の統合を保存できません。")
        }
    }

    fun replaceSourceState(r: Registration, source: DistributionSource): Registration = synchronized(lock) {
        val current = get(r.repo) ?: throw ImportFailure("登録が変更されました。再試行してください。")
        val prior = sources(r).firstOrNull { it.key == source.key } ?: return@synchronized current
        val latest = sources(current).firstOrNull { it.key == source.key } ?: return@synchronized current
        if (latest.copy(priority = prior.priority, approved = prior.approved) != prior) return@synchronized current
        val rows = sources(current).map { existing -> if (existing.key == source.key) existing.copy(
            fetched = source.fetched, checked = source.checked, error = source.error,
            history = source.history, inspected = source.inspected, freshnessContext = source.freshnessContext) else existing }
        val updated = aggregate(current, rows, current.sourceChoice).copy(
            refreshBaseRevision = current.refreshBaseRevision ?: current.revision)
        if (!prefs.edit().putString(current.repo, CatalogCodec.encode(updated)).commit())
            throw ImportFailure("配布元の確認結果を保存できません。以前の結果は保持しています。")
        updated
    }

    fun updatePreviews(r: Registration, previews: Boolean): Registration = synchronized(lock) {
        val current = get(r.repo) ?: throw ImportFailure("登録が変更されました。開き直してください。")
        if (current.revision != r.revision) throw ImportFailure("登録が確認中に変更されました。開き直してください。")
        val updated = if (current.sources.isEmpty())
            current.copy(previews = previews, revision = UUID.randomUUID().toString(), refreshBaseRevision = null)
        else aggregate(current.copy(previews = previews), sources(current), current.sourceChoice)
        if (!prefs.edit().putString(current.repo, CatalogCodec.encode(updated)).commit())
            throw ImportFailure("表示設定を保存できません。以前の設定は保持しています。")
        updated
    }

    fun updatePaused(r: Registration, paused: Boolean): Registration = synchronized(lock) {
        val current = get(r.repo) ?: throw ImportFailure("登録が変更されました。開き直してください。")
        if (current.revision != r.revision) throw ImportFailure("登録が確認中に変更されました。開き直してください。")
        val updated = current.copy(paused = paused, revision = UUID.randomUUID().toString(), refreshBaseRevision = null)
        if (!prefs.edit().putString(current.repo, CatalogCodec.encode(updated)).commit())
            throw ImportFailure("更新一時停止の設定を保存できません。以前の設定は保持しています。")
        updated
    }

    fun reorderSources(r: Registration, orderedKeys: List<String>): Registration = synchronized(lock) {
        val current = get(r.repo) ?: throw ImportFailure("登録が変更されました。")
        val rows = sources(current)
        if (orderedKeys.toSet() != rows.map { it.key }.toSet()) throw ImportFailure("配布元一覧が変わりました。開き直してください。")
        val reordered = orderedKeys.mapIndexed { index, key -> rows.first { it.key == key }.copy(priority = index) }
        val updated = aggregate(current, reordered, current.sourceChoice)
        if (!prefs.edit().putString(current.repo, CatalogCodec.encode(updated)).commit()) throw ImportFailure("優先順位を保存できません。")
        updated
    }

    fun chooseSource(r: Registration, sourceKey: String): Registration = synchronized(lock) {
        val current = get(r.repo) ?: throw ImportFailure("登録が変更されました。開き直してください。")
        if (current.revision != r.revision) throw ImportFailure("登録が確認中に変更されました。開き直してください。")
        val candidates = sourceConflictCandidates(sources(current), current.previews)
        val selected = candidates.firstOrNull { it.source.key == sourceKey && it.source.error.isEmpty() }
            ?: throw ImportFailure("競合候補が変わりました。更新確認をやり直してください。")
        val digest = selected.asset.digest?.takeIf { it.length == 64 }
            ?: throw ImportFailure("APK内容を確認できない候補は選択できません。APK情報を再確認してください。")
        val choice = SourceChoice(sourceKey, selected.info.code, digest.lowercase())
        val resolved = resolveSources(sources(current), current.previews, choice)
        val chosen = resolved.selected?.takeIf { resolved.explicitChoice }
            ?: throw ImportFailure("競合候補を安全に選択できません。更新確認をやり直してください。")
        val updated = current.copy(revision = UUID.randomUUID().toString(), refreshBaseRevision = null, sourceChoice = choice,
            history = listOf(chosen.release) + chosen.source.history.filter { it.id != chosen.release.id },
            inspected = chosen.source.inspected, error = "", sourceNotice = resolved.notice,
            sourceSelectionCurrent = true)
        if (!prefs.edit().putString(current.repo, CatalogCodec.encode(updated)).commit())
            throw ImportFailure("競合候補の選択を保存できません。自動取得は停止したままです。")
        updated
    }

    fun removeSource(r: Registration, key: String): Registration = synchronized(lock) {
        val current = get(r.repo) ?: throw ImportFailure("登録が変更されました。")
        val rows = sources(current)
        if (rows.count { it.approved } <= 1 && rows.firstOrNull { it.key == key }?.approved == true)
            throw ImportFailure("最後の配布元は解除できません。アプリ登録を削除してください。")
        val remaining = rows.map { if (it.key == key) it.copy(approved = false, freshnessContext = "") else it }
        val retainedChoice = current.sourceChoice?.takeIf { it.sourceKey != key }
        val updated = aggregate(current, remaining, retainedChoice)
        if (!prefs.edit().putString(current.repo, CatalogCodec.encode(updated)).commit())
            throw ImportFailure("配布元を解除できません。既存設定は保持しています。")
        updated
    }

    fun approveSource(r: Registration, key: String): Registration = synchronized(lock) {
        val current = get(r.repo) ?: throw ImportFailure("登録が変更されました。")
        val rows = sources(current).map { if (it.key == key) it.copy(approved = true) else it }
        if (rows.none { it.key == key }) throw ImportFailure("配布元が見つかりません。")
        val updated = aggregate(current, rows, null)
        if (!prefs.edit().putString(current.repo, CatalogCodec.encode(updated)).commit()) throw ImportFailure("配布元を再承認できません。")
        updated
    }
    fun validateMigration(r: Registration, name: String, id: Long) = synchronized(lock) {
        requireIdle()
        if (get(r.repo) != r) throw ImportFailure("確認中に登録が変わりました。編集を開き直してください。")
        if (name != r.repo && get(name) != null) throw ImportFailure("変更先は登録済みです。双方を保持しました。重複登録を解決して再試行してください。")
        if (listOf(r.repo, name).any { rememberedId(it) > 0 && rememberedId(it) != id })
            throw ImportFailure("以前の改名履歴とGitHub IDが異なります。名前が再利用された可能性があります。双方を保持して移行を保留します。")
        if (canonical(name) != name && canonical(name) != r.repo)
            throw ImportFailure("変更先は他の改名履歴と衝突しています。双方を保持しました。")
    }
    fun pendingAuth(): Pair<String, String>? = prefs.getString("@authCleanup", null)?.let {
        val j = JSONObject(it); j.getString("old") to j.getString("new")
    }
    fun authCleaned() {
        if (!prefs.edit().remove("@authCleanup").commit()) throw ImportFailure("移行の完了記録を保存できません。再試行してください。")
    }
    fun requireIdle() {
        if (pendingAuth() != null) throw ImportFailure("認証移行の完了待ちです。登録編集から同じ名前で保存し、再試行してください。")
    }
    /** Import adapters must use this before adding an enumerated repository. Never replace existing settings. */
    fun registeredIdentity(id: Long, name: String): Registration? = synchronized(lock) {
        val byName = get(canonical(repoName(name)))
        if (byName != null && byName.githubId > 0 && byName.githubId != id)
            throw ImportFailure("同名のGitHub IDが異なります。既存登録を保持します。")
        names().mapNotNull(::get).firstOrNull { id > 0 && it.githubId == id } ?: byName
    }
    /** Observe an enumerated repository without changing its settings or moving its key. */
    fun observeRemote(remote: RemoteRepo): ImportChange? = synchronized(lock) {
        requireIdle()
        val name = remoteRepoName(remote.name)
        val existing = registeredIdentity(remote.id, name) ?: return@synchronized null
        // Enumeration does not prove the historic identity of an ID-less manual entry.
        // Keep it by name without guessing or persisting the newly observed ID.
        if (existing.repo == name) ImportChange.EXISTING else ImportChange.RENAMED
    }
    /** Add only after the caller has proved that a published APK Release exists. */
    fun addRemote(remote: RemoteRepo): ImportChange = synchronized(lock) {
        observeRemote(remote)?.let { return@synchronized it }
        register(null, remoteRepoName(remote.name), true, remote.id)
        ImportChange.ADDED
    }
    fun migrate(r: Registration, name: String, id: Long, previews: Boolean): Registration = synchronized(lock) {
        validateMigration(r, name, id)
        val current = get(r.repo)
        if (current?.revision != r.revision) throw ImportFailure("確認中に登録が変わりました。編集を開き直してください。")
        if (get(name) != null && name != r.repo) throw ImportFailure("変更先は登録済みです。双方を保持しました。保存内容を確認して重複登録を手動で解決してください。")
        if (canonical(name) != name && canonical(name) != r.repo) throw ImportFailure("変更先は他の改名履歴と衝突しています。双方を保持しました。")
        val renamedSources = current.sources.map { source ->
            if (source.provider == PROVIDER_GITHUB && source.repository == r.repo)
                source.copy(repositoryId = id, repository = name)
            else source
        }
        val renamed = current.copy(repo = name, githubId = id, previews = previews, sources = renamedSources)
        val updated = if (renamedSources.isEmpty())
            renamed.copy(revision = UUID.randomUUID().toString(), refreshBaseRevision = null)
        else aggregate(renamed, renamedSources, current.sourceChoice)
        val aliases = JSONObject(prefs.getString("@aliases", "{}")!!)
        aliases.keys().asSequence().toList().forEach { key -> if (aliases.getString(key) == r.repo) aliases.put(key, name) }
        aliases.remove(name)
        if (r.repo != name) aliases.put(r.repo, name)
        val identities = JSONObject(prefs.getString("@identities", "{}")!!).put(r.repo, id).put(name, id)
        val edit = prefs.edit().putString("@identities", identities.toString()).remove(r.repo).putString(name, CatalogCodec.encode(updated)).putString("@aliases", aliases.toString())
        if (r.repo != name) edit.putString("@authCleanup", JSONObject().put("old", r.repo).put("new", name).toString())
        if (!edit.commit()) throw ImportFailure("移行を保存できません。再起動して登録を確認してください。旧認証とAPKは保持しています。")
        updated
    }
    fun register(old: String?, raw: String, previews: Boolean, identity: Long = 0): Registration = synchronized(lock) {
        requireIdle()
        val repo = repoName(raw)
        if (old != null && repo != old) throw ImportFailure("改名にはGitHub IDの確認が必要です。登録編集から再試行してください。")
        if (canonical(repo) != repo) throw ImportFailure("この名前は移行済みです。現在の登録「${canonical(repo)}」を開いてください。")
        if (old == null && rememberedId(repo) > 0 && identity != rememberedId(repo))
            throw ImportFailure("過去の改名情報があるためGitHub IDの再確認が必要です。登録追加から再試行してください。別IDなら旧履歴保護のため追加できません。")
        if (identity > 0 && names().mapNotNull(::get).any { it.githubId == identity && it.repo != repo })
            throw ImportFailure("同じGitHub IDの登録があります。既存登録を編集してください。")
        if (repo != old && get(repo) != null) throw ImportFailure("登録済みのリポジトリです。")
        val prior = if (repo == old) get(repo) else null
        val revision = UUID.randomUUID().toString()
        val result = when {
            prior == null -> Registration(repo, previews, revision, githubId = identity)
            prior.sources.isEmpty() -> prior.copy(previews = previews, revision = revision, refreshBaseRevision = null)
            else -> aggregate(prior.copy(previews = previews), sources(prior), prior.sourceChoice)
        }
        val change = prefs.edit()
        if (old != null && old != repo) change.remove(old)
        if (!change.putString(repo, CatalogCodec.encode(result)).commit()) throw ImportFailure("登録を保存できません。")
        result
    }
    fun update(r: Registration, change: (Registration) -> Registration) = synchronized(lock) {
        val current = get(r.repo)
        if (current?.revision == r.revision &&
            !prefs.edit().putString(r.repo, CatalogCodec.encode(change(current))).commit())
            throw ImportFailure("カタログを保存できません。")
    }
    fun remove(repo: String) = synchronized(lock) { requireIdle(); prefs.edit().remove(repo).commit() }
    companion object { private val lock = repoDataLock }
}
