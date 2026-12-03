package com.myobalance.duo

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Uses only an isolated test preference namespace. Never clears sport_domain_v2 or cloud credentials. */
@RunWith(AndroidJUnit4::class)
class SportEmgModelTest {
    private fun isolated(block:(Application,String,MutableList<ViewModelStore>)->Unit) {
        val app=ApplicationProvider.getApplicationContext<Application>()
        val name="sport_emg_test_${UUID.randomUUID()}"
        val stores=mutableListOf<ViewModelStore>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            try { block(app,name,stores) } finally {
                stores.forEach{it.clear()}
                check(name.startsWith("sport_emg_test_"));app.deleteSharedPreferences(name)
            }
        }
    }
    private fun model(app:Application,name:String,stores:MutableList<ViewModelStore>):SportModel {
        val result=SportModel(app,name)
        stores.add(ViewModelStore().apply { put("subject",result) })
        return result
    }
    private fun start(model:SportModel) {
        assertTrue(model.profile("采集测试","入门","塑形","居家"))
        assertTrue(model.importPlan(listOf(SportDose(model.catalog.first(),sets=2,reps=8,rest=0))))
        assertTrue(model.begin());model.advance()
        assertEquals(SportPhase.ACTIVE,model.state.value.flow!!.phase)
    }
    private fun sample(n:Long,time:Long)=DeviceSample(n,"test-connection",time,
        Frame(n,"obs","ok",10.0,20.0,2.0,"none"),"ble","1.5.0","0123456789abcdef",1,2,"adc",true,false)

    @Test fun packetsReachSavedReportAndSurviveModelReload() = isolated { app,name,stores ->
        val first=model(app,name,stores);start(first)
        first.captureEmg(sample(1,100));first.captureEmg(sample(2,300))
        first.pause();first.captureEmg(sample(3,500))
        assertEquals(2,first.state.value.flow!!.emg!!.observedFrames)
        first.resume();first.captureEmg(sample(4,2000))
        assertTrue(first.log("8","0"));first.end()
        val saved=first.save("isolated fixture")!!
        assertEquals(3,saved.emg!!.observedFrames)
        assertEquals(200L,saved.emg.durationMs)
        assertEquals("ordinary",saved.source)
        assertTrue(saved.emg.metrics.values.all { it.value==null && it.reason!=null })
        assertEquals(saved.id,first.save("repeat")!!.id)
        assertEquals(1,first.state.value.reports.size)
        stores.forEach{it.clear()};stores.clear()
        val restored=model(app,name,stores).state.value.reports.single()
        assertEquals(saved,restored)
        assertTrue(completionCaptureSummary(restored).contains("已观察 3 帧"))
    }
    @Test fun pendingCheckpointSurvivesRestartWithoutJoiningReceiptClocks() = isolated { app,name,stores ->
        val first=model(app,name,stores);start(first)
        first.captureEmg(sample(1,100));first.captureEmg(sample(2,300));first.pause()
        stores.forEach{it.clear()};stores.clear()
        val restored=model(app,name,stores)
        assertTrue(restored.state.value.flow!!.paused)
        assertEquals(2,restored.state.value.flow!!.emg!!.observedFrames)
        restored.resume();restored.captureEmg(sample(1,100))
        assertEquals(3,restored.state.value.flow!!.emg!!.observedFrames)
        assertEquals(200L,restored.state.value.flow!!.emg!!.durationMs)
    }
    @Test fun ordinaryTrainingWithoutDeviceStillSavesLegacyCompatibleReport() = isolated { app,name,stores ->
        val subject=model(app,name,stores);start(subject)
        assertTrue(subject.log("8","0"));subject.end()
        val saved=subject.save("no-device")!!
        assertNull(saved.emg);assertEquals("ordinary",saved.source)
    }
}
