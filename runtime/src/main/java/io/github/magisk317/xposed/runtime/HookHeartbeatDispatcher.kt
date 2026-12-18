package io.github.magisk317.xposed.runtime

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Off-critical-path delivery of hook heartbeats.
 *
 * A heartbeat is pure observability, but its provider call is a synchronous Binder transaction
 * into the module's own process, and the hook call sites run inside system processes
 * (com.android.phone and friends). A cold or contended module process therefore blocks the
 * telephony write thread, which escalates into an ANR of the whole phone process. This
 * dispatcher keeps that transaction off the caller's thread and throttles it per hooked process,
 * collapsing the per-write burst into one liveness proof.
 *
 * The [key] must identify the hooked process (package plus process name, mirroring
 * `RuntimeStateCodec.hookProcessKey` on the provider side); heartbeats from different processes
 * stay independent.
 */
object HookHeartbeatDispatcher {

    /**
     * Minimum spacing between two dispatches for the same key. Half of
     * `XposedActivation.LIVENESS_WINDOW_MS`, so a throttled stream still proves liveness.
     */
    const val DEFAULT_MIN_INTERVAL_MS: Long = 30_000L

    private val sharedExecutor: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "xposed-hook-heartbeat").apply { isDaemon = true }
    }

    private val lastDispatchAtMs = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    /**
     * Queues [work] unless [key] was dispatched within [minIntervalMs] or a dispatch for it is
     * already queued or running. Dropped heartbeats stay silent by design: the survivor of a
     * throttled burst carries the same liveness proof, and the provider client already warns on
     * real failures inside [work].
     */
    fun dispatch(
        key: String,
        minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
        nowMs: () -> Long = System::currentTimeMillis,
        executor: Executor = sharedExecutor,
        work: () -> Unit,
    ) {
        val startedAtMs = nowMs()
        val last = lastDispatchAtMs[key]
        if (last != null && startedAtMs - last < minIntervalMs) return
        if (!inFlight.add(key)) return
        val accepted = runCatching {
            executor.execute {
                try {
                    // Stamped when the work actually runs: the window is measured from the
                    // heartbeat the provider saw, not from the write that queued it.
                    lastDispatchAtMs[key] = nowMs()
                    work()
                } catch (@Suppress("TooGenericExceptionCaught") ignored: Throwable) {
                    // A dropped heartbeat must never take the shared thread down.
                } finally {
                    inFlight.remove(key)
                }
            }
        }
        if (accepted.isFailure) inFlight.remove(key)
    }

    /** Test seam: forget throttle history and in-flight keys. */
    internal fun reset() {
        lastDispatchAtMs.clear()
        inFlight.clear()
    }
}
