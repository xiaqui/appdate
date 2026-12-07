package jp.xiaqui.artifact

internal class UpdateDeferred(message: String) : java.io.IOException(message)

internal data class RetainedApk(val name: String, val pkg: String, val code: Long, val signer: String,
    val bytes: Long, val time: Long, val reacquirable: Boolean, val protected: Boolean, val valid: Boolean)

internal fun retainedPackage(fileName: String, recordedPackage: String) =
    recordedPackage.ifBlank { fileName.substringBefore('~',"") }

internal const val MAX_SHELF_BYTES = 512L * 1024 * 1024

internal fun decimalMb(bytes: Long): String = String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)

internal fun storageFits(rows: List<RetainedApk>, pkg: String, bytes: Long) =
    rows.size < 24 && rows.sumOf { it.bytes } + bytes <= MAX_SHELF_BYTES && rows.count { it.pkg == pkg } < 3

/** Null means no safe plan. Always keep one compatible rollback file per installed package. */
internal fun retentionPlan(rows: List<RetainedApk>, pkg: String, bytes: Long,
    installed: (String) -> ApkInfo?): List<String>? {
    fun fits(left: List<RetainedApk>) = storageFits(left,pkg,bytes)
    if (fits(rows)) return emptyList()
    val locals=rows.map { it.pkg }.distinct().associateWith { runCatching { installed(it) }.getOrNull() }
    val recovery=rows.filter { r ->
        val local=locals[r.pkg]
        r.valid && local != null && r.signer.isNotBlank() && r.signer==local.signer && r.code <= local.code
    }.groupBy { it.pkg }.values.mapNotNull { group -> group.maxWithOrNull(compareBy<RetainedApk> { it.code }.thenBy { it.time })?.name }.toSet()
    val candidates = rows.filter { it.reacquirable && !it.protected && it.name !in recovery }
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

internal fun updateEligible(info: ApkInfo, local: ApkInfo?, api: Int) =
    info.sdk.supports(api) && compareInstalled(info,local,false)=="更新候補"
