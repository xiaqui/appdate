package jp.xiaqui.artifact

import java.text.Collator
import java.util.Locale

internal data class StoreRow(val name: String, val versions: String, val status: String, val outcome: String)

internal fun appName(repo: String, metadata: List<ApkInfo>) =
    metadata.map { it.label }.distinct().singleOrNull() ?: repo

internal fun registrationFallbackName(r: Registration): String {
    val source = r.sources.filter { it.approved }.minByOrNull { it.priority }?.repository
    val repository = source ?: r.repo
    return repository.substringAfterLast('/').takeIf { it.isNotBlank() &&
        !it.matches(Regex("app-[0-9a-f]{16,}")) } ?: "アプリ"
}

internal fun registrationName(r: Registration): String = appName(registrationFallbackName(r),
    r.visible.firstOrNull()?.assets.orEmpty().mapNotNull { r.inspected[it.identity()] })

internal fun displayOrder(registrations: List<Registration>): List<Registration> {
    val collator = Collator.getInstance(Locale.JAPANESE).apply {
        strength = Collator.SECONDARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }
    return registrations.map { r ->
        r to registrationName(r)
    }.sortedWith { a, b ->
        val order = collator.compare(a.second, b.second)
        if (order == 0) a.first.repo.compareTo(b.first.repo) else order
    }.map { it.first }
}

internal fun refreshOrder(registrations: List<Registration>): List<String> =
    displayOrder(registrations).map { it.repo }

internal fun automaticRefreshOrder(registrations: List<Registration>): List<String> =
    refreshOrder(registrations.filterNot { it.paused })

internal fun refreshOrder(catalog: Catalog): List<String> {
    val names = catalog.names()
    return automaticRefreshOrder(names.mapNotNull(catalog::get))
}

internal fun activeDisplayOrder(order: List<String>?, registrations: List<Registration>): List<Registration> {
    if (order == null) return displayOrder(registrations)
    val byRepo = registrations.associateBy { it.repo }
    val fixed = order.mapNotNull(byRepo::get)
    val fixedRepos = order.toHashSet()
    return fixed + displayOrder(registrations.filterNot { it.repo in fixedRepos })
}

internal class PullRefreshGesture(private val threshold: Float) {
    private var startY = 0f
    private var startedAtTop = false

    fun start(atTop: Boolean, y: Float) {
        startedAtTop = atTop
        startY = y
    }

    fun release(atTop: Boolean, y: Float): Boolean =
        startedAtTop.also { startedAtTop = false } && atTop && y - startY >= threshold

    fun cancel() { startedAtTop = false }
}

internal fun installedForUninspected(r: Registration, installed: (String) -> ApkInfo?): ApkInfo? {
    val identity = r.appIdentity ?: return null
    val assets = r.visible.firstOrNull()?.assets.orEmpty()
    if (identity.pkg.isBlank() || identity.signer.isBlank() || assets.size != 1 ||
        assets.single().identity() in r.inspected) return null
    val sources = r.sources.filter { it.approved }
    if (sources.any { source ->
        source.history.normalReleases().firstOrNull { r.previews || !it.preview }?.assets.orEmpty().size > 1
    }) return null
    val inspected = r.inspected.values + sources.flatMap { it.inspected.values }
    if (inspected.any { it.pkg != identity.pkg || it.signer != identity.signer }) return null
    return runCatching { installed(identity.pkg) }.getOrNull()
        ?.takeIf { it.pkg == identity.pkg && it.signer == identity.signer }
}

internal fun rowFor(r: Registration, absenceKnown: Boolean, api: Int = 0, installed: (String) -> ApkInfo?): StoreRow {
    val assets = r.visible.firstOrNull()?.assets.orEmpty()
    val metadata = assets.mapNotNull { r.inspected[it.identity()] }
    val name = appName(registrationFallbackName(r), metadata)
    val currentSelection = r.sources.isEmpty() || r.sourceSelectionCurrent
    val displayed = metadata.singleOrNull()?.takeIf { assets.size == 1 }
    val selected = displayed?.takeIf { currentSelection }
    val pkg = metadata.map { it.pkg }.distinct().singleOrNull()?.takeIf { metadata.size == assets.size }
    var queryFailed = false
    val local = try { pkg?.let(installed) } catch (_: Exception) { queryFailed=true; null }
    // versionCode remains the comparison key and is available on the detail screen.
    fun version(info: ApkInfo) = info.version.ifBlank { "名称不明" }
    val left = (local ?: installedForUninspected(r, installed))?.let(::version) ?: if (pkg != null && absenceKnown && !queryFailed) "未導入" else "未確認"
    val right = displayed?.let(::version) ?: "未確認"
    val comparison = when {
        !currentSelection && r.sourceNotice.startsWith("全配布元の確認成功") -> "配布なし"
        !currentSelection -> "確認保留"
        api > 0 && selected != null && selected.sdk.min > 0 && !selected.sdk.supports(api) -> "端末OS非対応"
        selected != null -> compareInstalled(selected, local, absenceKnown && !queryFailed)
        assets.size > 1 -> "複数APK"
        assets.size == 1 && r.fetched != 0L -> "APK要確認"
        assets.isEmpty() && r.fetched != 0L -> "配布なし"
        else -> "未確認"
    }
    val failed = r.error.isNotEmpty()
    val http = Regex("HTTP [0-9]{3}").find(r.error)?.value
    val inspectionFailed = r.error.startsWith(APK_INSPECTION_FAILED)
    val status = if (r.paused) "更新停止中" else if (inspectionFailed) APK_INSPECTION_FAILED else if (failed) listOfNotNull("確認失敗", http).joinToString(" ") else comparison
    val source = if ((!currentSelection || failed && !inspectionFailed) && r.fetched != 0L) "前回" else if (failed) "参考" else "最新"
    val installedText = if (left == "未導入") left else "導入 $left"
    return StoreRow(name + " · " + (displayed?.sdk?.label ?: "Android 要確認"), "$installedText → $source $right", status,
        if (r.paused) "停止" else if (failed) "失敗" else comparison)
}

internal fun batchSummary(repos: List<String>, check: (String) -> StoreRow?): String {
    return countSummary(batchCounts(repos, check))
}

