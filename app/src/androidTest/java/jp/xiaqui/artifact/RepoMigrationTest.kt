package jp.xiaqui.artifact

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.KeyStore

class RepoMigrationTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val old = "xiaqui/artifact"
    private val new = "xiaqui/release-store"
    private fun reset() {
        context.getSharedPreferences("store-v1",Context.MODE_PRIVATE).edit().clear().commit()
        StoredAuth(context).apply { forget(old); forget(new) }
    }
    private fun populated(c: Catalog): Registration {
        val r = c.register(null,old,false)
        val a = ReleaseApk(3,"fixture.apk",4,null)
        c.update(r) { it.copy(fetched=123,checked=456,error="HTTP 404",history=listOf(StoreRelease(2,"v1","UTC",false,listOf(a))),
            inspected=mapOf(a.identity() to ApkInfo("fixture.pkg","Fixture","1",1,"signer"))) }
        return c.get(old)!!
    }
    private fun migration(c: Catalog, id: Long = 42) = RepoMigration(context,c,StoredAuth(context), resolve = { _, _, _ -> RepoIdentity(id,new) }, proveHistory = { _, _ -> })
    @Test fun preservesAllMetadataAuthAndApkAndInvalidatesStaleWriters() {
        reset()
        val c = Catalog(context); val r = populated(c); val vault = StoredAuth(context)
        vault.useCommon("commonFixture"); vault.use(old,"repoFixture")
        val shelf = SavedShelf(context); shelf.dir.mkdirs()
        val file = File(shelf.dir,"rename-fixture.apk").apply { writeText("data") }
        val ledger = context.getSharedPreferences("saved-release-v1",Context.MODE_PRIVATE)
        ledger.edit().putString(file.name,"""{"repo":"$old","asset":"3:4::","sha256":"${java.security.MessageDigest.getInstance("SHA-256").digest("data".toByteArray()).joinToString("") { "%02x".format(it) }}"}""").commit()
        try {
            val result = migration(c).rename(r,new,true)
            assertNull(c.get(old)); assertEquals(listOf(new),c.names())
            assertEquals(r.copy(repo=new,previews=true,revision=result.revision,githubId=42),result)
            assertNotEquals(r.revision,result.revision)
            c.update(r) { it.copy(error="stale") }
            assertEquals("HTTP 404",c.get(new)!!.error)
            assertEquals("repoFixture",vault.tokenFor(new)); assertNull(vault.tokenFor(old))
            assertEquals("commonFixture",vault.commonToken())
            assertEquals(file,shelf.verified(new,r.history[0].assets[0]))
            assertEquals("data",file.readText()); assertTrue(shelf.describe(file).contains(new))
            assertEquals(new,c.registeredIdentity(42,old)!!.repo)
            assertEquals(new,c.registeredIdentity(42,new)!!.repo)
            try { c.registeredIdentity(43,old); fail() } catch (_: ImportFailure) {}
            try { c.register(null,old,true); fail() } catch (_: ImportFailure) {}
        } finally { file.delete(); ledger.edit().remove(file.name).commit(); vault.forgetCommon(); reset() }
    }
    @Test fun collisionsAndConcurrentEditsKeepBothRegistrationsAndCredentials() {
        reset(); val c=Catalog(context); val r=populated(c)
        c.register(null,new,true)
        try { migration(c).rename(r,new,true); fail() } catch (_: ImportFailure) {}
        assertEquals(r,c.get(old)); assertNotNull(c.get(new))
        c.remove(new)
        val m=RepoMigration(context,c,StoredAuth(context), resolve = { _, _, _ -> c.register(old,old,true); RepoIdentity(42,new) }, proveHistory = { _, _ -> })
        try { m.rename(r,new,true); fail() } catch (_: ImportFailure) {}
        assertNotNull(c.get(old)); assertNull(c.get(new)); reset()
    }
    @Test fun renameUpdatesTheGitHubSourceWithoutChangingForgejo() {
        reset(); val c = Catalog(context); var r = populated(c)
        val githubKey = sourceIdentity(PROVIDER_GITHUB, "https://github.com", 42).key
        val forgeKey = sourceIdentity(PROVIDER_FORGEJO, "https://forge.example", 7).key
        val githubHistory = r.history.map { release -> release.copy(sourceKey = githubKey,
            assets = release.assets.map { it.copy(sourceKey = githubKey) }) }
        val githubInfo = r.inspected.values.single()
        val github = DistributionSource(githubKey, PROVIDER_GITHUB, "https://github.com", 42, old, 0,
            history = githubHistory, inspected = mapOf(githubHistory.first().assets.first().identity() to githubInfo))
        val forge = DistributionSource(forgeKey, PROVIDER_FORGEJO, "https://forge.example", 7,
            "xiaqui/forge-copy", 1)
        c.update(r) { it.copy(sources = listOf(github, forge)) }
        r = requireNotNull(c.get(old))
        try {
            val renamed = c.migrate(r, new, 42, true)
            assertEquals(new, renamed.sources.single { it.provider == PROVIDER_GITHUB }.repository)
            assertEquals(42L, renamed.sources.single { it.provider == PROVIDER_GITHUB }.repositoryId)
            assertEquals(forge, renamed.sources.single { it.provider == PROVIDER_FORGEJO })
            assertEquals(githubKey, renamed.visible.first().sourceKey)
            assertTrue(renamed.sourceSelectionCurrent)
        } finally { reset() }
    }
    @Test fun migrationHistoryUsesTheGitHubSourceAndForgeOnlySettingsRemainEditable() {
        reset(); val c = Catalog(context)
        val info = ApkInfo("fixture.pkg", "Fixture", "1", 1, "signer")
        val githubKey = sourceIdentity(PROVIDER_GITHUB, "https://github.com", 0).key
        val forgeKey = sourceIdentity(PROVIDER_FORGEJO, "https://forge.example", 7).key
        val githubAsset = ReleaseApk(11, "github.apk", 4, "a".repeat(64), sourceKey = githubKey, releaseId = 5)
        val forgeAsset = ReleaseApk(12, "forge.apk", 4, "b".repeat(64), sourceKey = forgeKey, releaseId = 99)
        val github = DistributionSource(githubKey, PROVIDER_GITHUB, "https://github.com", 0, old, 0,
            history = listOf(StoreRelease(5, "github", "2026", false, listOf(githubAsset), sourceKey = githubKey)),
            inspected = mapOf(githubAsset.identity() to info))
        val forge = DistributionSource(forgeKey, PROVIDER_FORGEJO, "https://forge.example", 7, "xiaqui/forge-copy", 1,
            history = listOf(StoreRelease(99, "forge", "2026", true, listOf(forgeAsset), sourceKey = forgeKey)),
            inspected = mapOf(forgeAsset.identity() to info))
        var combined = c.register(null, old, true)
        c.update(combined) { it.copy(history = forge.history, inspected = forge.inspected, sources = listOf(github, forge)) }
        combined = requireNotNull(c.get(old))
        assertEquals(5L, githubSourceForMigration(c, combined)?.history?.first()?.id)
        val formalOnly = c.register(old, old, false)
        assertFalse(formalOnly.previews)
        assertEquals(githubKey, formalOnly.visible.first().sourceKey)
        assertEquals(info, formalOnly.inspected[githubAsset.identity()])
        assertTrue(formalOnly.sourceSelectionCurrent)
        c.remove(old)
        val forgeOnly = c.addSource(null, forge, info, previews = true)
        val updated = c.updatePreviews(forgeOnly, false)
        assertFalse(updated.previews)
        assertEquals(listOf(forge), updated.sources)
        assertTrue(updated.visible.isEmpty())
        reset()
    }
    @Test fun approvedRowsConvergeOnNormalCheckAndOldGithubAssetRemainsAvailable() {
        reset()
        val c = Catalog(context)
        val shelf = SavedShelf(context)
        shelf.dir.mkdirs()
        val file = File(shelf.dir, "source-merge-fixture.apk").apply { writeText("unit") }
        val ledger = context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE)
        try {
            val app = ApkInfo("merge.fixture", "App", "2", 2, "formal")
            val companyKey = sourceIdentity(PROVIDER_FORGEJO, "https://forge.example", 9).key
            val localAsset = ReleaseApk(3, "fixture.apk", 4, null, updated = "test", sourceKey = companyKey)
            val localRelease = StoreRelease(2, "v2", "UTC", false, listOf(localAsset), sourceKey = companyKey)
            val company = DistributionSource(companyKey, PROVIDER_FORGEJO, "https://forge.example", 9,
                "another/owner", 100, authKey = "fixture-connection", history = listOf(localRelease),
                inspected = mapOf(localAsset.identity() to app))
            val beforeMerge = c.addSource(null, company, app)
            val github = c.register(null, old, true, 42)
            val asset = localAsset.copy(sourceKey = "github")
            val gitRelease = localRelease.copy(assets = listOf(asset), sourceKey = "github")
            val debug = asset.copy(id = 1, updated = "older")
            c.update(github) { it.copy(fetched = 1, checked = 1,
                history = listOf(gitRelease, gitRelease.copy(id = 1, tag = "old", assets = listOf(debug))),
                inspected = mapOf(asset.identity() to app.copy(code = 1), debug.identity() to app.copy(signer = "debug"),
                    "github:77:4::gone" to app.copy(signer = "debug"))) }
            val savedRecord = org.json.JSONObject().put("repo", old).put("asset", asset.identity())
                .put("sha256", sha256File(file)).put("pending", true).toString()
            ledger.edit().putString(file.name, savedRecord).commit()
            val mismatch = c.updatePreviews(c.get(old)!!, false)
            c.convergeSources()
            assertEquals(2, c.names().size)
            assertEquals(beforeMerge, c.get(beforeMerge.repo))
            c.updatePreviews(mismatch, true)
            c.convergeSources()
            val clean = Catalog(context)
            val united = requireNotNull(clean.get(old))
            assertEquals(listOf(old), clean.names())
            assertEquals(old, clean.canonical(beforeMerge.repo))
            assertEquals(42L, united.githubId)
            assertEquals(listOf(PROVIDER_GITHUB, PROVIDER_FORGEJO), united.sources.map { it.provider })
            assertEquals(listOf(100, 100), united.sources.map { it.priority })
            assertEquals(company, united.sources.last())
            assertEquals(companyKey, united.visible.first().sourceKey)
            val gh = united.sources.first()
            val converted = gh.history.first().assets.single()
            assertEquals(3, gh.inspected.size)
            assertEquals(file, shelf.candidate(old, converted))
            assertNull(shelf.candidate(old, converted.copy(sourceKey = companyKey)))
            assertNull(shelf.candidate(old, converted.copy(sourceKey = "github|https://github.com|41")))
            assertNull(shelf.candidate(old, converted.copy(updated = "different")))
            assertEquals(savedRecord, ledger.getString(file.name, null))
            clean.update(beforeMerge) { it.copy(error = "stale") }
            assertNull(clean.get(beforeMerge.repo))
            assertEquals(united.repo, clean.addSource(null, company, app).repo)
            assertEquals(listOf(old), clean.names())
        } finally {
            ledger.edit().remove(file.name).commit()
            file.delete()
            reset()
        }
    }

    @Test fun newlyApprovedSourceUsesMatchingPreviewSettingAndKeepsNewerRefresh() {
        reset()
        try {
            val catalog = Catalog(context)
            val info = ApkInfo("merge.fixture", "Fixture", "1", 1, "signer")
            val github = catalog.register(null, old, false, 42)
            val asset = ReleaseApk(1, "app.apk", 4, null)
            val formal = StoreRelease(1, "v1", "2026", false, listOf(asset))
            catalog.update(github) { it.copy(history = listOf(formal), checked = 1,
                inspected = mapOf(asset.identity() to info)) }
            val server = "https://forge.example"
            val key = sourceIdentity(PROVIDER_FORGEJO, server, 7).key
            val stable = asset.copy(sourceKey = key)
            val preview = stable.copy(id = 2)
            val stableRelease = formal.copy(assets = listOf(stable), sourceKey = key)
            val previewRelease = stableRelease.copy(id = 2, tag = "preview", preview = true, assets = listOf(preview))
            val discovered = DistributionSource(key, PROVIDER_FORGEJO, server, 7, "fixture/company", 0,
                checked = 10, history = listOf(previewRelease, stableRelease),
                inspected = mapOf(preview.identity() to info.copy(code = 2)))
            val separate = catalog.addSource(catalog.get(old), discovered, info)
            assertNotEquals(old, separate.repo)
            assertFalse(separate.previews)
            val refreshed = discovered.copy(checked = 20, inspected = discovered.inspected + (stable.identity() to info))
            catalog.replaceSourceState(separate, refreshed)
            val reapproved = catalog.addSource(catalog.get(separate.repo), discovered.copy(authKey = "new-ref"), info)
            assertEquals(refreshed.copy(authKey = "new-ref"), reapproved.sources.single())
            catalog.convergeSources()
            assertEquals(listOf(old), catalog.names())
            assertEquals(old, catalog.canonical(separate.repo))
        } finally { reset() }
    }

    @Test fun unreadableOldKeyDoesNotDeleteCiphertextOrRegistration() {
        reset(); val c=Catalog(context); val r=populated(c); val v=StoredAuth(context)
        v.use(old,"fixture")
        val cipher=File(context.noBackupFilesDir,"release-auth/"+v.alias(old)); val before=cipher.readBytes()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(v.alias(old)) }
        try { migration(c).rename(r,new,true); fail() } catch (_: ImportFailure) {}
        assertArrayEquals(before,cipher.readBytes()); assertEquals(r,c.get(old)); assertNull(c.get(new)); reset()
    }
    @Test fun copyBeforeCommitAndCommitBeforeCleanupAreRecoverable() {
        reset(); val c=Catalog(context); val r=populated(c); val v=StoredAuth(context)
        v.use(old,"fixture")
        v.copyVerified(old,new) // simulated termination before catalog commit
        assertEquals(r,Catalog(context).get(old)); assertEquals("fixture",StoredAuth(context).tokenFor(old))
        c.migrate(r,new,42,false) // simulated termination after atomic catalog commit
        assertNotNull(Catalog(context).pendingAuth()); assertEquals("fixture",StoredAuth(context).tokenFor(new))
        v.forget(new) // lost destination before recovery must be recopied from retained old auth
        RepoMigration(context).finishAuth()
        assertNull(c.pendingAuth()); assertNull(v.tokenFor(old)); assertEquals("fixture",v.tokenFor(new)); reset()
    }
    @Test fun lostOldKeyAfterCommitCanFinishWithVerifiedDestination() {
        reset(); val c=Catalog(context); val r=populated(c); val v=StoredAuth(context)
        v.use(old,"fixture"); v.copyVerified(old,new); c.migrate(r,new,42,false)
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(v.alias(old)) }
        RepoMigration(context).finishAuth()
        assertNull(c.pendingAuth()); assertEquals("fixture",v.readToken(new,true))
        assertNull(v.readToken(old,true)); assertNotNull(c.register(null,"another/repo",true)); reset()
    }
    @Test fun unreadableBothKeysRetainPendingUntilCurrentAuthIsReentered() {
        reset(); val c=Catalog(context); val r=populated(c); val v=StoredAuth(context)
        v.use(old,"fixture"); v.copyVerified(old,new); c.migrate(r,new,42,false)
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(v.alias(old)); deleteEntry(v.alias(new)) }
        try { RepoMigration(context).finishAuth(); fail() } catch (_: ImportFailure) {}
        assertNotNull(c.pendingAuth())
        v.use(new,"replacement"); RepoMigration(context).finishAuth()
        assertNull(c.pendingAuth()); assertEquals("replacement",v.readToken(new,true)); reset()
    }
    @Test fun orphanCopyConflictHasExplicitNonDestructiveRecovery() {
        reset(); val c=Catalog(context); val r=populated(c); val v=StoredAuth(context)
        v.use(old,"first"); v.copyVerified(old,new); v.use(old,"replacement")
        try { migration(c).rename(r,new,false); fail() } catch (_: ImportFailure) {}
        val m=migration(c)
        try { m.clearUnregisteredDestination(old,old); fail() } catch (_: ImportFailure) {}
        c.register(null,new,true)
        try { m.clearUnregisteredDestination(old,new); fail() } catch (_: ImportFailure) {}
        assertEquals("first",v.readToken(new,true)); c.remove(new)
        m.clearUnregisteredDestination(old,new)
        assertEquals(r,c.get(old)); assertEquals("replacement",v.readToken(old,true))
        m.rename(r,new,false)
        assertEquals("replacement",v.readToken(new,true)); assertNull(c.pendingAuth()); reset()
    }
    @Test fun reusedNameCannotReassignOldSavedOrigins() {
        reset(); val c = Catalog(context); val r = populated(c)
        migration(c).rename(r,new,false)
        c.remove(new)
        try { c.register(null,new,false,43); fail() } catch (_: ImportFailure) {}
        assertEquals(new,c.canonical(old)); assertEquals(42L,c.rememberedId(new))
        assertNotNull(c.register(null,new,false,42)); reset()
    }
    @Test fun missingLegacyHistoryProofLeavesEverythingUntouched() {
        reset(); val c=Catalog(context); val r=populated(c)
        val m=RepoMigration(context,c,StoredAuth(context), resolve = { _, _, _ -> RepoIdentity(42,new) },
            proveHistory = { _, _ -> throw ImportFailure("unverified fixture") })
        try { m.rename(r,new,true); fail() } catch (_: ImportFailure) {}
        assertEquals(r,c.get(old)); assertNull(c.get(new)); reset()
    }
    @Test fun emptyCatalogWithSavedOriginCannotSkipLegacyProof() {
        reset(); val c=Catalog(context); val r=c.register(null,old,true)
        val ledger=context.getSharedPreferences("saved-release-v1",Context.MODE_PRIVATE)
        val shelf=SavedShelf(context); shelf.dir.mkdirs()
        val file=File.createTempFile("proof-fixture-", ".apk", shelf.dir)
        ledger.edit().putString(file.name,"""{"repo":"$old"}""").commit()
        try {
            val m=RepoMigration(context,c,StoredAuth(context), resolve = { _, _, _ -> RepoIdentity(42,new) })
            assertTrue(shelf.hasOrigin(old))
            try { m.rename(r,new,true); fail() } catch (_: ImportFailure) {}
            assertEquals(r,c.get(old)); assertNull(c.get(new))

            // An obsolete ledger entry without a file no longer blocks a verified rename.
            assertTrue(file.delete())
            assertTrue(ledger.contains(file.name))
            assertFalse(shelf.hasOrigin(old))
            assertEquals(new,m.rename(r,new,true).repo)
            assertNull(c.get(old)); assertNotNull(c.get(new))
        } finally { file.delete(); ledger.edit().remove(file.name).commit(); reset() }
    }
    @Test fun authConflictPreservesBothAndOfflineDoesNotMutate() {
        reset(); val c=Catalog(context); val r=populated(c); val v=StoredAuth(context)
        v.use(old,"oldFixture"); v.use(new,"otherFixture")
        try { migration(c).rename(r,new,true); fail() } catch (_: ImportFailure) {}
        assertEquals("oldFixture",v.tokenFor(old)); assertEquals("otherFixture",v.tokenFor(new)); assertEquals(r,c.get(old))
        val offline=RepoMigration(context,c,v, resolve = { _, _, _ -> throw java.net.UnknownHostException() })
        try { offline.rename(r,new,true); fail() } catch (_: java.net.UnknownHostException) {}
        assertEquals(r,c.get(old)); reset()
    }
}
