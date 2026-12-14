package jp.xiaqui.artifact

internal const val ACCEPTANCE_TAG_PREFIX = "appdate-acceptance/"
private val acceptanceTag = Regex("appdate-acceptance/v1/pr-([1-9][0-9]*)/([0-9a-f]{40})")

internal data class AcceptanceRef(val pullRequest: Long, val sourceSha: String)

internal data class AcceptanceClassification(val ref: AcceptanceRef? = null, val error: String = "")

internal fun classifyAcceptance(tag: String, target: String): AcceptanceClassification {
    if (!tag.startsWith(ACCEPTANCE_TAG_PREFIX)) return AcceptanceClassification()
    val match = acceptanceTag.matchEntire(tag)
        ?: return AcceptanceClassification(error = "検収タグの分類が不正です。通常版には使用しません。")
    val pullRequest = match.groupValues[1].toLongOrNull()
        ?: return AcceptanceClassification(error = "検収タグのPR番号が範囲外です。")
    val ref = AcceptanceRef(pullRequest, match.groupValues[2])
    if (target != ref.sourceSha)
        return AcceptanceClassification(error = "検収タグとRelease対象のsource SHAが一致しません。")
    return AcceptanceClassification(ref)
}

internal val StoreRelease.legacyAcceptance: Boolean
    get() = tag.startsWith(ACCEPTANCE_TAG_PREFIX) || acceptance != null || acceptanceError.isNotEmpty()

internal fun List<StoreRelease>.normalReleases() = filter { it.current && !it.legacyAcceptance }
private fun List<StoreRelease>.acceptanceReleases() = filter { it.legacyAcceptance }

internal fun acceptanceContractError(classification: AcceptanceClassification, apks: List<ReleaseApk>): String {
    if (classification.error.isNotEmpty() || classification.ref == null) return classification.error
    if (apks.size != 1) return "検収ReleaseのAPKは1件である必要があります。"
    val list = apks.single().checksum
    if (list == null) return "検収版にSHA256SUMSがありません。"
    if (list.id <= 0) return "検収版のSHA256SUMS添付が重複・不正です。"
    return ""
}

internal fun retainRemovedAcceptance(fresh: List<StoreRelease>, previous: List<StoreRelease>): List<StoreRelease> {
    val previousAcceptance = previous.acceptanceReleases().associateBy { it.sourceKey to it.id }
    val guarded = fresh.map { release ->
        val prior = previousAcceptance[release.sourceKey to release.id] ?: return@map release
        val compatible = release.acceptance != null && release.acceptance == prior.acceptance ||
            release.acceptance == null && prior.acceptance == null && release.acceptanceError.isNotEmpty()
        if (compatible) release else prior.copy(current = false,
            acceptanceError = "同じRelease IDの検収分類が変更されたため安全停止しました。")
    }
    val present = guarded.map { it.sourceKey to it.id }.toSet()
    val removed = previous.acceptanceReleases().filter { (it.sourceKey to it.id) !in present }
        .map { it.copy(current = false) }
    return guarded + removed
}

/** Scan publication metadata without loading attachments for older, unrelated releases. */
internal class CurrentReleases(private val includePreviews: Boolean, prior: List<StoreRelease>,
    private val tracked: Set<Long>) {
    private val priorAcceptance = prior.acceptanceReleases().map { it.id }.toSet()
    private val retained = linkedMapOf<Long, StoreRelease>()
    private var latest: StoreRelease? = null

    fun visit(id: Long, tag: String, published: String, preview: Boolean, load: () -> StoreRelease?) {
        val acceptance = tag.startsWith(ACCEPTANCE_TAG_PREFIX) || id in priorAcceptance
        val eligible = !acceptance && (includePreviews || !preview) &&
            (latest?.let { published > it.published } ?: true)
        if (!acceptance && id !in tracked && !eligible) return
        val release = load() ?: return
        if (acceptance || id in tracked) retained.putIfAbsent(id, release)
        if (eligible && !release.legacyAcceptance) latest = release
    }

    fun result(prior: List<StoreRelease>): List<StoreRelease> {
        val candidate = latest
        val observed = retained.values.filter { it.id != candidate?.id }.map {
            if (it.legacyAcceptance) it else it.copy(current = false)
        } + listOfNotNull(candidate)
        val guarded = retainRemovedAcceptance(observed, prior)
        val present = guarded.map { it.id }.toSet()
        return guarded + (tracked - present).map { id ->
            prior.firstOrNull { it.id == id }?.copy(current = false, assets = emptyList(), body = "")
                ?: StoreRelease(id, "", "", false, emptyList(), current = false)
        }
    }
}

internal fun fallbackAsset(sources: List<DistributionSource>, primaryKey: String,
    requested: ReleaseApk, digest: String): Pair<DistributionSource, ReleaseApk>? =
    sources.asSequence().filter { requested.acceptance == null && it.approved && it.key != primaryKey }
        .sortedBy { it.priority }
        .flatMap { candidate -> candidate.history.normalReleases().asSequence()
            .flatMap { release -> release.assets.asSequence().map { candidate to it } } }
        .firstOrNull { (_, other) -> other.acceptance == null && other.digest?.equals(digest, true) == true }
