package com.myobalance.duo

/** Typed /state input; JSON and Android stay in the transport adapter. */
data class WifiSnapshot(
    val connected: Boolean? = null,
    val hasModernFields: Boolean = false,
    val mode: String? = null,
    val conn: String? = null,
    val firmware: String? = null,
    val bootId: String? = null,
    val epoch: Long? = null,
    val source: String? = null,
    val phase: Int? = null,
    val calibrationValid: Boolean? = null,
    val configuredChannels: Int? = null,
    val streamNext: ULong? = null,
    val rawNext: ULong? = null,
    val lastCalibrationV2: String = "",
    val lastFrame: String = "",
    val lastEcg: String = "",
)

class WifiSnapshotDecoder {
    private data class Context(val firmware: String?, val bootId: String?, val epoch: Long?, val source: String?,
        val mode: String?, val phase: Int?)
    private var previous: Context? = null
    private var lastF = ""
    private var lastE = ""
    private var lastC: String? = null

    fun decode(state: WifiSnapshot): List<Packet> {
        require(state.connected == true && state.mode in setOf("menu", "conn", "sport", "ecg")) { "不是受支持的设备状态" }
        val conn = FirmwareContract.radioIndex(state.conn ?: "")
        require(conn != null) { "设备连接方式无效" }
        val modern = state.hasModernFields || state.firmware?.startsWith("1.5") == true || state.bootId != null ||
            state.epoch != null || state.source != null || state.phase != null
        val packets = mutableListOf<Packet>()
        var calibrationLine: String? = null
        if (modern) {
            require(FirmwareContract.supportsModern(state.firmware) &&
                state.bootId?.matches(Regex("[0-9a-fA-F]{16}")) == true &&
                state.epoch != null && state.epoch in 0..0xffffffffL && state.source in setOf("adc", "demo")) {
                "设备 1.5 身份字段无效"
            }
            val phases = when (state.mode) { "menu" -> 0..0; "conn" -> 1..1; "sport" -> 2..6; else -> 7..7 }
            require(state.phase != null && state.phase in phases) { "设备页面与阶段不一致" }
            require(state.configuredChannels == null || state.configuredChannels in 1..2) { "设备通道数无效" }
            packets += Packet.Identity(state.firmware!!, state.bootId!!, state.configuredChannels)
            val calibration = (DuoProtocol.parse(state.lastCalibrationV2) as? Packet.CalibrationV2)
                ?.takeIf { state.calibrationValid == true && state.source == "adc" &&
                    it.bootId == state.bootId && it.epoch == state.epoch }
            packets += Packet.FirmwareStatus(state.firmware, state.bootId, state.epoch!!, state.source!!,
                calibration != null, state.phase)
            calibrationLine = state.lastCalibrationV2.takeIf { calibration != null }
            if (calibration != null && calibrationLine != lastC) packets += calibration
        }
        // C is an event, not a sample baseline: retain across page/phase changes, clear when no longer valid.
        // Keep the full line because CalibrationV2 only carries boot/epoch, not a new calibration's contents.
        lastC = calibrationLine
        val context = Context(state.firmware, state.bootId, state.epoch, state.source, state.mode, state.phase)
        // Firmware keeps cached lines across mode/epoch changes. First sight is only a baseline, never evidence of a new sample.
        if (context == previous) {
            if (state.mode == "sport" && (!modern || state.phase == 6) && state.lastFrame != lastF) {
                (DuoProtocol.parse(state.lastFrame) as? Packet.Muscle)?.let { packets += it }
            }
            if (state.mode == "ecg" && (!modern || state.phase == 7) && state.lastEcg != lastE) {
                (DuoProtocol.parse(state.lastEcg) as? Packet.Ecg)?.let { packets += it }
            }
        }
        previous = context
        lastF = state.lastFrame
        lastE = state.lastEcg
        packets += Packet.Board(state.mode!!, null, conn)
        return packets
    }
}
