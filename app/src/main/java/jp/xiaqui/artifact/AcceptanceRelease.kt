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

internal fun acceptanceIdentityError(sources: List<DistributionSource>, previews: Boolean,
    fallbackIdentity: AppIdentity?, asset: ReleaseApk, info: ApkInfo, installed: ApkInfo?,
    installedDigest: String?, api: Int): String? {
    val identities = sources.filter { it.approved }.flatMap { source ->
        source.history.normalReleases().filter { previews || !it.preview }.flatMap { release ->
            release.assets.mapNotNull { source.inspected[it.identity()] }
        }
    }.map { it.pkg to it.signer }.filter { it.second.isNotBlank() }.distinct()
    if (identities.size > 1) return "通常版のpackageNameと署名を一意に確認できません。"
    val expectedIdentity = identities.singleOrNull()?.let { AppIdentity(it.first, it.second) } ?: fallbackIdentity
        ?: return "通常版のpackageNameと署名を確認できません。"
    if (fallbackIdentity != null && fallbackIdentity != expectedIdentity)
        return "保持済みのアプリ同一性と通常版が一致しません。"
    if (expectedIdentity != AppIdentity(info.pkg, info.signer))
        return "検収版のpackageNameまたは署名が登録済み通常版と一致しません。"
    if (!info.sdkChecked || !info.sdk.supports(api)) return "検収版はこのAndroid版に対応していません。"
    if (installed != null && (installed.signer != info.signer || info.code < installed.code))
        return "検収版の署名またはversionCodeが導入済みアプリと適合しません。"
    if (installed?.code == info.code && (installedDigest == null || asset.digest == null ||
            !installedDigest.equals(asset.digest, true)))
        return "同一versionCodeの導入済みアプリと検収版の実体を同一と確認できません。"
    val normal = mutableListOf<Pair<ReleaseApk, ApkInfo>>()
    for (source in sources.filter { it.approved }) {
        val release = source.history.normalReleases().firstOrNull { previews || !it.preview } ?: continue
        val normalAsset = release.assets.singleOrNull()
            ?: return "配布元の通常最新版を一意に確認できません。"
        val normalInfo = source.inspected[normalAsset.identity()]
            ?: return "配布元の通常最新版を解析できないため検収版を取得できません。"
        normal += normalAsset to normalInfo
    }
    val highestCode = normal.maxOfOrNull { it.second.code }
    if (highestCode != null && info.code < highestCode) return "検収版は通常最新版より古いため取得できません。"
    if (highestCode != null && info.code == highestCode) {
        val normalDigests = normal.filter { it.second.code == highestCode }.map { it.first.digest?.lowercase() }.distinct()
        val acceptanceDigest = asset.digest?.lowercase()
        if (acceptanceDigest == null || normalDigests.size != 1 || normalDigests.single() != acceptanceDigest)
            return "同一versionCodeの通常版と検収版の実体を同一と確認できません。"
    }
    return null
}

internal fun fallbackAsset(sources: List<DistributionSource>, primaryKey: String,
    requested: ReleaseApk, digest: String): Pair<DistributionSource, ReleaseApk>? =
    sources.asSequence().filter { it.approved && it.key != primaryKey }.sortedBy { it.priority }
        .flatMap { candidate -> candidate.history.asSequence()
            .filter { release -> requested.acceptance == null && release.acceptance == null && release.acceptanceError.isEmpty() ||
                requested.acceptance != null && release.current && release.acceptanceError.isEmpty() &&
                    release.acceptance == requested.acceptance }
            .flatMap { release -> release.assets.asSequence().map { candidate to it } } }
        .firstOrNull { (_, other) -> other.digest?.equals(digest, true) == true }

internal fun acceptanceCandidates(sources: List<DistributionSource>, approvedOnly: Boolean = true): List<AcceptanceCandidate> =
    sources.filter { !approvedOnly || it.approved }.flatMap { source ->
        source.history.acceptanceReleases().mapNotNull { release ->
            val asset = release.assets.singleOrNull() ?: return@mapNotNull null
            AcceptanceCandidate(source, release, asset, source.inspected[asset.identity()])
        }
    }.sortedWith(compareByDescending<AcceptanceCandidate> { it.release.current }
        .thenByDescending { it.release.published })

