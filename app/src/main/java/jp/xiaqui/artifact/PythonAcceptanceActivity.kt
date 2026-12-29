package jp.xiaqui.artifact

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class PythonAcceptanceActivity : Activity() {
    private val downloads by lazy { PythonDownloads(this) }
    private var sourceToBind: PythonSource? = null
    private var active: PythonCancellation? = null
    private lateinit var panel: LinearLayout

    private var message = ""
    private val changes = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        // A worker from a previous Activity may finish after this screen has been created.
        if (active == null && key?.startsWith("file:") == true) render()
    }

    override fun onStart() {
        super.onStart()
        downloads.observe(changes, true)
        render(message)
    }

    override fun onStop() {
        downloads.observe(changes, false)
        super.onStop()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        title = "Python検収"
        sourceToBind = state?.getString("repo")?.let { repo ->
            state.getString("path")?.let { PythonSource.parse(repo, it) }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        sourceToBind?.let { source ->
            out.putString("repo", source.repo)
            out.putString("path", source.path)
        }
    }

    override fun onDestroy() {
        active?.cancel()
        super.onDestroy()
    }

    private fun render(message: String = "") {
        this.message = message
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        setContentView(ScrollView(this).apply { addView(panel) })
        if (message.isNotEmpty()) label(message, selectable = true)
        if (active != null) {
            button("取得を中止") { if (active?.cancel() == true) render("取得の中止を要求しました。") }
        } else button("Pythonファイルを登録") { register() }
        val entries = downloads.registrations()
        label("Python検収の登録一覧（${entries.size}件）")
        for (entry in entries) {
            val source = entry.source
            label("Download/${source.name}\n${source.repo} · ${source.path}", selectable = true)
            if (entry.recoveryPending) label("中断した保存の復旧待ち")
            else if (entry.commit.isNotEmpty()) label("保存済みSHA\n${entry.commit}", selectable = true)
            if (active != null) continue
            button("commit SHAを指定して取得") { fetch(entry) }
            button("保存先を選び直す") { picker(source) }
            button("中断した保存を復旧") {
                AlertDialog.Builder(this)
                    .setMessage("退避が残っている場合、更新直前の内容をDownload/${source.name} に戻します。")
                    .setNegativeButton("戻る", null).setPositiveButton("復旧") { _, _ ->
                        runWork {
                            if (downloads.recover(entry)) "更新前の内容へ戻しました。\nDownload/${source.name}"
                            else "復旧が必要な保存はありません。"
                        }
                    }.show()
            }
            button("登録解除") {
                AlertDialog.Builder(this).setMessage("Download/${source.name} のPython検収登録を解除します。")
                    .setNegativeButton("戻る", null).setPositiveButton("登録解除") { _, _ ->
                        runWork { downloads.remove(entry); "登録を解除しました。" }
                    }.show()
            }
        }
    }

    private fun register() {
        val repo = input("owner/repo")
        val path = input("repo内の相対パス（例 scripts/blast.py）")
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(repo)
            addView(path)
        }
        val dialog = AlertDialog.Builder(this).setTitle("Pythonファイルを登録").setView(form)
            .setNegativeButton("戻る", null).setPositiveButton("保存先を選ぶ", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val source = PythonSource.parse(repo.text.toString(), path.text.toString())
                    dialog.dismiss()
                    picker(source)
                } catch (error: ImportFailure) {
                    path.error = error.message
                }
            }
        }
        dialog.show()
    }

    @Suppress("DEPRECATION") // Standard activity-result API, minSdk 23.
    private fun picker(source: PythonSource) {
        AlertDialog.Builder(this).setTitle("Download/${source.name}")
            .setMessage("内部ストレージのDownload直下にある同名ファイルを選び、読み書きを許可してください。まだファイルがない場合は、先にPydroidなどで同名ファイルを用意してください。")
            .setNegativeButton("戻る", null).setPositiveButton("ファイルを選ぶ") { _, _ ->
                sourceToBind = source
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").addFlags(PYTHON_GRANT or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                try {
                    startActivityForResult(intent, PICK_DOWNLOAD)
                } catch (_: android.content.ActivityNotFoundException) {
                    sourceToBind = null
                    render("システムのファイル選択画面を開けませんでした。")
                }
            }.show()
    }

    @Deprecated("Uses the Android system document picker activity result.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_DOWNLOAD) return
        val source = sourceToBind
        sourceToBind = null
        val uri: Uri = data?.data ?: return
        if (source == null || resultCode != RESULT_OK) return
        val flags = data.flags
        runWork {
            downloads.bind(source, uri, flags)
            "Download/${source.name} を登録しました。"
        }
    }

    private fun fetch(entry: PythonRegistration) {
        val sha = input("完全な40桁のcommit SHA")
        val dialog = AlertDialog.Builder(this).setTitle("Download/${entry.source.name}").setView(sha)
            .setNegativeButton("戻る", null).setPositiveButton("取得して保存", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val pinned = pythonCommit(sha.text.toString())
                    dialog.dismiss()
                    val cancellation = PythonCancellation()
                    runWork(cancellation) { downloads.fetch(entry, pinned, cancellation) }
                } catch (error: ImportFailure) {
                    sha.error = error.message
                }
            }
        }
        dialog.show()
    }

    private fun runWork(cancellation: PythonCancellation? = null, operation: () -> String) {
        // All operations use one worker, including operations submitted across Activity recreation.
        panel.isEnabled = false
        for (index in 0 until panel.childCount) panel.getChildAt(index).isEnabled = false
        active = cancellation
        if (cancellation != null) render("取得・照合中…")
        PythonDownloads.worker.execute {
            val message = try {
                operation()
            } catch (_: InterruptedException) {
                "取得を中止しました。"
            } catch (error: ImportFailure) {
                error.message.orEmpty()
            } catch (_: SecurityException) {
                "Downloadファイルのアクセスが拒否されました。保存先を選び直してください。"
            } catch (_: Exception) {
                "取得または保存に失敗しました。通信とDownloadファイルを確認して再試行してください。"
            }
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    active = null
                    render(message)
                }
            }
        }
    }

    private fun input(hint: String) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        isSingleLine = true
    }

    private fun label(value: String, selectable: Boolean = false) = panel.addView(TextView(this).apply {
        text = value
        setTextIsSelectable(selectable)
    })

    private fun button(value: String, action: () -> Unit) = panel.addView(Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { action() }
    })

    companion object { private const val PICK_DOWNLOAD = 1 }
}
