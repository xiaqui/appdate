package jp.xiaqui.artifact

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import android.util.AtomicFile
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileDescriptor
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23, 35], application = Application::class, shadows = [PythonFixtureOs::class])
class PythonDownloadsFixture {
    private val authority = "com.android.externalstorage.documents"
    private val uri = DocumentsContract.buildDocumentUri(authority, "primary:Download/blast.py")
    private val original = "existing download\n"
    private val python = "print('fixture')\n"
    private val pinned = "a1".repeat(20)
    private val tree = "2".repeat(40)
    private val future = "b3".repeat(20)
    private val futureTree = "4".repeat(40)
    private val futurePython = "print('new commit')\n"
    private val futureBlob = "8cf87e1ffaaa89a7dfa6d4f1a18e96b9b4b4de16"
    private val blob = "4d1fa10c0fbd94f8edaf1454cb56524c9f17b1dd"

    @Test fun verifiesSaveDeduplicatesAfterReopenAndKeepsGrantNarrow() = scenario(null)
    @Test fun createsFromFormAndUpdatesFromList() = scenario(true)
    @Test fun overwritesFromFormAndUpdatesFromList() = scenario(false)

    private val commitUrl = "https://github.com/fixtures/project/commit/"
    @Test fun shortThenUrl() = scenario(true, first = pinned.take(7).uppercase(), next = commitUrl + future.take(39))
    @Test fun urlThenShort() = scenario(false, first = commitUrl + pinned, next = future.take(7).uppercase())

    @Test fun readsLegacyStateWithoutRewritingIt() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = app.getSharedPreferences("python-acceptance-v1", Context.MODE_PRIVATE)
        val old = JSONObject().put("repo", "fixtures/project").put("path", "tools/blast.py")
            .put("uri", uri.toString()).put("commit", pinned).put("sha256", pythonDigest(python.toByteArray())).toString()
        assertTrue(prefs.edit().putString("file:blast.py", old).commit())
        val row = PythonDownloads(app).registrations().single()
        assertEquals(uri, row.uri)
        assertEquals("tools/blast.py", row.source.path)
        assertEquals(pinned, row.commit)
        assertTrue(displayedLabels().contains("保存済みSHA\n$pinned"))
        assertEquals(old, prefs.getString("file:blast.py", null))
    }

    private enum class Fault { WRITE, READ_BACK, REVOKE, STOP }
    private class SimulatedStop : Error()

    @Test fun firstOverwriteRestoresAfterPartialWrite() = scenario(false, Fault.WRITE)
    @Test fun firstOverwriteRestoresAfterReadFailure() = scenario(false, Fault.READ_BACK)
    @Test fun firstOverwriteKeepsBackupUntilReauthorized() = scenario(false, Fault.REVOKE)
    @Test fun firstOverwriteRecoversAfterInterruptedWrite() = scenario(false, Fault.STOP)

    private fun scenario(create: Boolean?, fault: Fault? = null, first: String = pinned, next: String = future) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val file = File(app.filesDir, "fixture-blast.py").apply { writeText(original) }
        var written = false
        var injected = false
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "text/plain"
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
                MatrixCursor(projection!!).apply { addRow(arrayOf("blast.py", DocumentsContract.Document.FLAG_SUPPORTS_WRITE)) }
            override fun insert(uri: Uri, values: ContentValues?): Uri? = throw AssertionError("unexpected create")
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw AssertionError("unexpected delete")
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
                throw AssertionError("unexpected rename")
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
                assertEquals(this@PythonDownloadsFixture.uri, uri)
                if (mode == "rw" && !written && fault != null) {
                    val prefs = app.getSharedPreferences("python-acceptance-v1", Context.MODE_PRIVATE)
                    val provisional = JSONObject(prefs.getString("file:blast.py", null)!!)
                    assertEquals(uri.toString(), provisional.getString("uri"))
                    assertEquals("", provisional.getString("commit"))
                    assertEquals("", provisional.getString("sha256"))
                    written = true
                }
                if (fault != null && written && mode == "r") {
                    if (!injected && fault != Fault.WRITE) {
                        injected = true
                        assertEquals(python, file.readText())
                        when (fault) {
                            Fault.READ_BACK -> throw java.io.FileNotFoundException("read-back failed")
                            Fault.REVOKE -> app.contentResolver.releasePersistableUriPermission(uri, PYTHON_GRANT)
                            // Bypass exception rollback at the first read after the synced write.
                            Fault.STOP -> throw SimulatedStop()
                            else -> error("unexpected fault")
                        }
                    }
                    if (fault == Fault.REVOKE && app.contentResolver.persistedUriPermissions.none { it.uri == uri })
                        throw SecurityException("grant revoked")
                }
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode)).also {
                    if (mode == "rw") PythonFixtureOs.opened = it.fileDescriptor to file
                }
            }
        }
        val info = ProviderInfo().apply {
            authority = this@PythonDownloadsFixture.authority
            packageName = app.packageName
            name = "fixture.DownloadProvider"
            applicationInfo = app.applicationInfo
            exported = true
            grantUriPermissions = true
        }
        provider.attachInfo(app, info)
        val pm = shadowOf(app.packageManager)
        pm.addOrUpdateProvider(info)
        pm.addIntentFilterForProvider(ComponentName(info.packageName, info.name), IntentFilter(DocumentsContract.PROVIDER_INTERFACE))
        ShadowContentResolver.registerProviderInternal(authority, provider)

        var requests = 0
        var disconnected = false
        var httpStatus = 200
        var cancelDuringLookup: PythonCancellation? = null
        var resolution: String? = null
        val api = GitHubReleases(SessionAuth(), connect = { url -> object : HttpURLConnection(url) {
            override fun getResponseCode(): Int { requests++; return httpStatus }
            override fun getInputStream() = when {
                url.path.startsWith("/repos/fixtures/project/commits/") -> {
                    cancelDuringLookup?.cancel()
                    val prefix = url.path.substringAfterLast('/')
                    (resolution ?: listOf(pinned, future).single { it.startsWith(prefix) }).byteInputStream()
                }
                url.path.endsWith("/commits/$pinned") -> commitResponse(pinned, tree)
                url.path.endsWith("/commits/$future") -> commitResponse(future, futureTree)
                url.path.endsWith("/trees/$tree") -> treeResponse(tree, blob, python.length)
                url.path.endsWith("/trees/$futureTree") -> treeResponse(futureTree, futureBlob, futurePython.length)
                url.path.endsWith("/blobs/$blob") && disconnected -> throw java.io.IOException("fixture disconnect")
                url.path.endsWith("/blobs/$blob") -> python.byteInputStream()
                url.path.endsWith("/blobs/$futureBlob") -> futurePython.byteInputStream()
                else -> error(url.path)
            }
            override fun disconnect() {}
            override fun connect() {}
            override fun usingProxy() = false
        } })
        val source = PythonSource.parse("fixtures/project", "blast.py")
        val appdate = PythonDownloads(app, api)
        if (fault != null) {
            if (fault == Fault.WRITE) PythonFixtureOs.failPartialWrite = {
                injected = true
                throw java.io.IOException("partial write")
            }
            try {
                exerciseFirstFailure(app, api, file, source, fault)
                assertTrue("fault must occur after the first write started", written && injected)
            } finally {
                PythonFixtureOs.failPartialWrite = null
            }
            return
        }
        fun rejectLookup(entry: PythonRegistration?) {
            fun lookup(cancel: PythonCancellation = PythonCancellation()) {
                val input = commitUrl + future.take(7)
                if (entry == null) appdate.prepare(source, input, cancel)
                else appdate.fetch(entry, input, cancel)
            }
            val before = file.readText()
            val count = requests
            for (code in listOf(404, 422, 500)) {
                httpStatus = code
                assertThrows(ImportFailure::class.java) { lookup() }
            }
            httpStatus = 200
            resolution = pinned
            assertThrows(ImportFailure::class.java) { lookup() }
            resolution = null
            val cancel = PythonCancellation()
            cancelDuringLookup = cancel
            assertThrows(InterruptedException::class.java) { lookup(cancel) }
            cancelDuringLookup = null
            assertEquals(count + 5, requests)
            assertEquals(before, file.readText())
            assertEquals(entry?.commit, appdate.registrations().singleOrNull()?.commit)
            assertEquals(entry?.digest, appdate.registrations().singleOrNull()?.digest)
            assertTrue(shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.isEmpty())
        }
        if (create != null) {
            rejectLookup(null)
            httpStatus = 500
            assertThrows(ImportFailure::class.java) { appdate.prepare(source, pinned, PythonCancellation()) }
            assertTrue(appdate.registrations().isEmpty())
            assertEquals(original, file.readText())
            httpStatus = 200
            disconnected = true
            val failure = runCatching { appdate.prepare(source, pinned, PythonCancellation()) }.exceptionOrNull()
            assertTrue(failure is ImportFailure || failure is java.io.IOException)
            assertTrue(appdate.registrations().isEmpty())
            assertEquals(original, file.readText())
            disconnected = false
            val prepared = appdate.prepare(source, pinned, PythonCancellation())
            assertThrows(ImportFailure::class.java) { appdate.firstSave(prepared, uri, PYTHON_GRANT, true) }
            assertTrue(appdate.registrations().isEmpty())
            assertEquals(original, file.readText())
            return exerciseForm(app, api, file, create, first, next)
        }
        assertThrows(ImportFailure::class.java) { appdate.bind(source, uri, 0) }
        // A replacement Activity opens while the previous screen's worker is still saving.
        val replacement = Robolectric.buildActivity(PythonAcceptanceActivity::class.java).setup()
        appdate.bind(source, uri, PYTHON_GRANT)
        assertEquals(listOf(uri), app.contentResolver.persistedUriPermissions.map { it.uri })
        val entry = appdate.registrations().single()
        httpStatus = 500
        assertThrows(ImportFailure::class.java) { appdate.fetch(entry, pinned, PythonCancellation()) }
        assertEquals(original, file.readText())
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        val notifications = shadowOf(notificationManager)
        assertTrue(notifications.allNotifications.isEmpty())
        httpStatus = 200
        assertTrue(PythonDownloads.worker.submit<Boolean> {
            appdate.fetch(entry, pinned, PythonCancellation()).contains(pinned)
        }.get())
        assertEquals(python, file.readText())
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(pinned, PythonDownloads(app, api).registrations().single().commit)
        assertTrue("replacement screen missing saved registration",
            labels(replacement.get().window.decorView).any { it.contains(pinned) })
        replacement.pause().stop().destroy()
        assertEquals("Python検収準備完了",
            notifications.allNotifications.single().extras.getString(Notification.EXTRA_TITLE))
        notificationManager.cancelAll()

        val reopened = PythonDownloads(app, api)
        val saved = reopened.registrations().single()
        assertEquals(pinned, saved.commit)
        rejectLookup(saved)
        val initial = requests
        reopened.fetch(saved, commitUrl + pinned, PythonCancellation())
        assertEquals(initial, requests)
        reopened.fetch(saved, commitUrl + pinned.take(7), PythonCancellation())
        assertEquals(initial + 1, requests)
        val count = requests
        assertTrue(reopened.fetch(saved, pinned, PythonCancellation()).contains("保存済み"))
        assertEquals(count, requests)
        assertTrue(notifications.allNotifications.isEmpty())
        file.writeText("locally corrupted")
        reopened.fetch(saved, pinned, PythonCancellation())
        assertEquals(count + 3, requests)
        assertEquals(python, file.readText())
        assertTrue(notifications.allNotifications.isEmpty())
        // Persist the exact interruption window: new document and metadata, old bytes still in the journal.
        val recovery = File(app.noBackupFilesDir, "python-recovery").apply { mkdirs() }
        val journal = AtomicFile(File(recovery, pythonDigest(source.key.toByteArray(Charsets.UTF_8))))
        journal.startWrite().let { stream ->
            stream.write(python.toByteArray())
            journal.finishWrite(stream)
        }
        file.writeText(futurePython)
        val prefs = app.getSharedPreferences("python-acceptance-v1", Context.MODE_PRIVATE)
        val interrupted = JSONObject(prefs.getString("file:${source.key}", null)!!)
            .put("commit", future).put("sha256", pythonDigest(futurePython.toByteArray()))
        assertTrue(prefs.edit().putString("file:${source.key}", interrupted.toString()).commit())
        notificationManager.notify("python:${source.key}", 1,
            NotificationCompat.Builder(app, "python-acceptance").setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Prior readiness fixture").build())
        assertEquals(1, notifications.allNotifications.size)

        val recreated = PythonDownloads(app, api)
        val pending = recreated.registrations().single()
        assertTrue(pending.recoveryPending)
        assertEquals("", pending.commit)
        val pendingLabels = displayedLabels()
        assertTrue(pendingLabels.contains("中断した保存の復旧待ち"))
        assertFalse(pendingLabels.any { it.contains(future) })
        assertThrows(ImportFailure::class.java) { recreated.fetch(pending, future, PythonCancellation()) }
        assertTrue(recreated.recover(pending))
        assertEquals(python, file.readText())
        assertFalse(journal.baseFile.exists())
        val restored = PythonDownloads(app, api).registrations().single()
        assertFalse(restored.recoveryPending)
        assertEquals("", restored.commit)
        assertEquals("", restored.digest)
        assertFalse(displayedLabels().any { it.contains("保存済みSHA") || it.contains(future) })
        assertEquals(count + 3, requests)
        assertTrue(notifications.allNotifications.isEmpty())

        // Reacquiring the previously notified SHA verifies the actual file but does not re-alert.
        recreated.fetch(restored, pinned, PythonCancellation())
        assertEquals(count + 6, requests)
        assertTrue(notifications.allNotifications.isEmpty())
        // The interrupted SHA is fetched and saved before its first readiness notification.
        recreated.fetch(restored, future, PythonCancellation())
        assertEquals(count + 9, requests)
        assertEquals(futurePython, file.readText())
        assertEquals(future, recreated.registrations().single().commit)
        assertTrue(displayedLabels().any { it.contains(future) })
        assertTrue(notifications.allNotifications.single().extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            .toString().contains(future))
        notificationManager.cancelAll()
        recreated.fetch(restored, future, PythonCancellation())
        assertEquals(count + 9, requests)
        assertTrue(notifications.allNotifications.isEmpty())

        app.contentResolver.releasePersistableUriPermission(uri, PYTHON_GRANT)
        assertThrows(ImportFailure::class.java) { recreated.fetch(restored, future, PythonCancellation()) }
        assertEquals(count + 9, requests)
        assertEquals(futurePython, file.readText())
    }

    private fun exerciseFirstFailure(app: Application, api: GitHubReleases, file: File,
        source: PythonSource, fault: Fault) {
        val service = PythonDownloads(app, api)
        val prepared = service.prepare(source, pinned, PythonCancellation())
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        val journal = AtomicFile(File(File(app.noBackupFilesDir, "python-recovery"),
            pythonDigest(source.key.toByteArray(Charsets.UTF_8))))
        val expected = if (fault == Fault.STOP) SimulatedStop::class.java else java.io.IOException::class.java
        assertThrows(expected) { service.firstSave(prepared, uri, PYTHON_GRANT, create = false) }

        fun assertNoSuccess() {
            assertFalse(displayedLabels().any { it.contains("保存済みSHA") || it.contains(pinned) || it.contains("保存と照合が完了") })
            assertTrue(notifications.allNotifications.isEmpty())
        }
        assertNoSuccess()
        val reopened = PythonDownloads(app, api)
        if (fault == Fault.REVOKE || fault == Fault.STOP) {
            val pending = reopened.registrations().single()
            assertTrue(pending.recoveryPending)
            assertEquals(uri, pending.uri)
            assertEquals(source.repo, pending.source.repo)
            assertEquals(source.path, pending.source.path)
            assertEquals("", pending.commit)
            assertTrue(displayedLabels().contains("中断した保存の復旧待ち"))
            assertArrayEquals(original.toByteArray(), journal.readFully())
            assertEquals(python, file.readText())
            if (fault == Fault.REVOKE) {
                assertTrue(app.contentResolver.persistedUriPermissions.isEmpty())
                assertThrows(ImportFailure::class.java) { reopened.recover(pending) }
                assertArrayEquals(original.toByteArray(), journal.readFully())
                reopened.bind(source, uri, PYTHON_GRANT)
            }
            assertTrue(reopened.recover(pending))
            val restored = PythonDownloads(app, api).registrations().single()
            assertFalse(restored.recoveryPending)
            assertEquals("", restored.commit)
            assertEquals("", restored.digest)
            assertTrue(displayedLabels().contains("未保存"))
            assertNoSuccess()
            assertEquals(original, file.readText())
            assertFalse(journal.baseFile.exists())
            reopened.fetch(restored, pinned, PythonCancellation())
        } else {
            assertEquals(original, file.readText())
            assertFalse(journal.baseFile.exists())
            assertTrue(reopened.registrations().isEmpty())
            assertTrue(app.contentResolver.persistedUriPermissions.isEmpty())
            reopened.firstSave(reopened.prepare(source, pinned, PythonCancellation()), uri, PYTHON_GRANT, false)
        }
        val saved = PythonDownloads(app, api).registrations().single()
        assertEquals(python, file.readText())
        assertEquals(pinned, saved.commit)
        assertEquals(pythonDigest(python.toByteArray()), saved.digest)
        assertTrue(displayedLabels().contains("保存済みSHA\n$pinned"))
        assertTrue(notifications.allNotifications.single().extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            .toString().contains(pinned))
        app.getSystemService(NotificationManager::class.java).cancelAll()
        reopened.fetch(saved, pinned, PythonCancellation())
        assertTrue(notifications.allNotifications.isEmpty())
    }

    private fun exerciseForm(app: Application, api: GitHubReleases, file: File, create: Boolean, first: String, next: String) {
        val service = PythonDownloads(app, api)
        val controller = Robolectric.buildActivity(PythonAcceptanceActivity::class.java).setup()
        val screen = controller.get()
        val current = PythonAcceptanceActivity::class.java.getDeclaredMethod("getDownloads")
            .apply { isAccessible = true }.invoke(screen)
        PythonDownloads::class.java.getDeclaredField("api").apply { isAccessible = true }.set(current, api)
        fun texts(view: View): List<TextView> = when (view) {
            is TextView -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
            else -> emptyList()
        }
        fun idle() {
            PythonDownloads.worker.submit {}.get(10, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        fun click(name: String) {
            assertTrue(texts(screen.window.decorView).single { it.text.toString() == name }.performClick())
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        fun dialog(values: List<String>, positive: Boolean, rejected: Boolean = false) {
            val alert = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
            val fields = texts(alert.window!!.decorView).filterIsInstance<android.widget.EditText>()
            assertEquals(values.size, fields.size)
            fields.zip(values).forEach { (field, value) -> field.setText(value) }
            alert.getButton(if (positive) -1 else -3).performClick()
            idle()
            if (rejected) {
                assertTrue(alert.isShowing)
                assertNotNull(fields.last().error)
            }
        }
        fun select(result: Uri?) {
            click("Pythonファイルを登録")
            dialog(listOf("fixtures/project", "blast.py", "https://github.com/other/project/commit/$pinned"),
                create, rejected = true)
            dialog(listOf("fixtures/project", "blast.py", first), create)
            val picker = shadowOf(screen).nextStartedActivityForResult.intent
            assertEquals(if (create) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT, picker.action)
            if (create) assertEquals("blast.py", picker.getStringExtra(Intent.EXTRA_TITLE))
            if (result == uri && create) assertTrue(file.createNewFile()) // OS creates only after confirmation
            shadowOf(screen).receiveResult(picker, if (result == null) 0 else -1, Intent().setData(result).addFlags(PYTHON_GRANT))
            idle()
        }
        if (create) assertTrue(file.delete())
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        for (invalid in listOf(null, "primary:Download/blast (1).py", "primary:Documents/blast.py")) {
            select(invalid?.let { DocumentsContract.buildDocumentUri(authority, it) })
            assertTrue(service.registrations().isEmpty())
            assertTrue(notifications.allNotifications.isEmpty())
            assertFalse(labels(screen.window.decorView).any { it.contains("保存と照合が完了") })
            if (create) assertFalse(file.exists()) else assertEquals(original, file.readText())
        }
        select(uri)
        assertEquals(python, file.readText())
        val entry = PythonDownloads(app, api).registrations().single()
        assertEquals(pinned, entry.commit)
        assertEquals(pythonDigest(file.readBytes()), entry.digest)
        assertTrue(labels(screen.window.decorView).any { it.contains(entry.digest) })
        val message = notifications.allNotifications.single().extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        assertTrue(message.contains(pinned) && message.contains(entry.digest))
        assertEquals(uri, entry.uri)
        assertEquals("fixtures/project", entry.source.repo)
        assertTrue(labels(screen.window.decorView).contains("保存済みSHA\n$pinned"))
        assertEquals(1, notifications.allNotifications.size)
        assertThrows(ImportFailure::class.java) {
            service.prepare(PythonSource.parse("fixtures/other", "dir/blast.py"), future, PythonCancellation())
        }
        click("SHA・コミットURLで取得")
        dialog(listOf("https://user@github.com/fixtures/project/commit/$future"), true, rejected = true)
        assertEquals(python, file.readText())
        assertEquals(pinned, service.registrations().single().commit)
        dialog(listOf(next), true)
        assertEquals(futurePython, file.readText())
        assertTrue(labels(screen.window.decorView).contains("保存済みSHA\n$future"))
        controller.pause().stop().destroy()
        assertTrue(displayedLabels().contains("保存済みSHA\n$future"))
    }

    private fun commitResponse(sha: String, tree: String) =
        """{"sha":"$sha","tree":{"sha":"$tree"}}""".byteInputStream()

    private fun treeResponse(tree: String, blob: String, size: Int) =
        """{"sha":"$tree","truncated":false,"tree":[{"path":"blast.py","mode":"100644","type":"blob","sha":"$blob","size":$size}]}""".byteInputStream()

    private fun labels(view: View): List<String> = when (view) {
            is TextView -> listOf(view.text.toString())
            is ViewGroup -> (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
            else -> emptyList()
        }

    private fun displayedLabels(): List<String> {
        val controller = Robolectric.buildActivity(PythonAcceptanceActivity::class.java).setup()
        return try { labels(controller.get().window.decorView) } finally { controller.pause().stop().destroy() }
    }
}

@Implements(Os::class)
class PythonFixtureOs {
    companion object {
        var failPartialWrite: (() -> Nothing)? = null
        lateinit var opened: Pair<FileDescriptor, File>

        @JvmStatic @Implementation fun fstat(fd: FileDescriptor): StructStat {
            assertSame(opened.first, fd)
            return StructStat(1, 1, OsConstants.S_IFREG, 1, 0, 0, 0, opened.second.length(), 0, 0, 0, 0, 0)
        }

        @JvmStatic @Implementation fun pwrite(fd: FileDescriptor, bytes: ByteArray, offset: Int, count: Int, fileOffset: Long): Int {
            assertSame(opened.first, fd)
            RandomAccessFile(opened.second, "rw").use { file ->
                file.seek(fileOffset)
                failPartialWrite?.let { fail ->
                    failPartialWrite = null
                    file.write(bytes, offset, 3)
                    fail()
                }
                file.write(bytes, offset, count)
            }
            return count
        }

        @JvmStatic @Implementation fun ftruncate(fd: FileDescriptor, length: Long) {
            assertSame(opened.first, fd)
            RandomAccessFile(opened.second, "rw").use { it.setLength(length) }
        }
    }
}
