package jp.xiaqui.artifact

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class StoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val apk = ApkInfo("org.test.app", "Sample", "v9", 9, "AA")
    @Test fun pausedRegistrationRoundTripsAndUsesStoppedPresentation() {
        val asset = ReleaseApk(10, "app.apk", 4, null)
        val release = StoreRelease(1, "v9", "2026", false, listOf(asset))
        val paused = Registration("o/r", false, "1", fetched = 1, history = listOf(release),
            inspected = mapOf(asset.identity() to apk), paused = true)
        val restored = CatalogCodec.decode(CatalogCodec.encode(paused))
        assertTrue(restored.paused)
        assertEquals("更新停止中", rowFor(restored, true) { apk }.status)
        val legacy = org.json.JSONObject(CatalogCodec.encode(paused)).apply { remove("paused") }
        assertFalse(CatalogCodec.decode(legacy.toString()).paused)
        assertFalse(automaticWorkAllowed(restored))
        assertEquals(emptyList<String>(), automaticRefreshOrder(listOf(restored)))
        assertTrue(automaticWorkAllowed(restored.copy(paused = false)))
    }

    @Test fun forgejoOnlyRegistrationUsesReadableRepositoryFallbackInsteadOfInternalKey() {
        val source = DistributionSource("forgejo|https://forge.example|7", PROVIDER_FORGEJO,
            "https://forge.example", 7, "team/readable-app", 0)
        val registration = Registration("app-0123456789abcdef012345", false, "1", sources = listOf(source))
        assertEquals("readable-app", registrationName(registration))
        assertEquals("readable-app", rowFor(registration, true) { null }.name.substringBefore(" · "))
        assertEquals("アプリ", registrationFallbackName(registration.copy(sources = emptyList())))
    }

    @Test fun releaseListNamePrefersApiNameThenSingleApkThenTag() {
        val asset = ReleaseApk(10, "AppDate-v1.apk", 4, null)
        assertEquals("配布名", releaseDisplayName(StoreRelease(1, "v1", "2026", false, listOf(asset), name = "配布名")))
        assertEquals(asset.name, releaseDisplayName(StoreRelease(1, "v1", "2026", false, listOf(asset))))
        assertEquals("v1", releaseDisplayName(StoreRelease(1, "v1", "2026", false, emptyList())))
    }

    @Test fun releaseNotesRequireExactReleaseTagAssetAndStayBounded() {
        val asset = ReleaseApk(10, "AppDate.apk", 4, null, releaseId = 7)
        val binding = ReleaseBinding("github|https://github.com|1", 7, 10, asset.name, null)
        val exact = StoreRelease(7, "v1", "2026", false, listOf(asset), body = " note ")
        assertEquals("note", releaseNotesFor("v1", binding, exact))
        assertNull(releaseNotesFor("v2", binding, exact))
        assertNull(releaseNotesFor("v1", binding.copy(assetId = 11), exact))
        assertNull(releaseNotesFor("v1", binding, exact.copy(id = 8)))
        assertEquals(16384, releaseNotesFor("v1", binding, exact.copy(body = "x".repeat(20000)))?.length)
        assertNull(releaseNotesFor("v1", binding, exact.copy(body = "  ")))
    }

    @Test fun topReturnRequestIsIgnoredWhileBusyAndTitleIsNoOpOnCatalogTop() {
        assertTrue(shouldReturnToTop(requested = true, busy = false))
        assertFalse(shouldReturnToTop(requested = true, busy = true))
        assertFalse(shouldReturnToTop(requested = false, busy = false))
        assertTrue(isCatalogTop(false, false, null, null, null, false))
        assertFalse(isCatalogTop(false, false, "owner/repo", null, null, false))
        assertFalse(isCatalogTop(true, false, null, null, null, false))
        assertFalse(isCatalogTop(false, true, null, null, null, false))
        assertFalse(isCatalogTop(false, false, null, null, "owner/repo", true))
    }

    @Test fun savedReleaseOriginUsesAssetIdentityAndTheUniqueApprovedProofSource() {
        val repo = "owner/new-name"
        val github = DistributionSource(sourceIdentity(PROVIDER_GITHUB, "https://github.com", 9).key,
            PROVIDER_GITHUB, "https://github.com", 9, repo, 100)
        val forgejoServer = "https://example.test/forge"
        val forgejo = DistributionSource(sourceIdentity(PROVIDER_FORGEJO, forgejoServer, 7).key,
            PROVIDER_FORGEJO, forgejoServer, 7, repo, 50)
        val apk = ReleaseApk(8, "app.apk", 42, null)
        val githubProof = ReleaseBinding("github-id|9", 4, apk.id, apk.name, null)
        val forgejoProof = ReleaseBinding(forgejo.key, 4, apk.id, apk.name, null)
        val legacyProof = githubProof.copy(source = "github|owner/old-name")
        fun normalized(key: String) = if (key == legacyProof.source) githubProof.source else key
        fun match(asset: ReleaseApk, proofs: List<ReleaseBinding>, sources: List<DistributionSource> = listOf(github, forgejo)) =
            savedReleaseBinding(asset.identity(), proofs, sources, githubProof.source,
                { if (it.provider == PROVIDER_GITHUB) githubProof.source else it.key },
                { left, right -> normalized(left) == normalized(right) })

        assertEquals(legacyProof, match(apk.copy(sourceKey = "github"), listOf(forgejoProof, legacyProof)))
        assertEquals(githubProof, match(apk.copy(sourceKey = github.key), listOf(forgejoProof, githubProof)))
        assertEquals(forgejoProof, match(apk.copy(sourceKey = forgejo.key), listOf(githubProof, forgejoProof)))
        assertNull(match(apk.copy(sourceKey = "unknown"), listOf(githubProof, forgejoProof)))
        assertNull(match(apk.copy(sourceKey = github.key), listOf(forgejoProof)))
        assertNull(match(apk.copy(sourceKey = github.key), listOf(legacyProof, githubProof)))
        assertNull(match(apk.copy(sourceKey = github.key), listOf(githubProof), listOf(github.copy(approved = false))))
    }

    @Test fun onlyAnExplicitPrivateSavedApkRequestCanStartTheInstallerOnce() {
        val target = "selected.apk"
        assertNull(SavedInstallRequest.fromSavedScreen(false, target, true))
        assertNull(SavedInstallRequest.fromSavedScreen(true, target, false))
        assertNull(SavedInstallRequest.fromSavedScreen(true, "../$target", true))
        val request = SavedInstallRequest.fromSavedScreen(true, target, true)!!
        val recreated = SavedInstallRequest.fromSavedScreen(true, request.pendingTarget(), true)!!
        assertTrue(recreated.consume(target))
        assertFalse(recreated.consume(target))
        assertNull(recreated.pendingTarget())
        assertFalse(request.consume("other.apk"))
        assertFalse(request.consume(target))
    }

    @Test fun releaseNotesSingleFlightCoalescesAndKeepsBoundedPerReleaseResults() {
        val flight = LatestSingleFlight<String?>()
        val pending = mutableListOf<Runnable>()
        val executor = java.util.concurrent.Executor { pending.add(it) }
        var loads = 0
        val values = mutableListOf<String?>()
        flight.request("release-a", executor, { loads++; null }, values::add)
        flight.request("release-a", executor, { loads++; "duplicate" }, values::add)
        assertEquals(0, loads)
        pending.removeAt(0).run()
        assertEquals(1, loads)
        assertEquals(listOf(null, null), values)
        flight.request("release-b", executor, { loads++; "b" }, values::add)
        pending.removeAt(0).run()
        flight.request("release-a", executor, { loads++; "repeat" }, values::add)
        assertEquals(2, loads)
        assertEquals(listOf(null, null, "b", null), values)

        flight.request("same-file-new-release", executor, { loads++; "new" }, values::add)
        pending.removeAt(0).run()
        assertEquals(3, loads)
        assertEquals("new", values.last())
    }
    @Test fun uninspectedLatestUsesOnlyVerifiedIdentityForInstalledVersion() {
        val asset = ReleaseApk(10, "new.apk", 4, null)
        val release = StoreRelease(1, "new", "2026", false, listOf(asset))
        val registration = Registration("o/r", false, "1", fetched = 1, history = listOf(release),
            appIdentity = AppIdentity(apk.pkg, apk.signer))
        val known = rowFor(registration, true) { apk }
        assertEquals("導入 v9 → 最新 未確認", known.versions)
        assertEquals("APK要確認", known.status)
        assertTrue(rowFor(registration, true) { apk.copy(signer = "other") }.versions.startsWith("導入 未確認"))
        assertTrue(rowFor(registration, true) { throw SecurityException() }.versions.startsWith("導入 未確認"))
        assertTrue(rowFor(registration.copy(appIdentity = null), true) { apk }.versions.startsWith("導入 未確認"))
        val multiple = registration.copy(history = listOf(release.copy(assets = listOf(asset, asset.copy(id = 11)))))
        assertTrue(rowFor(multiple, true) { apk }.versions.startsWith("導入 未確認"))
        val conflict = registration.copy(inspected = mapOf("old" to apk.copy(pkg = "different.app")))
        assertTrue(rowFor(conflict, true) { apk }.versions.startsWith("導入 未確認"))
    }

    @Test fun repositoryIdentityAndScopedCredentials() {
        assertEquals("a/b", repoName("https://github.com/A/B/releases/tag/preview"))
        for (s in listOf("a/..", "https://github.com.evil/a/b", "https://user@github.com/a/b", "a/b/c"))
            assertThrows(ImportFailure::class.java) { repoName(s) }
        val auth = SessionAuth()
        auth.use("a/b", "first")
        auth.use("a/c", "second")
        auth.forget("A/B")
        assertNull(auth.tokenFor("a/b"))
        assertEquals("second", auth.tokenFor("A/C"))
    }
    @Test fun cachedHistoryAndIndependentSameNameAssets() {
        val x = ReleaseApk(1,"app.apk",100,null)
        val y = x.copy(id = 2)
        val row = StoreRelease(3,"v10","2026-01-01T00:00:00Z",false,listOf(x,y))
        val r = Registration("a/b",false,"revision",42,"offline",
            listOf(row.copy(id=4,preview=true),row),mapOf(x.identity() to apk, y.identity() to apk.copy(pkg="org.test.other")))
        val restored = CatalogCodec.decode(CatalogCodec.encode(r))
        assertEquals(r, restored)
        assertEquals(listOf(row), restored.visible)
        assertNotEquals(x.identity(), x.copy(updated="changed").identity())
    }
    @Test fun legacyDescriptorReencodedWithEmptyDirectUrlStillNeedsReleaseConfirmation() {
        val asset = ReleaseApk(7, "app.apk", 3, null)
        val release = StoreRelease(3, "v1", "2026", false, listOf(asset))
        val encoded = org.json.JSONObject(CatalogCodec.encode(Registration("o/r", true, "old", history = listOf(release))))
        val row = encoded.getJSONArray("history").getJSONObject(0).getJSONArray("assets").getJSONObject(0)
        row.remove("needsReleaseCheck")
        assertEquals("", row.getString("checksumDownloadUrl"))
        val legacy = CatalogCodec.decode(encoded.toString()).history.single().assets.single()
        assertTrue(legacy.needsReleaseCheck)
        assertEquals(3L, legacy.releaseId)
    }

    @Test fun migratesOldGitHubInspectionKeysWithoutReDownloading() {
        val a = ReleaseApk(1, "demo.apk", 2, "abc", "previous")
        val info = apk.copy(sdk = ApkSdk(23, 35), sdkChecked = true)
        val release = StoreRelease(3, "old", "2026", false, listOf(a))
        val old = Registration("o/r", true, "legacy", 10, "", listOf(release),
            mapOf(a.legacyIdentity() to info))
        val restored = CatalogCodec.decode(CatalogCodec.encode(old))
        assertEquals(mapOf(a.identity() to info), restored.inspected)
        assertTrue(rowFor(restored, true) { info }.name.contains(info.label))
        val current = old.copy(inspected = old.inspected + (a.identity() to info.copy(label = "Updated")))
        assertEquals("Updated", CatalogCodec.decode(CatalogCodec.encode(current)).inspected[a.identity()]?.label)
    }
    @Test fun compactVersionsSeparateLastSuccessFromFailureAndAmbiguity() {
        val a = ReleaseApk(1, "demo.apk", 2, "abc")
        val h = StoreRelease(3, "hidden-tag", "2026", true, listOf(a))
        val r = Registration("o/r",true,"1",10,"",listOf(h),mapOf(a.identity() to apk),20)
        assertEquals("同一版",rowFor(r,true) { apk }.status)
        val failed = rowFor(r.copy(error="HTTP 404 private detail"),true) { apk }
        assertTrue(failed.versions.contains("前回 v9"))
        assertFalse(failed.versions.contains("(9)"))
        assertEquals("確認失敗 HTTP 404",failed.status)
        val multiple = rowFor(r.copy(history=listOf(h.copy(assets=listOf(a,a.copy(id=2))))),true) { apk }
        assertTrue(multiple.versions.contains("最新 未確認"))
        val uninspected = rowFor(r.copy(inspected=emptyMap()),true) { apk }
        assertEquals("APK要確認",uninspected.status)
        assertEquals("複数APK",multiple.status)
        val knownSdk = apk.copy(sdk = ApkSdk(23, 35))
        val noCurrent = rowFor(r.copy(inspected=mapOf(a.identity() to knownSdk),
            sources=listOf(DistributionSource("source",PROVIDER_GITHUB,
            "https://github.com",1,"o/r",0)), sourceSelectionCurrent=false,
            sourceNotice="全配布元の確認成功・今回の対象APKなし。前回のアプリ情報を保持しています。"),true) { knownSdk }
        assertEquals("配布なし", noCurrent.status)
        assertTrue(noCurrent.versions.contains("前回"))
        assertTrue(noCurrent.versions.contains("v9"))
        assertTrue(noCurrent.name.contains(knownSdk.sdk.label))
        val legacy = org.json.JSONObject(CatalogCodec.encode(r)).apply { remove("checked") }
        assertEquals(0L,CatalogCodec.decode(legacy.toString()).checked)
    }
    @Test fun displaySortUsesBareJapaneseNamesBeforePagingAndBreaksTiesByKey() {
        val asset = ReleaseApk(1, "app.apk", 2, null)
        val release = StoreRelease(1, "tag", "2026", false, listOf(asset))
        fun row(key: String, label: String, min: Int = 23) =
            Registration(key, true, "rev", history = listOf(release),
                inspected = mapOf(asset.identity() to apk.copy(label = label, sdk = ApkSdk(min, 35))))
        val first = row("z/first", "あ")
        val fillers = (1..21).map { row("b/$it", "か%02d".format(java.util.Locale.ROOT, it)) }
        val last = row("a/last", "わ")
        val display = displayOrder(listOf(last) + fillers.reversed() + first)
        assertEquals(first.repo, display.first().repo)
        assertEquals(fillers[18], display.take(20).last())
        assertEquals(last, display.last())
        val tied = listOf(row("z/pkg", "CafÉ", 23), row("a/pkg", "cafe\u0301", 33))
        assertEquals(listOf("a/pkg", "z/pkg"), displayOrder(tied).map { it.repo })
        val unknown = Registration("b/fallback", true, "rev")
        assertEquals(unknown, displayOrder(listOf(row("a/known", "Zebra"), unknown)).first())
        val fixedRefresh = refreshOrder(listOf(last, first))
        assertEquals(listOf(first.repo, last.repo), fixedRefresh)
        assertEquals(fixedRefresh, fixedRefresh.toList())
        assertEquals(listOf(last.repo, first.repo), refreshOrder(listOf(
            row(last.repo, "あ"), row(first.repo, "わ")
        )))
        val initial = listOf(first) + fillers + last
        val snapshot = refreshOrder(initial)
        val renamed = initial.map { item -> when (item.repo) {
            first.repo -> row(first.repo, "わ")
            last.repo -> row(last.repo, "あ")
            else -> item
        } }
        val duringRefresh = activeDisplayOrder(snapshot, renamed)
        assertEquals(snapshot, duringRefresh.map { it.repo })
        assertEquals(snapshot.take(20), duringRefresh.take(20).map { it.repo })
        assertNotEquals(snapshot, activeDisplayOrder(null, renamed).map { it.repo })
    }

    @Test fun pullRefreshRequiresAFullDownwardGestureStartingAndEndingAtTop() {
        val gesture = PullRefreshGesture(72f)
        gesture.start(true, 10f)
        assertFalse(gesture.release(true, 81f))
        gesture.start(true, 10f)
        assertTrue(gesture.release(true, 82f))
        assertFalse(gesture.release(true, 200f))
        gesture.start(false, 10f)
        assertFalse(gesture.release(true, 200f))
        gesture.start(true, 10f)
        assertFalse(gesture.release(false, 200f))
        gesture.start(true, 10f)
        gesture.cancel()
        assertFalse(gesture.release(true, 200f))
    }

    @Test fun manualRefreshAdmissionStaysHeldAcrossQueuedAndRunningStates() {
        val accepted = java.util.concurrent.atomic.AtomicBoolean(false)
        val automatic = java.util.concurrent.atomic.AtomicBoolean(false)
        assertTrue(acceptManualRefresh(accepted))
        assertFalse(acceptManualRefresh(accepted))
        val staleRunning = automatic.get()
        assertTrue(automatic.compareAndSet(false, true))
        assertFalse(staleRunning)
        assertFalse(acceptManualRefresh(accepted))
        assertTrue(manualRefreshBusy(accepted,automatic))
        automatic.set(false)
        assertTrue(manualRefreshBusy(accepted,automatic))
        assertTrue(automatic.compareAndSet(false, true))
        assertFalse(acceptManualRefresh(accepted))
        automatic.set(false)
        assertTrue(manualRefreshBusy(accepted,automatic))
        accepted.set(false)
        assertFalse(manualRefreshBusy(accepted,automatic))
    }

    @Test fun manualRefreshAdmissionCanBeReleasedAfterFailure() {
        val accepted = java.util.concurrent.atomic.AtomicBoolean(false)
        val running = java.util.concurrent.atomic.AtomicBoolean(false)
        assertTrue(acceptManualRefresh(accepted))
        accepted.set(false)
        assertTrue(acceptManualRefresh(accepted))
        accepted.set(false)
        assertFalse(manualRefreshBusy(accepted,running))
    }

    @Test fun versionCodeAndSignerDetermineStatus() {
        assertEquals("更新候補", compareInstalled(apk, apk.copy(version="v100",code=1),true))
        assertEquals("同一版", compareInstalled(apk,apk,true))
        assertTrue(compareInstalled(apk,apk.copy(code=20),true).startsWith("旧版"))
        assertTrue(compareInstalled(apk,apk.copy(signer="BB"),true).contains("署名不一致"))
        assertEquals("未導入", compareInstalled(apk,null,true))
        assertEquals("判定不能", compareInstalled(apk,null,false))
        assertEquals("判定不能", compareInstalled(apk,apk.copy(pkg="wrong"),true))
    }
    @Test fun bulkSummaryCountsPartialFailureWithoutMarkingItUpToDate() {
        val outcomes = listOf("更新候補", "同一版", "失敗", "未確認")
        assertEquals("成功 2（更新 1・同一 1）／失敗 1／保留 1",
            batchSummary(outcomes) { StoreRow("demo", "", "", it) })
        Thread.currentThread().interrupt()
        try { assertThrows(InterruptedException::class.java) { batchSummary(outcomes) { null } } }
        finally { Thread.interrupted() }
        assertEquals("成功 0（更新 0・同一 0）／失敗 1", batchSummary(listOf("deleted")) { null })
    }
    @Test fun automaticAndManualResultsShareCountsAndFreshnessLabels() {
        val counts = BatchCounts(total=4, checked=4, ok=3, updates=1, same=1, failed=1)
        assertEquals("成功 3（更新 1・同一 1）／失敗 1", countSummary(counts))
        val auto = formatBatchResult(CheckMethod.STARTUP, CheckPhase.COMPLETE, "2026/11/23 10:00", counts)
        val manual = formatBatchResult(CheckMethod.MANUAL, CheckPhase.COMPLETE, "2026/11/23 10:01", counts)
        assertTrue(auto.contains("自動確認（起動時） · 完了（一部失敗）"))
        assertTrue(manual.contains("手動確認 · 完了（一部失敗）"))
        assertTrue(auto.endsWith(countSummary(counts)))
        val interrupted = formatBatchResult(CheckMethod.STARTUP, CheckPhase.INTERRUPTED, "2026/11/23 10:02",
            counts.copy(checked=2,ok=2,failed=0), "中断", "手動確認 · 完了 · old")
        assertTrue(interrupted.contains("未完了"))
        assertTrue(interrupted.contains("前回の確認結果"))
    }

    @Test fun publicationTimeUsesDisplayZoneWithoutChangingUtc() {
        val raw = "2026-11-13T18:26:30Z"
        assertEquals("2026/11/14 03:26",StoreTime.published(raw,java.util.TimeZone.getTimeZone("Asia/Tokyo")))
        assertEquals("2026/11/13 18:26",StoreTime.published(raw,java.util.TimeZone.getTimeZone("UTC")))
        assertEquals("—",StoreTime.published("invalid"))
    }
    @Test fun storeHasNoGenerationCountOrAggregateByteQuota() {
        val dir = temp.newFolder()
        val store = ApkStore(dir)
        val saved = (1..25).map { index ->
            store.save(temp.newFile().apply { writeText("$index") }, "same.apk", "pkg")
        }
        assertEquals(25,saved.size)
        assertTrue(saved.all { it.exists() })

        val sparse = (1..5).map { index ->
            temp.newFile("sparse-$index.apk").apply {
                RandomAccessFile(this,"rw").use { it.setLength(110L * 1024 * 1024) }
            }
        }
        val large = sparse.mapIndexed { index, file -> store.save(file,"large-$index.apk","large.pkg") }
        assertTrue(large.sumOf { it.length() } > 512L * 1024 * 1024)
        assertTrue(large.all(File::exists))
    }
}
