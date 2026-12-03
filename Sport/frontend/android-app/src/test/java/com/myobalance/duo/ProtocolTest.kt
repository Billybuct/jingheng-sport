package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    @Test fun frameRatioConvertedOnlyOnce() {
        val f = (DuoProtocol.parse("F,100,high,ok,45,70,156,watch_high") as Packet.Muscle).frame
        assertEquals(45.0, f.target!!, 0.0)
        assertEquals(70.0, f.watch!!, 0.0)
        assertEquals(1.56, f.ratio!!, 0.0001)
    }
    @Test fun greaterThanHundredIsNotClamped() {
        val f = (DuoProtocol.parse("F,100,obs,ok,130,250,193,") as Packet.Muscle).frame
        assertEquals(250.0, f.watch!!, 0.0)
    }
    @Test fun missingIsNotZero() {
        val f = (DuoProtocol.parse("F,100,uncal,cal,-,-,-,") as Packet.Muscle).frame
        assertNull(f.target); assertNull(f.ratio)
        assertFalse(frameUsable(f, true, true))
    }
    @Test fun wrongFieldCountsAreRejected() {
        listOf("F,0,obs,ok,1,2,3", "F,0,obs,ok,1,2,3,,x", "CAL,1,2", "E,0,1,ok,1,2,x", "CALFAIL").forEach { assertNull(DuoProtocol.parse(it)) }
    }
    @Test fun invalidNumbersRejected() {
        listOf("F,-1,obs,ok,1,2,3,", "F,4294967296,obs,ok,1,2,3,", "F,0,obs,ok,NaN,2,3,", "F,0,obs,ok,1,-2,3,", "CAL,1,2,3,4,5,-1").forEach { assertNull(DuoProtocol.parse(it)) }
    }
    @Test fun calibrationAndFailure() {
        assertEquals(6, (DuoProtocol.parse("CAL,1000,100,1000,100,10000,10000") as Packet.Calibration).values.size)
        assertEquals(3, (DuoProtocol.parse("CALFAIL,3") as Packet.CalibrationFailed).reason)
    }
    @Test fun ecgValidateRangesAndLeads() {
        assertNull(DuoProtocol.parse("E,0,72,ok,100,20"))
        assertNull(DuoProtocol.parse("E,0,72,ok,0,160"))
        assertNull(DuoProtocol.parse("E,0,72,what,0,100"))
        assertFalse((DuoProtocol.parse("E,0,-,off,0,100") as Packet.Ecg).leads)
    }
    @Test fun fragmentedAndMultipleLines() {
        val b = LineFramer()
        assertTrue(b.feed("F,0,obs,".toByteArray()).isEmpty())
        val lines = b.feed("ok,1,2,200,\r\nCALFAIL,1\n".toByteArray())
        assertEquals(2, lines.size)
        assertEquals("F,0,obs,ok,1,2,200,", lines[0])
    }
    @Test fun overlongTailDiscardedUntilLf() {
        val b = LineFramer()
        assertTrue(b.feed(("x".repeat(4200) + "F,0,obs,ok,1,2,3,\n").toByteArray()).isEmpty())
        assertEquals(1, b.dropped)
        assertEquals(listOf("CALFAIL,1"), b.feed("CALFAIL,1\n".toByteArray()))
    }
    @Test fun nonAsciiDropped() {
        val b = LineFramer()
        assertTrue(b.feed(byteArrayOf(200.toByte(), 10)).isEmpty())
    }
    @Test fun duplicateOutOfOrderAndWraparound() {
        val gate = TimestampGate()
        assertTrue(gate.accept(4294967290)); assertFalse(gate.accept(4294967290))
        assertTrue(gate.accept(5)); assertFalse(gate.accept(4)); assertTrue(gate.accept(10))
        gate.reset(); assertTrue(gate.accept(1))
    }
    @Test fun adviceIsQualityFreshnessAndCalibrationGated() {
        val frame = Frame(1, "high", "ok", 45.0, 70.0, 1.56, "watch_high")
        assertFalse(frameUsable(frame, false, true)); assertFalse(frameUsable(frame, true, false))
        assertFalse(frameUsable(frame.copy(quality = "range"), true, true))
        assertFalse(frameUsable(frame.copy(status = "leadoff"), true, true))
        assertTrue(guidance(frame, false, true).contains("等待"))
        assertTrue(guidance(frame, true, false).contains("校准"))
        assertTrue(guidance(frame, true, true).contains("不能仅凭"))
    }
    @Test fun unknownStatusesCannotGiveAdvice() {
        assertFalse(frameUsable(Frame(1, "unknown", "ok", 1.0, 1.0, 1.0, ""), true, true))
    }
}
