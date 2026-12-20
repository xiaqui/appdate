package jp.xiaqui.artifact

import org.junit.Assert.*
import org.junit.Test

class ManualWifiRefreshTest {
    @Test fun panelRequiresAnActualPauseAndResumeBeforeConnectionCanStart() {
        val panel = ManualWifiPanelVisit()
        assertFalse(panel.pending())
        panel.open()
        assertTrue(panel.pending())
        assertFalse(panel.returned())
        panel.pause()
        panel.pause()
        assertTrue(panel.pending())
        assertTrue(panel.returned())
        assertFalse(panel.pending())
        assertFalse(panel.returned())
    }

    @Test fun queuedRequestCanBeCanceledButCanOnlyStartOnce() {
        val canceled = ManualWifiAdmission()
        assertTrue(canceled.queue())
        assertTrue(canceled.cancel())
        assertFalse(canceled.claim())
        assertFalse(canceled.queue())

        val started = ManualWifiAdmission()
        assertFalse(started.claim())
        assertTrue(started.queue())
        assertFalse(started.queue())
        assertFalse(started.claim())
        started.foreground(true)
        assertTrue(started.claim())
        assertFalse(started.cancel())
        assertFalse(started.claim())
    }

    @Test fun connectedWifiStartsWithoutChangingWifiOrOpeningSettings() {
        val connected = NetworkState(connected = true, wifi = true)
        assertTrue(manualWifiReady(connected))
        assertEquals(ManualWifiAction.START, manualWifiAction(connected, wifiEnabled = true, api = 23))
        assertEquals(ManualWifiAction.START, manualWifiAction(connected, wifiEnabled = true, api = 35))
    }

    @Test fun androidSixThroughNineEnableWifiOnceThenWaitForAConnection() {
        val disconnected = NetworkState(connected = false, wifi = false)
        for (api in 23..28)
            assertEquals(ManualWifiAction.ENABLE_AND_WAIT,
                manualWifiAction(disconnected, wifiEnabled = false, api = api))
        assertEquals(ManualWifiAction.WAIT,
            manualWifiAction(disconnected, wifiEnabled = true, api = 28))
    }

    @Test fun androidTenAndLaterUseTheWifiPanelUntilDefaultWifiIsUsable() {
        val mobile = NetworkState(connected = true, wifi = false)
        val uncertain = NetworkState(connected = true, wifi = false, uncertain = true)
        for (state in listOf(NetworkState(false, false), mobile, uncertain)) {
            assertFalse(manualWifiReady(state))
            assertEquals(ManualWifiAction.OPEN_PANEL_AND_WAIT,
                manualWifiAction(state, wifiEnabled = false, api = 29))
            assertEquals(ManualWifiAction.WAIT,
                manualWifiAction(state, wifiEnabled = true, api = 35))
        }
    }

    @Test fun existingVpnOverConnectedWifiExceptionRemainsUsable() {
        val allowed = NetworkState(connected = true, wifi = false, uncertain = true, vpnWifiException = true)
        assertTrue(manualWifiReady(allowed))
        assertEquals(ManualWifiAction.START, manualWifiAction(allowed, wifiEnabled = true, api = 35))
    }
}
