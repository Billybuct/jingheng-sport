package com.myobalance.duo

import java.io.ByteArrayOutputStream

/** Wire contract mirrored from connectfix1 duo_proto.py. MCU values are not raw ADC. */
data class Frame(
    val timestamp: Long, val status: String, val quality: String,
    val target: Double?, val watch: Double?, val ratio: Double?, val event: String,
)
sealed interface Packet {
    /** HTTP may omit channels; DEVICE text still requires exactly 1 or 2. */
    data class Identity(val firmware: String, val bootId: String, val channels: Int?) : Packet
    /** HTTP /state snapshot; boot/epoch matching is the session owner's responsibility. */
    data class FirmwareStatus(val firmware: String, val bootId: String, val epoch: Long,
        val source: String, val calibrationValid: Boolean, val phase: Int) : Packet
    data class Muscle(val frame: Frame) : Packet
    data class Ecg(val timestamp: Long, val bpm: Int?, val leads: Boolean, val low: Int?, val high: Int?) : Packet
    data class Calibration(val values: List<Long>) : Packet
    /** Firmware-exported C structure only, never a newly calculated training metric. */
    data class CalibrationV2(val bootId: String, val epoch: Long) : Packet
    data class CalibrationInvalid(val bootId: String, val epoch: Long, val reason: String) : Packet
    /** One short-envelope timing row paired with the immediately following F row. */
    data class Timing(val bootId: String, val epoch: Long, val envelopeId: ULong,
        val firstRaw: ULong, val lastRaw: ULong, val samples: Long, val missed: Long,
        val maxGapUs: Long, val maxSkewUs: Long, val valid: Boolean,
        val targetPct: Double?, val watchPct: Double?) : Packet
    /** One firmware-exported raw ADC row. Values are ADC counts, not microvolts. */
    data class RawSample(val bootId: String, val id: ULong, val epoch: Long, val stage: Long,
        val sequence: ULong, val aStartUs: ULong, val aEndUs: ULong,
        val bStartUs: ULong, val bEndUs: ULong, val adc0: Int, val adc1: Int,
        val flags: Int) : Packet
    data class RawBatch(val bootId: String, val samples: List<RawSample>, val lost: Boolean) : Packet
    data class HistoryGap(val channel: String, val dropped: ULong) : Packet
    data class CommandAck(val command: String, val result: String) : Packet
    data class CommandError(val reason: String) : Packet
    data class CalibrationFailed(val reason: Int) : Packet
    data class Banner(val simulated: Boolean, val firmware: String? = null) : Packet

    /**
     * 板子当前停在哪一页。`page` 取值 `menu` / `conn` / `ecg` / `sport`。
     * `selected` 是光标位置（`MENU,sel,n` / `CONN,sel,sel,active` 里带的）；走 WiFi 时
     * 固件只给 `/state` 的 `mode`，看不到光标，这时是 null。
     */
    data class Board(val page: String, val selected: Int? = null, val activeConn: Int? = null) : Packet
}
object DuoProtocol {
    private fun integer(s: String): Long? = if (s.isNotEmpty() && s.all { it in '0'..'9' }) s.toLongOrNull() else null
    private fun uint32(s: String): Long? = integer(s)?.takeIf { it <= 0xffffffffL }
    private fun uint64(s: String): ULong? = if (s.isNotEmpty() && s.all { it in '0'..'9' }) s.toULongOrNull() else null
    private fun boot(s: String): Boolean = s.length == 16 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    private fun ascii(s: String, max: Int): Boolean = s.length in 1..max && s.all { it in ' '..'~' }
    fun parse(line: String): Packet? {
        if (line.startsWith("duo-sport-firmware")) {
            val firmware = Regex("^duo-sport-firmware +([0-9]+\\.[0-9]+(?:\\.[0-9]+)?(?:[-+][A-Za-z0-9][A-Za-z0-9.+-]*)?)(?:\\s|$)")
                .find(line)?.groupValues?.get(1)
            return Packet.Banner(line.contains("[SIMULATED]"), firmware)
        }
        if (line.startsWith("CMDERR,")) {
            // Firmware sometimes appends comma-separated detail; retain it as bounded display text.
            val reason = line.substringAfter(',')
            return if (ascii(reason, 160)) Packet.CommandError(reason) else null
        }
        val p = line.split(',')
        fun number(i: Int): Double? = integer(p[i])?.toDouble()
        fun ts(): Long? = integer(p[1])?.takeIf { it <= 0xffffffffL }
        return when {
            p[0] == "DEVICE" && p.size == 10 && p[1] == "1" -> {
                if (!Regex("(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}").matches(p[2]) ||
                    !ascii(p[3], 32) || !ascii(p[4], 64) || !ascii(p[5], 64) ||
                    integer(p[6])?.takeIf { it in 1..0xffffffffL } == null ||
                    integer(p[7])?.takeIf { it <= 0xffffffffL } == null || !boot(p[8]) ||
                    p[9] !in listOf("1", "2")) return null
                Packet.Identity(p[5], p[8], p[9].toInt())
            }
            p[0] == "C" && p.size == 12 && p[1] == "2" -> {
                if (!boot(p[2])) return null
                val epoch = uint32(p[3]) ?: return null
                val start = uint64(p[4]) ?: return null
                val end = uint64(p[5]) ?: return null
                if (end < start || (6..11).any { integer(p[it]) == null }) return null
                return Packet.CalibrationV2(p[2], epoch)
            }
            p[0] == "T" && p.size == 21 && p[1] == "3" -> {
                if (!boot(p[2])) return null
                val epoch = uint32(p[3]) ?: return null
                val envelopeId = uint64(p[4]) ?: return null
                val firstRaw = uint64(p[5]) ?: return null
                val lastRaw = uint64(p[6]) ?: return null
                val startUs = uint64(p[7]) ?: return null
                val endUs = uint64(p[8]) ?: return null
                val samples = uint32(p[9]) ?: return null
                val missed = uint32(p[10]) ?: return null
                val maxGapUs = uint32(p[11]) ?: return null
                val maxSkewUs = uint32(p[12]) ?: return null
                val firstRmsEnvelope = uint64(p[13]) ?: return null
                val rmsStartUs = uint64(p[14]) ?: return null
                val rmsEndUs = uint64(p[15]) ?: return null
                val rmsWindows = uint32(p[16]) ?: return null
                val frameSequence = uint32(p[17]) ?: return null
                val valid = when (p[18]) { "0" -> false; "1" -> true; else -> return null }
                fun percentage(value: String): Double? = if (value == "-") null else
                    integer(value)?.takeIf { it <= 0xffffffffL }?.div(100.0)
                val target = percentage(p[19])
                val watch = percentage(p[20])
                if ((p[19] != "-" && target == null) || (p[20] != "-" && watch == null) ||
                    lastRaw < firstRaw || endUs < startUs || rmsEndUs < rmsStartUs ||
                    firstRmsEnvelope > envelopeId || rmsWindows > frameSequence + 1) return null
                Packet.Timing(p[2], epoch, envelopeId, firstRaw, lastRaw, samples, missed,
                    maxGapUs, maxSkewUs, valid, target, watch)
            }
            p[0] == "R" && p.size == 14 && p[1] == "1" -> {
                if (!boot(p[2])) return null
                val id = uint64(p[3]) ?: return null
                val epoch = uint32(p[4]) ?: return null
                val stage = uint32(p[5]) ?: return null
                val sequence = uint64(p[6]) ?: return null
                val aStart = uint64(p[7]) ?: return null
                val aEnd = uint64(p[8]) ?: return null
                val bStart = uint64(p[9]) ?: return null
                val bEnd = uint64(p[10]) ?: return null
                val adc0 = integer(p[11])?.takeIf { it in 0L..4095L }?.toInt() ?: return null
                val adc1 = integer(p[12])?.takeIf { it in 0L..4095L }?.toInt() ?: return null
                val flags = integer(p[13])?.takeIf { it in 0L..31L }?.toInt() ?: return null
                if (aEnd < aStart || bEnd < bStart || flags and 1 == 0 && adc1 != 0) return null
                Packet.RawSample(p[2], id, epoch, stage, sequence, aStart, aEnd,
                    bStart, bEnd, adc0, adc1, flags)
            }
            p[0] == "CALRESULT" && p.size == 7 && p[1] == "1" -> {
                if (!boot(p[2])) return null
                val epoch = uint32(p[3]) ?: return null
                val completed = uint32(p[4]) ?: return null
                val valid = uint32(p[5]) ?: return null
                if (uint32(p[6]) == null) return null
                // Completion alone is not acceptance: only a complete C can establish validity.
                if (completed != 1L || valid != 1L) Packet.CalibrationInvalid(p[2], epoch, "calibration_result") else null
            }
            p[0] in listOf("BLEGAP", "SPPGAP") && p.size == 6 && p[1] == "1" -> {
                if (!boot(p[2])) return null
                val epoch = uint32(p[3]) ?: return null
                if (uint32(p[4]) == null || uint32(p[5]) == null) return null
                Packet.CalibrationInvalid(p[2], epoch, "transport_gap")
            }
            p[0] == "DATAQUALITY" && p.size == 7 && p[1] == "1" -> {
                if (!boot(p[2])) return null
                val epoch = uint32(p[3]) ?: return null
                val reason = uint32(p[4]) ?: return null
                if (uint32(p[5]) == null || uint64(p[6]) == null) return null
                // Recovery clears diagnostics, not the requirement for a new valid C.
                if (reason != 0L) Packet.CalibrationInvalid(p[2], epoch, "data_quality_$reason") else null
            }
            p[0] == "BLEACK" && p.size == 4 && p[1] == "1" -> {
                if (!FirmwareContract.acceptsSingleCommand(p[2]) || p[3] !in listOf("ok", "invalid", "not_subscribed")) return null
                Packet.CommandAck(p[2], p[3])
            }
            p[0] == "MENU" && p.size >= 3 && p[1] == "sel" -> {
                integer(p[2])?.takeIf { it <= Int.MAX_VALUE }?.let { Packet.Board("menu", it.toInt(), null) }
            }
            p[0] == "CONN" && p.size >= 4 && p[1] == "sel" -> {
                val sel = integer(p[2])?.takeIf { it <= Int.MAX_VALUE } ?: return null
                val active = integer(p[3])?.takeIf { it <= Int.MAX_VALUE } ?: return null
                Packet.Board("conn", sel.toInt(), active.toInt())
            }
            p[0] == "CAL" && p.size == 7 -> {
                val values = p.drop(1).map { integer(it) ?: return null }
                Packet.Calibration(values)
            }
            p[0] == "CALFAIL" && p.size == 2 -> integer(p[1])?.takeIf { it <= Int.MAX_VALUE }?.let { Packet.CalibrationFailed(it.toInt()) }
            p[0] == "F" && p.size == 8 -> {
                val timestamp = ts() ?: return null
                if ((4..6).any { p[it] != "-" && integer(p[it]) == null }) return null
                Packet.Muscle(Frame(timestamp, p[2], p[3], number(4), number(5), number(6)?.div(100), p[7]))
            }
            p[0] == "E" && p.size == 6 -> {
                val timestamp = ts() ?: return null
                if (p[3] !in listOf("ok", "off") || listOf(2, 4, 5).any { p[it] != "-" && integer(p[it]) == null }) return null
                val low = integer(p[4]); val high = integer(p[5]); val bpm = integer(p[2])
                if ((low != null && low !in 0..159) || (high != null && high !in 0..159) ||
                    (low != null && high != null && low > high) || (bpm != null && bpm > Int.MAX_VALUE)) return null
                Packet.Ecg(timestamp, bpm?.toInt(), p[3] == "ok", low?.toInt(), high?.toInt())
            }
            else -> null
        }
    }
}

/** Bounded ASCII framing; never treat the tail of an overlong line as a new packet. */
class LineFramer {
    private val buffer = ByteArrayOutputStream()
    private var discard = false
    var dropped = 0; private set
    fun feed(bytes: ByteArray): List<String> {
        val lines = mutableListOf<String>()
        for (byte in bytes) {
            val b = byte.toInt() and 255
            if (b == 10) {
                if (!discard && buffer.size() > 0) lines += buffer.toString("US-ASCII").trimEnd('\r')
                buffer.reset(); discard = false
            } else if (!discard) {
                if (b > 127 || buffer.size() >= 4096) { dropped++; discard = true; buffer.reset() }
                else buffer.write(b)
            }
        }
        return lines
    }
}

class TimestampGate {
    private var previous: Long? = null
    /** Reject duplicate/out-of-order frames; allow uint32 rollover. */
    fun accept(timestamp: Long): Boolean {
        val prior = previous
        if (prior != null) {
            val delta = (timestamp - prior) and 0xffffffffL
            if (delta == 0L || delta >= 0x80000000L) return false
        }
        previous = timestamp
        return true
    }
    fun reset() { previous = null }
}

fun frameUsable(frame: Frame?, fresh: Boolean, calibrated: Boolean): Boolean =
    fresh && calibrated && frame != null && frame.quality == "ok" &&
        frame.status in setOf("rest", "obs", "high", "recov") && frame.target != null && frame.watch != null

fun guidance(frame: Frame?, fresh: Boolean, calibrated: Boolean): String = when {
    !fresh -> "等待新鲜数据；不使用断线前数值给出建议。"
    !calibrated -> "尚未收到本次参考校准结果，请先核对设备。"
    !frameUsable(frame, fresh, calibrated) -> "当前信号条件不满足，先检查电极与连接，暂不评价发力。"
    frame!!.status == "high" || frame.event == "watch_high" -> "设备提示观察通道相对升高。可先降低负荷、放慢动作，并核对姿势与贴片；不能仅凭比值判定代偿。"
    frame.status == "rest" -> "当前为静息阶段，不对肌肉相对活动作出训练评价。"
    else -> "继续保持当前动作节奏，结合主观感受观察两通道趋势；出现疼痛或不适应停止。"
}
