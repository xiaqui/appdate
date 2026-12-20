package jp.xiaqui.artifact

import android.app.Activity
import android.content.Context

import android.app.job.JobScheduler
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AutoUpdateFlowTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun legacyBatchSummaryIsMarkedPreviousAndInterruptedRunKeepsIt() {
        val prefs=context.getSharedPreferences("batch-result",android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().putString("summary","成功 7（更新 1・同一 3）／失敗 1").commit()
        try {
            val results=BatchResults(context)
            assertTrue(results.display()!!.startsWith("前回の確認結果"))
            val order=listOf("z/first","a/second")
            val run=results.begin(CheckMethod.STARTUP,7,order)
            assertEquals(order,results.runningOrder())
            run.record(StoreRow("demo","","","同一版"))
            run.fail(InterruptedException())
            assertNull(results.runningOrder())
            val current=results.display()!!
            assertTrue(current.contains("自動確認（起動時） · 未完了"))
            assertTrue(current.contains("前回の確認結果"))
            assertTrue(current.contains("更新 1・同一 3"))
            val retry=results.begin(CheckMethod.STARTUP,7)
            retry.fail(InterruptedException())
            val repeated=results.display()!!
            assertEquals(1,Regex("更新 1・同一 3").findAll(repeated).count())
            assertTrue(repeated.length < current.length + 100)
        } finally { prefs.edit().clear().commit() }
    }
    @Test fun runningBatchFromDeadProcessRecoversAsInterrupted() {
        val prefs=context.getSharedPreferences("batch-result",android.content.Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putInt("schema",2)
            .putString("phase",CheckPhase.RUNNING.name)
            .putString("method",CheckMethod.MANUAL.name)
            .putString("process","dead-process")
            .putString("order","a/first\nb/second")
            .putInt("total",7).putInt("checked",3).putInt("ok",2)
            .putInt("updates",1).putInt("same",1).putInt("failed",1)
            .putString("last-complete","手動確認 · 完了 · previous")
            .putString("summary","手動確認 · 確認中 3/7").commit()
        try {
            val display=BatchResults(context).display()!!
            assertTrue(display.contains("手動確認 · 未完了"))
            assertTrue(display.contains("成功 2（更新 1・同一 1）／失敗 1"))
            assertTrue(display.contains("プロセス終了により中断"))
            assertTrue(display.contains("前回の確認結果 · 手動確認 · 完了 · previous"))
            assertEquals(CheckPhase.INTERRUPTED.name,prefs.getString("phase",null))
            assertFalse(prefs.contains("process"))
            assertFalse(prefs.contains("order"))
        } finally { prefs.edit().clear().commit() }
    }
    @Test fun archiveSdkAndActualInstalledVersionOnOldAndNewAndroid() {
        val file=File(context.applicationInfo.sourceDir)
        val archive=Installation.describe(context,file)
        val installed=Installation.installed(context,context.packageName)!!
        assertEquals(23,archive.sdk.min); assertEquals(35,archive.sdk.target); assertEquals(0,archive.sdk.max)
        assertEquals(installed.pkg,archive.pkg); assertEquals(installed.code,archive.code)
        assertEquals(installed.signer,archive.signer)
    }
    @Test fun packageVisibilityDistinguishesInstalledAbsentAndUnknownOnNewAndroid() {
        assertTrue("AppDate needs complete package visibility for update comparison", Installation.absenceKnown(context))
        assertNotNull(Installation.installed(context,context.packageName))
        val missing="jp.xiaqui.fixture.definitely.not.installed"
        assertNull(Installation.installed(context,missing))
        val asset=ReleaseApk(990,"missing.apk",1,null)
        val remote=Installation.describe(context,File(context.applicationInfo.sourceDir)).copy(pkg=missing,label="Missing fixture")
        val registration=Registration("fixture/missing",true,"",1,"",
            listOf(StoreRelease(1,"v","2026",false,listOf(asset))),mapOf(asset.identity() to remote))
        val row=rowFor(registration,Installation.absenceKnown(context),android.os.Build.VERSION.SDK_INT) {
            Installation.installed(context,it)
        }
        assertTrue(row.versions.startsWith("未導入 →"))
        assertEquals("未導入",row.status)
    }
    @Test fun savedGitHubReleaseNotesUseTheRealLedgerOriginAndOnlyOneMetadataRequest() {
        val catalog = Catalog(context)
        val shelf = SavedShelf(context)
        val integrity = ReleaseIntegrity(context)
        val requests = mutableListOf<String>()
        val api = GitHubReleases(SessionAuth()) { url -> object : HttpURLConnection(url) {
            override fun getResponseCode() = 200
            override fun getInputStream(): java.io.InputStream {
                requests.add(url.path)
                val release = """{"id":81,"tag_name":"v1","body":"notes","assets":[{"id":91,"name":"app.apk","size":42}]}"""
                return (if (url.path.endsWith("/releases")) "[$release]" else release).byteInputStream()
            }
            override fun disconnect() {}
            override fun connect() {}
            override fun usingProxy() = false
        } }
        val service = StoreService(context, catalog, api)
        val prefs = context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE)
        shelf.dir.mkdirs()
        for (repositoryId in listOf(0L, 701L)) {
            val repo = "notes-fixture/app-$repositoryId"
            val row = catalog.register(null, repo, false, repositoryId)
            val source = catalog.sources(row).single()
            val asset = ReleaseApk(91, "app.apk", 42, null, releaseId = 81)
            val file = File.createTempFile("notes-fixture-", ".apk", shelf.dir)
            fun record(candidate: ReleaseApk, vararg proofs: ReleaseBinding) {
                val data = JSONObject().put("repo", repo).put("tag", "v1").put("asset", candidate.identity())
                    .put("bindings", JSONArray(proofs.map { it.json() }))
                assertTrue(prefs.edit().putString(file.name, data.toString()).commit())
            }
            try {
                val binding = ReleaseBinding(integrity.sourceKey(source), asset.releaseId, asset.id, asset.name, null)
                val other = binding.copy(source = "forgejo|https://example.test|11")
                record(asset, other, binding)
                requests.clear()
                assertEquals("notes", service.savedReleaseNotes(file))
                assertEquals(listOf("/repos/$repo/releases/81"), requests)
                record(asset.copy(sourceKey = source.key), binding)
                requests.clear()
                assertEquals("notes", service.savedReleaseNotes(file))
                assertEquals(1, requests.size)
                record(asset, other)
                requests.clear()
                assertNull(service.savedReleaseNotes(file))
                assertTrue(requests.isEmpty())
                record(asset, binding, binding)
                assertNull(service.savedReleaseNotes(file))
                assertTrue(requests.isEmpty())
                record(asset, binding)
                val browsed = service.browseHistory(catalog.get(repo)!!).releases.single()
                assertEquals(listOf("/repos/$repo/releases"), requests)
                val browsedAsset = browsed.assets.single()
                val viewedTarget = requireNotNull(service.savedNotesTarget(file))
                service.rememberViewedNote(file, browsed.copy(tag = "wrong"), browsedAsset)
                service.rememberViewedNote(file, browsed, browsedAsset.copy(id = 92))
                service.rememberViewedNote(file, browsed.copy(viewedNoteContext = "expired"), browsedAsset)
                assertNull(releaseNoteRequests.value(viewedTarget.key))
                service.rememberViewedNote(file, browsed, browsedAsset)
                assertEquals("notes", service.savedReleaseNotes(file))
                assertEquals(listOf("/repos/$repo/releases"), requests)
                requests.clear()
                service.refresh(catalog.get(repo)!!, inspectApks = false)
                assertEquals(listOf("/repos/$repo/releases"), requests)
                val latest = requireNotNull(service.latestNotesTarget(catalog.get(repo)!!))
                val savedTarget = requireNotNull(service.savedNotesTarget(file))
                assertEquals(latest.key, savedTarget.key)
                assertEquals(NoteResult.Available(ReleaseNoteText("notes")), releaseNoteRequests.value(latest.key))
                assertEquals("notes", service.savedReleaseNotes(file))
                assertEquals(1, requests.size)
                catalog.remove(repo)
                assertNull(service.savedNotesTarget(file))
                assertEquals(NoteResult.Failed, service.loadReleaseNote(latest))
                assertEquals(1, requests.size)
            } finally {
                shelf.delete(file)
                catalog.remove(repo)
            }
        }
    }

    @Test fun installedAppDateAcceptanceRequiresUniqueBinaryAndReleaseProof() {
        val catalog = Catalog(context)
        val shelf = SavedShelf(context)
        val repo = "notes-fixture/installed-appdate"
        val prefs = context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE)
        val registration = catalog.register(null, repo, false)
        val installed = requireNotNull(Installation.installed(context, context.packageName))
        val archive = File(context.applicationInfo.sourceDir)
        val digest = sha256File(archive)
        val source = ReleaseIntegrity(context).github(repo)
        val a = ReleaseApk(271, "version-a.apk", archive.length(), null, releaseId = 31)
        val b = ReleaseApk(272, "version-b.apk", archive.length(), "a".repeat(64), releaseId = 32)
        val aRelease = StoreRelease(31, "tag-a", "2026", false, listOf(a))
        val bRelease = StoreRelease(32, "tag-b", "2026", false, listOf(b))
        val aProof = ReleaseBinding(source, a.releaseId, a.id, a.name, null)
        val bProof = ReleaseBinding(source, b.releaseId, b.id, b.name, null)
        var requests = 0
        val service = StoreService(context, catalog, GitHubReleases(SessionAuth()) {
            requests++
            error("Installed acceptance must not request network metadata")
        })
        shelf.dir.mkdirs()
        val savedA = File.createTempFile("installed-a-", ".apk", shelf.dir)
        val ambiguous = File.createTempFile("installed-conflict-", ".apk", shelf.dir)
        fun record(file: File, asset: ReleaseApk, tag: String, proof: ReleaseBinding, signer: String = installed.signer) {
            archive.copyTo(file, overwrite = true)
            val row = JSONObject().put("repo", repo).put("tag", tag).put("asset", asset.identity())
                .put("package", installed.pkg).put("versionCode", installed.code).put("signer", signer)
                .put("sha256", digest).put("bindings", JSONArray(listOf(proof.json())))
            assertTrue(prefs.edit().putString(file.name, row.toString()).commit())
        }
        try {
            catalog.update(registration) { it.copy(history = listOf(bRelease), inspected = mapOf(b.identity() to installed)) }
            fun result() = service.installedAppDateAcceptance(requireNotNull(catalog.get(repo)), installed)

            assertEquals(InstalledAcceptance.Unconfirmed, result())
            record(savedA, a, aRelease.tag, aProof, signer = "wrong")
            assertEquals(InstalledAcceptance.Unconfirmed, result())
            record(savedA, a, aRelease.tag, aProof)
            val separate = result() as InstalledAcceptance.Saved
            assertEquals(savedA, separate.file)
            assertEquals("tag-a", separate.target.tag)
            assertEquals("tag-b", service.latestNotesTarget(requireNotNull(catalog.get(repo)))?.tag)
            assertEquals("tag-a", service.savedNotesTarget(savedA)?.tag)

            record(ambiguous, b, "", bProof)
            assertEquals(separate, result())
            record(ambiguous, b, bRelease.tag, bProof)
            ambiguous.writeText("damaged APK")
            assertEquals(separate, result())
            // Another verified Release for the same installed bytes makes the origin ambiguous.
            record(ambiguous, b, bRelease.tag, bProof)
            assertEquals(InstalledAcceptance.Unconfirmed, result())
            shelf.delete(ambiguous)
            catalog.update(requireNotNull(catalog.get(repo))) {
                it.copy(history = listOf(aRelease), inspected = mapOf(a.identity() to installed))
            }
            assertEquals(InstalledAcceptance.Current, result())
            assertEquals(0, requests)
        } finally {
            shelf.delete(savedA)
            if (ambiguous.exists()) shelf.delete(ambiguous)
            catalog.remove(repo)
        }
    }

    @Test fun metadataRefreshAndInspectionShareOneTransferWithSave() {
        val settings = AutoSettings(context)
        val previousDownload = settings.downloadEnabled
        val cat=Catalog(context); val repo="update-fixture/app"; cat.remove(repo)
        val source=File(context.applicationInfo.sourceDir)
        val info=Installation.describe(context,source)
        var downloads=0
        var metadataRequests=0
        var version=1
        var turnOffDuringTransfer = false
        var readsAfterTurnOff = 0
        val asset=ReleaseApk(778,"test.apk",source.length(),null)
        val api=GitHubReleases(SessionAuth()) { url -> object : HttpURLConnection(url) {
            override fun getResponseCode()=200
            override fun getInputStream(): java.io.InputStream {
                if (url.path.contains("/assets/")) {
                    downloads++
                    if (!turnOffDuringTransfer) return source.inputStream()
                    return object : java.io.FilterInputStream(source.inputStream()) {
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (settings.downloadEnabled) settings.downloadEnabled = false
                            else readsAfterTurnOff++
                            return super.read(b, off, len.coerceAtMost(32))
                        }
                    }
                }
                metadataRequests++
                return """[{"id":$version,"tag_name":"fixture-$version","published_at":"2026-01-01T00:00:00Z","assets":[{"id":${776+version},"name":"test.apk","size":${source.length()}}]}]""".byteInputStream()
            }
            override fun disconnect() {}
            override fun connect() {}
            override fun usingProxy()=false
        } }
        val service=StoreService(context,cat,api) { info.copy(code=info.code-1) }
        var saved: File?=null
        try {
            val r=cat.register(null,repo,true)
            val wifi = { classifyNetwork(true, true, false, false, true, allowVpnWifi = true) { true } }
            settings.downloadEnabled = true
            AutoUpdates.checkAndSave(context, service, r, network = {
                classifyNetwork(true, true, false, false, true, allowVpnWifi = false) { true }
            }) {}
            assertEquals(0, downloads)
            settings.downloadEnabled = false
            AutoUpdates.checkAndSave(context, service, cat.get(repo)!!, network = wifi) {}
            assertEquals(1, downloads)
            assertEquals(info, cat.get(repo)!!.inspected.values.single())
            assertNull(service.saved(cat.get(repo)!!, cat.get(repo)!!.visible.single().assets.single()))
            version = 2
            settings.downloadEnabled = true
            turnOffDuringTransfer = true
            val stopped = AutoUpdates.checkAndSave(context, service, cat.get(repo)!!, network = wifi) {}
            assertFalse(settings.downloadEnabled)
            assertEquals(0, readsAfterTurnOff)
            assertTrue(stopped.outcome.contains("自動取得を停止"))
            assertNull(SavedShelf(context).verified(repo, asset))
            turnOffDuringTransfer = false
            settings.downloadEnabled = true
            val result = AutoUpdates.checkAndSave(context, service, cat.get(repo)!!, network = wifi) {}
            assertEquals("fixture-2", cat.get(repo)!!.visible.single().tag)
            assertEquals("取得成功", result.outcome)
            assertEquals(3, downloads)
            service.refreshOnNetwork(cat.get(repo)!!, network = wifi)
            assertEquals(5, metadataRequests)
            assertEquals(3, downloads)
            saved=SavedShelf(context).verified(repo,asset)
            assertNotNull(saved)
            assertEquals("保存済み",service.prepareUpdate(cat.get(repo)!!){fail("must use saved APK offline")})
            assertEquals(3,downloads)
            assertEquals(info,cat.get(repo)!!.inspected[asset.identity()])
            assertTrue(SavedShelf(context).describe(saved!!).contains("インストール待ち"))
            SavedShelf(context).pin(saved!!)
            assertFalse(SavedShelf(context).describe(saved!!).contains("自動取得"))
        } finally {
            settings.downloadEnabled = previousDownload
            saved?.let { SavedShelf(context).delete(it) }
            cat.remove(repo)
        }
    }
    @Test fun blockedTransferLeavesNoCompletedFile() {
        val cat=Catalog(context); val repo="update-fixture/interrupted"; cat.remove(repo)
        val source=File(context.applicationInfo.sourceDir)
        val info=Installation.describe(context,source)
        val a=ReleaseApk(778,"test.apk",source.length(),null)
        val api=GitHubReleases(SessionAuth()) { url -> object : HttpURLConnection(url) {
            override fun getResponseCode()=200
            override fun getInputStream()=source.inputStream()
            override fun disconnect() {}
            override fun connect() {}
            override fun usingProxy()=false
        } }
        try {
            val r=cat.register(null,repo,true)
            cat.update(r) { it.copy(history=listOf(StoreRelease(1,"t","2026",false,listOf(a)))) }
            var guards=0
            try {
                StoreService(context,cat,api){info.copy(code=info.code-1)}.prepareUpdate(cat.get(repo)!!) {
                    if(++guards>4) throw ImportFailure("fixture network switch")
                }; fail("Expected policy abort")
            } catch (_: ImportFailure) {}
            assertNull(SavedShelf(context).candidate(repo,a))
            assertTrue(File(context.cacheDir,"store-imports").listFiles().orEmpty().isEmpty())
        } finally { cat.remove(repo) }
    }
    @Test fun automaticInspectionGuardStopsTransferAndLeavesNoMetadata() {
        val cat=Catalog(context); val repo="update-fixture/inspection-policy"; cat.remove(repo)
        val source=File(context.applicationInfo.sourceDir)
        val asset=ReleaseApk(781,"inspect.apk",source.length(),null)
        val api=GitHubReleases(SessionAuth()) { url -> object : HttpURLConnection(url) {
            override fun getResponseCode()=200
            override fun getInputStream(): java.io.InputStream {
                if(url.path.endsWith("/assets/781")) return source.inputStream()
                return """[{"id":1,"tag_name":"fixture","published_at":"2026-01-01T00:00:00Z","assets":[{"id":781,"name":"inspect.apk","size":${source.length()}}]}]""".byteInputStream()
            }
            override fun disconnect() {}
            override fun connect() {}
            override fun usingProxy()=false
        } }
        try {
            cat.register(null,repo,true)
            val service = StoreService(context,cat,api)
            for (disableSetting in listOf(false, true)) {
                var guards = 0
                service.refreshOnNetwork(cat.get(repo)!!, network = {
                    val stillAllowed = ++guards <= 3
                    classifyNetwork(true, true, false, false, true, allowVpnWifi = !disableSetting || stillAllowed) {
                        disableSetting || stillAllowed
                    }
                })
                val saved = cat.get(repo)!!
                assertTrue(guards > 3)
                assertFalse(saved.inspected.containsKey(asset.identity()))
                assertTrue(saved.error.contains("既定の通信経路がWi-Fiか確認できません"))
                assertTrue(File(context.cacheDir,"store-imports").listFiles().orEmpty().isEmpty())
            }
        } finally { cat.remove(repo) }
    }
    @Test fun metadataOnlyDetectionDoesNotEnterManualDownload() {
        val cat=Catalog(context); val repo="update-fixture/manual-uninspected"; cat.remove(repo)
        val source=File(context.applicationInfo.sourceDir)
        val asset=ReleaseApk(780,"manual.apk",source.length(),null)
        try {
            val r=cat.register(null,repo,true)
            cat.update(r) { it.copy(history=listOf(StoreRelease(1,"v-next","2026",false,listOf(asset))),fetched=1,checked=1) }
            assertEquals("APK要確認",rowFor(cat.get(repo)!!,true,android.os.Build.VERSION.SDK_INT){null}.status)
            assertFalse(AutoUpdates.manualCandidates(context).any { it.repo==repo })
        } finally { cat.remove(repo) }
    }
    @Test fun bulkApprovalStopsBeforeTransferWhenInstalledVersionOrAssetChanges() {
        val catalog = Catalog(context)
        val repo = "update-fixture/approval"
        val apk = File(context.applicationInfo.sourceDir)
        val info = Installation.describe(context, apk)
        var local = info.copy(code = info.code - 1)
        val asset = ReleaseApk(784, "app.apk", apk.length(), null, releaseId = 45)
        val release = StoreRelease(45, "current", "2026", false, listOf(asset))
        val reg = catalog.register(null, repo, true)
        val api = GitHubReleases(SessionAuth()) { throw AssertionError("Candidate checks must not transfer APKs") }
        val service = StoreService(context, catalog, api) { local }
        try {
            catalog.update(reg) { it.copy(fetched = 1, history = listOf(release),
                inspected = mapOf(asset.identity() to info)) }
            val approved = service.manualCandidates().single { it.repo == repo }
            local = local.copy(code = local.code - 1)
            assertTrue(service.prepareUpdate(catalog.get(repo)!!, approval = approved) { fail("no download") }.startsWith("保留"))
            local = approved.installed
            catalog.update(reg) { it.copy(history = listOf(release.copy(assets = listOf(asset.copy(name = "replacement.apk"))))) }
            assertTrue(service.prepareUpdate(catalog.get(repo)!!, approval = approved) { fail("no download") }.startsWith("保留"))
            catalog.update(reg) { it.copy(history = listOf(release)) }
            var transfers = 0
            var reads = 0
            val transferring = GitHubReleases(SessionAuth()) { url -> object : HttpURLConnection(url) {
                override fun getResponseCode() = 200
                override fun getInputStream(): java.io.InputStream {
                    transfers++
                    local = approved.installed.copy(code = approved.installed.code - 1)
                    return object : java.io.FilterInputStream(apk.inputStream()) {
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            reads++
                            return super.read(b, off, len)
                        }
                    }
                }
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun connect() {}
            } }
            val saving = StoreService(context, catalog, transferring) { local }
            assertTrue(saving.prepareUpdate(catalog.get(repo)!!, approval = approved) {}.startsWith("保留"))
            assertEquals(1, transfers)
            assertEquals(0, reads)
            assertNull(saving.saved(catalog.get(repo)!!, asset))
        } finally { catalog.remove(repo) }
    }

    @Test fun notificationTapOpensConfirmationAndBootRestoresEligibility() {
        val inst=InstrumentationRegistry.getInstrumentation()
        if (android.os.Build.VERSION.SDK_INT >= 33)
            inst.uiAutomation.grantRuntimePermission(context.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        AutoSettings(context).apply { startupEnabled=false; periodicEnabled=false }
        // This fixture is intentionally not attached to a Catalog registration.  Drain lifecycle
        // reconciliation before creating it; an older queued reconcile would correctly filter the
        // fixture out and cancel its notification, racing this direct publishReady contract test.
        context.getSystemService(JobScheduler::class.java).cancel(42044)
        inst.waitForIdleSync()
        AutoUpdates.submitReconcile(context) {}.get(10,TimeUnit.SECONDS)
        inst.waitForIdleSync()
        val shelf=SavedShelf(context)
        val source=File(context.applicationInfo.sourceDir)
        val info=Installation.describe(context,source)
        val staged=File.createTempFile("notify-",".apk",context.cacheDir)
        source.copyTo(staged,overwrite=true)
        val file=shelf.save(staged,"notice.apk",info,"fixture",automatic=true)
        val manager=context.getSystemService(android.app.NotificationManager::class.java)
        val monitor=inst.addMonitor(SavedActivity::class.java.name,null,false)
        val lifecycle = ActivityLifecycleMonitorRegistry.getInstance()
        val destroyed = CountDownLatch(1)
        var opened: Activity? = null
        val callback = ActivityLifecycleCallback { activity, stage ->
            if (activity === opened && stage == Stage.DESTROYED) destroyed.countDown()
        }
        fun closeConfirmation(activity: Activity) {
            inst.runOnMainSync {
                opened = activity
                if (activity.isDestroyed) destroyed.countDown() else activity.finish()
            }
            assertTrue("Confirmation Activity must release its saved APK before cleanup",
                destroyed.await(5, TimeUnit.SECONDS))
        }
        inst.runOnMainSync { lifecycle.addLifecycleCallback(callback) }
        try {
            AutoSettings(context).prefs.edit().remove("notified").commit()
            AutoUpdates.publishReady(context,listOf(file to info))
            // NotificationManager posts asynchronously on some API 29 emulator runs.  Wait for
            // the requested ID instead of racing the system service immediately after notify().
            val deadline=android.os.SystemClock.uptimeMillis()+5_000
            var posted: android.service.notification.StatusBarNotification?=null
            while(posted==null && android.os.SystemClock.uptimeMillis()<deadline) {
                posted=manager.activeNotifications.firstOrNull { it.id==42043 }
                if(posted==null) android.os.SystemClock.sleep(50)
            }
            val notification=requireNotNull(posted) { "Ready notification was not posted within 5 seconds" }.notification
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val options=android.app.ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                notification.contentIntent.send(context,0,null,null,null,null,options.toBundle())
            } else notification.contentIntent.send()
            val activity = requireNotNull(inst.waitForMonitorWithTimeout(monitor, 5000)) {
                "Notification must open confirmation Activity"
            }
            closeConfirmation(activity)
            assertTrue("Opening a notification must not permanently pin an auto download",shelf.describe(file).contains("自動取得"))
            val multiple=AutoUpdates.notificationIntent(context,listOf(file to info,file to info.copy(pkg="other")))
            assertEquals(StoreActivity::class.java.name,multiple.component!!.className)
            assertTrue(multiple.getBooleanExtra("shelf",false))
            AutoSettings(context).prefs.edit().putString("notified","old-boot").commit()
            UpdateEvents().onReceive(context,android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED))
            assertNotEquals("old-boot",AutoSettings(context).prefs.getString("notified",null))
        } finally {
            try {
                (opened ?: monitor.lastActivity)?.let(::closeConfirmation)
                shelf.delete(file)
            } finally {
                inst.runOnMainSync { lifecycle.removeLifecycleCallback(callback) }
                inst.removeMonitor(monitor)
                manager.cancel(42043)
            }
        }
    }
    @Test fun sdkUnknownDoesNotRepeatDownloadAndCorruptSavedFileRemainsRetryable() {
        AutoSettings(context).apply { startupEnabled=false; periodicEnabled=false }
        val cat=Catalog(context); val repo="update-fixture/unknown"; cat.remove(repo)
        val info=Installation.describe(context,File(context.applicationInfo.sourceDir))
        val a=ReleaseApk(779,"x.apk",File(context.applicationInfo.sourceDir).length(),null)
        var saved: File?=null
        try {
            val r=cat.register(null,repo,true)
            cat.update(r) { it.copy(fetched = 1, history=listOf(StoreRelease(1,"t","2026",false,listOf(a))),
                inspected=mapOf(a.identity() to info.copy(code=info.code+1,sdk=ApkSdk(),sdkChecked=true))) }
            val api=GitHubReleases(SessionAuth()) { throw AssertionError("Must not redownload inspected-unknown SDK") }
            assertTrue(StoreService(context,cat,api).prepareUpdate(cat.get(repo)!!){fail("no download")}.startsWith("保留"))
            cat.update(r) { it.copy(inspected=mapOf(a.identity() to info.copy(code=info.code+1))) }
            val staged=File.createTempFile("corrupt-",".apk",context.cacheDir)
            File(context.applicationInfo.sourceDir).copyTo(staged,overwrite=true)
            saved=SavedShelf(context).save(staged,"x.apk",info.copy(code=info.code+1),"fixture",repo,"t",a)
            assertFalse(AutoUpdates.manualCandidates(context).any { it.repo==repo })
            saved!!.writeBytes(byteArrayOf(1,2,3))
            assertTrue(AutoUpdates.manualCandidates(context).any { it.repo==repo })
        } finally { saved?.let { SavedShelf(context).delete(it) }; cat.remove(repo) }
    }
    @Test fun actualApkCleanupKeepsLedgerHistory() {
        val shelf=SavedShelf(context)
        val source=File(context.applicationInfo.sourceDir)
        val actual=Installation.describe(context,source)
        val ledger=context.getSharedPreferences("saved-release-v1",android.content.Context.MODE_PRIVATE)
        val file=File(shelf.dir,"actual-cleanup-history.apk")
        try {
            shelf.dir.mkdirs(); source.copyTo(file,overwrite=true)
            val record=JSONObject().put("source","GitHub Release").put("repo","retention/history")
                .put("tag","actual").put("asset","actual:history").put("name",file.name)
                .put("package",actual.pkg).put("versionCode",actual.code).put("versionName",actual.version)
                .put("label",actual.label).put("automatic",false).put("pending",false)
                .put("minSdk",actual.sdk.min).put("targetSdk",actual.sdk.target).put("maxSdk",actual.sdk.max)
                .put("sha256",sha256File(file)).put("signer",actual.signer).put("savedAt",1L)
            assertTrue(ledger.edit().putString(file.name,record.toString()).commit())
            shelf.removeRetainedApk(file.name)
            assertFalse(file.exists())
            assertFalse(context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE).contains(file.name))
        } finally {
            file.delete(); ledger.edit().remove(file.name).commit()
        }
    }
    @Test fun controlledGenerationSaveCleansOldUpdateAndKeepsHistoryAndReady() {
        val fixturePackage="jp.xiaqui.fixture.bubble"
        val fixtureSigner="FIXTURE-SIGNER"
        val installed=ApkInfo(fixturePackage,"Bubble","0.4.6",21,fixtureSigner,ApkSdk(23,35))
        val described=mutableMapOf<String,ApkInfo>()
        var installedLookups=0
        val shelf=SavedShelf(context,
            apkDescribe={ file -> described[file.name] ?: Installation.describe(context,file) },
            installedLookup={ pkg -> installedLookups++; if(pkg==fixturePackage) installed else Installation.installed(context,pkg) })
        val created=mutableListOf<File>()
        var activeProtection: File?=null
        val ledger=context.getSharedPreferences("saved-release-v1",android.content.Context.MODE_PRIVATE)
        fun save(code: Long, version: String, body: Int, automatic: Boolean = true): File {
            val staged=File.createTempFile("controlled-generation-",".apk",context.cacheDir)
            staged.writeBytes(ByteArray(32) { body.toByte() })
            val name="bubble-$code.apk"
            val info=installed.copy(code=code,version=version)
            val asset=ReleaseApk(code,name,staged.length(),null,releaseId=code)
            val binding=ReleaseBinding("github|retention/controlled",code,code,name,null)
            return shelf.save(staged,name,info,"GitHub Release","retention/controlled","v$code",
                asset,automatic=automatic,bindings=listOf(binding)).also {
                    described[it.name]=info; created+=it
                }
        }
        fun seed(code: Long, version: String, body: Int): File {
            val file=File(shelf.dir,"controlled-existing-$code.apk")
            shelf.dir.mkdirs()
            file.writeBytes(ByteArray(32) { body.toByte() })
            val info=installed.copy(code=code,version=version)
            val binding=ReleaseBinding("github|retention/controlled",code,code,file.name,null)
            val record=JSONObject().put("source","GitHub Release").put("repo","retention/controlled")
                .put("tag","v$code").put("asset","fixture:$code").put("name",file.name)
                .put("package",fixturePackage).put("versionCode",code).put("versionName",version)
                .put("label",info.label).put("automatic",true).put("pending",true)
                .put("minSdk",info.sdk.min).put("targetSdk",info.sdk.target).put("maxSdk",info.sdk.max)
                .put("sha256",sha256File(file)).put("signer",fixtureSigner).put("savedAt",code)
                .put("bindings",JSONArray().put(binding.json()))
            assertTrue(ledger.edit().putString(file.name,record.toString()).commit())
            described[file.name]=info
            created+=file
            return file
        }
        try {
            val activeOld=seed(19,"0.4.4",19).also { activeProtection=it }
            shelf.protect(activeOld)
            val recovery=seed(21,"0.4.6",21)
            val oldUpdate=seed(22,"0.5.0",22)
            val newerUpdate=seed(23,"0.5.1",23)
            val newest=save(24,"0.4.7",24)
            assertTrue(activeOld.exists())
            assertFalse(recovery.exists())
            assertFalse(oldUpdate.exists())
            assertFalse(newerUpdate.exists())
            assertTrue(newest.exists())
            assertEquals("Cleanup must not inspect installed packages",0,installedLookups)
            assertFalse(context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE).contains(recovery.name))
            assertFalse(context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE).contains(oldUpdate.name))
            assertFalse(context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE).contains(newerUpdate.name))
            val ready=shelf.ready().single { it.second.pkg==fixturePackage }
            assertEquals(newest.canonicalFile,ready.first.canonicalFile)
            assertEquals(24,ready.second.code)
            assertEquals("0.4.7",ready.second.version)

            shelf.release(activeOld); activeProtection=null
            val manualOld=save(20,"0.4.5",20,automatic=false)
            assertTrue(manualOld.exists() && newest.exists())
            val next=save(25,"0.5.2",25)
            assertFalse(activeOld.exists())
            assertFalse(manualOld.exists())
            assertFalse(newest.exists())
            assertTrue(next.exists())

            val conflict=File.createTempFile("controlled-same-code-",".apk",context.cacheDir)
            conflict.writeBytes(ByteArray(32) { 99 })
            val conflictAsset=ReleaseApk(250,"bubble-25-other.apk",conflict.length(),null,releaseId=250)
            val conflictBinding=ReleaseBinding("github|retention/controlled",250,250,
                conflictAsset.name,null)
            val distinct=shelf.save(conflict,conflictAsset.name,installed.copy(code=25,version="other"),
                "GitHub Release","retention/controlled","other",conflictAsset,
                bindings=listOf(conflictBinding)).also { described[it.name]=installed.copy(code=25,version="other"); created+=it }
            assertTrue(next.exists() && distinct.exists())
        } finally {
            activeProtection?.let(shelf::release)
            created.filter(File::exists).forEach(shelf::delete)
            val edit=ledger.edit(); created.forEach { edit.remove(it.name) }; edit.commit()
        }
    }
    @Test fun unrelatedPackagesAreNotInspectedLookedUpHashedOrDeleted() {
        val incomingPackage="jp.xiaqui.fixture.retention.new"
        val incomingSigner="NEW-FIXTURE-SIGNER"
        var described=0
        var lookedUp=0
        val shelf=SavedShelf(context,
            apkDescribe={ described++; throw AssertionError("Unrelated APK must not be described") },
            installedLookup={ lookedUp++; throw AssertionError("Installed state must not be queried during cleanup") })
        val ledger=context.getSharedPreferences("saved-release-v1",android.content.Context.MODE_PRIVATE)
        val created=mutableListOf<File>()
        fun retain(index: Int) {
            val pkg="jp.xiaqui.fixture.retention.keep.$index"
            val signer="KEEP-FIXTURE-SIGNER-$index"
            val file=File(shelf.dir,"new-package-limit-$index.apk")
            file.writeBytes(ByteArray(32) { (index+1).toByte() })
            created+=file
            val info=ApkInfo(pkg,"Retention fixture","1",1,signer,ApkSdk(23,35))
            val binding=ReleaseBinding("github|retention/new-package-limit",index.toLong()+1,
                index.toLong()+1,file.name,null)
            val record=JSONObject().put("source","GitHub Release")
                .put("repo","retention/new-package-limit").put("tag","v1")
                .put("asset","fixture:$index").put("name",file.name)
                .put("package",pkg).put("versionCode",1).put("versionName","1")
                .put("label",info.label).put("automatic",false).put("pending",false)
                .put("minSdk",info.sdk.min).put("targetSdk",info.sdk.target)
                .put("maxSdk",info.sdk.max).put("sha256","intentionally-not-read")
                .put("signer",signer).put("savedAt",index+1L)
                .put("bindings",JSONArray().put(binding.json()))
            assertTrue(ledger.edit().putString(file.name,record.toString()).commit())
        }
        try {
            shelf.dir.mkdirs()
            repeat(25,::retain)
            val incoming=IncomingUpdate(incomingPackage,1,incomingSigner,true)
            assertTrue(shelf.cleanupPlan(incomingPackage,incoming).isEmpty())
            assertEquals(0,described)
            assertEquals(0,lookedUp)
            assertTrue(created.all(File::isFile))
        } finally {
            created.forEach(File::delete)
            val edit=ledger.edit(); created.forEach { edit.remove(it.name) }; edit.commit()
        }
    }
    @Test fun identicalApkBytesAreReusedAcrossReleaseAssets() {
        val shelf=SavedShelf(context)
        val source=File(context.applicationInfo.sourceDir)
        val actual=Installation.describe(context,source)
        val created=mutableListOf<File>()
        fun save(id: Long): File {
            val staged=File.createTempFile("same-code-",".apk",context.cacheDir)
            source.copyTo(staged,overwrite=true)
            val asset=ReleaseApk(id,"same-$id.apk",source.length(),null,releaseId=id)
            return shelf.save(staged,asset.name,actual,"GitHub Release","retention/same-code",
                "v$id",asset).also { created+=it }
        }
        try {
            val first=save(1)
            val reused=save(2)
            assertEquals(first.canonicalFile,reused.canonicalFile)
            assertEquals(1,created.map(File::getCanonicalFile).distinct().size)
        } finally {
            created.distinctBy { it.canonicalPath }.filter(File::exists).forEach(shelf::delete)
            val ledger=context.getSharedPreferences("saved-release-v1",android.content.Context.MODE_PRIVATE)
            val edit=ledger.edit(); created.forEach { edit.remove(it.name) }; edit.commit()
        }
    }
    @Test fun isolatedLedgerWithMultipleSameCodeRecordsDefersTheWholeGeneration() {
        val shelf=SavedShelf(context)
        val source=File(context.applicationInfo.sourceDir)
        val actual=Installation.describe(context,source)
        val ledger=context.getSharedPreferences("saved-release-v1",android.content.Context.MODE_PRIVATE)
        val created=mutableListOf<File>()
        try {
            shelf.dir.mkdirs()
            repeat(3) { index ->
                val file=File(shelf.dir,"isolated-same-code-${index+1}.apk")
                source.copyTo(file,overwrite=true)
                created+=file
                val record=JSONObject().put("source","GitHub Release")
                    .put("repo","retention/isolated-same-code").put("tag","v${index+1}")
                    .put("asset","isolated:${index+1}").put("name",file.name)
                    .put("package",actual.pkg).put("versionCode",actual.code)
                    .put("versionName",actual.version).put("label",actual.label)
                    .put("automatic",false).put("pending",false)
                    .put("minSdk",actual.sdk.min).put("targetSdk",actual.sdk.target)
                    .put("maxSdk",actual.sdk.max).put("sha256",sha256File(file))
                    .put("signer",actual.signer).put("savedAt",index+1L)
                assertTrue(ledger.edit().putString(file.name,record.toString()).commit())
            }
            val before=created.associate { it.name to sha256File(it) }
            assertTrue(shelf.cleanupPlan(actual.pkg,
                IncomingUpdate(actual.pkg,actual.code+1,actual.signer,true)).isEmpty())
            assertEquals(before,created.associate { it.name to sha256File(it) })
            assertTrue(created.all(File::isFile))
        } finally {
            created.filter(File::exists).forEach(shelf::delete)
            val edit=ledger.edit(); created.forEach { edit.remove(it.name) }; edit.commit()
        }
    }
    @Test fun cleanupIndependentlyProtectsSignerImportAcceptanceAndBadHash() {
        val pkg="jp.xiaqui.fixture.retention.safety"
        val signer="FIXTURE-SIGNER"
        val described=mutableMapOf<String,ApkInfo>()
        val shelf=SavedShelf(context,apkDescribe={ file -> requireNotNull(described[file.name]) })
        val ledger=context.getSharedPreferences("saved-release-v1",android.content.Context.MODE_PRIVATE)
        val created=mutableListOf<File>()
        fun retain(name: String, code: Long, actualSigner: String = signer,
            repo: String = "retention/safety", asset: String = "fixture:$code",
            acceptance: Boolean = false, validHash: Boolean = true): File {
            val file=File(shelf.dir,name).apply { writeBytes(ByteArray(32) { code.toByte() }) }
            val info=ApkInfo(pkg,"Safety fixture","$code",code,actualSigner,ApkSdk(23,35))
            described[file.name]=info
            created+=file
            val record=JSONObject().put("source",if(repo.isBlank()) "File import" else "GitHub Release")
                .put("repo",repo).put("tag","v$code").put("asset",asset).put("name",file.name)
                .put("package",pkg).put("versionCode",code).put("versionName","$code")
                .put("label",info.label).put("automatic",false).put("pending",false)
                .put("minSdk",info.sdk.min).put("targetSdk",info.sdk.target).put("maxSdk",info.sdk.max)
                .put("sha256",if(validHash) sha256File(file) else "0".repeat(64))
                .put("signer",actualSigner).put("savedAt",code)
            if(acceptance) record.put("acceptancePr",31)
            assertTrue(ledger.edit().putString(file.name,record.toString()).commit())
            return file
        }
        try {
            shelf.dir.mkdirs()
            val safe=retain("safe-normal.apk",1)
            val otherSigner=retain("different-signer.apk",2,actualSigner="OTHER-SIGNER")
            val imported=retain("imported.apk",3,repo="",asset="")
            val acceptance=retain("acceptance.apk",4,acceptance=true)
            val badHash=retain("bad-hash.apk",5,validHash=false)
            val unknown=File(shelf.dir,"unknown.apk").apply { writeText("unknown") }.also(created::add)
            val before=created.associate { it.name to sha256File(it) }
            assertEquals(listOf(safe.name),shelf.cleanupPlan(pkg,IncomingUpdate(pkg,10,signer,true)))
            assertTrue(listOf(otherSigner,imported,acceptance,badHash,unknown).none { it.name==safe.name })
            assertEquals(before,created.associate { it.name to sha256File(it) })
            assertTrue(created.all(File::isFile))
        } finally {
            created.filter(File::exists).forEach(shelf::delete)
            val edit=ledger.edit(); created.forEach { edit.remove(it.name) }; edit.commit()
        }
    }
    @Test fun vpnWifiPreferenceDefaultsOffAndPersistsIndependently() {
        val settings = AutoSettings(context)
        val original = settings.vpnWifiAllowed
        val old = Triple(settings.startupEnabled, settings.periodicEnabled, settings.downloadEnabled)
        try {
            settings.prefs.edit().remove("vpn-wifi-allowed").commit()
            assertFalse(AutoSettings(context).vpnWifiAllowed)
            settings.vpnWifiAllowed = true
            val recreated = AutoSettings(context)
            assertTrue(recreated.vpnWifiAllowed)
            assertEquals(old, Triple(recreated.startupEnabled, recreated.periodicEnabled, recreated.downloadEnabled))
            recreated.vpnWifiAllowed = false
            assertFalse(AutoSettings(context).vpnWifiAllowed)
        } finally { settings.vpnWifiAllowed = original }
    }
    @Test fun periodicJobUsesLatestFinishAndIndependentSwitchCancelsIt() {
        val settings=AutoSettings(context)
        val scheduler=context.getSystemService(JobScheduler::class.java)
        val prefs=settings.prefs
        val originalSwitches=Triple(settings.startupEnabled,settings.periodicEnabled,settings.downloadEnabled)
        val tracked=listOf("last-actual-check-finished-v1","periodic-initial-anchor-v1",
            "periodic-retry-after-v1","job-generation-v1")
        val original=tracked.associateWith { key -> prefs.all[key] }
        val hour=60L*60L*1000L
        try {
            settings.periodicEnabled=false; AutoUpdates.schedule(context)
            prefs.edit().remove("last-actual-check-finished-v1")
                .remove("periodic-initial-anchor-v1").remove("periodic-retry-after-v1").commit()

            val before=System.currentTimeMillis()
            settings.startupEnabled=false; settings.downloadEnabled=false
            settings.periodicEnabled=true; AutoUpdates.schedule(context)
            val after=System.currentTimeMillis()
            val initial=scheduler.allPendingJobs.single { it.id==42042 }
            val anchor=prefs.getLong("periodic-initial-anchor-v1",0L)
            assertTrue(initial.isPersisted)
            assertFalse("The one-hour policy uses a rescheduled one-shot job",initial.isPeriodic)
            assertTrue("The first schedule must persist an anchor",anchor in before..after)
            assertTrue(initial.extras.getLong("job-generation",0L)>0L)
            assertTrue(initial.minLatencyMillis in (hour-(after-before)-2_000L)..hour)
            assertFalse(settings.startupEnabled)
            assertFalse(settings.downloadEnabled)

            // A later actual check (manual here) moves the deadline and replaces the older job.
            val oldGeneration=initial.extras.getLong("job-generation")
            val manualFinished=System.currentTimeMillis()
            prefs.edit().putLong("last-actual-check-finished-v1",manualFinished)
                .putLong("periodic-initial-anchor-v1",manualFinished).commit()
            AutoUpdates.schedule(context)
            val moved=scheduler.allPendingJobs.single { it.id==42042 }
            assertTrue(moved.extras.getLong("job-generation")>oldGeneration)
            assertTrue(moved.minLatencyMillis in (hour-2_000L)..hour)

            // Even if the stale job reaches the service, the current finish makes it not due.
            val finishedBefore=System.currentTimeMillis()-(30L*60L*1000L)
            prefs.edit().putLong("last-actual-check-finished-v1",finishedBefore).commit()
            AutoUpdates.submit(context) {}.get(10,TimeUnit.SECONDS)
            assertEquals(finishedBefore,prefs.getLong("last-actual-check-finished-v1",0L))

            settings.periodicEnabled=false; AutoUpdates.schedule(context)
            assertFalse(scheduler.allPendingJobs.any { it.id==42042 })
            assertFalse(prefs.contains("periodic-initial-anchor-v1"))
            assertFalse(prefs.contains("periodic-retry-after-v1"))
            val recreated=AutoSettings(context)
            assertFalse(recreated.startupEnabled)
            assertFalse(recreated.periodicEnabled)
            assertFalse(recreated.downloadEnabled)
        } finally {
            settings.periodicEnabled=false; AutoUpdates.schedule(context)
            val edit=prefs.edit()
            tracked.forEach { key ->
                when(val value=original[key]) {
                    null -> edit.remove(key)
                    is Long -> edit.putLong(key,value)
                    else -> error("Unexpected fixture value for $key: $value")
                }
            }
            edit.putBoolean("startup",originalSwitches.first)
                .putBoolean("periodic",originalSwitches.second)
                .putBoolean("download-v2",originalSwitches.third).commit()
            if(originalSwitches.second) AutoUpdates.schedule(context)
        }
    }
}
