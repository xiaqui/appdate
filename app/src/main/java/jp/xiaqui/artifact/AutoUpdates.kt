package jp.xiaqui.artifact

import android.app.*
import android.app.job.*
import android.content.*
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PersistableBundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean

private const val LAST_CHECK_FINISHED="last-actual-check-finished-v1"
private const val INITIAL_ANCHOR="periodic-initial-anchor-v1"
private const val RUNNING_CHECK_PROCESS="actual-check-running-process-v1"
private const val PERIODIC_RETRY_AFTER="periodic-retry-after-v1"
private const val JOB_GENERATION="job-generation-v1"
private const val JOB_GENERATION_EXTRA="job-generation"

internal class AutoSettings(context: Context) {
    val prefs=context.getSharedPreferences("automatic-updates-v1",Context.MODE_PRIVATE)
    init {
        if (!prefs.getBoolean("independent-switches-v2", false)) {
            val migrated = migrateAutoPreferences(
                prefs.getBoolean("paused", false),
                prefs.getBoolean("download", true)
            )
            prefs.edit()
                .putBoolean("startup", migrated.startup)
                .putBoolean("periodic", migrated.periodic)
                .putBoolean("download-v2", migrated.download)
                .putBoolean("wifiOnly", true)
                .putBoolean("independent-switches-v2", true)
                .commit()
        }
        recoveredCheckFinish(prefs.getString(RUNNING_CHECK_PROCESS,null),batchProcessId,
            System.currentTimeMillis())?.let { recovered ->
            // This is a scheduling baseline only. BatchResults separately keeps the run interrupted.
            prefs.edit().putLong(LAST_CHECK_FINISHED,recovered)
                .putLong(INITIAL_ANCHOR,recovered).remove(RUNNING_CHECK_PROCESS)
                .remove(PERIODIC_RETRY_AFTER).commit()
        }
    }
    var startupEnabled: Boolean
        get()=prefs.getBoolean("startup",true)
        set(value) { prefs.edit().putBoolean("startup",value).commit() }
    var periodicEnabled: Boolean
        get()=prefs.getBoolean("periodic",false)
        set(value) {
            val edit=prefs.edit().putBoolean("periodic",value)
            if (!value) edit.remove(INITIAL_ANCHOR).remove(PERIODIC_RETRY_AFTER)
            edit.commit()
        }
    var downloadEnabled: Boolean
        get()=prefs.getBoolean("download-v2",true)
        set(value) { prefs.edit().putBoolean("download-v2",value).commit() }
    var vpnWifiAllowed: Boolean
        get() = prefs.getBoolean("vpn-wifi-allowed", false)
        set(value) { prefs.edit().putBoolean("vpn-wifi-allowed", value).commit() }
    fun state(): String {
        val summary=prefs.getString("summary","自動確認は未実行").orEmpty()
        val status=if (AutoUpdates.busy()) "確認中・キャッシュを表示" else "最終処理"
        return "$status · $summary\n最終確認 ${StoreTime.local(prefs.getLong("attempt",0))} / 最終成功 ${StoreTime.local(prefs.getLong("success",0))}"
    }
    fun manualSummary(): String = prefs.getString("manual-summary", "").orEmpty().let { summary ->
        if (!AutoUpdates.busy() && summary.startsWith("一括ダウンロード：取得中"))
            summary.replaceFirst("取得中", "中断・再試行可能") else summary
    }
}

internal data class AutoPreferences(val startup: Boolean, val periodic: Boolean, val download: Boolean)
internal fun migrateAutoPreferences(paused: Boolean, download: Boolean) =
    if (paused) AutoPreferences(false, false, false) else AutoPreferences(true, false, download)

internal enum class AutoTrigger { STARTUP, RETURN, PERIODIC, MANUAL }
internal fun automaticWorkAllowed(registration: Registration) = !registration.paused

internal data class ManualUpdate(val repo: String, val asset: ReleaseApk, val tag: String,
    val candidate: ApkInfo, val installed: ApkInfo) {
    fun matches(approved: ManualUpdate?) = approved != null && copy(asset = asset.copy(
        downloadUrl = approved.asset.downloadUrl,
        checksumDownloadUrl = approved.asset.checksumDownloadUrl,
        needsReleaseCheck = approved.asset.needsReleaseCheck
    )) == approved
}

internal fun manualUpdate(r: Registration, api: Int, installed: (String) -> ApkInfo?): ManualUpdate? {
    if (r.paused || r.fetched == 0L || r.error.isNotEmpty() ||
        r.sources.isNotEmpty() && !r.sourceSelectionCurrent) return null
    val release = r.visible.firstOrNull() ?: return null
    val asset = release.assets.singleOrNull() ?: return null
    if (asset.size !in 1..MAX_INPUT) return null
    val candidate = r.inspected[asset.identity()] ?: return null
    val local = runCatching { installed(candidate.pkg) }.getOrNull() ?: return null
    if (!updateEligible(candidate, local, api)) return null
    return ManualUpdate(r.repo, asset, release.tag, candidate, local)
}

internal fun approvedManualCandidates(rows: List<ManualUpdate>, approved: Map<String,ManualUpdate>) =
    rows.filter { it.matches(approved[it.repo]) }

internal fun unchangedRegistration(initial: Registration, current: Registration?) =
    current != null && (current.refreshBaseRevision ?: current.revision) ==
        (initial.refreshBaseRevision ?: initial.revision)

internal data class NetworkState(val connected: Boolean, val wifi: Boolean, val uncertain: Boolean = false,
    val vpnWifiException: Boolean = false) {
    val wifiAllowed: Boolean get() = wifi || vpnWifiException
    val description: String get() = when {
        !connected -> "利用できる通信経路がありません。"
        uncertain -> "既定の通信経路がWi-Fiか確認できません。"
        else -> "既定の通信経路はWi-Fi以外です。"
    }
}

internal fun classifyNetwork(active: Boolean, internet: Boolean?, wifi: Boolean, nonWifi: Boolean, vpn: Boolean,
    allowVpnWifi: Boolean = false, connectedWifi: () -> Boolean = { false }) =
    when {
        !active || internet == false -> NetworkState(false, false)
        internet == null || wifi && nonWifi -> NetworkState(true, false, true)
        vpn && !wifi && !nonWifi -> NetworkState(true, false, uncertain = true,
            vpnWifiException = allowVpnWifi && connectedWifi())
        else -> NetworkState(true, wifi)
    }

private fun sampledNetwork(manager: ConnectivityManager): Pair<Network?, NetworkCapabilities?> {
    val first = manager.activeNetwork
    val capabilities = first?.let(manager::getNetworkCapabilities)
    val current = manager.activeNetwork
    return if (first == current) current to capabilities else current to null
}

private fun NetworkCapabilities.hasNonWifiTransport(includeThread: Boolean = false) =
    listOf(NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_ETHERNET,
        NetworkCapabilities.TRANSPORT_BLUETOOTH, NetworkCapabilities.TRANSPORT_WIFI_AWARE,
        NetworkCapabilities.TRANSPORT_LOWPAN, NetworkCapabilities.TRANSPORT_USB,
        NetworkCapabilities.TRANSPORT_SATELLITE).any(::hasTransport) ||
        (includeThread && hasTransport(NetworkCapabilities.TRANSPORT_THREAD))

@Suppress("DEPRECATION") // Android 6 supports checking the connection of a specific Network.
private fun hasConnectedWifi(manager: ConnectivityManager, active: Network): Boolean =
    manager.allNetworks.any { network ->
        val caps = if (network != active) manager.getNetworkCapabilities(network) else null
        caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && !caps.hasNonWifiTransport(includeThread = true) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            manager.getNetworkInfo(network)?.isConnected == true
    }

private fun networkState(context: Context, manager: ConnectivityManager, active: Network?, caps: NetworkCapabilities?): NetworkState {
    val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    val allowVpnWifi = vpn && AutoSettings(context).vpnWifiAllowed
    return classifyNetwork(
        active != null, caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
        caps?.hasNonWifiTransport(includeThread = allowVpnWifi) == true,
        vpn, allowVpnWifi
    ) {
        try {
            active != null && hasConnectedWifi(manager, active) && active == manager.activeNetwork &&
                caps == manager.getNetworkCapabilities(active)
        } catch (_: SecurityException) {
            false
        }
    }
}

internal fun networkState(context: Context): NetworkState {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val (active, caps) = sampledNetwork(manager)
    return networkState(context, manager, active, caps)
}

internal fun requireApkNetwork(context: Context, operation: String, override: Boolean = false) {
    if (Thread.currentThread().isInterrupted) throw InterruptedException()
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val (active, caps) = sampledNetwork(manager)
    val state = networkState(context, manager, active, caps)
    if (downloadAllowed(state, wifiOnly = true, override = override)) return

    val details = networkDiagnostic(manager, active, caps)
    throw UpdateDeferred("${state.description}${operation}を保留しました（$details）。")
}

// The active capabilities come from the gate, not a second network sample.
private fun networkDiagnostic(manager: ConnectivityManager, active: Network?, caps: NetworkCapabilities?): String {
    val transports = when {
        active == null -> "none"
        caps == null -> "capabilities-unavailable"
        else -> listOf(
            NetworkCapabilities.TRANSPORT_WIFI to "wifi",
            NetworkCapabilities.TRANSPORT_CELLULAR to "cell",
            NetworkCapabilities.TRANSPORT_VPN to "vpn",
            NetworkCapabilities.TRANSPORT_ETHERNET to "ethernet"
        ).filter { caps.hasTransport(it.first) }.joinToString("+") { it.second }.ifEmpty { "other" }
    }
    val otherWifi = try {
        manager.allNetworks.any { network ->
            network != active && manager.getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.toString()
    } catch (_: SecurityException) {
        "unavailable"
    }
    val internet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: "unknown"
    val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    return "active=$transports, internet=$internet, validated=${validated ?: "unknown"}, otherWifi=$otherWifi"
}

internal fun downloadAllowed(network: NetworkState, wifiOnly: Boolean, override: Boolean) = network.connected && (!wifiOnly || network.wifiAllowed || override)

internal fun acceptManualRefresh(accepted: AtomicBoolean): Boolean =
    accepted.compareAndSet(false, true)

internal fun manualRefreshBusy(accepted: AtomicBoolean, running: AtomicBoolean): Boolean =
    accepted.get() || running.get()

internal object AutoUpdates {
    private const val JOB=42042
    private const val CHECK_INTERVAL=60L*60L*1000L
    private const val BUSY_RETRY=15L*60L*1000L
    private const val CHANNEL="prepared-updates"
    private const val NOTICE=42043
    val running=AtomicBoolean(false)
    private val manualRefreshAccepted=AtomicBoolean(false)
    private val periodicJobs=PeriodicJobOwnership()
    private val checkedFiles=java.util.concurrent.ConcurrentHashMap<String,Pair<java.io.File,String>>()
    private fun key(repo: String, a: ReleaseApk) = "$repo:${a.identity()}:${a.releaseId}:${a.checksum}"
    private fun stamp(file: java.io.File) = "${file.name}:${file.length()}:${file.lastModified()}"
    private val executor=Executors.newSingleThreadExecutor()
    fun busy(): Boolean = manualRefreshBusy(manualRefreshAccepted,running)
    fun manualRefreshPending(): Boolean = manualRefreshAccepted.get()

    private fun plan(settings: AutoSettings, now: Long): PeriodicPlan {
        val prefs=settings.prefs
        var anchor=prefs.getLong(INITIAL_ANCHOR,0L)
        val last=prefs.getLong(LAST_CHECK_FINISHED,0L)
        if (last <= 0L && anchor <= 0L) {
            anchor=now
            prefs.edit().putLong(INITIAL_ANCHOR,anchor).commit()
        }
        val result=periodicPlan(now,last,anchor,CHECK_INTERVAL)
        if ((result.base != last && last > now) ||
            (result.base != anchor && last <= 0L && anchor > now)) {
            if (last > 0L) prefs.edit().putLong(LAST_CHECK_FINISHED,result.base).commit()
            else prefs.edit().putLong(INITIAL_ANCHOR,result.base).commit()
        }
        return result
    }

    private fun nextJobGeneration(settings: AutoSettings, now: Long = System.currentTimeMillis()): Long {
        val previous=settings.prefs.getLong(JOB_GENERATION,0L)
        val generation=maxOf(now,previous+1L)
        settings.prefs.edit().putLong(JOB_GENERATION,generation).commit()
        return generation
    }

    @Synchronized fun schedule(context: Context) {
        val app=context.applicationContext
        val manager=app.getSystemService(JobScheduler::class.java)
        val settings=AutoSettings(app)
        if(!settings.periodicEnabled) { manager.cancel(JOB); return }
        if (periodicJobs.active()) return
        val now=System.currentTimeMillis()
        val rawRetry=settings.prefs.getLong(PERIODIC_RETRY_AFTER,0L)
        val retry=periodicRetryPlan(now,rawRetry,BUSY_RETRY)
        if (retry.after > 0L && retry.after != rawRetry)
            settings.prefs.edit().putLong(PERIODIC_RETRY_AFTER,retry.after).commit()
        val delay=maxOf(plan(settings,now).delay,retry.delay)
        val extras=PersistableBundle().apply { putLong(JOB_GENERATION_EXTRA,nextJobGeneration(settings,now)) }
        manager.schedule(JobInfo.Builder(JOB,ComponentName(context,UpdateJobService::class.java))
            .setExtras(extras)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(delay).setPersisted(true)
            .setBackoffCriteria(30*60*1000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build())
    }

    private fun recordCheckFinished(context: Context) {
        val settings=AutoSettings(context)
        val now=System.currentTimeMillis()
        settings.prefs.edit().putLong(LAST_CHECK_FINISHED,now)
            .putLong(INITIAL_ANCHOR,now).remove(RUNNING_CHECK_PROCESS)
            .remove(PERIODIC_RETRY_AFTER).commit()
        // The active Job reschedules only after jobFinished; replacing its own ID here can stop it.
        if (!periodicJobs.active()) schedule(context)
    }

    private fun periodicDue(context: Context): Boolean {
        val settings=AutoSettings(context)
        val now=System.currentTimeMillis()
        return settings.periodicEnabled &&
            settings.prefs.getLong(PERIODIC_RETRY_AFTER,0L) <= now && plan(settings,now).due
    }

    private fun deferBusyPeriodic(context: Context) {
        AutoSettings(context).prefs.edit()
            .putLong(PERIODIC_RETRY_AFTER,System.currentTimeMillis()+BUSY_RETRY).commit()
    }

    private fun returnDue(settings: AutoSettings): Boolean {
        val last = settings.prefs.getLong(LAST_CHECK_FINISHED, 0L)
        val now = System.currentTimeMillis()
        if (last > now) plan(settings, now)
        return returnCheckDue(now, last)
    }

    fun foreground(context: Context, trigger: AutoTrigger) {
        val app = context.applicationContext
        if (trigger == AutoTrigger.STARTUP) schedule(app)
        val settings = AutoSettings(app)
        if (!settings.startupEnabled) return
        if (trigger == AutoTrigger.RETURN) {
            if (busy()) return
            val now = System.currentTimeMillis()
            val last = settings.prefs.getLong(LAST_CHECK_FINISHED, 0L)
            if (last > now) {
                executor.submit {
                    synchronized(updateCheckLock) {
                        if (settings.startupEnabled) returnDue(settings)
                    }
                }
            }
            if (!returnCheckDue(now, last)) return
        }
        executor.submit { runAutomatic(app, trigger) }
    }
    fun reconcileAsync(context: Context) { val app=context.applicationContext; executor.submit { runCatching { reconcile(app) } } }
    fun submitReconcile(context: Context, done: () -> Unit): Future<*> =
        executor.submit { try { reconcile(context.applicationContext) } finally { done() } }
    @Synchronized fun scheduleReconcile(context: Context) {
        val extras=PersistableBundle().apply {
            putLong(JOB_GENERATION_EXTRA,nextJobGeneration(AutoSettings(context)))
        }
        context.getSystemService(JobScheduler::class.java).schedule(
            JobInfo.Builder(42044,ComponentName(context,UpdateJobService::class.java))
                .setExtras(extras).setOverrideDeadline(0).build())
    }
    fun beginPeriodicJob() = periodicJobs.acquire()
    fun submit(context: Context, finished: () -> Unit): Future<*> {
        val app=context.applicationContext
        return executor.submit {
            try {
                if (periodicDue(app)) runAutomatic(app,AutoTrigger.PERIODIC)
            } finally {
                finished()
            }
        }
    }
    fun periodicJobFinished(context: Context, token: Long) {
        if (periodicJobs.release(token)) schedule(context.applicationContext)
    }
    fun manualCandidates(context: Context): List<ManualUpdate> =
        StoreService(context, Catalog(context)).manualCandidates()

    internal data class CheckResult(val registration: Registration?, val outcome: String,
        val failed: Boolean = false, val held: Boolean = false)

    internal fun checkAndSave(context: Context, service: StoreService, initial: Registration,
        progress: (String) -> Unit = {}, network: (() -> NetworkState)? = null,
        allowAutomaticActions: Boolean = true,
        checkActive: () -> Unit): CheckResult {
        val settings = AutoSettings(context)
        val autoSave = settings.downloadEnabled && allowAutomaticActions
        val activeCheck = {
            checkActive()
            if (allowAutomaticActions) {
                val current = service.catalog.get(initial.repo)
                if (current == null || current.paused || !unchangedRegistration(initial, current))
                    throw UpdateDeferred("登録変更または更新一時停止を反映しました。")
            }
        }
        val allowAutoSave = {
            activeCheck()
            if (!settings.downloadEnabled) throw UpdateDeferred("自動取得を停止しました。")
        }
        val result = StoreService.CheckedDownload().use { checked ->
            service.refreshOnNetwork(initial, checked = checked.takeIf { autoSave }, progress = progress,
                network = network ?: { networkState(context) },
                checkActive = if (autoSave) allowAutoSave else activeCheck)
            val current = service.catalog.get(initial.repo)
            if (current == null || !unchangedRegistration(initial, current))
                return@use CheckResult(null, "登録が確認中に変更されました。", failed = true)
            if (current.error.isNotEmpty()) return@use CheckResult(current, current.error, failed = true)
            if (!autoSave || !settings.downloadEnabled)
                return@use CheckResult(current, "メタデータ確認済み")
            try {
                val outcome = service.prepareUpdate(current, checked) {
                    allowAutoSave()
                    if (network == null) requireApkNetwork(context, "取得")
                    else if (!downloadAllowed(network(), wifiOnly = true, override = false))
                        throw UpdateDeferred("Wi-Fi接続時のみ自動取得します。")
                }
                val final = service.catalog.get(initial.repo)
                if (!unchangedRegistration(current, final)) CheckResult(null, "登録が確認中に変更されました。", failed = true)
                else CheckResult(final, outcome, held = outcome.startsWith("保留"))
            } catch (e: Exception) {
                if (e is InterruptedException) throw e
                CheckResult(current, storeError(e), failed = e !is UpdateDeferred, held = e is UpdateDeferred)
            }
        }
        rememberOutcome(settings.prefs, initial.repo, result.registration, result.outcome)
        return result
    }

    private fun rememberOutcome(prefs: SharedPreferences, repo: String, registration: Registration?, outcome: String) {
        prefs.edit().putString("repo:$repo", outcome)
            .putString("repo-asset:$repo", registration?.visible?.firstOrNull()?.assets?.singleOrNull()?.let { key(repo, it) })
            .commit()
    }

    fun reserveManualRefresh(context: Context): ManualCoverage? {
        val settings = AutoSettings(context.applicationContext)
        if (!acceptManualRefresh(manualRefreshAccepted)) return null
        return ManualCoverage {
            manualRefreshAccepted.set(false)
            settings.prefs.edit().putLong("finished", System.currentTimeMillis()).commit()
        }
    }

    fun manualRefresh(context: Context): Boolean {
        val coverage = reserveManualRefresh(context) ?: return false
        return startReservedManualRefresh(context, coverage)
    }

    fun startReservedManualRefresh(context: Context, coverage: ManualCoverage,
        claimWifiStart: (() -> Boolean)? = null, decision: (Boolean) -> Unit = {}): Boolean {
        val app=context.applicationContext
        val decided=AtomicBoolean(false)
        fun decide(started: Boolean) {
            if (decided.compareAndSet(false,true)) decision(started)
        }
        return try {
            executor.submit {
                var report: BatchRun? = null
                var acquired = false
                try {
                    if (!running.compareAndSet(false,true)) return@submit
                    acquired = true
                    synchronized(updateCheckLock) {
                        fun requireWifi() {
                            if (claimWifiStart == null) return
                            val state=runCatching { networkState(app) }
                                .getOrElse { NetworkState(false,false,uncertain=true) }
                            if (!manualWifiReady(state)) throw InterruptedException("Wi-Fi接続を確認できません。")
                        }
                        requireWifi()
                        var started = false
                        var beginFailedReport: (() -> Unit)? = null
                        try {
                            val catalog=Catalog(app)
                            val service=StoreService(app,catalog)
                            val repos=refreshOrder(catalog)
                            val pendingRows = mutableListOf<StoreRow?>()
                            fun beginReport() {
                                val run = BatchResults(app).begin(CheckMethod.MANUAL, repos.size, repos)
                                report = run
                                pendingRows.forEach(run::record)
                                pendingRows.clear()
                            }
                            fun recordRow(row: StoreRow?) {
                                val run = report
                                if (run == null) pendingRows.add(row) else run.record(row)
                            }
                            beginFailedReport = ::beginReport
                            if (claimWifiStart == null) {
                                beginReport()
                                decide(true)
                            }
                            for (repo in repos) {
                                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                                val initial=catalog.get(repo)
                                if (initial == null) {
                                    recordRow(null)
                                    continue
                                }
                                if (!automaticWorkAllowed(initial)) {
                                    recordRow(rowFor(initial, Installation.absenceKnown(app), Build.VERSION.SDK_INT) { pkg ->
                                        Installation.installed(app, pkg)
                                    })
                                    continue
                                }
                                requireWifi()
                                val current = checkAndSave(app, service, initial) {
                                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                                    requireWifi()
                                    if (!started) {
                                        if (claimWifiStart != null && !claimWifiStart()) throw InterruptedException()
                                        val prefs = AutoSettings(app).prefs
                                        prefs.edit().putString(RUNNING_CHECK_PROCESS, batchProcessId).commit()
                                        try {
                                            requireWifi()
                                        } catch (disconnected: InterruptedException) {
                                            prefs.edit().remove(RUNNING_CHECK_PROCESS).commit()
                                            throw disconnected
                                        }
                                        started = true
                                        decide(true)
                                    }
                                }.registration
                                // Keep the previous batch visible until a Wi-Fi check has actually started.
                                if (started && report == null) beginReport()
                                val row=current?.takeIf { unchangedRegistration(initial,it) }?.let {
                                    rowFor(it,Installation.absenceKnown(app),Build.VERSION.SDK_INT) { pkg ->
                                        Installation.installed(app,pkg)
                                    }
                                }
                                recordRow(row)
                            }
                            if (report == null) {
                                requireWifi()
                                if (!started && claimWifiStart != null && !claimWifiStart())
                                    throw InterruptedException()
                                beginReport()
                            }
                            catalog.convergeSources()
                            report?.complete()
                            decide(true)
                        } catch (e: Exception) {
                            if (started && report == null) beginFailedReport?.invoke()
                            throw e
                        } finally {
                            // A started manual check advances the baseline on success, partial
                            // failure, or interruption. A request rejected before this block does not.
                            if (started) {
                                recordCheckFinished(app)
                                reconcileAsync(app)
                            }
                        }
                    }
                } catch(e: Exception) {
                    report?.fail(e)
                } finally {
                    decide(false)
                    if (acquired) running.set(false)
                    coverage.finish()
                }
            }
            true
        } catch (_: RuntimeException) {
            decide(false)
            coverage.finish()
            false
        }
    }

    fun manual(context: Context, approved: Map<String,ManualUpdate>, override: Boolean, done: () -> Unit): Future<*> {
        val coverage=manualOperation()
        return try {
            executor.submit {
                try { run(context.applicationContext, AutoTrigger.MANUAL, override, approved) }
                finally { coverage.finish(); done() }
            }
        } catch (failure: RuntimeException) {
            coverage.finish()
            throw failure
        }
    }
    internal class ManualCoverage(private val finishAction: () -> Unit) {
        private val finished=AtomicBoolean(false)
        fun finish() { if (finished.compareAndSet(false,true)) finishAction() }
    }
    fun manualOperation() = ManualCoverage { }
    private fun enabled(settings: AutoSettings, trigger: AutoTrigger) = when (trigger) {
        AutoTrigger.STARTUP, AutoTrigger.RETURN -> settings.startupEnabled
        AutoTrigger.PERIODIC -> settings.periodicEnabled
        AutoTrigger.MANUAL -> true
    }
    private fun runAutomatic(context: Context, trigger: AutoTrigger) {
        performRun(context,trigger)
    }

    /** Checks only the requested registrations and records a finish only if a check started. */
    fun manualCheck(context: Context, service: StoreService, rows: List<Registration>,
        progress: (String) -> Unit = {}) = synchronized(updateCheckLock) {
        var started = false
        try {
            for (row in rows) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val current = service.catalog.get(row.repo)?.takeIf { it.revision == row.revision } ?: continue
                if (!started) {
                    AutoSettings(context).prefs.edit().putString(RUNNING_CHECK_PROCESS, batchProcessId).commit()
                    started = true
                }
                checkAndSave(context, service, current, progress,
                    allowAutomaticActions = !current.paused) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                }
            }
        } finally {
            if (started) {
                recordCheckFinished(context.applicationContext)
                reconcileAsync(context)
            }
        }
    }

    fun run(context: Context, trigger: AutoTrigger, override: Boolean=false, approved: Map<String,ManualUpdate>?=null) {
        performRun(context,trigger,override,approved)
    }

    private fun performRun(context: Context, trigger: AutoTrigger, override: Boolean=false,
        approved: Map<String,ManualUpdate>?=null): Boolean {
        val settings=AutoSettings(context)
        val manual = !tracksAutomaticCheck(trigger)
        val prefs=settings.prefs
        if (!running.compareAndSet(false,true)) {
            if (manual) prefs.edit().putString("manual-summary", "一括ダウンロード：別の更新処理中です。完了後に再試行してください。").commit()
            else if (trigger==AutoTrigger.PERIODIC) deferBusyPeriodic(context)
            return false
        }
        prefs.edit().putLong("running-redraw",System.currentTimeMillis()).commit()
        var success=0; var failures=0; var held=0; var inspected=0
        var total = 0
        fun manualProgress(result: String) {
            if (manual) prefs.edit().putString("manual-summary", "一括ダウンロード：$result · 確認 $inspected/$total / 準備完了 $success / 失敗 $failures / 保留 $held").commit()
        }
        var batchRun: BatchRun? = null
        var completed = false
        try {
            synchronized(updateCheckLock) {
            if (!enabled(settings,trigger)) return false
            // A persisted finish may have moved the deadline after this Job was queued.
            if (trigger==AutoTrigger.PERIODIC && !periodicDue(context)) return false
            if (trigger == AutoTrigger.RETURN && !returnDue(settings)) return false
            val catalog = Catalog(context)
            val service = StoreService(context,catalog)
            val repos = if (manual) approvedManualCandidates(service.manualCandidates(),approved.orEmpty()).map { it.repo }
                else refreshOrder(catalog)
            if (!manual && repos.isEmpty()) return false
            var started = false
            try {
            prefs.edit().putLong("attempt",System.currentTimeMillis())
                .putString("summary","前回処理は未完了・再試行可能").commit()
            total = repos.size
            manualProgress("取得中")
            if (!manual) batchRun=BatchResults(context).begin(
                when (trigger) {
                    AutoTrigger.STARTUP -> CheckMethod.STARTUP
                    AutoTrigger.RETURN -> CheckMethod.RETURN
                    else -> CheckMethod.PERIODIC
                }, repos.size, repos)
            for (repo in repos) {
                if(Thread.currentThread().isInterrupted || !enabled(settings,trigger)) throw InterruptedException()
                val initial=catalog.get(repo)
                if (initial == null) {
                    failures++; inspected++
                    if (!manual) batchRun?.record(null)
                    prefs.edit().putString("repo:$repo","登録が確認中に変更されました。")
                        .putString("summary","確認 $inspected/${repos.size} · 取得 $success / 失敗 $failures / 保留 $held\n$repo · 登録変更").commit()
                    continue
                }
                if (!automaticWorkAllowed(initial)) {
                    if (!manual) batchRun?.record(rowFor(initial, Installation.absenceKnown(context), Build.VERSION.SDK_INT) { pkg ->
                        Installation.installed(context, pkg)
                    }) else {
                        inspected++; held++; manualProgress("一時停止を反映")
                    }
                    continue
                }
                val result = if (!manual) {
                    if (!started) {
                        prefs.edit().putString(RUNNING_CHECK_PROCESS, batchProcessId).commit()
                        started = true
                    }
                    checkAndSave(context, service, initial) {
                        if (Thread.currentThread().isInterrupted || !enabled(settings,trigger)) throw InterruptedException()
                    }
                } else try {
                    val outcome = service.prepareUpdate(initial, approval = approved?.get(repo)) {
                        requireApkNetwork(context, "取得", override)
                    }
                    val final = catalog.get(repo)
                    if (!unchangedRegistration(initial, final)) CheckResult(null, "登録が確認中に変更されました。", failed = true)
                    else CheckResult(final, outcome, held = outcome.startsWith("保留"))
                } catch (e: Exception) {
                    if (e is InterruptedException) throw e
                    CheckResult(initial, storeError(e), failed = e !is UpdateDeferred, held = e is UpdateDeferred)
                }
                var outcome = result.outcome
                if (result.failed) failures++
                else if (result.held) held++
                else if (outcome.startsWith("取得成功") || outcome == "保存済み") success++
                if (!manual) {
                    val row = result.registration?.let {
                        rowFor(it, Installation.absenceKnown(context), Build.VERSION.SDK_INT) { pkg -> Installation.installed(context,pkg) }
                    }
                    batchRun?.record(row)
                    if (!result.failed && !result.held && checkIsHeld(row?.outcome)) {
                        held++
                        outcome = requireNotNull(row).status
                    }
                }
                if (manual || outcome != result.outcome) rememberOutcome(prefs, repo, result.registration, outcome)
                inspected++
                manualProgress("取得中")
                prefs.edit().putString("summary","確認 $inspected/${repos.size} · 取得 $success / 失敗 $failures / 保留 $held\n$repo · $outcome").commit()
            }
            if(Thread.currentThread().isInterrupted) throw InterruptedException()
            val change=prefs.edit().putString("summary","完了 · 確認 $inspected / 取得 $success / 失敗 $failures / 保留 $held" +
                (if(held>0 || failures>0) "\n"+prefs.getString("summary","") else ""))
            if(failures==0 && held==0) change.putLong("success",System.currentTimeMillis())
            change.commit()
            manualProgress(when {
                failures > 0 && success > 0 -> "一部失敗"
                failures > 0 -> "失敗"
                held > 0 -> "保留あり"
                success == 0 -> "取得対象なし"
                else -> "完了"
            })
            batchRun?.complete()
            catalog.convergeSources()
            reconcile(context)
            completed = failures==0 && held==0
            } finally {
                // MANUAL here is an APK download-only path. Metadata checks use manualCheck().
                if (started) recordCheckFinished(context)
            }
            }
        } catch(e: Exception) {
            batchRun?.fail(e)
            manualProgress("未完了")
            prefs.edit().putString("summary","未完了 · 取得 $success / 失敗 $failures / 保留 $held\n"+
                if(e is InterruptedException) "中断しました。保存済みAPKは保持します。" else storeError(e)).commit()
        } finally { running.set(false); prefs.edit().remove("running-redraw")
            .putLong("finished",System.currentTimeMillis()).commit() }
        return completed
    }
    fun notificationsEnabled(context: Context): Boolean {
        if(!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < 26 || context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }
    fun reconcile(context: Context) {
        val shelf=SavedShelf(context)
        val rows=shelf.ready()
        // Reconcile completed files off the UI thread; a changed/invalid file re-enters manual candidates.
        val catalog=Catalog(context)
        val service=StoreService(context,catalog)
        checkedFiles.clear()
        catalog.names().mapNotNull(catalog::get).forEach { r ->
            if (r.paused || r.error.isNotEmpty() || r.sources.isNotEmpty() && !r.sourceSelectionCurrent) return@forEach
            r.visible.firstOrNull()?.assets?.singleOrNull()?.let { a ->
                runCatching { service.saved(r,a) }.getOrNull()?.let { checkedFiles[key(r.repo,a)]=it to stamp(it) }
            }
        }
        val currentFiles = checkedFiles.values.map { it.first }.toSet()
        publishReady(context,rows.filter { it.first in currentFiles })
        AutoSettings(context).prefs.edit().putLong("reconciled",System.currentTimeMillis()).commit()
    }

    fun detailOutcome(context: Context, r: Registration, a: ReleaseApk): String? {
        val prefs=AutoSettings(context).prefs
        if (prefs.getString("repo-asset:${r.repo}", null) != key(r.repo, a)) return null
        return prefs.getString("repo:${r.repo}", null)?.takeUnless { it == "取得成功" || it == "保存済み" }
    }
    fun notificationIntent(context: Context, rows: List<Pair<java.io.File,ApkInfo>>): Intent =
        if(rows.size==1) Intent(context,SavedActivity::class.java).putExtra("saved",rows.single().first.name)
        else Intent(context,StoreActivity::class.java).putExtra("shelf",true)
    internal fun publishReady(context: Context, rows: List<Pair<java.io.File,ApkInfo>>) {
        val manager=context.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26) manager.createNotificationChannel(NotificationChannel(CHANNEL,"更新準備完了",NotificationManager.IMPORTANCE_DEFAULT))
        val prefs=AutoSettings(context).prefs
        val fingerprint=rows.sortedBy { it.first.name }.joinToString { it.first.name+":"+it.second.code }
        if(rows.isEmpty()) {
            manager.cancel(NOTICE); prefs.edit().remove("notified").commit(); return
        }
        if(!notificationsEnabled(context) || prefs.getString("notified","")==fingerprint) return
        val intent=notificationIntent(context,rows)
        val pending=PendingIntent.getActivity(context,NOTICE,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title=if(rows.size==1) "${rows.single().second.label} ${rows.single().second.version} 更新準備完了" else "${rows.size}件の更新準備が完了"
        val notification=NotificationCompat.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title).setContentText("タップして保存APKを確認・インストール")
            .setContentIntent(pending).setOnlyAlertOnce(true).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        try {
            manager.notify(NOTICE,notification)
            prefs.edit().putString("notified",fingerprint).commit()
        } catch (_: SecurityException) { /* Permission may change between check and notify; APK stays available. */ }
    }
}

class UpdateJobService : JobService() {
    private class JobRun(val periodicOwner: Long?) { var task: Future<*>? = null }
    private val runs=JobRunRegistry<ScheduledJobRunKey,JobRun>()
    private fun key(params: JobParameters) =
        ScheduledJobRunKey(params.jobId,params.extras.getLong(JOB_GENERATION_EXTRA,0L))
    override fun onStartJob(params: JobParameters): Boolean {
        val key=key(params)
        val periodicOwner=if(params.jobId==42042) AutoUpdates.beginPeriodicJob() else null
        val run=JobRun(periodicOwner); runs.put(key,run)
        val done: () -> Unit = { android.os.Handler(mainLooper).post {
            if(runs.remove(key,run)) {
                jobFinished(params,false)
                run.periodicOwner?.let { AutoUpdates.periodicJobFinished(this,it) }
            }
        }; Unit }
        try {
            run.task=if(params.jobId==42044) AutoUpdates.submitReconcile(this,done) else AutoUpdates.submit(this,done)
        } catch (failure: RuntimeException) {
            runs.remove(key,run)
            run.periodicOwner?.let { owner ->
                android.os.Handler(mainLooper).post { AutoUpdates.periodicJobFinished(this,owner) }
            }
            return false
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        val run=runs.remove(key(params)) ?: return false
        run.task?.cancel(true)
        run.periodicOwner?.let { owner ->
            android.os.Handler(mainLooper).post { AutoUpdates.periodicJobFinished(this,owner) }
        }
        return false
    }
    override fun onDestroy() {
        runs.drain().forEach { run ->
            run.task?.cancel(true)
            run.periodicOwner?.let { owner ->
                android.os.Handler(mainLooper).post { AutoUpdates.periodicJobFinished(this,owner) }
            }
        }
        super.onDestroy()
    }
}
class UpdateEvents : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if(intent.action==Intent.ACTION_BOOT_COMPLETED) AutoSettings(context).prefs.edit().remove("notified").commit()
        if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED) AutoUpdates.schedule(context)
        AutoUpdates.scheduleReconcile(context)
    }
}
