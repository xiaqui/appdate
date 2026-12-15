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
        assertEquals(listOf(normal), source.history.normalReleases())
    }

    @Test fun retainedHistoryAndUnclassifiedReservedTagAreNotNormalCandidates() {
        val normal = release(1).copy(tag = "store-preview-v1")
        val historical = normal.copy(id = 2, current = false)
        val reserved = release(3).copy(tag = "appdate-acceptance/unknown")
        assertEquals(listOf(normal), listOf(historical, reserved, normal).normalReleases())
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

    @Test fun missingPriorAcceptanceIsRecheckedByIdAndUnrelatedHistoryIsDropped() {
        val accepted = release(2, ref)
        val normal = release(1)
        val prior = listOf(accepted, release(9))
        val selection = CurrentReleases(true, prior, emptySet())
        selection.visit(normal.id, normal.tag, normal.preview) { normal }
        val merged = selection.result(prior) { id -> assertEquals(2L, id); null }
        assertFalse(merged.single { it.id == accepted.id }.current)
        assertEquals(listOf(normal), merged.normalReleases())
        assertFalse(merged.any { it.id == 9L })
    }

    @Test fun changedAcceptanceIdCannotHideTheNextNormalCandidate() {
        val accepted = release(2, ref)
        val next = release(3)
        val prior = listOf(accepted)
        val selection = CurrentReleases(true, prior, emptySet())
        selection.visit(2, "v2", false) { release(2) }
        selection.visit(next.id, next.tag, next.preview) { next }
        val merged = selection.result(prior) { error("seen acceptance ID") }
        assertEquals(listOf(next), merged.normalReleases())
        assertFalse(merged.single { it.id == 2L }.current)
    }

    @Test fun trackedOnlyRowsKeepObservedChecksumChangeAndMissingAssetEvidence() {
        val older = release(2)
        val missing = release(3)
        val newer = release(4).copy(published = "2027")
        val changed = older.copy(assets = older.assets.map { it.copy(checksum = checksum.copy(id = 99)) })
        val selection = CurrentReleases(true, listOf(older, missing), setOf(2, 3))
        assertFalse(selection.visit(newer.id, newer.tag, newer.preview) { newer })
        val requested = mutableListOf<Long>()
        val result = selection.result(listOf(older, missing)) { id ->
            requested += id
            changed.takeIf { it.id == id }
        }
        assertEquals(setOf(2L, 3L), requested.toSet())
        assertEquals(listOf(newer), result.normalReleases())
        assertEquals(changed.copy(current = false), result.single { it.id == 2L })
        val unavailable = result.single { it.id == 3L }
        assertEquals(missing.assets, unavailable.assets)
        assertFalse(unavailable.assetsComplete)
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

    @Test fun checksumFailureIsScopedToTheAffectedAsset() {
        val report = "$APK_INSPECTION_FAILED · x86.apk: ${CHECKSUM_ERROR}invalid"
        assertTrue(reportedChecksumFailure(report, "x86.apk"))
        assertFalse(reportedChecksumFailure(report, "arm.apk"))
        assertFalse(reportedChecksumFailure("x86.apk: ${CHECKSUM_UNAVAILABLE}HTTP 503", "x86.apk"))
        assertTrue(checkedPreviews("github|https://github.com|21|o/r||true|auth", false))
        assertFalse(checkedPreviews("github|https://github.com|21|o/r||false|", true))
    }

    @Test fun codecReusesExactlyMatchingSourceProjectionAndKeepsPreviousFallback() {
        val old = release(1).copy(sourceKey = "gh", current = false)
        val current = release(2).copy(sourceKey = "gh")
        val source = DistributionSource("gh", PROVIDER_GITHUB, "https://github.com", 1, "o/r", 0,
            history = listOf(old, current))
        val registration = Registration("o/r", true, "r", history = listOf(current, old), sources = listOf(source))
        val encoded = CatalogCodec.encode(registration)
        assertEquals(0, JSONObject(encoded).getJSONArray("history").length())
        assertEquals(registration.history, CatalogCodec.decode(encoded).history)
        val previous = registration.copy(history = listOf(release(3)), sourceSelectionCurrent = false)
        assertEquals(previous.history, CatalogCodec.decode(CatalogCodec.encode(previous)).history)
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

    @Test fun legacyIdentitySurvivesWithoutExplicitAppIdentity() {
        val normal = release(1)
        val normalInfo = ApkInfo("p", "P", "1", 1, "AA", ApkSdk(23, 35), true)
        val source = DistributionSource("gh", PROVIDER_GITHUB, "https://github.com", 1, "o/r", 0,
            history = listOf(normal), inspected = mapOf(normal.assets.single().identity() to normalInfo))
        val legacy = JSONObject(CatalogCodec.encode(Registration("o/r", true, "r", sources = listOf(source))))
            .apply { remove("appIdentity") }
        assertEquals(AppIdentity("p", "AA"), CatalogCodec.decode(legacy.toString()).appIdentity)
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
        assertNull(fallbackAsset(listOf(acceptanceSource, sameAcceptance),
            acceptanceSource.key, accepted.assets.single(), digest))
    }
}
