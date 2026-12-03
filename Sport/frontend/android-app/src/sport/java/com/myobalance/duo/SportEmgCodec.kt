package com.myobalance.duo

import org.json.JSONObject

/** Strict, bounded report contract. This adapter never derives measurements from F fields. */
internal object SportEmgCodec {
    private const val MAX_FRAMES = 1_000_000L
    private val metricIds = setOf("ratio", "difference", "trend", "rms", "asymmetry", "coactivation", "iemg")
    private val reasons = setOf("no_samples", "simulated", "invalid_signal", "channel_roles_unknown",
        "rms_unavailable", "raw_emg_required", "comparison_unavailable", "capture_limit", "mixed_context", "unit_unknown")
    private val sources = setOf("unknown", "adc", "demo", "mixed")
    private val transports = setOf("none", "ble", "wifi_snapshot", "spp", "mixed")
    private val reportKeys = setOf("version", "source", "transport", "firmware", "configuredChannels",
        "observedFrames", "validFrames", "durationMs", "gaps", "interruptions", "truncated", "lastFrame", "metrics")
    private val frameKeys = setOf("timestamp", "status", "quality", "target", "watch", "ratio", "event",
        "movement", "set", "bootId", "epoch", "source", "calibrated", "simulated")

    fun encode(value: SportEmgReport, plan: List<SportDose>? = null): JSONObject {
        val json = JSONObject().put("version", value.version).put("source", value.source)
            .put("transport", value.transport).put("firmware", value.firmware ?: JSONObject.NULL)
            .put("configuredChannels", value.configuredChannels ?: JSONObject.NULL)
            .put("observedFrames", value.observedFrames).put("validFrames", value.validFrames)
            .put("durationMs", value.durationMs).put("gaps", value.gaps).put("interruptions", value.interruptions)
            .put("truncated", value.truncated).put("lastFrame", value.lastFrame?.let(::encodeFrame) ?: JSONObject.NULL)
            .put("metrics", JSONObject().apply {
                value.metrics.forEach { (id, metric) ->
                    put(id, JSONObject().put("value", metric.value ?: JSONObject.NULL)
                        .put("reason", metric.reason ?: JSONObject.NULL))
                }
            })
        // Apply the same checks to local Kotlin objects as to imported/cloud JSON.
        decode(json, plan)
        return json
    }

    fun decode(value: JSONObject, plan: List<SportDose>? = null): SportEmgReport {
        exactKeys(value, reportKeys)
        val version = integer(value, "version", 1, 1).toInt()
        val source = text(value, "source").also { require(it in sources) { "Invalid EMG source" } }
        val transport = text(value, "transport").also { require(it in transports) { "Invalid EMG transport" } }
        val firmware = nullableText(value, "firmware")?.also {
            require(it.length <= 64 && it.all { c -> c in ' '..'~' }) { "Invalid EMG firmware" }
        }
        val channels = if (value.get("configuredChannels") === JSONObject.NULL) null
            else integer(value, "configuredChannels", 1, 2).toInt()
        val observed = integer(value, "observedFrames", 0, MAX_FRAMES).toInt()
        val valid = integer(value, "validFrames", 0, observed.toLong()).toInt()
        val duration = integer(value, "durationMs", 0, observed * 1000L)
        val gaps = integer(value, "gaps", 0, observed.toLong()).toInt()
        val interruptions = integer(value, "interruptions", 0, observed.toLong()).toInt()
        val truncated = boolean(value, "truncated")
        val last = if (value.get("lastFrame") === JSONObject.NULL) null else decodeFrame(obj(value, "lastFrame"))
        if (last != null && plan != null) require(sportEmgFrameMatchesPlan(last, plan)) { "EMG frame outside report plan" }
        require(observed != 0 || last == null) { "An empty EMG report cannot contain a last frame" }
        require(source != "unknown" || valid == 0) { "Unknown EMG source cannot contain valid frames" }
        val metricsJson = obj(value, "metrics")
        exactKeys(metricsJson, metricIds)
        val metrics = metricIds.associateWith { id ->
            val metric = obj(metricsJson, id)
            exactKeys(metric, setOf("value", "reason"))
            val number = nullableNumber(metric, "value")
            val reason = nullableText(metric, "reason")
            if (number == null) {
                require(reason in reasons) { "Unavailable EMG metric requires a known reason" }
            } else {
                require(reason == null) { "A numeric EMG metric cannot have a reason" }
                val range = when (id) {
                    "difference" -> -100.0..100.0
                    "rms", "trend" -> -100.0..1e12
                    "iemg" -> 0.0..1e12
                    else -> 0.0..100.0
                }
                require(number in range) { "EMG metric outside its range: $id" }
                require(source == "adc" && transport != "none" && valid > 0 && channels == 2 && last != null &&
                    last.calibrated && !last.simulated && last.source == "adc") { "Numeric EMG metric lacks measurement prerequisites" }
            }
            SportEmgMetric(number, reason)
        }
        return SportEmgReport(version = version, source = source, transport = transport, firmware = firmware,
            configuredChannels = channels, observedFrames = observed, validFrames = valid, durationMs = duration,
            gaps = gaps, interruptions = interruptions, truncated = truncated, lastFrame = last, metrics = metrics)
    }

    private fun encodeFrame(value: SportEmgFrame): JSONObject {
        val frame = value.frame
        return JSONObject().put("timestamp", frame.timestamp).put("status", frame.status).put("quality", frame.quality)
            .put("target", frame.target ?: JSONObject.NULL).put("watch", frame.watch ?: JSONObject.NULL)
            .put("ratio", frame.ratio ?: JSONObject.NULL).put("event", frame.event)
            .put("movement", value.movementId).put("set", value.set).put("bootId", value.bootId ?: JSONObject.NULL)
            .put("epoch", value.epoch ?: JSONObject.NULL).put("source", value.source)
            .put("calibrated", value.calibrated).put("simulated", value.simulated)
    }

    private fun decodeFrame(value: JSONObject): SportEmgFrame {
        exactKeys(value, frameKeys)
        val timestamp = integer(value, "timestamp", 0, 0xffffffffL)
        val status = ascii(value, "status", 32)
        val quality = ascii(value, "quality", 32)
        val target = nonnegative(value, "target", 4294967295.0)
        val watch = nonnegative(value, "watch", 4294967295.0)
        val ratio = nonnegative(value, "ratio")
        val event = ascii(value, "event", 120)
        val movement = text(value, "movement")
        val set = integer(value, "set", 1, 10).toInt()
        val boot = nullableText(value, "bootId")?.also {
            require(it.matches(Regex("[0-9a-fA-F]{16}"))) { "Invalid EMG bootId" }
        }
        val epoch = if (value.get("epoch") === JSONObject.NULL) null else integer(value, "epoch", 0, 0xffffffffL)
        val source = text(value, "source").also { require(it in setOf("unknown", "adc", "demo")) { "Invalid frame source" } }
        return SportEmgFrame(Frame(timestamp, status, quality, target, watch, ratio, event), movement, set,
            boot, epoch, source, boolean(value, "calibrated"), boolean(value, "simulated"))
    }

    private fun exactKeys(value: JSONObject, expected: Set<String>) {
        require(value.keys().asSequence().toSet() == expected) { "Missing or unknown EMG JSON fields" }
    }
    private fun obj(value: JSONObject, key: String): JSONObject =
        value.get(key) as? JSONObject ?: throw IllegalArgumentException("EMG $key must be an object")
    private fun text(value: JSONObject, key: String): String =
        value.get(key) as? String ?: throw IllegalArgumentException("EMG $key must be a string")
    private fun nullableText(value: JSONObject, key: String): String? =
        if (value.get(key) === JSONObject.NULL) null else text(value, key)
    private fun boolean(value: JSONObject, key: String): Boolean =
        value.get(key) as? Boolean ?: throw IllegalArgumentException("EMG $key must be a boolean")
    private fun number(value: JSONObject, key: String): Double {
        val number = (value.get(key) as? Number)?.toDouble()
            ?: throw IllegalArgumentException("EMG $key must be a number")
        require(number.isFinite()) { "EMG $key must be finite" }
        return number
    }
    private fun nullableNumber(value: JSONObject, key: String): Double? =
        if (value.get(key) === JSONObject.NULL) null else number(value, key)
    private fun integer(value: JSONObject, key: String, min: Long, max: Long): Long {
        val number = number(value, key)
        require(number % 1.0 == 0.0 && number >= min.toDouble() && number <= max.toDouble()) { "Invalid EMG integer: $key" }
        return number.toLong()
    }
    private fun nonnegative(value: JSONObject, key: String, max: Double = 1e12): Double? = nullableNumber(value, key)?.also {
        require(it in 0.0..max) { "EMG $key outside its supported range" }
    }
    private fun ascii(value: JSONObject, key: String, max: Int): String = text(value, key).also {
        require(it.length <= max && it.all { c -> c in ' '..'~' }) { "Invalid EMG ASCII field: $key" }
    }
}
