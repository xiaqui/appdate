package jp.xiaqui.artifact

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class PythonAcceptanceTest {
    private val pinned = "1".repeat(40)
    private val root = "2".repeat(40)
    private val scripts = "3".repeat(40)
    private val source = PythonSource.parse("fixtures/project", "scripts/blast.py")
    private val body = "print('fixture')\n".toByteArray()
    // git hash-object over body, independent of the implementation's digest calculation.
    private val blob = "4d1fa10c0fbd94f8edaf1454cb56524c9f17b1dd"

    private class SavedFile(var bytes: ByteArray) : PythonTarget {
        var writes = 0
        var failWrite: ((ByteArray) -> Unit)? = null
        override fun read() = bytes
        override fun write(bytes: ByteArray) {
            writes++
            this.bytes = bytes
            failWrite?.invoke(bytes)
        }
    }

    private class Backup : PythonBackup {
        var saved: ByteArray? = null
        override fun read() = saved
        override fun save(bytes: ByteArray) { saved = bytes }
        override fun clear() { saved = null }
    }

    private inner class GitFixture(private val auth: ReleaseAuth = SessionAuth()) {
        var commit = pinned
        var mode = "100644"
        var path = source.name
        var bytes = body
        var status = 200
        var redirect = false
        val requests = mutableListOf<Triple<String, String?, String?>>()
        val api = GitHubReleases(auth, connect = ::connect)

        private fun connect(url: URL) = object : HttpURLConnection(url) {
            override fun getResponseCode(): Int {
                assertEquals("https", url.protocol)
                assertEquals("api.github.com", url.host)
                assertNull(url.query)
                requests += Triple(url.path, getRequestProperty("Authorization"), getRequestProperty("Accept"))
                return if (url.path.endsWith(blob) && redirect) 302 else status
            }
            override fun getHeaderField(name: String?): String? =
                if (name == "Location") "https://other.example/anything" else null
            override fun getInputStream() = when (url.path) {
                "/repos/fixtures/project/git/commits/$pinned" ->
                    """{"sha":"$commit","tree":{"sha":"$root"}}""".byteInputStream()
                "/repos/fixtures/project/git/trees/$root" ->
                    """{"sha":"$root","truncated":false,"tree":[{"path":"scripts","mode":"040000","type":"tree","sha":"$scripts"}]}""".byteInputStream()
                "/repos/fixtures/project/git/trees/$scripts" ->
                    """{"sha":"$scripts","truncated":false,"tree":[{"path":"$path","mode":"$mode","type":"blob","sha":"$blob","size":${body.size}}]}""".byteInputStream()
                "/repos/fixtures/project/git/blobs/$blob" -> bytes.inputStream()
                else -> throw AssertionError("Unexpected request: ${url.path}")
            }
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun connect() {}
        }
    }

    @Test fun pinsCommitAndResolvesOnlyTheRegisteredPath() {
        val auth = object : ReleaseAuth {
            override fun tokenFor(repository: String) = "fixtureIndividual"
            override fun commonToken() = "fixtureCommon"
        }
        val fixture = GitFixture(auth)
        assertArrayEquals(body, fixture.api.python(source, pinned))
        assertEquals(listOf("commits/$pinned", "trees/$root", "trees/$scripts", "blobs/$blob"),
            fixture.requests.map { it.first.substringAfter("/git/") })
        assertTrue(fixture.requests.all { it.second == "Bearer fixtureIndividual" })
        assertEquals("application/vnd.github.raw+json", fixture.requests.last().third)
        val anonymous = GitFixture()
        assertArrayEquals(body, anonymous.api.python(source, pinned))
        assertTrue(anonymous.requests.all { it.second == null })
    }

    @Test fun commonAuthFallsBackToAnonymousButIndividualAuthDoesNot() {
        val rejected = object : ReleaseAuth {
            override fun tokenFor(repository: String): String? = null
            override fun commonToken() = "fixtureCommon"
        }
        val common = GitFixture(rejected).apply { status = 401 }
        assertThrows(ImportFailure::class.java) { common.api.python(source, pinned) }
        assertEquals(listOf("Bearer fixtureCommon", null), common.requests.map { it.second })
        val individual = GitFixture(object : ReleaseAuth {
            override fun tokenFor(repository: String) = "fixtureIndividual"
            override fun commonToken() = "fixtureCommon"
        }).apply { status = 401 }
        assertThrows(ImportFailure::class.java) { individual.api.python(source, pinned) }
        assertEquals(listOf("Bearer fixtureIndividual"), individual.requests.map { it.second })
    }

    @Test fun rejectsWrongPathsShaSymlinksRedirectAndCorruptBodies() {
        for (bad in listOf("../blast.py", "/blast.py", "other\\blast.py", "blast.txt"))
            assertThrows(ImportFailure::class.java) { PythonSource.parse("fixtures/project", bad) }
        val fixture = GitFixture()
        assertThrows(ImportFailure::class.java) { fixture.api.python(source, "main") }
        assertTrue(fixture.requests.isEmpty())
        listOf<GitFixture.() -> Unit>(
            { commit = "4".repeat(40) },
            { path = "different.py" },
            { mode = "120000" },
            { redirect = true },
            { bytes = body.copyOf(body.size - 1) },
            { bytes = body.copyOf().apply { this[0] = 0 } },
        ).forEach { defect ->
            val failing = GitFixture().apply(defect)
            assertThrows(ImportFailure::class.java) { failing.api.python(source, pinned) }
            assertTrue(failing.requests.size in 1..4)
        }
    }

    @Test fun cancellationDoesNotCrossTheStartOfSaving() {
        val fixture = GitFixture()
        val cancellation = PythonCancellation()
        assertThrows(InterruptedException::class.java) {
            fixture.api.python(source, pinned) {
                if (fixture.requests.size >= 2) assertTrue(cancellation.cancel())
                cancellation.check()
            }
        }
        assertEquals(2, fixture.requests.size)
        assertThrows(InterruptedException::class.java) { cancellation.beginSave() }
        val saving = PythonCancellation()
        saving.beginSave()
        assertFalse(saving.cancel())
    }

    @Test fun savesOnlyAfterBackupAndRestoresOnWriteOrReadbackFailure() {
        val original = "normal test.py".toByteArray()
        val backup = Backup()
        val file = SavedFile(original)
        replacePython(file, backup, original, body)
        assertArrayEquals(body, file.bytes)
        assertNull(backup.read())
        replacePython(file, backup, body, body)
        assertEquals(1, file.writes)
        assertThrows(ImportFailure::class.java) { replacePython(file, backup, original, body) }
        for (throws in listOf(false, true)) {
            file.bytes = original
            file.failWrite = { written ->
                if (written.contentEquals(body)) {
                    assertArrayEquals(original, backup.read())
                    file.bytes = body.copyOf(3)
                    if (throws) throw IOException("simulated interrupted write")
                }
            }
            assertThrows(IOException::class.java) { replacePython(file, backup, original, body) }
            assertArrayEquals(original, file.bytes)
            assertNull(backup.read())
        }
    }

    @Test fun savedStateFailureRestoresThePreviousFile() {
        val original = "normal test.py".toByteArray()
        val file = SavedFile(original)
        val backup = Backup()
        assertThrows(IOException::class.java) {
            replacePython(file, backup, original, body) {
                assertArrayEquals(body, file.bytes)
                assertArrayEquals(original, backup.read())
                throw IOException("fixture state commit failure")
            }
        }
        assertArrayEquals(original, file.bytes)
        assertNull(backup.read())
    }

    @Test fun recoveryWaitsUntilTheSavedStateCanBeReconciled() {
        val previous = "normal test.py".toByteArray()
        val target = SavedFile(body)
        val backup = Backup().apply { save(previous) }
        assertThrows(ImportFailure::class.java) {
            recoverPython(target, backup) { throw IOException("fixture persisted state failure") }
        }
        assertEquals(0, target.writes)
        assertArrayEquals(body, target.bytes)
        assertArrayEquals(previous, backup.read())
        assertTrue(recoverPython(target, backup) { bytes ->
            assertArrayEquals(previous, bytes)
            assertEquals(0, target.writes)
        })
        assertArrayEquals(previous, target.bytes)
        assertNull(backup.read())
    }

    @Test fun permissionLossKeepsRecoveryBytesForAnotherAttempt() {
        val original = "normal test.py".toByteArray()
        val file = SavedFile(original)
        val backup = Backup()
        file.failWrite = {
            file.bytes = body.copyOf(3)
            throw SecurityException("fixture revocation")
        }
        assertThrows(ImportFailure::class.java) { replacePython(file, backup, original, body) }
        assertArrayEquals(original, backup.read())
        file.failWrite = null
        recoverPython(file, backup)
        assertArrayEquals(original, file.bytes)
        assertNull(backup.read())
    }

    @Test fun acceptsOnlyTheExactLocalDownloadDocument() {
        val root = "/storage/emulated/0/Download"
        val authority = "com.android.externalstorage.documents"
        assertTrue(isDownloadDocument(authority, "primary:Download/blast.py", root, source.name))
        assertTrue(isDownloadDocument("com.android.providers.downloads.documents", "raw:$root/blast.py", root, source.name))
        for (other in listOf("primary:Documents/blast.py", "primary:Download/sub/blast.py",
                "primary:Download/blast (1).py", "primary:Download/Blast.py"))
            assertFalse(isDownloadDocument(authority, other, root, source.name))
        assertFalse(isDownloadDocument("arbitrary.provider", "primary:Download/blast.py", root, source.name))
    }
}
