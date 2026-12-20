package jp.xiaqui.artifact

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.CheckBox
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class PostPhaseTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = inst.targetContext
    @Test fun encryptedRepoIsolationReplacementRevocationAndKeyLoss() {
        val vault = StoredAuth(context)
        val a = "fixture/one"
        val b = "fixture/two"
        vault.use(a, "fakeFirst")
        vault.use(b, "fakeOther")
        try {
            vault.use(a,"fakeReplacement")
            val reopened = StoredAuth(context)
            assertEquals("fakeReplacement", reopened.tokenFor(a))
            val ciphertext = File(context.noBackupFilesDir,"release-auth/" + vault.alias(a)).readBytes()
            assertFalse(ciphertext.toString(Charsets.ISO_8859_1).contains("fakeReplacement"))
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            keys.deleteEntry(vault.alias(a))
            try { reopened.tokenFor(a); fail("Expected re-entry") } catch (_: ImportFailure) {}
            assertNull(reopened.tokenFor(a))
            reopened.use(a,"newValue")
            reopened.forget(a)
            assertNull(vault.tokenFor(a))
            assertEquals("fakeOther", vault.tokenFor(b))
        } finally { vault.forget(a); vault.forget(b) }
    }

    @Test fun visibleHomeUpdatesWhenTheCatalogPublishesANewVersion() {
        val settings = AutoSettings(context)
        val startup = settings.startupEnabled
        val periodic = settings.periodicEnabled
        settings.startupEnabled = false
        settings.periodicEnabled = false
        val catalog = Catalog(context)
        val repo = "fixture/live-home"
        val registration = catalog.register(null, repo, true)
        val installed = Installation.describe(context, File(context.applicationInfo.sourceDir))
        fun publish(version: String, id: Long) {
            val asset = ReleaseApk(id, "fixture.apk", 10, null, releaseId = id)
            catalog.update(registration) {
                it.copy(fetched = 1, history = listOf(StoreRelease(id, version, "2026-01-01T00:00:00Z", false, listOf(asset))),
                    inspected = mapOf(asset.identity() to installed.copy(label = "AAA Live Home", version = version)))
            }
        }
        publish("fixture-old", 1)
        val activity = inst.startActivitySync(Intent(context, StoreActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            fun visibleVersion(version: String): Boolean {
                var visible = false
                inst.waitForIdleSync()
                inst.runOnMainSync {
                    visible = all(activity.window.decorView).filterIsInstance<TextView>().any { version in it.text.toString() }
                }
                return visible
            }
            assertTrue(visibleVersion("fixture-old"))
            publish("fixture-new", 2)
            assertTrue(visibleVersion("fixture-new"))
            assertFalse(visibleVersion("fixture-old"))
        } finally {
            inst.runOnMainSync { activity.finish() }
            catalog.remove(repo)
            settings.startupEnabled = startup
            settings.periodicEnabled = periodic
        }
    }

    // CI invokes these separately with a force-stop between the two instrumentations.
    @Test fun processSeed() {
        val vault = StoredAuth(context)
        vault.useCommon("commonFixture")
        vault.use("fixture/restart", "offlineFixture")
    }
    @Test fun processRead() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("restartCheck") == "true")
        val vault = StoredAuth(context)
        try {
            assertEquals("commonFixture",vault.commonToken())
            vault.forgetCommon()
            assertNull(vault.commonToken())
            assertEquals("offlineFixture", vault.tokenFor("fixture/restart"))
            val service = GitHubReleases(vault) { url -> object : HttpURLConnection(url) {
                private var authorized = false
                override fun setRequestProperty(key: String, value: String) {
                    if (key == "Authorization") authorized = value == "Bearer offlineFixture"
                }
                override fun getResponseCode() = if (authorized) 200 else 401
                override fun getInputStream() = "[]".byteInputStream()
                override fun disconnect() {}
                override fun connect() {}
                override fun usingProxy() = false
            } }
            assertTrue(service.releases(ReleaseLink("fixture/restart", null, null, true)).isEmpty())
        } finally { vault.forget("fixture/restart") }
    }

    @Test fun shelfKeepsLegacyFilesAndPrunesMissingRecords() {
        val shelf = SavedShelf(context)
        shelf.dir.mkdirs()
        val old = File.createTempFile("pre-ledger-", ".apk", shelf.dir)
        val missing = "no-longer-present-test.apk"
        val removed = "previously-removed-test.apk"
        val repo = "fixture/demo"
        val prefs = context.getSharedPreferences("saved-release-v1", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString(missing, """{"repo":"$repo","tag":"v1","pending":true}""")
            .putString(removed, """{"repo":"$repo","tag":"v2","removedAt":2}""").commit()
        try {
            assertFalse(shelf.hasOrigin(repo))
            val list = shelf.entries()
            assertTrue(old in list)
            assertTrue(list.none { it.name == missing || it.name == removed })
            assertTrue(shelf.describe(old).contains("旧保存分"))
            assertFalse(prefs.contains(missing))
            assertFalse(prefs.contains(removed))
            prefs.edit().putString(old.name, """{"repo":"$repo","tag":"v3"}""").commit()
            assertTrue(shelf.hasOrigin(repo))
            assertTrue(old in shelf.entries())
            assertTrue(prefs.contains(old.name))
        } finally {
            old.delete()
            prefs.edit().remove(old.name).remove(missing).remove(removed).commit()
        }
    }

    @Test fun storeScreensStayCapturableWhileSensitiveDialogsAreSecure() {
        val activity = inst.startActivitySync(Intent(context, StoreActivity::class.java)
            .putExtra("settings", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            inst.waitForIdleSync()
            inst.runOnMainSync {
                assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
                val dialog = AlertDialog.Builder(activity).setView(EditText(activity)).create()
                protectSensitiveDialog(dialog)
                assertTrue(dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                dialog.show()
                protectSensitiveDialog(dialog)
                assertTrue(dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
                dialog.dismiss()
                assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
            }
        } finally { inst.runOnMainSync { activity.finish() } }
    }

    @Test fun forgejoApprovalShowsCandidatesAndRequiresAVisibleSelection() {
        AutoSettings(context).apply { startupEnabled=false; periodicEnabled=false }
        val activity = inst.startActivitySync(Intent(context, StoreActivity::class.java)
            .putExtra("settings", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun candidate(index: Int, existing: Boolean): ForgejoCandidate {
            val key = "forgejo|https://forge.example|$index"
            val asset = ReleaseApk(index.toLong(), "app.apk", 10, "a".repeat(64), sourceKey = key)
            val source = DistributionSource(key, PROVIDER_FORGEJO, "https://forge.example", index.toLong(),
                "sugi/app$index", index, history = listOf(StoreRelease(index.toLong(), "v1", "2026", false,
                    listOf(asset), sourceKey = key)), inspected = mapOf(asset.identity() to
                    ApkInfo("jp.example.app$index", "候補 $index", "1.0", index.toLong(), "AA")))
            return ForgejoCandidate(source, source.inspected.getValue(asset.identity()),
                if (existing) "xiaqui/app$index" else null)
        }
        val one = candidate(1, true)
        val two = candidate(2, false)
        val report = ForgejoDiscoveryReport(listOf(one, two), emptyList(), 2)
        var approved = emptyList<ForgejoCandidate>()
        lateinit var dialog: AlertDialog
        lateinit var boxes: List<CheckBox>
        lateinit var held: AlertDialog
        try {
            inst.waitForIdleSync()
            inst.runOnMainSync {
                assertNull(forgejoApprovalDialog(activity, ForgejoDiscoveryReport(emptyList(), emptyList(), 0)) {})
                dialog = requireNotNull(forgejoApprovalDialog(activity, report) { approved = it })
                dialog.show()
            }
            inst.waitForIdleSync()
            inst.runOnMainSync {
                boxes = all(dialog.window!!.decorView).filterIsInstance<CheckBox>()
                assertEquals(2, boxes.size)
                assertTrue(boxes[0].text.contains("候補 1"))
                assertTrue(boxes[0].text.contains("既存アプリへ配布元追加"))
                assertTrue(boxes[1].text.contains("新規アプリ登録"))
                boxes.forEach { box ->
                    val visible = Rect()
                    assertTrue(box.isShown)
                    assertTrue(box.height > 0)
                    assertTrue(box.getGlobalVisibleRect(visible))
                    assertTrue(visible.width() > 0)
                    assertTrue(visible.height() > 0)
                }
                val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                assertTrue(positive.isEnabled)
                boxes.forEach { it.isChecked = false }
                assertFalse(positive.isEnabled)
                positive.performClick()
                assertTrue(dialog.isShowing)
                boxes[1].isChecked = true
                assertTrue(positive.isEnabled)
                positive.performClick()
                assertEquals(listOf(two), approved)
                assertFalse(dialog.isShowing)

                held = requireNotNull(forgejoApprovalDialog(activity,
                    ForgejoDiscoveryReport(listOf(one), emptyList(), 1)) { approved = it })
                held.show()
            }
            inst.waitForIdleSync()
            inst.runOnMainSync {
                val heldBox = all(held.window!!.decorView).filterIsInstance<CheckBox>().single()
                assertTrue(heldBox.isShown)
                assertTrue(heldBox.height > 0)
                held.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            }
            inst.waitForIdleSync()
            inst.runOnMainSync {
                assertFalse(held.isShowing)
                assertEquals(listOf(two), approved)
            }
        } finally { inst.runOnMainSync { activity.finish() } }
    }

    @Test fun sevenRowsAndDetails() {
        AutoSettings(context).apply { startupEnabled=false; periodicEnabled=false }
        val cat = Catalog(context)
        val regs = (1..7).map { n ->
            val repo = "ui/app$n"
            cat.remove(repo)
            val r = cat.register(null, repo, true)
            val a = ReleaseApk(n.toLong(),"private-name.apk", 10,"1234")
            val h = StoreRelease(42,"internal-tag","2026-11-13",true,listOf(a))
            cat.update(r) { it.copy(history=listOf(h), inspected=mapOf(a.identity() to ApkInfo("fixture.app$n",
                if (n == 1) "長い日本語アプリ名称・試験端末での表示確認" else "アプリ $n","0.4",4,"AA")),fetched=20,checked=30,
                error=if(n==2) "HTTP 404（Release一覧・匿名）。fixture details" else "") }
            r
        }
        val activity = inst.startActivitySync(Intent(context,StoreActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            inst.waitForIdleSync()
            inst.runOnMainSync {
                val views = all(activity.window.decorView)
                val rows = views.filter { it.isClickable && it.contentDescription?.contains(" → ") == true }
                assertEquals(7,rows.size)
                for (row in rows) {
                    assertTrue(row.height >= 48 * context.resources.displayMetrics.density - 2)
                    for (text in all(row).filterIsInstance<TextView>()) {
                        val layout = requireNotNull(text.layout)
                        assertTrue(layout.height <= text.height - text.compoundPaddingTop - text.compoundPaddingBottom + 2)
                    }
                }
                val flat = views.filterIsInstance<TextView>().joinToString { it.text.toString() }
                assertFalse(flat.contains("internal-tag")); assertFalse(flat.contains("private-name"))
                assertTrue(flat.contains("前回 0.4")); assertFalse(flat.contains("(4)")); assertTrue(flat.contains("HTTP 404"))
                val decor = activity.window.decorView
                val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                decor.draw(android.graphics.Canvas(bitmap))
                File(context.filesDir,"seven-rows.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                bitmap.recycle()
                rows.single { it.contentDescription.startsWith("アプリ 2 · Android 要確認、") }.performClick()
                assertTrue(all(decor).filterIsInstance<TextView>().any { it.text.contains("fixture details") })
            }
        } finally {
            inst.runOnMainSync { activity.finish() }
            regs.forEach { cat.remove(it.repo) }
        }
    }

    @Test fun sortsDisplayNamesBeforeSplittingPages() {
        AutoSettings(context).apply { startupEnabled = false; periodicEnabled = false }
        val catalog = Catalog(context)
        val repos = (1..21).map { "sort-fixture/app" + it.toString().padStart(2, '0') }
        try {
            repos.forEachIndexed { index, repo ->
                val registration = catalog.register(null, repo, true)
                val apk = ReleaseApk(index.toLong() + 1, "app.apk", 10, null)
                val name = "Fixture " + (21 - index).toString().padStart(2, '0')
                catalog.update(registration) { it.copy(
                    history = listOf(StoreRelease(1, "v1", "2026", false, listOf(apk))),
                    inspected = mapOf(apk.identity() to ApkInfo("fixture.app", name, "1", 1, "signer"))
                ) }
            }
            val activity = inst.startActivitySync(Intent(context, StoreActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                inst.waitForIdleSync()
                inst.runOnMainSync {
                    fun titles() = all(activity.window.decorView).filter { it.isClickable }.mapNotNull {
                        it.contentDescription?.toString()?.substringBefore('、')?.takeIf { name -> name.startsWith("Fixture ") }
                    }
                    assertEquals((1..20).map { "Fixture " + it.toString().padStart(2, '0') + " · Android 要確認" }, titles())
                    all(activity.window.decorView).filterIsInstance<android.widget.Button>()
                        .single { it.text == "次の20件" }.performClick()
                    assertEquals(listOf("Fixture 21 · Android 要確認"), titles())
                }
            } finally { inst.runOnMainSync { activity.finish() } }
            assertEquals(repos, catalog.names().filter { it in repos })
        } finally { repos.forEach(catalog::remove) }
    }

    @Test fun downloadResultAndCurrentAssetAreShownWithoutAnOldSavedStatus() {
        val preferences = AutoSettings(context).apply { startupEnabled = false; periodicEnabled = false }.prefs
        AutoUpdates.run(context, AutoTrigger.MANUAL, approved = emptyMap())
        val catalog = Catalog(context)
        val shelf = SavedShelf(context)
        val original = File(context.applicationInfo.sourceDir)
        val installed = Installation.describe(context, original)
        val newer = installed.copy(label = "保存状態テスト", code = installed.code + 1)
        val repo = "ui/selected-download"
        val old = ReleaseApk(624, "old.apk", original.length(), null, releaseId = 10)
        val current = ReleaseApk(625, "latest.apk", original.length(), null, releaseId = 11)
        val registration = catalog.register(null, repo, true)
        val origin = ReleaseIntegrity(context).github(repo)
        val oldBinding = ReleaseBinding(origin, old.releaseId, old.id, old.name, null)
        val staged = original.copyTo(File.createTempFile("ui-old-", ".apk", context.cacheDir), true)
        val saved = try {
            shelf.save(staged, old.name, installed, "GitHub Release", repo, "導入タグ", old, bindings = listOf(oldBinding))
        } finally { staged.delete() }
        catalog.update(registration) { it.copy(history = listOf(StoreRelease(11, "最新タグ", "2026", false, listOf(current))),
            inspected = mapOf(current.identity() to newer)) }
        val service = StoreService(context, catalog)
        val oldTarget = requireNotNull(service.savedNotesTarget(saved))
        val currentTarget = requireNotNull(service.latestNotesTarget(requireNotNull(catalog.get(repo))))
        val installedNote = NoteResult.Available(ReleaseNoteText("## 実機検収\n導入版Aの検収本文"))
        val currentNote = NoteResult.Available(ReleaseNoteText("## 変更内容\n最新版Bの変更本文\n## 実機検収\n最新版Bの検収本文"))
        releaseNoteRequests.remember(oldTarget.key, installedNote)
        releaseNoteRequests.remember(currentTarget.key, currentNote)
        preferences.edit().putString("repo:$repo", "保存済み").commit()
        val activity = inst.startActivitySync(Intent(context, StoreActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val monitor = inst.addMonitor(SavedActivity::class.java.name, null, false)
        var confirmation: android.app.Activity? = null
        val installedAction = "導入版 ${installed.version} の実機検収ポイント"
        try {
            inst.waitForIdleSync()
            inst.runOnMainSync {
                val views = all(activity.window.decorView)
                assertTrue(views.filterIsInstance<TextView>().any { it.text.contains("一括ダウンロード：取得対象なし") })
                views.single { it.isClickable && it.contentDescription?.startsWith("保存状態テスト ·") == true }.performClick()
            }
            val deadline = android.os.SystemClock.elapsedRealtime() + 5_000
            var currentState = emptyList<String>()
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                inst.runOnMainSync {
                    currentState = all(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                }
                if ("アップデート" in currentState && installedAction in currentState) break
                Thread.sleep(40)
            }
            assertTrue(currentState.toString(), "未取得・有効な保存APKなし" in currentState)
            assertTrue("アップデート" in currentState)
            assertTrue(currentState.indexOf("変更内容") in 0 until currentState.indexOf("アップデート"))
            assertTrue(currentState.indexOf("実機検収ポイント ▼") > currentState.indexOf("アップデート"))
            assertFalse(currentState.any { it.contains("自動/一括取得：保存済み") })
            assertTrue("最新版Bの変更本文" in currentState)
            assertTrue("最新版Bの検収本文" in currentState)
            assertFalse("導入版Aの検収本文" in currentState)
            assertTrue(installedAction in currentState)
            inst.runOnMainSync {
                all(activity.window.decorView).filterIsInstance<TextView>()
                    .single { it.text.toString() == installedAction }.performClick()
            }
            val savedScreen = requireNotNull(monitor.waitForActivityWithTimeout(5_000))
            confirmation = savedScreen
            val confirmationDeadline = android.os.SystemClock.elapsedRealtime() + 5_000
            var visible = emptyList<String>()
            while (android.os.SystemClock.elapsedRealtime() < confirmationDeadline) {
                inst.runOnMainSync {
                    visible = all(savedScreen.window.decorView).filterIsInstance<TextView>()
                        .filter { it.isShown }.map { it.text.toString() }
                }
                if ("導入版Aの検収本文" in visible) break
                Thread.sleep(40)
            }
            assertTrue("導入版Aの検収本文" in visible)
            assertFalse("最新版Bの検収本文" in visible)
            assertTrue(saved.isFile)
        } finally {
            val opened = confirmation ?: monitor.lastActivity
            inst.runOnMainSync { opened?.finish(); activity.finish() }
            // SavedActivity releases the protected APK in onDestroy, not in finish().
            // Wait for destruction before deleting the fixture, as in the notification test.
            if (opened != null) {
                val deadline = android.os.SystemClock.elapsedRealtime() + 5_000
                var destroyed = false
                while (android.os.SystemClock.elapsedRealtime() < deadline) {
                    inst.runOnMainSync { destroyed = opened.isDestroyed }
                    if (destroyed) break
                    Thread.sleep(40)
                }
                assertTrue("Confirmation Activity must release its saved APK before cleanup", destroyed)
            }
            inst.removeMonitor(monitor)
            releaseNoteRequests.discard(oldTarget.key, installedNote)
            releaseNoteRequests.discard(currentTarget.key, currentNote)
            preferences.edit().remove("manual-summary").remove("repo:$repo").commit()
            shelf.delete(saved)
            catalog.remove(repo)
        }
    }

    private fun all(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()
}
