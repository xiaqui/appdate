package jp.xiaqui.artifact

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.Signature
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23], application = Application::class)
class IndividualApkWifiFixture {
    @Suppress("DEPRECATION")
    @Test fun selectedApkTransferFailsThenSucceedsOnceWithoutOtherHttp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        AutoSettings(context).apply {
            startupEnabled = false
            periodicEnabled = false
            downloadEnabled = true
        }
        val catalog = Catalog(context)
        val selected = "fixtures/selected"
        val other = "fixtures/unrelated"
        val apk = File(checkNotNull(System.getProperty("appdate.fixture.apk")))
        check(apk.isFile)
        val signature = byteArrayOf(1, 2, 3)
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(signature)
            .joinToString(":") { "%02X".format(it) }
        val installed = ApkInfo("fixtures.apppackage", "Fixture APK", "1", 1, fingerprint)
        val requests = mutableListOf<Pair<String, String?>>()
        var apkStatus = 500
        val api = GitHubReleases(SessionAuth()) { url: URL ->
            object : HttpURLConnection(url) {
                override fun getResponseCode(): Int {
                    assertEquals("api.github.com", url.host)
                    assertNull(getRequestProperty("Authorization"))
                    requests += url.path to getRequestProperty("Accept")
                    return if (url.path.endsWith("/assets/8")) apkStatus else 200
                }

                override fun getInputStream() = when (url.path) {
                    "/repos/$selected/releases", "/repos/$other/releases" ->
                        """[{"id":7,"tag_name":"v2","published_at":"2026-01-01","body":"Fixture notes","assets":[{"id":8,"name":"fixture.apk","size":${apk.length()}}]}]""".byteInputStream()
                    "/repos/$selected/releases/assets/8" -> {
                        val staged = File(context.cacheDir, "store-imports").listFiles()!!.single { it.extension == "apk" }
                        shadowOf(context.packageManager).setPackageArchiveInfo(staged.absolutePath, PackageInfo().apply {
                            packageName = installed.pkg
                            versionCode = 2
                            versionName = "2"
                            signatures = arrayOf(Signature(signature))
                        })
                        apk.inputStream()
                    }
                    else -> error("Unexpected request: ${url.path}")
                }
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun connect() {}
            }
        }
        val service = StoreService(context, catalog, api, installed = { installed.takeIf { item -> item.pkg == it } })
        val unrelated = catalog.register(null, other, false)
        service.refresh(unrelated, inspectApks = false)
        val unrelatedBefore = catalog.get(other)!!
        assertEquals(1, unrelatedBefore.history.size)
        val selectedRow = catalog.register(null, selected, false)
        val wifi = { NetworkState(connected = true, wifi = true) }
        val expected = listOf("/repos/$selected/releases" to "application/vnd.github+json",
            "/repos/$selected/releases/assets/8" to "application/octet-stream")

        requests.clear()
        val failed = AutoUpdates.checkAndSave(context, service, selectedRow, network = wifi) {}
        assertTrue(failed.outcome, failed.failed)
        assertEquals(expected, requests)
        assertEquals(unrelatedBefore, catalog.get(other))
        assertTrue(service.shelf.dir.listFiles().orEmpty().none { it.extension == "apk" })

        apkStatus = 200
        requests.clear()
        val successful = AutoUpdates.checkAndSave(context, service, catalog.get(selected)!!, network = wifi) {}
        assertEquals("取得成功", successful.outcome)
        assertEquals(expected, requests)
        assertEquals(unrelatedBefore, catalog.get(other))
        val saved = service.shelf.dir.listFiles().orEmpty().single { it.extension == "apk" }
        assertEquals(sha256File(apk), sha256File(saved))
    }
}
