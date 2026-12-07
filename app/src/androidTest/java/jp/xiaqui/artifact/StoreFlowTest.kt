package jp.xiaqui.artifact

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class StoreFlowTest {
    @Test fun metadataRefreshRetainsOnlyMatchingInspectedContentAcrossAuthChanges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog(context)
        val repo = "fixtures/retention-${System.nanoTime()}"
        val vault = StoredAuth(context)
        val apk = File(context.applicationInfo.sourceDir)
        var digest = sha256File(apk)
        var attachment = ""
        var metadata = 0
        var transfers = 0
        val api = GitHubReleases(vault) { url -> object : HttpURLConnection(url) {
            override fun getResponseCode() = 200
            override fun getInputStream(): java.io.InputStream {
                if (url.path.endsWith("/assets/2")) { transfers++; return apk.inputStream() }
                metadata++
                return """[{"id":1,"tag_name":"v1","published_at":"2026","assets":[{"name":"demo.apk","size":${apk.length()},"id":2,"digest":"sha256:$digest"}$attachment]}]""".byteInputStream()
            }
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun connect() {}
        } }
        val service = StoreService(context, catalog, api)
        val reg = catalog.register(null, repo, false)
        fun current() = requireNotNull(catalog.get(repo))
        try {
            service.refresh(reg)
            val info = current().inspected.values.single()
            catalog.update(current()) { it.copy(freshnessContext = "") }
            service.refresh(current(), inspectApks = false)
            assertEquals(info, current().inspected.values.single())
            val source = catalog.sources(current()).single()
            catalog.update(current()) { it.copy(sources = listOf(source)) }
            service.refresh(current(), inspectApks = false)
            assertTrue(current().sourceSelectionCurrent)
            vault.use(repo, "fixtureReRegistered")
            service.refresh(current(), inspectApks = false)
            assertEquals(info, current().sources.single().inspected.values.single())
            assertTrue(current().sourceSelectionCurrent)
            val verified = current()
            attachment = """,{"id":3,"name":"SHA256SUMS","size":80}"""
            service.refresh(verified, inspectApks = false)
            assertTrue(current().sources.single().inspected.isEmpty())
            assertFalse(current().sourceSelectionCurrent)
            catalog.update(current()) { verified.copy(revision = it.revision) }
            attachment = ""
            digest = "a".repeat(64)
            service.refresh(current(), inspectApks = false)
            assertTrue(current().sources.single().inspected.isEmpty())
            assertFalse(current().sourceSelectionCurrent)
            assertEquals(6, metadata)
            assertEquals(1, transfers)
        } finally { vault.forget(repo); catalog.remove(repo) }
    }

    @Test fun independentChecksRefreshEverySourceBeforeAndAfterCredentialChange() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog(context)
        val vault = StoredAuth(context)
        val seen = mutableListOf<String>()
        val api = GitHubReleases(vault) { url -> object : HttpURLConnection(url) {
            override fun getResponseCode(): Int { seen += url.path; return 200 }
            override fun getInputStream() = "[]".byteInputStream()
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun connect() {}
        } }
        fun source(id: Long) = DistributionSource(sourceIdentity(PROVIDER_GITHUB, "https://github.com", id).key,
            PROVIDER_GITHUB, "https://github.com", id, "fixtures/fresh$id", id.toInt())
        val first = source(8041)
        val other = source(8042)
        val reg = catalog.register(null, first.repository, true)
        try {
            catalog.update(reg) { it.copy(sources = listOf(first, other)) }
            val both = requireNotNull(catalog.get(reg.repo))
            val service = StoreService(context, catalog, api)
            service.refresh(both, inspectApks = false)
            assertEquals(2, seen.size)
            seen.clear()
            fun startup() = service.refresh(requireNotNull(catalog.get(reg.repo)), inspectApks = false)
            startup()
            assertEquals(2, seen.size)
            seen.clear()
            vault.use(first.repository, "fixtureNewCredential")
            startup()
            assertEquals(listOf(first, other).map { "/repos/${it.repository}/releases" }, seen)
        } finally { vault.forget(first.repository); catalog.remove(reg.repo) }
    }

    @Test fun successfulNewReleaseSurvivesFailedInspectionAndRefreshesOnRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog(context)
        val repo = "fixtures/retry"
        catalog.remove(repo)
        val apk = File(context.applicationInfo.sourceDir)
        var version = 1
        var requests = 0
        var broken = true
        val api = GitHubReleases(SessionAuth()) { url -> object : HttpURLConnection(url) {
            override fun getResponseCode() = if (url.path.endsWith("/assets/2") && broken) 500 else 200
            override fun getInputStream(): java.io.InputStream {
                if (url.path.endsWith("/assets/2")) return apk.inputStream()
                requests++
                return """[{"id":$version,"tag_name":"v$version","published_at":"2026","assets":[{"name":"demo.apk","size":${apk.length()},"id":$version}]}]""".byteInputStream()
            }
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun connect() {}
        } }
        val service = StoreService(context, catalog, api)
        try {
            service.refresh(catalog.register(null, repo, false), inspectApks = false)
            version = 2
            service.refresh(requireNotNull(catalog.get(repo)))
            val failed = requireNotNull(catalog.get(repo))
            assertEquals("v2", failed.visible.single().tag)
            assertTrue(failed.error.startsWith(APK_INSPECTION_FAILED))
            assertTrue(failed.inspected.isEmpty())
            broken = false
            service.refresh(failed)
            val recovered = requireNotNull(catalog.get(repo))
            assertTrue(recovered.error.isEmpty())
            assertEquals(context.packageName, recovered.inspected.values.single().pkg)
            assertEquals(3, requests)
        } finally { catalog.remove(repo) }
    }

    @Test fun registryRefreshOfflineSaveAndReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog(context)
        val repo = "fixtures/store"
        catalog.remove(repo)
        val r = catalog.register(null, "https://github.com/fixtures/store", true)
        val apk = File(context.applicationInfo.sourceDir)
        val json = """[{"id":1,"tag_name":"v1","published_at":"2026-01-01T00:00:00Z","assets":[{"name":"demo.apk","size":${apk.length()},"id":2}]}]"""
        var offline = false
        val api = GitHubReleases(SessionAuth()) { url ->
            object : HttpURLConnection(url) {
                override fun getResponseCode(): Int { if (offline) throw IOException(); return 200 }
                override fun getInputStream() = if (url.path.endsWith("/assets/2")) apk.inputStream() else json.byteInputStream()
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun connect() {}
            }
        }
        val service = StoreService(context,catalog,api)
        var saved: File? = null
        try {
            service.refresh(r, inspectApks = false)
            val metadata = Catalog(context).get(repo)!!
            assertTrue(metadata.inspected.isEmpty()) // Metadata checks must not download APK bodies.
            service.inspect(metadata,metadata.visible.single().assets.single())
            val cached = Catalog(context).get(repo)!!
            val release = cached.visible.single()
            val asset = release.assets.single()
            assertTrue("APK inspection failed: ${cached.error}", cached.inspected.containsKey(asset.identity()))
            val info = cached.inspected.getValue(asset.identity())
            assertTrue(info.signer.isNotBlank())
            assertEquals(context.packageName, info.pkg)
            assertEquals("同一版", compareInstalled(info,Installation.installed(context,info.pkg),true))
            saved = service.save(cached,release,asset)
            assertTrue(saved.isFile)
            offline = true
            service.refresh(cached)
            val failed = catalog.get(repo)!!
            assertTrue(failed.error.isNotEmpty())
            assertEquals(cached.history,failed.history)
            assertEquals(cached.fetched,failed.fetched)
            assertEquals(saved, StoreService(context,Catalog(context),api).save(failed,release,asset))
            val original = requireNotNull(saved)
            original.outputStream().use { out -> out.write(byteArrayOf(1,2,3)) }
            offline = false
            val repaired = service.save(failed,release,asset)
            assertNotEquals(original, repaired)
            assertEquals(3L,original.length())
            assertEquals(apk.length(),repaired.length())
            service.delete(repaired)
            val edited = catalog.register(repo,repo,false)
            catalog.update(r) { it.copy(error="stale") }
            assertEquals(edited,catalog.get(repo))
            assertTrue(catalog.remove(repo))
            assertTrue(saved.isFile)
        } finally { saved?.let(service::delete); catalog.remove(repo) }
    }
}
