package io.github.magisk317.xposed.runtime

import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class HookHeartbeatDispatcherTest {

    private var nowMs = 1_000_000L
    private val inline = Executor { it.run() }

    @BeforeEach
    fun resetDispatcher() = HookHeartbeatDispatcher.reset()

    private fun clock(): () -> Long = { nowMs }

    @Test
    fun `first dispatch runs the work immediately`() {
        var runs = 0
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = inline) { runs++ }
        assertEquals(1, runs)
    }

    @Test
    fun `burst inside the window collapses to one dispatch`() {
        var runs = 0
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = inline) { runs++ }
        nowMs += 1_000L
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = inline) { runs++ }
        nowMs += HookHeartbeatDispatcher.DEFAULT_MIN_INTERVAL_MS
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = inline) { runs++ }
        assertEquals(2, runs)
    }

    @Test
    fun `different processes throttle independently`() {
        var runs = 0
        HookHeartbeatDispatcher.dispatch(
            "com.android.phone/com.android.phone",
            nowMs = clock(),
            executor = inline,
        ) { runs++ }
        HookHeartbeatDispatcher.dispatch(
            "com.android.mms/com.android.mms",
            nowMs = clock(),
            executor = inline,
        ) { runs++ }
        assertEquals(2, runs)
    }

    @Test
    fun `queued dispatch suppresses follow-ups until it runs`() {
        val queue = ArrayDeque<Runnable>()
        var runs = 0
        val deferred = Executor { queue.add(it) }
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = deferred) { runs++ }
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = deferred) { runs++ }
        assertEquals(0, runs)
        queue.toList().forEach { it.run() }
        assertEquals(1, runs)
        // The throttle window now starts from the queued run, so a same-time follow-up is dropped.
        queue.clear()
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = deferred) { runs++ }
        assertEquals(0, queue.size)
    }

    @Test
    fun `failing work does not poison later dispatches`() {
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = inline) { error("boom") }
        nowMs += HookHeartbeatDispatcher.DEFAULT_MIN_INTERVAL_MS
        var runs = 0
        HookHeartbeatDispatcher.dispatch("a/a", nowMs = clock(), executor = inline) { runs++ }
        assertEquals(1, runs)
    }
}
