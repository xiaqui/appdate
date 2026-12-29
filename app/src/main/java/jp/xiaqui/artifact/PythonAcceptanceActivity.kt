package jp.xiaqui.artifact

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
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
    private var prepared: PreparedPython? = null
    private var active: PythonCancellation? = null
    private lateinit var panel: LinearLayout

    private var working = false
    private var message = ""
    private val changes = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        // A worker from a previous Activity may finish after this screen has been created.
        if (!working && key?.startsWith("file:") == true) render()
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
        prepared = lastNonConfigurationInstance as? PreparedPython
        sourceToBind = state?.getString("repo")?.let { repo ->
            state.getString("path")?.let { PythonSource.parse(repo, it) }
        }
    }

    // Keep verified bytes across rotation, never in the size-limited saved-state Bundle.
    override fun onRetainNonConfigurationInstance(): Any? = prepared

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
        } else if (!working) button("Pythonファイルを登録") { register() }
        val entries = downloads.registrations()
        label("Python検収の登録一覧（${entries.size}件）")
        for (entry in entries) {
            val source = entry.source
            label("Download/${source.name}\n${source.repo} · ${source.path}", selectable = true)
            if (entry.recoveryPending) label("中断した保存の復旧待ち")
            else if (entry.commit.isNotEmpty()) {
                label("保存済みSHA\n${entry.commit}", selectable = true)
                label("SHA-256\n${entry.digest}", selectable = true)
            } else label("未保存")
            if (working) continue
            button("SHA・コミットURLで取得") { fetch(entry) }
            button("保存先を選び直す") { picker(source, REBIND) }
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
        val sha = input("SHA（7〜40桁）または同じrepoのコミットURL")
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(repo)
            addView(path)
            addView(sha)
            addView(TextView(this@PythonAcceptanceActivity).apply {
                text = "取得・照合後、内部ストレージ → Download 直下を指定します。同名ファイルがあるときは「既存を上書き」を選んでください。"
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle("Pythonファイルを登録")
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton("戻る", null).setNeutralButton("既存を上書き", null)
            .setPositiveButton("新規作成", null).create()
        fun start(request: Int) {
            val source = try {
                PythonSource.parse(repo.text.toString(), path.text.toString())
            } catch (error: ImportFailure) {
                path.error = error.message
                return
            }
            val prefix = try { source.commitPrefix(sha.text.toString()) } catch (error: ImportFailure) {
                sha.error = error.message
                return
            }
            dialog.dismiss()
            val cancellation = PythonCancellation()
            var result: PreparedPython? = null
            runWork(cancellation, after = {
                result?.let {
                    prepared = it
                    picker(source, request)
                }
            }) {
                result = downloads.prepare(source, prefix, cancellation)
                "内部ストレージのDownload直下で ${source.name} を指定してください。"
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { start(CREATE) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { start(OVERWRITE) }
        }
        dialog.show()
    }

    @Suppress("DEPRECATION")
    private fun picker(source: PythonSource, request: Int) {
        sourceToBind = source
        val creating = request == CREATE
        val intent = Intent(if (creating) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").addFlags(PYTHON_GRANT or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        if (creating) {
            intent.type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension("py") ?: "*/*"
            intent.putExtra(Intent.EXTRA_TITLE, source.name)
        }
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"))
        }
        try {
            startActivityForResult(intent, request)
        } catch (_: android.content.ActivityNotFoundException) {
            sourceToBind = null
            prepared = null
            render("システムのファイル選択画面を開けませんでした。")
        }
    }

    @Deprecated("Uses the Android system document picker activity result.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode !in listOf(REBIND, CREATE, OVERWRITE)) return
        val source = sourceToBind
        val verified = prepared
        sourceToBind = null
        prepared = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return render("保存先の選択を取り消しました。")
        if (source == null || (requestCode != REBIND && verified == null))
            return render("取得内容が失われたため保存していません。登録をやり直してください。")
        val flags = data.flags
        runWork {
            if (requestCode == REBIND) {
                downloads.bind(source, uri, flags)
                "Download/${source.name} の許可を更新しました。"
            } else downloads.firstSave(checkNotNull(verified), uri, flags, requestCode == CREATE)
        }
    }

    private fun fetch(entry: PythonRegistration) {
        val sha = input("SHA（7〜40桁）または同じrepoのコミットURL")
        val dialog = AlertDialog.Builder(this).setTitle("Download/${entry.source.name}").setView(sha)
            .setNegativeButton("戻る", null).setPositiveButton("取得して保存", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val prefix = entry.source.commitPrefix(sha.text.toString())
                    dialog.dismiss()
                    val cancellation = PythonCancellation()
                    runWork(cancellation) { downloads.fetch(entry, prefix, cancellation) }
                } catch (error: ImportFailure) {
                    sha.error = error.message
                }
            }
        }
        dialog.show()
    }

    private fun runWork(cancellation: PythonCancellation? = null, after: () -> Unit = {}, operation: () -> String) {
        // All operations use one worker, including operations submitted across Activity recreation.
        working = true
        active = cancellation
        render(if (cancellation != null) "取得・照合中…" else "処理中…")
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
                    working = false
                    active = null
                    if (cancellation?.cancelled == true) render("取得を中止しました。")
                    else {
                        render(message)
                        after()
                    }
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

    companion object {
        private const val REBIND = 1
        private const val CREATE = 2
        private const val OVERWRITE = 3
    }
}
