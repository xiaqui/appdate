package jp.xiaqui.artifact

import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class ForgejoScopeFixture {
    private fun reply(url: URL, status: Int, body: String, link: String? = null,
        headers: (String?) -> Unit = {}) = object : HttpURLConnection(url) {
        override fun getResponseCode(): Int {
            assertEquals("GET", requestMethod)
            headers(getRequestProperty("Authorization"))
            return status
        }
        override fun getHeaderField(name: String?) = if (name.equals("Link", true)) link else null
        override fun getInputStream() = body.byteInputStream()
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun connect() {}
    }

    @Test fun followsFullPageAndNextRelationBeforeApplyingOwnerFilter() {
        val queries = mutableListOf<String>()
        val fixture = ForgejoDiscovery("https://forge.example/sub", "fixtures", "fixture-token") { url ->
            queries += url.query
            assertEquals("/sub/api/v1/user/repos", url.path)
            when (url.query) {
                "limit=50&page=1" -> reply(url, 200, (1..50).joinToString(",", "[", "]") {
                    """{"id":$it,"full_name":"out-of-scope/app$it"}"""
                })
                "limit=50&page=2" -> reply(url, 200, """[{"id":51,"full_name":"fixtures/one"}]""",
                    """<https://forge.example/sub/api/v1/user/repos?limit=50&page=3>; rel="next"""")
                "limit=50&page=3" -> reply(url, 200, """[{"id":52,"full_name":"fixtures/two"}]""")
                else -> error(url.query)
            }
        }
        val first = fixture.page(1)
        assertTrue(first.more)
        assertTrue(first.repos.isEmpty())
        val second = fixture.page(2)
        assertTrue(second.more)
        assertEquals(listOf(RemoteRepo(51, "fixtures/one")), second.repos)
        val last = fixture.page(3)
        assertFalse(last.more)
        assertEquals(listOf(RemoteRepo(52, "fixtures/two")), last.repos)
        assertEquals(listOf("limit=50&page=1", "limit=50&page=2", "limit=50&page=3"), queries)
    }

    @Test fun deniedEnumerationKeepsTheSameTokenForDirectRepositoryLookup() {
        var listStatus = 403
        val sent = mutableListOf<String?>()
        val fixture = ForgejoDiscovery("https://forge.example/sub", "fixtures", "fixture-limited") { url ->
            when (url.path) {
                "/sub/api/v1/user/repos" -> reply(url, listStatus, "", headers = sent::add)
                "/sub/api/v1/repos/fixtures/one" -> reply(url, 200,
                    """{"id":51,"full_name":"fixtures/one"}""", headers = sent::add)
                else -> error(url.path)
            }
        }
        assertThrows(ForgejoEnumerationDenied::class.java) { fixture.page(1) }
        assertEquals(RemoteRepo(51, "fixtures/one"), fixture.repository("fixtures/one"))
        for (status in listOf(401, 429, 500)) {
            listStatus = status
            val error = assertThrows(ImportFailure::class.java) { fixture.page(1) }
            assertTrue(error.message!!.contains("HTTP $status"))
        }
        assertEquals(List(5) { "token fixture-limited" }, sent)
    }
}
