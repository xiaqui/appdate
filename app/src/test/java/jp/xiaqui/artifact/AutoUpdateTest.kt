package jp.xiaqui.artifact

import org.junit.Assert.*
import org.junit.Test

class AutoUpdateTest {
    @Test fun registrationRevisionMustRemainStableDuringCheck() {
        val initial=Registration("a/b",false,"one")
        assertTrue(unchangedRegistration(initial,initial))
        assertFalse(unchangedRegistration(initial,null))
        assertFalse(unchangedRegistration(initial,initial.copy(revision="two")))
    }

    private val installed=ApkInfo("pkg","Old Name","2",2,"AA",ApkSdk(23,35))
    private fun row(code: Long, auto: Boolean=true, pending: Boolean=false) = RetainedApk("pkg~$code.apk","pkg",code,"AA",100,code,auto,pending,true)
    @Test fun cleanupKeepsRecoveryPendingAndNonReacquirableImports() {
        val rows=listOf(row(1),row(2),row(3,pending=true))
        assertEquals(listOf("pkg~1.apk"),retentionPlan(rows,"pkg",100){installed})
        assertNull(retentionPlan(rows.map { it.copy(reacquirable=false) },"pkg",100){installed})
        assertNull(retentionPlan(rows.map { it.copy(protected=true) },"pkg",100){installed})
        assertEquals(listOf("pkg~1.apk"),retentionPlan(rows,"pkg",100){null})
        assertEquals(listOf("pkg~1.apk"),retentionPlan(rows.map { it.copy(valid=false) },"pkg",100){installed})
    }
    @Test fun globalLimitAndUnknownLegacyAreProtected() {
        val unknown=(1..24).map { row(it.toLong(),auto=false).copy(pkg="other$it",name="other$it.apk") }
        assertNull(retentionPlan(unknown,"pkg",100){installed})
        val huge=listOf(row(1).copy(bytes=512L*1024*1024))
        assertEquals(listOf("pkg~1.apk"),retentionPlan(huge,"pkg",100){null})
        assertEquals(emptyList<String>(),retentionPlan(listOf(row(2)),"pkg",100){installed})
    }
    @Test fun perPackageLimitNeverDeletesAnUnrelatedOlderApk() {
        val other=row(1).copy(name="other-old.apk",pkg="other",time=0)
        val rows=listOf(other,row(1),row(2),row(3))
        assertEquals(listOf("pkg~1.apk"),retentionPlan(rows,"pkg",100){ requested ->
            if (requested=="other") installed.copy(pkg="other") else installed
        })
    }
    @Test fun countAndCapacityChooseOldestWithStableTies() {
        val rows = (1..24).map { index ->
            row(index.toLong()).copy(name = "release-%02d.apk".format(index), pkg = "pkg$index",
                bytes = 21L * 1024 * 1024, time = 2, protected = index == 1)
        }.reversed()
        assertEquals(listOf("release-02.apk"), retentionPlan(rows, "next", 100) { null })
        assertEquals(listOf("release-02.apk", "release-03.apk", "release-04.apk"),
            retentionPlan(rows, "next", 60L * 1024 * 1024) { null })
    }

    @Test fun vpnWifiCellAndUncertainRoutesAreDistinct() {
        assertTrue(classifyNetwork(true, true, true, false, false).wifi)
        assertTrue(classifyNetwork(true, true, true, false, true).wifi)
        val vpnCell = classifyNetwork(true, true, false, true, true)
        assertFalse(vpnCell.wifi)
        assertFalse(vpnCell.uncertain)
        val unknown = listOf(classifyNetwork(true, null, false, false, false),
            classifyNetwork(true, true, false, false, true), classifyNetwork(true, true, true, true, true))
        for (state in unknown) {
            assertTrue(state.uncertain)
            assertFalse(downloadAllowed(state, true, false))
            assertTrue(downloadAllowed(state, true, true))
        }
        assertFalse(downloadAllowed(classifyNetwork(false, null, false, false, false), true, true))
        assertFalse(downloadAllowed(classifyNetwork(true, false, true, false, false), true, true))
    }

    @Test fun retentionUsesLedgerPackageWhenFilenamePrefixWasTruncated() {
        val longPackage="jp.xiaqui."+"a".repeat(120)
        assertEquals(longPackage,retainedPackage("${longPackage.take(90)}~1.apk",longPackage))
        assertEquals("legacy.pkg",retainedPackage("legacy.pkg~1.apk",""))
        val collidingPackage=longPackage.dropLast(1)+"b"
        val rows=listOf(row(1).copy(pkg=longPackage),row(2).copy(pkg=longPackage),row(3).copy(pkg=longPackage),
            row(1).copy(name="collision.apk",pkg=collidingPackage))
        assertTrue(storageFits(rows,collidingPackage,100))
        assertFalse(storageFits(rows,longPackage,100))
    }
    @Test fun batchRequiresAnInspectedCompatibleUpdateAndRechecksConsent() {
        val asset = ReleaseApk(1, "one.apk", 76_827_017, null, releaseId = 1)
        val release = StoreRelease(1, "v3", "2026", false, listOf(asset))
        val update = installed.copy(label = "New Name", version = "3", code = 3)
        val registration = Registration("o/one", true, "", fetched = 1, history = listOf(release),
            inspected = mapOf(asset.identity() to update))
        fun eligible(r: Registration) = manualUpdate(r, 23) { installed }
        val candidate = requireNotNull(eligible(registration))
        val approved = mapOf(candidate.repo to candidate)
        assertEquals(listOf(candidate), approvedManualCandidates(listOf(candidate), approved))
        assertTrue(approvedManualCandidates(listOf(candidate.copy(asset = asset.copy(releaseId = 2))), approved).isEmpty())
        assertTrue(candidate.copy(asset = asset.copy(downloadUrl = "confirmed")).matches(candidate))
        assertTrue(approvedManualCandidates(listOf(candidate.copy(installed = installed.copy(code = 1))), approved).isEmpty())
        assertNull(eligible(registration.copy(inspected = emptyMap())))
        assertNull(eligible(registration.copy(error = "HTTP 403")))
        val multipleAssets = release.copy(assets = listOf(asset, asset.copy(id = 2)))
        assertNull(eligible(registration.copy(history = listOf(multipleAssets))))
        assertNull(eligible(registration.copy(
            sources = listOf(DistributionSource("source", PROVIDER_GITHUB, "https://github.com", 1, "o/one", 0)),
            sourceSelectionCurrent = false)))
        assertNull(manualUpdate(registration, 22) { installed })
        assertNull(manualUpdate(registration, 23) { null })
        assertNull(manualUpdate(registration, 23) { throw SecurityException() })
        for (local in listOf(update, update.copy(code = 4), installed.copy(signer = "different")))
            assertNull(manualUpdate(registration, 23) { local })
        assertEquals("未取得の更新を一括ダウンロード（1件）", manualDownloadTitle(1))
        assertEquals("New Name　2 → 3　76.8 MB\n\n合計 約76.8 MB", manualDownloadSummary(listOf(candidate)))
        assertEquals("76.8 MB", decimalMb(asset.size))
        assertEquals("153.7 MB", decimalMb(asset.size * 2))
        assertEquals("536.9 MB", decimalMb(MAX_SHELF_BYTES))
        assertTrue(storageFits(emptyList(), installed.pkg, 536_870_912))
        assertFalse(storageFits(emptyList(), installed.pkg, 536_870_913))
    }
    @Test fun wifiConsentAndThrottleAreExplicit() {
        assertFalse(downloadAllowed(NetworkState(true,false),true,false))
        assertTrue(downloadAllowed(NetworkState(true,false),true,true))
        assertTrue(downloadAllowed(NetworkState(true,true),true,false))
        assertFalse(downloadAllowed(NetworkState(false,false),false,true))
    }
    @Test fun independentSwitchMigrationPreservesExplicitLegacyOffs() {
        assertEquals(AutoPreferences(true,false,true),migrateAutoPreferences(paused=false,download=true))
        assertEquals(AutoPreferences(true,false,false),migrateAutoPreferences(paused=false,download=false))
        assertEquals(AutoPreferences(false,false,false),migrateAutoPreferences(paused=true,download=true))
    }
    @Test fun vpnWifiExceptionRequiresAnOptInAndSeparatelyConnectedWifi() {
        fun state(active: Boolean = true, internet: Boolean? = true, wifi: Boolean = false,
            nonWifi: Boolean = false, vpn: Boolean = true, enabled: Boolean = true, otherWifi: Boolean = true) =
            classifyNetwork(active, internet, wifi, nonWifi, vpn, enabled) { otherWifi }
        fun allowed(network: NetworkState) = downloadAllowed(network, wifiOnly = true, override = false)

        val exception = state()
        assertTrue(allowed(exception))
        assertTrue(exception.uncertain)
        assertFalse(exception.wifi)
        assertTrue(allowed(state(wifi = true, otherWifi = false)))
        assertTrue(allowed(state(wifi = true, vpn = false, enabled = false)))
        assertFalse(allowed(state(enabled = false)))
        assertFalse(allowed(state(otherWifi = false)))
        assertFalse(allowed(state(nonWifi = true)))
        assertFalse(allowed(state(wifi = true, nonWifi = true)))
        assertFalse(allowed(state(vpn = false)))
        assertFalse(allowed(state(internet = null)))
        assertFalse(allowed(state(internet = false)))
        assertFalse(allowed(state(active = false)))
        assertTrue(downloadAllowed(state(otherWifi = false), wifiOnly = true, override = true))
        assertFalse(downloadAllowed(state(active = false), wifiOnly = true, override = true))
        classifyNetwork(true, true, false, false, true, allowVpnWifi = false) {
            fail("Opt-out must not sample other networks")
            true
        }
    }

    @Test fun startupCheckRunsOncePerLaunchOrExternalReturnButNotForRedraw() {
        val gate=ForegroundGate()
        assertTrue(gate.started())
        assertFalse(gate.started())
        gate.stopped(changingConfiguration=false)
        gate.stopped(changingConfiguration=false)
        assertTrue(gate.started())
        gate.stopped(changingConfiguration=true)
        assertFalse(gate.started())
    }
    @Test fun startupRequestsCoalesceButKeepANewForegroundCheckDuringWork() {
        val requests = CoalescedRequests()
        assertTrue(requests.request())
        assertFalse(requests.request())
        assertTrue(requests.next())
        assertFalse(requests.request())
        assertFalse(requests.request())
        assertTrue(requests.next())
        assertFalse(requests.next())
        assertTrue(requests.request())
        assertTrue(requests.next())
        assertFalse(requests.next())
    }
    @Test fun oppositeAutomaticRequestsShareOneSuccessfulCheckWhileQueuedOrRunning() {
        for ((first,second) in listOf(
            AutoTrigger.STARTUP to AutoTrigger.PERIODIC,
            AutoTrigger.PERIODIC to AutoTrigger.STARTUP)) {
            val checks=AutoCheckCoalescer()
            val initial=checks.request(first,0)
            val following=checks.request(second,1)
            val run=requireNotNull(checks.begin(initial,"same"))
            checks.finish(run,"same",40_000)
            assertNull(checks.begin(following,"same"))
        }
    }
    @Test fun automaticRequestReceiptIsLightweightAndKeepsOnlyOrderingData() {
        val checks=AutoCheckCoalescer()
        val request=checks.request(AutoTrigger.STARTUP,123)
        assertEquals(AutoTrigger.STARTUP,request.trigger)
        assertEquals(123L,request.requestedAt)
        assertEquals(1L,request.id)
    }
    @Test fun oppositeAutomaticRequestUsesItsReceiptTimeNotExecutorDelay() {
        val checks=AutoCheckCoalescer()
        val first=checks.request(AutoTrigger.STARTUP,0)
        val run=requireNotNull(checks.begin(first,"same"))
        checks.finish(run,"same",10_000)
        val within=checks.request(AutoTrigger.PERIODIC,40_000)
        assertNull(checks.begin(within,"same"))

        val boundary=AutoCheckCoalescer()
        val boundaryRun=requireNotNull(boundary.begin(
            boundary.request(AutoTrigger.PERIODIC,0),"same"))
        boundary.finish(boundaryRun,"same",100)
        val atThirty=boundary.request(AutoTrigger.STARTUP,30_100)
        assertNull(boundary.begin(atThirty,"same"))
    }
    @Test fun automaticCoverageIsNotReusedOrAppliedToIndependentRequests() {
        fun completed(): AutoCheckCoalescer {
            val checks=AutoCheckCoalescer()
            val run=requireNotNull(checks.begin(checks.request(AutoTrigger.STARTUP,0),"same"))
            checks.finish(run,"same",100)
            return checks
        }
        val expired=completed()
        assertNotNull(expired.begin(expired.request(AutoTrigger.PERIODIC,30_101),"same"))

        val sameTrigger=completed()
        assertNotNull(sameTrigger.begin(sameTrigger.request(AutoTrigger.STARTUP,101),"same"))

        val changed=completed()
        assertNotNull(changed.begin(changed.request(AutoTrigger.PERIODIC,101),"changed"))

        val once=completed()
        assertNull(once.begin(once.request(AutoTrigger.PERIODIC,101),"same"))
        assertNotNull(once.begin(once.request(AutoTrigger.PERIODIC,102),"same"))
    }
    @Test fun failedInterruptedOrRecreatedProcessNeverSuppressesTheNextCheck() {
        for (failedIdentity in listOf<String?>(null,"changed")) {
            val checks=AutoCheckCoalescer()
            val first=checks.request(AutoTrigger.PERIODIC,0)
            val next=checks.request(AutoTrigger.STARTUP,1)
            val run=requireNotNull(checks.begin(first,"same"))
            checks.finish(run,failedIdentity,40_000)
            assertNotNull(checks.begin(next,"same"))
        }
        val prior=AutoCheckCoalescer()
        val run=requireNotNull(prior.begin(prior.request(AutoTrigger.STARTUP,0),"same"))
        prior.finish(run,"same",100)
        val recreated=AutoCheckCoalescer()
        assertNotNull(recreated.begin(recreated.request(AutoTrigger.PERIODIC,101),"same"))
    }
    @Test fun newerFailedRunClearsOlderSuccessfulCoverage() {
        val checks=AutoCheckCoalescer()
        val first=requireNotNull(checks.begin(checks.request(AutoTrigger.STARTUP,0),"same"))
        checks.finish(first,"same",100)

        val newer=requireNotNull(checks.begin(checks.request(AutoTrigger.STARTUP,101),"same"))
        checks.finish(newer,null,200)

        val opposite=checks.request(AutoTrigger.PERIODIC,201)
        assertNotNull(checks.begin(opposite,"same"))
    }
    @Test fun pendingManualOperationPreventsAutomaticCoverageFromReappearing() {
        val checks=AutoCheckCoalescer()
        val automatic=checks.request(AutoTrigger.STARTUP,0)
        val manual=checks.beginManualOperation()
        val first=requireNotNull(checks.begin(automatic,"same"))
        checks.finish(first,"same",100)
        checks.finishManualOperation(manual)

        val opposite=checks.request(AutoTrigger.PERIODIC,101)
        assertNotNull(checks.begin(opposite,"same"))

        val during=AutoCheckCoalescer()
        val running=requireNotNull(during.begin(during.request(AutoTrigger.PERIODIC,0),"same"))
        val intervening=during.beginManualOperation()
        during.finishManualOperation(intervening)
        during.finish(running,"same",100)
        assertNotNull(during.begin(during.request(AutoTrigger.STARTUP,101),"same"))
    }
    @Test fun oldManualFinishCannotClearANewerPendingOperation() {
        val released=mutableListOf<String>()
        val slot=ManualOperationSlot()
        val checks=AutoCheckCoalescer()
        fun accept(label: String): ManualOperationSlot.Operation {
            val gate=checks.beginManualOperation()
            return slot.accept {
                checks.finishManualOperation(gate)
                released.add(label)
            }
        }
        val old=accept("old")
        assertTrue(slot.start(old))
        val newer=accept("new")

        // This is the rejected interleaving: the old worker exits after a new operation is stored.
        slot.finish(old)
        assertEquals(listOf("old"),released)
        assertTrue(slot.cancelPending())
        assertEquals(listOf("old","new"),released)
        assertFalse(slot.start(newer))

        // Worker/cancel cleanup may race or repeat, but each gate is released only once.
        slot.finish(old)
        slot.finish(newer)
        assertFalse(slot.cancelPending())
        assertEquals(listOf("old","new"),released)

        // With both manual gates released, a successful entry can cover one opposite request.
        val automatic=requireNotNull(checks.begin(checks.request(AutoTrigger.STARTUP,0),"same"))
        checks.finish(automatic,"same",100)
        assertNull(checks.begin(checks.request(AutoTrigger.PERIODIC,101),"same"))
    }
    @Test fun overlappingStartedManualOperationsReleaseIndependentlyOnce() {
        var oldReleases=0
        var newReleases=0
        val slot=ManualOperationSlot()
        val old=slot.accept { oldReleases++ }
        assertTrue(slot.start(old))
        val newer=slot.accept { newReleases++ }
        assertTrue(slot.start(newer))

        slot.finish(old)
        slot.finish(old)
        assertEquals(1,oldReleases)
        assertEquals(0,newReleases)
        assertFalse(slot.cancelPending()) // Started work belongs to its worker's finally block.
        slot.finish(newer)
        slot.finish(newer)
        assertEquals(1,newReleases)
    }
    @Test fun startupPayloadCoalescingPreservesOneNewRequestDuringWork() {
        val pending=CoalescedAutoRequests()
        fun request(id: Long)=AutoCheckRequest(id,AutoTrigger.STARTUP,id)
        assertTrue(pending.request(request(1)))
        assertFalse(pending.request(request(2)))
        assertEquals(2L,pending.next()?.id)
        assertFalse(pending.request(request(3)))
        assertEquals(3L,pending.next()?.id)
        assertNull(pending.next())
        assertTrue(pending.request(request(4)))
    }
    @Test fun renamedLabelsRemainSamePackageButNewPackageNeverUpdates() {
        val changed=installed.copy(label="New Label",code=3)
        assertTrue(updateEligible(changed,installed,23))
        assertFalse(updateEligible(changed.copy(pkg="new.pkg"),installed,23))
        assertFalse(updateEligible(changed.copy(signer="BB"),installed,23))
        assertFalse(updateEligible(changed,null,23))
        assertFalse(updateEligible(changed.copy(sdk=ApkSdk(24,35)),installed,23))
        assertFalse(updateEligible(changed.copy(sdk=ApkSdk()),installed,29))
    }
    @Test fun sdkDisplayUsesActualMinAndNeverTargetAsMaximum() {
        assertEquals("Android 6+",ApkSdk(23,35).label)
        assertTrue(ApkSdk(23,35).supports(29))
        assertFalse(ApkSdk(23,35,28).supports(29))
        assertEquals("Android 6〜9",ApkSdk(23,35,28).label)
        assertEquals("Android 要確認",ApkSdk().label)
        assertThrows(IllegalArgumentException::class.java) { ApkSdkReader.parse(ByteArray(8)) }
    }
    @Test fun installedAppsDoNotDependOnStoreDownloadHistory() {
        for (name in listOf("Forge","IP Messenger","Nearby Games")) {
            val asset=ReleaseApk(1,"app.apk",100,null)
            val meta=installed.copy(label=name,code=3)
            val r=Registration("fixture/$name",true,"r",1,"",listOf(StoreRelease(1,"v3","2026",false,listOf(asset))),mapOf(asset.identity() to meta))
            val display=rowFor(r,true,23) { pkg -> assertEquals("pkg",pkg); installed }
            assertTrue(display.name.contains("$name · Android 6+"))
            assertEquals("導入 2 → 最新 2",display.versions); assertEquals("更新候補",display.status)
            assertFalse(display.versions.contains("(2)"))
            assertTrue(rowFor(r,true,23) { throw SecurityException() }.versions.contains("未確認"))
            assertEquals("端末OS非対応",rowFor(r.copy(inspected=mapOf(asset.identity() to meta.copy(sdk=ApkSdk(24,35)))),true,23){installed}.status)
        }
    }
    @Test fun packageAbsenceIsOnlyDefinitiveWhenVisibilityIsAvailable() {
        assertTrue(packageAbsenceKnown(23,false))
        assertTrue(packageAbsenceKnown(29,false))
        assertFalse(packageAbsenceKnown(30,false))
        assertTrue(packageAbsenceKnown(30,true))
        assertTrue(packageAbsenceKnown(35,true))
    }
}
