package jp.xiaqui.artifact

import android.app.*
import android.app.job.*
import android.content.*
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.security.MessageDigest
import java.util.UUID

private val automaticStateGeneration=AtomicLong(0)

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
    }
    var startupEnabled: Boolean
        get()=prefs.getBoolean("startup",true)
        set(value) { prefs.edit().putBoolean("startup",value).commit(); automaticStateGeneration.incrementAndGet() }
    var periodicEnabled: Boolean
        get()=prefs.getBoolean("periodic",false)
        set(value) { prefs.edit().putBoolean("periodic",value).commit(); automaticStateGeneration.incrementAndGet() }
    var downloadEnabled: Boolean
        get()=prefs.getBoolean("download-v2",true)
        set(value) { prefs.edit().putBoolean("download-v2",value).commit(); automaticStateGeneration.incrementAndGet() }
    var vpnWifiAllowed: Boolean
        get() = prefs.getBoolean("vpn-wifi-allowed", false)
        set(value) { prefs.edit().putBoolean("vpn-wifi-allowed", value).commit(); automaticStateGeneration.incrementAndGet() }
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

internal enum class AutoTrigger { STARTUP, PERIODIC, MANUAL }

internal data class ManualUpdate(val repo: String, val asset: ReleaseApk, val tag: String,
    val candidate: ApkInfo, val installed: ApkInfo) {
    fun matches(approved: ManualUpdate?) = approved != null && copy(asset = asset.copy(
        downloadUrl = approved.asset.downloadUrl,
        checksumDownloadUrl = approved.asset.checksumDownloadUrl,
        needsReleaseCheck = approved.asset.needsReleaseCheck
    )) == approved
}

internal fun manualUpdate(r: Registration, api: Int, installed: (String) -> ApkInfo?): ManualUpdate? {
    if (r.fetched == 0L || r.error.isNotEmpty() || r.sources.isNotEmpty() && !r.sourceSelectionCurrent) return null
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

/** Hash only local state that can change what an automatic check must do. */
internal fun automaticCheckIdentity(context: Context): String = runCatching {
    val settings=AutoSettings(context)
    val network=networkState(context)
    val activeNetwork=context.getSystemService(ConnectivityManager::class.java).activeNetwork?.toString().orEmpty()
    val catalog=Catalog(context)
    val vault=StoredAuth(context)
    val rows=catalog.names().sorted().map { repo ->
        val registration=requireNotNull(catalog.get(repo))
        val sources=catalog.sources(registration).sortedBy { it.key }
        val identity=registration.appIdentity ?: knownAppIdentity(
            registration.inspected.values + sources.flatMap { it.inspected.values })
        val installed=identity?.pkg?.let { pkg ->
            Installation.installed(context,pkg).also { current ->
                if (current==null && !Installation.absenceKnown(context)) error("Package visibility unavailable")
            }
        }
        buildString {
            append(registration.repo).append('|').append(registration.previews).append('|')
            append(registration.refreshBaseRevision ?: registration.revision).append('|')
            append(registration.sourceChoice).append('|').append(registration.appIdentity).append('|')
            append(installed?.let { "${it.pkg}:${it.code}:${it.signer}:${it.sdk.min}:${it.sdk.target}:${it.sdk.max}" }.orEmpty())
            for (source in sources) {
                val credential=if(source.provider==PROVIDER_GITHUB) vault.githubVersion(source.repository)
                else vault.recordVersion("@source:${source.authKey.ifBlank { source.key }}")
                append('|').append(source.key).append(':').append(source.provider).append(':')
                    .append(source.server).append(':').append(source.repositoryId).append(':')
                    .append(source.repository).append(':').append(source.priority).append(':')
                    .append(source.authKey).append(':').append(source.approved).append(':').append(credential)
            }
        }
    }
    val value=listOf(automaticStateGeneration.get(),settings.startupEnabled,settings.periodicEnabled,settings.downloadEnabled,
        settings.vpnWifiAllowed,network.connected,network.wifi,network.uncertain,activeNetwork,
        network.vpnWifiException,rows).joinToString("\u0000")
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}.getOrElse { "unavailable:${UUID.randomUUID()}" }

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
    private const val CHANNEL="prepared-updates"
    private const val NOTICE=42043
    val running=AtomicBoolean(false)
    private val manualRefreshAccepted=AtomicBoolean(false)
    private val automaticChecks=AutoCheckCoalescer()
    private val startupRequests=CoalescedAutoRequests()
    private val checkedFiles=java.util.concurrent.ConcurrentHashMap<String,Pair<java.io.File,String>>()
    private fun key(repo: String, a: ReleaseApk) = "$repo:${a.identity()}:${a.releaseId}:${a.checksum}"
    private fun stamp(file: java.io.File) = "${file.name}:${file.length()}:${file.lastModified()}"
    private val executor=Executors.newSingleThreadExecutor()
    fun busy(): Boolean = manualRefreshBusy(manualRefreshAccepted,running)
    fun schedule(context: Context) {
        val manager=context.getSystemService(JobScheduler::class.java)
        val settings=AutoSettings(context)
        if(!settings.periodicEnabled) { manager.cancel(JOB); return }
        if(manager.allPendingJobs.any { it.id==JOB }) return
        manager.schedule(JobInfo.Builder(JOB,ComponentName(context,UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6*60*60*1000L).setPersisted(true)
            .setBackoffCriteria(30*60*1000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build())
    }
    fun startup(context: Context) {
        val app=context.applicationContext
        schedule(app)
        val request=automaticRequest(AutoTrigger.STARTUP)
        if (startupRequests.request(request)) startStartupWorker(app)
    }
    private fun startStartupWorker(app: Context) {
        executor.submit {
            while (true) {
                val request=startupRequests.next() ?: break
                runCatching { reconcile(app) }
                runCatching { if (AutoSettings(app).startupEnabled) runAutomatic(app,request) }
            }
        }
    }
    fun reconcileAsync(context: Context) { val app=context.applicationContext; executor.submit { runCatching { reconcile(app) } } }
    fun submitReconcile(context: Context, done: () -> Unit): Future<*> =
        executor.submit { try { reconcile(context.applicationContext) } finally { done() } }
    fun scheduleReconcile(context: Context) {
        context.getSystemService(JobScheduler::class.java).schedule(
            JobInfo.Builder(42044,ComponentName(context,UpdateJobService::class.java)).setOverrideDeadline(0).build())
    }
    fun submit(context: Context, finished: () -> Unit): Future<*> {
        val app=context.applicationContext
        val request=automaticRequest(AutoTrigger.PERIODIC)
        return executor.submit { try { runAutomatic(app,request) } finally { finished() } }
    }
    fun manualCandidates(context: Context): List<ManualUpdate> =
        StoreService(context, Catalog(context)).manualCandidates()

    fun manualRefresh(context: Context): Boolean {
        if (!acceptManualRefresh(manualRefreshAccepted)) return false
        val coverage=manualOperation()
        val app=context.applicationContext
        return try {
            executor.submit {
                var report: BatchRun? = null
                var acquired = false
                try {
                    if (!running.compareAndSet(false,true)) return@submit
                    acquired = true
                    synchronized(updateCheckLock) {
                        val catalog=Catalog(app)
                        val service=StoreService(app,catalog)
                        val repos=refreshOrder(catalog)
                        report=BatchResults(app).begin(CheckMethod.MANUAL,repos.size,repos)
                        for (repo in repos) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            val initial=catalog.get(repo)
                            if (initial == null) {
                                report?.record(null)
                                continue
                            }
                            service.refreshOnNetwork(initial) {
                                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            }
                            val current=catalog.get(repo)
                            val row=current?.takeIf { unchangedRegistration(initial,it) }?.let {
                                rowFor(it,Installation.absenceKnown(app),Build.VERSION.SDK_INT) { pkg ->
                                    Installation.installed(app,pkg)
                                }
                            }
                            report?.record(row)
                        }
                        catalog.convergeSources()
                        report?.complete()
                    }
                } catch(e: Exception) {
                    report?.fail(e)
                } finally {
                    if (acquired) running.set(false)
                    manualRefreshAccepted.set(false)
                    AutoSettings(app).prefs.edit().putLong("finished",System.currentTimeMillis()).commit()
                    coverage.finish()
                }
            }
            true
        } catch (_: RuntimeException) {
            manualRefreshAccepted.set(false)
            AutoSettings(app).prefs.edit().putLong("finished",System.currentTimeMillis()).commit()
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
    fun manualOperation(): ManualCoverage {
        val id=automaticChecks.beginManualOperation()
        automaticStateGeneration.incrementAndGet()
        return ManualCoverage {
            automaticStateGeneration.incrementAndGet()
            automaticChecks.finishManualOperation(id)
        }
    }
    private fun enabled(settings: AutoSettings, trigger: AutoTrigger) = when (trigger) {
        AutoTrigger.STARTUP -> settings.startupEnabled
        AutoTrigger.PERIODIC -> settings.periodicEnabled
        AutoTrigger.MANUAL -> true
    }
    private fun automaticRequest(trigger: AutoTrigger) = automaticChecks.request(trigger,SystemClock.elapsedRealtime())

    private fun runAutomatic(context: Context, request: AutoCheckRequest) {
        val identity=automaticCheckIdentity(context)
        val run=automaticChecks.begin(request,identity) ?: return
        val completed=performRun(context,request.trigger)
        val finalIdentity=automaticCheckIdentity(context)
        automaticChecks.finish(run,finalIdentity.takeIf { completed && it==run.identity },SystemClock.elapsedRealtime())
    }

    fun run(context: Context, trigger: AutoTrigger, override: Boolean=false, approved: Map<String,ManualUpdate>?=null) {
        performRun(context,trigger,override,approved)
    }

    private fun performRun(context: Context, trigger: AutoTrigger, override: Boolean=false,
        approved: Map<String,ManualUpdate>?=null): Boolean {
        val settings=AutoSettings(context)
        val manual=trigger==AutoTrigger.MANUAL
        val prefs=settings.prefs
        if (!running.compareAndSet(false,true)) {
            if (manual) prefs.edit().putString("manual-summary", "一括ダウンロード：別の更新処理中です。完了後に再試行してください。").commit()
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
            prefs.edit().putLong("attempt",System.currentTimeMillis())
                .putString("summary","前回処理は未完了・再試行可能").commit()
            val catalog=Catalog(context); val service=StoreService(context,catalog)
            val repos=if (manual) approvedManualCandidates(service.manualCandidates(),approved.orEmpty()).map { it.repo }
                else refreshOrder(catalog)
            total = repos.size
            manualProgress("取得中")
            if (!manual) batchRun=BatchResults(context).begin(
                if (trigger==AutoTrigger.STARTUP) CheckMethod.STARTUP else CheckMethod.PERIODIC, repos.size, repos)
            for (repo in repos) StoreService.CheckedDownload().use { checked ->
                if(Thread.currentThread().isInterrupted || !enabled(settings,trigger)) throw InterruptedException()
                val initial=catalog.get(repo)
                if (initial == null) {
                    failures++; inspected++
                    if (!manual) batchRun?.record(null)
                    prefs.edit().putString("repo:$repo","登録が確認中に変更されました。")
                        .putString("summary","確認 $inspected/${repos.size} · 取得 $success / 失敗 $failures / 保留 $held\n$repo · 登録変更").commit()
                    return@use
                }
                val successBefore=success; val failuresBefore=failures; val heldBefore=held
                val autoSave = settings.downloadEnabled
                if(!manual) {
                    service.refreshOnNetwork(initial, checked = checked.takeIf { autoSave }) {
                        if (Thread.currentThread().isInterrupted || !enabled(settings,trigger)) throw InterruptedException()
                    }
                }
                val r=catalog.get(repo)
                if (r == null || !unchangedRegistration(initial, r)) {
                    failures++; inspected++
                    if (!manual) batchRun?.record(null)
                    prefs.edit().putString("repo:$repo","登録が確認中に変更されました。")
                        .putString("summary","確認 $inspected/${repos.size} · 取得 $success / 失敗 $failures / 保留 $held\n$repo · 登録変更").commit()
                    return@use
                }
                var outcome="メタデータ確認済み"
                if(r.error.isNotEmpty()) { failures++; outcome=r.error }
                else if (manual || autoSave && settings.downloadEnabled) {
                    try {
                        outcome=service.prepareUpdate(r, checked, approval = if (manual) approved?.get(repo) else null) {
                            if (Thread.currentThread().isInterrupted || !enabled(settings,trigger)) throw InterruptedException()
                            if (!manual && !settings.downloadEnabled) throw UpdateDeferred("自動取得を停止しました。")
                            requireApkNetwork(context, "取得", override)
                        }
                        when {
                            outcome.startsWith("取得成功") || outcome=="保存済み" -> success++
                            outcome.startsWith("保留") -> held++
                        }
                    } catch(e: Exception) {
                        if(e is InterruptedException) throw e
                        if(e is UpdateDeferred) held++ else failures++
                        outcome=storeError(e)
                    }
                }
                val final=catalog.get(repo)
                if (!unchangedRegistration(r, final)) {
                    success=successBefore; held=heldBefore; failures=failuresBefore+1
                    outcome="登録が確認中に変更されました。"
                    if (!manual) batchRun?.record(null)
                } else if (!manual) {
                    val row = final?.let {
                        rowFor(it, Installation.absenceKnown(context), Build.VERSION.SDK_INT) { pkg -> Installation.installed(context,pkg) }
                    }
                    batchRun?.record(row)
                    if (failures == failuresBefore && held == heldBefore && checkIsHeld(row?.outcome)) {
                        held++
                        outcome = requireNotNull(row).status
                    }
                }
                prefs.edit().putString("repo:$repo",outcome)
                    .putString("repo-asset:$repo", final?.visible?.firstOrNull()?.assets?.singleOrNull()?.let { key(repo,it) }).commit()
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
            if (r.error.isNotEmpty() || r.sources.isNotEmpty() && !r.sourceSelectionCurrent) return@forEach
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
    private val tasks=mutableMapOf<Int,Future<*>>()
    private val tokens=mutableMapOf<Int,Int>()
    private var serial=0
    override fun onStartJob(params: JobParameters): Boolean {
        val token=++serial; tokens[params.jobId]=token
        val done: () -> Unit = { android.os.Handler(mainLooper).post {
            if(tokens[params.jobId]==token) { tasks.remove(params.jobId); tokens.remove(params.jobId); jobFinished(params,false) }
        }; Unit }
        tasks[params.jobId]=if(params.jobId==42044) AutoUpdates.submitReconcile(this,done) else AutoUpdates.submit(this,done)
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        tokens.remove(params.jobId); tasks.remove(params.jobId)?.cancel(true); return true
    }
    override fun onDestroy() { tasks.values.forEach { it.cancel(true) }; tasks.clear(); tokens.clear(); super.onDestroy() }
}
class UpdateEvents : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if(intent.action==Intent.ACTION_BOOT_COMPLETED) AutoSettings(context).prefs.edit().remove("notified").commit()
        if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED) AutoUpdates.schedule(context)
        AutoUpdates.scheduleReconcile(context)
    }
}
