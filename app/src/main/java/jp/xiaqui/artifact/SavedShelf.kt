package jp.xiaqui.artifact

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Keep original filenames and v1 ledger keys; legacy files need no destructive migration. */
internal class SavedShelf(private val context: Context,
    private val apkDescribe: (File) -> ApkInfo = { Installation.describe(context,it) },
    private val installedLookup: (String) -> ApkInfo? = { Installation.installed(context,it) }) {
    private val catalog = Catalog(context)
    private val integrity = ReleaseIntegrity(context)
    val dir = File(context.filesDir, "apks")
    private val ledger = context.getSharedPreferences("saved-release-v1", Context.MODE_PRIVATE)
    private fun snapshot(): Array<File>? = dir.listFiles() ?: context.filesDir.listFiles()
        ?.takeIf { siblings -> siblings.none { it.name == dir.name } }
        ?.let { emptyArray() }

    fun entries(): List<File> = synchronized(lock) {
        val snapshot = snapshot() ?: return@synchronized emptyList()
        val names = snapshot.mapTo(mutableSetOf()) { it.name }
        val missing = ledger.all.keys.filter { it == File(it).name && it !in names && it !in active }
        if (missing.isNotEmpty()) {
            val edit = ledger.edit()
            missing.forEach(edit::remove)
            edit.commit()
        }
        snapshot.filter { it.isFile }.sortedByDescending { it.lastModified() }
    }
    private fun record(file: File) = runCatching { ledger.getString(file.name, null)?.let(::JSONObject) }.getOrNull()

    internal data class ReleaseReference(val repo: String, val tag: String, val binding: ReleaseBinding) {
        val fingerprint get() = listOf(repo, tag, binding.source, binding.releaseId.toString(),
            binding.assetId.toString(), binding.name).joinToString("\u0000")
    }
    fun releaseReference(file: File): ReleaseReference? = synchronized(lock) {
        if (file.canonicalFile.parentFile != dir.canonicalFile || !file.isFile) return@synchronized null
        val row = record(file) ?: return@synchronized null
        val repo = row.optString("repo").takeIf { it.isNotBlank() } ?: return@synchronized null
        val currentRepo = catalog.canonical(repo)
        val registration = catalog.get(currentRepo) ?: return@synchronized null
        val binding = savedReleaseBinding(row.optString("asset"), bindings(row), catalog.sources(registration),
            integrity.github(repo), integrity::sourceKey, integrity::sameSource) ?: return@synchronized null
        ReleaseReference(currentRepo, row.optString("tag"), binding)
    }

    fun installedReleaseFile(repo: String, installed: ApkInfo, digest: String): File? = synchronized(lock) {
        val matching = dir.listFiles().orEmpty().mapNotNull { file ->
            val row = record(file) ?: return@mapNotNull null
            if (catalog.canonical(row.optString("repo")) != repo ||
                row.optString("package") != installed.pkg || row.optLong("versionCode") != installed.code ||
                row.optString("signer") != installed.signer || !row.optString("sha256").equals(digest, true) ||
                !file.isFile || !normalOrigin(row)) return@mapNotNull null
            val reference = runCatching { releaseReference(file) }.getOrNull()
                ?.takeIf { it.tag.isNotBlank() && it.binding.acceptance == null } ?: return@mapNotNull null
            if (!runCatching { authorizedHash(file, row).equals(digest, true) }.getOrDefault(false))
                return@mapNotNull null
            file to reference.fingerprint
        }
        matching.firstOrNull()?.takeIf { first -> matching.all { it.second == first.second } }?.first
    }

    fun hasOrigin(repo: String): Boolean = synchronized(lock) {
        val files = snapshot() ?: throw ImportFailure("保存APKの実体を確認できません。")
        files.any { file ->
            file.isFile && record(file)?.optString("repo")?.let(catalog::canonical) == repo
        }
    }

    fun trackedReleaseIds(source: String): Set<Long> = synchronized(lock) {
        dir.listFiles().orEmpty().asSequence().filter { it.isFile }
            .mapNotNull(::record).flatMap { record -> runCatching { bindings(record) }.getOrDefault(emptyList()).asSequence() }
            .filter { it.releaseId > 0 && integrity.sameSource(it.source, source) }
            .map { it.releaseId }.toSet()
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

    fun <T> forInstall(file: File, use: (ApkInfo) -> T): T = synchronized(lock) {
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
        use(info)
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
        bindings: List<ReleaseBinding> = emptyList(), onCleanup: (Int) -> Unit = {}): File = synchronized(lock) {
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
        if (staged.length() !in 1..MAX_INPUT) throw ImportFailure("APKがサイズ上限外です（単体約${decimalMb(MAX_INPUT)}）。")
        val r = JSONObject().put("source",source).put("repo",repo).put("tag",tag).put("asset",asset?.identity())
            .put("name",name).put("package",info.pkg).put("versionCode",info.code).put("versionName",info.version)
            .put("label",info.label).put("automatic",automatic).put("pending",automatic)
            .put("minSdk",info.sdk.min).put("targetSdk",info.sdk.target).put("maxSdk",info.sdk.max)
            .put("sha256",sha).put("signer",info.signer).put("savedAt",System.currentTimeMillis())
        writeBindings(r, bindings)
        val incoming = IncomingUpdate(info.pkg, info.code, info.signer,
            repo != null && asset != null && normalOrigin(r) && info.sdk.supports(android.os.Build.VERSION.SDK_INT))
        val plan = cleanupPlan(info.pkg, incoming)
        var reserved: File? = null
        val saved = try {
            ApkStore(dir).save(staged, name, info.pkg) { file ->
                reserved = file
                if (!ledger.edit().putString(file.name, r.toString()).commit())
                    throw ImportFailure("APKの検証履歴を保存できません。")
            }
        } catch (failure: Exception) {
            reserved?.takeUnless(File::exists)?.let { ledger.edit().remove(it.name).commit() }
            throw failure
        }
        completeRetention(plan, ::removeRetainedApk)
        if (plan.isNotEmpty()) onCleanup(plan.size)
        saved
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
    internal fun cleanupPlan(pkg: String, incoming: IncomingUpdate): List<String> = synchronized(lock) {
        if (!incoming.valid || incoming.pkg != pkg || incoming.signer.isBlank()) return@synchronized emptyList()
        val rows = dir.listFiles().orEmpty().filter(File::isFile).mapNotNull { file ->
            val record = record(file) ?: return@mapNotNull null
            if (record.optString("package") != pkg) return@mapNotNull null
            file to record
        }
        if (rows.any { (_, record) -> record.optString("signer") == incoming.signer &&
                record.optLong("versionCode") >= incoming.code }) return@synchronized emptyList()
        val inspected = rows.associate { (file, _) -> file to runCatching { apkDescribe(file) }.getOrNull() }
        val ambiguous = inspected.values.filterNotNull().filter {
            it.pkg == pkg && it.signer == incoming.signer && it.code > 0
        }.groupingBy(ApkInfo::code).eachCount().filterValues { it > 1 }.keys
        rows.mapNotNull { (file, record) ->
            val actual = inspected[file] ?: return@mapNotNull null
            val recordedSdk = ApkSdk(record.optInt("minSdk"),record.optInt("targetSdk"),record.optInt("maxSdk"))
            val matches = actual.pkg == pkg && actual.signer == incoming.signer && actual.signer.isNotBlank() &&
                record.optString("signer") == actual.signer && record.optLong("versionCode") == actual.code &&
                recordedSdk == actual.sdk
            if (!matches || actual.code >= incoming.code || actual.code in ambiguous || file.name in active ||
                !normalOrigin(record) || record.optString("repo").isBlank() || record.optString("asset").isBlank() ||
                !actual.sdk.supports(android.os.Build.VERSION.SDK_INT) ||
                runCatching { authorizedHash(file,record) }.isFailure) return@mapNotNull null
            file.name to (record.optLong("savedAt").takeIf { it > 0 } ?: file.lastModified())
        }.sortedWith(compareBy<Pair<String,Long>> { it.second }.thenBy { it.first }).map { it.first }
    }

    internal fun removeRetainedApk(name: String) = synchronized(lock) {
        val file = File(dir, name)
        if (name != file.name || name in active || !file.isFile || record(file) == null)
            throw ImportFailure("整理するAPKの保存情報を確認できません。")
        delete(file)
    }
    fun ready(): List<Pair<File,ApkInfo>> = synchronized(lock) {
        newestReady(entries().mapNotNull { file ->
            val r=record(file) ?: return@mapNotNull null
            if (!r.optBoolean("pending")) return@mapNotNull null
            val info=ApkInfo(r.optString("package"),r.optString("label",r.optString("package")),r.optString("versionName"),
                r.optLong("versionCode"),r.optString("signer"),ApkSdk(r.optInt("minSdk"),r.optInt("targetSdk"),r.optInt("maxSdk")))
            val local=runCatching { installedLookup(info.pkg) }.getOrNull()
            if (!file.isFile) return@mapNotNull null
            if (local != null && local.signer==info.signer && local.code>=info.code) {
                r.put("pending",false); ledger.edit().putString(file.name,r.toString()).commit()
                return@mapNotNull null
            }
            if (!updateEligible(info,local,android.os.Build.VERSION.SDK_INT) ||
                !runCatching { authorizedHash(file,r) }.isSuccess) return@mapNotNull null
            file to info
        })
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
            if (r?.optBoolean("automatic") == true) append("\n自動取得" + if (r.optBoolean("pending")) "・インストール待ち" else "・上位版保存時に旧世代を整理可能")
            if (!file.isFile) append("\n実体が見つかりません。")
        }
    }
    fun delete(file: File) = synchronized(lock) {
        if (file.canonicalFile.parentFile != dir.canonicalFile || file.name in active || !file.isFile || !file.delete())
            throw ImportFailure("ファイルを削除できません。")
        ledger.edit().remove(file.name).commit()
        Unit
    }
    companion object { private val lock = repoDataLock; private val active=mutableMapOf<String,Int>() }
}

internal fun savedReleaseBinding(assetIdentity: String, bindings: List<ReleaseBinding>,
    sources: List<DistributionSource>, legacyGitHub: String, proofKey: (DistributionSource) -> String,
    sameSource: (String, String) -> Boolean): ReleaseBinding? {
    val source = sources.singleOrNull {
        it.approved && (assetIdentity.startsWith("${it.key}:") ||
            assetIdentity.startsWith("github:") && it.provider == PROVIDER_GITHUB &&
            sameSource(proofKey(it), legacyGitHub))
    } ?: return null
    val assetKey = if (assetIdentity.startsWith("github:")) "github" else source.key
    val sourceProof = proofKey(source)
    return bindings.singleOrNull {
        it.releaseId > 0 && it.assetId > 0 && assetIdentity.startsWith("$assetKey:${it.assetId}:") &&
            sameSource(sourceProof, it.source)
    }
}

internal fun newestReady(rows: List<Pair<File,ApkInfo>>): List<Pair<File,ApkInfo>> =
    rows.groupBy { it.second.pkg }.values.map { it.maxBy { row -> row.second.code } }
