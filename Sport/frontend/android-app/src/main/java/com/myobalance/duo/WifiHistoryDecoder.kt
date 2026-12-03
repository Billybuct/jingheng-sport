package com.myobalance.duo

import org.json.JSONObject

data class WifiStreamBatch(val cursor: ULong, val packets: List<Packet>, val lost: Boolean)
data class WifiRawHistoryBatch(val cursor: ULong, val next: ULong,
    val samples: List<Packet.RawSample>, val lost: Boolean)
data class WifiHistoryExpired(val bootId: String, val oldest: ULong, val dropped: ULong)

/** Strict decoder for ESP32-S3 firmware 1.2.x cursor-based Wi-Fi history. */
object WifiHistoryDecoder {
    private val bootPattern = Regex("[0-9A-Fa-f]{16}")

    private fun decimal(value: Any?, name: String): ULong {
        val text = value as? String ?: throw IllegalArgumentException("$name must be a decimal string")
        require(text.isNotEmpty() && text.all { it in '0'..'9' }) { "$name must be unsigned decimal" }
        return text.toULongOrNull() ?: throw IllegalArgumentException("$name exceeds uint64")
    }

    private fun boot(json: JSONObject, expected: String): String {
        val actual = json.opt("bootId") as? String ?: throw IllegalArgumentException("bootId missing")
        require(bootPattern.matches(actual) && actual.equals(expected, ignoreCase = true)) { "bootId mismatch" }
        return actual
    }

    private fun boolean(json: JSONObject, name: String): Boolean =
        json.opt(name) as? Boolean ?: throw IllegalArgumentException("$name must be boolean")

    fun stream(json: JSONObject, expectedBoot: String, requested: ULong): WifiStreamBatch {
        boot(json, expectedBoot)
        val rows = json.optJSONArray("rows") ?: throw IllegalArgumentException("stream rows missing")
        require(rows.length() <= 32) { "too many stream rows" }
        val packets = mutableListOf<Packet>()
        var expectedId = requested
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: throw IllegalArgumentException("invalid stream row")
            val id = decimal(row.opt("id"), "stream row id")
            require(id == expectedId) { "non-contiguous stream row" }
            val line = row.opt("line") as? String ?: throw IllegalArgumentException("stream line missing")
            require(line.length in 1..4096 && line.all { it == '\t' || it in ' '..'~' }) { "invalid stream line" }
            val packet = DuoProtocol.parse(line)
            if (line.startsWith("C,") || line.startsWith("T,") || line.startsWith("F,") ||
                line.startsWith("R,") || line.startsWith("CALFAIL,")) {
                require(packet != null) { "malformed known stream packet" }
            }
            if (packet != null) packets += packet
            expectedId++
        }
        val cursor = decimal(json.opt("cursor"), "stream cursor")
        require(cursor == expectedId) { "stream cursor mismatch" }
        return WifiStreamBatch(cursor, packets, boolean(json, "lost"))
    }

    fun raw(json: JSONObject, expectedBoot: String, requested: ULong): WifiRawHistoryBatch {
        val actualBoot = boot(json, expectedBoot)
        val rows = json.optJSONArray("rows") ?: throw IllegalArgumentException("raw rows missing")
        require(rows.length() <= 64) { "too many raw rows" }
        val samples = ArrayList<Packet.RawSample>(rows.length())
        var expectedId = requested
        for (index in 0 until rows.length()) {
            val line = rows.opt(index) as? String ?: throw IllegalArgumentException("invalid raw row")
            require(line.length in 1..512 && line.all { it in ' '..'~' }) { "invalid raw line" }
            val sample = DuoProtocol.parse(line) as? Packet.RawSample
                ?: throw IllegalArgumentException("malformed raw packet")
            require(sample.bootId.equals(actualBoot, ignoreCase = true) && sample.id == expectedId) {
                "raw row identity mismatch"
            }
            samples += sample
            expectedId++
        }
        val cursor = decimal(json.opt("cursor"), "raw cursor")
        val next = decimal(json.opt("next"), "raw next")
        require(cursor == expectedId && next >= cursor) { "raw cursor mismatch" }
        return WifiRawHistoryBatch(cursor, next, samples, boolean(json, "lost"))
    }

    fun expired(json: JSONObject, expectedBoot: String): WifiHistoryExpired {
        require(json.opt("error") == "history_expired") { "not a history expiry" }
        val actualBoot = boot(json, expectedBoot)
        val oldest = decimal(json.opt("oldest"), "oldest")
        val dropped = decimal(json.opt("dropped"), "dropped")
        require(dropped > 0uL) { "expired response without a gap" }
        return WifiHistoryExpired(actualBoot, oldest, dropped)
    }
}
