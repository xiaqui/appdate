package jp.xiaqui.artifact

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidFlowTest {
    @Test fun contentImportAndInstallerHandoff() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installed = File(context.applicationInfo.sourceDir)
        val saved = ApkStore(File(context.filesDir, "apks")).save(installed.copyTo(File(context.cacheDir, "fixture.apk"), true), "fixture.apk")
        val copied = File(context.cacheDir, "incoming.apk")
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", saved)
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                val installer = Installation.installer(context, saved)
                assertEquals(Intent.ACTION_INSTALL_PACKAGE, installer.action)
                assertTrue(installer.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(uri, installer.data)
                assertNotNull(installer.component)
            } else {
                val id = stageMarshmallowInstall(context, saved)
                val service = context.packageManager.packageInstaller
                try {
                    service.openSession(id).use { session ->
                        assertArrayEquals(arrayOf("base.apk"), session.names)
                        session.openRead("base.apk").use { assertEquals(saved.length(), transfer(it, null, MAX_INPUT)) }
                    }
                } finally { service.abandonSession(id) }
            }
            val shared = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri)
            assertEquals(uri, Incoming.uri(shared))
            SourceReader(context.contentResolver).read(uri, copied)
            assertTrue(Archive(copied).inspect().standalone)
            assertTrue(Installation.inspect(context, copied).contains(context.packageName))
            assertFalse(Incoming.diagnostics(shared, uri).contains(saved.name))
            assertTrue(saved.isFile)
        } finally { copied.delete(); saved.delete() }
    }

    @Test fun installerReturnKeepsSavedApk() {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 26)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val dir = File(context.filesDir, "apks").apply { mkdirs() }
        val fixture = File.createTempFile("return", ".apk", dir)
        File(context.applicationInfo.sourceDir).copyTo(fixture, true)
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", fixture)
        val view = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(view) as MainActivity
        var imported: File? = null
        try {
            awaitView(instrumentation, activity, "標準インストーラで開く")
            val next = Installation.permissionSettings(context) ?: Installation.installer(context, fixture)
            val filter = android.content.IntentFilter(next.action).apply { addDataScheme(next.data?.scheme); next.resolveType(context)?.let { addDataType(it) } }
            val monitor = instrumentation.addMonitor(filter,
                android.app.Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
            try {
                instrumentation.runOnMainSync {
                    val filename = visibleTexts(activity.window.decorView).first { it.text.endsWith(".apk") }.text.toString()
                    imported = File(dir, filename)
                    visibleTexts(activity.window.decorView).first { it.text.toString() == "標準インストーラで開く" }.performClick()
                }
                awaitView(instrumentation, activity, "保存済みAPKは再度開けます。")
                assertTrue(monitor.hits > 0)
                assertTrue(imported?.isFile == true)
            } finally { instrumentation.removeMonitor(monitor) }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            fixture.delete()
            imported?.delete()
        }
    }

    @Test fun sharingAndNotificationStayManualAcrossActivityRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val shelf = SavedShelf(context)
        val archive = File(context.applicationInfo.sourceDir)
        val staged = File.createTempFile("manual-entry-", ".apk", context.cacheDir)
        val fixture = try {
            archive.copyTo(staged, overwrite = true)
            shelf.save(staged, "manual-entry-fixture.apk", Installation.describe(context, staged), "端末ファイル")
        } finally { staged.delete() }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", fixture)
        val shared = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri)
            .putExtra("install", true)
        val notification = Intent(context, SavedActivity::class.java).putExtra("saved", fixture.name)
        val attemptsBefore = mutableSetOf<String>()
        instrumentation.runOnMainSync { attemptsBefore.addAll(SessionResult.attempts.keys) }
        val settings = Installation.permissionSettings(context)
        val action = settings?.action ?: Intent.ACTION_INSTALL_PACKAGE
        val filter = android.content.IntentFilter(action).apply {
            if (settings != null) addDataScheme("package") else {
                addDataScheme("content")
                addDataType("application/vnd.android.package-archive")
            }
        }
        val monitor = instrumentation.addMonitor(filter,
            android.app.Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
        var imported: File? = null
        try {
            for (intent in listOf(shared, notification)) {
                androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                    lateinit var current: MainActivity
                    scenario.onActivity { current = it }
                    awaitView(instrumentation, current, "標準インストーラで開く")
                    if (intent === shared) scenario.onActivity {
                        val name = visibleTexts(it.window.decorView).first { view -> view.text.endsWith(".apk") }.text.toString()
                        imported = File(shelf.dir, name)
                    }
                    scenario.recreate()
                    scenario.onActivity { current = it }
                    awaitView(instrumentation, current, "標準インストーラで開く")
                    awaitView(instrumentation, current, "実機検収ポイント ▲")
                    scenario.onActivity { assertEquals(attemptsBefore, SessionResult.attempts.keys) }
                    assertEquals(0, monitor.hits)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            imported?.takeIf { it != fixture && it.isFile }?.let(shelf::delete)
            shelf.delete(fixture)
        }
    }

    @Test fun savedNotePanelLoadsOnceAndShowsAcceptanceWithoutBlockingInstall() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val source = DistributionSource("note-fixture", PROVIDER_GITHUB, "https://github.com", 42, "fixture/panel", 0)
        val binding = ReleaseBinding("github-id|42", 81, 91, "app.apk", null)
        val target = ReleaseNotesTarget("fixture/panel", source, binding, "v1", "fixture-auth")
        val loads = java.util.concurrent.atomic.AtomicInteger()
        val result = NoteResult.Available(ReleaseNoteText("## 実機検収\n確認用の本文"))
        val failure = target.copy(tag = "v2")
        val load = { request: ReleaseNotesTarget ->
            val count = loads.incrementAndGet()
            if (request == failure && count == 2) NoteResult.Failed else result
        }
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            lateinit var activity: MainActivity
            lateinit var panel: ReleaseNotePanel
            fun mount(saved: Boolean, selection: ReleaseNotesTarget? = target) {
                scenario.onActivity {
                    activity = it
                    panel = ReleaseNotePanel(it, null, acceptanceExpanded = saved, load = load, autoFetch = saved) { selection }
                    val layout = android.widget.LinearLayout(it).apply {
                        orientation = android.widget.LinearLayout.VERTICAL
                        addView(panel.changes)
                        addView(android.widget.Button(it).apply { text = "標準インストーラで開く" })
                        addView(panel.acceptance)
                    }
                    it.setContentView(layout)
                    panel.refresh()
                }
            }
            try {
                mount(saved = false)
                awaitView(instrumentation, activity, "リリースノートを取得")
                assertEquals(0, loads.get())
                mount(saved = true, selection = null)
                awaitView(instrumentation, activity, "対象のリリースノートは確認できません。")
                assertEquals(0, loads.get())

                mount(saved = true)
                awaitView(instrumentation, activity, "標準インストーラで開く")
                awaitView(instrumentation, activity, "確認用の本文")
                scenario.onActivity {
                    val texts = visibleTexts(it.window.decorView)
                    assertTrue(texts.single { view -> view.text.toString() == "確認用の本文" }.isShown)
                    assertTrue(texts.single { view -> view.text.toString() == "標準インストーラで開く" }.isEnabled)
                }
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                scenario.onActivity { panel.refresh() }
                awaitView(instrumentation, activity, "確認用の本文")
                scenario.recreate()
                mount(saved = true)
                awaitView(instrumentation, activity, "確認用の本文")
                assertEquals(1, loads.get())

                mount(saved = true, selection = failure)
                awaitView(instrumentation, activity, "リリースノートを取得できませんでした。")
                scenario.onActivity { panel.refresh() }
                assertEquals(2, loads.get())
                scenario.onActivity {
                    visibleTexts(panel.changes).single { view -> view.text.toString() == "リリースノートを取得" }.performClick()
                }
                awaitView(instrumentation, activity, "確認用の本文")
                assertEquals(3, loads.get())
            } finally {
                releaseNoteRequests.discard(target.key, result)
                releaseNoteRequests.discard(failure.key, NoteResult.Failed)
                releaseNoteRequests.discard(failure.key, result)
            }
        }
    }

    @Test fun xizenPlainChangesAndDeviceAcceptanceAppearInBothNotePanelModes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val source = DistributionSource("xizen-note-fixture", PROVIDER_GITHUB, "https://github.com", 43,
            "xiaqui/xizen", 0)
        val binding = ReleaseBinding("github-id|43", 82, 92, "xizen.apk", null)
        val target = ReleaseNotesTarget("xiaqui/xizen", source, binding, "v2.9.10", "fixture-auth")
        val body = """
            ## リリースノート
            # XIZEN 2.9.10（versionCode 30）BoardのRoll描画軽量化
            Boardの全配色でRollの投影影を省きます。Color・Dark・Monoの鏡像はRoll中も1パスで描きます。半透明Casinoの深度・色パスは従来どおりです。Tile・FeltではRoll影が出ます。
            ## Xperia Z3 Tablet Compact・Xperia Z4 Tabletの実機検収
            1. Z3TCでColor × Boardの通常密度と高密度を試します。少し休止した直後の最初のRollと連続Rollについて、反応、着地、鏡像の目、白黒境界と接地感を旧2.9.9の記録・所感と比べます。Casino × Boardの透過・白い目・鏡像と、Color × Line／Tile／Feltの操作・外観も確認します。
            2. PauseでTimeを∞に設定してプレイへ戻り、条件を反映してからViewを開きます。旧版と同程度のGrid・密度・Zoom・Tilt・Rotate・向きに揃え、FPS・Frame平均／最大・CPU平均／最大を間隔を空けて複数回控えます。静止画面では鏡像の描画経路が従来と同じため、Roll時の差がViewの数値に現れない場合があります。Roll途中を止めたViewの値は補助指標です。入力から表示までの遅延やGPU完了時間を直接は測れません。
            3. Z4 Tabletでも外観と操作を確認します。端末・OS・版・source SHA・設定、確認できれば解像度とEGL構成、計測値とRoll体感を別々に記録します。

            2.9.10の実機検収は未実施です。旧版の比較には記録済みの実測・所感を使います。[2.9.9実測資料](https://github.com/xiaqui/xizen/blob/44daad7a3565f5b1d21c9404442d47e260e864db/docs/DEVICE_RENDER_MEASUREMENTS_2026-12-20_JA.md) · [TASK 26作業記録](docs/WORK_PROGRESS_TASK26.md)
        """.trimIndent()
        val result = NoteResult.Available(ReleaseNoteText(body))
        releaseNoteRequests.remember(target.key, result)
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            lateinit var activity: MainActivity
            fun mount(saved: Boolean) {
                scenario.onActivity {
                    activity = it
                    val notes = ReleaseNotePanel(it, "jp.xiaqui.xizen", acceptanceExpanded = saved,
                        load = { result }) { target }
                    it.setContentView(android.widget.LinearLayout(it).apply {
                        orientation = android.widget.LinearLayout.VERTICAL
                        addView(notes.changes)
                        addView(notes.acceptance)
                    })
                    notes.refresh()
                }
            }
            try {
                for (saved in listOf(false, true)) {
                    mount(saved)
                    awaitView(instrumentation, activity, "Boardの全配色でRollの投影影を省きます。Color・Dark・Monoの鏡像はRoll中も1パスで描きます。半透明Casinoの深度・色パスは従来どおりです。Tile・FeltではRoll影が出ます。")
                    awaitView(instrumentation, activity, "実機検収ポイント ${if (saved) "▲" else "▼"}")
                    if (!saved) scenario.onActivity {
                        visibleTexts(it.window.decorView).single { view ->
                            view.text.toString() == "実機検収ポイント ▼"
                        }.performClick()
                    }
                    val acceptance = body.substringAfter("の実機検収").trim()
                    awaitView(instrumentation, activity, acceptance)
                    scenario.onActivity {
                        assertTrue(visibleTexts(it.window.decorView).single { view ->
                            view.text.toString() == acceptance
                        }.isShown)
                    }
                }
            } finally {
                releaseNoteRequests.discard(target.key, result)
            }
        }
    }

    @Test fun explicitPrivateSavedInstallHandsOffOnlyOnceAcrossRecreation() {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 24)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val shelf = SavedShelf(context)
        val staged = File.createTempFile("explicit-entry-", ".apk", context.cacheDir)
        val file = try {
            File(context.applicationInfo.sourceDir).copyTo(staged, overwrite = true)
            shelf.save(staged, "explicit-entry.apk", Installation.describe(context, staged), "端末ファイル")
        } finally { staged.delete() }
        val settings = Installation.permissionSettings(context)
        val filter = android.content.IntentFilter(settings?.action ?: Intent.ACTION_INSTALL_PACKAGE).apply {
            if (settings != null) addDataScheme("package") else {
                addDataScheme("content")
                addDataType("application/vnd.android.package-archive")
            }
        }
        val monitor = instrumentation.addMonitor(filter,
            android.app.Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
        try {
            val intent = Intent(context, SavedActivity::class.java).putExtra("saved", file.name).putExtra("install", true)
            androidx.test.core.app.ActivityScenario.launch<SavedActivity>(intent).use { scenario ->
                scenario.recreate()
                lateinit var current: SavedActivity
                scenario.onActivity { current = it }
                awaitView(instrumentation, current, "標準インストーラで開く")
                repeat(200) {
                    if (monitor.hits == 0) Thread.sleep(25)
                }
                assertEquals(1, monitor.hits)
                scenario.recreate()
                scenario.onActivity { current = it }
                awaitView(instrumentation, current, "標準インストーラで開く")
                assertEquals(1, monitor.hits)
                assertTrue(file.isFile)
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            shelf.delete(file)
        }
    }

    private fun visibleTexts(view: android.view.View): List<android.widget.TextView> = when (view) {
        is android.widget.TextView -> listOf(view)
        is android.view.ViewGroup -> (0 until view.childCount).flatMap { visibleTexts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun awaitView(instrumentation: android.app.Instrumentation, activity: Activity, expected: String) {
        repeat(200) {
            var found = false
            instrumentation.runOnMainSync { found = visibleTexts(activity.window.decorView).any { it.text.toString() == expected } }
            if (found) return
            Thread.sleep(50)
        }
        fail("Missing UI text: $expected")
    }

    @Test fun resolvesArtifactAndVersionedApkLinks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (link in listOf("https://github.com/example/repo/actions/runs/1/artifacts/2",
            "https://github.com/example/repo/releases", "https://github.com/example/repo/releases/tag/v1",
            "https://example.org/app-1.2.3.apk")) {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(context.packageName)
            assertNotNull(context.packageManager.resolveActivity(view, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY))
        }
    }

    @Test fun diagnosticsHideTokensAndUnknownHosts() {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "APK https://secret.example/app.apk?token=private")
        val uri = Incoming.uri(intent)
        assertEquals("secret.example", uri?.host)
        val report = Incoming.diagnostics(intent, uri)
        assertFalse(report.contains("private"))
        assertFalse(report.contains("secret.example"))
    }
}
