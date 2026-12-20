package jp.xiaqui.artifact

import android.net.wifi.WifiManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManualWifiWaiterTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private inner class Fixture(timeoutMillis: Long = 30_000L) {
        lateinit var waiter: ManualWifiWaiter
        var network = NetworkState(connected = true, wifi = false)
        var wifiState = WifiManager.WIFI_STATE_DISABLED
        var submissions = 0
        var starts = 0
        var releases = 0
        var registrations = 0
        var unregistrations = 0
        lateinit var claim: () -> Boolean
        lateinit var decision: (Boolean) -> Unit
        lateinit var connectionChanged: () -> Unit
        val terminal = CountDownLatch(1)
        private val coverage = AutoUpdates.ManualCoverage { releases++ }
        var status: ManualWifiWaitStatus? = null
        val observe: (ManualWifiWaitStatus) -> Unit = {
            status = it
            if (!it.waiting) terminal.countDown()
        }

        init {
            onMain {
                waiter = ManualWifiWaiter(instrumentation.targetContext, coverage, timeoutMillis,
                    readNetwork = { network }, readWifiState = { wifiState }, watchConnection = { changed ->
                        registrations++
                        connectionChanged = changed
                        val unregister: () -> Unit = { unregistrations++ }
                        unregister
                    }) { start, done ->
                    submissions++
                    claim = start
                    decision = done
                }
                waiter.attach(observe)
                waiter.resume()
                waiter.watch()
                waiter.watch()
            }
        }

        fun onMain(block: () -> Unit) {
            instrumentation.runOnMainSync { block() }
            instrumentation.waitForIdleSync()
        }

        fun connect(notify: Boolean = true) {
            wifiState = WifiManager.WIFI_STATE_ENABLED
            network = NetworkState(connected = true, wifi = true)
            if (notify) repeat(2) { connectionChanged() }
        }

        fun finishWorker(available: Boolean = true) {
            val started = available && claim()
            if (started) starts++
            decision(started)
            coverage.finish()
        }
    }

    @Test fun legacyEnableWaitsForConnectionAndKeepsOneRequestAcrossRecreation() {
        val f = Fixture()
        f.onMain {
            assertEquals(ManualWifiAction.ENABLE_AND_WAIT, manualWifiAction(f.network, false, 28))
            f.wifiState = WifiManager.WIFI_STATE_ENABLED
            f.connectionChanged()
        }
        f.onMain {
            assertEquals(0, f.submissions)
            f.waiter.pause()
            f.waiter.detach()
            f.connect()
        }
        f.onMain {
            assertEquals(0, f.submissions)
            f.waiter.attach(f.observe)
            f.waiter.resume()
            f.connectionChanged()
        }
        f.onMain {
            assertEquals(1, f.submissions)
            f.finishWorker()
            assertFalse(f.claim())
        }
        f.onMain {
            assertTrue(requireNotNull(f.status).started)
            assertEquals(1, f.starts)
            assertEquals(1, f.releases)
            assertEquals(1, f.registrations)
            assertEquals(1, f.unregistrations)
        }
    }

    @Test fun panelRequiresReturnAndRefusalRemainsHeld() {
        val f = Fixture()
        f.onMain {
            assertEquals(ManualWifiAction.OPEN_PANEL_AND_WAIT, manualWifiAction(f.network, false, 29))
            assertTrue(f.waiter.panelOpened())
            f.connect()
        }
        f.onMain {
            assertEquals(0, f.submissions)
            f.waiter.pause()
            f.connectionChanged()
        }
        f.onMain {
            assertEquals(0, f.submissions)
            f.waiter.resume()
        }
        f.onMain {
            assertEquals(1, f.submissions)
            f.finishWorker(available = false)
        }
        f.onMain {
            assertFalse(requireNotNull(f.status).waiting)
            assertFalse(requireNotNull(f.status).started)
            assertEquals(0, f.starts)
            assertEquals(1, f.releases)
        }
        val declined = Fixture()
        declined.onMain {
            assertTrue(declined.waiter.panelOpened())
            declined.waiter.pause()
            declined.waiter.resume()
        }
        declined.onMain {
            assertFalse(requireNotNull(declined.status).waiting)
            assertEquals(0, declined.submissions)
            assertEquals(1, declined.releases)
            assertEquals(1, declined.unregistrations)
        }
    }

    @Test fun cancelAndTimeoutRejectLateConnectionOrQueuedStart() {
        val canceled = Fixture()
        canceled.onMain { canceled.connect() }
        canceled.onMain {
            assertEquals(1, canceled.submissions)
            canceled.waiter.cancel()
            canceled.finishWorker()
            canceled.connect()
        }
        canceled.onMain {
            assertFalse(requireNotNull(canceled.status).started)
            assertEquals(0, canceled.starts)
            assertEquals(1, canceled.releases)
        }
        val expired = Fixture(timeoutMillis = 100L)
        assertTrue(expired.terminal.await(5, TimeUnit.SECONDS))
        expired.onMain { expired.connect() }
        expired.onMain {
            assertFalse(requireNotNull(expired.status).waiting)
            assertEquals(0, expired.submissions)
            assertEquals(1, expired.releases)
            assertEquals(1, expired.unregistrations)
        }
    }

    @Test fun pollingCanStartWhenTheConnectionCallbackDoesNotFire() {
        val f = Fixture()
        val queued = CountDownLatch(1)
        f.onMain {
            f.waiter.attach(value = { status ->
                if (status.waiting && !status.canOpenSettings) queued.countDown()
            })
            f.connect(notify = false)
        }
        assertTrue(queued.await(5, TimeUnit.SECONDS))
        f.onMain {
            assertEquals(1, f.submissions)
            assertEquals(1, f.unregistrations)
            f.finishWorker()
            assertEquals(1, f.releases)
        }
    }
}
