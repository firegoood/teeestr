package ir.sectstream.test

import ir.sectstream.core.model.DownloadState
import ir.sectstream.core.model.DownloadStateMachine

internal val downloadStateTests = suite("Download state machine") {

    test("terminal states accept no transitions") {
        assertTrue(DownloadStateMachine.allowedFrom(DownloadState.COMPLETED).isEmpty())
        assertTrue(DownloadStateMachine.allowedFrom(DownloadState.CANCELED).isEmpty())
        assertTrue(DownloadState.COMPLETED.isTerminal)
        assertTrue(DownloadState.CANCELED.isTerminal)
    }

    test("failed is not terminal - retry returns to the queue with progress kept") {
        assertFalse(DownloadState.FAILED.isTerminal)
        assertEquals(DownloadState.QUEUED, DownloadStateMachine.onRetry(DownloadState.FAILED))
    }

    test("the happy path is legal end to end") {
        val path = listOf(
            DownloadState.QUEUED,
            DownloadState.RESOLVING,
            DownloadState.DOWNLOADING,
            DownloadState.VERIFYING,
            DownloadState.COMPLETED,
        )
        for (i in 0 until path.size - 1) {
            assertTrue(
                DownloadStateMachine.isAllowed(path[i], path[i + 1]),
                "${path[i]} -> ${path[i + 1]} must be legal",
            )
        }
    }

    test("cannot jump straight from queued to completed") {
        assertFalse(DownloadStateMachine.isAllowed(DownloadState.QUEUED, DownloadState.COMPLETED))
    }

    test("cannot resurrect a completed download") {
        DownloadState.entries.forEach { target ->
            assertFalse(
                DownloadStateMachine.isAllowed(DownloadState.COMPLETED, target),
                "COMPLETED -> $target must be illegal",
            )
        }
    }

    test("pause is only offered where it makes sense") {
        assertEquals(DownloadState.PAUSED, DownloadStateMachine.onPause(DownloadState.DOWNLOADING))
        assertEquals(DownloadState.PAUSED, DownloadStateMachine.onPause(DownloadState.QUEUED))
        assertNull(DownloadStateMachine.onPause(DownloadState.COMPLETED))
        assertNull(DownloadStateMachine.onPause(DownloadState.CANCELED))
    }

    test("resume only applies to a paused download") {
        assertEquals(DownloadState.QUEUED, DownloadStateMachine.onResume(DownloadState.PAUSED))
        assertNull(DownloadStateMachine.onResume(DownloadState.DOWNLOADING))
        assertNull(DownloadStateMachine.onResume(DownloadState.COMPLETED))
    }

    test("retry only applies to a failed download") {
        assertNull(DownloadStateMachine.onRetry(DownloadState.DOWNLOADING))
        assertNull(DownloadStateMachine.onRetry(DownloadState.COMPLETED))
    }

    test("process-death reconciliation requeues in-flight rows only") {
        assertEquals(DownloadState.QUEUED, DownloadStateMachine.reconcileAfterProcessDeath(DownloadState.DOWNLOADING))
        assertEquals(DownloadState.QUEUED, DownloadStateMachine.reconcileAfterProcessDeath(DownloadState.RESOLVING))
        assertEquals(DownloadState.QUEUED, DownloadStateMachine.reconcileAfterProcessDeath(DownloadState.VERIFYING))
        // Must not disturb states the user deliberately chose.
        assertEquals(DownloadState.PAUSED, DownloadStateMachine.reconcileAfterProcessDeath(DownloadState.PAUSED))
        assertEquals(DownloadState.COMPLETED, DownloadStateMachine.reconcileAfterProcessDeath(DownloadState.COMPLETED))
    }

    test("wire values round-trip for persistence") {
        DownloadState.entries.forEach { state ->
            assertEquals(state, DownloadState.fromWire(state.wire), "round trip for $state")
        }
        assertNull(DownloadState.fromWire("Nonsense"))
        assertNull(DownloadState.fromWire(null))
    }

    test("every non-terminal state can reach cancellation") {
        DownloadState.entries.filterNot { it.isTerminal }.forEach { state ->
            assertNotNull(DownloadStateMachine.onCancel(state), "$state must be cancellable")
        }
    }
}
