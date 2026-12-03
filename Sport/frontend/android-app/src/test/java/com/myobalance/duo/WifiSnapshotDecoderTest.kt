package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class WifiSnapshotDecoderTest {
    private val modern = WifiSnapshot(connected = true, mode = "sport", conn = "wifi", firmware = "1.5.0",
        bootId = "0123456789abcdef", epoch = 7, source = "adc", phase = 6, configuredChannels = 2)

    @Test fun modernIdentityAndStatusComeBeforeBoard() {
        val packets = WifiSnapshotDecoder().decode(modern)
        assertEquals(Packet.Identity("1.5.0", "0123456789abcdef", 2), packets.first())
        assertEquals(Packet.Board("sport", null, 1), packets.last())
    }

    @Test fun esp32S3Firmware121UsesTheSameBoundedIdentityContract() {
        val state=modern.copy(firmware="1.2.1",streamNext=20uL,rawNext=200uL)
        val packets=WifiSnapshotDecoder().decode(state)
        assertEquals(Packet.Identity("1.2.1","0123456789abcdef",2),packets.first())
        assertEquals(Packet.FirmwareStatus("1.2.1","0123456789abcdef",7,"adc",false,6),packets[1])
        assertEquals(Packet.Board("sport",null,1),packets.last())
    }

    @Test fun missingModernConfiguredChannelsRemainsUnknown() {
        val packets = WifiSnapshotDecoder().decode(modern.copy(configuredChannels = null))
        val identity = packets.filterIsInstance<Packet.Identity>().single()
        assertEquals("1.5.0", identity.firmware)
        assertEquals("0123456789abcdef", identity.bootId)
        assertNull("missing HTTP metadata must not invent a dual-channel device", identity.channels)
    }

    @Test fun channelMetadataUpdatesPreserveSnapshotAndCalibrationDeduplication() {
        for (channels in 1..2) {
            val decoder = WifiSnapshotDecoder()
            val unknown = modern.copy(configuredChannels = null, calibrationValid = true,
                lastCalibrationV2 = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000",
                lastFrame = "F,10,obs,ok,1,2,200,")
            val baseline = decoder.decode(unknown)
            assertNull((baseline.first() as Packet.Identity).channels)
            assertEquals(1, baseline.filterIsInstance<Packet.CalibrationV2>().size)
            assertFalse(baseline.any { it is Packet.Muscle })
            val nextUnknown = unknown.copy(lastFrame = "F,11,obs,ok,1,2,200,")
            val known = nextUnknown.copy(configuredChannels = channels)
            val nextKnown = known.copy(lastFrame = "F,12,obs,ok,1,2,200,")
            val unknownAgain = nextKnown.copy(configuredChannels = null)
            for ((snapshot, expectedFrames) in listOf(unknown to 0, nextUnknown to 1, nextUnknown to 0,
                known to 0, known to 0, nextKnown to 1, nextKnown to 0, unknownAgain to 0,
                unknownAgain.copy(lastFrame = "F,13,obs,ok,1,2,200,") to 1)) {
                val packets = decoder.decode(snapshot)
                assertEquals(snapshot.configuredChannels, (packets.first() as Packet.Identity).channels)
                assertEquals(Packet.FirmwareStatus("1.5.0", "0123456789abcdef", 7, "adc", true, 6), packets[1])
                assertFalse("metadata changes must not replay cached C", packets.any { it is Packet.CalibrationV2 })
                assertEquals(expectedFrames, packets.filterIsInstance<Packet.Muscle>().size)
                assertFalse(packets.any { it is Packet.Ecg })
                assertEquals(Packet.Board("sport", null, 1), packets.last())
            }
        }
    }

    @Test fun modernStateRequiresFullBoundedIdentityAndConsistentPage() {
        for (bad in listOf(modern.copy(firmware = null), modern.copy(bootId = null), modern.copy(bootId = "bad"),
            modern.copy(bootId = "g".repeat(16)), modern.copy(epoch = null), modern.copy(epoch = -1),
            modern.copy(epoch = 4294967296), modern.copy(source = "other"), modern.copy(source = null),
            modern.copy(phase = null), modern.copy(phase = 8), modern.copy(mode = "menu"),
            modern.copy(mode = "conn"), modern.copy(mode = "ecg"))) {
            assertThrows("accepted $bad", IllegalArgumentException::class.java) { WifiSnapshotDecoder().decode(bad) }
        }
        for ((page, phases) in listOf("menu" to 0..0, "conn" to 1..1, "sport" to 2..6, "ecg" to 7..7)) {
            for (phase in phases) assertEquals(Packet.Board(page, null, 1),
                WifiSnapshotDecoder().decode(modern.copy(mode = page, phase = phase, epoch = 4294967295)).last())
        }
    }

    @Test fun snapshotsBaselineThenEmitOnlyChangedCorrectChannelBeforeBoard() {
        val decoder = WifiSnapshotDecoder()
        val state = modern.copy(lastFrame = "F,10,obs,ok,1,2,200,", lastEcg = "E,10,70,ok,1,2")
        assertFalse(decoder.decode(state).any { it is Packet.Muscle || it is Packet.Ecg })
        assertFalse(decoder.decode(state).any { it is Packet.Muscle || it is Packet.Ecg })
        val changed = decoder.decode(state.copy(lastFrame = "F,11,obs,ok,1,2,200,", lastEcg = "E,11,70,ok,1,2"))
        assertEquals(1, changed.filterIsInstance<Packet.Muscle>().size)
        assertFalse(changed.any { it is Packet.Ecg })
        assertTrue(changed.first() is Packet.Identity)
        assertTrue(changed.last() is Packet.Board)
    }

    @Test fun contextChangesBaselineBothCachedChannelsWithoutReplay() {
        val state = modern.copy(lastFrame = "F,10,obs,ok,1,2,200,", lastEcg = "E,10,70,ok,1,2")
        for (changed in listOf(state.copy(bootId = "fedcba9876543210"), state.copy(epoch = 8),
            state.copy(source = "demo"), state.copy(mode = "ecg", phase = 7), state.copy(phase = 5))) {
            val decoder = WifiSnapshotDecoder()
            decoder.decode(state)
            val packets = decoder.decode(changed.copy(lastFrame = "F,11,obs,ok,1,2,200,", lastEcg = "E,11,70,ok,1,2"))
            assertFalse(packets.any { it is Packet.Muscle || it is Packet.Ecg })
        }
    }

    @Test fun ecgIsOnlyEInEcgPhaseNeverE2AndSportOnlyInPhaseSix() {
        val ecg = modern.copy(mode = "ecg", phase = 7, lastEcg = "E,10,70,ok,1,2")
        val decoder = WifiSnapshotDecoder()
        decoder.decode(ecg)
        assertEquals(1, decoder.decode(ecg.copy(lastEcg = "E,11,70,ok,1,2")).filterIsInstance<Packet.Ecg>().size)
        assertFalse(decoder.decode(ecg.copy(lastEcg = "E2,12,70,ok,1,2")).any { it is Packet.Ecg })
        for (phase in 2..5) {
            val d = WifiSnapshotDecoder()
            d.decode(modern.copy(phase = phase))
            assertFalse(d.decode(modern.copy(phase = phase, lastFrame = "F,11,obs,ok,1,2,200,")).any { it is Packet.Muscle })
        }
    }

    @Test fun validCalibrationRequiresStateAdcAndMatchingStrictCNotLegacyCal() {
        val c = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000"
        val good = modern.copy(calibrationValid = true, lastCalibrationV2 = c)
        val packets = WifiSnapshotDecoder().decode(good)
        assertEquals(Packet.FirmwareStatus("1.5.0", "0123456789abcdef", 7, "adc", true, 6), packets[1])
        assertEquals(Packet.CalibrationV2("0123456789abcdef", 7), packets[2])
        for (bad in listOf(good.copy(calibrationValid = false), good.copy(calibrationValid = null),
            good.copy(source = "demo"), good.copy(lastCalibrationV2 = ""),
            good.copy(lastCalibrationV2 = "CAL,1,2,3,4,5,6"),
            good.copy(lastCalibrationV2 = c.replace(",7,", ",8,")),
            good.copy(lastCalibrationV2 = c.replace("0123456789abcdef", "fedcba9876543210")),
            good.copy(lastCalibrationV2 = c.replace(",1000,2000,", ",2000,1000,")),
            good.copy(lastCalibrationV2 = c + ",extra"))) {
            val decoded = WifiSnapshotDecoder().decode(bad)
            assertFalse(decoded.filterIsInstance<Packet.FirmwareStatus>().single().calibrationValid)
            assertFalse(decoded.any { it is Packet.CalibrationV2 || it is Packet.Calibration })
        }
    }

    @Test fun repeatedValidCalibrationDoesNotReplayButStatusBoardAndChangedFramesContinue() {
        val decoder = WifiSnapshotDecoder()
        val state = modern.copy(calibrationValid = true,
            lastCalibrationV2 = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000",
            lastFrame = "F,10,obs,ok,1,2,200,")
        assertEquals(listOf(Packet.CalibrationV2("0123456789abcdef", 7)),
            decoder.decode(state).filterIsInstance<Packet.CalibrationV2>())
        for (poll in listOf(state, state.copy(lastFrame = "F,11,obs,ok,1,2,200,"),
            state.copy(lastFrame = "F,12,obs,ok,1,2,200,"))) {
            val packets = decoder.decode(poll)
            assertEquals("cached C must not reset the model on every poll", 0,
                packets.filterIsInstance<Packet.CalibrationV2>().size)
            assertEquals(Packet.FirmwareStatus("1.5.0", "0123456789abcdef", 7, "adc", true, 6), packets[1])
            assertEquals(Packet.Board("sport", null, 1), packets.last())
            assertEquals(if (poll == state) 0 else 1, packets.filterIsInstance<Packet.Muscle>().size)
        }
    }

    @Test fun calibrationDeduplicationSurvivesPagePhaseAndRadioChanges() {
        val decoder = WifiSnapshotDecoder()
        val state = modern.copy(calibrationValid = true,
            lastCalibrationV2 = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000")
        decoder.decode(state)
        for (changed in listOf(state.copy(phase = 5), state.copy(mode = "menu", phase = 0),
            state.copy(mode = "conn", phase = 1), state.copy(mode = "ecg", phase = 7),
            state.copy(conn = "ble"), state)) {
            val packets = decoder.decode(changed)
            assertFalse("page/phase/radio is not a new calibration", packets.any { it is Packet.CalibrationV2 })
            assertTrue(packets.filterIsInstance<Packet.FirmwareStatus>().single().calibrationValid)
            assertEquals(Packet.Board(changed.mode!!, null, FirmwareContract.radioIndex(changed.conn!!)), packets.last())
        }
    }

    @Test fun newCompleteCOrBootOrEpochEmitsOnceEvenWhenParsedCalibrationIsEqual() {
        val state = modern.copy(calibrationValid = true,
            lastCalibrationV2 = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000")
        val newBoot = "fedcba9876543210"
        for (changed in listOf(
            state.copy(lastCalibrationV2 = state.lastCalibrationV2.replace(",1000,2000,", ",3000,4000,")),
            state.copy(lastCalibrationV2 = state.lastCalibrationV2.replace(",10,20,", ",11,21,")),
            state.copy(bootId = newBoot, lastCalibrationV2 = state.lastCalibrationV2.replace(state.bootId!!, newBoot)),
            state.copy(epoch = 8, lastCalibrationV2 = state.lastCalibrationV2.replace(",7,", ",8,")))) {
            val decoder = WifiSnapshotDecoder()
            decoder.decode(state)
            val packets = decoder.decode(changed)
            assertEquals(Packet.FirmwareStatus(changed.firmware!!, changed.bootId!!, changed.epoch!!,
                "adc", true, changed.phase!!), packets[1])
            assertEquals(Packet.CalibrationV2(changed.bootId, changed.epoch), packets[2])
            assertTrue(packets.last() is Packet.Board)
            assertFalse(decoder.decode(changed).any { it is Packet.CalibrationV2 })
            assertEquals(1, decoder.decode(state).filterIsInstance<Packet.CalibrationV2>().size)
        }
    }

    @Test fun invalidCalibrationEndsDeduplicationUntilMatchingCIsValidAgain() {
        val state = modern.copy(calibrationValid = true,
            lastCalibrationV2 = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000")
        for (invalid in listOf(state.copy(calibrationValid = false), state.copy(calibrationValid = null),
            state.copy(source = "demo"), state.copy(lastCalibrationV2 = ""),
            state.copy(lastCalibrationV2 = "CAL,1,2,3,4,5,6"),
            state.copy(lastCalibrationV2 = state.lastCalibrationV2 + ",extra"),
            state.copy(lastCalibrationV2 = state.lastCalibrationV2.replace(",1000,2000,", ",2000,1000,")),
            state.copy(bootId = "fedcba9876543210"), state.copy(epoch = 8))) {
            val decoder = WifiSnapshotDecoder()
            decoder.decode(state)
            val packets = decoder.decode(invalid)
            assertFalse(packets.filterIsInstance<Packet.FirmwareStatus>().single().calibrationValid)
            assertFalse(packets.any { it is Packet.CalibrationV2 })
            assertEquals(1, decoder.decode(state).filterIsInstance<Packet.CalibrationV2>().size)
            assertFalse(decoder.decode(state).any { it is Packet.CalibrationV2 })
        }
    }

    @Test fun legacySnapshotEndsCalibrationSessionButRejectedSnapshotDoesNot() {
        val state = modern.copy(calibrationValid = true,
            lastCalibrationV2 = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000")
        val decoder = WifiSnapshotDecoder()
        decoder.decode(state)
        for (invalid in listOf(state.copy(connected = false), state.copy(conn = "ethernet"),
            state.copy(bootId = "bad"), state.copy(epoch = -1), state.copy(phase = 7),
            state.copy(configuredChannels = 3))) {
            assertThrows(IllegalArgumentException::class.java) { decoder.decode(invalid) }
            assertFalse(decoder.decode(state).any { it is Packet.CalibrationV2 })
        }
        assertEquals(listOf(Packet.Board("menu", null, 1)),
            decoder.decode(WifiSnapshot(connected = true, mode = "menu", conn = "wifi")))
        assertEquals(1, decoder.decode(state).filterIsInstance<Packet.CalibrationV2>().size)
        assertFalse(decoder.decode(state).any { it is Packet.CalibrationV2 })
    }

    @Test fun calibrationCacheBelongsToEachWifiConnectionAttempt() {
        val state = modern.copy(calibrationValid = true,
            lastCalibrationV2 = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000")
        val attempts = WifiAttemptGate(TransportEpoch())
        val old = attempts.begin("device")
        assertEquals(1, old.decoder.decode(state).filterIsInstance<Packet.CalibrationV2>().size)
        assertFalse(old.decoder.decode(state).any { it is Packet.CalibrationV2 })
        attempts.cancel()
        val fresh = attempts.begin("device")
        assertEquals(1, fresh.decoder.decode(state).filterIsInstance<Packet.CalibrationV2>().size)
        assertFalse(fresh.decoder.decode(state).any { it is Packet.CalibrationV2 })
    }

    @Test fun revokedCalibrationStatusPrecedesChangedFrame() {
        val decoder = WifiSnapshotDecoder()
        val c = "C,2,0123456789abcdef,7,1000,2000,10,20,30,40,5000,6000"
        decoder.decode(modern.copy(calibrationValid = true, lastCalibrationV2 = c))
        val packets = decoder.decode(modern.copy(calibrationValid = false, lastFrame = "F,11,obs,ok,1,2,200,"))
        assertFalse((packets[1] as Packet.FirmwareStatus).calibrationValid)
        assertTrue(packets[2] is Packet.Muscle)
        assertTrue(packets.last() is Packet.Board)
    }

    @Test fun pendingAttemptOwnsTokenBeforeOpeningAndCannotResurrectAfterCancel() {
        val clock = TransportEpoch()
        val attempts = WifiAttemptGate(clock)
        val pending = attempts.begin("192.168.4.1")
        assertEquals(pending.epoch, clock.current())
        assertNotEquals(0L, pending.epoch)
        attempts.cancel()
        var called = false
        assertFalse(attempts.ifCurrent(pending) { called = true })
        assertFalse(called)
    }

    @Test fun supersededLateSuccessFailureAndWriterCallbacksKeepTheirCapturedHostAndToken() {
        val clock = TransportEpoch()
        val attempts = WifiAttemptGate(clock)
        val old = attempts.begin("old-device")
        val newer = attempts.begin("new-device")
        val token = clock.current()
        repeat(3) { assertFalse(attempts.ifCurrent(old) { clock.next() }) }
        assertEquals(token, clock.current())
        assertEquals("old-device", old.host)
        assertEquals("new-device", newer.host)
        assertTrue(attempts.ifCurrent(newer) {})
        clock.next() // Another transport now owns the shared clock.
        val externalToken = clock.current()
        assertNull(attempts.cancel())
        assertEquals(externalToken, clock.current())
        assertFalse(attempts.ifCurrent(newer) {})
    }

    @Test fun singleAsciiCommandIsExactOneByteWithoutNewline() {
        assertArrayEquals(byteArrayOf('i'.code.toByte()), WifiHttpCommand.body("i"))
        assertArrayEquals(byteArrayOf(' '.code.toByte()), WifiHttpCommand.body(" "))
        for (bad in listOf("", "33", ":mode", "i\n", "\r", ",", "中", "\u007f")) {
            assertNull(WifiHttpCommand.body(bad))
        }
    }

    @Test fun httpRejectIsACommandErrorNotAnExecutionAck() {
        assertEquals(Packet.CommandAck("3", "ok"), WifiHttpCommand.result("3", 200))
        for (code in listOf(400, 409, 500, 302)) {
            val result = WifiHttpCommand.result("3", code)
            assertTrue(result is Packet.CommandError)
            assertTrue((result as Packet.CommandError).reason.contains("HTTP $code"))
        }
    }

    @Test fun disconnectClosesPendingHttpAndSupersedingDoesNotCloseNewRequest() {
        class Request : java.net.HttpURLConnection(java.net.URL("http://192.0.2.1/state")) {
            var closed = false
            override fun disconnect() { closed = true }
            override fun usingProxy() = false
            override fun connect() = Unit
        }
        val gate = WifiAttemptGate(TransportEpoch())
        val old = gate.begin("old")
        val pending = Request()
        gate.ifCurrent(old) { old.connections.add(pending) }
        val newer = gate.begin("new")
        assertTrue(pending.closed)
        val current = Request()
        gate.ifCurrent(newer) { newer.connections.add(current) }
        assertFalse(gate.ifCurrent(old) { current.disconnect() })
        assertFalse(current.closed)
        gate.cancel()
        assertTrue(current.closed)
    }

    @Test fun malformedModernMetadataCannotDowngradeToLegacy() {
        val emptyMetadata = WifiSnapshot(connected = true, mode = "menu", conn = "wifi", hasModernFields = true)
        assertThrows(IllegalArgumentException::class.java) { WifiSnapshotDecoder().decode(emptyMetadata) }
        for (channels in listOf(0, 3, Int.MAX_VALUE)) {
            assertThrows(IllegalArgumentException::class.java) { WifiSnapshotDecoder().decode(modern.copy(configuredChannels = channels)) }
        }
    }

    @Test fun commandFenceRejectsPrePostGetEvenWhenItCompletesAfterPost() {
        val gate = WifiAttemptGate(TransportEpoch())
        val attempt = gate.begin("device")
        attempt.connected = true
        val beforePost = gate.beginSnapshot(attempt)!!
        assertTrue(gate.enqueueCommand(attempt))
        assertNull(gate.beginSnapshot(attempt))
        assertFalse(gate.acceptSnapshot(attempt, beforePost) { fail("pre-POST board accepted") })
        assertTrue(gate.finishCommand(attempt))
        assertFalse(gate.acceptSnapshot(attempt, beforePost) { fail("late pre-POST board accepted") })
        val afterPost = gate.beginSnapshot(attempt)!!
        assertTrue(gate.acceptSnapshot(attempt, afterPost) {})
    }

    @Test fun commandFenceWaitsForEntireQueuedBatchAndRejectsGetOverlappingNextCommand() {
        val gate = WifiAttemptGate(TransportEpoch())
        val attempt = gate.begin("device")
        attempt.connected = true
        assertTrue(gate.enqueueCommand(attempt))
        assertTrue(gate.enqueueCommand(attempt))
        assertFalse(gate.finishCommand(attempt))
        assertNull(gate.beginSnapshot(attempt))
        assertTrue(gate.finishCommand(attempt))
        val fresh = gate.beginSnapshot(attempt)!!
        gate.enqueueCommand(attempt)
        gate.finishCommand(attempt) // Failure also advances the fence; never reuse a previous GET.
        assertFalse(gate.acceptSnapshot(attempt, fresh) { fail("overlapping board accepted") })
        assertTrue(gate.acceptSnapshot(attempt, gate.beginSnapshot(attempt)!!) {})
    }

    @Test fun rejectsUnrelatedOrDisconnectedJsonShapedSnapshots() {
        val valid = WifiSnapshot(connected = true, mode = "menu", conn = "wifi")
        for (bad in listOf(WifiSnapshot(), valid.copy(connected = false), valid.copy(connected = null),
            valid.copy(mode = "dashboard"), valid.copy(conn = "ethernet"))) {
            assertThrows(IllegalArgumentException::class.java) { WifiSnapshotDecoder().decode(bad) }
        }
    }

    @Test fun legacyDeviceBoardHasNoInventedCursorAndMapsBle() {
        val packets = WifiSnapshotDecoder().decode(WifiSnapshot(connected = true, mode = "menu", conn = "ble"))
        assertEquals(listOf(Packet.Board("menu", null, 2)), packets)
    }
}
