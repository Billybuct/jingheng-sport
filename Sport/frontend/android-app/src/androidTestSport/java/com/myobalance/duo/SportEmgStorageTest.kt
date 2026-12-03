package com.myobalance.duo

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android org.json tests; never opens SportModel or production preferences. */
@RunWith(AndroidJUnit4::class)
class SportEmgStorageTest {
    private val ids = listOf("ratio", "difference", "trend", "rms", "asymmetry", "coactivation", "iemg")
    private val reasons = listOf("no_samples", "simulated", "invalid_signal", "channel_roles_unknown", "rms_unavailable", "raw_emg_required", "comparison_unavailable", "capture_limit", "mixed_context", "unit_unknown")
    private fun keys(j: JSONObject) = j.keys().asSequence().toSet()
    private fun sample() = SportEmgReport(
        source = "adc", transport = "wifi_snapshot", firmware = "1.5.0", configuredChannels = 2,
        observedFrames = 5, validFrames = 3, durationMs = 800, gaps = 1, interruptions = 1,
        lastFrame = SportEmgFrame(Frame(4294967295L, "obs", "ok", 45.0, 70.0, 1.56, ""),
            "fixture-movement", 2, "0123456789abcdef", 7, "adc", true, false),
        metrics = ids.associateWith { SportEmgMetric(null, "rms_unavailable") }
    )
    private fun report(emg: SportEmgReport? = null): SportReport {
        val movement = SportMovement("fixture-movement", "测试动作", "上肢", "测试", "目标肌", "观察肌",
            "无器械", listOf("居家"), "入门", "测试", 2, 8, 30, "fixture")
        return SportReport("fixture-report", listOf(SportDose(movement)), SportOrigin(), 1, 90,
            listOf(SportSetLog(movement.id, movement.name, 1, 8, 0.0, mode = SportMode.ORDINARY)),
            emptyList(), "测试", source = "ordinary", emg = emg)
    }
    private fun reject(j: JSONObject) {
        val before = j.toString()
        assertNotNull("must reject: $before", runCatching { SportEmgCodec.decode(j) }.exceptionOrNull())
        assertEquals("decoder must not mutate input", before, j.toString())
    }
    private fun withMetric(j: JSONObject, id: String, value: Any, reason: Any = JSONObject.NULL): JSONObject =
        j.apply { getJSONObject("metrics").put(id, JSONObject().put("value", value).put("reason", reason)) }

    @Test fun legacyMissingAndExplicitNullRemainAbsentWhenWritten() {
        val old = SportCodec.report(report())
        assertFalse(old.has("emg"))
        assertNull(SportCodec.readReport(old).emg)
        old.put("emg", JSONObject.NULL)
        val restored = SportCodec.readReport(old)
        assertNull(restored.emg)
        assertFalse(SportCodec.report(restored).has("emg"))
        for (bad in listOf<Any>("not-object", 1, true)) {
            val j = SportCodec.report(report()).put("emg", bad)
            assertNotNull(runCatching { SportCodec.readReport(j) }.exceptionOrNull())
        }
    }

    @Test fun reportJsonRoundTripFlattensLastFrameAndPreservesInput() {
        val r = report(sample())
        val json = SportCodec.report(r)
        val before = json.toString()
        val emg = json.getJSONObject("emg")
        assertEquals(setOf("version", "source", "transport", "firmware", "configuredChannels", "observedFrames",
            "validFrames", "durationMs", "gaps", "interruptions", "truncated", "lastFrame", "metrics"), keys(emg))
        assertEquals(ids.toSet(), keys(emg.getJSONObject("metrics")))
        val last = emg.getJSONObject("lastFrame")
        assertFalse(last.has("frame"))
        assertEquals("fixture-movement", last.getString("movement"))
        assertEquals(4294967295L, last.getLong("timestamp"))
        assertEquals(r, SportCodec.readReport(JSONObject(before)))
        assertEquals(before, json.toString())
        assertEquals(1, r.logs.size)
        assertEquals("ordinary", json.getString("source"))
        assertEquals("adc", emg.getString("source"))
        assertEquals("ORDINARY", json.getJSONArray("logs").getJSONObject(0).getString("mode"))
    }

    @Test fun checkpointRoundTripKeepsAccumulationWithoutChangingModeOrInput() {
        val r = report(sample())
        val flow = SportFlow(r.id, r.plan, r.origin, phase = SportPhase.ACTIVE, seconds = 90,
            logs = r.logs, mode = SportMode.ORDINARY, inputReps = "8", inputLoad = "0", emg = r.emg)
        val json = SportCodec.flow(flow)
        val before = json.toString()
        val restored = SportCodec.readFlow(JSONObject(before))
        assertEquals(flow, restored)
        assertEquals(5, restored.emg!!.observedFrames)
        assertEquals(3, restored.emg!!.validFrames)
        assertEquals(1, restored.emg!!.interruptions)
        assertEquals(before, json.toString())
        // Equivalent domain/pending codec restart boundary; model prefs are hard-coded and intentionally untouched.
        val state = SportState(reports = listOf(r), mode = SportMode.ORDINARY)
        val domain = SportCodec.encode(state)
        assertEquals(4, domain.getInt("schema"))
        assertFalse(domain.has("emg"))
        val reloaded = SportCodec.decode(JSONObject(domain.toString()))
        val pending = SportCodec.readFlow(JSONObject(json.toString()))
        assertEquals(state.reports, reloaded.reports)
        assertEquals(r.emg, pending.emg)
        assertEquals(SportMode.ORDINARY, reloaded.mode)
    }

    @Test fun emptyAndUnavailableLastFrameAreLegalAndAllReasonsRoundTrip() {
        assertEquals(SportEmgReport(), SportEmgCodec.decode(SportEmgCodec.encode(SportEmgReport())))
        val noLast = sample().copy(lastFrame = null)
        assertEquals(noLast, SportEmgCodec.decode(SportEmgCodec.encode(noLast)))
        for (reason in reasons) {
            val value = sample().copy(metrics = ids.associateWith { SportEmgMetric(null, reason) })
            assertEquals(value, SportEmgCodec.decode(SportEmgCodec.encode(value)))
        }
    }

    @Test fun rejectsUnknownMissingAndWrongTypedFieldsAtEveryLevel() {
        val fresh = { SportEmgCodec.encode(sample()) }
        reject(fresh().put("extra", 1))
        for (key in keys(fresh())) reject(fresh().apply { remove(key) })
        for ((key, bad) in listOf("source" to "REAL", "transport" to "wifi", "version" to 2,
            "observedFrames" to "5", "validFrames" to true, "durationMs" to "800",
            "truncated" to "false", "configuredChannels" to "2", "firmware" to 1)) reject(fresh().put(key, bad))
        reject(fresh().put("metrics", JSONObject.NULL))
        reject(fresh().apply { getJSONObject("metrics").put("extra", JSONObject()) })
        reject(fresh().apply { getJSONObject("metrics").remove("ratio") })
        reject(fresh().apply { getJSONObject("metrics").put("ratio", 1) })
        reject(fresh().apply { getJSONObject("metrics").getJSONObject("ratio").put("extra", 1) })
        reject(fresh().apply { getJSONObject("metrics").getJSONObject("ratio").remove("value") })
        reject(fresh().apply { getJSONObject("metrics").getJSONObject("ratio").remove("reason") })
        reject(fresh().apply { getJSONObject("lastFrame").put("extra", 1) })
        for (key in keys(fresh().getJSONObject("lastFrame"))) {
            reject(fresh().apply { getJSONObject("lastFrame").remove(key) })
        }
        for ((key, bad) in listOf("timestamp" to "1", "status" to 1, "quality" to true,
            "target" to "1", "watch" to false, "ratio" to "1", "event" to 1,
            "movement" to 1, "set" to "1", "bootId" to 1, "epoch" to "1",
            "source" to "mixed", "calibrated" to 1, "simulated" to "false")) {
            reject(fresh().apply { getJSONObject("lastFrame").put(key, bad) })
        }
    }

    @Test fun rejectsCountAndFrameBoundaryViolations() {
        val fresh = { SportEmgCodec.encode(sample()) }
        for ((key, bad) in listOf("observedFrames" to -1, "observedFrames" to 1000001,
            "observedFrames" to 4.5, "validFrames" to 6, "durationMs" to -1,
            "durationMs" to 5001, "gaps" to 6, "interruptions" to 6,
            "configuredChannels" to 0, "configuredChannels" to 3, "firmware" to "x".repeat(65))) reject(fresh().put(key, bad))
        reject(fresh().put("source", "unknown"))
        assertNotNull(SportEmgCodec.decode(fresh().put("source", "mixed")))
        reject(fresh().put("observedFrames", 0).put("validFrames", 0).put("durationMs", 0).put("gaps", 0).put("interruptions", 0))
        for ((key, bad) in listOf("timestamp" to -1L, "timestamp" to 4294967296L,
            "set" to 0, "set" to 11, "epoch" to 4294967296L, "bootId" to "bad",
            "status" to "x".repeat(33), "quality" to "非ASCII", "event" to "\n",
            "event" to "x".repeat(121), "target" to -0.1, "watch" to -1, "ratio" to -1,
            "target" to 4294967296.0, "watch" to 4294967296.0, "ratio" to 1.0e13)) {
            reject(fresh().apply { getJSONObject("lastFrame").put(key, bad) })
        }
        val top = sample().copy(observedFrames = 1000000, validFrames = 1000000,
            durationMs = 1000000000L, gaps = 1000000, interruptions = 1000000)
        assertEquals(top, SportEmgCodec.decode(SportEmgCodec.encode(top)))
    }

    @Test fun reportCodecRejectsFramesOutsideItsMovementAndDoseContext() {
        val value=sample()
        listOf(value.lastFrame!!.copy(movementId="not-in-plan"),value.lastFrame!!.copy(set=3)).forEach { last ->
            assertNotNull(runCatching { SportCodec.report(report(value.copy(lastFrame=last))) }.exceptionOrNull())
        }
        for ((key,bad) in listOf("movement" to "not-in-plan","set" to 3)) {
            val encoded=SportCodec.report(report(value))
            encoded.getJSONObject("emg").getJSONObject("lastFrame").put(key,bad)
            assertNotNull(runCatching { SportCodec.readReport(encoded) }.exceptionOrNull())
        }
        assertEquals(report(value),SportCodec.readReport(SportCodec.report(report(value))))
    }

    @Test fun metricsRequireTypedFiniteValuesReasonsAndMeasurementPrerequisites() {
        val fresh = { SportEmgCodec.encode(sample()) }
        for (id in ids) {
            reject(withMetric(fresh(), id, "1"))
            reject(withMetric(fresh(), id, true))
            reject(withMetric(fresh(), id, 1, "no_samples"))
            reject(withMetric(fresh(), id, JSONObject.NULL, JSONObject.NULL))
            reject(withMetric(fresh(), id, JSONObject.NULL, "invented_reason"))
            val range = when (id) {
                "difference" -> -100.0 to 100.0
                "trend", "rms" -> -100.0 to 1e12
                "iemg" -> 0.0 to 1e12
                else -> 0.0 to 100.0
            }
            for (n in listOf(range.first, range.second)) {
                assertEquals(n, SportEmgCodec.decode(withMetric(fresh(), id, n)).metrics.getValue(id).value!!, 0.0)
            }
            reject(withMetric(fresh(), id, range.first - 1))
            reject(withMetric(fresh(), id, range.second + 1))
        }
        for (source in listOf("unknown", "demo", "mixed")) reject(withMetric(fresh().put("source", source), "ratio", 50))
        reject(withMetric(fresh().put("transport", "none"), "ratio", 50))
        reject(withMetric(fresh().put("validFrames", 0), "ratio", 50))
        reject(withMetric(fresh().put("configuredChannels", 1), "ratio", 50))
        reject(withMetric(fresh().put("configuredChannels", JSONObject.NULL), "ratio", 50))
        reject(withMetric(fresh().put("lastFrame", JSONObject.NULL), "ratio", 50))
        reject(withMetric(fresh().apply { getJSONObject("lastFrame").put("calibrated", false) }, "ratio", 50))
        reject(withMetric(fresh().apply { getJSONObject("lastFrame").put("simulated", true) }, "ratio", 50))
        reject(withMetric(fresh().apply { getJSONObject("lastFrame").put("source", "unknown") }, "ratio", 50))
        // Android JSONObject itself rejects NaN/Infinity; encode must reject invalid Kotlin values too.
        for (n in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val metric = sample().copy(metrics = sample().metrics + ("ratio" to SportEmgMetric(n, null)))
            assertNotNull(runCatching { SportEmgCodec.encode(metric) }.exceptionOrNull())
            val last = sample().lastFrame!!
            assertNotNull(runCatching { SportEmgCodec.encode(sample().copy(lastFrame = last.copy(frame = last.frame.copy(target = n)))) }.exceptionOrNull())
        }
    }
}
