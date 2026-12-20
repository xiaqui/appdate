package jp.xiaqui.artifact

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicReference

internal enum class ManualWifiAction { START, ENABLE_AND_WAIT, OPEN_PANEL_AND_WAIT, WAIT }

internal fun manualWifiReady(state: NetworkState) = state.connected && state.wifiAllowed

internal fun manualWifiAction(state: NetworkState, wifiEnabled: Boolean, api: Int): ManualWifiAction = when {
    manualWifiReady(state) -> ManualWifiAction.START
    wifiEnabled -> ManualWifiAction.WAIT
    api >= 29 -> ManualWifiAction.OPEN_PANEL_AND_WAIT
    else -> ManualWifiAction.ENABLE_AND_WAIT
}

internal data class ManualWifiWaitStatus(val message: String, val waiting: Boolean,
    val started: Boolean = false, val canOpenSettings: Boolean = waiting)

internal class ManualWifiPanelVisit {
    private enum class State { CLOSED, OPENING, AWAY }
    private var state = State.CLOSED
    fun pending() = state != State.CLOSED
    fun open() { state = State.OPENING }
    fun pause() { if (state == State.OPENING) state = State.AWAY }
    fun returned(): Boolean {
        if (state != State.AWAY) return false
        state = State.CLOSED
        return true
    }
}

internal class ManualWifiAdmission {
    private enum class Phase { WAITING, QUEUED, STARTED, STOPPED }
    private val phase = AtomicReference(Phase.WAITING)
    private var foreground = false

    fun waiting() = phase.get() == Phase.WAITING
    fun queue() = phase.compareAndSet(Phase.WAITING, Phase.QUEUED)
    @Synchronized fun foreground(active: Boolean) { foreground = active }
    @Synchronized fun claim() = foreground && phase.compareAndSet(Phase.QUEUED, Phase.STARTED)
    fun cancel() = phase.compareAndSet(Phase.WAITING, Phase.STOPPED) ||
        phase.compareAndSet(Phase.QUEUED, Phase.STOPPED)
    fun failedStart() = cancel() || phase.compareAndSet(Phase.STARTED, Phase.STOPPED)
}

/**
 * Holds the manual-refresh admission while a usable default Wi-Fi route appears. It does not hold
 * updateCheckLock or the update executor. The owner may retain this object across configuration
 * changes; a final Activity destruction must cancel it.
 */
internal class ManualWifiWaiter(context: Context, private val coverage: AutoUpdates.ManualCoverage,
    timeoutMillis: Long = 30_000L,
    readNetwork: (() -> NetworkState)? = null,
    readWifiState: (() -> Int)? = null,
    watchConnection: ((() -> Unit) -> (() -> Unit)?)? = null,
    private val submit: ((() -> Boolean, (Boolean) -> Unit) -> Unit)? = null) {
    private val app = context.applicationContext
    private val readNetwork = readNetwork ?: { networkState(app) }
    private val readWifiState = readWifiState ?: {
        app.getSystemService(WifiManager::class.java)?.wifiState ?: WifiManager.WIFI_STATE_UNKNOWN
    }
    private val handler = Handler(Looper.getMainLooper())
    private val watchConnection = watchConnection ?: ::registerConnectionCallback
    private val admission = ManualWifiAdmission()
    private var observer: ((ManualWifiWaitStatus) -> Unit)? = null
    private var active = false
    private val panel = ManualWifiPanelVisit()
    private var watching = false
    private var unregisterConnection: (() -> Unit)? = null
    private var last = ManualWifiWaitStatus("Wi-Fi接続を待っています（最大30秒）。", true)
    private val checkConnection = Runnable { check() }
    private val poll = object : Runnable {
        override fun run() {
            check()
            if (admission.waiting()) handler.postDelayed(this, 500L)
        }
    }
    private val timeout = Runnable {
        stop("Wi-Fi接続を確認できなかったため、一括更新確認を保留しました。")
    }

    init {
        handler.postDelayed(timeout, timeoutMillis)
    }

    fun watch() {
        if (watching || !admission.waiting()) return
        watching = true
        // Polling also covers devices that cannot register a callback.
        unregisterConnection = runCatching { watchConnection(::connectionChanged) }.getOrNull()
        handler.post(poll)
    }

    private fun registerConnectionCallback(changed: () -> Unit): (() -> Unit)? {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return null
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { changed() }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { changed() }
            override fun onLost(network: Network) { changed() }
        }
        manager.registerNetworkCallback(NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback)
        return { manager.unregisterNetworkCallback(callback) }
    }

    private fun connectionChanged() { handler.post(checkConnection) }

    fun attach(value: (ManualWifiWaitStatus) -> Unit, showInitial: Boolean = true) {
        observer = value.takeIf { last.waiting }
        if (showInitial) value(last)
    }

    fun detach() { observer = null }

    fun resume() {
        active = true
        admission.foreground(true)
        if (panel.returned()) checkAfterPanel()
        handler.post(::check)
    }

    fun pause() {
        active = false
        admission.foreground(false)
        panel.pause()
    }

    fun panelOpened(): Boolean {
        if (!admission.waiting()) return false
        panel.open()
        return true
    }

    fun panelOpen() = panel.pending()

    private fun checkAfterPanel() {
        if (!admission.waiting()) return
        val wifiState = runCatching(readWifiState).getOrDefault(WifiManager.WIFI_STATE_UNKNOWN)
        if (wifiState != WifiManager.WIFI_STATE_ENABLED && wifiState != WifiManager.WIFI_STATE_ENABLING)
            stop("Wi-FiがOFFのままのため、一括更新確認を保留しました。")
        else handler.post(::check)
    }

    fun cancel(message: String = "一括更新確認を中止しました。") { stop(message) }

    private fun wifiEnabled(): Boolean = runCatching(readWifiState).getOrNull() == WifiManager.WIFI_STATE_ENABLED

    private fun check() {
        if (!admission.waiting()) return
        val state = runCatching(readNetwork).getOrElse { NetworkState(false, false, uncertain = true) }
        if (manualWifiReady(state) && active && !panel.pending()) {
            start()
            return
        }
        last = ManualWifiWaitStatus(if (wifiEnabled())
            "Wi-FiはONです。接続を待っています（最大30秒）。モバイル通信では開始しません。"
        else "Wi-FiをONにして接続を待っています（最大30秒）。モバイル通信では開始しません。", true)
        observer?.invoke(last)
    }

    private fun stop(message: String) { finish(message) }

    private fun start() {
        if (!admission.queue()) return
        stopWatching()
        last = ManualWifiWaitStatus("Wi-Fi接続を確認しました。一括更新確認の開始を待っています。",
            waiting = true, canOpenSettings = false)
        observer?.invoke(last)
        val onDecision: (Boolean) -> Unit = { started ->
            handler.post {
                if (!started && !admission.failedStart()) return@post
                handler.removeCallbacks(timeout)
                last = ManualWifiWaitStatus(if (started)
                    "Wi-Fi接続を再確認し、一括更新確認を開始しました。"
                else "Wi-Fi接続または実行枠を確保できず、一括更新確認を保留しました。",
                    waiting = false, started = started)
                publishTerminal()
            }
        }
        val launcher = submit
        if (launcher == null)
            AutoUpdates.startReservedManualRefresh(app, coverage, claimWifiStart = admission::claim,
                decision = onDecision)
        else launcher(admission::claim, onDecision)
    }

    private fun finish(message: String) {
        if (!admission.cancel()) return
        stopWatching()
        handler.removeCallbacks(timeout)
        coverage.finish()
        last = ManualWifiWaitStatus(message, waiting = false, started = false)
        publishTerminal()
    }

    private fun stopWatching() {
        handler.removeCallbacks(poll)
        handler.removeCallbacks(checkConnection)
        val unregister = unregisterConnection
        unregisterConnection = null
        watching = false
        if (unregister != null) runCatching(unregister)
    }

    private fun publishTerminal() {
        val listener = observer
        observer = null
        listener?.invoke(last)
    }

}
