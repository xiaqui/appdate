package jp.xiaqui.artifact

import org.json.JSONObject
import java.util.concurrent.Executor
import java.util.concurrent.Executors

internal const val RELEASE_NOTE_LIMIT = 16_384

internal data class ReleaseNoteText(val text: String, val truncated: Boolean = false)

internal fun jsonReleaseNote(row: JSONObject): ReleaseNoteText? {
    if (row.isNull("body")) return null
    val body = row.opt("body") as? String ?: return null
    return ReleaseNoteText(body.take(RELEASE_NOTE_LIMIT), body.length > RELEASE_NOTE_LIMIT)
}

internal data class NoteSections(val changes: String, val acceptance: String, val technical: String)

private val deliveryHeader = Regex(
    """^Source: [0-9a-fA-F]{40}[ \t]*\n(?:[ \t]*\n)*Package: [A-Za-z0-9_.]+[ \t]*\nVersion code: [0-9]+[ \t]*\n(?:[ \t]*\n)*APK SHA-256: [0-9a-fA-F]{64}[ \t]*(?:\n|$)"""
)
private val markdownTitle = Regex("""^(#{1,6})[ \t]+(.+?)(?:[ \t]+#+)?$""")
private val noteHeadings = setOf("変更内容", "変更点", "実機検収", "実機検収ポイント", "検収ポイント")

internal fun noteSections(note: ReleaseNoteText, packageName: String?): NoteSections {
    val input = note.text.replace("\r\n", "\n").replace('\r', '\n')
    val header = deliveryHeader.find(input)?.takeIf {
        packageName != null && it.value.lineSequence().any { line -> line.trim() == "Package: $packageName" }
    }?.value.orEmpty()
    val changes = mutableListOf<String>()
    val acceptance = mutableListOf<String>()
    var section: MutableList<String>? = null
    var sectionLevel = 6
    var fence: Char? = null
    for (line in input.removePrefix(header).lineSequence()) {
        val trimmed = line.trim()
        val marker = trimmed.firstOrNull()?.takeIf { it == '`' || it == '~' }
        if (marker != null && trimmed.takeWhile { it == marker }.length >= 3 && (fence == null || fence == marker)) {
            fence = if (fence == null) marker else null
            section?.add(line)
            continue
        }
        if (fence == null) {
            val heading = markdownTitle.matchEntire(trimmed)
            val name = (heading?.groupValues?.get(2) ?: trimmed).trimEnd(':', '：').trim()
            val level = heading?.groupValues?.get(1)?.length ?: 6
            if (name in noteHeadings) {
                section = when (name) {
                    "変更内容", "変更点" -> changes
                    "実機検収", "実機検収ポイント", "検収ポイント" -> acceptance
                    else -> null
                }
                sectionLevel = level
                continue
            }
            if (heading != null) {
                if (level <= sectionLevel) section = null
                else section?.add(heading.groupValues[2])
                continue
            }
        }
        section?.add(line)
    }
    return NoteSections(changes.joinToString("\n").trim(), acceptance.joinToString("\n").trim(), header.trim())
}

internal sealed interface NoteResult {
    data class Available(val note: ReleaseNoteText) : NoteResult
    data object Missing : NoteResult
    data object Failed : NoteResult
}

internal data class ReleaseNotesTarget(val repo: String, val source: DistributionSource,
    val binding: ReleaseBinding, val tag: String, val auth: String) {
    val key: String get() = releaseNoteKey(source, binding, tag, auth)
}

internal fun releaseNoteKey(source: DistributionSource, binding: ReleaseBinding, tag: String, auth: String): String =
    listOf(source.key, source.repository, source.authKey, auth, tag,
        binding.releaseId.toString(), binding.assetId.toString(), binding.name).joinToString("\u0000")

internal val releaseNoteRequests = LatestSingleFlight<NoteResult>()
internal val releaseNoteExecutor: Executor = Executors.newSingleThreadExecutor()

internal class LatestSingleFlight<T> {
    private data class Outcome<T>(val value: T)
    private val waiting = mutableMapOf<String, MutableList<(T) -> Unit>>()
    private val results = LinkedHashMap<String, Outcome<T>>(16, 0.75f, true)

    @Synchronized fun value(key: String): T? = results[key]?.value

    @Synchronized fun remember(key: String, value: T, retain: (T) -> Boolean = { false }) {
        if (results[key]?.let { retain(it.value) } == true) return
        results[key] = Outcome(value)
        while (results.size > 16) results.entries.iterator().run { next(); remove() }
    }

    @Synchronized fun discard(key: String, value: T) {
        if (results[key]?.value == value) results.remove(key)
    }

    @Synchronized fun observe(key: String, deliver: (T) -> Unit): Boolean =
        waiting[key]?.add(deliver) == true

    fun request(key: String, executor: Executor, load: () -> T, deliver: (T) -> Unit) {
        var cached: Outcome<T>? = null
        var start = false
        synchronized(this) {
            cached = results[key]
            if (cached != null) Unit
            else {
                val callbacks = waiting[key]
                if (callbacks == null) {
                    waiting[key] = mutableListOf(deliver)
                    start = true
                } else callbacks += deliver
            }
        }
        cached?.let { deliver(it.value); return }
        if (!start) return
        executor.execute {
            val loaded = load()
            val (outcome, callbacks) = synchronized(this) {
                val newer = results[key]
                if (newer == null) remember(key, loaded)
                (newer?.value ?: loaded) to waiting.remove(key).orEmpty()
            }
            callbacks.forEach { it(outcome) }
        }
    }
}
