package io.github.magisk317.xposed.runtime.contract.autoinput

import android.content.Intent
import java.util.Locale

object AutoInputResultBroadcastContract {
    val EXTRA_ATTEMPT_ID: String
        get() = AutoInputBroadcastContract.EXTRA_ATTEMPT_ID
    const val EXTRA_SUCCESS = "success"
    const val EXTRA_REASON = "reason"

    /**
     * The injector refused to type because the window owning input focus must
     * not receive synthetic keys — a launcher, or the system shell. A deliberate
     * skip rather than an injection failure: consumers count it as `skip`, and
     * the code stays available through the notification as always.
     */
    const val REASON_NO_INJECTABLE_WINDOW = "no_injectable_window"

    private val INTENTIONAL_SKIP_REASONS = setOf(REASON_NO_INJECTABLE_WINDOW)

    /** Reasons that describe a decision to stay out of the way, not a broken input path. */
    fun isIntentionalSkipReason(reason: String?): Boolean {
        val normalized = reason?.trim()?.lowercase(Locale.ROOT) ?: return false
        return normalized in INTENTIONAL_SKIP_REASONS
    }

    /**
     * SQL fragment that keeps a deliberate refusal out of a failure count.
     *
     * Both products carry their own Room `countFailed` query and a Room query
     * cannot reference a Kotlin constant, so each one ends with this fragment
     * (`@Query("SELECT ... success = 0" + EXCLUDE_INTENTIONAL_REFUSALS_SQL)`).
     * Deriving it here is what stops the reason and the stored literal from
     * drifting apart. Rows already written keep the reason they were stored
     * with, so changing [REASON_NO_INJECTABLE_WINDOW] only affects new rows -
     * the value is pinned by a test for exactly that reason.
     */
    const val EXCLUDE_INTENTIONAL_REFUSALS_SQL: String =
        " AND (fail_reason IS NULL OR fail_reason <> '$REASON_NO_INJECTABLE_WINDOW')"

    data class Result(
        val attemptId: Long,
        val success: Boolean,
        val reason: String?,
    )

    sealed class ReceiverResult {
        object Ignored : ReceiverResult()
        object MissingAttemptId : ReceiverResult()

        data class Accepted(
            val result: Result,
        ) : ReceiverResult()
    }

    fun buildResultIntent(
        action: String,
        packageName: String?,
        result: Result,
        token: String? = null,
        intentFactory: (String) -> Intent = ::Intent,
    ): Intent {
        return putResultExtras(intentFactory(action), result).apply {
            packageName?.takeIf { it.isNotBlank() }?.let { setPackage(it) }
            AutoInputBroadcastContract.normalizeIpcToken(token)
                ?.let { putExtra(AutoInputBroadcastContract.EXTRA_IPC_TOKEN, it) }
        }
    }

    fun putResultExtras(
        intent: Intent,
        result: Result,
    ): Intent {
        return intent.apply {
            putExtra(EXTRA_ATTEMPT_ID, result.attemptId)
            putExtra(EXTRA_SUCCESS, result.success)
            if (!result.success && result.reason != null) {
                putExtra(EXTRA_REASON, result.reason)
            }
        }
    }

    fun readResult(
        intent: Intent,
        expectedAction: String,
    ): ReceiverResult {
        if (intent.action != expectedAction) return ReceiverResult.Ignored
        val attemptId = intent.getLongExtra(EXTRA_ATTEMPT_ID, -1L)
        if (attemptId <= 0L) return ReceiverResult.MissingAttemptId
        return ReceiverResult.Accepted(
            Result(
                attemptId = attemptId,
                success = intent.getBooleanExtra(EXTRA_SUCCESS, false),
                reason = intent.getStringExtra(EXTRA_REASON),
            ),
        )
    }
}
