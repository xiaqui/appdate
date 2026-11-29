package jp.xiaqui.artifact

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL

@RunWith(AndroidJUnit4::class)
class ReleaseIntegrityFlowTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val filename = "Forge-Mobile-v0.7.0.apk"

    @Test fun forgejoChecksumProofSurvivesRestartAndBlocksAlteredSavedBytes() {
        val apk = File(context.applicationInfo.sourceDir)
        val info = Installation.describe(context, apk)
        val sha = sha256File(apk)
        val listBytes = "$sha  $filename\n".toByteArray()
        val catalog = Catalog(context)
        val repo = "checksum-fixture/forge"
        val server = "https://forge-checksum.example"
        val key = sourceIdentity(PROVIDER_FORGEJO, server, 817).key
        var showList = true
        var checksumCode = 200
        var binaryCode = 200
        var requests = 0
        val api = ForgejoProvider({ if (it == key) "fixture-token" else null }) { url ->
            object : HttpURLConnection(url) {
                private var authorization: String? = null
                override fun setRequestProperty(name: String, value: String) {
                    if (name == "Authorization") authorization = value
                }
                override fun getResponseCode(): Int {
                    assertEquals("token fixture-token", authorization)
                    assertFalse(instanceFollowRedirects)
                    return when {
                        url.path.endsWith("/checksum") -> checksumCode
                        url.path.endsWith("/binary") -> binaryCode
                        else -> 200
                    }
                }
                override fun getInputStream() = when {
                    url.path.endsWith("/binary") -> apk.inputStream()
                    url.path.endsWith("/checksum") -> listBytes.inputStream().also { requests++ }
                    else -> {
                        val list = if (showList) """,{"id":82,"name":"SHA256SUMS","size":${listBytes.size},"browser_download_url":"$server/attachments/checksum"}""" else ""
                        """[{"id":80,"tag_name":"fixture","assets":[{"id":81,"name":"$filename","size":${apk.length()},"browser_download_url":"$server/attachments/binary"}$list]}]""".byteInputStream()
                    }
                }
                override fun connect() {}
                override fun usingProxy() = false
                override fun disconnect() {}
            }
        }
        val github = GitHubReleases(SessionAuth().apply { use("checksum-fixture/backup", "github-token") }) { url ->
            object : HttpURLConnection(url) {
                private var authorization: String? = null
                override fun setRequestProperty(name: String, value: String) {
                    if (name == "Authorization") authorization = value
                }
                override fun getResponseCode(): Int {
                    assertEquals("api.github.com", url.host)
                    assertEquals("Bearer github-token", authorization)
                    return if (url.path.endsWith("/assets/91")) 200 else 503
                }
                override fun getInputStream() = apk.inputStream()
                override fun connect() {}
                override fun usingProxy() = false
                override fun disconnect() {}
            }
        }
        val source = DistributionSource(key, PROVIDER_FORGEJO, server, 817, repo, 0)
        val service = StoreService(context, catalog, github, api) { info.copy(code = info.code-1) }
        val integrity = service.integrity
        val files = mutableListOf<File>()
        val local = catalog.addSource(null, source, info)
        try {
            integrity.setRequired(key, true)
            service.refresh(local)
            val current = requireNotNull(catalog.get(local.repo))
            val release = current.visible.first()
            val asset = release.assets.single()
            assertEquals("取得成功", service.prepareUpdate(current) {})
            val saved = requireNotNull(service.saved(current, asset))
            files += saved
            assertEquals(2, requests)
            assertEquals(saved, StoreService(context, Catalog(context)).saved(current, asset))
            assertEquals(sha, SavedShelf(context).forInstall(saved) { sha256File(saved) })
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", saved)
            context.contentResolver.openFileDescriptor(uri, "r")!!.use { assertEquals(apk.length(), it.statSize) }

            saved.appendBytes(byteArrayOf(1))
            assertNull(service.saved(current, asset))
            assertThrows(ImportFailure::class.java) { SavedShelf(context).forInstall(saved) { fail("must block installer") } }
            assertThrows(FileNotFoundException::class.java) { context.contentResolver.openFileDescriptor(uri, "r")?.close() }
            if (android.os.Build.VERSION.SDK_INT == 23)
                assertThrows(ImportFailure::class.java) { stageMarshmallowInstall(context, saved) }

            for (status in listOf(401, 403, 404)) {
                checksumCode = status
                val rejected = assertThrows(ChecksumFailure::class.java) { service.save(current, release, asset) }
                assertTrue(rejected.message.orEmpty().contains("HTTP $status"))
                assertNull(service.saved(current, asset))
            }
            val backupKey = sourceIdentity(PROVIDER_GITHUB, "https://github.com", 818).key
            val other = ReleaseApk(91, filename, apk.length(), sha, sourceKey = backupKey, releaseId = 90)
            val backup = DistributionSource(backupKey, PROVIDER_GITHUB, "https://github.com", 818, "checksum-fixture/backup", 1,
                history = listOf(StoreRelease(90,"backup","2026",false,listOf(other),sourceKey=backupKey)),
                inspected = mapOf(other.identity() to info))
            val withBackup = catalog.addSource(current, backup, info)
            binaryCode = 503
            checksumCode = 503
            val fromBackup = service.save(withBackup, withBackup.visible.first(), withBackup.visible.first().assets.single())
            files += fromBackup
            assertEquals(sha, SavedShelf(context).forInstall(fromBackup) { sha256File(fromBackup) })
            assertEquals(2, requests)
            binaryCode = 200
            showList = false
            integrity.setRequired(key, false)
            service.refresh(requireNotNull(catalog.get(local.repo)), inspectApks = true)
            assertTrue(requireNotNull(catalog.get(local.repo)).sources.first { it.key == key }.error.contains(CHECKSUM_ERROR))
            assertThrows(ImportFailure::class.java) { SavedShelf(context).forInstall(fromBackup) { fail("list removal must invalidate proof") } }
            for (url in listOf("https://github.com/org/repo/releases/download/tag/app.apk",
                "https://release-assets.githubusercontent.com/github-production-release-asset-2e65be/test",
                "$server/attachments/binary"))
                assertThrows(ImportFailure::class.java) { integrity.checkUnboundUrl(URL(url)) }
        } finally {
            files.distinct().forEach(service::delete)
            integrity.setRequired(key, false)
            catalog.remove(local.repo)
        }
    }
}
