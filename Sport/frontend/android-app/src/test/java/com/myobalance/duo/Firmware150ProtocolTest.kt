package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

/** Protocol-definition fixtures, not real device or human measurements. */
class Firmware150ProtocolTest {
    private val boot = "0123456789abcdef"
    private val identity = "DEVICE,1,AA:BB:CC:DD:EE:FF,DuoSport-EEFF,ESP-32E/WROOM,1.5.0-sport-compat-oled,4194304,0,$boot,2"

    @Test fun firmwareControlContractIsVersionBoundedAndAsciiOnly() {
        for (version in listOf("1.5.0", "1.5.27-sport-compat-oled", "1.5.0+build.1")) {
            assertTrue(version, FirmwareContract.supports150(version))
            assertTrue(version, FirmwareContract.supportsModern(version))
            assertEquals("i", FirmwareContract.menuCommand(version))
        }
        for(version in listOf("1.2.1","1.2.9-s3")) {
            assertTrue(version,FirmwareContract.supportsS3(version))
            assertFalse(version,FirmwareContract.supports150(version))
            assertTrue(version,FirmwareContract.supportsModern(version))
            assertEquals("i",FirmwareContract.menuCommand(version))
        }
        for (version in listOf(null, "", "1.4.3", "1.6.0", "2.5.0", "1.50.0", "1.5", "1.5.0junk", "1.5.0-")) {
            assertFalse(version, FirmwareContract.supports150(version))
            assertNull(FirmwareContract.menuCommand(version))
        }
        for (name in listOf("DuoSport", "DuoSport-A1B2")) assertTrue(FirmwareContract.isDuoName(name))
        for (name in listOf("DuoSport-", "Other-DuoSport", "DuoSportish", "duosport")) assertFalse(FirmwareContract.isDuoName(name))
        for ((radio, index) in mapOf("spp" to 0, "bt" to 0, "wifi" to 1, "ble" to 2)) assertEquals(index, FirmwareContract.radioIndex(radio))
        for (radio in listOf("", "bluetooth", "wifi ", "USB")) assertNull(FirmwareContract.radioIndex(radio))
        for (code in 0..127) {
            val value = code.toChar().toString()
            assertEquals("ASCII $code", code in 32..126 && code != 44, FirmwareContract.acceptsSingleCommand(value))
        }
        for (value in listOf("", "ii", ":menu", "é", "😀")) assertFalse(FirmwareContract.acceptsSingleCommand(value))
    }

    @Test fun bannerRetainsSimulationAndExposesFirmware() {
        val banner = DuoProtocol.parse("duo-sport-firmware 1.5.0-sport-compat-oled (experimental rules, not validated) build=Nov 18 2026 [SIMULATED]") as Packet.Banner
        assertTrue(banner.simulated)
        assertEquals("1.5.0-sport-compat-oled", banner.firmware)
        assertEquals(Packet.Banner(false), DuoProtocol.parse("duo-sport-firmware"))
        assertEquals(Packet.Banner(false, "1.4.3"), DuoProtocol.parse("duo-sport-firmware 1.4.3 build=old"))
    }

    @Test fun firmwareStatusPacketHasParentOwnedStateFields() {
        val packet = Packet.FirmwareStatus("1.5.0", boot, 7, "REAL", true, 6)
        assertEquals("1.5.0", packet.firmware)
        assertEquals(boot, packet.bootId)
        assertEquals(7L, packet.epoch)
        assertEquals("REAL", packet.source)
        assertTrue(packet.calibrationValid)
        assertEquals(6, packet.phase)
        assertNull(DuoProtocol.parse("STATUS,1,$boot,1,radio=wifi,phase=6,calValid=1"))
    }

    @Test fun calibrationV2RequiresCompleteUnsignedStructureWithoutRecomputingMetrics() {
        val c = "C,2,$boot,4294967295,9223372036854775808,18446744073709551615,0,0,0,0,0,0"
        assertEquals(Packet.CalibrationV2(boot, 4294967295L), DuoProtocol.parse(c))
        assertNotNull(DuoProtocol.parse("C,2,$boot,0,0,0,1,2,3,4,5,6"))
        for (line in listOf(c + ",7", c.substringBeforeLast(','), c.replace("C,2,", "C,1,"),
            c.replace(boot, "not-started"), c.replace("4294967295", "4294967296"),
            c.replace("9223372036854775808", "-1"), c.replace("18446744073709551615", "18446744073709551616"),
            "C,2,$boot,1,2,1,1,2,3,4,5,6")) assertNull(line, DuoProtocol.parse(line))
        for (index in 3..11) for (bad in listOf("", "NaN", "1.2", "+1", "-1", " 1")) {
            val fields = c.split(',').toMutableList(); fields[index] = bad
            assertNull("C field $index=$bad", DuoProtocol.parse(fields.joinToString(",")))
        }
    }

    @Test fun calibrationResultCanInvalidateButCannotReplaceC() {
        for ((completed, valid) in listOf(0 to 0, 0 to 1, 1 to 0, 2 to 1, 1 to 2)) {
            assertEquals(Packet.CalibrationInvalid(boot, 7, "calibration_result"),
                DuoProtocol.parse("CALRESULT,1,$boot,7,$completed,$valid,64"))
        }
        assertNull(DuoProtocol.parse("CALRESULT,1,$boot,7,1,1,0"))
        for (line in listOf("CALRESULT,2,$boot,7,0,0,64", "CALRESULT,1,bad,7,0,0,64",
            "CALRESULT,1,$boot,4294967296,0,0,64", "CALRESULT,1,$boot,7,0,0,NaN",
            "CALRESULT,1,$boot,7,0,0,64,extra", "CALRESULT,1,$boot,7,0,0")) assertNull(line, DuoProtocol.parse(line))
    }

    @Test fun radioGapsInvalidateWithBootAndEpoch() {
        for (tag in listOf("BLEGAP", "SPPGAP")) {
            assertEquals(Packet.CalibrationInvalid(boot, 9, "transport_gap"), DuoProtocol.parse("$tag,1,$boot,9,8,0"))
            assertEquals(Packet.CalibrationInvalid(boot, 0, "transport_gap"), DuoProtocol.parse("$tag,1,$boot,0,0,4294967295"))
            for (line in listOf("$tag,2,$boot,9,8,1", "$tag,1,bad,9,8,1", "$tag,1,$boot,4294967296,8,1",
                "$tag,1,$boot,9,-1,1", "$tag,1,$boot,9,8,4294967296", "$tag,1,$boot,9,8,1,x")) assertNull(line, DuoProtocol.parse(line))
        }
    }

    @Test fun qualityFaultInvalidatesButRecoveryCannotEstablishValidity() {
        assertEquals(Packet.CalibrationInvalid(boot, 11, "data_quality_5"), DuoProtocol.parse("DATAQUALITY,1,$boot,11,5,4294967295,18446744073709551615"))
        assertNull(DuoProtocol.parse("DATAQUALITY,1,$boot,11,0,1,9223372036854775808"))
        for (line in listOf("DATAQUALITY,2,$boot,11,5,1,0", "DATAQUALITY,1,bad,11,5,1,0",
            "DATAQUALITY,1,$boot,4294967296,5,1,0", "DATAQUALITY,1,$boot,11,-1,1,0",
            "DATAQUALITY,1,$boot,11,5,4294967296,0", "DATAQUALITY,1,$boot,11,5,1,18446744073709551616",
            "DATAQUALITY,1,$boot,11,5,1,0,extra", "DATAQUALITY,1,$boot,11,5,1")) assertNull(line, DuoProtocol.parse(line))
    }

    @Test fun bleAcknowledgementsOnlyAcceptSingleAsciiCommandAndKnownResults() {
        for (result in listOf("ok", "invalid", "not_subscribed")) {
            assertEquals(Packet.CommandAck("?", result), DuoProtocol.parse("BLEACK,1,?,$result"))
        }
        assertNotNull(DuoProtocol.parse("BLEACK,1,-,invalid"))
        for (line in listOf("BLEACK,2,?,ok", "BLEACK,1,?,unknown", "BLEACK,1,ii,ok", "BLEACK,1,,ok",
            "BLEACK,1,é,ok", "BLEACK,1,\n,ok", "BLEACK,1,?,ok,extra")) assertNull(line, DuoProtocol.parse(line))
    }

    @Test fun commandErrorsPreserveBoundedPrintableFirmwareReasonIncludingDetailCommas() {
        for (reason in listOf("restart_pending", "NVS_WRITE_FAILED,no_restart", "unknown_command_or_arguments,use_:help", "x".repeat(160))) {
            assertEquals(Packet.CommandError(reason), DuoProtocol.parse("CMDERR,$reason"))
        }
        for (reason in listOf("", "x".repeat(161), "bad\nline", "bad\rline", "bad\tline", "é", "\u001b[31m")) {
            assertNull(DuoProtocol.parse("CMDERR,$reason"))
        }
        assertNull(DuoProtocol.parse("CMDERR"))
    }

    @Test fun timingAndRawRowsAreStrictlyDecodedWhileUnknownDebugRowsStayIgnored() {
        val timing=DuoProtocol.parse("T,3,$boot,1,1,1,1,0,1000,1,0,0,0,1,0,1000,1,1,1,100,100") as Packet.Timing
        assertTrue(timing.valid)
        assertEquals(1L,timing.samples)
        assertEquals(1.0,timing.targetPct!!,0.0)
        val raw=DuoProtocol.parse("R,1,$boot,1,1,1,1,0,1,2,3,2048,2048,1") as Packet.RawSample
        assertEquals(1uL,raw.id)
        assertEquals(2048,raw.adc0)
        for (line in listOf("RD,1,$boot,1,1,1,0,2,2048,2048,1", "E2,1,72,ok,0,100")) {
            assertNull(line,DuoProtocol.parse(line))
        }
    }

    @Test fun legacyCalibrationFramesAndBoardSelectionAreUnchanged() {
        assertEquals(Packet.Calibration(listOf(1L, 2L, 3L, 4L, 5L, 6L)), DuoProtocol.parse("CAL,1,2,3,4,5,6"))
        assertEquals(Packet.CalibrationFailed(3), DuoProtocol.parse("CALFAIL,3"))
        assertEquals(Packet.Board("menu", 2), DuoProtocol.parse("MENU,sel,2"))
        assertEquals(Packet.Board("conn", 2, 1), DuoProtocol.parse("CONN,sel,2,1"))
        assertEquals(Packet.Ecg(1, 72, true, 0, 159), DuoProtocol.parse("E,1,72,ok,0,159"))
        assertEquals(Packet.Muscle(Frame(1, "obs", "ok", 45.0, 70.0, 1.56, "")), DuoProtocol.parse("F,1,obs,ok,45,70,156,"))
    }

    @Test fun fragmentedIdentityAndCommandLinesStillUseLfFraming() {
        val framer = LineFramer()
        assertTrue(framer.feed(identity.take(20).toByteArray()).isEmpty())
        val lines = framer.feed((identity.drop(20) + "\r\nBLEACK,1,?,ok\nCMDERR,restart_pending\n").toByteArray())
        assertEquals(listOf(Packet.Identity("1.5.0-sport-compat-oled", boot, 2), Packet.CommandAck("?", "ok"),
            Packet.CommandError("restart_pending")), lines.map { DuoProtocol.parse(it) })
    }

    @Test fun deviceIdentityRequiresExactStructure() {
        assertEquals(Packet.Identity("1.5.0-sport-compat-oled", boot, 2), DuoProtocol.parse(identity))
        val upperBoot = boot.uppercase()
        assertEquals(Packet.Identity("1.5.0-sport-compat-oled", upperBoot, 1),
            DuoProtocol.parse(identity.replace(boot, upperBoot).dropLast(1) + "1"))
        for (line in listOf(identity + ",extra", identity.substringBeforeLast(','),
            identity.replace("DEVICE,1,", "DEVICE,2,"), identity.replace("4194304", "-1"),
            identity.replace("AA:BB:CC:DD:EE:FF", "not-a-mac"), identity.replace("ESP-32E/WROOM", ""),
            identity.replace("DuoSport-EEFF", ""), identity.replace("1.5.0-sport-compat-oled", ""),
            identity.replace(boot, "bad"), identity.replace(boot, "0123456789abcdeg"), identity.dropLast(1) + "3")) {
            assertNull(line, DuoProtocol.parse(line))
        }
        for (channels in listOf("", "0", "3", "null", "-1", "+1", "01", " 1", "2 ")) {
            assertNull("DEVICE channels must remain exactly 1 or 2: '$channels'",
                DuoProtocol.parse(identity.dropLast(1) + channels))
        }
    }
}
