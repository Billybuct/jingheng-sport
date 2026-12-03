package com.myobalance.duo

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WifiHistoryDecoderTest {
    private val boot="0123456789abcdef"
    private val timing="T,3,$boot,7,4,10,19,1000,2000,10,1,5000,600,1,1000,2000,1,4,1,1200,900"
    private val frame="F,2,obs,ok,12,9,75,"

    @Test fun streamRequiresContiguousStringCursorsAndDecodesTimingBeforeFrame() {
        val json=JSONObject().put("bootId",boot).put("rows",org.json.JSONArray()
            .put(JSONObject().put("id","20").put("line",timing))
            .put(JSONObject().put("id","21").put("line",frame)))
            .put("cursor","22").put("lost",false)
        val batch=WifiHistoryDecoder.stream(json,boot,20uL)
        assertEquals(22uL,batch.cursor)
        assertTrue(batch.packets[0] is Packet.Timing)
        assertTrue(batch.packets[1] is Packet.Muscle)
        assertFalse(batch.lost)
        assertThrows(IllegalArgumentException::class.java){WifiHistoryDecoder.stream(json,boot,19uL)}
    }

    @Test fun rawRowsRemainAdcCountsAndMustMatchCursorAndBoot() {
        val raw="R,1,$boot,30,7,2,44,100,101,102,103,2048,2050,1"
        val json=JSONObject().put("bootId",boot).put("next","31")
            .put("rows",org.json.JSONArray().put(raw)).put("cursor","31").put("lost",false)
        val batch=WifiHistoryDecoder.raw(json,boot,30uL)
        assertEquals(31uL,batch.cursor)
        assertEquals(2048,batch.samples.single().adc0)
        assertEquals(2050,batch.samples.single().adc1)
        assertThrows(IllegalArgumentException::class.java){WifiHistoryDecoder.raw(json,"fedcba9876543210",30uL)}
    }

    @Test fun expiredHistoryIsExplicitAndNeverSilentlyAdvanced() {
        val json=JSONObject().put("error","history_expired").put("bootId",boot)
            .put("oldest","100").put("dropped","80")
        assertEquals(WifiHistoryExpired(boot,100uL,80uL),WifiHistoryDecoder.expired(json,boot))
        json.put("dropped","0")
        assertThrows(IllegalArgumentException::class.java){WifiHistoryDecoder.expired(json,boot)}
    }
}
