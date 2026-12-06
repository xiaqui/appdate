package jp.xiaqui.artifact

import android.content.Context

/** Network proof precedes mutation. Only the small local commit holds the shared data lock. */
internal class RepoMigration(context: Context,
    private val catalog: Catalog = Catalog(context),
    private val vault: StoredAuth = StoredAuth(context),
    private val resolve: (String, Long, String) -> RepoIdentity = run {
        val api = RepoIdentityApi(object : ReleaseAuth {
            override fun tokenFor(repository: String) = vault.readToken(repository, true)
            override fun commonToken() = vault.readToken("@common", true)
        }, GitHubRateLimits.app)
        val lookup: (String, Long, String) -> RepoIdentity = { name, id, credentials -> api.resolve(name, id, credentials) }
        lookup
    }, private val proveHistory: (Registration, String) -> Unit = { r, name ->
        val github = githubSourceForMigration(catalog, r)
            ?: throw ImportFailure("GitHub配布元がない登録は改名できません。表示設定だけ変更してください。")
        if (r.githubId == 0L && github.history.isEmpty() && SavedShelf(context).hasOrigin(r.repo))
            throw ImportFailure("旧IDとRelease履歴が未記録の保存APKがあります。出所の同一性を証明できないため移行を保留しました。旧登録で更新確認を成功させてから再試行してください。")
        if (r.githubId == 0L && (github.history.isNotEmpty() || github.inspected.isNotEmpty())) {
            val anchor = github.history.normalReleases().firstOrNull()?.id
                ?: throw ImportFailure("旧GitHub IDと履歴の同一性を証明できません。旧登録を保持しました。")
            val api = GitHubReleases(object : ReleaseAuth {
                override fun tokenFor(repository: String) = vault.readToken(r.repo, true)
                override fun commonToken() = vault.readToken("@common", true)
            }, GitHubRateLimits.app)
            try { api.confirmRelease(ReleaseLink(name, null, null, true), anchor) }
            catch (limit: GitHubRateLimitFailure) { throw limit }
            catch (interrupted: InterruptedException) { throw interrupted }
            catch (_: Exception) { throw ImportFailure("旧GitHub IDが未記録で、保存履歴のRelease IDを現在repoで確認できません。旧データを保持しました。権限・通信を確認して再試行してください。履歴のReleaseが削除済みなら推測移行しません。") }
        }
    }) {
    fun register(raw: String, previews: Boolean): Registration {
        val name = repoName(raw)
        if (catalog.rememberedId(name) == 0L && catalog.canonical(name) == name)
            return catalog.register(null, name, previews)
        val current = resolve(name, 0, name)
        synchronized(repoDataLock) {
            catalog.registeredIdentity(current.id, current.name)?.let { return it }
            return catalog.register(null, current.name, previews, current.id)
        }
    }
    fun finishAuth() = synchronized(repoDataLock) {
        catalog.pendingAuth()?.let { (old, new) ->
            var next = try { vault.readToken(new, true) } catch (_: ImportFailure) { null }
            val prior = try { vault.readToken(old, true) } catch (_: ImportFailure) {
                // The destination was verified before the atomic catalog switch. If the
                // old key is now lost, a readable destination is sufficient to finish.
                if (next == null) throw ImportFailure("新旧の個別認証を復号できません。現在名の個別PATを再入力し、登録編集→保存で完了してください。旧データは保持しています。")
                null
            }
            if (prior != null && next == null) {
                vault.use(new, prior)
                next = vault.readToken(new, true)
            }
            if (prior != null && next != prior)
                throw ImportFailure("登録は移行済みですが個別PATが競合しています。旧認証を保持しました。現在名の個別PAT設定で認証を解除し、登録編集→保存で旧認証の再コピーを実行してください。")
            vault.forget(old)
            catalog.authCleaned()
        }
    }

    /** Explicit user recovery for an orphan copy made before the catalog switch. */
    fun clearUnregisteredDestination(old: String, raw: String) = synchronized(repoDataLock) {
        val name = repoName(raw)
        catalog.requireIdle()
        if (name == old || catalog.get(old) == null || catalog.get(name) != null || catalog.canonical(name) != name)
            throw ImportFailure("旧登録・登録済みの変更先・移行済みの名前の認証はここでは解除できません。")
        vault.forget(name)
    }

    fun rename(r: Registration, raw: String, previews: Boolean): Registration {
        finishAuth()
        val requested = repoName(raw)
        if (requested == r.repo) return catalog.register(r.repo, requested, previews)
        val previous = resolve(r.repo, r.githubId, r.repo)
        val target = resolve(requested, 0, r.repo)
        val name = verifiedRename(r, previous, target)
        proveHistory(r, name)
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        return synchronized(repoDataLock) {
            catalog.requireIdle()
            if (catalog.get(r.repo)?.revision != r.revision)
                throw ImportFailure("確認中に登録が変わりました。編集を開き直してください。")
            if (name != r.repo && catalog.get(name) != null)
                throw ImportFailure("変更先は登録済みです。同一IDでも自動統合しません。双方の履歴・認証を確認して重複登録を解決してから再試行してください。")
            catalog.validateMigration(r, name, target.id)
            if (name != r.repo) vault.copyVerified(r.repo, name)
            val updated = catalog.migrate(r, name, target.id, previews)
            // If interrupted here, the atomic catalog also contains a cleanup record.
            // Keep both encrypted entries until recovery verifies the new entry again.
            finishAuth()
            updated
        }
    }
}

internal fun githubSourceForMigration(catalog: Catalog, r: Registration) =
    catalog.sources(r).firstOrNull { it.provider == PROVIDER_GITHUB }
