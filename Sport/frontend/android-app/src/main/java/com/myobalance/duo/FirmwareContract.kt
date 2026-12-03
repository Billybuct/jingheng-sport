package com.myobalance.duo

/** Transport/control compatibility only; not a claim about sampling or training algorithms. */
object FirmwareContract {
    private val firmware150 = Regex("1\\.5\\.[0-9]+(?:[-+][A-Za-z0-9][A-Za-z0-9.+-]*)?")
    private val firmwareS3 = Regex("1\\.2\\.[0-9]+(?:[-+][A-Za-z0-9][A-Za-z0-9.+-]*)?")

    fun supports150(firmware: String?): Boolean = firmware != null && firmware150.matches(firmware)
    fun supportsS3(firmware: String?): Boolean = firmware != null && firmwareS3.matches(firmware)
    fun supportsModern(firmware: String?): Boolean = supports150(firmware) || supportsS3(firmware)

    fun isDuoName(name: String): Boolean = name == "DuoSport" ||
        (name.startsWith("DuoSport-") && name.length > "DuoSport-".length)

    fun radioIndex(value: String): Int? = when (value) {
        "spp", "bt" -> 0
        "wifi" -> 1
        "ble" -> 2
        else -> null
    }

    fun menuCommand(firmware: String?): String? = if (supportsModern(firmware)) "i" else null

    fun acceptsSingleCommand(value: String): Boolean =
        value.length == 1 && value[0] in ' '..'~' && value[0] != ','
}
