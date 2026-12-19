package jp.xiaqui.artifact

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.URL

class ReleaseTest {
    @get:Rule val temp = TemporaryFolder()
    private val base = "https://github.com/example/private/releases"
    private val link = requireNotNull(ReleaseLink.parse("$base/tag/v1"))
    private val auth = SessionAuth().apply { use(link.repository, "fixture") }

    private class Reply(val status: Int, val body: String = "", val redirect: String? = null, val headers: Map<String, String> = emptyMap())
    private class Exchange(url: URL, val reply: Reply) : HttpURLConnection(url) {
        override fun getResponseCode() = reply.status
        override fun getInputStream() = reply.body.byteInputStream()
        override fun getHeaderField(name: String) = reply.headers[name] ?: reply.redirect.takeIf { name == "Location" }
        override fun getErrorStream() = reply.body.byteInputStream()
        override fun disconnect() {}
        override fun connect() {}
        override fun usingProxy() = false
    }
    private val requests = mutableListOf<Exchange>()
    private fun service(vararg replies: Reply): GitHubReleases {
        val iterator = replies.iterator()
        return GitHubReleases(auth) { Exchange(it, iterator.next()).also(requests::add) }
    }

    @Test fun parsesSharedFormsAndEncodesTagOnce() {
        assertTrue(ReleaseLink.parse(base)!!.list)
        assertTrue(ReleaseLink.parse("$base/latest")!!.metadata.endsWith("/latest"))
        val target = ReleaseLink.parse("$base/download/test%2Fv+1/app%20debug.apk?download=1")!!
        assertEquals("app debug.apk", target.name)
        assertTrue(target.metadata.endsWith("/tags/test%2Fv%2B1"))
        assertEquals("app.apk", ReleaseLink.parse("$base/latest/download/app.apk")!!.name)
        for (text in listOf(base.replace("github.com","github.com.evil.test"), base.replace("github.com","user@github.com"),
                base.replace("https","http"), base.replace("github.com","github.com:444")))
            assertNull(ReleaseLink.parse(text))
        assertThrows(ImportFailure::class.java) { ReleaseLink.parse("$base/tag/%2E%2E") }
    }

    @Test fun credentialsAreScopedAndClearable() {
        assertNull(auth.tokenFor("other/private"))
        assertEquals("fixture", auth.tokenFor("Example/private"))
        auth.clear()
        assertNull(auth.tokenFor(link.repository))
    }

    @Test fun listsPublishedReleasesAndSelectsApkByExactName() {
        val response = """[{"id":3,"tag_name":"preview","draft":false},{"id":4,"tag_name":"hidden","draft":true}]"""
        val rows = """[{"id":5,"name":"other.apk","size":4},{"id":6,"name":"readme","size":1},{"id":7,"name":"app.apk","size":3}]"""
        val api = service(Reply(200, response), Reply(200, """{"id":3}"""), Reply(200, rows))
        assertEquals(listOf(ReleaseItem(3,"preview")), api.releases(link))
        assertEquals(listOf(ReleaseApk(7,"app.apk",3,null, releaseId = 3)), api.assets(link.copy(name="app.apk")))
        assertTrue(requests.all { it.getRequestProperty("Authorization") == "Bearer fixture" })
        assertTrue(requests.last().url.path.endsWith("/releases/3/assets"))
    }

    @Test fun handlesExactlyOneThousandAssets() {
        val rows = List(100) { """{"name":"notes"}""" }.joinToString(",", "[", "]")
        val pages = List(10) { Reply(200, rows) } + Reply(200,"[]")
        assertTrue(service(*pages.toTypedArray()).assets(link, 7).isEmpty())
        assertEquals("per_page=100&page=11", requests.last().url.query)
    }

    @Test fun readsChecksumWithSelectedReleaseAndDropsAuthAtRedirect() {
        val checksum = "${"a".repeat(64)}  app.apk\n"
        val rows = """[{"id":7,"name":"app.apk","size":3},{"id":8,"name":"SHA256SUMS","size":${checksum.length}}]"""
        val api = service(Reply(200, """{"id":3}"""), Reply(200, rows),
            Reply(302, redirect = "https://fixture.example/list"), Reply(200, checksum))
        val asset = api.assets(link.copy(name="app.apk")).single()
        assertEquals(3L, asset.releaseId)
        assertEquals("a".repeat(64), parseExpectedChecksum(api.checksum(link, requireNotNull(asset.checksum)) {}, asset.name))
        assertTrue(requests[1].url.path.endsWith("/releases/3/assets"))
        assertTrue(requests[2].url.path.endsWith("/releases/assets/8"))
        assertEquals("Bearer fixture", requests[2].getRequestProperty("Authorization"))
        assertNull(requests[3].getRequestProperty("Authorization"))
    }

    @Test fun historyPaginatesAndUsesPublicationOrderIncludingPreviews() {
        val draft = """{"draft":true}"""
        val first = """{"id":2,"tag_name":"z","published_at":"2025-01-01T00:00:00Z","assets":[{"id":9,"name":"a.apk","size":3}]}"""
        val second = first.replace("2025-", "2026-").replace("\"z\"", "\"a\",\"prerelease\":true").replace("\"id\":2", "\"id\":3")
        val page = (listOf(first) + List(29) { draft }).joinToString(",", "[", "]")
        val history = service(Reply(200,page),Reply(200,"[$second]")).history(link)
        assertEquals(listOf("a","z"),history.map { it.tag })
        assertTrue(history.first().preview)
        assertTrue(requests.last().url.query.contains("page=2"))
        for (status in listOf(401,429))
            assertThrows(ImportFailure::class.java) { service(Reply(status)).history(link) }
    }

    @Test fun currentKeepsOneEligibleCandidateAndHistoryKeepsBodyOnlyInMemory() {
        val acceptance = """{"id":1,"tag_name":"appdate-acceptance/v1/pr-7/${"a".repeat(40)}","target_commitish":"${"a".repeat(40)}","published_at":"2026-03-03T00:00:00Z","assets":[]}"""
        val apkless = """{"id":2,"tag_name":"v3","published_at":"2026-03-02T00:00:00Z","assets":[]}"""
        val preview = """{"id":3,"tag_name":"v2-preview","published_at":"2026-03-01T00:00:00Z","prerelease":true,"assets":[{"id":30,"name":"app.apk","size":3}]}"""
        val stable = """{"id":4,"tag_name":"v2","published_at":"2026-02-28T00:00:00Z","body":"changes and tests","assets":[{"id":40,"name":"app.apk","size":3}]}"""
        val currentApi = service(Reply(200, "[$acceptance,$apkless,$preview,$stable]"))
        val current = currentApi.current(link, includePreviews = false)
        assertEquals(listOf(1L, 4L), current.map { it.id })
        assertEquals("", current.last().body)
        assertEquals(ReleaseNoteText("changes and tests"), current.last().note)
        assertNull(current.first().note)
        assertFalse(CatalogCodec.encode(Registration("o/r", true, "r", history = current)).contains("changes and tests"))
        assertEquals(1, requests.size)

        requests.clear()
        val history = service(Reply(200, "[$stable]")).history(link)
        assertEquals("changes and tests", history.single().body)
        assertFalse(CatalogCodec.encode(Registration("o/r", true, "r", history = history))
            .contains("changes and tests"))
    }

    @Test fun currentStopsAtApiOrderCandidateEvenWhenLaterPagesHaveNewerPublication() {
        val older = """{"id":1,"tag_name":"v99","published_at":"2026-01-01T00:00:00Z","assets":[{"id":8,"name":"app.apk","size":3}]}"""
        val unused = """{"id":2,"tag_name":"old","published_at":"2025-01-01T00:00:00Z"}"""
        val page = (listOf(older) + List(29) { unused.replace("\"id\":2", "\"id\":${it + 2}") })
            .joinToString(",", "[", "]")
        val candidate = """{"id":99,"tag_name":"v1","published_at":"2026-03-02T00:00:00Z","assets":[{"id":7,"name":"app.apk","size":3}]}"""
        val found = service(Reply(200, page), Reply(200, "[$candidate]")).current(link, true)
        assertEquals(1L, found.single().id)
        assertEquals(listOf(1), requests.map { it.url.query.substringAfter("&page=").toInt() })
        requests.clear()
        val emptyPage = List(30) { """{"id":${it + 100},"tag_name":"empty","assets":[]}""" }.joinToString(",", "[", "]")
        val next = service(Reply(200, emptyPage), Reply(200, "[$candidate]")).current(link, true)
        assertEquals(99L, next.single().id)
        assertEquals(listOf(1, 2), requests.map { it.url.query.substringAfter("&page=").toInt() })
    }

    @Test fun partialCurrentListRechecksOnlySavedAndAcceptanceIds() {
        val prior = StoreRelease(99, "appdate-acceptance/v1/pr-7/${"a".repeat(40)}", "2026", false, emptyList(),
            acceptance = AcceptanceRef(7, "a".repeat(40)))
        val saved = """{"id":7,"tag_name":"v1","published_at":"2025","assets":$publicAssets}"""
        val api = service(Reply(200, publicHistory), Reply(404), Reply(200, saved))
        val rows = api.current(publicLink, true, listOf(prior), setOf(7))
        assertEquals(3L, rows.normalReleases().single().id)
        assertFalse(rows.single { it.id == 99L }.current)
        assertEquals("app.apk", rows.single { it.id == 7L }.assets.single().name)
        assertEquals(listOf("/repos/o/public/releases", "/repos/o/public/releases/99", "/repos/o/public/releases/7"),
            requests.map { it.url.path })
    }

    @Test fun alternateSearchFindsAnOlderIdenticalAssetAndStopsAtTheMatch() {
        val different = """{"id":4,"tag_name":"v2","assets":[{"id":11,"name":"app.apk","size":3,"digest":"sha256:${"0".repeat(64)}"}]}"""
        val reserved = """{"id":3,"tag_name":"v1","assets":$publicAssets}"""
        val old = reserved.replace(""""id":3""", """"id":2""")
        val first = (listOf(different) + List(29) { """{"id":${it + 100},"tag_name":"empty","assets":[]}""" }).joinToString(",", "[", "]")
        val api = service(Reply(200, first), Reply(200, "[$reserved,$old]"))
        val matched = api.findAsset(publicLink, setOf(3), {}) { it.digest == apkSha }
        assertEquals(2L, matched?.releaseId)
        assertEquals(2, requests.size)
    }

    @Test fun browserOnlyLoadsMissingAttachmentsWhenTheReleaseIsSelected() {
        val incomplete = """{"id":3,"tag_name":"v1","body":"notes","published_at":"2026"}"""
        val complete = """{"id":3,"tag_name":"v1","body":"notes","published_at":"2026","assets":$publicAssets}"""
        val api = service(Reply(200, "[$incomplete]"), Reply(200, complete))
        val summary = api.browse(publicLink).single()
        assertFalse(summary.assetsComplete)
        assertTrue(summary.assets.isEmpty())
        assertEquals(1, requests.size)
        val details = api.browseDetails(publicLink, summary)
        assertTrue(details.assetsComplete)
        assertEquals("notes", details.body)
        assertEquals(7L, details.assets.single().id)
        assertTrue(requests.last().url.path.endsWith("/releases/3"))
    }

    @Test fun savedReleaseNoteMetadataUsesOneRequestAndNeverPagesAssets() {
        val many = (0 until 30).joinToString(",", "[", "]") {
            """{"id":${100 + it},"name":"other-$it.apk","size":3}"""
        }
        val body = """{"id":3,"tag_name":"v1","body":"notes","assets":$many}"""
        val missing = service(Reply(200, body)).releaseNotes(publicLink, 3, "v1", 7, "app.apk")
        assertTrue(missing.assets.isEmpty())
        assertEquals(1, requests.size)
        assertEquals("/repos/o/public/releases/3", requests.single().url.path)

        requests.clear()
        val exact = body.replace(many, publicAssets)
        val found = service(Reply(200, exact)).releaseNotes(publicLink, 3, "v1", 7, "app.apk")
        assertEquals("notes", releaseNotesFor("v1",
            ReleaseBinding("github|https://github.com|1", 3, 7, "app.apk", null), found))
        assertEquals(1, requests.size)
    }

    @Test fun diagnosticsSeparateAnonymousDeniedAbsentAndInvalidAuth() {
        for (token in listOf(false, true)) {
            if (!token) auth.clear() else auth.use(link.repository, "fixtureSecret")
            val e = assertThrows(ImportFailure::class.java) { service(Reply(404)).history(link) }
            assertTrue(e.message!!.contains(if (token) "認証付き" else "匿名"))
            assertTrue(e.message!!.contains("Release一覧"))
            assertFalse(e.message!!.contains("fixtureSecret"))
        }
        val missing = assertThrows(ImportFailure::class.java) { service(Reply(404)).assets(link) }
        assertTrue(missing.message!!.contains("Release指定"))
        for (status in listOf(401,403,429)) {
            val e = assertThrows(ImportFailure::class.java) { service(Reply(status)).history(link) }
            assertTrue(e.message!!.contains("HTTP $status"))
        }
        auth.clear()
        assertTrue(service(Reply(200, "[]")).history(link).isEmpty())
        for (url in listOf("$base?access_token=fake","$base?x=github_pat_fixture","https://example.test/%67hp_fixture")) {
            assertThrows(ImportFailure::class.java) { ReleaseLink.parse(url) }
            assertThrows(ImportFailure::class.java) { repoName(url) }
        }
    }

    @Test fun assetApiUsesConfiguredCredentialAndNeverForwardsItOnRedirect() {
        val shared = object : ReleaseAuth {
            override fun tokenFor(repository: String) = if (repository == "o/exception") "override" else null
            override fun commonToken() = "shared"
        }
        fun run(repo: String, vararg replies: Reply): List<String?> {
            val seen = mutableListOf<Exchange>()
            val next = replies.iterator()
            GitHubReleases(shared) { Exchange(it,next.next()).also(seen::add) }
                .download(link.copy(repository=repo), ReleaseApk(9,"app.apk",3,null),temp.newFile())
            return seen.map { it.getRequestProperty("Authorization") }
        }
        assertEquals(listOf("Bearer shared"),run("o/public",Reply(200,"abc")))
        for (repo in listOf("o/first","o/new")) {
            assertEquals(listOf("Bearer shared",null),run(repo,
                Reply(302,redirect="https://cdn.example.test/signed"),Reply(200,"abc")))
        }
        assertEquals(listOf("Bearer override"),run("o/exception",Reply(200,"abc")))
    }

    @Test fun binaryRedirectDropsCredentialAndChecksDigest() {
        val api = service(Reply(302, redirect="https://cdn.example.test/signed"), Reply(200,"abc"))
        val file = temp.newFile()
        val apk = ReleaseApk(1,"app.apk",3,"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        api.download(link, apk, file)
        assertEquals("abc", file.readText())
        assertEquals("application/octet-stream", requests.first().getRequestProperty("Accept"))
        assertEquals("Bearer fixture", requests.first().getRequestProperty("Authorization"))
        assertNull(requests.last().getRequestProperty("Authorization"))
    }

    @Test fun assetTransportFailureReportsRedirectStageWithoutExceptionDetail() {
        val cause = javax.net.ssl.SSLHandshakeException("https://cdn.example.test/signed?fixture-secret")
        val api = GitHubReleases(auth) { url ->
            if (url.host == "api.github.com") {
                Exchange(url, Reply(302, redirect = "https://cdn.example.test/signed"))
            } else {
                throw cause
            }
        }
        val apk = ReleaseApk(5, "demo.apk", 3, null)
        val failure = assertThrows(AssetConnectionFailure::class.java) { api.download(link, apk, temp.newFile()) }
        assertEquals("APK通信失敗（APK転送先・接続・TLS）。", storeError(failure))
        assertSame(cause, failure.cause)
    }

    @Test fun wifiDeferralRemainsDistinctFromAssetTransportFailure() {
        val deferred = UpdateDeferred("Wi-Fi待ち")
        val api = service(Reply(200, "abc"))
        val apk = ReleaseApk(5, "demo.apk", 3, null)
        var checks = 0
        val failure = assertThrows(UpdateDeferred::class.java) {
            api.download(link, apk, temp.newFile()) { if (++checks == 2) throw deferred }
        }
        assertSame(deferred, failure)
    }

    private val publicLink = ReleaseLink("o/public", "v1", null, false)
    private val publicBase = "https://github.com/o/public/releases/download/v1"
    private val sums = "${"a".repeat(64)}  app.apk\n"
    private val apkSha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val sumsSha = java.security.MessageDigest.getInstance("SHA-256").digest(sums.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private val publicAssets = """[{"id":7,"name":"app.apk","size":3,"digest":"sha256:$apkSha","browser_download_url":"$publicBase/app.apk"},
        {"id":8,"name":"SHA256SUMS","size":${sums.length},"digest":"sha256:$sumsSha","browser_download_url":"$publicBase/SHA256SUMS"}]"""
    private val publicHistory = """[{"id":3,"tag_name":"v1","published_at":"2026-01-01T00:00:00Z","assets":$publicAssets}]"""

    @Test fun publicHistoryAndRepeatedDownloadsTakeOneApiCall() {
        auth.clear()
        val api = service(Reply(200, publicHistory), Reply(302, redirect = "https://cdn.example/app"),
            Reply(200, "abc"), Reply(200, sums), Reply(200, "abc"), Reply(200, sums))
        val asset = api.history(publicLink).single().assets.single()
        repeat(2) {
            val file = temp.newFile()
            api.download(publicLink, asset, file)
            assertEquals("abc", file.readText())
            assertEquals("a".repeat(64), parseExpectedChecksum(api.checksum(publicLink, asset.checksum!!,
                asset.checksumDownloadUrl, asset.checksumDownloadDigest) {}, asset.name))
        }
        assertEquals(1, requests.count { it.url.host == "api.github.com" })
        assertTrue(requests.all { it.getRequestProperty("Authorization") == null })
        assertEquals("", asset.checksum!!.url)
    }

    @Test fun detailsReuseEmbeddedAssetsAndRejectUrlsOutsideConfirmedRelease() {
        val bad = publicAssets.replace("$publicBase/app.apk", "https://github.com/o/other/releases/download/v1/app.apk")
        val api = service(Reply(200, """{"id":3,"tag_name":"v1","assets":$bad}"""), Reply(200, "abc"))
        val asset = api.assets(publicLink).single()
        assertEquals("", asset.downloadUrl)
        api.download(publicLink, asset, temp.newFile())
        assertEquals(listOf("/repos/o/public/releases/tags/v1", "/repos/o/public/releases/assets/7"),
            requests.map { it.url.path })
    }

    @Test fun mutableBrowserLocatorWithoutPinnedDigestUsesAssetId() {
        val asset = ReleaseApk(7, "app.apk", 3, null, downloadUrl = "$publicBase/app.apk")
        service(Reply(200, "abc")).download(publicLink, asset, temp.newFile())
        assertEquals("/repos/o/public/releases/assets/7", requests.single().url.path)
    }

    @Test fun privateDownloadFallsBackWithoutForwardingPat() {
        auth.use(publicLink.repository, "private-fixture")
        val asset = ReleaseApk(7, "app.apk", 3, apkSha, downloadUrl = "$publicBase/app.apk")
        service(Reply(404), Reply(302, redirect = "https://cdn.example/asset"), Reply(200, "abc"))
            .download(publicLink, asset, temp.newFile())
        assertEquals(listOf(null, "Bearer private-fixture", null), requests.map { it.getRequestProperty("Authorization") })
    }

    @Test fun rateLimitsBlockSameScopeButNotKnownPublicAssetAndRecover() {
        var time = 10_000L
        val replies = listOf(
            Reply(403, headers = mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "20")),
            Reply(200, "abc"), Reply(403), Reply(403, """{"message":"secondary rate limit"}"""),
            Reply(429, headers = mapOf("Retry-After" to "3")),
            Reply(302, redirect = "https://cdn.example/asset"), Reply(403, headers = mapOf("Retry-After" to "10")),
            Reply(200, "[]")).iterator()
        auth.clear()
        val api = GitHubReleases(auth, GitHubRateLimits { time }) { Exchange(it, replies.next()).also(requests::add) }
        fun apiError(link: ReleaseLink = publicLink) = assertThrows(ImportFailure::class.java) { api.history(link) }.message!!
        assertTrue(apiError().contains("一次枠"))
        assertTrue(apiError(publicLink.copy(repository = "o/another")).contains("以降"))
        assertEquals(1, requests.size)
        val apk = ReleaseApk(7, "app.apk", 3, apkSha, downloadUrl = "$publicBase/app.apk")
        api.download(publicLink, apk, temp.newFile())
        time = 20_000L
        assertTrue(apiError().contains("Contents"))
        assertTrue(apiError().contains("二次制限"))
        assertTrue(apiError().contains("二次制限"))
        time = 80_000L
        assertTrue(apiError().contains("HTTP 429"))
        val transfer = assertThrows(ImportFailure::class.java) { api.download(publicLink, apk, temp.newFile()) }
        assertTrue(transfer.message!!.contains("APK転送先"))
        assertFalse(transfer.message!!.contains("API利用制限"))
        time = 83_000L
        assertTrue(api.history(publicLink).isEmpty())
        assertEquals(8, requests.size)
    }

    private val primaryHeaders = mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "20")

    private fun commonApi(limits: GitHubRateLimits, vararg replies: Reply, commonToken: () -> String?): GitHubReleases {
        val credentials = object : ReleaseAuth {
            override fun tokenFor(repository: String): String? = null
            override fun commonToken() = commonToken.invoke()
        }
        val next = replies.iterator()
        return GitHubReleases(credentials, limits) { Exchange(it, next.next()).also(requests::add) }
    }

    @Test fun metadataUsesCommonFirstWithOneAnonymousAttemptAfterDenial() {
        for (status in listOf(401, 403, 404)) {
            requests.clear()
            val api = commonApi(GitHubRateLimits(), Reply(status), Reply(200, "[]"),
                Reply(status), Reply(404)) { "fixture-common" }
            assertTrue(api.history(publicLink).isEmpty())
            assertThrows(ImportFailure::class.java) { api.history(link) }
            assertEquals(listOf("Bearer fixture-common", null, "Bearer fixture-common", null),
                requests.map { it.getRequestProperty("Authorization") })
        }
    }

    @Test fun legacyAssetApiCanRecoverFromExpiredCommonCredential() {
        val api = commonApi(GitHubRateLimits(), Reply(401), Reply(200, "abc")) { "expired" }
        api.download(publicLink, ReleaseApk(7, "app.apk", 3, apkSha), temp.newFile())
        assertEquals(listOf("Bearer expired", null), requests.map { it.getRequestProperty("Authorization") })
    }

    @Test fun legacyAssetEnrichmentConfirmsReleaseAndBothDownloadsNeedNoApi() {
        auth.use(publicLink.repository, "fixture")
        val row = publicHistory.removePrefix("[").removeSuffix("]")
        val api = service(Reply(200, row), Reply(200, "abc"), Reply(200, sums), Reply(200, row))
        val legacy = ReleaseApk(7, "app.apk", 3, apkSha, releaseId = 3,
            checksum = ChecksumAsset(8, sums.length.toLong(), "", ""), needsReleaseCheck = true)
        val fresh = api.enrich(publicLink, legacy)
        api.download(publicLink, fresh, temp.newFile())
        api.checksum(publicLink, fresh.checksum!!, fresh.checksumDownloadUrl, fresh.checksumDownloadDigest) {}
        assertFalse(fresh.needsReleaseCheck)
        assertEquals(listOf("api.github.com", "github.com", "github.com"), requests.map { it.url.host })
        assertEquals(listOf("Bearer fixture", null, null), requests.map { it.getRequestProperty("Authorization") })
        assertThrows(ImportFailure::class.java) { api.enrich(publicLink, legacy.copy(size = 4)) }
    }

    @Test fun oldDescriptorCanAcquireNewChecksumRequirement() {
        val row = publicHistory.removePrefix("[").removeSuffix("]")
        val cached = ReleaseApk(7, "app.apk", 3, null, releaseId = 3, needsReleaseCheck = true)
        val fresh = service(Reply(200, row)).enrich(publicLink, cached)
        assertEquals(8L, requireNotNull(fresh.checksum).id)
        assertEquals(sumsSha, fresh.checksumDownloadDigest)
    }

    @Test fun repeatedMetadataReadsUseFreshResponses() {
        val api = commonApi(GitHubRateLimits(), Reply(200, publicHistory, headers = mapOf("ETag" to "old")),
            Reply(200, "[]", headers = mapOf("ETag" to "new")), Reply(304)) { "fixture" }
        assertEquals(1, api.history(publicLink).size)
        assertTrue(api.history(publicLink).isEmpty())
        assertThrows(ImportFailure::class.java) { api.history(publicLink) }
        assertEquals(3, requests.size)
        assertTrue(requests.all { it.getRequestProperty("If-None-Match") == null })
    }

    @Test fun commonPrimaryCooldownStaysScopedToTheCredentialAndAcceptsANewSavedPat() {
        var common = "fixture-old"
        val api = commonApi(GitHubRateLimits { 10_000L }, Reply(403, headers = primaryHeaders), Reply(200, "[]")) { common }
        repeat(2) {
            val limit = assertThrows(GitHubRateLimitFailure::class.java) { api.history(link) }
            assertTrue(limit.primary)
            assertTrue(limit.message!!.contains("共通PAT"))
        }
        assertEquals(1, requests.size)
        common = "fixture-new"
        assertTrue(api.history(link).isEmpty())
        assertEquals(listOf("Bearer fixture-old", "Bearer fixture-new"),
            requests.map { it.getRequestProperty("Authorization") })
    }

    @Test fun secondaryLimitNeverSwitchesToCommonPatEvenWhenPrimaryRemainingIsZero() {
        val api = commonApi(GitHubRateLimits { 10_000L },
            Reply(403, """{"message":"You have exceeded a secondary rate limit"}""", headers = primaryHeaders)) {
            "fixture-common"
        }
        repeat(2) {
            val limit = assertThrows(GitHubRateLimitFailure::class.java) { api.history(link) }
            assertFalse(limit.primary)
            assertTrue(limit.message!!.contains("二次制限"))
        }
        assertEquals("Bearer fixture-common", requests.single().getRequestProperty("Authorization"))
    }

    @Test fun simultaneousLimitsHonorSecondaryCooldownBeforeAllowingPrimaryFallback() {
        val primary = Reply(403, headers = primaryHeaders)
        val secondary = Reply(429, headers = mapOf("Retry-After" to "2"))
        for (replies in listOf(listOf(primary, secondary), listOf(secondary, primary))) {
            var time = 10_000L
            val limits = GitHubRateLimits { time }
            fun report(reply: Reply) = assertThrows(GitHubRateLimitFailure::class.java) {
                limits.checkResponse("", "Release一覧", "匿名", reply.status, Exchange(URL(link.apiBase), reply))
            }
            fun current() = assertThrows(GitHubRateLimitFailure::class.java) {
                limits.requireAvailable("", "Release一覧", "匿名")
            }
            report(replies.first())
            assertFalse(report(replies.last()).primary)
            assertFalse(current().primary)
            time = 12_000L
            assertTrue(current().primary)
        }
    }

    @Test fun ambiguousPrimaryAndRetryHeadersNeverSwitchCredentials() {
        val api = commonApi(GitHubRateLimits { 10_000L },
            Reply(429, headers = primaryHeaders + ("Retry-After" to "2"))) { "fixture-common" }
        val limit = assertThrows(GitHubRateLimitFailure::class.java) { api.history(link) }
        assertFalse(limit.primary)
        assertTrue(limit.message!!.contains("種別未確定"))
        assertEquals("Bearer fixture-common", requests.single().getRequestProperty("Authorization"))
    }

    @Test fun rejectsAuthFailureDowngradeTruncationAndWrongDigest() {
        assertThrows(ImportFailure::class.java) { service(Reply(404)).assets(link) }
        val apk = ReleaseApk(5,"demo.apk",3,null)
        for (reply in listOf(Reply(200,"ab"), Reply(200,"abcd"), Reply(302, redirect="http://example.test/a"))) {
            assertThrows(ImportFailure::class.java) { service(reply).download(link, apk, temp.newFile()) }
        }
        assertThrows(ImportFailure::class.java) { service(Reply(200,"abc")).download(link, apk.copy(digest="bad"), temp.newFile()) }
    }
}
