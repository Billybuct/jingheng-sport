package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class SportEmgCaptureTest {
    @Test fun emptySnapshotHasSevenUnavailableMetrics() {
        val report = SportEmgCollector().snapshot()
        assertEquals(SportEmgReport(), report)
        assertEquals(setOf("ratio", "difference", "trend", "rms", "asymmetry", "coactivation", "iemg"), report.metrics.keys)
        report.metrics.values.forEach { assertNull(it.value); assertEquals("no_samples", it.reason) }
    }

    private fun sample(sequence: Long = 1, time: Long = 1000) = DeviceSample(
        sequence, "connection-a", time, Frame(42, "obs", "ok", 12.0, 4.0, 0.33, "none"),
        "ble", "1.5.0", "0123456789abcdef", 1, 2, "adc", true, false
    )

    @Test fun validEventPreservesRawFieldsWithoutInventingMetrics() {
        val input = sample()
        val before = input.copy()
        val collector = SportEmgCollector()
        collector.record(input, "squat", 2)
        val report = collector.snapshot()
        assertEquals(1, report.observedFrames)
        assertEquals(1, report.validFrames)
        assertEquals("adc", report.source)
        assertEquals("ble", report.transport)
        assertEquals("1.5.0", report.firmware)
        assertEquals(2, report.configuredChannels)
        assertEquals(SportEmgFrame(input.frame, "squat", 2, input.bootId, 1, "adc", true, false), report.lastFrame)
        val reasons = mapOf("ratio" to "channel_roles_unknown", "difference" to "channel_roles_unknown",
            "asymmetry" to "channel_roles_unknown", "coactivation" to "channel_roles_unknown",
            "rms" to "rms_unavailable", "trend" to "comparison_unavailable", "iemg" to "raw_emg_required")
        assertEquals(reasons, report.metrics.mapValues { it.value.reason })
        report.metrics.values.forEach { assertNull(it.value) }
        assertEquals(before, input)
    }

    @Test fun invalidSignalsRemainObservedWithoutBecomingValid() {
        val good = sample()
        val cases = listOf(good.copy(calibrated = false), good.copy(channels = null), good.copy(channels = 0),
            good.copy(channels = 3), good.copy(source = "unknown"),
            good.copy(frame = good.frame.copy(quality = "bad")), good.copy(frame = good.frame.copy(status = "unknown")),
            good.copy(frame = good.frame.copy(target = null)), good.copy(frame = good.frame.copy(watch = null)),
            good.copy(frame = good.frame.copy(target = -1.0)))
        cases.forEach { input ->
            val collector = SportEmgCollector()
            collector.record(input, "squat", 1)
            val report = collector.snapshot()
            assertEquals(input.toString(), 1, report.observedFrames)
            assertEquals(input.toString(), 0, report.validFrames)
            report.metrics.values.forEach { assertNull(it.value); assertEquals("invalid_signal", it.reason) }
        }
    }

    @Test fun simulationNeverMasqueradesAsAdc() {
        listOf(sample().copy(source = "demo"), sample().copy(simulated = true), sample().copy(source = "demo", simulated = true)).forEach { input ->
            val collector = SportEmgCollector()
            collector.record(input, "squat", 1)
            assertEquals(0, collector.snapshot().validFrames)
            collector.snapshot().metrics.values.forEach { assertNull(it.value); assertEquals("simulated", it.reason) }
        }
    }

    @Test fun unsafeFramesNeverReplaceLastSerializableSnapshot() {
        val good = sample()
        val unsafe = listOf(good.frame.copy(target = Double.NaN), good.frame.copy(watch = Double.POSITIVE_INFINITY),
            good.frame.copy(ratio = Double.NEGATIVE_INFINITY), good.frame.copy(target = -1.0),
            good.frame.copy(timestamp = -1), good.frame.copy(timestamp = 0x100000000L),
            good.frame.copy(status = "x".repeat(5000)), good.frame.copy(event = "bad\nvalue"))
        unsafe.forEach { frame ->
            val collector = SportEmgCollector()
            collector.record(good, "squat", 1)
            val previous = collector.snapshot().lastFrame
            collector.record(good.copy(sequence = 2, frame = frame), "squat", 1)
            assertEquals(2, collector.snapshot().observedFrames)
            assertEquals(1, collector.snapshot().validFrames)
            assertEquals(previous, collector.snapshot().lastFrame)
        }
    }

    @Test fun nullableFieldsStayNullAndSingleChannelDoesNotSynthesizeWatch() {
        val input = sample().copy(channels = 1, frame = sample().frame.copy(target = null, watch = null, ratio = null))
        val collector = SportEmgCollector()
        collector.record(input, "squat", 1)
        assertEquals(input.frame, collector.snapshot().lastFrame!!.frame)
        assertEquals(0, collector.snapshot().validFrames)
        val ratioMissing = sample().copy(frame = sample().frame.copy(ratio = null))
        val other = SportEmgCollector()
        other.record(ratioMissing, "squat", 1)
        assertEquals(1, other.snapshot().validFrames)
        assertNull(other.snapshot().lastFrame!!.frame.ratio)
    }

    @Test fun duplicateAndOutOfOrderSequencesAreIgnoredEvenAcrossInterrupt() {
        val collector = SportEmgCollector()
        collector.record(sample(5), "squat", 1)
        val saved = collector.snapshot()
        collector.record(sample(5, 1200), "other", 2)
        collector.record(sample(4, 1300), "other", 2)
        assertEquals(saved, collector.snapshot())
        collector.interrupt()
        collector.record(sample(5, 1400), "squat", 1)
        assertEquals(1, collector.snapshot().observedFrames)
        collector.record(sample(1, 1500).copy(connectionId = "connection-b"), "squat", 1)
        assertEquals(2, collector.snapshot().observedFrames)
    }

    @Test fun durationUsesBoundedReceiptIntervalsNotDeviceTimestamps() {
        val collector = SportEmgCollector()
        listOf(1000L to 0xfffffffeL, 1125L to 3L, 2125L to 4000000000L, 3126L to 4L,
            3000L to 5L, 3050L to 6L).forEachIndexed { index, (receipt, device) ->
            collector.record(sample(index + 1L, receipt).copy(frame = sample().frame.copy(timestamp = device)), "squat", 1)
        }
        val report = collector.snapshot()
        assertEquals(1175L, report.durationMs)
        assertEquals(1, report.gaps)
        assertTrue(report.durationMs <= report.observedFrames * 1000L)
    }

    @Test fun sequenceJumpsCountOneGapRatherThanAnInventedPacketLoss() {
        val collector = SportEmgCollector()
        collector.record(sample(1, 1000), "squat", 1)
        collector.record(sample(100, 1200), "squat", 1)
        assertEquals(1, collector.snapshot().gaps)
        assertEquals(200L, collector.snapshot().durationMs)
        collector.record(sample(200, 3000), "squat", 1)
        assertEquals(2, collector.snapshot().gaps)
        assertEquals(200L, collector.snapshot().durationMs)
    }

    @Test fun changedContextsBreakReceiptAndSequenceGapContinuity() {
        val first = sample()
        val changes = listOf(first.copy(sequence = 90, connectionId = "connection-b"),
            first.copy(sequence = 90, bootId = "fedcba9876543210"), first.copy(sequence = 90, epoch = 2),
            first.copy(sequence = 90, source = "unknown"), first.copy(sequence = 90, calibrated = false),
            first.copy(sequence = 90, simulated = true), first.copy(sequence = 90, channels = 1))
        changes.forEach { next ->
            val collector = SportEmgCollector()
            collector.record(first, "squat", 1)
            collector.record(next.copy(receivedAtMs = 1500), "squat", 1)
            assertEquals(next.toString(), 0L, collector.snapshot().durationMs)
            assertEquals(0, collector.snapshot().gaps)
            assertEquals(1, collector.snapshot().interruptions)
        }
        listOf("squat" to 2, "row" to 1).forEach { (movement, set) ->
            val collector = SportEmgCollector()
            collector.record(first, "squat", 1)
            collector.record(sample(90, 1500), movement, set)
            assertEquals(0L, collector.snapshot().durationMs)
            assertEquals(0, collector.snapshot().gaps)
            assertEquals(1, collector.snapshot().interruptions)
        }
    }

    @Test fun explicitInterruptIsIdempotentAndNeverStitchesPauseOrRest() {
        val collector = SportEmgCollector()
        repeat(5) { collector.interrupt() }
        assertEquals(0, collector.snapshot().interruptions)
        collector.record(sample(1, 1000), "squat", 1)
        collector.record(sample(2, 1100), "squat", 1)
        repeat(5) { collector.interrupt() }
        assertEquals(1, collector.snapshot().interruptions)
        collector.record(sample(30, 1500), "row", 2)
        collector.record(sample(31, 1600), "row", 2)
        assertEquals(200L, collector.snapshot().durationMs)
        assertEquals(0, collector.snapshot().gaps)
        assertEquals(1, collector.snapshot().interruptions)
        assertTrue(collector.snapshot().interruptions <= collector.snapshot().observedFrames)
    }

    @Test fun metadataAggregatesSourcesAndTransportsWithoutClaimingComparableContexts() {
        val collector = SportEmgCollector()
        collector.record(sample(), "squat", 1)
        collector.record(sample(2, 1100).copy(source = "demo", simulated = true, transport = "wifi_snapshot",
            firmware = "1.5.1", channels = 1), "squat", 1)
        collector.record(sample(3, 1200).copy(transport = "spp", firmware = null, channels = null), "squat", 1)
        val report = collector.snapshot()
        assertEquals("mixed", report.source)
        assertEquals("mixed", report.transport)
        assertNull(report.firmware)
        assertNull(report.configuredChannels)
        report.metrics.values.forEach { assertNull(it.value); assertEquals("mixed_context", it.reason) }
        assertEquals("adc", report.lastFrame!!.source)
    }

    @Test fun changedDeviceContextMakesMetricsExplicitlyIncomparable() {
        val collector = SportEmgCollector()
        collector.record(sample(), "squat", 1)
        collector.interrupt()
        collector.record(sample(2, 1200).copy(epoch = 2), "squat", 1)
        collector.snapshot().metrics.values.forEach { assertEquals("mixed_context", it.reason) }
    }

    @Test fun checkpointRestoreAccumulatesSummaryButNeverRestoresReceiptClock() {
        val original = SportEmgCollector()
        original.record(sample(1, 1000), "squat", 1)
        original.record(sample(2, 1200), "squat", 1)
        val checkpoint = original.snapshot()
        val restored = SportEmgCollector(checkpoint)
        assertEquals(1, restored.snapshot().interruptions)
        restored.record(sample(1, 1250), "squat", 1)
        assertEquals(3, restored.snapshot().observedFrames)
        assertEquals(200L, restored.snapshot().durationMs)
        restored.record(sample(2, 1350), "squat", 1)
        assertEquals(300L, restored.snapshot().durationMs)
        assertEquals(0, restored.snapshot().gaps)
        assertEquals(2, checkpoint.observedFrames)
        var restarted = checkpoint
        repeat(20) { restarted = SportEmgCollector(restarted).snapshot() }
        assertEquals(2, restarted.interruptions)
        assertEquals(0, SportEmgCollector(SportEmgReport()).snapshot().interruptions)
    }

    @Test fun captureLimitFreezesCountersAndMakesEveryMetricUnavailable() {
        val collector = SportEmgCollector(SportEmgReport(source = "adc", transport = "ble",
            observedFrames = SportEmgContract.MAX_FRAMES - 1, validFrames = SportEmgContract.MAX_FRAMES - 1))
        collector.record(sample(1), "squat", 1)
        val full = collector.snapshot()
        assertEquals(SportEmgContract.MAX_FRAMES, full.observedFrames)
        repeat(5) { collector.record(sample(it + 2L, 1100 + it * 100L), "squat", 1) }
        val capped = collector.snapshot()
        assertTrue(capped.truncated)
        assertEquals(full.observedFrames, capped.observedFrames)
        assertEquals(full.validFrames, capped.validFrames)
        assertEquals(full.durationMs, capped.durationMs)
        assertEquals(full.lastFrame, capped.lastFrame)
        capped.metrics.values.forEach { assertNull(it.value); assertEquals("capture_limit", it.reason) }
        assertFalse(full.truncated)
    }

    @Test fun snapshotsAreImmutableAndDoNotAliasCheckpointMetricMaps() {
        val mutable = mutableMapOf("ratio" to SportEmgMetric(123.0, null))
        val initial = SportEmgReport(metrics = mutable)
        val collector = SportEmgCollector(initial)
        val empty = collector.snapshot()
        assertThrows(UnsupportedOperationException::class.java) {
            (empty.metrics as MutableMap<String, SportEmgMetric>)["ratio"] = SportEmgMetric(7.0, null)
        }
        mutable.clear()
        collector.record(sample(), "squat", 1)
        assertEquals(0, empty.observedFrames)
        assertEquals(7, empty.metrics.size)
        assertEquals("no_samples", empty.metrics.getValue("ratio").reason)
        assertEquals(1, collector.snapshot().observedFrames)
        assertTrue(initial.metrics.isEmpty())
        assertThrows(UnsupportedOperationException::class.java) {
            (SportEmgContract.metricIds as MutableList<String>).clear()
        }
    }

    @Test fun invalidMetadataCannotEnterBoundedLastFrameOrRootEnums() {
        val inputs = listOf(sample().copy(source = "raw_emg"), sample().copy(source = "mixed"),
            sample().copy(channels = 0), sample().copy(channels = 3), sample().copy(transport = "wifi"),
            sample().copy(firmware = "x".repeat(5000)), sample().copy(bootId = "bad-boot"),
            sample().copy(epoch = -1), sample().copy(epoch = 0x100000000L),
            sample().copy(connectionId = "x".repeat(5000)))
        inputs.forEach { input ->
            val collector = SportEmgCollector()
            collector.record(input, "squat", 1)
            val report = collector.snapshot()
            assertEquals(input.toString(), 1, report.observedFrames)
            assertEquals(0, report.validFrames)
            assertNull(report.lastFrame)
            assertTrue(report.source in setOf("unknown", "adc", "demo", "mixed"))
            assertTrue(report.transport in setOf("none", "ble", "wifi_snapshot", "spp", "mixed"))
            assertTrue(report.firmware == null || report.firmware!!.length <= 64)
        }
        val collector = SportEmgCollector()
        collector.record(sample(), "x".repeat(5000), 1)
        assertNull(collector.snapshot().lastFrame)
        assertEquals(0, collector.snapshot().validFrames)
    }

    @Test fun measurementUpperBoundRejectsOriginalRatherThanClampingIt() {
        val collector = SportEmgCollector()
        val maxChannel = 4294967295.0 // Same structural range as the server's saved F fields.
        val boundary = sample().copy(frame = sample().frame.copy(target = maxChannel, watch = maxChannel, ratio = 1e12))
        collector.record(boundary, "squat", 1)
        assertEquals(1, collector.snapshot().validFrames)
        val last = collector.snapshot().lastFrame
        listOf(boundary.frame.copy(target = maxChannel + 1), boundary.frame.copy(watch = maxChannel + 1),
            boundary.frame.copy(ratio = 1e12 + 1)).forEachIndexed { index, frame ->
            collector.record(boundary.copy(sequence = index + 2L, frame = frame), "squat", 1)
            assertEquals(last, collector.snapshot().lastFrame)
        }
        assertEquals(4, collector.snapshot().observedFrames)
        assertEquals(1, collector.snapshot().validFrames)
        assertEquals(maxChannel, boundary.frame.target!!, 0.0)
    }

    @Test fun truncationAlsoFreezesExplicitInterruptions() {
        val collector = SportEmgCollector(SportEmgReport(source = "adc", transport = "ble",
            observedFrames = SportEmgContract.MAX_FRAMES - 1))
        collector.record(sample(), "squat", 1)
        collector.record(sample(2), "squat", 1)
        val capped = collector.snapshot()
        repeat(5) { collector.interrupt() }
        assertEquals(capped, collector.snapshot())
        val restored = SportEmgCollector(capped)
        restored.record(sample(1), "squat", 1)
        assertEquals(SportEmgContract.MAX_FRAMES, restored.snapshot().observedFrames)
        assertTrue(restored.snapshot().truncated)
    }

    @Test fun restoringTruncatedReportDoesNotChangeItsFrozenSummary() {
        val frozen = SportEmgCollector(SportEmgReport(observedFrames = 4, interruptions = 1, truncated = true)).snapshot()
        val restored = SportEmgCollector(frozen)
        assertEquals(frozen, restored.snapshot())
        restored.record(sample(), "squat", 1)
        restored.interrupt()
        assertEquals(frozen, restored.snapshot())
    }

    @Test fun emptyProtocolEventStillProducesASerializableObservation() {
        val input = sample().copy(frame = sample().frame.copy(event = ""))
        val collector = SportEmgCollector()
        collector.record(input, "squat", 1)
        assertEquals(input.frame, collector.snapshot().lastFrame?.frame)
        assertEquals(1, collector.snapshot().validFrames)
    }

    @Test fun protocolTextBeyondTheSavedContractCannotPoisonTheLastFrame() {
        val lines = listOf(
            "F,43,${"s".repeat(33)},ok,10,20,200,none",
            "F,43,obs,${"q".repeat(33)},10,20,200,none",
            "F,43,obs,ok,10,20,200,${"e".repeat(121)}"
        )
        lines.forEach { line ->
            val collector = SportEmgCollector()
            collector.record(sample(), "squat", 1)
            val previous = collector.snapshot().lastFrame
            val parsed = DuoProtocol.parse(line) as Packet.Muscle
            collector.record(sample(sequence = 2).copy(frame = parsed.frame), "squat", 1)
            assertEquals(2, collector.snapshot().observedFrames)
            assertEquals(1, collector.snapshot().validFrames)
            assertEquals(previous, collector.snapshot().lastFrame)
        }
    }

    @Test fun restoredSnapshotStillDetectsChangedDeviceContextWithoutJoiningClocks() {
        val initial = SportEmgCollector().apply { record(sample(), "squat", 1) }.snapshot()
        listOf(sample().copy(bootId = "fedcba9876543210"), sample().copy(epoch = 2),
            sample().copy(calibrated = false), sample().copy(transport = "wifi_snapshot")).forEach { next ->
            val restored = SportEmgCollector(initial)
            restored.record(next, "squat", 1)
            assertEquals(0L, restored.snapshot().durationMs)
            assertTrue(restored.snapshot().metrics.values.all { it.reason == "mixed_context" })
        }
        val same = SportEmgCollector(initial).apply { record(sample(), "squat", 1) }.snapshot()
        assertTrue(same.metrics.values.none { it.reason == "mixed_context" })
    }

    @Test fun collectorTypeExists() {
        val type = runCatching { Class.forName("com.myobalance.duo.SportEmgCollector") }.getOrNull()
        assertNotNull("SportEmgCollector must be provided", type)
    }
}
