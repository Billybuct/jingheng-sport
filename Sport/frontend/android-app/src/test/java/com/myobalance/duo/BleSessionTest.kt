package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class BleSessionTest {
    private fun readySession(): BleSession = BleSession().apply {
        begin(1, 0); connected(1); services(1); subscribed(1)
    }

    @Test fun nextWriteWaitsForGattAndMatchingFirmwareAck() {
        val s = readySession()
        assertTrue(s.enqueue(1, "3"))
        assertTrue(s.enqueue(1, "i"))
        assertEquals("3", s.takeWrite(1, 10))
        assertNull(s.takeWrite(1, 11))
        s.writeComplete(1, true)
        s.line(1, "BLEACK,1,2,ok")
        assertNull(s.takeWrite(1, 12))
        s.line(1, "BLEACK,1,3,ok")
        assertEquals("i", s.takeWrite(1, 13))
    }

    @Test fun ackBeforeGattFailureNeverReleasesQueuedRadioCommand() {
        val s = readySession()
        s.enqueue(1, "3"); s.enqueue(1, "b")
        assertEquals("3", s.takeWrite(1, 10))
        s.line(1, "BLEACK,1,3,ok")
        assertNull(s.takeWrite(1, 11))
        s.writeComplete(1, false)
        assertEquals(BleSession.Stage.FAILED, s.stage)
        assertNull(s.takeWrite(1, 12))
    }

    @Test fun ackBeforeSuccessfulGattCallbackIsSupported() {
        val s = readySession()
        s.enqueue(1, "?"); s.enqueue(1, "i")
        assertEquals("?", s.takeWrite(1, 10))
        s.line(1, "BLEACK,1,?,ok")
        assertNull(s.takeWrite(1, 11))
        s.writeComplete(1, true)
        assertEquals("i", s.takeWrite(1, 12))
    }

    @Test fun rejectsAnythingExceptOnePrintableAsciiCharacterWithoutComma() {
        val s = readySession()
        for (bad in listOf("", "33", ":mode", "\n", "\r", ",", "中", "\u007f")) {
            assertFalse("accepted $bad", s.enqueue(1, bad))
        }
        assertNull(s.takeWrite(1, 10))
        assertTrue(s.enqueue(1, " "))
        assertEquals(" ", s.takeWrite(1, 10))
    }

    @Test fun firmwareRejectionClearsUncertainQueue() {
        for (status in listOf("invalid", "not_subscribed")) {
            val s = readySession()
            s.enqueue(1, "3"); s.enqueue(1, "b"); s.takeWrite(1, 0)
            s.line(1, "BLEACK,1,3,$status")
            assertEquals(status, BleSession.Stage.FAILED, s.stage)
            assertNull(s.takeWrite(1, 1))
        }
    }

    @Test fun queueIsBoundedIncludingOutstandingWrite() {
        val s = readySession()
        repeat(8) { assertTrue(s.enqueue(1, "i")) }
        assertEquals("i", s.takeWrite(1, 0))
        assertFalse(s.enqueue(1, "b"))
        assertEquals(BleSession.Stage.FAILED, s.stage)
        assertNull(s.takeWrite(1, 1))
    }

    @Test fun setupHasOneDeadlineAcrossAllGattOperations() {
        val s = BleSession()
        s.begin(1, 100)
        assertFalse(s.tick(1, 20_099))
        s.connected(1); s.services(1)
        assertTrue(s.tick(1, 20_100))
        assertFalse(s.subscribed(1))
        assertEquals(BleSession.Stage.FAILED, s.stage)
    }

    @Test fun eitherMissingCommandCompletionTimesOutWithoutReplay() {
        for (completion in listOf("none", "gatt", "ack")) {
            val s = readySession()
            s.enqueue(1, "3"); s.enqueue(1, "b"); s.takeWrite(1, 100)
            if (completion == "gatt") s.writeComplete(1, true)
            if (completion == "ack") s.line(1, "BLEACK,1,3,ok")
            assertFalse(s.tick(1, 5_099))
            assertTrue(completion, s.tick(1, 5_100))
            assertNull(s.takeWrite(1, 6_000))
        }
    }

    @Test fun newGenerationDropsQueuedCommandsAndIgnoresLateCallbacks() {
        val s = readySession()
        s.enqueue(1, "3"); s.enqueue(1, "b"); s.takeWrite(1, 0)
        s.begin(2, 100)
        s.connected(2); s.services(2); s.subscribed(2)
        s.fail(1, "old failure"); s.writeComplete(1, false)
        s.line(1, "BLEACK,1,3,not_subscribed")
        assertFalse(s.tick(1, 99_000))
        assertFalse(s.connected(1)); assertFalse(s.services(1)); assertFalse(s.subscribed(1))
        assertTrue(s.ready)
        assertNull(s.takeWrite(2, 101))
        assertTrue(s.enqueue(2, "?"))
        assertEquals("?", s.takeWrite(2, 102))
        s.line(1, "BLEACK,1,?,ok"); s.writeComplete(1, true)
        s.enqueue(2, "i")
        assertNull(s.takeWrite(2, 103))
    }

    @Test fun gapInvalidatesSubscriptionEvenBeforeReady() {
        for (subscribed in listOf(false, true)) {
            val s = BleSession()
            s.begin(1, 0); s.connected(1); s.services(1)
            if (subscribed) s.subscribed(1)
            s.line(1, "BLEGAP,1,boot,2,4,1")
            assertEquals(BleSession.Stage.FAILED, s.stage)
            assertFalse(s.subscribed(1))
        }
    }

    @Test fun cancelStopsPendingSetupAndCannotCancelANewerGeneration() {
        val s = BleSession()
        s.begin(1, 0)
        s.cancel(1)
        assertEquals(BleSession.Stage.IDLE, s.stage)
        assertFalse(s.connected(1)); assertFalse(s.tick(1, 30_000))
        s.begin(2, 10)
        s.cancel(1)
        assertTrue(s.connected(2))
        assertTrue(s.services(2)); assertTrue(s.subscribed(2))
        s.enqueue(2, "3"); s.enqueue(2, "b"); s.takeWrite(2, 10)
        s.cancel(2)
        s.writeComplete(2, true); s.line(2, "BLEACK,1,3,ok")
        assertNull(s.takeWrite(2, 11))
        assertFalse(s.enqueue(2, "i"))
    }

    @Test fun outOfOrderSetupCannotBecomeReady() {
        val s = BleSession()
        s.begin(1, 0)
        assertFalse(s.subscribed(1)); assertFalse(s.services(1))
        assertFalse(s.enqueue(1, "3"))
        assertFalse(s.ready)
    }

    @Test fun notSubscribedIsFatalEvenWithoutPendingCommand() {
        val s = BleSession()
        s.begin(1, 0); s.connected(1); s.services(1)
        s.line(1, "BLEACK,1,?,not_subscribed")
        assertEquals(BleSession.Stage.FAILED, s.stage)
        assertFalse(s.subscribed(1))
    }

    @Test fun cancelledGenerationIgnoresLateFailure() {
        val s = readySession()
        s.cancel(1)
        s.fail(1, "late disconnect")
        assertEquals(BleSession.Stage.IDLE, s.stage)
        assertNull(s.failure)
    }

    @Test fun readyRequiresTheCccdCompletion() {
        val s = BleSession()
        s.begin(1, 0)
        assertFalse(s.ready)
        assertTrue(s.connected(1))
        assertFalse(s.ready)
        assertTrue(s.services(1))
        assertFalse(s.ready)
        assertTrue(s.subscribed(1))
        assertTrue(s.ready)
    }
}
