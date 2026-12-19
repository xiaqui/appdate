package jp.xiaqui.artifact

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.*
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.Future

internal class LatestSingleFlight<T> {
    private data class Outcome<T>(val value: T)
    private val waiting = mutableMapOf<String, MutableList<(T) -> Unit>>()
    private val results = LinkedHashMap<String, Outcome<T>>(16, 0.75f, true)

    fun request(key: String, executor: Executor, load: () -> T, deliver: (T) -> Unit) {
        var cached: Outcome<T>? = null
        var start = false
        synchronized(this) {
            cached = results[key]
            if (cached != null) Unit
            else {
                val callbacks = waiting[key]
                if (callbacks == null) {
                    waiting[key] = mutableListOf(deliver)
                    start = true
                } else callbacks += deliver
            }
        }
        cached?.let { deliver(it.value); return }
        if (!start) return
        executor.execute {
            val outcome = Outcome(load())
            val callbacks = synchronized(this) {
                results[key] = outcome
                while (results.size > 16) results.entries.iterator().run { next(); remove() }
                waiting.remove(key).orEmpty()
            }
            callbacks.forEach { it(outcome.value) }
        }
    }
}

internal class SavedInstallRequest(val target: String) {
    private var pending = true

    fun pendingTarget(): String? = target.takeIf { pending }

    fun consume(fileName: String): Boolean {
        val matches = pending && target == fileName
        pending = false
        return matches
    }

    companion object {
        fun fromSavedScreen(privateScreen: Boolean, target: String?, requested: Boolean): SavedInstallRequest? =
            target?.takeIf { privateScreen && requested && it.isNotBlank() && it == File(it).name }
                ?.let(::SavedInstallRequest)
    }
}

open class MainActivity : Activity() {
    private val worker = Executors.newCachedThreadPool()
    private lateinit var panel: LinearLayout
    private lateinit var session: File
    private var task: Future<*>? = null
    private var generation = 0
    private var source: Uri? = null
    private val auth by lazy { StoredAuth(this) }
    private val releases by lazy { GitHubReleases(auth, GitHubRateLimits.app) }
    private var diagnostic = ""
    private var saved: File? = null
    private var protectedApk: File? = null
    private var details = ""
    private var installAttempt: InstallAttempt? = null
    private var lastInstallRequest = INSTALL_REQUEST_BASE
    private var pendingInstallRequest = 0
    private var resumed = false
    private var confirmationShown = false
    private var launchDialog: AlertDialog? = null
    private var reading: android.os.CancellationSignal? = null
    private val manualOperations = ManualOperationSlot()
    private val shelf by lazy { SavedShelf(this) }
    private val integrity by lazy { ReleaseIntegrity(this) }
    private var notesFile: String? = null
    private var notesKey: String? = null
    private var notesValue: String? = null
    private var notesLoaded = false
    private data class Retained(val attempt: InstallAttempt?, val request: SavedInstallRequest?)
    private var savedInstall: SavedInstallRequest? = null
    private var stateSaved = false
    private val storeDir get() = shelf.dir

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val retained = lastNonConfigurationInstance as? Retained
        installAttempt = retained?.attempt
        lastInstallRequest = state?.getInt("lastInstallRequest", INSTALL_REQUEST_BASE) ?: INSTALL_REQUEST_BASE
        pendingInstallRequest = state?.getInt("pendingInstallRequest") ?: 0
        if (this is SavedActivity) {
            savedInstall = when {
                retained != null -> retained.request
                state != null -> SavedInstallRequest.fromSavedScreen(true, state.getString("savedInstallTarget"), true)
                else -> SavedInstallRequest.fromSavedScreen(true, intent.getStringExtra("saved"),
                    intent.getBooleanExtra("install", false))
            }
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val root = File(cacheDir, "imports")
        if (!started) {
            root.deleteRecursively()
            started = true
        }
        session = File(root, UUID.randomUUID().toString())
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val margin = (16 * resources.displayMetrics.density).toInt()
            setPadding(margin, margin, margin, margin)
        }
        setContentView(ScrollView(this).apply { addView(panel) })
        val previous = state?.getString("apk")?.let(::savedFile)
        if (previous != null) {
            diagnostic = state?.getString("diagnostic").orEmpty()
            showSaved(previous)
        } else if (state != null) {
            source = runCatching { (state.getParcelable<Uri>("source") ?: Incoming.uri(intent))?.also { rejectCredentialUrl(it.toString()) } }.getOrNull()
            diagnostic = state?.getString("diagnostic").orEmpty()
            home("読み込みを再開できます。")
        } else if (this is SavedActivity) {
            val file = intent.getStringExtra("saved")?.let { this@MainActivity.savedFile(it) }
            if (file == null) home("保存済みAPKがありません。") else showSaved(file)
        } else receive(intent)
    }

    private fun savedFile(name: String): File? = File(storeDir, name).takeIf {
        name.isNotBlank() && name == File(name).name && it.isFile && it.canonicalFile.parentFile == storeDir.canonicalFile
    }

    private fun receive(incoming: Intent) {
        source = try { Incoming.uri(incoming) } catch (_: RuntimeException) { null }
        diagnostic = Incoming.diagnostics(incoming, source)
        if (source != null) load() else home(if (incoming.action == Intent.ACTION_MAIN) "" else "受信内容からファイルまたはURLを取得できませんでした。")
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putInt("lastInstallRequest", lastInstallRequest)
        state.putInt("pendingInstallRequest", pendingInstallRequest)
        stateSaved = true
        state.putString("savedInstallTarget", savedInstall?.pendingTarget())
        state.putString("apk", saved?.name)
        state.putString("diagnostic", diagnostic)
        state.putParcelable("source", source?.takeIf { it.scheme == "content" })
    }

    override fun onRetainNonConfigurationInstance(): Any = Retained(installAttempt, savedInstall)

    private fun page(title: String, titleEnabled: Boolean = true) {
        confirmationShown = false
        panel.removeAllViews()
        installAppTitle(titleEnabled, ::returnToCatalog)
        panel.addView(TextView(this).apply { text = title; textSize = 22f })
    }

    private fun returnToCatalog() {
        startActivity(Intent(this, StoreActivity::class.java)
            .putExtra("top", true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun text(value: String) {
        if (value.isNotEmpty()) panel.addView(TextView(this).apply { text = value; setTextIsSelectable(true) })
    }

    private fun button(label: String, action: () -> Unit) {
        panel.addView(Button(this).apply { text = label; setOnClickListener { action() } })
    }

    private fun home(message: String = "") {
        savedInstall = null
        clearInstallAttempt()
        saved = null
        page("ファイルを開く")
        text(message)
        if (source != null) button("再試行") { load() }
        button("認証設定") { startActivity(Intent(this, StoreActivity::class.java).putExtra("settings", true)) }
        button("ZIP / APK を開く") {
            launch(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK)
        }
        button("保存したAPK") { startActivity(Intent(this, StoreActivity::class.java).putExtra("shelf", true)) }
        text(diagnostic)
    }

    private fun cancel() {
        generation++
        task?.cancel(true)
        manualOperations.cancelPending()
        val old = session
        val signal = reading
        worker.execute { old.deleteRecursively(); signal?.cancel() }
        session = File(old.parentFile, UUID.randomUUID().toString())
        home("処理を取り消しました。")
    }

    private fun <T> work(title: String, operation: () -> T, discarded: (T) -> Unit = {}, done: (T) -> Unit) {
        val current = ++generation
        val directory = session
        page(title, titleEnabled = false)
        button("キャンセル") { cancel() }
        task = worker.submit {
            try {
                val result = operation()
                runOnUiThread {
                    if (generation == current && !isDestroyed && !isFinishing) done(result)
                    else discarded(result)
                }
            } catch (e: Exception) {
                directory.deleteRecursively()
                val reason = when (e) {
                    is ImportFailure -> e.message.orEmpty()
                    is java.util.zip.ZipException -> "ZIP / APKが破損しているか、形式が異なります。"
                    is SecurityException -> "ファイルの読み取り許可がありません。ファイルを選び直してください。"
                    else -> "読み込みに失敗しました。通信、空き容量、ファイル形式を確認してください。"
                }
                runOnUiThread { if (generation == current && !isDestroyed && !isFinishing) home(reason) }
            }
        }
    }

    private fun <T> manualWork(title: String, operation: () -> T, done: (T) -> Unit) {
        val coverage=AutoUpdates.manualOperation()
        val manual=manualOperations.accept(coverage::finish)
        try {
            work(title, {
                if (!manualOperations.start(manual)) throw InterruptedException()
                try {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    operation()
                } finally { manualOperations.finish(manual) }
            }, done = done)
        } catch (failure: RuntimeException) {
            manualOperations.finish(manual)
            throw failure
        }
    }

    private fun load() {
        val uri = source ?: return
        saved = null
        val link = try { ReleaseLink.parse(uri.toString()) } catch (e: ImportFailure) {
            source = null
            home(e.message.orEmpty())
            return
        }
        if (link != null) {
            openRelease(link)
            return
        }
        val directory = session
        val staged = File(directory, "input.apk")
        val signal = android.os.CancellationSignal()
        reading = signal
        work("読み込み中…", {
            directory.deleteRecursively()
            if (!directory.mkdirs()) throw ImportFailure("一時領域を作成できません。")
            SourceReader(contentResolver, DirectHttps(integrity::checkUnboundUrl)).read(uri, staged, signal)
            val index = Archive(staged).inspect()
            if (index.standalone && index.choices.isNotEmpty() &&
                packageManager.getPackageArchiveInfo(staged.path, 0) == null) index.copy(standalone = false)
            else index
        }) { index ->
            when {
                index.standalone -> persist(null)
                index.choices.size == 1 -> persist(index.choices.single())
                else -> {
                    page("保存するAPKを選択")
                    index.choices.forEach { entry -> button(entry) { persist(entry) } }
                    button("キャンセル") { cancel() }
                    text(diagnostic)
                }
            }
        }
    }

    private fun openRelease(link: ReleaseLink) {
        if (!link.list) { selectAsset(link, null); return }
        work("Release一覧を取得中…", { releases.releases(link) }) { items ->
            page(link.repository)
            if (items.isEmpty()) text("公開済みReleaseがありません。")
            items.forEach { item -> button(item.tag) {
                val tagged = link.copy(tag = item.tag)
                val assets = item.embeddedAssets
                if (assets == null) selectAsset(tagged, item.id) else showAssets(tagged, assets)
            } }
            button("戻る") { home() }
        }
    }

    private fun selectAsset(link: ReleaseLink, releaseId: Long?) {
        work("APK Assetを取得中…", { releases.assets(link, releaseId) }) { showAssets(link, it) }
    }

    private fun showAssets(link: ReleaseLink, assets: List<ReleaseApk>) {
        when (assets.size) {
            0 -> home("指定したReleaseに対象のAPK Assetがありません。")
            1 -> downloadRelease(link, assets.single())
            else -> {
                page("保存するRelease APK")
                assets.forEach { apk -> button(apk.name) { downloadRelease(link, apk) } }
                button("戻る") { home() }
            }
        }
    }

    private fun downloadRelease(link: ReleaseLink, apk: ReleaseApk) {
        val network = networkState(this)
        when {
            !network.connected -> android.app.AlertDialog.Builder(this).setMessage(network.description).setPositiveButton("閉じる", null).show()
            network.wifiAllowed -> downloadRelease(link, apk, false)
            else -> android.app.AlertDialog.Builder(this).setMessage(network.description + "このAPKを今回だけ取得しますか？")
                .setNegativeButton("戻る", null)
                .setPositiveButton("今回のみ許可") { _, _ -> downloadRelease(link, apk, true) }.show()
        }
    }

    private fun downloadRelease(link: ReleaseLink, apk: ReleaseApk, override: Boolean) {
        val directory = session
        manualWork("APKをダウンロード中…", {
            directory.deleteRecursively()
            if (!directory.mkdirs()) throw ImportFailure("一時領域を作成できません。")
            val staged = File(directory, "release.apk")
            val origin = integrity.github(link.repository)
            integrity.observe(origin, listOf(StoreRelease(apk.releaseId, link.tag.orEmpty(), "", false, listOf(apk))))
            fun allowed() = requireApkNetwork(this, "取得", override)
            releases.download(link, apk, staged, ::allowed)
            val binding = integrity.verify(origin, apk, staged) { releases.checksum(link, it, apk.checksumDownloadUrl, apk.checksumDownloadDigest, ::allowed) }
            checkReleaseApk(staged)
            saveApk(staged, apk.name, directory, link, apk, listOf(binding))
        }) { (file, metadata) -> confirm(file, metadata) }
    }

    private fun saveApk(candidate: File, name: String, directory: File, link: ReleaseLink? = null,
        asset: ReleaseApk? = null, bindings: List<ReleaseBinding> = emptyList()): Pair<File, String> {
        val metadata = Installation.inspect(this, candidate)
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val origin = if (link != null) "GitHub Release" else if (source?.scheme == "content") "端末ファイル" else "共有URL"
        var removed = 0
        val info = Installation.describe(this, candidate)
        if (bindings.isNotEmpty() && info.signer.isNotBlank()) integrity.remember(bindings)
        val dest = shelf.save(candidate, name, info, origin,
            link?.repository, link?.tag, asset, bindings = bindings, onCleanup = { removed = it })
        directory.deleteRecursively()
        return dest to if (removed == 0) metadata else "$metadata\n古いAPKを${removed}件整理しました。"
    }

    private fun persist(entry: String?) {
        val directory = session
        val staged = File(directory, "input.apk")
        manualWork("APKを確認中…", {
            val candidate = if (entry == null) staged else File(directory, "selected.apk").also {
                Archive(staged).extract(entry, it)
                if (!Archive(it).inspect().standalone) throw ImportFailure("選択したファイルはAPKではありません。")
            }
            saveApk(candidate, entry ?: "artifact.apk", directory)
        }) { (file, metadata) -> confirm(file, metadata) }
    }

    override fun onStart() {
        super.onStart()
        firstScreen.started()?.let { AutoUpdates.foreground(this, it) }
    }
    override fun onStop() {
        firstScreen.stopped(isChangingConfigurations)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        stateSaved = false
        resumed = true
        installAttempt?.onSuccess = ::offerInstalledApp
        installAttempt?.updateForeground(hasWindowFocus())
        AutoUpdates.reconcileAsync(this)
        offerInstalledApp()
        startRequestedInstall()
    }

    override fun onPause() {
        resumed = false
        installAttempt?.updateForeground(false)
        installAttempt?.onSuccess = null
        launchDialog?.dismiss()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        installAttempt?.updateForeground(resumed && hasFocus)
        if (hasFocus) offerInstalledApp()
    }

    private fun protectSaved(file: File) {
        if (protectedApk == file) return
        protectedApk?.let(shelf::release)
        shelf.protect(file)
        protectedApk = file
    }

    private fun showSaved(file: File) {
        saved = file
        protectSaved(file)
        work("APKを確認中…", { Installation.inspect(this, file) }) { confirm(file, it) }
    }

    private fun confirm(file: File, metadata: String, message: String = "") {
        protectSaved(file)
        saved = file
        details = metadata
        page("保存済みAPKの確認")
        confirmationShown = true
        text(metadata)
        text(file.name)
        text(message)
        releaseNotes(file)
        button("標準インストーラで開く") { startInstaller(file, metadata) }
        button("他のファイルを開く") { source = null; home() }
        text(diagnostic)
        offerInstalledApp()
        startRequestedInstall()
    }

    private fun startRequestedInstall() {
        if (!resumed || stateSaved || !confirmationShown || isFinishing) return
        val file = saved ?: return
        val request = savedInstall ?: return
        if (request.pendingTarget() == file.name) startInstaller(file, details, request)
        else savedInstall = null
    }

    private fun handOffInstall(request: SavedInstallRequest?, file: File): Boolean {
        if (request == null) return true
        if (!resumed || stateSaved || savedInstall !== request || !request.consume(file.name)) return false
        savedInstall = null
        return true
    }

    private fun startInstaller(file: File, metadata: String, request: SavedInstallRequest? = null) {
        if (request == null) savedInstall = null
        clearInstallAttempt()
        val settings = Installation.permissionSettings(this)
        when {
            android.os.Build.VERSION.SDK_INT == 23 -> {
                fun abandon(staged: StagedInstall) {
                    runCatching { packageManager.packageInstaller.abandonSession(staged.id) }
                }
                work("標準インストーラに転送中…", { stageInstall(this, file) }, discarded = ::abandon) { staged ->
                    if (handOffInstall(request, file)) {
                        val attempt = InstallAttempt(file.name)
                        installAttempt = attempt
                        if (resumed) attempt.onSuccess = ::offerInstalledApp
                        SessionResult.attempts[attempt.callbackAction] = attempt
                        try { commitMarshmallowInstall(this, staged, attempt) }
                        catch (_: Exception) {
                            clearInstallAttempt()
                            home("標準インストーラに転送できませんでした。")
                            return@work
                        }
                    } else abandon(staged)
                    confirm(file, metadata)
                }
            }
            settings != null -> work("保存したAPKを再照合中…", {
                shelf.forInstall(file) { settings }
            }) {
                if (handOffInstall(request, file)) launch(it, SETTINGS) else confirm(file, metadata)
            }
            else -> work("保存したAPKを再照合中…", {
                shelf.forInstall(file) { target -> Installation.installer(this, file) to target }
            }) { (installer, target) ->
                if (handOffInstall(request, file)) {
                    val requestCode = ++lastInstallRequest
                    pendingInstallRequest = requestCode
                    installAttempt = InstallAttempt(file.name, requestCode, target)
                    if (!launch(installer, requestCode)) clearInstallAttempt()
                } else confirm(file, metadata)
            }
        }
    }

    private fun releaseNotes(file: File) {
        val reference = shelf.releaseReference(file)
        val key = reference?.fingerprint
        if (notesFile != file.name || notesKey != key) {
            notesFile = file.name; notesKey = key; notesValue = null; notesLoaded = false
        }
        val heading = TextView(this).apply { text = "リリースノート"; textSize = 18f }
        val body = TextView(this).apply {
            text = if (notesLoaded) notesValue ?: "リリースノートはありません。" else "取得中…"
            setTextIsSelectable(true)
        }
        panel.addView(heading); panel.addView(body)
        if (reference == null) {
            notesLoaded = true
            body.text = "リリースノートはありません。"
            return
        }
        if (notesLoaded) return
        releaseNotesRequests.request(reference.fingerprint, worker,
            { runCatching { StoreService(this, Catalog(this)).savedReleaseNotes(file) }.getOrNull() }) { value ->
            runOnUiThread {
                if (!isDestroyed && notesFile == file.name && notesKey == reference.fingerprint) {
                    notesValue = value; notesLoaded = true
                    if (body.parent === panel) body.text = value ?: "リリースノートはありません。"
                }
            }
        }
    }

    private fun clearInstallAttempt() {
        installAttempt?.let {
            it.onSuccess = null
            SessionResult.attempts.remove(it.callbackAction)
        }
        installAttempt = null
        pendingInstallRequest = 0
    }

    private fun offerInstalledApp() {
        if (!resumed || !hasWindowFocus() || isFinishing || !confirmationShown) return
        val attempt = installAttempt ?: return
        if (saved?.name != attempt.fileName) return
        val target = attempt.takeLaunchTarget(foreground = true) ?: return
        clearInstallAttempt()
        if (runCatching { target.launchIntent(this) }.getOrNull() == null) {
            Toast.makeText(this, installStatus(android.content.pm.PackageInstaller.STATUS_SUCCESS), Toast.LENGTH_LONG).show()
            return
        }
        val version = target.version.ifBlank { target.code.toString() }
        val label = target.label.ifBlank { target.pkg }
        launchDialog = AlertDialog.Builder(this)
            .setTitle("インストール完了")
            .setMessage("$label $version\nアプリを起動しますか？")
            .setNegativeButton("閉じる", null)
            .setPositiveButton("起動する") { _, _ ->
                if (resumed && !isFinishing) {
                    try {
                        val next = target.launchIntent(this)
                        if (next == null) showAppLaunchFailure() else startActivity(next)
                    } catch (_: RuntimeException) {
                        showAppLaunchFailure()
                    }
                }
            }
            .show()
            .also { it.setOnDismissListener { launchDialog = null } }
    }

    private fun showAppLaunchFailure() {
        Toast.makeText(this, "アプリを起動できません。導入状態を確認してください。", Toast.LENGTH_LONG).show()
    }

    private fun launch(intent: Intent, code: Int): Boolean {
        try {
            startActivityForResult(intent, code)
            return true
        } catch (_: RuntimeException) {
            val message = "対応するシステム画面を開けません。端末の設定を確認してください。"
            saved?.let { confirm(it, details, message) } ?: home(message)
            return false
        }
    }

    @Deprecated("Platform activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK && resultCode == RESULT_OK && data?.data != null)
            receive(Intent(Intent.ACTION_VIEW).setDataAndType(data.data, data.type))
        else if (requestCode == SETTINGS) {
            saved?.let {
                Toast.makeText(this, "提供元の許可設定から戻りました。", Toast.LENGTH_LONG).show()
                confirm(it, details, "保存済みAPKは再度開けます。")
            }
        } else if (pendingInstallRequest != 0 && requestCode == pendingInstallRequest) {
            pendingInstallRequest = 0
            val result = InstallerResult(resultCode, data)
            val attempt = installAttempt
            val success = attempt?.activityResult(requestCode, result.succeeded, result.packageName) == true
            if (!success) {
                clearInstallAttempt()
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
            }
            saved?.let { confirm(it, details, "保存済みAPKは再度開けます。") }
        }
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) clearInstallAttempt()
        protectedApk?.let(shelf::release); protectedApk=null
        generation++
        task?.cancel(true)
        manualOperations.cancelPending()
        val old = session
        val signal = reading
        worker.execute { old.deleteRecursively(); signal?.cancel() }
        session = File(old.parentFile, UUID.randomUUID().toString())
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private var started = false
        private val releaseNotesRequests = LatestSingleFlight<String?>()
        private const val PICK = 1
        private const val SETTINGS = 2
        private const val INSTALL_REQUEST_BASE = 100
    }
}

class SavedActivity : MainActivity()
