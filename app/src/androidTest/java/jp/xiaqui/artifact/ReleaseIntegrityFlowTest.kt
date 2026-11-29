package jp.xiaqui.artifact

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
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
        var requests = 0
        val api = ForgejoProvider({ if (it == key) "fixture-token" else null }) { url ->
            object : HttpURLConnection(url) {
                override fun getResponseCode(): Int {
                    assertEquals("token fixture-token", getRequestProperty("Authorization"))
                    assertFalse(instanceFollowRedirects)
                    return if (url.path.endsWith("/checksum")) checksumCode else 200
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
        val source = DistributionSource(key, PROVIDER_FORGEJO, server, 817, repo, 0)
        val service = StoreService(context, catalog, forgejoOverride = api) { info.copy(code = info.code-1) }
        val integrity = service.integrity
        var file: File? = null
        val local = catalog.addSource(null, source, info)
        try {
            integrity.setRequired(key, true)
            service.refresh(local)
            val current = requireNotNull(catalog.get(local.repo))
            val release = current.visible.first()
            val asset = release.assets.single()
            assertEquals("取得成功", service.prepareUpdate(current) {})
            val saved = requireNotNull(service.saved(current, asset))
            file = saved
            assertEquals(2, requests)
            assertEquals(saved, StoreService(context, Catalog(context)).saved(current, asset))
            assertEquals(sha, SavedShelf(context).forInstall(saved) { sha256File(saved) })

            saved.appendBytes(byteArrayOf(1))
            assertNull(service.saved(current, asset))
            assertThrows(ImportFailure::class.java) { SavedShelf(context).forInstall(saved) { fail("must block installer") } }

            for (status in listOf(401, 403, 404)) {
                checksumCode = status
                val rejected = assertThrows(ChecksumFailure::class.java) { service.save(current, release, asset) }
                assertTrue(rejected.message.orEmpty().contains("HTTP $status"))
                assertNull(service.saved(current, asset))
            }
            showList = false
            integrity.setRequired(key, false)
            service.refresh(requireNotNull(catalog.get(local.repo)))
            assertTrue(requireNotNull(catalog.get(local.repo)).sources.single().error.contains(CHECKSUM_ERROR))
        } finally {
            file?.let(service::delete)
            integrity.setRequired(key, false)
            catalog.remove(local.repo)
        }
    }
}
