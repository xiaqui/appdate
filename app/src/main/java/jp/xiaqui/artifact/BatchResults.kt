package jp.xiaqui.artifact

import android.content.Context
import java.util.UUID

internal val updateCheckLock = Any()
internal val batchProcessId: String = UUID.randomUUID().toString()

internal fun recoveredCheckFinish(runningProcess: String?, currentProcess: String, now: Long): Long? =
    now.takeIf { !runningProcess.isNullOrBlank() && runningProcess != currentProcess }

/** Process-local foreground state shared by Store, Installer and SavedActivity. */
internal class FirstScreenGate {
    private var shown = false
    private var active = 0
    private var background = true

    @Synchronized fun started(): AutoTrigger? {
        active++
        if (!background) return null
        background = false
        val trigger = if (shown) AutoTrigger.RETURN else AutoTrigger.STARTUP
        shown = true
        return trigger
    }

    @Synchronized fun stopped(changingConfiguration: Boolean) {
        active = (active - 1).coerceAtLeast(0)
        if (active == 0 && !changingConfiguration) background = true
    }
}

internal fun returnCheckDue(now: Long, lastFinished: Long): Boolean =
    lastFinished > 0 && periodicPlan(now, lastFinished, 0L).due

internal data class PeriodicPlan(val base: Long, val deadline: Long, val delay: Long) {
    val due: Boolean get() = delay == 0L
}

internal data class RetryPlan(val after: Long, val delay: Long)

internal fun periodicRetryPlan(now: Long, retryAfter: Long,
    retryWindow: Long = 15L * 60L * 1000L): RetryPlan {
    require(retryWindow > 0)
    val after = when {
        retryAfter <= now -> 0L
        retryAfter > now + retryWindow -> now + retryWindow
        else -> retryAfter
    }
    return RetryPlan(after,(after-now).coerceAtLeast(0L))
}

internal fun tracksAutomaticCheck(trigger: AutoTrigger) = trigger != AutoTrigger.MANUAL

/** Only the current JobService callback may release and reschedule the periodic job. */
internal class PeriodicJobOwnership {
    private var serial = 0L
    private var owner = 0L

    @Synchronized fun acquire(): Long {
        val token = ++serial
        owner = token
        return token
    }

    @Synchronized fun active() = owner != 0L

    @Synchronized fun release(token: Long): Boolean {
        if (owner != token) return false
        owner = 0L
        return true
    }
}

/** Stable across Binder copies of JobParameters; generation comes from persisted JobInfo extras. */
internal data class ScheduledJobRunKey(val jobId: Int, val generation: Long)

/** Keeps overlapping JobService executions separate even when they share a scheduler job ID. */
internal class JobRunRegistry<K : Any, V> {
    private val runs = mutableMapOf<K,V>()

    fun put(key: K, value: V) { runs[key] = value }
    fun remove(key: K): V? = runs.remove(key)
    fun remove(key: K, value: V): Boolean {
        if (runs[key] !== value) return false
        runs.remove(key)
        return true
    }
    fun drain(): List<V> = runs.values.toList().also { runs.clear() }
}

/**
 * Computes the next one-hour deadline using wall time so it survives process/device restarts.
 * A future timestamp means the wall clock moved backwards; rebasing to now avoids a long lockout.
 */
internal fun periodicPlan(now: Long, lastFinished: Long, initialAnchor: Long,
    interval: Long = 60L * 60L * 1000L): PeriodicPlan {
    require(interval > 0)
    val recorded = lastFinished.takeIf { it > 0 } ?: initialAnchor.takeIf { it > 0 } ?: now
    val base = recorded.coerceAtMost(now)
    val deadline = if (base > Long.MAX_VALUE - interval) Long.MAX_VALUE else base + interval
    return PeriodicPlan(base, deadline, (deadline - now).coerceAtLeast(0L))
}

/**
 * Owns the Activity-side lifetime of manual work as one atomic unit.
 *
 * A worker may finish after the UI has already accepted another operation. Keeping the state in
 * this single synchronized slot prevents that old worker from clearing or releasing the newer
 * operation. Release callbacks run outside the monitor and are consumed exactly once.
 */
internal class ManualOperationSlot {
    internal class Operation internal constructor(
        internal val id: Long,
        internal val release: () -> Unit
    )

    private enum class State { ACCEPTED, STARTED }

    private var serial = 0L
    private var current: Operation? = null
    private val states = mutableMapOf<Long, State>()

    fun accept(release: () -> Unit): Operation {
        var abandoned: Operation? = null
        val operation = synchronized(this) {
            current?.takeIf { states[it.id] == State.ACCEPTED }?.let {
                states.remove(it.id)
                abandoned = it
            }
            Operation(++serial, release).also {
                states[it.id] = State.ACCEPTED
                current = it
            }
        }
        abandoned?.release?.invoke()
        return operation
    }

    @Synchronized fun start(operation: Operation): Boolean {
        if (states[operation.id] != State.ACCEPTED) return false
        states[operation.id] = State.STARTED
        return true
    }

    fun finish(operation: Operation) {
        val release = synchronized(this) {
            if (states.remove(operation.id) == null) null
            else {
                if (current === operation) current = null
                operation.release
            }
        }
        release?.invoke()
    }

    fun cancelPending(): Boolean {
        val pending = synchronized(this) {
            current?.takeIf { states[it.id] == State.ACCEPTED }?.also {
                states.remove(it.id)
                current = null
            }
        }
        pending?.release?.invoke()
        return pending != null
    }
}

internal val firstScreen = FirstScreenGate()

internal enum class CheckMethod(val label: String) {
    MANUAL("手動確認"), STARTUP("自動確認（起動時）"), RETURN("自動確認（復帰時）"), PERIODIC("自動確認（定期）")
}

internal enum class CheckPhase { RUNNING, COMPLETE, INTERRUPTED, FAILED }

internal data class BatchCounts(
    val total: Int,
    val checked: Int = 0,
    val ok: Int = 0,
    val updates: Int = 0,
    val same: Int = 0,
    val failed: Int = 0,
    val held: Int = 0
)

internal fun checkIsHeld(outcome: String?) = when (outcome) {
    "確認保留", "APK要確認", "複数APK", "未確認", "判定不能", "判定不能（署名を取得できません）", "署名不一致の可能性" -> true
    else -> false
}

internal class BatchAccumulator(private val total: Int) {
    private var checked = 0
    private var ok = 0
    private var updates = 0
    private var same = 0
    private var failed = 0
    private var held = 0

    fun record(outcome: String?) {
        checked++
        if (outcome == null || outcome == "失敗") failed++
        else if (checkIsHeld(outcome)) held++
        else {
            ok++
            when (outcome) {
                "更新候補" -> updates++
                "同一版" -> same++
            }
        }
    }

    fun counts() = BatchCounts(total, checked, ok, updates, same, failed, held)
}

internal fun batchCounts(repos: List<String>, check: (String) -> StoreRow?): BatchCounts {
    val result = BatchAccumulator(repos.size)
    for (repo in repos) {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        result.record(check(repo)?.outcome)
    }
    if (Thread.currentThread().isInterrupted) throw InterruptedException()
    return result.counts()
}

internal fun countSummary(counts: BatchCounts) =
    "成功 ${counts.ok}（更新 ${counts.updates}・同一 ${counts.same}）／失敗 ${counts.failed}" + if (counts.held > 0) "／保留 ${counts.held}" else ""

internal fun formatBatchResult(
    method: CheckMethod,
    phase: CheckPhase,
    time: String,
    counts: BatchCounts,
    reason: String = "",
    previous: String = ""
): String = buildString {
    append(method.label).append(" · ")
    append(when (phase) {
        CheckPhase.RUNNING -> "確認中 ${counts.checked}/${counts.total}"
        CheckPhase.COMPLETE -> if (counts.failed > 0) "完了（一部失敗）" else if (counts.held > 0) "完了（保留あり）" else "完了"
        CheckPhase.INTERRUPTED -> "未完了"
        CheckPhase.FAILED -> "失敗"
    })
    append(" · ").append(time)
    append('\n').append(countSummary(counts))
    if (reason.isNotBlank()) append("\n").append(reason)
    if (phase != CheckPhase.COMPLETE && previous.isNotBlank())
        append("\n前回の確認結果 · ").append(previous)
}

internal class BatchResults(context: Context) {
    private val prefs = context.getSharedPreferences("batch-result", Context.MODE_PRIVATE)

    fun display(): String? {
        recoverInterrupted()
        val summary = prefs.getString("summary", null)?.takeIf { it.isNotBlank() } ?: return null
        return if (prefs.getInt("schema", 0) >= 2) summary else "前回の確認結果 · $summary"
    }

    fun begin(method: CheckMethod, total: Int, order: List<String> = emptyList()): BatchRun {
        recoverInterrupted()
        val legacy = prefs.getInt("schema", 0) < 2
        val current = prefs.getString("summary", null).orEmpty()
        val previous = prefs.getString("last-complete", null)
            ?: current.takeIf { legacy || prefs.getString("phase", "") == CheckPhase.COMPLETE.name }.orEmpty()
        if (legacy && current.isNotBlank()) prefs.edit().putString("last-complete", current).commit()
        val run = BatchRun(this, method, System.currentTimeMillis(), BatchAccumulator(total), previous, order)
        save(run, CheckPhase.RUNNING)
        return run
    }

    fun runningOrder(): List<String>? {
        recoverInterrupted()
        if (prefs.getString("phase","") != CheckPhase.RUNNING.name ||
            prefs.getString("process","") != batchProcessId) return null
        return prefs.getString("order","").orEmpty().split('\n').filter { it.isNotEmpty() }
    }

    private fun save(run: BatchRun, phase: CheckPhase, reason: String = "") {
        val now = System.currentTimeMillis()
        val counts = run.accumulator.counts()
        val summary = formatBatchResult(run.method, phase, StoreTime.local(if (phase == CheckPhase.RUNNING) run.started else now), counts, reason, run.previous)
        val edit = prefs.edit()
            .putInt("schema", 2)
            .putString("method", run.method.name)
            .putString("phase", phase.name)
            .putLong("started", run.started)
            .putLong("finished", if (phase == CheckPhase.RUNNING) 0L else now)
            .putInt("total", counts.total)
            .putInt("checked", counts.checked)
            .putInt("ok", counts.ok)
            .putInt("updates", counts.updates)
            .putInt("same", counts.same)
            .putInt("failed", counts.failed)
            .putInt("held", counts.held)
            .putString("summary", summary)
        if (phase == CheckPhase.RUNNING) edit.putString("process", batchProcessId)
            .putString("order", run.order.joinToString("\n"))
        else edit.remove("process").remove("order")
        if (phase == CheckPhase.COMPLETE) edit.putString("last-complete", summary)
        edit.commit()
    }

    private fun recoverInterrupted() {
        if (prefs.getInt("schema",0) < 2 ||
            prefs.getString("phase","") != CheckPhase.RUNNING.name ||
            prefs.getString("process","") == batchProcessId) return
        val method=runCatching {
            CheckMethod.valueOf(prefs.getString("method",CheckMethod.MANUAL.name).orEmpty())
        }.getOrDefault(CheckMethod.MANUAL)
        val counts=BatchCounts(
            prefs.getInt("total",0),
            prefs.getInt("checked",0),
            prefs.getInt("ok",0),
            prefs.getInt("updates",0),
            prefs.getInt("same",0),
            prefs.getInt("failed",0),
            prefs.getInt("held",0)
        )
        val now=System.currentTimeMillis()
        val summary=formatBatchResult(method,CheckPhase.INTERRUPTED,StoreTime.local(now),counts,
            "前回処理はプロセス終了により中断しました。登録・履歴・保存APKは保持しています。",
            prefs.getString("last-complete",null).orEmpty())
        prefs.edit().putString("phase",CheckPhase.INTERRUPTED.name).putLong("finished",now)
            .remove("process").remove("order").putString("summary",summary).commit()
    }

    internal fun progress(run: BatchRun) = save(run, CheckPhase.RUNNING)
    internal fun finish(run: BatchRun) = save(run, CheckPhase.COMPLETE)
    internal fun stop(run: BatchRun, interrupted: Boolean, reason: String) =
        save(run, if (interrupted) CheckPhase.INTERRUPTED else CheckPhase.FAILED, reason)
}

internal class BatchRun(
    private val results: BatchResults,
    internal val method: CheckMethod,
    internal val started: Long,
    internal val accumulator: BatchAccumulator,
    internal val previous: String,
    internal val order: List<String>
) {
    fun record(row: StoreRow?) { accumulator.record(row?.outcome); results.progress(this) }
    fun complete() = results.finish(this)
    fun fail(error: Exception) = results.stop(this, error is InterruptedException,
        if (error is InterruptedException) "中断しました。登録・履歴・保存APKは保持しています。" else storeError(error))
}
