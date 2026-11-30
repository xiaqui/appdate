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

    private class Reply(val status: Int, val body: String = "", val redirect: String? = null)
    private class Exchange(url: URL, val reply: Reply) : HttpURLConnection(url) {
        override fun getResponseCode() = reply.status
        override fun getInputStream() = reply.body.byteInputStream()
        override fun getHeaderField(name: String) = reply.redirect.takeIf { name == "Location" }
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

    @Test fun commonCredentialOnlyOnApiChallengeAndNeverOnRedirect() {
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
        assertEquals(listOf(null),run("o/public",Reply(200,"abc")))
        for (repo in listOf("o/first","o/new")) {
            assertEquals(listOf(null,"Bearer shared",null),run(repo,Reply(404),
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
        assertEquals("APK通信失敗（APK転送先・TLS）。", storeError(failure))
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

    @Test fun rejectsAuthFailureDowngradeTruncationAndWrongDigest() {
        assertThrows(ImportFailure::class.java) { service(Reply(404)).assets(link) }
        val apk = ReleaseApk(5,"demo.apk",3,null)
        for (reply in listOf(Reply(200,"ab"), Reply(200,"abcd"), Reply(302, redirect="http://example.test/a"))) {
            assertThrows(ImportFailure::class.java) { service(reply).download(link, apk, temp.newFile()) }
        }
        assertThrows(ImportFailure::class.java) { service(Reply(200,"abc")).download(link, apk.copy(digest="bad"), temp.newFile()) }
    }
}
