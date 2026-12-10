package com.echelon.eve.fly.logbook

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LogbookReadingUndoTest {
    @Test fun aDeleteIsSentFiveSecondsLater() = runTest {
        val deleted = mutableListOf<String>()
        val undo = LogbookUndo(backgroundScope) { deleted += it }
        undo.request("a", "First mining op")
        assertEquals(LogbookUndo.Pending("a", "First mining op"), undo.pending.value)
        advanceTimeBy(4_999); runCurrent()
        assertEquals("Undo is still offered", emptyList<String>(), deleted)
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf("a"), deleted)
        assertNull(undo.pending.value)
    }

    @Test fun undoKeepsTheEntry() = runTest {
        val deleted = mutableListOf<String>()
        val undo = LogbookUndo(backgroundScope) { deleted += it }
        undo.request("a", "A")
        advanceTimeBy(3_000)
        assertTrue(undo.undo())
        assertNull(undo.pending.value)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(emptyList<String>(), deleted)
        assertFalse("nothing left to undo", undo.undo())
    }

    @Test fun aSecondDeleteSendsTheFirstAtOnce() = runTest {
        val deleted = mutableListOf<String>()
        val undo = LogbookUndo(backgroundScope) { deleted += it }
        undo.request("a", "A")
        advanceTimeBy(1_000)
        undo.request("b", "B")
        runCurrent()
        assertEquals(listOf("a"), deleted)
        assertEquals("b", undo.pending.value?.id)
        advanceTimeBy(5_001); runCurrent()
        assertEquals(listOf("a", "b"), deleted)
    }

    @Test fun tooLateToUndoOnceTheDeleteIsSent() = runTest {
        val gate = CompletableDeferred<Unit>()
        val deleted = mutableListOf<String>()
        val undo = LogbookUndo(backgroundScope) { gate.await(); deleted += it }
        undo.request("a", "A")
        advanceTimeBy(5_001); runCurrent()
        assertFalse(undo.undo())
        assertEquals("the snackbar stays until the store has it", "a", undo.pending.value?.id)
        gate.complete(Unit); runCurrent()
        assertEquals(listOf("a"), deleted)
        assertNull(undo.pending.value)
    }

    @Test fun aFailedDeleteDoesNotStickAround() = runTest {
        val undo = LogbookUndo(backgroundScope) { error("disk full") }
        undo.request("a", "A")
        advanceTimeBy(5_001); runCurrent()
        assertNull(undo.pending.value)
    }

    @Test fun theSameEntryAskedForAgainWhileItIsSentIsSentOnce() = runTest {
        val gate = CompletableDeferred<Unit>()
        val deleted = mutableListOf<String>()
        val undo = LogbookUndo(backgroundScope) { gate.await(); deleted += it }
        undo.request("a", "A")
        advanceTimeBy(5_001); runCurrent()
        undo.request("a", "A")
        runCurrent()
        gate.complete(Unit); advanceTimeBy(10_000); runCurrent()
        assertEquals(listOf("a"), deleted)
        assertNull(undo.pending.value)
    }

    @Test fun theSameEntryAskedForAgainWhileItWaitsKeepsItsTime() = runTest {
        val deleted = mutableListOf<String>()
        val undo = LogbookUndo(backgroundScope) { deleted += it }
        undo.request("a", "A")
        advanceTimeBy(2_000)
        undo.request("a", "A")
        runCurrent()
        assertEquals("not sent at once", emptyList<String>(), deleted)
        advanceTimeBy(3_001); runCurrent()
        assertEquals(listOf("a"), deleted)
        advanceTimeBy(10_000); runCurrent()
        assertEquals("sent once", listOf("a"), deleted)
    }

    @Test fun anotherEntryWhileTheFirstIsSentDoesNotSendTheFirstAgain() = runTest {
        val gate = CompletableDeferred<Unit>()
        val deleted = mutableListOf<String>()
        val undo = LogbookUndo(backgroundScope) { gate.await(); deleted += it }
        undo.request("a", "A")
        advanceTimeBy(5_001); runCurrent()
        undo.request("b", "B")
        assertEquals("b", undo.pending.value?.id)
        gate.complete(Unit); runCurrent()
        assertEquals(listOf("a"), deleted)
        assertEquals("b still waits", "b", undo.pending.value?.id)
        advanceTimeBy(5_001); runCurrent()
        assertEquals(listOf("a", "b"), deleted)
        assertNull(undo.pending.value)
    }
}
