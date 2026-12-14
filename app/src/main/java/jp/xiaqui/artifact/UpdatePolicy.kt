package jp.xiaqui.artifact

internal class UpdateDeferred(message: String) : java.io.IOException(message)

internal data class IncomingUpdate(val pkg: String, val code: Long, val signer: String, val valid: Boolean)

internal fun decimalMb(bytes: Long): String = String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)

internal fun updateEligible(info: ApkInfo, local: ApkInfo?, api: Int) =
    info.sdk.supports(api) && compareInstalled(info,local,false)=="更新候補"

internal fun completeRetention(plan: List<String>, remove: (String) -> Unit): Int {
    var removed=0
    try {
        for (old in plan) {
            remove(old)
            removed++
        }
    } catch (failure: ImportFailure) {
        throw ImportFailure("古いAPKの整理に失敗しました。新しいAPKと整理済み履歴は保持します。")
    }
    return removed
}
