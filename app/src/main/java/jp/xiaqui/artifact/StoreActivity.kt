package jp.xiaqui.artifact

import android.app.Activity
import android.app.ActionBar
import android.app.AlertDialog
import android.content.Intent
import android.content.ActivityNotFoundException
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.*
import java.io.File
import java.util.concurrent.Executors

internal fun protectSensitiveDialog(dialog: AlertDialog) {
    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
}

internal fun Activity.installAppTitle(enabled: Boolean = true, action: () -> Unit) {
    title = "AppDate Center"
    val bar = actionBar ?: return
    val view = TextView(this).apply {
        text = "AppDate Center"; textSize = 18f; setTypeface(typeface, Typeface.BOLD)
        gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
        isEnabled = enabled
        setPadding((8 * resources.displayMetrics.density).toInt(), 0, 0, 0)
        setOnClickListener { if (enabled) action() }
    }
    bar.setDisplayShowTitleEnabled(false)
    bar.setDisplayShowCustomEnabled(true)
    bar.setCustomView(view, ActionBar.LayoutParams(
        android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL))
}

internal fun shouldReturnToTop(requested: Boolean, busy: Boolean) = requested && !busy

internal fun isCatalogTop(settings: Boolean, shelf: Boolean, selected: String?, releaseId: Long?,
    historyRepo: String?, browsingHistory: Boolean) =
    !settings && !shelf && selected == null && releaseId == null && historyRepo == null && !browsingHistory

internal fun forgejoApprovalDialog(activity: Activity, report: ForgejoDiscoveryReport,
    approve: (List<ForgejoCandidate>) -> Unit): AlertDialog? {
    if (report.candidates.isEmpty()) return null
    val pad = (16 * activity.resources.displayMetrics.density).toInt()
    val checked = BooleanArray(report.candidates.size) { true }
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, pad / 2)
        addView(TextView(activity).apply {
            text = "packageNameと署名をAPK実体で確認済みです。候補を確認し、不要な配布元はチェックを外してください。承認後はForgejo優先、既存GitHubは予備になります。"
            setPadding(0, pad / 2, 0, pad / 2)
        })
    }
    val boxes = report.candidates.mapIndexed { index, candidate ->
        val target = candidate.existingRepo?.let { "既存アプリへ配布元追加" } ?: "新規アプリ登録"
        CheckBox(activity).apply {
            text = "${candidate.info.label} ${candidate.info.version} (${candidate.info.code})\n" +
                "${candidate.source.repository} · $target"
            isChecked = true
            isAllCaps = false
            contentDescription = "Forgejo候補 ${index + 1}"
            setPadding(0, pad / 3, 0, pad / 3)
            content.addView(this)
        }
    }
    val scroll = ScrollView(activity).apply { addView(content) }
    val dialog = AlertDialog.Builder(activity).setTitle("Forgejo配布元の承認")
        .setView(scroll).setNegativeButton("保留", null)
        .setPositiveButton("選択した候補を承認", null).create()
    dialog.setOnShowListener {
        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fun update() { positive.isEnabled = checked.any { it } }
        boxes.forEachIndexed { index, box ->
            box.setOnCheckedChangeListener { _, value -> checked[index] = value; update() }
        }
        positive.setOnClickListener {
            val selected = report.candidates.filterIndexed { index, _ -> checked[index] }
            if (selected.isNotEmpty()) { dialog.dismiss(); approve(selected) }
        }
        update()
    }
    return dialog
}

internal fun manualDownloadTitle(count: Int) = "未取得の更新を一括ダウンロード（${count}件）"

internal fun manualDownloadSummary(candidates: List<ManualUpdate>) = candidates.joinToString("\n") {
    val installed = it.installed.version.ifBlank { it.installed.code.toString() }
    val latest = it.candidate.version.ifBlank { it.candidate.code.toString() }
    "${it.candidate.label.ifBlank { it.repo }}　$installed → $latest　${decimalMb(it.asset.size)}"
} + "\n\n合計 約${decimalMb(candidates.sumOf { it.asset.size })}"

internal open class PullRefreshScrollView(context: android.content.Context) : ScrollView(context) {
    private val gesture = PullRefreshGesture(72 * resources.displayMetrics.density)
    var onPullRefresh: (() -> Unit)? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> gesture.start(scrollY == 0, event.y)
            MotionEvent.ACTION_UP -> if (gesture.release(scrollY == 0, event.y)) {
                val refresh = onPullRefresh
                if (refresh != null) {
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    post { refresh() }
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> gesture.cancel()
        }
        return super.dispatchTouchEvent(event)
    }
}

class StoreActivity : Activity() {
    private companion object { const val WIFI_PANEL_REQUEST = 9230 }
    private lateinit var catalog: Catalog
    private lateinit var service: StoreService
    private lateinit var panel: LinearLayout
    private lateinit var scroller: PullRefreshScrollView
    private val executor = Executors.newSingleThreadExecutor()
    private var selected: String? = null
    private var releaseId: Long? = null
    private var releaseSourceKey: String? = null
    private var historyRepo: String? = null
    private var browsedHistory: ReleaseBrowseResult? = null
    private val browsedInspected = mutableMapOf<String, ApkInfo>()
    private val vault by lazy { StoredAuth(this) }
    private val batch by lazy { BatchResults(this) }
    private val batchPrefs by lazy { getSharedPreferences("batch-result", MODE_PRIVATE) }
    private val imports by lazy { getSharedPreferences("repo-import-result", MODE_PRIVATE) }
    private val automatic by lazy { AutoSettings(this) }
    private val manualListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "running-redraw" || key == "attempt" || key == "finished") requestRedraw()
        if (key == "manual-summary") runOnUiThread {
            manualSummaryView?.let { view ->
                view.text = automatic.manualSummary()
                view.visibility = if (view.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
        }
    }
    private var manualSummaryView: TextView? = null
    private val connections by lazy { SourceConnections(this) }
    private val catalogPrefs by lazy { getSharedPreferences("store-v1", MODE_PRIVATE) }
    private var redrawPending = false
    private val redraw = Runnable {
        if (!isDestroyed && !isFinishing && !busy && !settings && !shelf) {
            redrawPending = false
            renderPreservingScroll()
        }
    }
    private val redrawHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private fun requestRedraw() {
        redrawPending = true
        redrawHandler.removeCallbacks(redraw)
        redrawHandler.post(redraw)
    }
    private val catalogListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || !key.startsWith("@")) requestRedraw()
    }
    private val batchListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "phase" || key == "checked" || key == "summary") requestRedraw()
    }
    private var busy = false
    private val manualOperations = ManualOperationSlot()
    private var operationStage: TextView? = null
    private var settings = false
    private var shelf = false
    private var offset = 0
    private var restoredScrollY: Int? = null
    private var wifiWaiter: ManualWifiWaiter? = null
    private var wifiDialog: AlertDialog? = null
    private val wifiObserver: (ManualWifiWaitStatus) -> Unit = { status ->
        if (status.waiting) showWifiWait(status) else {
            wifiDialog?.dismiss()
            wifiDialog = null
            wifiWaiter = null
            if (status.started) requestRedraw()
            else if (!isDestroyed && !isFinishing) notice(status.message)
        }
    }
    private val pad get() = (16 * resources.displayMetrics.density).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // Normal screens remain capturable; PAT dialogs use FLAG_SECURE.
        catalog = Catalog(this)
        service = StoreService(this, catalog)
        selected = state?.getString("repo")
        releaseId = state?.takeIf { it.containsKey("release") }?.getLong("release")
        offset = state?.getInt("offset") ?: 0
        restoredScrollY = state?.takeIf { it.containsKey("scrollY") }?.getInt("scrollY")
        shelf = state?.getBoolean("shelf") ?: intent.getBooleanExtra("shelf", false)
        settings = state?.getBoolean("settings") ?: intent.getBooleanExtra("settings", false)
        wifiWaiter = lastNonConfigurationInstance as? ManualWifiWaiter
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (shouldReturnToTop(intent.getBooleanExtra("top", false), busy)) top()
    }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("offset", offset)
        if (::scroller.isInitialized) out.putInt("scrollY", scroller.scrollY)
        out.putString("repo", selected)
        releaseId?.let { out.putLong("release", it) }
        out.putBoolean("settings", settings)
        out.putBoolean("shelf", shelf)
    }
    override fun onStart() {
        super.onStart()
        AutoUpdates.reconcileAsync(this)
        firstScreen.started()?.let { AutoUpdates.foreground(this, it) }
    }
    override fun onStop() {
        if (!isChangingConfigurations && wifiWaiter?.panelOpen() != true)
            wifiWaiter?.cancel("画面を離れたため、一括更新確認を中止しました。")
        firstScreen.stopped(isChangingConfigurations)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        catalogPrefs.registerOnSharedPreferenceChangeListener(catalogListener)
        batchPrefs.registerOnSharedPreferenceChangeListener(batchListener)
        automatic.prefs.registerOnSharedPreferenceChangeListener(manualListener)
        wifiWaiter?.attach(wifiObserver)
        wifiWaiter?.resume()
        if (!busy) renderPreservingScroll()
    }
    override fun onPause() {
        wifiWaiter?.pause()
        wifiWaiter?.detach()
        wifiDialog?.dismiss()
        wifiDialog = null
        catalogPrefs.unregisterOnSharedPreferenceChangeListener(catalogListener)
        batchPrefs.unregisterOnSharedPreferenceChangeListener(batchListener)
        redrawHandler.removeCallbacks(redraw)
        automatic.prefs.unregisterOnSharedPreferenceChangeListener(manualListener)
        super.onPause()
    }
    override fun onDestroy() {
        wifiWaiter?.detach()
        if (!isChangingConfigurations) wifiWaiter?.cancel("画面を離れたため、一括更新確認を中止しました。")
        manualOperations.cancelPending()
        if (isChangingConfigurations) executor.shutdown() else executor.shutdownNow()
        super.onDestroy()
    }

    override fun onRetainNonConfigurationInstance(): Any? = wifiWaiter

    @Deprecated("Activity result is used for the Android Wi-Fi panel on API 29+.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == WIFI_PANEL_REQUEST) wifiWaiter?.checkAfterPanel()
    }

    private fun page(heading: String) {
        manualSummaryView = null
        installAppTitle(!busy && !atTop(), ::top)
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad,pad,pad,pad) }
        scroller = PullRefreshScrollView(this).apply { addView(panel) }
        setContentView(scroller)
        label(heading, true)
    }
    private fun atTop() = isCatalogTop(settings, shelf, selected, releaseId, historyRepo, browsedHistory != null)
    private fun top() {
        if (atTop()) return
        settings = false; shelf = false; selected = null; releaseId = null; releaseSourceKey = null
        historyRepo = null; browsedHistory = null; browsedInspected.clear(); offset = 0
        render()
    }
    private fun label(value: String, heading: Boolean = false) {
        panel.addView(TextView(this).apply {
            text = value
            textSize = if (heading) 21f else 15f
            if (heading) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, pad / 3, 0, pad / 3)
        })
    }
    private fun button(title: String, enabled: Boolean = true, doIt: () -> Unit) {
        panel.addView(Button(this).apply {
            text = title
            isAllCaps = false
            isEnabled = enabled
            setOnClickListener { doIt() }
        })
    }
    private fun notice(value: String) = AlertDialog.Builder(this).setMessage(value).setPositiveButton("閉じる", null).show()
    private fun <T> work(title: String, run: () -> T, failed: ((Throwable) -> Unit)? = null,
        done: (T) -> Unit = { render() }) {
        if (busy) return
        busy = true
        val previousScroll = if (::scroller.isInitialized) scroller.scrollY else 0
        val previousSelection = selected
        val previousRelease = releaseId
        page(title)
        operationStage = TextView(this).also(panel::addView)
        label("戻ると処理を中止します。")
        executor.execute {
            val result = runCatching(run)
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    busy = false
                    operationStage = null
                    result.fold(done) { failure ->
                        if (failed != null) failed(failure) else {
                            render()
                            notice(if (failure is Exception) storeError(failure) else "処理に失敗しました。")
                        }
                    }
                    if (redrawPending) {
                        redrawPending = false
                        if (selected == previousSelection && releaseId == previousRelease) {
                            val current = scroller
                            current.post { current.scrollTo(0, previousScroll) }
                        }
                    }
                }
            }
        }
    }

    private fun <T> manualWork(title: String, run: () -> T, failed: ((Throwable) -> Unit)? = null,
        coverage: AutoUpdates.ManualCoverage = AutoUpdates.manualOperation(), done: (T) -> Unit = { render() }) {
        if (busy) {
            coverage.finish()
            return
        }
        val manual=manualOperations.accept(coverage::finish)
        try {
            work(title, {
                if (!manualOperations.start(manual)) throw InterruptedException()
                try {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    run()
                } finally { manualOperations.finish(manual) }
            }, failed, done)
        } catch (failure: RuntimeException) {
            manualOperations.finish(manual)
            throw failure
        }
    }

    private fun publishStage(message: String) {
        val view = operationStage ?: return
        runOnUiThread {
            if (busy && view === operationStage && !isDestroyed && !isFinishing) view.text = message
        }
    }

    private fun refreshFromUi(rows: List<Registration>) = AutoUpdates.manualCheck(this, service, rows, ::publishStage)

    private fun sourceDetails(r: Registration) {
        if (r.sources.isNotEmpty()) {
            label("承認済み配布元", true)
            val ordered = catalog.sources(r).sortedBy { it.priority }
            ordered.forEachIndexed { index, source ->
                val provider = if (source.provider == PROVIDER_GITHUB) "GitHub" else "Forgejo"
                val host = runCatching { java.net.URI(source.server).host }.getOrNull() ?: provider
                label("${index + 1}. $provider · $host · ${source.repository}${if (source.approved) "" else "（解除済み・履歴保持）"}\n" + when {
                    source.error.isNotEmpty() -> "今回失敗：${source.error}（Release情報取得 ${stamp(source.fetched)}）"
                    source.checked > 0 && source.history.normalReleases().firstOrNull { r.previews || !it.preview }?.assets.orEmpty().isEmpty() ->
                        "確認成功・今回の対象APKなし ${stamp(source.checked)}"
                    source.checked > 0 && source.history.normalReleases().firstOrNull { r.previews || !it.preview }?.let { release ->
                        release.assets.singleOrNull()?.let { source.inspected[it.identity()] } == null
                    } == true -> "確認成功・APK照合不能（未解析または複数APK） ${stamp(source.checked)}"
                    source.checked > 0 -> "確認成功 ${stamp(source.checked)}"
                    else -> "未確認"
                })
                checksumOption(service.integrity.sourceKey(source))
                if (source.approved && index > 0) button("この配布元を優先") {
                    val keys = ordered.map { it.key }.toMutableList().also { list ->
                        val key = list.removeAt(index); list.add(0, key)
                    }
                    try { catalog.reorderSources(r, keys); render() } catch (e: ImportFailure) { notice(e.message.orEmpty()) }
                }
                if (source.approved && ordered.count { it.approved } > 1) button("この配布元を解除") {
                    AlertDialog.Builder(this).setMessage("配布元 ${source.repository} を解除します。履歴と保存APKは削除しません。")
                        .setNegativeButton("戻る", null).setPositiveButton("解除") { _, _ ->
                            try { catalog.removeSource(r, source.key); render() } catch (e: ImportFailure) { notice(e.message.orEmpty()) }
                        }.show()
                }
                if (!source.approved) button("この配布元を再承認") {
                    try { catalog.approveSource(r, source.key); render() } catch (e: ImportFailure) { notice(e.message.orEmpty()) }
                }
            }
            label("障害時も設定した優先順位は書き換えません。復旧後は次回確認からこの順位へ戻ります。")
            val conflicts = sourceConflictCandidates(catalog.sources(r), r.previews)
            if (conflicts.isNotEmpty()) {
                label("同じversionCodeで内容の異なるAPKがあります。明示選択はこの版・SHA-256だけに適用し、通常の配布元優先順位は変更しません。別versionCodeや内容変更時は再び自動停止します。", true)
                conflicts.forEach { candidate ->
                    val provider = if (candidate.source.provider == PROVIDER_GITHUB) "GitHub" else "Forgejo"
                    val digest = candidate.asset.digest
                    val selectedChoice = r.sourceChoice?.let { it.sourceKey == candidate.source.key &&
                        it.versionCode == candidate.info.code && digest?.equals(it.digest, true) == true } == true
                    if (candidate.source.error.isNotEmpty()) {
                        label("$provider · ${candidate.source.repository} · 今回の確認に失敗（選択不可）")
                    } else if (digest.isNullOrBlank()) {
                        label("$provider · ${candidate.source.repository} · versionCode ${candidate.info.code}\nSHA-256未確認（選択不可）")
                    } else button("${if (selectedChoice) "選択済み：" else "この版を選択："}$provider · ${candidate.source.repository}\nversionCode ${candidate.info.code} · SHA-256 ${digest.take(12)}…") {
                        AlertDialog.Builder(this).setMessage(
                            "${candidate.source.repository} のAPKをversionCode ${candidate.info.code}の競合解決として選択します。\n\nSHA-256: $digest\n\n配布元の通常優先順位は変えません。")
                            .setNegativeButton("戻る", null).setPositiveButton("このAPKを選択") { _, _ ->
                                try { catalog.chooseSource(r, candidate.source.key); render() }
                                catch (e: ImportFailure) { notice(e.message.orEmpty()) }
                            }.show()
                    }
                }
            }
        }
        if (r.sources.isEmpty()) checksumOption(service.integrity.github(r.repo))
    }

    private fun latestSummary(r: Registration): String {
        val latest = r.visible.firstOrNull()
        val assets = latest?.assets.orEmpty()
        val infos = assets.mapNotNull { r.inspected[it.identity()] }
        val names = infos.map { it.label }.distinct().joinToString(" / ")
        val packages = infos.map { it.pkg }.distinct()
        fun version(info: ApkInfo) = info.version.ifBlank { "版名未確認" }
        return buildString {
            appendLine(names.ifBlank { registrationFallbackName(r) })
            installedForUninspected(r) { Installation.installed(this@StoreActivity, it) }?.let {
                appendLine("導入 ${version(it)}")
            }
            if (packages.size > 1) appendLine("複数パッケージ")
            if (latest != null) {
                appendLine((if (r.error.isEmpty() && (r.sources.isEmpty() || r.sourceSelectionCurrent)) "最新APK" else "保存済み取得情報") + " · ${latest.tag} ${if (latest.preview) "（プレリリース）" else "（正式版）"}")
                assets.take(4).forEach { a ->
                    val info = r.inspected[a.identity()]
                    appendLine(a.name + " · " + (info?.let { "${it.pkg} ${version(it)} (${it.code}) / ${Installation.status(this@StoreActivity, it, showVersionCode = false)}" } ?: "未解析・判定不能"))
                }
                if (assets.size > 4) appendLine("ほか ${assets.size - 4} 件")
            } else appendLine(if (r.fetched == 0L) "更新未確認" else "配布なし（対象APKなし）")
            appendLine("Release情報の最終取得 " + stamp(r.fetched))
            append("今回の確認 " + stamp(r.checked) + " · " + when {
                r.error.isNotEmpty() -> "失敗"
                r.sources.isNotEmpty() && !r.sourceSelectionCurrent && r.sourceNotice.startsWith("全配布元の確認成功") -> "成功（配布なし）"
                r.sources.isNotEmpty() && !r.sourceSelectionCurrent -> "一部確認 / 選択なし"
                r.checked > 0 && r.sourceNotice.isNotEmpty() -> "一部成功 / 状態あり"
                r.checked > 0 -> "成功"
                else -> "未記録"
            })
            if (r.error.isNotEmpty()) append("\n取得失敗 · ${r.error}")
            if (r.sourceNotice.isNotEmpty()) append("\n${r.sourceNotice}")
        }
    }

    private fun stamp(time: Long) = StoreTime.local(time)
    private fun row(r: Registration) = rowFor(r, Installation.absenceKnown(this), android.os.Build.VERSION.SDK_INT) { Installation.installed(this, it) }
    private fun addRow(r: Registration) {
        val info = row(r)
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = pad * 3
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(pad / 2, pad / 4, pad / 2, pad / 4)
            isFocusable = true
            val color = android.util.TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, color, true)
            setBackgroundResource(color.resourceId)
            setOnClickListener {
                selected = r.repo; releaseId = null; releaseSourceKey = null
                historyRepo = null; browsedHistory = null; browsedInspected.clear(); offset = 0; render()
            }
        }
        item.addView(TextView(this).apply {
            text = info.name; textSize = 16f; setTypeface(typeface, Typeface.BOLD)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        item.addView(TextView(this).apply {
            text = if (info.status == "未導入") info.versions else "${info.versions}　${info.status}"
            textSize = 14f
        })
        item.contentDescription = "${info.name}、${info.versions}、${info.status}"
        panel.addView(item)
    }

    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menu.add("設定").setOnMenuItemClickListener { if (!busy) { settings = true; shelf = false; render() }; true }
        menu.add("保存したAPK").setOnMenuItemClickListener { if (!busy) { settings = false; shelf = true; render() }; true }
        menu.add("端末のZIP / APKを開く").setOnMenuItemClickListener {
            if (!busy) startActivity(Intent(this, MainActivity::class.java)); true
        }
        return true
    }

    private fun checkAll() {
        val coverage = AutoUpdates.reserveManualRefresh(this) ?: return
        val state = runCatching { networkState(this) }.getOrElse { NetworkState(false, false, uncertain = true) }
        val wifi = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        val enabled = runCatching { wifi?.isWifiEnabled == true }.getOrDefault(false)
        val action = manualWifiAction(state, enabled, android.os.Build.VERSION.SDK_INT)
        val waiter = ManualWifiWaiter(this, coverage)
        wifiWaiter = waiter
        waiter.attach(wifiObserver, showInitial = action != ManualWifiAction.START)
        waiter.resume()
        waiter.watch()
        when (action) {
            ManualWifiAction.ENABLE_AND_WAIT -> {
                @Suppress("DEPRECATION")
                val requested = runCatching { wifi?.setWifiEnabled(true) == true }.getOrDefault(false)
                if (!requested) waiter.cancel("Wi-FiをONにできなかったため、一括更新確認を保留しました。")
            }
            ManualWifiAction.OPEN_PANEL_AND_WAIT -> if (!openWifiSettings()) {
                waiter.cancel("Wi-Fi設定を開けなかったため、一括更新確認を保留しました。")
            }
            ManualWifiAction.START, ManualWifiAction.WAIT -> Unit
        }
    }

    private fun showWifiWait(status: ManualWifiWaitStatus) {
        val current = wifiDialog
        if (current?.isShowing == true) {
            current.setMessage(status.message)
            current.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled = status.canOpenSettings
            return
        }
        val dialog = AlertDialog.Builder(this).setTitle("一括更新確認")
            .setMessage(status.message).setNegativeButton("中止", null)
            .setNeutralButton("Wi-Fi設定", null).create()
        dialog.setOnCancelListener { wifiWaiter?.cancel() }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { wifiWaiter?.cancel() }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled = status.canOpenSettings
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (!openWifiSettings()) wifiWaiter?.cancel("Wi-Fi設定を開けなかったため、一括更新確認を保留しました。")
                dialog.dismiss()
            }
        }
        wifiDialog = dialog
        dialog.show()
    }

    private fun openWifiSettings(): Boolean {
        if (wifiWaiter?.panelOpened() != true) return false
        val primary = if (android.os.Build.VERSION.SDK_INT >= 29)
            Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
        return try {
            startActivityForResult(primary, WIFI_PANEL_REQUEST)
            true
        } catch (_: ActivityNotFoundException) {
            try {
                startActivityForResult(Intent(Settings.ACTION_WIFI_SETTINGS), WIFI_PANEL_REQUEST)
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }

    private fun <T> itemsPage(items: List<T>, draw: (T) -> Unit) {
        val pageSize = 20
        val start = offset.coerceIn(0, (items.size - 1).coerceAtLeast(0) / pageSize * pageSize)
        if (start > 0) button("前の20件") { offset = start - pageSize; render() }
        items.drop(start).take(pageSize).forEach(draw)
        if (start + pageSize < items.size) button("次の20件") { offset = start + pageSize; render() }
    }
    private fun render() {
        if (settings) {
            page("認証設定")
            label("共通PATは権限のある全repoで利用します。Release情報は個別PAT、共通PAT、匿名の順に認証を選びます。公開APK本体は匿名で直接取得します。新しいprivate repoはGitHub側でトークンの対象に追加し、必要なら組織の承認を確認してください。期限切れ・失効時は新しいPATを登録してください。")
            button("共通PATの登録・変更・解除") { auth(null) }
            label("共通PAT保存後、APIが列挙した未登録repoのRelease履歴を確認し、APK配布履歴があるrepoだけを自動追加します。再取得は追加専用です。既存登録は削除しません。APIに出ないrepoは手動登録してください。")
            button("repoを再取得") { importCommon() }
            imports.getString("summary", null)?.let { label(it) }
            label("追加の配布元", true)
            label("Forgejoは接続先・owner・PATをサーバー単位で登録します。限定repo PATでは一括取得が403になるため、そのまま個別URL登録を利用できます。候補を確認して承認するまで既存アプリの優先順位は変えません。")
            button("Forgejo接続先を登録・repo取得") { forgejoConnection() }
            connections.all().forEach { connection ->
                val host = runCatching { java.net.URI(connection.server).host }.getOrNull() ?: "Forgejo"
                label("$host / ${connection.owner}")
                button("このForgejoからrepoを再取得") { importForgejo(connection) }
                button("repo URL / owner/repoを手動登録") { manualForgejo(connection) }
                button("この接続設定とPATを解除") {
                    AlertDialog.Builder(this).setMessage("接続設定を解除します。承認済み配布元・履歴・保存APKは削除しません。")
                        .setNegativeButton("戻る", null).setPositiveButton("解除") { _, _ ->
                            try { vault.forgetSource(connection.key); connections.remove(connection.key); render() }
                            catch (e: ImportFailure) { notice(e.message.orEmpty()) }
                        }.show()
                }
            }
            fun option(title: String, checked: Boolean, reschedule: Boolean = true, change: (Boolean) -> Unit) {
                panel.addView(CheckBox(this).apply {
                    text = title
                    isChecked = checked
                    setOnCheckedChangeListener { _, value ->
                        change(value)
                        if (reschedule) AutoUpdates.schedule(this@StoreActivity)
                    }
                })
            }
            label("自動更新", true)
            option("起動時の自動更新確認", automatic.startupEnabled) { automatic.startupEnabled = it }
            option("前回確認から1時間後のバックグラウンド定期確認", automatic.periodicEnabled) { automatic.periodicEnabled = it }
            option("Wi-Fi接続時の更新APK自動保存", automatic.downloadEnabled) { automatic.downloadEnabled = it }
            label("3項目は独立して動作します。自動保存をOFFにしても、Wi-Fi接続時は更新確認に必要なAPKを一時取得して解析します。手動取得も利用でき、インストールは必ずOSの確認画面で操作します。")
            option("VPN経由のWi-Fi通信を許可する（モバイル通信なし）", automatic.vpnWifiAllowed, reschedule = false) {
                automatic.vpnWifiAllowed = it
            }
            label("NoRoot Firewall等を使用し、モバイル通信を使わない環境向けです。VPNの実際の経路がWi-Fiであることは保証できません。モバイル通信を使用しないことを確認して有効にしてください。")
            label("同じアプリの上位版を保存できたとき、照合済みの古い通常版APKと対応する保存記録を整理します。取り込み、検収、使用中のAPKは保持します。")
            label(if (AutoUpdates.notificationsEnabled(this)) "更新通知は有効です。" else "更新通知は無効です。保存APKは一覧から開けます。")
            button("通知を許可 / 通知設定") {
                if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
                else startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
            }
            label(automatic.state())
            return
        }
        if (shelf) { library(); return }
        val currentKey = selected?.let(catalog::canonical)
        if (currentKey != selected) {
            selected = currentKey
            releaseId = null
            releaseSourceKey = null
            historyRepo = null
            browsedHistory = null
            browsedInspected.clear()
        }
        val r = currentKey?.let(catalog::get)
        if (r != null) {
            if (historyRepo != r.repo) browsedHistory = null
            val release = browsedHistory?.releases?.firstOrNull {
                it.id == releaseId && it.sourceKey == releaseSourceKey
            }
            if (release != null) { assets(r, release); return }
            releaseId = null
            releaseSourceKey = null
            page(registrationName(r))
            val latest = r.visible.firstOrNull()
            val asset = latest?.assets?.singleOrNull()
            val info = asset?.let { r.inspected[it.identity()] }
            val row = rowFor(r, Installation.absenceKnown(this), android.os.Build.VERSION.SDK_INT) {
                Installation.installed(this, it)
            }
            label(row.versions)
            if (catalog.pendingAuth() != null) label("認証移行の完了待ち。登録を編集→保存で再試行してください。旧認証は保持しています。")
            if (r.paused) label("更新停止中")
            if (r.error.isNotEmpty()) label(r.error)
            if (r.sourceNotice.isNotEmpty()) label(r.sourceNotice)
            r.sources.filter { it.approved }.map { it.error }.filter { it.isNotEmpty() && it != r.error }
                .distinct().forEach { label(it) }
            if (sourceConflictCandidates(r.sources, r.previews).isNotEmpty())
                label("同じ版で内容の異なるAPKがあります。技術情報で配布元を確認できます。")
            if (row.status !in setOf("同一版", "更新あり", "未導入", "更新停止中")) label(row.status)
            val displayedNotesKey = service.latestNotesTarget(r)?.key
            val notes = ReleaseNotePanel(this, info?.pkg ?: r.appIdentity?.pkg, acceptanceExpanded = false,
                load = service::loadReleaseNote) {
                selected?.takeIf { it == r.repo && releaseId == null }?.let(catalog::get)
                    ?.let(service::latestNotesTarget)?.takeIf { it.key == displayedNotesKey }
            }
            panel.addView(notes.changes)
            if (r.error.isEmpty() && r.sourceSelectionCurrent) {
                if (latest != null && asset != null) {
                    AutoUpdates.detailOutcome(this, r, asset)?.let { label("最新APKの自動/一括取得：$it") }
                    val installed = info?.let { Installation.installed(this, it.pkg) }
                    val update = info != null && updateEligible(info, installed, android.os.Build.VERSION.SDK_INT)
                    val install = info != null && installed == null && Installation.absenceKnown(this) &&
                        info.sdk.supports(android.os.Build.VERSION.SDK_INT)
                    if (update || install) apkAction(r, latest, asset,
                        operation = if (update) "アップデート" else "インストール")
                    else if (info != null && info.sdk.supports(android.os.Build.VERSION.SDK_INT))
                        apkAction(r, latest, asset, operation = "インストール", onlyIfSaved = true)
                    else if (info == null)
                        apkAction(r, latest, asset, operation = "インストール", onlyIfSaved = true)
                }
            }
            val ownRegistration = (r.appIdentity?.pkg ?: info?.pkg) == packageName
            if (ownRegistration && latest != null) {
                val current = r.sourceSelectionCurrent && (r.error.isEmpty() || r.error.startsWith(APK_INSPECTION_FAILED))
                val candidate = if (current) "最新版候補" else "前回取得の候補"
                val version = info?.version?.takeIf { it.isNotBlank() } ?: latest.tag
                label("$candidate $version の実機検収・リリースノート")
            }
            panel.addView(notes.acceptance)
            panel.addView(notes.full)
            notes.refresh()
            if (ownRegistration) installedAcceptance(r)
            panel.addView(CheckBox(this).apply {
                text = "更新一時停止"
                isChecked = r.paused
                setOnCheckedChangeListener { _, value ->
                    if (value == r.paused) return@setOnCheckedChangeListener
                    try {
                        catalog.updatePaused(r, value)
                        AutoUpdates.reconcileAsync(this@StoreActivity)
                        render()
                    } catch (e: ImportFailure) { notice(e.message.orEmpty()); render() }
                }
            })
            button("更新を確認 / 再試行", enabled = !AutoUpdates.manualRefreshPending()) { refresh(listOf(r)) }
            panel.disclosure("技術情報") {
                val page = panel
                panel = this
                try {
                    label(if (r.previews) "最新の対象：正式版＋プレリリース" else "最新の対象：正式版のみ")
                    label(latestSummary(r))
                    addView(notes.technical)
                    sourceDetails(r)
                } finally { panel = page }
            }
            button("個別PATの設定・再認証") { auth(r) }
            button("登録を編集") { edit(r) }
            label("Release履歴（この画面だけの一時取得）", true)
            val browsing = browsedHistory
            if (browsing == null) button("過去のRelease一覧を取得") {
                work("Release履歴を取得中…", { service.browseHistory(r) }) { result ->
                    if (selected == r.repo) {
                        historyRepo = r.repo; browsedHistory = result; browsedInspected.clear(); offset = 0
                    }
                    render()
                }
            } else {
                browsing.errors.forEach { label("履歴取得失敗 · $it") }
                if (browsing.releases.isEmpty() && browsing.errors.isEmpty()) label("対象のReleaseはありません。")
                itemsPage(browsing.releases) { h ->
                    val source = catalog.sources(r).firstOrNull { it.key == h.sourceKey }
                    val provider = if (source?.provider == PROVIDER_FORGEJO) "Forgejo" else "GitHub"
                    val attachments = if (h.assetsComplete) "APK ${h.assets.size} 件" else "添付は選択時に確認"
                    button("${releaseDisplayName(h)} · ${if (h.preview) "プレリリース" else "正式版"}\n" +
                        "${StoreTime.published(h.published)} · $attachments · $provider") {
                        if (h.assetsComplete) {
                            releaseId = h.id; releaseSourceKey = h.sourceKey; offset = 0; render()
                        } else work("Release詳細を取得中…", { service.browseDetails(r, h) }) { details ->
                            if (selected == r.repo && browsedHistory === browsing) {
                                browsedHistory = browsing.copy(releases = browsing.releases.map { if (it == h) details else it })
                                releaseId = details.id; releaseSourceKey = details.sourceKey; offset = 0
                            }
                            render()
                        }
                    }
                }
                button("Release一覧を再取得") {
                    work("Release履歴を再取得中…", { service.browseHistory(r) }) { result ->
                        if (selected == r.repo) {
                            historyRepo = r.repo; browsedHistory = result; browsedInspected.clear(); offset = 0
                        }
                        render()
                    }
                }
            }
            button("登録を削除") {
                AlertDialog.Builder(this).setMessage("${r.repo}の登録と取得キャッシュを削除します。保存したAPKは残ります。")
                    .setNegativeButton("戻る", null).setPositiveButton("登録を削除") { _, _ ->
                        try { synchronized(repoDataLock) { RepoMigration(this, catalog, vault).finishAuth(); catalog.requireIdle(); vault.forget(r.repo); if (catalog.remove(r.repo)) selected = null } }
                        catch (e: ImportFailure) { notice(e.message.orEmpty()) }
                        render()
                    }.show()
            }
            return
        }
        selected = null
        page("アプリ一覧")
        val registrations = catalog.names()
        val actions = LinearLayout(this).apply {
            orientation = if (resources.configuration.fontScale > 1.4f ||
                resources.configuration.screenWidthDp < 320) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        fun action(name: String, enabled: Boolean = true, click: () -> Unit) {
            val control = Button(this).apply { text = name; isAllCaps = false; setOnClickListener { click() } }
            control.isEnabled = enabled
            if (actions.orientation == LinearLayout.HORIZONTAL)
                actions.addView(control, LinearLayout.LayoutParams(0, -2, 1f))
            else actions.addView(control)
        }
        action("登録追加") { edit(null) }
        if (registrations.isNotEmpty()) action("一括更新確認", !AutoUpdates.busy()) { checkAll() }
        panel.addView(actions)
        val download = Button(this).apply {
            text = "未取得の更新を一括ダウンロード（確認中）"
            isAllCaps = false
            isEnabled = false
        }
        panel.addView(download)
        executor.execute {
            val candidates = AutoUpdates.manualCandidates(this)
            runOnUiThread {
                if (isDestroyed || isFinishing || download.parent !== panel) return@runOnUiThread
                download.text = manualDownloadTitle(candidates.size)
                download.isEnabled = candidates.isNotEmpty() && !AutoUpdates.busy()
                download.setOnClickListener {
                    if (AutoUpdates.busy()) return@setOnClickListener
                    confirmManualUpdates(candidates)
                }
            }
        }
        batch.display()?.let { label(it) }
        val downloadSummary = automatic.manualSummary()
        manualSummaryView = TextView(this).apply {
            text = downloadSummary
            visibility = if (downloadSummary.isEmpty()) View.GONE else View.VISIBLE
            panel.addView(this)
        }
        itemsPage(activeDisplayOrder(batch.runningOrder(), registrations.mapNotNull(catalog::get)), ::addRow)
        if (registrations.isNotEmpty())
            scroller.onPullRefresh = { if (!AutoUpdates.busy()) checkAll() }
    }

    private fun renderPreservingScroll() {
        val oldY = restoredScrollY ?: if (::scroller.isInitialized) scroller.scrollY else 0
        restoredScrollY = null
        render()
        scroller.post { if (!isDestroyed && !isFinishing) scroller.scrollTo(0, oldY) }
    }

    private fun edit(r: Registration?) {
        val hasGitHub = r == null || catalog.sources(r).any { it.provider == PROVIDER_GITHUB }
        val field = EditText(this).apply { hint = "owner/repo または GitHub URL"; setSingleLine(); setText(r?.repo.orEmpty()) }
        val preview = CheckBox(this).apply { text = "最新の対象にプレリリースも含める"; isChecked = r?.previews ?: true }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad,0,pad,0)
            if (hasGitHub) addView(field)
            addView(preview)
        }
        if (r != null && hasGitHub) fields.addView(Button(this).apply {
            text = "中断復旧：未登録の変更先PATを解除"
            setOnClickListener {
                try {
                    val name = repoName(field.text.toString())
                    AlertDialog.Builder(this@StoreActivity)
                        .setMessage("変更先「$name」に中断時の個別PATが残った場合のみ解除します。旧登録「${r.repo}」の認証・履歴・APKは保持します。解除後に保存を再試行してください。")
                        .setNegativeButton("戻る", null)
                        .setPositiveButton("変更先PATを解除") { _, _ ->
                            try {
                                RepoMigration(this@StoreActivity, catalog, vault).clearUnregisteredDestination(r.repo, name)
                                notice("変更先PATを解除しました。保存を再試行してください。")
                            } catch (e: ImportFailure) { notice(e.message.orEmpty()) }
                        }.show()
                } catch (e: ImportFailure) { field.error = e.message }
            }
        })
        val title = when { r == null -> "リポジトリ登録"; hasGitHub -> "登録を編集（改名はGitHub IDを確認）"; else -> "表示設定を編集" }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(fields)
            .setNegativeButton("戻る", null).setPositiveButton("保存", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val previews = preview.isChecked
                    if (r != null && !hasGitHub) {
                        val updated = catalog.updatePreviews(r, previews)
                        dialog.dismiss(); selected = updated.repo; releaseId = null; render()
                    } else if (r != null) {
                        val name = repoName(field.text.toString())
                        dialog.dismiss()
                        work("GitHub ID・認証を確認して登録を保存中…", {
                            RepoMigration(this, catalog, vault).rename(r, name, previews)
                        }) { updated ->
                            selected = updated.repo; releaseId = null; render()
                        }
                    } else {
                        val name = repoName(field.text.toString())
                        dialog.dismiss()
                        work("登録を保存・初回確認中…", {
                            synchronized(updateCheckLock) {
                                val added = RepoMigration(this, catalog, vault).register(name, previews)
                                refreshFromUi(listOf(added))
                                catalog.convergeSources()
                                added
                            }
                        }) { updated ->
                            selected = updated.repo; releaseId = null; render()
                        }
                    }
                } catch (e: ImportFailure) {
                    if (hasGitHub) field.error = e.message else notice(e.message.orEmpty())
                }
            }
        }
        dialog.show()
    }

    private fun auth(r: Registration?) {
        val field = EditText(this).apply {
            hint = "fine-grained PAT"; setSingleLine(); isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            if (android.os.Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        val dialog = AlertDialog.Builder(this).setTitle(r?.repo ?: "共通PAT")
            .setMessage("Contents読み取り権限。端末内に暗号化保存します。個別PATを解除すると共通PATに戻ります。")
            .setView(field).setNegativeButton("戻る", null).setNeutralButton("認証を解除") { _,_ ->
                try {
                    if (r == null) vault.forgetCommon() else vault.forget(r.repo)
                    renderPreservingScroll()
                } catch (e: ImportFailure) { notice(e.message.orEmpty()) }
            }
            .setPositiveButton(if (r == null) "保存" else "認証して確認", null).create()
        protectSensitiveDialog(dialog)
        dialog.setOnShowListener {
            protectSensitiveDialog(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val token = field.text.toString().trim()
                if (!Regex("[A-Za-z0-9_]{1,500}").matches(token)) field.error = "トークンを確認してください。"
                else try {
                    if (r == null) vault.useCommon(token) else vault.use(r.repo, token)
                    field.text.clear(); dialog.dismiss()
                    if (r != null) refresh(listOf(r)) else importCommon(returnHome = true)
                }
                catch (e: ImportFailure) { field.error = e.message }
            }
        }
        dialog.show()
    }

    private fun forgejoConnection() {
        val server = EditText(this).apply { hint = "https://forgejo.example/subpath"; setSingleLine() }
        val owner = EditText(this).apply { hint = "owner（ユーザーまたは組織）"; setSingleLine() }
        val token = EditText(this).apply {
            hint = "Forgejo PAT"; setSingleLine(); isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad,0,pad,0)
            addView(server); addView(owner); addView(token) }
        val dialog = AlertDialog.Builder(this).setTitle("Forgejo接続先")
            .setMessage("repo一括取得にはread:userとread:repositoryを使用します。限定repo PATは個別URL登録で利用できます。PATはこの接続先だけに送信し、端末内へ暗号化保存します。")
            .setView(fields).setNegativeButton("戻る", null).setPositiveButton("保存して候補取得", null).create()
        protectSensitiveDialog(dialog)
        dialog.setOnShowListener {
            protectSensitiveDialog(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val value = token.text.toString().trim()
                    if (!Regex("[A-Za-z0-9_\\-]{1,500}").matches(value)) throw ImportFailure("Forgejo PATを確認してください。")
                    val connection = connections.saveForgejo(server.text.toString(), owner.text.toString())
                    vault.useSource(connection.key, value)
                    token.text.clear(); dialog.dismiss(); importForgejo(connection)
                } catch (e: ImportFailure) { token.error = e.message }
            }
        }
        dialog.show()
    }

    private fun importForgejo(connection: SourceConnection) {
        confirmApkNetwork("今回だけForgejoの登録候補APKを取得して解析しますか？") { override ->
            discoverForgejo(connection, override)
        }
    }

    private fun discoverForgejo(connection: SourceConnection, override: Boolean) {
        work("Forgejoのrepo・APKを確認中…", run = {
            val token = vault.tokenForSource(connection.key) ?: throw ImportFailure("Forgejo PATを再入力してください。")
            service.discoverForgejo(connection, token) { requireApkNetwork(this, "APK解析", override) }
        }, done = { report ->
            imports.edit().putString("summary", report.summary).commit()
            showForgejoCandidates(report)
        }, failed = { failure ->
            render()
            if (failure is ForgejoEnumerationDenied) {
                AlertDialog.Builder(this).setTitle("repo一括取得を利用できません")
                    .setMessage(failure.message)
                    .setNegativeButton("閉じる", null)
                    .setPositiveButton("repoを個別登録") { _, _ -> manualForgejo(connection) }
                    .show()
            } else notice(if (failure is Exception) storeError(failure) else "処理に失敗しました。")
        })
    }

    private fun manualForgejo(connection: SourceConnection) {
        val field = EditText(this).apply { hint = "owner/repo またはForgejo repo URL"; setSingleLine() }
        val dialog = AlertDialog.Builder(this).setTitle("Forgejo repoを手動登録").setView(field)
            .setNegativeButton("戻る", null).setPositiveButton("APKを確認", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = field.text.toString()
                confirmApkNetwork("今回だけForgejoの登録候補APKを取得して解析しますか？") { override ->
                    dialog.dismiss()
                    work("Forgejo repo・APKを確認中…", {
                        val token = vault.tokenForSource(connection.key) ?: throw ImportFailure("Forgejo PATを再入力してください。")
                        service.discoverForgejoRepo(connection, token, raw) { requireApkNetwork(this, "APK解析", override) }
                    }) { report -> imports.edit().putString("summary", report.summary).commit(); showForgejoCandidates(report) }
                }
            }
        }
        dialog.show()
    }

    private fun showForgejoCandidates(report: ForgejoDiscoveryReport) {
        if (report.candidates.isEmpty()) { render(); notice(report.summary); return }
        forgejoApprovalDialog(this, report) { selectedCandidates ->
                work("配布元を登録・初回確認中…", {
                    synchronized(updateCheckLock) {
                        val approval = service.approveForgejo(selectedCandidates)
                        val approved=approval.approved.distinctBy { it.repo }
                        refreshFromUi(approved.mapNotNull { catalog.get(it.repo) })
                        catalog.convergeSources()
                        approval
                    }
                }) { approval -> settings = false; selected = null; render(); notice(approval.summary) }
        }!!.show()
    }

    private fun importCommon(returnHome: Boolean = false) {
        work("repoを登録・更新確認中…", {
            synchronized(updateCheckLock) {
                val token = vault.commonToken() ?: throw ImportFailure("共通PATを登録してください。手動登録も利用できます。")
                catalog.requireIdle()
                val report = importRepos(token, GitHubRepos(GitHubRateLimits.app)::page, GitHubApkReleases(GitHubRateLimits.app)::page,
                    catalog::observeRemote, catalog::addRemote,
                    current = { vault.commonToken() == token }, progress = { report ->
                        if (!imports.edit().putString("summary", report.summary).commit())
                            throw ImportFailure("取得結果を保存できません。登録済みrepoは保持しています。")
                    })
                val completion = completeRepoImport(report, returnHome) { repo ->
                    val registration = catalog.get(repo)
                    if (registration == null) false else {
                        refreshFromUi(listOf(registration))
                        val result = catalog.get(repo)
                        result != null && result.checked > 0L && result.error.isEmpty()
                    }
                }
                catalog.convergeSources()
                if (!imports.edit().putString("summary", report.summary + "\n" + completion.refresh.summary).commit())
                    throw ImportFailure("更新確認結果を保存できません。登録済みrepoと確認結果は保持しています。")
                completion
            }
        }) { completion ->
            if (completion.returnHome) {
                settings = false; shelf = false; selected = null; releaseId = null; offset = 0
            }
            render()
        }
    }

    private fun refresh(rows: List<Registration>) {
        val coverage = AutoUpdates.reserveManualRefresh(this) ?: return
        manualWork("更新を確認中…", {
            refreshFromUi(rows)
            synchronized(updateCheckLock) { catalog.convergeSources() }
        }, coverage = coverage) {
            val active = selected?.let(catalog::get)
            if (active != null && rows.any { it.repo == active.repo } && active.error.isEmpty()) {
                historyRepo = null; browsedHistory = null; browsedInspected.clear()
                releaseId = null; releaseSourceKey = null
            }
            render()
        }
    }
    private fun checksumOption(source: String) {
        val required = service.integrity.required(source)
        button(if (required) "SHA256SUMS：必須" else "SHA256SUMS：添付時に照合") {
            val message = if (required)
                "旧方式のReleaseも扱う設定へ戻します。一覧を確認済みのReleaseは引き続き照合が必要です。"
            else "新しい自動配送を使う配布元に設定します。SHA256SUMSのない旧Releaseは保存したままインストールを保留します。"
            AlertDialog.Builder(this).setMessage(message).setNegativeButton("戻る", null)
                .setPositiveButton(if (required) "旧方式に対応" else "照合を必須にする") { _, _ ->
                    val coverage=AutoUpdates.manualOperation()
                    try {
                        service.integrity.setRequired(source, !required)
                        AutoUpdates.reconcileAsync(this)
                        renderPreservingScroll()
                    } catch (e: ImportFailure) { notice(e.message.orEmpty()) }
                    finally { coverage.finish() }
                }.show()
        }
    }

    private fun confirmManualUpdates(candidates: List<ManualUpdate>) {
        val state = networkState(this)
        val approved = candidates.associateBy { it.repo }
        val summary = manualDownloadSummary(candidates)
        val dialog = AlertDialog.Builder(this)
            .setTitle(manualDownloadTitle(candidates.size))
            .setMessage(if (state.wifiAllowed) summary else "$summary\n\n${state.description}")
            .setNegativeButton("戻る", null)
        if (state.connected) dialog.setPositiveButton(if (state.wifiAllowed) "ダウンロード" else "今回のみ許可") { _, _ ->
            if (!AutoUpdates.busy()) {
                AutoUpdates.manual(this, approved, override = !state.wifiAllowed) {
                    runOnUiThread { if (!isDestroyed) requestRedraw() }
                }
            }
        }
        dialog.show()
    }

    private fun confirmApkNetwork(question: String, proceed: (Boolean) -> Unit) {
        val state = networkState(this)
        when {
            state.wifiAllowed -> proceed(false)
            !state.connected -> notice(state.description)
            else -> AlertDialog.Builder(this).setMessage(state.description + question)
                .setNegativeButton("戻る", null)
                .setPositiveButton("今回のみ許可") { _, _ -> proceed(true) }
                .show()
        }
    }

    private fun installedAcceptance(r: Registration) {
        val local = Installation.installed(this, packageName) ?: return
        val section = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(section)
        val version = local.version.ifBlank { "（版名未確認）" }
        executor.execute {
            val result = runCatching { service.installedAppDateAcceptance(r, local) }
                .getOrDefault(InstalledAcceptance.Unconfirmed)
            runOnUiThread {
                if (isDestroyed || isFinishing || section.parent !== panel) return@runOnUiThread
                when (result) {
                    InstalledAcceptance.Current -> Unit
                    InstalledAcceptance.Unconfirmed -> section.noteText("導入版 $version に対応するReleaseを確認できません。")
                    is InstalledAcceptance.Saved -> section.addView(Button(this).apply {
                        isAllCaps = false
                        text = "導入版 $version の実機検収ポイント"
                        setOnClickListener {
                            val current = runCatching { service.savedNotesTarget(result.file) }.getOrNull()
                            if (current?.key == result.target.key) open(result.file)
                            else renderPreservingScroll()
                        }
                    })
                }
            }
        }
    }

    private fun apkAction(r: Registration, release: StoreRelease, asset: ReleaseApk,
        operation: String = "インストール", browsing: Boolean = false, onlyIfSaved: Boolean = false) {
        val state = TextView(this).apply { text = "保存状態を照合中…" }
        val action = Button(this).apply { isAllCaps = false; isEnabled = false; text = "APKを確認中…" }
        panel.addView(state)
        panel.addView(action)
        executor.execute {
            val saved = runCatching { service.saved(r, asset) }.getOrNull()
            runOnUiThread {
                if (isDestroyed || isFinishing || state.parent !== panel) return@runOnUiThread
                if (onlyIfSaved && saved == null) {
                    panel.removeView(state); panel.removeView(action); return@runOnUiThread
                }
                state.text = if (saved == null) "未取得・有効な保存APKなし"
                    else if (service.shelf.pending(saved)) "保存済み・インストール待ち" else "保存済み"
                action.text = operation
                action.isEnabled = true
                action.setOnClickListener {
                    fun prepare(override: Boolean) {
                        manualWork("APKを取得・照合・保存中…", {
                            var removed = 0
                            val file = service.save(r, release, asset, onCleanup = { removed = it }, progress = ::publishStage, browsing = browsing) {
                                requireApkNetwork(this, "取得", override)
                            }
                            file to removed
                        }) { (file, removed) ->
                            render()
                            if (removed > 0) android.widget.Toast.makeText(this, "古いAPKを${removed}件整理しました。",
                                android.widget.Toast.LENGTH_SHORT).show()
                            open(file, install = true)
                        }
                    }
                    if (saved != null) prepare(false)
                    else confirmApkNetwork("このAPKを今回だけ取得しますか？", ::prepare)
                }
            }
        }
    }

    private fun assets(r: Registration, h: StoreRelease) {
        page(h.tag)
        label(registrationName(r) + " · " + StoreTime.published(h.published))
        label("Release対象コミット " + h.commit.ifBlank { "未提供" })
        label("リリースノート", true)
        label(h.body.ifBlank { "リリースノートはありません。" })
        label("ABIの適合は未判定。分割APKの一括導入は対象外です。")
        itemsPage(h.assets) { a ->
            label(a.name, true)
            label("Asset ID ${a.id} · SHA-256 ${a.digest ?: "未提供"}")
            a.checksum?.let { checksum ->
                label("SHA256SUMS · Asset ID ${checksum.id} · ${checksum.size} bytes")
            }
            label("同一版はversionCodeの比較です。バイナリの一致はSHA-256で確認してください。")
            val meta = r.inspected[a.identity()] ?: browsedInspected[a.identity()]
            label(meta?.let { "${it.summary}\n${it.sdk.label}\n${it.sdk.detail}\n${Installation.status(this, it)}" } ?: "未解析 · packageName / versionCode 不明")
            if (meta == null) button("APK情報を確認") {
                confirmApkNetwork("このAPKを今回だけ解析しますか？") { override ->
                    work("APKを解析中…", {
                        service.inspect(r, a, progress = ::publishStage, browsing = true) {
                            requireApkNetwork(this, "APK解析", override)
                        }
                    }) { info ->
                        browsedInspected[a.identity()] = info
                        render()
                    }
                }
            }
            val installed = meta?.let { Installation.installed(this, it.pkg) }
            apkAction(r, h, a, operation = if (meta != null &&
                updateEligible(meta, installed, android.os.Build.VERSION.SDK_INT)) "アップデート" else "インストール",
                browsing = true)
        }
    }

    private fun open(file: File, install: Boolean = false) = startActivity(Intent(this, SavedActivity::class.java)
        .putExtra("saved", file.name).putExtra("install", install))
    private fun library() {
        page("保存したAPK")
        label("1 APKは約${decimalMb(MAX_INPUT)}まで。同じアプリの安全な旧通常版は上位版の保存後に整理します。ほかは自分で削除できます。")
        val files = service.shelf.entries()
        if (files.isEmpty()) label("保存したAPKはありません。")
        files.forEach { file ->
            label(service.shelf.describe(file))
            if (!file.isFile) return@forEach
            button("APK詳細・再インストール") { open(file) }
            button("この保存ファイルを削除") {
                AlertDialog.Builder(this).setMessage(service.shelf.describe(file)).setNegativeButton("戻る", null)
                    .setPositiveButton("APKを削除") { _, _ ->
                        manualWork("削除中…", { service.delete(file) })
                    }.show()
            }
        }
    }
    @Deprecated("Platform back API")
    override fun onBackPressed() {
        offset = 0
        when {
            busy -> { executor.shutdownNow(); finish() }
            settings -> { settings = false; render() }
            shelf -> { shelf = false; render() }
            releaseId != null -> { releaseId = null; releaseSourceKey = null; render() }
            selected != null -> {
                selected = null; historyRepo = null; browsedHistory = null; browsedInspected.clear(); render()
            }
            else -> super.onBackPressed()
        }
    }
}

internal fun releaseDisplayName(release: StoreRelease): String =
    release.name.trim().takeIf { it.isNotEmpty() }
        ?: release.assets.singleOrNull()?.name?.takeIf { it.isNotBlank() }
        ?: release.tag

