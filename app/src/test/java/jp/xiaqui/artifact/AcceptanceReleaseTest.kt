package jp.xiaqui.artifact

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AcceptanceReleaseTest {
    private val sha = "a".repeat(40)
    private val ref = AcceptanceRef(4, sha)
    private val checksum = ChecksumAsset(3, 80, "", "2026")

    private fun release(id: Long, acceptance: AcceptanceRef? = null, error: String = "", current: Boolean = true): StoreRelease {
        val asset = ReleaseApk(id + 10, "app.apk", 10, "b".repeat(64), releaseId = id,
            checksum = checksum, acceptance = acceptance)
        return StoreRelease(id, if (acceptance == null) "v1" else "appdate-acceptance/v1/pr-4/$sha",
            "2026", true, listOf(asset), sha, acceptance = acceptance, acceptanceError = error, current = current)
    }

    @Test fun reservedTagRequiresExactPrShaAndTarget() {
        assertEquals(ref, classifyAcceptance("appdate-acceptance/v1/pr-4/$sha", sha).ref)
        assertTrue(classifyAcceptance("appdate-acceptance/v1/pr-04/$sha", sha).error.isNotEmpty())
        assertTrue(classifyAcceptance("appdate-acceptance/v1/pr-4/${"A".repeat(40)}", sha).error.isNotEmpty())
        assertTrue(classifyAcceptance("appdate-acceptance/v1/pr-4/$sha", "b".repeat(40)).error.isNotEmpty())
        assertNull(classifyAcceptance("store-preview-$sha", sha).ref)
        assertTrue(classifyAcceptance("store-preview-$sha", sha).error.isEmpty())
    }

    @Test fun acceptanceAndMalformedReservedTagsNeverBecomeNormalCandidates() {
        val normal = release(1)
        val accepted = release(2, ref)
        val malformed = release(3, error = "invalid")
        val source = DistributionSource("gh", PROVIDER_GITHUB, "https://github.com", 1, "o/r", 0,
            history = listOf(accepted, malformed, normal), inspected = mapOf(
                normal.assets.single().identity() to ApkInfo("p", "P", "1", 1, "AA"),
                accepted.assets.single().identity() to ApkInfo("p", "P", "2", 2, "AA")))
        assertEquals(normal.id, sourceCandidates(listOf(source), previews = true).single().release.id)
        assertEquals(listOf(accepted, malformed), source.history.acceptanceReleases())
    }

    @Test fun reservedReleaseWithoutExactlyOneApkIsStillAnAcceptanceError() {
        val classification = classifyAcceptance("appdate-acceptance/v1/pr-4/$sha", sha)
        assertTrue(acceptanceContractError(classification, emptyList()).isNotEmpty())
        assertTrue(acceptanceContractError(classification,
            listOf(release(1, ref).assets.single(), release(2, ref).assets.single())).isNotEmpty())
    }

    @Test fun removedAcceptanceIsRetainedAsCancelledHistory() {
        val accepted = release(2, ref)
        val merged = retainRemovedAcceptance(listOf(release(1)), listOf(accepted))
        assertFalse(merged.single { it.id == accepted.id }.current)
        assertEquals(1, merged.normalReleases().size)
    }

    @Test fun reusedReleaseIdCannotChangeFromAcceptanceIntoNormal() {
        val accepted = release(2, ref)
        val changed = release(2)
        val merged = retainRemovedAcceptance(listOf(changed), listOf(accepted))
        assertTrue(merged.normalReleases().isEmpty())
        assertFalse(merged.single().current)
        assertEquals(ref, merged.single().acceptance)
        assertTrue(merged.single().acceptanceError.isNotEmpty())
    }

    @Test fun codecKeepsClassificationAndCancellationState() {
        val accepted = release(2, ref, current = false)
        val source = DistributionSource("gh", PROVIDER_GITHUB, "https://github.com", 1, "o/r", 0,
            history = listOf(accepted))
        val restored = CatalogCodec.decode(CatalogCodec.encode(Registration("o/r", true, "r", sources = listOf(source))))
        assertEquals(accepted, restored.sources.single().history.single())
    }

    @Test fun codecMigratesOldReservedTagCacheBeforeNormalSelection() {
        val accepted = release(2, ref)
        val source = DistributionSource("gh", PROVIDER_GITHUB, "https://github.com", 1, "o/r", 0,
            history = listOf(accepted))
        val json = JSONObject(CatalogCodec.encode(Registration("o/r", true, "r", sources = listOf(source))))
        val release = json.getJSONArray("sources").getJSONObject(0).getJSONArray("history").getJSONObject(0)
        release.remove("acceptance")
        release.getJSONArray("assets").getJSONObject(0).remove("acceptance")
        val restored = CatalogCodec.decode(json.toString()).sources.single().history.single()
        assertEquals(ref, restored.acceptance)
        assertEquals(ref, restored.assets.single().acceptance)
        assertTrue(listOf(restored).normalReleases().isEmpty())
    }

    @Test fun candidateCountsAndInstalledLifecycleCoverTheFourUiStates() {
        val accepted = release(2, ref)
        val acceptedInfo = ApkInfo("p", "P", "2", 2, "AA")
        val source = DistributionSource("gh", PROVIDER_GITHUB, "https://github.com", 1, "o/r", 0,
            history = listOf(accepted), inspected = mapOf(accepted.assets.single().identity() to acceptedInfo))
        assertTrue(acceptanceCandidates(emptyList()).isEmpty())
        val candidate = acceptanceCandidates(listOf(source)).single()
        assertEquals(2, acceptanceCandidates(listOf(source, source.copy(key = "forge"))).size)
        assertTrue(acceptanceCandidates(listOf(source.copy(approved = false))).isEmpty())
        assertEquals(1, acceptanceCandidates(listOf(source.copy(approved = false)), approvedOnly = false).size)

        val installed = acceptedInfo.copy(label = "Installed")
        val digest = accepted.assets.single().digest
        assertEquals(AcceptanceInstallState.ACCEPTANCE,
            acceptanceInstallState(installed, digest, null, null, candidate))
        val promoted = ReleaseApk(40, "stable.apk", 10, digest, releaseId = 4)
        assertEquals(AcceptanceInstallState.PROMOTED,
            acceptanceInstallState(installed, digest, promoted, acceptedInfo, candidate))
        assertEquals(AcceptanceInstallState.CONFLICT,
            acceptanceInstallState(installed, digest, promoted.copy(digest = "c".repeat(64)), acceptedInfo, candidate))
        assertEquals(AcceptanceInstallState.NONE,
            acceptanceInstallState(installed.copy(code = 1), digest, null, null, candidate))
    }

    @Test fun acceptanceIdentityRequiresTheRegisteredNormalAppAndSafeVersion() {
        val normal = release(1)
        val normalInfo = ApkInfo("p", "P", "1", 1, "AA", ApkSdk(23, 35), true)
        val source = DistributionSource("gh", PROVIDER_GITHUB, "https://github.com", 1, "o/r", 0,
            history = listOf(normal), inspected = mapOf(normal.assets.single().identity() to normalInfo))
        val acceptance = normalInfo.copy(version = "2", code = 2)
        val asset = release(2, ref).assets.single()
        val identity = AppIdentity("p", "AA")
        assertNull(acceptanceIdentityError(listOf(source), true, identity, asset, acceptance, normalInfo, null, 23))
        assertNotNull(acceptanceIdentityError(listOf(source), true, identity, asset,
            acceptance.copy(pkg = "other"), normalInfo, null, 23))
        assertNotNull(acceptanceIdentityError(listOf(source), true, identity, asset,
            acceptance.copy(signer = "BB"), normalInfo, null, 23))
        assertNotNull(acceptanceIdentityError(listOf(source), true, identity, asset,
            acceptance.copy(code = 0), normalInfo, null, 23))
        assertNotNull(acceptanceIdentityError(listOf(source), true, identity, asset,
            acceptance.copy(sdk = ApkSdk(24, 35)), normalInfo, null, 23))

        val sameCode = normalInfo.copy(version = "same")
        assertNull(acceptanceIdentityError(listOf(source), true, identity,
            asset.copy(digest = normal.assets.single().digest), sameCode, normalInfo,
            normal.assets.single().digest, 23))
        assertNotNull(acceptanceIdentityError(listOf(source), true, identity,
            asset.copy(digest = "c".repeat(64)), sameCode, normalInfo, normal.assets.single().digest, 23))
        assertNull(acceptanceIdentityError(emptyList(), true, identity, asset, acceptance, normalInfo, null, 23))
        assertNotNull(acceptanceIdentityError(emptyList(), true, identity, asset, sameCode, normalInfo, null, 23))

        val incomplete = source.copy(key = "incomplete", history = listOf(normal.copy(id = 9)), inspected = emptyMap())
        assertNotNull(acceptanceIdentityError(listOf(source, incomplete), true, identity,
            asset, acceptance, normalInfo, null, 23))

        val legacy = JSONObject(CatalogCodec.encode(Registration("o/r", true, "r", sources = listOf(source))))
            .apply { remove("appIdentity") }
        assertEquals(identity, CatalogCodec.decode(legacy.toString()).appIdentity)
    }

    @Test fun fallbackNeverCrossesNormalAndAcceptanceClassification() {
        val digest = "d".repeat(64)
        val normal = release(1).let { row -> row.copy(assets = row.assets.map { it.copy(digest = digest) }) }
        val accepted = release(2, ref).let { row -> row.copy(assets = row.assets.map { it.copy(digest = digest) }) }
        val normalSource = DistributionSource("normal", PROVIDER_GITHUB, "https://github.com", 1, "o/r", 0,
            history = listOf(normal))
        val acceptanceSource = normalSource.copy(key = "acceptance", priority = 1, history = listOf(accepted))
        assertNull(fallbackAsset(listOf(normalSource, acceptanceSource), normalSource.key,
            normal.assets.single(), digest))
        assertNull(fallbackAsset(listOf(normalSource, acceptanceSource), acceptanceSource.key,
            accepted.assets.single(), digest))
        val sameAcceptance = acceptanceSource.copy(key = "acceptance-2", priority = 2)
        assertEquals(sameAcceptance.key, fallbackAsset(listOf(acceptanceSource, sameAcceptance),
            acceptanceSource.key, accepted.assets.single(), digest)?.first?.key)
    }
}
