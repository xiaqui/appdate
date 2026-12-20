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
private val changeHeadings = setOf("変更内容", "変更点")
private val acceptanceHeadings = setOf("実機検収", "実機検収ポイント", "検収ポイント")
private val releaseVersionTitle = Regex("""(?:^|[ \t（(])v?[0-9]+(?:\.[0-9]+)+(?:$|[ \t（(])""",
    RegexOption.IGNORE_CASE)
private val deviceAcceptanceHeading = Regex(
    """^(?=.{1,120}の実機検収)(?=.*(?:[0-9]|・|Xperia|Pixel|Galaxy|Surface|Nexus|AQUOS|Tablet|Phone|端末|機種)).+の実機検収(?:ポイント)?$""",
    RegexOption.IGNORE_CASE)
private val reviewedPrHeader = Regex(
    """^(?:[ \t]*\n)*Reviewed PR: (?:#?[0-9]+|https://github\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/pull/[0-9]+)[ \t]*(?:\n|$)"""
)

private data class NoteHeading(val index: Int, val level: Int, val name: String)
private data class NoteFence(val marker: Char, val length: Int)

private fun fenceRun(line: String): NoteFence? {
    val trimmed = line.trimStart()
    val marker = trimmed.firstOrNull()?.takeIf { it == '`' || it == '~' } ?: return null
    val length = trimmed.takeWhile { it == marker }.length
    return if (length >= 3) NoteFence(marker, length) else null
}

private fun headings(lines: List<String>): List<NoteHeading> {
    val result = mutableListOf<NoteHeading>()
    var fence: NoteFence? = null
    lines.forEachIndexed { index, line ->
        val trimmed = line.trim()
        val run = fenceRun(line)
        val open = fence
        if (open != null) {
            if (run != null && run.marker == open.marker && run.length >= open.length &&
                trimmed.drop(run.length).isBlank()) fence = null
        } else if (run != null) {
            fence = run
        } else {
            markdownTitle.matchEntire(trimmed)?.let { heading ->
                result += NoteHeading(index, heading.groupValues[1].length,
                    heading.groupValues[2].trimEnd(':', '：').trim())
            }
        }
    }
    return result
}

private fun acceptanceHeading(name: String, markdown: Boolean) =
    name in acceptanceHeadings || markdown && deviceAcceptanceHeading.matches(name)

internal fun noteSections(note: ReleaseNoteText, packageName: String?): NoteSections {
    val input = note.text.replace("\r\n", "\n").replace('\r', '\n')
    val coreHeader = deliveryHeader.find(input)?.takeIf {
        packageName != null && it.value.lineSequence().any { line -> line.trim() == "Package: $packageName" }
    }?.value.orEmpty()
    val reviewed = if (coreHeader.isEmpty()) "" else
        reviewedPrHeader.find(input.removePrefix(coreHeader))?.value.orEmpty()
    val header = coreHeader + reviewed
    val lines = input.removePrefix(header).lines()
    val markdownHeadings = headings(lines)
    val wrapper = markdownHeadings.indexOfFirst { it.name == "リリースノート" }
    val title = when {
        wrapper >= 0 -> markdownHeadings.drop(wrapper + 1)
            .firstOrNull { it.level == 1 }?.takeIf { releaseVersionTitle.containsMatchIn(it.name) }
        else -> markdownHeadings.firstOrNull()?.takeIf { first ->
            first.level == 1 && releaseVersionTitle.containsMatchIn(first.name) &&
                markdownHeadings.any { it.index > first.index && acceptanceHeading(it.name, true) }
        }
    }
    val fallbackChanges = if (title == null) "" else {
        val nextHeading = markdownHeadings.firstOrNull { it.index > title.index }
        lines.subList(title.index + 1, nextHeading?.index ?: lines.size).joinToString("\n").trim()
    }
    val changes = mutableListOf<String>()
    val acceptance = mutableListOf<String>()
    var section: MutableList<String>? = null
    var sectionLevel = 6
    var fence: NoteFence? = null
    for (line in lines) {
        val trimmed = line.trim()
        val run = fenceRun(line)
        if (fence == null && run != null) {
            fence = run
            section?.add(line)
            continue
        } else if (fence != null && run != null && run.marker == fence.marker &&
            run.length >= fence.length && trimmed.drop(run.length).isBlank()) {
            fence = null
            section?.add(line)
            continue
        }
        if (fence == null) {
            val heading = markdownTitle.matchEntire(trimmed)
            val name = (heading?.groupValues?.get(2) ?: trimmed).trimEnd(':', '：').trim()
            val level = heading?.groupValues?.get(1)?.length ?: 6
            if (name in changeHeadings || acceptanceHeading(name, heading != null)) {
                section = if (name in changeHeadings) changes else acceptance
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
    return NoteSections(changes.joinToString("\n").trim().ifEmpty { fallbackChanges },
        acceptance.joinToString("\n").trim(), header.trim())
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
