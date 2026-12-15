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

    @Test fun temporaryTargetFailureKeepsChecksumEvidenceForTheNextRefresh() {
        val catalog = Catalog(context)
        val repo = "checksum-fixture/tracked-${System.nanoTime()}"
        val registration = catalog.register(null, repo, true)
        val file = File(context.applicationInfo.sourceDir)
        val info = Installation.describe(context, file)
        val digest = sha256File(file)
        val attachment = ChecksumAsset(10, 80, "", "before")
        val apk = ReleaseApk(2, "app.apk", file.length(), digest, releaseId = 1, checksum = attachment,
            checksumDownloadDigest = "b".repeat(64))
        val previous = StoreRelease(1, "old", "2026-01", false, listOf(apk))
        var unavailable = true
        val api = GitHubReleases(SessionAuth()) { url -> object : HttpURLConnection(url) {
            override fun getResponseCode() = if (url.path.endsWith("/1") && unavailable) 503 else 200
            override fun getInputStream() = (if (url.path.endsWith("/1")) {
                """{"id":1,"tag_name":"old","published_at":"2026-01","assets":[{"id":2,"name":"app.apk","size":${file.length()},"digest":"sha256:$digest"},{"id":10,"name":"SHA256SUMS","size":80,"updated_at":"before","browser_download_url":"https://github.com/$repo/releases/download/old/SHA256SUMS","digest":"sha256:${"c".repeat(64)}"}]}"""
            } else {
                """[{"id":3,"tag_name":"new","published_at":"2026-02","assets":[{"id":4,"name":"app.apk","size":3}]}]"""
            }).byteInputStream()
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun connect() {}
        } }
        val service = StoreService(context, catalog, api)
        val integrity = service.integrity
        val proof = ReleaseBinding(integrity.github(repo), 1, 2, apk.name, attachment, digest)
        var saved: File? = null
        try {
            integrity.remember(listOf(proof))
            catalog.update(registration) { it.copy(history = listOf(previous)) }
            val staged = file.copyTo(File.createTempFile("checksum-tracked-", ".apk", context.cacheDir), overwrite = true)
            saved = service.shelf.save(staged, apk.name, info, "GitHub Release", repo, "old", apk, bindings = listOf(proof))
            assertTrue(integrity.permits(proof))

            service.refresh(requireNotNull(catalog.get(repo)), inspectApks = false)
            val interrupted = requireNotNull(catalog.get(repo))
            val old = interrupted.history.single { it.id == 1L }
            assertFalse(old.assetsComplete)
            assertEquals(apk.checksumDownloadDigest, old.assets.single().checksumDownloadDigest)
            assertFalse(integrity.permits(proof))
            assertEquals(3L, interrupted.visible.single().id)

            unavailable = false
            service.refresh(interrupted, inspectApks = false)
            val recovered = requireNotNull(catalog.get(repo))
            assertTrue(recovered.history.single { it.id == 1L }.assetsComplete)
            assertFalse(integrity.permits(proof))
            catalog.update(recovered) { it.copy(history = it.visible) }
            assertFalse(ReleaseIntegrity(context).permits(proof))
        } finally {
            saved?.let(service.shelf::delete)
            catalog.remove(repo)
        }
    }

    @Test fun fallbackStillRequiresProofFromEarlierSourceWithEqualPriority() {
        val catalog = Catalog(context)
        val repo = "checksum-fixture/equal-priority"
        val apks = File(context.applicationInfo.sourceDir)
        val info = Installation.describe(context, apks)
        fun source(provider: String, server: String, id: Long, error: String): DistributionSource {
            val key = sourceIdentity(provider, server, id).key
            val asset = ReleaseApk(id, "app.apk", apks.length(), sha256File(apks), sourceKey = key, releaseId = id)
            return DistributionSource(key, provider, server, id, repo, 0, error = error,
                history = listOf(StoreRelease(id, "v1", "2026", false, listOf(asset), sourceKey = key)),
                inspected = mapOf(asset.identity() to info))
        }
        val first = source(PROVIDER_GITHUB, "https://github.com", 821, "HTTP 503")
        val fallback = source(PROVIDER_FORGEJO, "https://forge.example", 822, "")
        val service = StoreService(context, catalog)
        val key = service.integrity.sourceKey(first)
        val row = catalog.register(null, repo, true, 821)
        try {
            val release = fallback.history.single()
            val asset = release.assets.single()
            catalog.update(row) { it.copy(sources = listOf(first, fallback), history = listOf(release),
                inspected = fallback.inspected) }
            service.integrity.setRequired(key, true)
            val current = requireNotNull(catalog.get(repo))
            assertThrows(ChecksumFailure::class.java) { service.saved(current, asset) }
        } finally {
            service.integrity.setRequired(key, false)
            catalog.remove(repo)
        }
    }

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
        var liveList = listBytes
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
                    url.path.endsWith("/checksum") -> liveList.inputStream().also { requests++ }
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
            service.refresh(current, inspectApks = false)
            val passive = requireNotNull(catalog.get(local.repo))
            val passiveAsset = passive.visible.first().assets.single()
            assertEquals(sha, passiveAsset.digest)
            assertNotNull(passive.sources.single().inspected[passiveAsset.identity()])
            assertEquals(saved, service.saved(passive, passiveAsset))
            assertEquals(2, requests)
            val initialSource = passive.sources.single()
            val interrupted = catalog.replaceSourceState(passive, initialSource.copy(error = "${CHECKSUM_UNAVAILABLE}HTTP 401"))
            assertEquals(sha, SavedShelf(context).forInstall(saved) { sha256File(saved) })
            val active = catalog.replaceSourceState(interrupted, initialSource)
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
                val rejected = assertThrows(ChecksumFailure::class.java) { service.save(active, release, asset) }
                assertTrue(rejected.message.orEmpty().contains("HTTP $status"))
                assertNull(service.saved(current, asset))
            }
            liveList = "${"0".repeat(64)}  $filename\n".toByteArray()
            checksumCode = 200
            val mismatch = assertThrows(ChecksumFailure::class.java) { service.save(active, release, asset) }
            assertTrue(mismatch.message.orEmpty().contains("一致しません"))
            liveList = listBytes
            val backupKey = sourceIdentity(PROVIDER_GITHUB, "https://github.com", 818).key
            val other = ReleaseApk(91, filename, apk.length(), sha, sourceKey = backupKey, releaseId = 90)
            val backup = DistributionSource(backupKey, PROVIDER_GITHUB, "https://github.com", 818, "checksum-fixture/backup", 1,
                history = listOf(StoreRelease(90,"backup","2026",false,listOf(other),sourceKey=backupKey)),
                inspected = mapOf(other.identity() to info))
            val withBackup = catalog.addSource(active, backup, info)
            binaryCode = 503
            checksumCode = 503
            val fromBackup = service.save(withBackup, withBackup.visible.first(), withBackup.visible.first().assets.single())
            files += fromBackup
            assertEquals(sha, SavedShelf(context).forInstall(fromBackup) { sha256File(fromBackup) })
            assertEquals(3, requests)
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

    @Test fun githubLegacyCacheRemainsCompatibleUntilTheSourceRequiresAList() {
        val apk = File(context.applicationInfo.sourceDir)
        val info = Installation.describe(context, apk)
        val sha = sha256File(apk)
        val catalog = Catalog(context)
        val repo = "checksum-fixture/github"
        val a = ReleaseApk(193, "fixture.apk", apk.length(), sha, releaseId = 192)
        val release = StoreRelease(192, "legacy", "2026-01-01T00:00:00Z", false, listOf(a))
        val reg = catalog.register(null, repo, true)
        val service = StoreService(context, catalog)
        val key = service.integrity.github(repo)
        val files = mutableListOf<File>()
        try {
            catalog.update(reg) { it.copy(history = listOf(release), inspected = mapOf(a.identity() to info)) }
            val current = requireNotNull(catalog.get(repo))
            fun staged() = apk.copyTo(File.createTempFile("checksum-legacy-", ".apk", context.cacheDir), overwrite = true)
            val old = service.shelf.save(staged(), a.name, info, "GitHub Release", repo, release.tag,
                a.copy(releaseId = 0))
            files += old
            assertEquals(old, service.saved(current, a))
            assertEquals(sha, SavedShelf(context).forInstall(old) { sha256File(old) })
            service.integrity.setRequired(key, true)
            assertNull(service.saved(current, a))
            assertThrows(ChecksumFailure::class.java) { service.save(current, release, a) }
            assertThrows(ImportFailure::class.java) { SavedShelf(context).forInstall(old) { fail("must stop old cache") } }
            assertTrue(old.isFile)
            service.integrity.setRequired(key, false)
            val wrong = service.shelf.save(staged(), "wrong.apk", info.copy(signer = "wrong signer"), "テスト")
            files += wrong
            assertThrows(ImportFailure::class.java) { SavedShelf(context).forInstall(wrong) { fail("must stop wrong signer") } }
        } finally {
            files.forEach(service::delete)
            service.integrity.setRequired(key, false)
            catalog.remove(repo)
        }
    }

    @Test fun githubReleaseWithChecksumsRemainsInstallableWithoutAnotherRequest() {
        val apk = File(context.applicationInfo.sourceDir)
        val sha = sha256File(apk)
        val list = "$sha  app.apk\n"
        val repo = "checksum-fixture/github-listed"
        val catalog = Catalog(context)
        val reg = catalog.register(null, repo, true)
        var requests = 0
        val api = GitHubReleases(SessionAuth().apply { use(repo, "fixture-gh") }) { url ->
            requests++
            object : HttpURLConnection(url) {
                private var authorization: String? = null
                override fun setRequestProperty(name: String, value: String) {
                    if (name == "Authorization") authorization = value
                }
                override fun getResponseCode(): Int {
                    assertEquals("Bearer fixture-gh", authorization)
                    return 200
                }
                override fun getInputStream() = when {
                    url.path.endsWith("/assets/201") -> apk.inputStream()
                    url.path.endsWith("/assets/202") -> list.byteInputStream()
                    else -> """[{"id":200,"tag_name":"fixture","published_at":"2026-01-01T00:00:00Z","assets":[{"id":201,"name":"app.apk","size":${apk.length()}},{"id":202,"name":"SHA256SUMS","size":${list.length}}]}]""".byteInputStream()
                }
                override fun connect() {}
                override fun usingProxy() = false
                override fun disconnect() {}
            }
        }
        val service = StoreService(context, catalog, api)
        var saved: File? = null
        try {
            service.refresh(reg, inspectApks = false)
            val current = requireNotNull(catalog.get(repo))
            val release = current.visible.single()
            val asset = release.assets.single()
            saved = service.save(current, release, asset)
            assertEquals(3, requests)
            val reopened = requireNotNull(StoreService(context, Catalog(context), api).saved(current, asset))
            assertEquals(saved, reopened)
            assertEquals(sha, SavedShelf(context).forInstall(reopened) { sha256File(reopened) })
            assertEquals(3, requests)
        } finally {
            saved?.let(service::delete)
            catalog.remove(repo)
        }
    }
}
