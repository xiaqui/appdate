package jp.xiaqui.artifact

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Keep original filenames and v1 ledger keys; legacy files need no destructive migration. */
internal class SavedShelf(private val context: Context) {
    private val catalog = Catalog(context)
    private val integrity = ReleaseIntegrity(context)
    val dir = File(context.filesDir, "apks")
    private val ledger = context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE)
    fun entries(): List<File> = synchronized(lock) {
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        val missing = ledger.all.keys.filter { it == File(it).name && !File(dir,it).exists() }.map { File(dir,it) }
        (files.sortedByDescending { it.lastModified() } + missing)
    }
    private fun record(file: File) = runCatching { ledger.getString(file.name, null)?.let(::JSONObject) }.getOrNull()

    fun hasOrigin(repo: String): Boolean = synchronized(lock) {
        ledger.all.values.any { value ->
            runCatching { catalog.canonical(JSONObject(value as String).optString("repo")) == repo }.getOrDefault(false)
        }
    }

    private fun candidates(repo: String, asset: ReleaseApk, binding: ReleaseBinding? = null): List<File> {
        val oldKey = asset.legacyIdentity()
        val convertedGitHub = asset.sourceKey.startsWith("github|https://github.com|") && catalog.get(repo)?.let { registration ->
            catalog.sources(registration).any { it.provider == PROVIDER_GITHUB && it.key == asset.sourceKey && it.repository == repo }
        } == true
        return dir.listFiles().orEmpty().filter { file ->
            val r = record(file) ?: return@filter false
            val origin = r.optString("repo")
            val key = r.optString("asset")
            val legacyGitHub = '/' in origin && (asset.sourceKey == "github" || convertedGitHub)
            file.isFile && ((catalog.canonical(origin) == repo &&
                (key == asset.identity() || legacyGitHub && key == oldKey ||
                    convertedGitHub && '/' in origin && key == "github:$oldKey")) ||
                binding != null && bindings(r).any { sameAsset(it, binding) }) && normalOrigin(r)
        }
    }

    fun candidate(repo: String, asset: ReleaseApk) = candidates(repo, asset).firstOrNull()

    private fun sameAsset(a: ReleaseBinding, b: ReleaseBinding) = integrity.sameSource(a.source,b.source) &&
        a.releaseId == b.releaseId && a.assetId == b.assetId && a.name == b.name && a.list == b.list &&
        a.acceptance == b.acceptance

    private fun bindings(record: JSONObject): List<ReleaseBinding> {
        val values = record.optJSONArray("bindings") ?: return emptyList()
        return (0 until values.length()).map { ReleaseBinding.read(values.getJSONObject(it)) }
    }

    private fun normalOrigin(record: JSONObject): Boolean {
        val proofs = bindings(record)
        if (proofs.isNotEmpty()) return proofs.any { it.acceptance == null }
        return !record.has("acceptancePr") && !record.optString("tag").startsWith(ACCEPTANCE_TAG_PREFIX)
    }

    private fun legacyNeedsProof(record: JSONObject): Boolean {
        val repo = catalog.canonical(record.optString("repo"))
        val tag = record.optString("tag").takeIf { it.isNotEmpty() }
        val identity = record.optString("asset")
        if (identity.startsWith("forgejo|")) {
            val key = identity.substringBeforeLast('|') + "|" + identity.substringAfterLast('|').substringBefore(':')
            return integrity.needed(key, 0, tag)
        }
        if (repo.isEmpty()) return false
        if (record.optString("source") == "Forgejo Release") return true
        return integrity.needed(integrity.github(repo), 0, tag)
    }

    private fun authorizedHash(file: File, r: JSONObject): String {
        val actual = sha256File(file)
        if (actual != r.optString("sha256")) throw ImportFailure("保存後にAPKの内容が変わりました。再取得してください。")
        val proofs = bindings(r)
        val valid = if (proofs.isEmpty()) !legacyNeedsProof(r) else proofs.all {
            integrity.permits(it) && (it.expected == null || it.expected == actual)
        }
        if (!valid) throw ImportFailure("保存APKのSHA256SUMSを照合できません。該当Releaseから再取得してください。")
        return actual
    }

    fun <T> forInstall(file: File, use: () -> T): T = synchronized(lock) {
        if (file.canonicalFile.parentFile != dir.canonicalFile || !file.isFile)
            throw ImportFailure("保存APKの実体を確認できません。")
        val r = record(file)
        if (r == null && ledger.contains(file.name)) throw ImportFailure("保存APKの検証履歴を読み取れません。")
        if (r != null) authorizedHash(file, r)
        checkReleaseApk(file)
        val info = Installation.describe(context, file)
        if (info.signer.isBlank() || r != null && (r.optString("package") != info.pkg ||
                r.optString("signer") != info.signer || r.optLong("versionCode") != info.code) ||
            !info.sdk.supports(android.os.Build.VERSION.SDK_INT))
            throw ImportFailure("保存APKのパッケージ・署名・版・対応OSを確認できません。")
        val installed = Installation.installed(context, info.pkg)
        if (installed != null && installed.signer != info.signer)
            throw ImportFailure("導入済みアプリとAPKの署名が異なります。")
        use()
    }

    fun verified(repo: String, asset: ReleaseApk, expected: String? = asset.digest, binding: ReleaseBinding? = null,
        requiredProofs: List<ReleaseBinding> = emptyList(), expectedInfo: ApkInfo? = null): File? =
        synchronized(lock) {
            candidates(repo, asset, binding).firstOrNull { file ->
                val r = record(file) ?: return@firstOrNull false
                if (file.length() != asset.size) return@firstOrNull false
                if (expectedInfo != null && (r.optString("package") != expectedInfo.pkg ||
                        r.optString("signer") != expectedInfo.signer || r.optLong("versionCode") != expectedInfo.code))
                    return@firstOrNull false
                if (binding != null && (binding.list != null || integrity.needed(binding.source, binding.releaseId)) &&
                    bindings(r).none { sameAsset(it, binding) && it.expected != null }) return@firstOrNull false
                if (!bindings(r).containsAll(requiredProofs)) return@firstOrNull false
                runCatching { authorizedHash(file, r).let { expected == null || it.equals(expected, true) } }.getOrDefault(false)
            }
        }

    fun verifiedAcrossSources(info: ApkInfo, digest: String?): File? = synchronized(lock) {
        if (digest.isNullOrBlank()) return@synchronized null
        dir.listFiles().orEmpty().firstOrNull { file ->
            val r = record(file) ?: return@firstOrNull false
            file.isFile && r.optString("package") == info.pkg && r.optString("signer") == info.signer &&
                r.optLong("versionCode") == info.code && r.optString("sha256").equals(digest, true) && normalOrigin(r) &&
                runCatching { authorizedHash(file, r).equals(digest, true) }.getOrDefault(false)
        }
    }

    fun save(staged: File, name: String, info: ApkInfo, source: String, repo: String? = null,
        tag: String? = null, asset: ReleaseApk? = null, automatic: Boolean = false,
        bindings: List<ReleaseBinding> = emptyList()): File = synchronized(lock) {
        val sha = sha256File(staged)
        if (bindings.any { !integrity.permits(it) || it.expected != null && it.expected != sha })
            throw ImportFailure("SHA256SUMSの検証結果が保存APKと一致しません。")
        if (repo != null && asset != null) {
            val existing = verified(repo, asset, sha, bindings.lastOrNull(), expectedInfo = info)
                ?: verifiedAcrossSources(info, sha)
            if (existing != null) {
                val r = requireNotNull(record(existing))
                writeBindings(r, (bindings(r) + bindings).associateBy(ReleaseBinding::key).values.toList())
                if (!ledger.edit().putString(existing.name,r.toString()).commit())
                    throw ImportFailure("既存APKに照合済みの配布元を記録できません。")
                if (!automatic) pin(existing) else markPending(existing)
                return@synchronized existing
            }
        }
        makeRoom(info.pkg, staged.length(), automatic)
        val r = JSONObject().put("source",source).put("repo",repo).put("tag",tag).put("asset",asset?.identity())
            .put("name",name).put("package",info.pkg).put("versionCode",info.code).put("versionName",info.version)
            .put("label",info.label).put("automatic",automatic).put("pending",automatic)
            .put("minSdk",info.sdk.min).put("targetSdk",info.sdk.target).put("maxSdk",info.sdk.max)
            .put("sha256",sha).put("signer",info.signer).put("savedAt",System.currentTimeMillis())
        writeBindings(r, bindings)
        ApkStore(dir).save(staged, name, info.pkg, enforceFilenamePackageLimit=false) { file ->
            if (!ledger.edit().putString(file.name,r.toString()).commit())
                throw ImportFailure("APKの検証履歴を保存できません。")
        }
    }

    private fun writeBindings(record: JSONObject, rows: List<ReleaseBinding>) {
        if (rows.isNotEmpty()) record.put("bindings", JSONArray().apply { rows.forEach { put(it.json()) } })
    }

    fun protect(file: File) = synchronized(lock) { active[file.name]=(active[file.name] ?: 0)+1 }
    fun release(file: File) = synchronized(lock) {
        val count=(active[file.name] ?: 1)-1
        if(count<=0) active.remove(file.name) else active[file.name]=count
        Unit
    }
    fun markPending(file: File) = synchronized(lock) {
        val r=record(file) ?: throw ImportFailure("保存履歴を照合できません。")
        if (!ledger.edit().putString(file.name,r.put("pending",true).toString()).commit())
            throw ImportFailure("インストール待ち状態を保存できません。")
    }
    fun pending(file: File) = synchronized(lock) { record(file)?.optBoolean("pending") == true }
    fun pin(file: File) = synchronized(lock) {
        val r=record(file) ?: return@synchronized
        if (r.optBoolean("automatic")) {
            r.put("automatic",false)
            if (!ledger.edit().putString(file.name,r.toString()).commit()) throw ImportFailure("APKの保護設定を保存できません。")
        }
    }
    private fun makeRoom(pkg: String, bytes: Long, allowAutomaticCleanup: Boolean) {
        val rows=dir.listFiles().orEmpty().filter { it.isFile }.map { f ->
            val r=record(f)
            val signer=r?.optString("signer").orEmpty()
            val valid=r != null && runCatching { authorizedHash(f,r) }.isSuccess
            RetainedApk(f.name,retainedPackage(f.name,r?.optString("package").orEmpty()),r?.optLong("versionCode") ?: 0,signer,
                f.length(),r?.optLong("savedAt") ?: 0,r?.optBoolean("automatic") == true,r?.optBoolean("pending") == true || f.name in active,valid)
        }
        if (!allowAutomaticCleanup) {
            if (!storageFits(rows,pkg,bytes))
                throw ImportFailure("保存上限です。「保存したAPK」で不要な世代を削除して再試行してください。")
            return
        }
        val plan=retentionPlan(rows,pkg,bytes) { Installation.installed(context,it) }
            ?: throw UpdateDeferred("保存上限のため保留。手動保存・インストール待ち・唯一の復旧APKは自動削除しません。「保存したAPK」で整理してください。")
        for (name in plan) {
            val file=File(dir,name); val r=record(file) ?: continue
            r.put("removedAt",System.currentTimeMillis())
            if (!ledger.edit().putString(name,r.toString()).commit()) throw ImportFailure("整理履歴を保存できません。")
            if (!file.delete()) throw ImportFailure("旧自動取得APKを整理できません。取得を保留します。")
        }
    }
    fun ready(): List<Pair<File,ApkInfo>> = synchronized(lock) {
        entries().mapNotNull { file ->
            val r=record(file) ?: return@mapNotNull null
            if (!r.optBoolean("pending")) return@mapNotNull null
            val info=ApkInfo(r.optString("package"),r.optString("label",r.optString("package")),r.optString("versionName"),
                r.optLong("versionCode"),r.optString("signer"),ApkSdk(r.optInt("minSdk"),r.optInt("targetSdk"),r.optInt("maxSdk")))
            val local=runCatching { Installation.installed(context,info.pkg) }.getOrNull()
            if (!file.isFile || local != null && local.signer==info.signer && local.code>=info.code) {
                r.put("pending",false); ledger.edit().putString(file.name,r.toString()).commit()
                return@mapNotNull null
            }
            if (!updateEligible(info,local,android.os.Build.VERSION.SDK_INT) ||
                !runCatching { authorizedHash(file,r) }.isSuccess) return@mapNotNull null
            file to info
        }.groupBy { it.second.pkg }.values.map { it.maxBy { row -> row.second.code } }
    }

    fun describe(file: File): String {
        val r = record(file)
        val origin = r?.optString("source")?.takeIf { it.isNotBlank() }
            ?: if (r?.has("repo") == true) "GitHub Release" else "旧保存分・出所未記録"
        return buildString {
            appendLine(r?.optString("name")?.ifEmpty { null } ?: file.name)
            append(origin)
            if (r?.has("repo") == true) append(" · " + catalog.canonical(r.optString("repo")) + " " + r.optString("tag"))
            append("\n保存 " + StoreTime.local(r?.optLong("savedAt",file.lastModified()) ?: file.lastModified()))
            if (r?.has("package") == true) append("\n" + r.optString("package") + " " + r.optString("versionName") + " (" + r.optLong("versionCode") + ")")
            if (r?.optBoolean("automatic") == true) append("\n自動取得" + if (r.optBoolean("pending")) "・インストール待ち（保護）" else "・安全な旧世代のみ整理対象")
            if (r?.has("removedAt") == true) append("\n自動整理済み（履歴を保持）")
            if (!file.isFile) append("\n実体が見つかりません。履歴を保持しています。")
        }
    }
    fun delete(file: File) = synchronized(lock) {
        if (!file.delete()) throw ImportFailure("ファイルを削除できません。履歴を保持します。")
        ledger.edit().remove(file.name).apply()
    }
    companion object { private val lock = repoDataLock; private val active=mutableMapOf<String,Int>() }
}
