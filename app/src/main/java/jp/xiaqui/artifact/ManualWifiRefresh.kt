package jp.xiaqui.artifact

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

internal enum class ManualWifiAction { START, ENABLE_AND_WAIT, OPEN_PANEL_AND_WAIT, WAIT }

internal fun manualWifiReady(state: NetworkState) = state.connected && state.wifiAllowed

internal fun manualWifiAction(state: NetworkState, wifiEnabled: Boolean, api: Int): ManualWifiAction = when {
    manualWifiReady(state) -> ManualWifiAction.START
    api >= 29 -> ManualWifiAction.OPEN_PANEL_AND_WAIT
    !wifiEnabled -> ManualWifiAction.ENABLE_AND_WAIT
    else -> ManualWifiAction.WAIT
}

internal data class ManualWifiWaitStatus(val message: String, val waiting: Boolean, val started: Boolean = false)

/**
 * Holds the manual-refresh admission while a usable default Wi-Fi route appears. It does not hold
 * updateCheckLock or the update executor. The owner may retain this object across configuration
 * changes; a final Activity destruction must cancel it.
 */
internal class ManualWifiWaiter(context: Context, private val coverage: AutoUpdates.ManualCoverage,
    timeoutMillis: Long = 30_000L) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val finished = AtomicBoolean(false)
    private var observer: ((ManualWifiWaitStatus) -> Unit)? = null
    private var callbackRegistered = false
    private var last = ManualWifiWaitStatus("Wi-Fi接続を待っています（最大30秒）。", true)
    private val manager = app.getSystemService(ConnectivityManager::class.java)
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { handler.post(::check) }
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            handler.post(::check)
        }
        override fun onLost(network: Network) { handler.post(::check) }
    }
    private val poll = object : Runnable {
        override fun run() {
            check()
            if (!finished.get()) handler.postDelayed(this, 500L)
        }
    }
    private val timeout = Runnable {
        stop("Wi-Fi接続を確認できなかったため、一括更新確認を保留しました。")
    }

    init {
        try {
            manager.registerNetworkCallback(NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback)
            callbackRegistered = true
            handler.post(poll)
            handler.postDelayed(timeout, timeoutMillis)
        } catch (_: RuntimeException) {
            stop("Wi-Fi接続の監視を開始できなかったため、一括更新確認を保留しました。")
        }
    }

    fun attach(value: (ManualWifiWaitStatus) -> Unit) {
        observer = value
        value(last)
        if (!finished.get()) handler.post(::check)
    }

    fun detach() { observer = null }

    fun checkAfterPanel() {
        if (finished.get()) return
        if (!wifiEnabled()) stop("Wi-FiがOFFのままのため、一括更新確認を保留しました。")
        else handler.post(::check)
    }

    fun cancel(message: String = "一括更新確認を中止しました。") { stop(message) }

    private fun wifiEnabled(): Boolean = try {
        app.getSystemService(WifiManager::class.java).isWifiEnabled
    } catch (_: RuntimeException) {
        false
    }

    private fun check() {
        if (finished.get()) return
        val state = runCatching { networkState(app) }.getOrElse { NetworkState(false, false, uncertain = true) }
        if (manualWifiReady(state)) {
            finish(start = true, message = "Wi-Fi接続を確認し、一括更新確認を開始しました。")
            return
        }
        last = ManualWifiWaitStatus(if (wifiEnabled())
            "Wi-FiはONです。接続を待っています（最大30秒）。モバイル通信では開始しません。"
        else "Wi-FiをONにして接続を待っています（最大30秒）。モバイル通信では開始しません。", true)
        observer?.invoke(last)
    }

    private fun stop(message: String) { finish(start = false, message = message) }

    private fun finish(start: Boolean, message: String) {
        if (!finished.compareAndSet(false, true)) return
        handler.removeCallbacks(poll)
        handler.removeCallbacks(timeout)
        if (callbackRegistered) runCatching { manager.unregisterNetworkCallback(callback) }
        callbackRegistered = false
        val started = if (start) AutoUpdates.startReservedManualRefresh(app, coverage) else {
            coverage.finish()
            false
        }
        last = ManualWifiWaitStatus(if (start && !started)
            "別の更新処理が始まったため、一括更新確認を保留しました。" else message,
            waiting = false, started = started)
        observer?.invoke(last)
    }
}
