package com.myobalance.duo

/** One accepted transport F packet, emitted before StateFlow can conflate display updates.
 * receivedAtMs uses Android's monotonic receipt clock, not the device's unspecified clock.
 * No field here implies raw ADC, RMS, microvolts, left/right or agonist/antagonist mapping.
 */
data class DeviceSample(
    val sequence: Long,
    val connectionId: String,
    val receivedAtMs: Long,
    val frame: Frame,
    val transport: String,
    val firmware: String? = null,
    val bootId: String? = null,
    val epoch: Long? = null,
    val channels: Int? = null,
    val source: String = "unknown",
    val calibrated: Boolean = false,
    val simulated: Boolean = false
)
