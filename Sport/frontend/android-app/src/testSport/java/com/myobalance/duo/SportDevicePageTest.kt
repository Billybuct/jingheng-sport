package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class SportDevicePageTest {
    @Test fun connectionFeedbackIncludesActualStatusTransportAndFailureReason() {
        val state=DeviceState(transport="WiFi 热点",message="设备热点暂未响应。")
        val failed=sportDeviceConnectionFeedback(state)
        assertTrue(failed.contains("设备未连接"))
        assertTrue(failed.contains(state.transport))
        assertTrue(failed.contains(state.message))
        val connected=sportDeviceConnectionFeedback(state.copy(connected=true,message="WiFi 已连接"))
        assertTrue(connected.contains("连接成功"))
        assertTrue(connected.contains("WiFi 已连接"))
    }
    @Test fun defaultDeviceHttpPortKeepsOriginalHost() {
        assertEquals("192.168.4.1",sportDeviceWifiEndpoint("192.168.4.1","80"))
    }
    @Test fun explicitDevicePortIsPreserved() {
        assertEquals("192.168.4.1:8080",sportDeviceWifiEndpoint("192.168.4.1","8080"))
    }
    @Test fun trimsOnlySurroundingFieldWhitespace() {
        assertEquals("192.168.4.1:8080",sportDeviceWifiEndpoint(" 192.168.4.1 "," 8080 "))
    }
    @Test fun rejectsMissingAndMalformedDeviceAddresses() {
        for(host in listOf("","192.168.4","256.168.4.1","192.168.-1.1","http://192.168.4.1","192.168.4.1/path","192.168.4.1:8080")) {
            assertNull(host,sportDeviceWifiEndpoint(host,"80"))
        }
    }
    @Test fun rejectsInvalidPortsBeforeConnecting() {
        for(port in listOf("","0","65536","-1","+80","abc","80/path")) {
            assertNull(port,sportDeviceWifiEndpoint("192.168.4.1",port))
        }
    }
    @Test fun acceptsPortBoundaries() {
        assertEquals("192.168.4.1:1",sportDeviceWifiEndpoint("192.168.4.1","1"))
        assertEquals("192.168.4.1:65535",sportDeviceWifiEndpoint("192.168.4.1","65535"))
    }
    @Test fun acquisitionFeedbackShowsRawCountsQualityAndExplicitGaps() {
        val raw=Packet.RawSample("0123456789abcdef",9uL,7,2,11uL,100uL,101uL,102uL,103uL,2048,4091,21)
        val timing=Packet.Timing("0123456789abcdef",7,4uL,1uL,10uL,10,2,9000,1200,false,null,null)
        val text=sportDeviceAcquisitionFeedback(DeviceState(connected=true,firmware="1.2.1",
            rawSamplesReceived=10,rawLast=raw,timing=timing,historyGaps=3))
        assertTrue(text.contains("原始样本 10 条"))
        assertTrue(text.contains("ADC0 2048"))
        assertTrue(text.contains("通道1接近量程端点"))
        assertTrue(text.contains("短窗口无效"))
        assertTrue(text.contains("3 条历史缺口"))
    }
}
