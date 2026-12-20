package jp.xiaqui.artifact

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal fun LinearLayout.noteText(value: String, heading: Boolean = false) {
    if (value.isEmpty()) return
    addView(TextView(context).apply {
        text = value
        textSize = if (heading) 18f else 15f
        setTextIsSelectable(!heading)
    })
}

internal fun LinearLayout.disclosure(title: String, expanded: Boolean = false, content: LinearLayout.() -> Unit) {
    val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = if (expanded) View.VISIBLE else View.GONE
        content()
    }
    addView(Button(context).apply {
        isAllCaps = false
        text = "$title ${if (expanded) "▲" else "▼"}"
        setOnClickListener {
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            text = "$title ${if (open) "▲" else "▼"}"
        }
    })
    addView(body)
}

internal class ReleaseNotePanel(private val activity: Activity, private val packageName: String?,
    private val acceptanceExpanded: Boolean, private val load: (ReleaseNotesTarget) -> NoteResult,
    private val autoFetch: Boolean = false, private val target: () -> ReleaseNotesTarget?) {
    val changes = column(activity)
    val acceptance = column(activity)
    val full = column(activity)
    val technical = column(activity)
    private var watchKey: String? = null
    private data class DisplayState(val key: String?, val result: NoteResult?, val loading: Boolean)
    private var displayState: DisplayState? = null

    fun refresh() {
        val current = target()
        val key = current?.key
        if (key != null && watchKey != key) {
            watchKey = key
            if (!releaseNoteRequests.observe(key) { showIfCurrent(key) }) watchKey = null
        }
        val result = key?.let(releaseNoteRequests::value)
        if (autoFetch && current != null && result == null && watchKey != key) {
            request(current)
            return
        }
        show(current, result, result == null && watchKey == key && key != null)
    }

    private fun request(current: ReleaseNotesTarget) {
        watchKey = current.key
        show(current, null, loading = true)
        releaseNoteRequests.request(current.key, releaseNoteExecutor,
            { runCatching { load(current) }.getOrDefault(NoteResult.Failed) },
            { showIfCurrent(current.key) })
    }

    private fun showIfCurrent(key: String) {
        activity.runOnUiThread {
            if (watchKey == key) watchKey = null
            if (!activity.isDestroyed && !activity.isFinishing && changes.isAttachedToWindow) refresh()
        }
    }

    private fun show(current: ReleaseNotesTarget?, result: NoteResult?, loading: Boolean) {
        val next = DisplayState(current?.key, result, loading)
        if (displayState == next) return
        displayState = next
        for (group in listOf(changes, acceptance, full, technical)) group.removeAllViews()
        changes.noteText("変更内容", heading = true)
        val note = (result as? NoteResult.Available)?.note
        val sections = note?.let { noteSections(it, packageName) }
        val changesText = when {
            loading -> "リリースノートを取得中…"
            result == NoteResult.Failed -> "リリースノートを取得できませんでした。"
            result == NoteResult.Missing -> "対象版のリリースノートを確認できません。"
            current == null -> "対象のリリースノートは確認できません。"
            result == null -> "リリースノート未取得"
            else -> sections?.changes?.ifEmpty { null } ?: "変更内容の記載なし"
        }
        if (changesText.length > 1500 || changesText.count { it == '\n' } > 16)
            changes.disclosure("変更内容を表示") { noteText(changesText) }
        else changes.noteText(changesText)
        if (current != null && !loading && (result == null || result == NoteResult.Failed)) {
            changes.addView(Button(activity).apply {
                isAllCaps = false
                text = "リリースノートを取得"
                setOnClickListener {
                    if (target()?.key != current.key) { refresh(); return@setOnClickListener }
                    releaseNoteRequests.discard(current.key, NoteResult.Failed)
                    request(current)
                }
            })
        }
        acceptance.disclosure("実機検収ポイント", acceptanceExpanded) {
            noteText(if (note == null) changesText else
                sections?.acceptance?.ifEmpty { null } ?: "実機検収ポイントの記載なし")
        }
        if (note != null && note.text.isNotBlank()) full.disclosure("リリースノート全文") {
            if (note.truncated) noteText("先頭16,384文字を表示しています。")
            noteText(note.text)
        }
        technical.noteText(sections?.technical.orEmpty())
    }

    private fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
}
