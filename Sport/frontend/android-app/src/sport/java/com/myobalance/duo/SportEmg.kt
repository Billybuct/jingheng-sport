package com.myobalance.duo

import java.util.Collections

/** Unavailable metrics are explicit; processed fields never stand in for raw EMG. */
data class SportEmgMetric(val value: Double? = null, val reason: String? = "no_samples")

data class SportEmgFrame(
    val frame: Frame, val movementId: String, val set: Int,
    val bootId: String? = null, val epoch: Long? = null,
    val source: String = "unknown", val calibrated: Boolean = false, val simulated: Boolean = false
)

internal fun sportEmgFrameMatchesPlan(frame: SportEmgFrame, plan: List<SportDose>): Boolean =
    plan.any { it.movement.id == frame.movementId && frame.set in 1..it.sets }

object SportEmgContract {
    val metricIds: List<String> = Collections.unmodifiableList(listOf("ratio", "difference", "trend", "rms", "asymmetry", "coactivation", "iemg"))
    val reasons: Set<String> = setOf("no_samples", "simulated", "invalid_signal", "channel_roles_unknown",
        "rms_unavailable", "raw_emg_required", "comparison_unavailable", "capture_limit", "mixed_context", "unit_unknown")
    const val MAX_FRAMES: Int = 1000000
}

data class SportEmgReport(
    val version: Int = 1, val source: String = "unknown", val transport: String = "none",
    val firmware: String? = null, val configuredChannels: Int? = null,
    val observedFrames: Int = 0, val validFrames: Int = 0, val durationMs: Long = 0,
    val gaps: Int = 0, val interruptions: Int = 0, val truncated: Boolean = false,
    val lastFrame: SportEmgFrame? = null,
    val metrics: Map<String, SportEmgMetric> = SportEmgContract.metricIds.associateWith { SportEmgMetric() }
)

class SportEmgCollector(initial: SportEmgReport? = null) {
    private var report = initial?.let {
        it.copy(interruptions = when {
            it.truncated -> it.interruptions
            it.observedFrames > 0 -> (it.interruptions + 1).coerceAtMost(it.observedFrames)
            else -> 0
        })
    } ?: SportEmgReport()
    private var sawSimulation = initial?.source == "demo" || initial?.lastFrame?.simulated == true
    private var previousSequence: Long? = null
    private var previousConnection: String? = null
    private var previousReceipt: Long? = null
    private var mixedContext = initial?.source == "mixed" || initial?.metrics?.values?.any { it.reason == "mixed_context" } == true
    private var previousContext: List<Any?>? = null
    // Restore identity evidence, never a pre-restart receipt clock or sequence cursor.
    private var restoredContext: List<Any?>? = initial?.lastFrame?.let {
        listOf(it.bootId, it.epoch, it.source, it.calibrated, it.simulated,
            initial.configuredChannels, initial.transport, initial.firmware)
    }
    fun record(sample: DeviceSample, movementId: String, set: Int) {
        if (previousConnection == sample.connectionId && previousSequence?.let { sample.sequence <= it } == true) return
        if (report.truncated || report.observedFrames >= SportEmgContract.MAX_FRAMES) {
            report = report.copy(truncated = true)
            return
        }
        val metadataSafe = sample.source in setOf("unknown", "adc", "demo") &&
            (sample.channels == null || sample.channels in 1..2) &&
            sample.transport in setOf("none", "ble", "wifi_snapshot", "spp", "mixed") &&
            sample.connectionId.length in 1..256 && sample.connectionId.none { it.isISOControl() } &&
            (sample.firmware == null || ascii(sample.firmware, 64)) &&
            (sample.bootId == null || Regex("[0-9A-Fa-f]{16}").matches(sample.bootId)) &&
            (sample.epoch == null || sample.epoch in 0..0xffffffffL) &&
            movementId.length in 1..128 && movementId.none { it.isISOControl() }
        if (!metadataSafe) {
            interrupt()
            if (sample.connectionId.length in 1..256) {
                previousConnection = sample.connectionId
                previousSequence = sample.sequence
            }
            report = report.copy(observedFrames = report.observedFrames + 1)
            return
        }
        val context = listOf(sample.connectionId, sample.bootId, sample.epoch, sample.source,
            sample.calibrated, sample.simulated, sample.channels, sample.transport, sample.firmware, movementId, set)
        val changed = previousContext != null && previousContext != context
        mixedContext = mixedContext || (previousContext != null && previousContext!!.take(9) != context.take(9)) ||
            (restoredContext != null && restoredContext != context.drop(1).take(8))
        restoredContext = null
        val prior = previousReceipt.takeUnless { changed }
        val delta = if (prior != null && prior >= 0 && sample.receivedAtMs >= prior) sample.receivedAtMs - prior else -1
        val jumped = previousSequence?.let { it < Long.MAX_VALUE && sample.sequence > it + 1 } == true
        report = report.copy(durationMs = report.durationMs + if (delta in 0..1000) delta else 0,
            gaps = report.gaps + if (prior != null && (delta > 1000 || jumped)) 1 else 0,
            interruptions = report.interruptions + if (changed && previousReceipt != null) 1 else 0)
        previousContext = context
        previousReceipt = sample.receivedAtMs
        previousConnection = sample.connectionId
        previousSequence = sample.sequence
        sawSimulation = sawSimulation || sample.simulated || sample.source == "demo"
        val safe = sample.frame.timestamp in 0..0xffffffffL &&
            listOf(sample.frame.status to 32, sample.frame.quality to 32, sample.frame.event to 120).all { (text, limit) ->
                text.length <= limit && text.all { it in ' '..'~' }
            } && listOfNotNull(sample.frame.target, sample.frame.watch).all { it.isFinite() && it in 0.0..4294967295.0 } &&
            (sample.frame.ratio == null || sample.frame.ratio.isFinite() && sample.frame.ratio in 0.0..1e12)
        report = report.copy(source = if (report.observedFrames == 0) sample.source else if (report.source == sample.source) report.source else "mixed",
            transport = if (report.observedFrames == 0) sample.transport else if (report.transport == sample.transport) report.transport else "mixed",
            firmware = sample.firmware,
            configuredChannels = sample.channels, observedFrames = report.observedFrames + 1,
            validFrames = report.validFrames + if (sample.source == "adc" && !sample.simulated && sample.calibrated &&
                sample.channels in 1..2 && frameUsable(sample.frame, true, true) && safe) 1 else 0,
            lastFrame = if (safe) SportEmgFrame(sample.frame, movementId, set, sample.bootId, sample.epoch,
                sample.source, sample.calibrated, sample.simulated) else report.lastFrame)
    }
    private fun ascii(text: String, max: Int): Boolean = text.length in 1..max && text.all { it in ' '..'~' }

    fun interrupt() {
        if (report.truncated || previousReceipt == null) return
        report = report.copy(interruptions = (report.interruptions + 1).coerceAtMost(report.observedFrames))
        previousReceipt = null
    }
    fun snapshot(): SportEmgReport = report.copy(metrics = Collections.unmodifiableMap(SportEmgContract.metricIds.associateWith { id ->
        SportEmgMetric(reason = if (report.truncated) "capture_limit" else if (report.observedFrames == 0) "no_samples" else if (mixedContext || report.source == "mixed") "mixed_context" else if (sawSimulation) "simulated" else if (report.validFrames == 0) "invalid_signal" else when (id) {
            "rms" -> "rms_unavailable"
            "trend" -> "comparison_unavailable"
            "iemg" -> "raw_emg_required"
            else -> "channel_roles_unknown"
        })
    }))
}
