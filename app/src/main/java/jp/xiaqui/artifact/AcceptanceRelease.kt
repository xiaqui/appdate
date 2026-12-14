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

/**
 * Update checks intentionally stop after the current normal candidate. Missing rows therefore
 * cannot prove that an older acceptance release was removed. Keep those safety records until a
 * targeted lookup or full browsing request can classify them.
 */
internal fun retainAcceptanceForPartialCurrent(fresh: List<StoreRelease>, previous: List<StoreRelease>): List<StoreRelease> {
    val result = fresh.toMutableList()
    val byId = fresh.associateBy { it.sourceKey to it.id }
    previous.acceptanceReleases().forEach { prior ->
        val replacement = byId[prior.sourceKey to prior.id]
        when {
            replacement == null -> result += prior
            replacement.acceptance != null && replacement.acceptance == prior.acceptance -> Unit
            replacement.acceptance == null && prior.acceptance == null && replacement.acceptanceError.isNotEmpty() -> Unit
            else -> {
                result.removeAll { it.sourceKey == prior.sourceKey && it.id == prior.id }
                result += prior.copy(current = false,
                    acceptanceError = "同じRelease IDの検収分類が変更されたため安全停止しました。")
            }
        }
    }
    return result.distinctBy { Triple(it.sourceKey, it.id, it.current) }
}

internal fun fallbackAsset(sources: List<DistributionSource>, primaryKey: String,
    requested: ReleaseApk, digest: String): Pair<DistributionSource, ReleaseApk>? =
    sources.asSequence().filter { requested.acceptance == null && it.approved && it.key != primaryKey }
        .sortedBy { it.priority }
        .flatMap { candidate -> candidate.history.normalReleases().asSequence()
            .flatMap { release -> release.assets.asSequence().map { candidate to it } } }
        .firstOrNull { (_, other) -> other.acceptance == null && other.digest?.equals(digest, true) == true }
