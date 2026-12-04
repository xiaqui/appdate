package jp.xiaqui.artifact

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AcceptanceReleaseFlowTest {
    @Test fun apiDeviceKeepsAcceptanceOutOfNormalSelection() {
        val sha = "1".repeat(40)
        val ref = AcceptanceRef(12, sha)
        val list = ChecksumAsset(7, 80, "", "2026")
        val acceptanceAsset = ReleaseApk(8, "candidate.apk", 10, "2".repeat(64), releaseId = 6,
            checksum = list, acceptance = ref)
        val normalAsset = ReleaseApk(10, "stable.apk", 10, "3".repeat(64), releaseId = 9)
        val source = DistributionSource("forge", PROVIDER_FORGEJO, "https://forge.example", 1, "o/r", 0,
            history = listOf(
                StoreRelease(6, "appdate-acceptance/v1/pr-12/$sha", "2026-02", true,
                    listOf(acceptanceAsset), sha, "forge", ref),
                StoreRelease(9, "v1", "2026-01", true, listOf(normalAsset), sourceKey = "forge")
            ), inspected = mapOf(
                acceptanceAsset.identity() to ApkInfo("p", "P", "2", 2, "AA"),
                normalAsset.identity() to ApkInfo("p", "P", "1", 1, "AA")))
        assertEquals(normalAsset.id, sourceCandidates(listOf(source), true).single().asset.id)
        assertEquals(listOf(9L), source.history.normalReleases().map { it.id })
    }

    @Test fun cancelledSavedProofCannotServeANormalAssetWithTheSameIds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val shelf = SavedShelf(context)
        shelf.dir.mkdirs()
        val file = File.createTempFile("retired-acceptance-", ".apk", shelf.dir)
        val ledger = context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE)
        try {
            val info = Installation.describe(context, File(context.applicationInfo.sourceDir))
            val digest = sha256File(file)
            val ref = AcceptanceRef(7, "a".repeat(40))
            val list = ChecksumAsset(79, 80, "", "2026")
            val asset = ReleaseApk(78, "normal.apk", file.length(), digest, releaseId = 77, checksum = list)
            val proof = ReleaseBinding("github|retired/fixture", 77, 78, asset.name, list, digest, ref)
            val record = JSONObject().put("repo", "retired/fixture").put("asset", asset.identity())
                .put("tag", "appdate-acceptance/v1/pr-7/${ref.sourceSha}").put("sha256", digest)
                .put("package", info.pkg).put("signer", info.signer).put("versionCode", info.code)
                .put("bindings", JSONArray().put(proof.json()))
            assertTrue(ledger.edit().putString(file.name, record.toString()).commit())
            assertNull(shelf.candidate("retired/fixture", asset))
            assertNull(shelf.verified("retired/fixture", asset, binding = proof.copy(acceptance = null)))
            assertNull(shelf.verifiedAcrossSources(info, digest))
            assertFalse(ReleaseIntegrity(context).permits(proof))
            assertThrows(ImportFailure::class.java) { shelf.forInstall(file) { fail("cancelled proof") } }
            assertTrue(file.isFile)
            assertEquals(record.toString(), ledger.getString(file.name, null))
        } finally {
            ledger.edit().remove(file.name).commit()
            file.delete()
        }
    }
}
