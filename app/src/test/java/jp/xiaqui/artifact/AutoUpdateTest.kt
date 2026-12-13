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
    private fun row(code: Long, auto: Boolean=true, pending: Boolean=false) = RetainedApk(
        "pkg~$code.apk","pkg",code,"AA",100,code,auto,pending,true,
        normalCandidate=true,replaceableUpdate=true)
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
        val huge=listOf(row(1).copy(bytes=512L*1024*1024),row(2))
        assertEquals(listOf("pkg~1.apk"),retentionPlan(huge,"pkg",100){null})
        assertEquals(emptyList<String>(),retentionPlan(listOf(row(2)),"pkg",100){installed})
    }
    @Test fun unsafeOrUncertainRowsAreNeverGeneralCleanupCandidates() {
        val unsafe=row(1).copy(normalCandidate=false,replaceableUpdate=false)
        assertNull(retentionPlan(listOf(unsafe,row(2).copy(protected=true),row(3).copy(protected=true)),
            "pkg",100){installed})
        assertNull(retentionInstalled(Result.success<ApkInfo?>(null),true))
        assertThrows(SecurityException::class.java) {
            retentionInstalled(Result.success<ApkInfo?>(null),false)
        }
        assertThrows(SecurityException::class.java) {
            retentionInstalled(Result.failure<ApkInfo?>(SecurityException("lookup failed")),true)
        }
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
            row(if(index % 2 == 0) 2L else 1L).copy(name = "release-%02d.apk".format(index),
                pkg = "pkg${(index+1)/2}",
                bytes = 21L * 1024 * 1024, time = 2, protected = index == 1)
        }.reversed()
        assertEquals(listOf("release-03.apk"), retentionPlan(rows, "next", 100) { null })
        assertEquals(listOf("release-03.apk", "release-05.apk", "release-07.apk"),
            retentionPlan(rows, "next", 60L * 1024 * 1024) { null })
    }

    @Test fun higherVerifiedUpdateReplacesOnlyOlderSafeGeneration() {
        val local=installed.copy(code=21)
        val rows=listOf(
            row(21).copy(valid=true,normalCandidate=true,replaceableUpdate=true),
            row(22,pending=true).copy(normalCandidate=true,replaceableUpdate=true),
            row(23,pending=true).copy(normalCandidate=true,replaceableUpdate=true)
        )
        val incoming=IncomingUpdate("pkg",24,"AA",valid=true)
        assertEquals(listOf("pkg~22.apk"),retentionPlan(rows,"pkg",100,incoming){local})
        assertNull(retentionPlan(rows,"pkg",100,incoming.copy(code=23)){local})
        assertNull(retentionPlan(rows,"pkg",100,incoming.copy(code=22)){local})
        assertNull(retentionPlan(rows,"pkg",100,incoming.copy(valid=false)){local})
        assertNull(retentionPlan(rows,"pkg",100,incoming.copy(signer="BB")){local})
        assertEquals(listOf("pkg~21.apk"),retentionPlan(rows,"pkg",100,incoming){null})
        assertEquals(listOf("pkg~21.apk"),retentionPlan(rows,"pkg",100,incoming.copy(code=20)){null})
        assertNull(retentionPlan(rows,"pkg",100,incoming){throw SecurityException()})
    }

    @Test fun ambiguousOrUnsafeUpdatesRemainProtected() {
        val local=installed.copy(code=21)
        val recovery=row(21).copy(valid=true,normalCandidate=true,replaceableUpdate=true)
        val duplicateA=row(22,pending=true).copy(name="a.apk",normalCandidate=true,replaceableUpdate=true)
        val duplicateB=row(22,pending=true).copy(name="b.apk",normalCandidate=true,replaceableUpdate=true)
        val newest=row(23,pending=true).copy(name="newest.apk",normalCandidate=true,replaceableUpdate=true)
        assertNull(retentionPlan(listOf(recovery,duplicateA,duplicateB,newest),"pkg",100,
            IncomingUpdate("pkg",24,"AA",true)){local})
        assertNull(retentionPlan(listOf(recovery,duplicateA.copy(replaceableUpdate=false),
            newest.copy(replaceableUpdate=false)),"pkg",100,
            IncomingUpdate("pkg",24,"AA",true)){local})
        assertNull(retentionPlan(listOf(recovery,duplicateA.copy(reacquirable=false),
            newest.copy(reacquirable=false)),"pkg",100,
            IncomingUpdate("pkg",24,"AA",true)){local})
        val unsafeUpper=newest.copy(code=25,name="unsafe-upper.apk",replaceableUpdate=false)
        assertNull(retentionPlan(listOf(recovery,duplicateA,unsafeUpper),"pkg",100,
            IncomingUpdate("pkg",24,"AA",true)){local})

        val lower=row(20).copy(name="lower.apk")
        val unsafeSibling=duplicateB.copy(name="unsafe-sibling.apk",protected=true,
            normalCandidate=false,replaceableUpdate=false)
        assertNull(retentionPlan(listOf(lower,duplicateA.copy(protected=false),unsafeSibling,
            newest.copy(protected=false)),"pkg",100,IncomingUpdate("pkg",24,"AA",true)){null})
    }

    @Test fun uninstalledManualAndAutomaticReleasesKeepTheirHighestCode() {
        fun saved(code: Long, protected: Boolean) = row(code,pending=protected).copy(
            normalCandidate=true,replaceableUpdate=true)
        val manual=listOf(saved(21,false),saved(22,false),saved(23,false))
        assertEquals(listOf("pkg~21.apk"),retentionPlan(manual,"pkg",100,
            IncomingUpdate("pkg",20,"AA",true)){null})
        assertNull(retentionPlan(manual,"pkg",100,IncomingUpdate("pkg",23,"AA",true)){null})
        val automatic=listOf(saved(21,true),saved(22,true),saved(23,true))
        assertNull(retentionPlan(automatic,"pkg",100,IncomingUpdate("pkg",23,"AA",true)){null})
        assertEquals(listOf("pkg~21.apk"),retentionPlan(automatic,"pkg",100,
            IncomingUpdate("pkg",24,"AA",true)){null})

        val duplicateA=saved(22,false).copy(name="manual-22-a.apk")
        val duplicateB=saved(22,false).copy(name="manual-22-b.apk")
        val newer=saved(23,false).copy(name="manual-23.apk")
        val older=saved(21,false).copy(name="manual-21.apk")
        assertNull(retentionPlan(listOf(older,duplicateA,duplicateB,newer),"pkg",100,
            IncomingUpdate("pkg",24,"AA",true)){null})
    }

    @Test fun versionCodeWinsWhenVersionNameGoesBackwards() {
        val bubble=installed.copy(version="0.4.7",code=24)
        val previous=installed.copy(version="0.5.1",code=23)
        assertTrue(updateEligible(bubble,previous,23))
        assertEquals(listOf("pkg~21.apk"),retentionPlan(listOf(
            row(21),row(22),row(23)),"pkg",100,IncomingUpdate("pkg",24,"AA",true)){previous})
        val ready=newestReady(listOf(java.io.File("bubble-23.apk") to previous,
            java.io.File("bubble-24.apk") to bubble))
        assertEquals(24,ready.single().second.code)
        assertEquals("0.4.7",ready.single().second.version)
    }

    @Test fun distinctSameCodeAndSignerMismatchNeverMakeCleanupSpace() {
        val manual=listOf(row(21),row(22),row(23))
        assertNull(retentionPlan(listOf(row(23)),"pkg",100,IncomingUpdate("pkg",23,"AA",true)){null})
        assertNull(retentionPlan(manual,"pkg",100,IncomingUpdate("pkg",23,"AA",true)){null})
        assertNull(retentionPlan(manual,"pkg",100,IncomingUpdate("pkg",24,"BB",true)){
            installed.copy(code=20)
        })
        val global=(1..24).map { index -> row(1).copy(name="other-$index.apk",pkg="other-$index") }
        assertNull(retentionPlan(global,"pkg",100,IncomingUpdate("pkg",24,"BB",true)) { requested ->
            if (requested=="pkg") installed.copy(code=20) else null
        })
        assertNull(retentionPlan(global,"pkg",100,IncomingUpdate("pkg",24,"AA",true)) { requested ->
            if (requested=="pkg") throw SecurityException("lookup failed") else null
        })

        val otherSigner=row(23).copy(name="bb-23.apk",signer="BB")
        assertEquals(listOf("bb-23.apk"),retentionPlan(listOf(row(21),row(22),otherSigner),
            "pkg",100,IncomingUpdate("pkg",24,"BB",true)){null})
    }

    @Test fun retentionFailureNeverDiscardsBothOldAndNewCandidates() {
        var discarded=false
        assertThrows(ImportFailure::class.java) {
            completeRetention(listOf("old"),{ throw ImportFailure("failed") },{ discarded=true })
        }
        assertTrue(discarded)

        val removed=mutableListOf<String>()
        discarded=false
        val failure=assertThrows(ImportFailure::class.java) {
            completeRetention(listOf("old-1","old-2"),{ name ->
                if(name=="old-2") throw ImportFailure("failed")
                removed+=name
            },{ discarded=true })
        }
        assertEquals(listOf("old-1"),removed)
        assertFalse(discarded)
        assertTrue(failure.message!!.contains("新しいAPK"))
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

    @Test fun startupCheckRunsOnlyAtTheFirstScreenDisplayInAProcess() {
        val gate=FirstScreenGate()
        assertTrue(gate.firstDisplay())
        // Return, internal navigation, redraw, and configuration recreation share this process gate.
        repeat(4) { assertFalse(gate.firstDisplay()) }
        // A process recreated by Android has a new gate and therefore one new startup check.
        assertTrue(FirstScreenGate().firstDisplay())
    }

    @Test fun periodicDeadlineUsesTheLastActualFinishAndExactBoundary() {
        val hour=60L*60L*1000L
        val at1400=14L*hour
        assertEquals(hour,periodicPlan(at1400,at1400,0).delay)
        assertEquals(20L*60L*1000L,periodicPlan(at1400+40L*60L*1000L,at1400,0).delay)
        assertFalse(periodicPlan(at1400+hour-1,at1400,0).due)
        assertTrue(periodicPlan(at1400+hour,at1400,0).due)
    }

    @Test fun manualFinishMovesTheExampleDeadlineFrom1500To1540() {
        val minute=60_000L
        val at1400=14L*60L*minute
        val at1440=at1400+40L*minute
        assertEquals(at1400+60L*minute,periodicPlan(at1400,at1400,0).deadline)
        assertEquals(at1440+60L*minute,periodicPlan(at1440,at1440,0).deadline)
    }

    @Test fun periodicPlanSurvivesRestartAndHandlesWallClockChanges() {
        val hour=3_600_000L
        assertEquals(30L*60_000L,periodicPlan(10L*hour+30L*60_000L,10L*hour,0).delay)
        assertTrue(periodicPlan(12L*hour,10L*hour,0).due) // clock moved forward
        val backwards=periodicPlan(9L*hour,10L*hour,0)
        assertEquals(9L*hour,backwards.base)
        assertEquals(hour,backwards.delay)
        val noHistory=periodicPlan(5L*hour,0,0)
        assertEquals(5L*hour,noHistory.base)
        assertEquals(hour,noHistory.delay)
    }

    @Test fun abnormalPriorProcessBecomesAnInterruptedFinishBaseline() {
        assertEquals(12_345L,recoveredCheckFinish("old-process","new-process",12_345L))
        assertNull(recoveredCheckFinish("same-process","same-process",12_345L))
        assertNull(recoveredCheckFinish(null,"new-process",12_345L))
    }

    @Test fun apkOnlyManualPathDoesNotOwnAnActualCheckMarker() {
        assertTrue(tracksAutomaticCheck(AutoTrigger.STARTUP))
        assertTrue(tracksAutomaticCheck(AutoTrigger.PERIODIC))
        assertFalse(tracksAutomaticCheck(AutoTrigger.MANUAL))
    }

    @Test fun aBusyPeriodicJobGetsABoundedRetryWithoutMovingTheDeadline() {
        val now=1_000_000L
        assertEquals(RetryPlan(0,0),periodicRetryPlan(now,now-1))
        assertEquals(RetryPlan(now+60_000L,60_000L),periodicRetryPlan(now,now+60_000L))
        assertEquals(RetryPlan(now+900_000L,900_000L),periodicRetryPlan(now,Long.MAX_VALUE))
    }

    @Test fun onlyTheCurrentPeriodicJobCallbackCanReleaseOwnership() {
        val jobs=PeriodicJobOwnership()
        val old=jobs.acquire()
        val current=jobs.acquire()
        assertTrue(jobs.active())
        assertFalse(jobs.release(old)) // delayed stop/destroy callback from the old Job
        assertTrue(jobs.active())
        assertTrue(jobs.release(current))
        assertFalse(jobs.active())
        assertFalse(jobs.release(current)) // duplicate completion is harmless
    }

    @Test fun stoppingAnOldSameIdRunCannotRemoveTheNewRun() {
        val registry=JobRunRegistry<ScheduledJobRunKey,String>()
        val oldStart=ScheduledJobRunKey(42042,1)
        val newStart=ScheduledJobRunKey(42042,2)

        registry.put(oldStart,"old")
        registry.put(newStart,"new")

        // onStopJob receives a fresh Binder copy, but its persisted generation is stable.
        assertEquals("old",registry.remove(ScheduledJobRunKey(42042,1)))
        assertEquals("new",registry.remove(ScheduledJobRunKey(42042,2)))
    }

    @Test fun oldManualFinishCannotClearANewerPendingOperation() {
        val released=mutableListOf<String>()
        val slot=ManualOperationSlot()
        fun accept(label: String): ManualOperationSlot.Operation {
            return slot.accept { released.add(label) }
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
