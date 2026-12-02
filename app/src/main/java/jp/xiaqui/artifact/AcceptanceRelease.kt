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

internal fun List<StoreRelease>.normalReleases() = filter { it.acceptance == null && it.acceptanceError.isEmpty() }
internal fun List<StoreRelease>.acceptanceReleases() = filter { it.acceptance != null || it.acceptanceError.isNotEmpty() }

internal fun acceptanceContractError(classification: AcceptanceClassification, apks: List<ReleaseApk>): String {
    if (classification.error.isNotEmpty() || classification.ref == null) return classification.error
    if (apks.size != 1) return "検収ReleaseのAPKは1件である必要があります。"
    val list = apks.single().checksum
    if (list == null) return "検収版にSHA256SUMSがありません。"
    if (list.id <= 0) return "検収版のSHA256SUMS添付が重複・不正です。"
    return ""
}

internal fun retainRemovedAcceptance(fresh: List<StoreRelease>, previous: List<StoreRelease>): List<StoreRelease> {
    val active = fresh.map { it.sourceKey to it.id }.toSet()
    val removed = previous.acceptanceReleases().filter { (it.sourceKey to it.id) !in active }.map { it.copy(current = false) }
    return fresh + removed
}

internal data class AcceptanceCandidate(
    val source: DistributionSource,
    val release: StoreRelease,
    val asset: ReleaseApk,
    val info: ApkInfo?
)

internal enum class AcceptanceInstallState { NONE, ACCEPTANCE, PROMOTED, CONFLICT }

internal fun acceptanceInstallState(installed: ApkInfo?, installedDigest: String?, normalAsset: ReleaseApk?,
    normalInfo: ApkInfo?, candidate: AcceptanceCandidate): AcceptanceInstallState {
    val acceptanceInfo = candidate.info ?: return AcceptanceInstallState.NONE
    if (installed == null || installedDigest == null || installed.code != acceptanceInfo.code ||
        installed.signer != acceptanceInfo.signer || !installedDigest.equals(candidate.asset.digest, true))
        return AcceptanceInstallState.NONE
    if (normalInfo?.code != installed.code) return AcceptanceInstallState.ACCEPTANCE
    return if (normalAsset?.digest?.equals(installedDigest, true) == true) AcceptanceInstallState.PROMOTED
        else if (!normalAsset?.digest.isNullOrBlank()) AcceptanceInstallState.CONFLICT
        else AcceptanceInstallState.ACCEPTANCE
}

internal fun acceptanceCandidates(sources: List<DistributionSource>): List<AcceptanceCandidate> =
    sources.filter { it.approved }.flatMap { source ->
        source.history.acceptanceReleases().mapNotNull { release ->
            val asset = release.assets.singleOrNull() ?: return@mapNotNull null
            AcceptanceCandidate(source, release, asset, source.inspected[asset.identity()])
        }
    }.sortedWith(compareByDescending<AcceptanceCandidate> { it.release.current }
        .thenByDescending { it.release.published })

