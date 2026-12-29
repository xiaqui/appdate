package jp.xiaqui.artifact

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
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
    private val pinned = "1".repeat(40)
    private val tree = "2".repeat(40)
    private val future = "3".repeat(40)
    private val futureTree = "4".repeat(40)
    private val futurePython = "print('new commit')\n"
    private val futureBlob = "8cf87e1ffaaa89a7dfa6d4f1a18e96b9b4b4de16"
    private val blob = "4d1fa10c0fbd94f8edaf1454cb56524c9f17b1dd"

    @Test fun verifiesSaveDeduplicatesAfterReopenAndKeepsGrantNarrow() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val file = File(app.filesDir, "fixture-blast.py").apply { writeText(original) }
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
        var httpStatus = 200
        val api = GitHubReleases(SessionAuth(), connect = { url -> object : HttpURLConnection(url) {
            override fun getResponseCode(): Int { requests++; return httpStatus }
            override fun getInputStream() = when {
                url.path.endsWith("/commits/$pinned") -> commitResponse(pinned, tree)
                url.path.endsWith("/commits/$future") -> commitResponse(future, futureTree)
                url.path.endsWith("/trees/$tree") -> treeResponse(tree, blob, python.length)
                url.path.endsWith("/trees/$futureTree") -> treeResponse(futureTree, futureBlob, futurePython.length)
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
        lateinit var opened: Pair<FileDescriptor, File>

        @JvmStatic @Implementation fun fstat(fd: FileDescriptor): StructStat {
            assertSame(opened.first, fd)
            return StructStat(1, 1, OsConstants.S_IFREG, 1, 0, 0, 0, opened.second.length(), 0, 0, 0, 0, 0)
        }

        @JvmStatic @Implementation fun pwrite(fd: FileDescriptor, bytes: ByteArray, offset: Int, count: Int, fileOffset: Long): Int {
            assertSame(opened.first, fd)
            RandomAccessFile(opened.second, "rw").use { file ->
                file.seek(fileOffset)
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
