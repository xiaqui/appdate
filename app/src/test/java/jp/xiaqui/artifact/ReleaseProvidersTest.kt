package jp.xiaqui.artifact

import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.io.File

class ReleaseProvidersTest {
    private val app = ApkInfo("jp.example.app", "Example", "1", 1, "AA")

    private fun source(key: String, priority: Int, code: Long = 1, digest: String? = "a".repeat(64),
        error: String = "", signer: String = "AA"): DistributionSource {
        val asset = ReleaseApk(priority.toLong() + 1, "app.apk", 10, digest, sourceKey = key)
        val release = StoreRelease(priority.toLong() + 10, "v$code", "2026", false, listOf(asset), sourceKey = key)
        // Forgejo repository identity is numeric and must remain independent from the mutable owner/name.
        return DistributionSource(key, if (key.startsWith("gh")) PROVIDER_GITHUB else PROVIDER_FORGEJO,
            if (key.startsWith("gh")) "https://github.com" else "https://forge.example/sub", priority.toLong() + 1,
            "owner/repo$priority", priority, history = listOf(release), inspected = mapOf(asset.identity() to app.copy(code = code, signer = signer)), error = error)
    }

    @Test fun normalizedServerRetainsSafeSubpathAndRejectsCredentialOrPlaintextUrls() {
        assertEquals("https://forge.example/sub", normalizeServer("https://FORGE.example/sub/"))
        listOf("http://forge.example", "https://user@forge.example", "https://forge.example/sub?token=x",
            "https://forge.example/a/../b", "https://forge.example:444")
            .forEach { value -> assertThrows(ImportFailure::class.java) { normalizeServer(value) } }
    }

    @Test fun maximumVersionWinsAndPriorityOnlyBreaksVerifiedEqualVersionTies() {
        val primaryOld = source("forge", 0, code = 1)
        val backupNew = source("gh", 1, code = 2)
        assertEquals("gh", resolveSources(listOf(primaryOld, backupNew), false).selected!!.source.key)
        val same = source("gh", 1, code = 1)
        assertEquals("forge", resolveSources(listOf(primaryOld, same), false).selected!!.source.key)
        assertNull(resolveSources(listOf(primaryOld, backupNew.copy(error = "offline")), false).selected)
        assertEquals("gh", resolveSources(listOf(primaryOld.copy(error = "offline"), same), false).selected!!.source.key)
        val restored = primaryOld.copy(error = "")
        assertEquals("forge", resolveSources(listOf(restored, same), false).selected!!.source.key)
    }

    @Test fun equalVersionUnknownOrDifferentBytesAndSignerMismatchStopAutomaticSelection() {
        assertTrue(resolveSources(listOf(source("forge",0,digest=null), source("gh",1)), false).conflict.isNotEmpty())
        assertTrue(resolveSources(listOf(source("forge",0), source("gh",1,digest="b".repeat(64))), false).conflict.isNotEmpty())
        assertTrue(resolveSources(listOf(source("forge",0), source("gh",1,signer="BB")), false).conflict.isNotEmpty())
    }

    @Test fun explicitChoiceResolvesOnlyTheExactConflictingVersionAndDigest() {
        val forge = source("forge", 0, code = 7, digest = "a".repeat(64))
        val github = source("gh", 1, code = 7, digest = "b".repeat(64))
        val choice = SourceChoice("gh", 7, "b".repeat(64))
        val resolved = resolveSources(listOf(forge, github), false, choice)
        assertEquals("gh", resolved.selected!!.source.key)
        assertTrue(resolved.explicitChoice)
        assertEquals(0, forge.priority)
        assertEquals(1, github.priority)

        val mirror = source("mirror", 2, code = 7, digest = "b".repeat(64))
        val fallback = resolveSources(listOf(forge, github.copy(error = "offline"), mirror), false, choice)
        assertEquals("mirror", fallback.selected!!.source.key)
        assertTrue(fallback.explicitChoice)

        val changedAsset = github.history.single().assets.single().copy(digest = "c".repeat(64))
        val changedGithub = github.copy(
            history = listOf(github.history.single().copy(assets = listOf(changedAsset))),
            inspected = mapOf(changedAsset.identity() to app.copy(code = 7)))
        assertTrue(resolveSources(listOf(forge, changedGithub), false, choice).conflict.isNotEmpty())
        assertTrue(resolveSources(listOf(source("forge", 0, code = 8), github), false, choice)
            .selected?.source?.key == "forge")
    }

    @Test fun unknownDigestRemainsBlockedAndCannotMatchAStoredChoice() {
        val forge = source("forge", 0, code = 7, digest = null)
        val github = source("gh", 1, code = 7, digest = "b".repeat(64))
        val resolved = resolveSources(listOf(forge, github), false,
            SourceChoice("forge", 7, "a".repeat(64)))
        assertNull(resolved.selected)
        assertTrue(resolved.conflict.contains("SHA-256未確認"))
        assertEquals(2, sourceConflictCandidates(listOf(forge, github), false).size)
    }

    @Test fun uninspectedLatestAssetBlocksOtherSourceFromAutomaticSelection() {
        val unknown = source("forge", 0, code = 9).copy(inspected = emptyMap())
        val known = source("gh", 1, code = 8)
        val resolved = resolveSources(listOf(unknown, known), false)
        assertNull(resolved.selected)
        assertTrue(resolved.conflict.contains("照合できません"))
    }

    @Test fun identityUsesOnlyCurrentApprovedApksAndRespectsPreviewVisibility() {
        val identity = AppIdentity(app.pkg, app.signer)
        val release = source("gh", 1, code = 4)
        val preview = source("gh", 2, code = 5, signer = "debug")
        val github = release.copy(history = listOf(preview.history.single().copy(preview = true)) + release.history,
            inspected = preview.inspected + release.inspected)
        val forge = source("forge", 0, code = 8)
        assertEquals(identity, currentSourceIdentity(listOf(github, forge), false))
        assertNull(currentSourceIdentity(listOf(github, forge), true))
        assertNull(currentSourceIdentity(listOf(github, forge.copy(inspected = emptyMap())), false))
        val row = forge.history.single()
        assertNull(currentSourceIdentity(listOf(github, forge.copy(history = listOf(row.copy(assets = row.assets + row.assets)))), false))
        assertNull(currentSourceIdentity(listOf(github, forge.copy(error = "offline")), false))
        assertNull(currentSourceIdentity(listOf(github, forge.copy(history = emptyList())), false))
        assertEquals(identity, currentSourceIdentity(listOf(github, forge.copy(history = emptyList(), checked = 1)), false))
        assertNull(currentSourceIdentity(listOf(github, forge.copy(inspected = forge.inspected.mapValues {
            it.value.copy(pkg = "different")
        })), false))
        assertNull(currentSourceIdentity(listOf(github, forge.copy(inspected = forge.inspected.mapValues {
            it.value.copy(signer = "")
        })), false))
    }

    @Test fun partialFailureAndNoApkAreReportedWithoutDiscardingSafeCandidate() {
        val failed = source("forge", 0, code = 1, error = "offline")
        val known = source("gh", 1, code = 2)
        val partial = resolveSources(listOf(failed, known), false)
        assertEquals("gh", partial.selected!!.source.key)
        assertTrue(partial.partial)
        assertTrue(partial.notice.contains("確認失敗"))

        val noApk = source("forge", 0).copy(history = emptyList(), inspected = emptyMap(), checked = 2)
        val available = resolveSources(listOf(noApk, known), false)
        assertEquals("gh", available.selected!!.source.key)
        assertTrue(available.notice.contains("対象APKなし"))

        assertNull(resolveSources(listOf(failed, known.copy(error = "offline")), false).selected)
        val onlyNoApk = resolveSources(listOf(failed, noApk), false)
        assertNull(onlyNoApk.selected)
        assertTrue(onlyNoApk.notice.contains("確認失敗"))
        assertTrue(onlyNoApk.notice.contains("対象APKなし"))
    }

    @Test fun unapprovedSourceCannotAffectSelection() {
        val approved = source("gh", 1, code = 1)
        val unapproved = source("forge", 0, code = 9).copy(approved = false)
        assertEquals("gh", resolveSources(listOf(unapproved, approved), false).selected!!.source.key)
    }

    @Test fun sourceCodecKeepsProviderNamespaceHistoryAndAuthScope() {
        val forge = source("forge-key", 0).copy(authKey = "connection-key")
        val registration = Registration("o/r", true, "rev", sources = listOf(forge),
            sourceChoice = SourceChoice(forge.key, 1, "a".repeat(64)), sourceNotice = "partial",
            sourceSelectionCurrent = false, appIdentity = knownAppIdentity(forge.inspected.values))
        val restored = CatalogCodec.decode(CatalogCodec.encode(registration))
        assertEquals(registration, restored)
        assertTrue(restored.sources.single().history.single().assets.single().identity().startsWith("forge-key:"))
    }

    private class Reply(url: URL, private val status: Int, private val body: String,
        private val headers: Map<String, String> = emptyMap()) : HttpURLConnection(url) {
        override fun getHeaderField(name: String): String? = headers[name]
        override fun getResponseCode() = status
        override fun getInputStream() = body.byteInputStream()
        override fun disconnect() {}
        override fun connect() {}
        override fun usingProxy() = false
    }

    @Test fun forgejoDiscoveryUsesOnlyConfiguredOriginTokenAndExactOwner() {
        val requests = mutableListOf<Reply>()
        val api = ForgejoDiscovery("https://forge.example/sub", "sugi", "secret-token") { url ->
            Reply(url, 200, """[{"id":1,"full_name":"sugi/app"},{"id":2,"full_name":"other/app"}]""").also(requests::add)
        }
        val page = api.page(1)
        assertEquals(listOf(RemoteRepo(1,"sugi/app")), page.repos)
        assertFalse(page.more)
        assertEquals("forge.example", requests.single().url.host)
        assertEquals("/sub/api/v1/user/repos", requests.single().url.path)
        assertEquals("token secret-token", requests.single().getRequestProperty("Authorization"))
        assertFalse(requests.single().instanceFollowRedirects)
    }

    @Test fun forgejoDiscoveryDistinguishesLimitedTokenFromInvalidAuthentication() {
        val limited = ForgejoDiscovery("https://forge.example", "sugi", "limited") { url ->
            Reply(url, 403, "")
        }
        val denied = assertThrows(ForgejoEnumerationDenied::class.java) { limited.page(1) }
        assertTrue(denied.message!!.contains("HTTP 403"))
        assertTrue(denied.message!!.contains("個別URL登録"))
        assertFalse(denied.message!!.contains("limited"))

        val expired = ForgejoDiscovery("https://forge.example", "sugi", "expired") { url ->
            Reply(url, 401, "")
        }
        val rejected = assertThrows(ImportFailure::class.java) { expired.page(1) }
        assertTrue(rejected.message!!.contains("HTTP 401"))
        assertFalse(rejected.message!!.contains("個別URL登録"))
    }

    @Test fun manualForgejoRepoStaysOnConfiguredServerAndOwner() {
        val requests = mutableListOf<Reply>()
        val api = ForgejoDiscovery("https://forge.example/sub", "sugi", "secret-token") { url ->
            Reply(url, 200, """{"id":9,"full_name":"sugi/private"}""").also(requests::add)
        }
        assertEquals(RemoteRepo(9,"sugi/private"), api.repository("https://forge.example/sub/sugi/private"))
        assertEquals("/sub/api/v1/repos/sugi/private", requests.single().url.path)
        assertEquals("token secret-token", requests.single().getRequestProperty("Authorization"))
        assertThrows(ImportFailure::class.java) { api.repository("other/private") }
        assertThrows(ImportFailure::class.java) { api.repository("https://evil.example/sugi/private") }
    }

    @Test fun forgejoDownloadRejectsBytesThatDoNotMatchApprovedDigest() {
        val source = source("forge", 0)
        val apk = ReleaseApk(1, "app.apk", 3, "0".repeat(64), sourceKey = source.key,
            downloadUrl = "https://forge.example/sub/attachments/app.apk")
        val target = File.createTempFile("forgejo-provider-", ".apk")
        try {
            val provider = ForgejoProvider({ "token" }) { url -> Reply(url, 200, "apk") }
            assertThrows(ImportFailure::class.java) { provider.download(source, apk, target) }
        } finally { target.delete() }
    }

    @Test fun forgejoCurrentStopsAtEligibleCandidateButBrowsingKeepsReleaseNotes() {
        val requests = mutableListOf<Reply>()
        val preview = """{"id":1,"tag_name":"preview","prerelease":true,"published_at":"2026-03-02T00:00:00Z","assets":[{"id":11,"name":"app.apk","size":3,"browser_download_url":"https://forge.example/sub/attachments/app.apk"}]}"""
        val stable = """{"id":2,"tag_name":"v1","published_at":"2026-03-01T00:00:00Z","body":"release details","assets":[{"id":12,"name":"app.apk","size":3,"browser_download_url":"https://forge.example/sub/attachments/app.apk"}]}"""
        fun provider(vararg bodies: String) = ForgejoProvider({ "token" }) {
            Reply(it, 200, bodies[requests.size]).also(requests::add)
        }
        val source = source("forge", 0)
        val current = provider("[$preview,$stable]").current(source, includePreviews = false)
        assertEquals(2L, current.single().id)
        assertEquals("", current.single().body)
        assertEquals(ReleaseNoteText("release details"), current.single().note)
        assertEquals(1, requests.size)

        requests.clear()
        val history = provider("[$stable]").history(source)
        assertEquals("release details", history.single().body)
        assertEquals(1, requests.size)
    }

    @Test fun forgejoStopsAtFirstCandidateAndFollowsPaginationOnlyWhenNeeded() {
        val requests = mutableListOf<Reply>()
        val old = """{"id":2,"tag_name":"v99","published_at":"2026-01-01","assets":[{"id":9,"name":"app.apk","size":3}]}"""
        val emptyRows = List(49) { """{"id":${it + 10},"tag_name":"empty","assets":[]}""" }
        val first = (listOf(old) + emptyRows).joinToString(",", "[", "]")
        val latest = old.replace("2026-01-01", "2026-02-01").replace("v99", "v1").replace(""""id":2""", """"id":3""")
        val stops = ForgejoProvider({ "token" }) {
            Reply(it, 200, listOf(first, "[$latest]")[requests.size]).also(requests::add)
        }
        assertEquals(2L, stops.current(source("forge", 0), true).single().id)
        assertEquals(1, requests.size)

        val empty = emptyRows.first()
        for (headers in listOf(
            mapOf("X-Total-Count" to "2"),
            mapOf("Link" to "<https://ignored.invalid/>; rel=\"next\"")
        )) {
            requests.clear()
            val provider = ForgejoProvider({ "token" }) {
                if (requests.isEmpty()) Reply(it, 200, "[$empty]", headers).also(requests::add)
                else Reply(it, 200, "[$latest]").also(requests::add)
            }
            assertEquals(3L, provider.current(source("forge", 0), true).single().id)
            assertEquals(2, requests.size)
            assertTrue(requests.all { it.url.host == "forge.example" })
        }
    }

    @Test fun forgejoTargetDistinguishesAnAbsentApkFromAnUnconfirmedRelease() {
        val source = source("forge", 0)
        val old = StoreRelease(7, "old", "2026-01", false,
            listOf(ReleaseApk(8, "old.apk", 3, null, sourceKey = source.key, releaseId = 7)), sourceKey = source.key)
        val missing = """{"id":7,"tag_name":"old"}"""
        val empty = """{"id":7,"tag_name":"old","assets":[]}"""
        for ((status, body) in listOf(503 to empty, 200 to missing, 200 to empty)) {
            val paths = mutableListOf<String>()
            val provider = ForgejoProvider({ "token" }) { url ->
                paths += url.file
                if (url.path.endsWith("/7")) Reply(url, status, body)
                else Reply(url, 200, """[{"id":2,"tag_name":"v1","assets":[{"id":9,"name":"app.apk","size":3}]}]""",
                    mapOf("Link" to "<https://ignored.invalid/>; rel=\"next\""))
            }
            val releases = provider.current(source.copy(history = listOf(old)), true, setOf(7))
            assertEquals(2L, releases.normalReleases().single().id)
            val checked = releases.single { it.id == 7L }
            assertFalse(checked.current)
            val confirmedEmpty = status == 200 && body == empty
            assertEquals(confirmedEmpty, checked.assetsComplete)
            assertEquals(if (confirmedEmpty) emptyList<ReleaseApk>() else old.assets, checked.assets)
            assertEquals(listOf("/sub/api/v1/repos/owner/repo0/releases?limit=50&page=1",
                "/sub/api/v1/repos/owner/repo0/releases/7"), paths)
        }
    }

    @Test fun forgejoDownloadAcceptsStandardReleasePathOnThePinnedRepository() {
        val source = source("forge", 0)
        val body = "apk"
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(body.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val apk = ReleaseApk(1, "app.apk", 3, digest, sourceKey = source.key,
            downloadUrl = "https://forge.example/sub/owner/repo0/releases/download/v1/app.apk")
        val target = File.createTempFile("forgejo-provider-", ".apk")
        try {
            ForgejoProvider({ "token" }) { url -> Reply(url, 200, body) }.download(source, apk, target)
            assertEquals(body, target.readText())
            assertThrows(ImportFailure::class.java) {
                ForgejoProvider({ "token" }) { url -> Reply(url, 200, body) }.download(source,
                    apk.copy(downloadUrl = "https://forge.example/sub/other/repo/releases/download/v1/app.apk"), target)
            }
        } finally { target.delete() }
    }
}
