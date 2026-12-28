package jp.xiaqui.artifact

import android.app.Application
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class IndividualRefreshFixture {
    @Test fun selectedProvidersOnlyOnSuccessAndRetry() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val catalog = Catalog(context)
        AutoSettings(context).apply {
            startupEnabled = false
            periodicEnabled = false
            downloadEnabled = false
        }
        val seen = mutableListOf<String>()
        var forgejoStatus = 200
        fun response(url: URL) = object : HttpURLConnection(url) {
            override fun getResponseCode(): Int {
                seen += "${url.host}${url.path}"
                return if (url.host == "forgejo.example") forgejoStatus else 200
            }
            override fun getInputStream() =
                """[{"id":1,"tag_name":"v1","published_at":"2026-01-01","body":"Fixture notes","assets":[{"id":2,"name":"demo.apk","size":8}]}]""".byteInputStream()
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun connect() {}
        }
        val github = GitHubReleases(SessionAuth(), connect = ::response)
        val forgejo = ForgejoProvider({ null }, ::response)
        val service = StoreService(context, catalog, github, forgejo)
        val other = catalog.register(null, "fixtures/unrelated", false)
        service.refresh(other, inspectApks = false)
        val unrelatedSnapshot = checkNotNull(catalog.get(other.repo))
        assertEquals(1, unrelatedSnapshot.history.size)
        val selected = catalog.register(null, "fixtures/selected", false)
        val githubSource = DistributionSource(sourceIdentity(PROVIDER_GITHUB, "https://github.com", 100).key,
            PROVIDER_GITHUB, "https://github.com", 100, selected.repo, 0)
        val forgejoSource = DistributionSource(sourceIdentity(PROVIDER_FORGEJO, "https://forgejo.example", 101).key,
            PROVIDER_FORGEJO, "https://forgejo.example", 101, selected.repo, 1)
        catalog.update(selected) { it.copy(sources = listOf(githubSource, forgejoSource)) }
        val expected = listOf("api.github.com/repos/fixtures/selected/releases",
            "forgejo.example/api/v1/repos/fixtures/selected/releases")
        fun button(root: View): Button? {
            if (root is Button && root.text == "更新を確認 / 再試行") return root
            if (root is ViewGroup) for (i in 0 until root.childCount) {
                button(root.getChildAt(i))?.let { return it }
            }
            return null
        }
        val controller = Robolectric.buildActivity(StoreActivity::class.java)
            .create(Bundle().apply { putString("repo", selected.repo) }).start().resume().visible()
        val activity = controller.get()
        val type = StoreActivity::class.java
        type.getDeclaredField("service").apply { isAccessible = true }.set(activity, service)
        val executor = type.getDeclaredField("executor").apply { isAccessible = true }.get(activity) as ExecutorService
        try {
            for (status in listOf(200, 500, 200)) {
                forgejoStatus = status
                seen.clear()
                assertTrue(checkNotNull(button(activity.window.decorView)).performClick())
                executor.submit { }.get(10, TimeUnit.SECONDS)
                shadowOf(Looper.getMainLooper()).idle()
                AutoUpdates.reconcile(context)
                assertEquals(expected, seen)
                assertEquals(unrelatedSnapshot, catalog.get(other.repo))
                assertEquals(status != 200, catalog.get(selected.repo)!!.sources.single { it.provider == PROVIDER_FORGEJO }.error.isNotEmpty())
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
