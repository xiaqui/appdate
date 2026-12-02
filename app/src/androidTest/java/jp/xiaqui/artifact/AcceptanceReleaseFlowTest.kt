package jp.xiaqui.artifact

import androidx.test.ext.junit.runners.AndroidJUnit4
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
        assertEquals(acceptanceAsset.id, acceptanceCandidates(listOf(source)).single().asset.id)
    }
}
