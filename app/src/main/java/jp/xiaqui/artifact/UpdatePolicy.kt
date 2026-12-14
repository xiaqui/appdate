package jp.xiaqui.artifact

internal class UpdateDeferred(message: String) : java.io.IOException(message)

internal data class RetainedApk(val name: String, val pkg: String, val code: Long, val signer: String,
    val bytes: Long, val time: Long, val reacquirable: Boolean, val protected: Boolean, val valid: Boolean,
    val normalCandidate: Boolean = false, val replaceableUpdate: Boolean = false)

internal data class IncomingUpdate(val pkg: String, val code: Long, val signer: String, val valid: Boolean)

internal fun retainedPackage(fileName: String, recordedPackage: String) =
    recordedPackage.ifBlank { fileName.substringBefore('~',"") }

internal const val MAX_SHELF_BYTES = 512L * 1024 * 1024

internal fun decimalMb(bytes: Long): String = String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)

internal fun storageFits(rows: List<RetainedApk>, pkg: String, bytes: Long) =
    rows.size < 24 && rows.sumOf { it.bytes } + bytes <= MAX_SHELF_BYTES && rows.count { it.pkg == pkg } < 3

/** Null means no safe plan. Always keep one compatible rollback file per installed package. */
internal fun retentionPlan(rows: List<RetainedApk>, pkg: String, bytes: Long,
    incoming: IncomingUpdate? = null, installed: (String) -> ApkInfo?): List<String>? {
    fun fits(left: List<RetainedApk>) = storageFits(left,pkg,bytes)
    val identifiable = rows.filter { it.pkg.isNotBlank() && it.signer.isNotBlank() && it.code > 0 }
    if (incoming?.takeIf(IncomingUpdate::valid)?.let { next ->
            identifiable.any { it.pkg == next.pkg && it.signer == next.signer && it.code == next.code }
        } == true) return null
    if (fits(rows)) return emptyList()
    if (incoming != null && !incoming.valid) return null
    val lookups=(rows.map { it.pkg } + listOfNotNull(incoming?.pkg)).distinct()
        .associateWith { runCatching { installed(it) } }
    val locals=lookups.mapValues { it.value.getOrNull() }
    val unknownPackages=lookups.filterValues { it.isFailure }.keys
    if (incoming != null && incoming.pkg in unknownPackages) return null
    if (incoming != null && locals[incoming.pkg]?.let { it.signer != incoming.signer } == true) return null
    val recovery=rows.filter { r ->
        val local=locals[r.pkg]
        r.valid && local != null && r.signer.isNotBlank() && r.signer==local.signer && r.code <= local.code
    }.groupBy { it.pkg }.values.mapNotNull { group -> group.maxWithOrNull(compareBy<RetainedApk> { it.code }.thenBy { it.time })?.name }.toSet()
    val normal = rows.filter(RetainedApk::normalCandidate)
    val replaceable = normal.filter { it.replaceableUpdate && it.reacquirable }
    val ambiguous = identifiable.groupBy { Triple(it.pkg,it.signer,it.code) }
        .filterValues { it.size > 1 }.keys
    val ambiguousGroups = ambiguous.mapTo(mutableSetOf()) { it.first to it.second }
    val packageSigners = identifiable.groupBy(RetainedApk::pkg)
        .mapValues { (_, values) -> values.map(RetainedApk::signer).distinct() }
    val latestNormal = normal.groupBy { it.pkg to it.signer }.values.flatMap { group ->
        val code=group.maxOf(RetainedApk::code)
        group.filter { it.code==code }.map(RetainedApk::name)
    }.toSet()
    val superseded = incoming?.takeIf { next ->
        val local = locals[next.pkg]
        next.valid && next.pkg == pkg && next.signer.isNotBlank() && next.pkg !in unknownPackages &&
            next.pkg to next.signer !in ambiguousGroups &&
            (local == null || local.signer == next.signer && local.code < next.code) &&
            normal.filter { it.pkg == next.pkg && it.signer == next.signer }
                .maxOfOrNull(RetainedApk::code)?.let { next.code > it } != false
    }?.let { next ->
        replaceable.filter { it.pkg == next.pkg && it.signer == next.signer &&
            it.code < next.code && Triple(it.pkg,it.signer,it.code) !in ambiguous }
            .mapTo(mutableSetOf(), RetainedApk::name)
    }.orEmpty()
    fun signerMatches(row: RetainedApk): Boolean {
        val local=locals[row.pkg]
        if (incoming != null && row.pkg == incoming.pkg && local != null && local.signer != incoming.signer) return false
        val expected=local?.signer ?: if (incoming != null && row.pkg == incoming.pkg) incoming.signer
            else packageSigners[row.pkg]?.singleOrNull()
        return expected != null && row.signer == expected
    }
    val candidates = rows.filter { it.reacquirable && it.pkg !in unknownPackages &&
        it.normalCandidate && it.signer.isNotBlank() && (it.pkg to it.signer) !in ambiguousGroups &&
        signerMatches(it) &&
        (!it.protected || it.name in superseded) && (it.name !in latestNormal || it.name in superseded) &&
        Triple(it.pkg,it.signer,it.code) !in ambiguous &&
        it.name !in recovery }
        .sortedWith(compareBy<RetainedApk> { it.time }.thenBy { it.name }).toMutableList()
    val left = rows.toMutableList()
    val deleted = mutableListOf<String>()
    while (!fits(left)) {
        val packageLimitViolated = left.count { it.pkg == pkg } >= 3
        val candidate = candidates.firstOrNull { !packageLimitViolated || it.pkg == pkg } ?: return null
        candidates.remove(candidate)
        left.remove(candidate)
        deleted += candidate.name
    }
    return deleted
}

internal fun retentionInstalled(result: Result<ApkInfo?>, absenceKnown: Boolean): ApkInfo? {
    val installed=result.getOrThrow()
    if (installed == null && !absenceKnown)
        throw SecurityException("導入状態を未導入と断定できません。")
    return installed
}

internal fun updateEligible(info: ApkInfo, local: ApkInfo?, api: Int) =
    info.sdk.supports(api) && compareInstalled(info,local,false)=="更新候補"

internal fun completeRetention(plan: List<String>, remove: (String) -> Unit, discardNew: () -> Unit): Int {
    var removed=0
    try {
        for (old in plan) {
            remove(old)
            removed++
        }
    } catch (failure: ImportFailure) {
        if (removed == 0) {
            discardNew()
            throw failure
        }
        throw ImportFailure("古いAPKの整理が一部失敗しました。失われた更新候補を作らないため、新しいAPKと整理済み履歴を保持します。")
    }
    return removed
}
