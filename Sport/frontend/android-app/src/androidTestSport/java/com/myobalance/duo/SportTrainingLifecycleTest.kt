package com.myobalance.duo

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the binding used by ModernPreviewApp, with no cloud login or physical device. */
@RunWith(AndroidJUnit4::class)
class SportTrainingLifecycleTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var model:SportModel
    private lateinit var owner:Owner
    private val training=mutableStateOf(true)
    private val mounted=mutableStateOf(true)

    private class Owner:LifecycleOwner {
        val registry=LifecycleRegistry(this)
        override val lifecycle:Lifecycle get()=registry
    }

    @Before fun setup(){ui.runOnUiThread{
        data=TestStore();model=data.model(SportModel::class.java)
        owner=Owner().apply{registry.currentState=Lifecycle.State.RESUMED}
        assertTrue(model.profile("生命周期测试","入门","塑形","居家"))
        assertTrue(model.importPlan(listOf(SportDose(model.catalog.first(),sets=1,reps=8,rest=0))))
        assertTrue(model.begin());model.advance()
        assertEquals(SportPhase.ACTIVE,model.state.value.flow!!.phase)
    }}

    @After fun cleanup(){if(::data.isInitialized){
        // Dispose callbacks before deleting the isolated preference namespace.
        ui.runOnIdle{mounted.value=false}
        ui.runOnIdle{data.close()}
    }}

    private fun launch(){ui.setContent{
        CompositionLocalProvider(LocalLifecycleOwner provides owner){
            if(mounted.value)SportTrainingLifecycle(model,training.value)
        }
    };ui.waitForIdle()}

    private fun sample(n:Long,time:Long)=DeviceSample(n,"lifecycle-test",time,
        Frame(n,"obs","ok",10.0,20.0,2.0,"none"),"ble","1.5.0","0123456789abcdef",1,2,"adc",true,false)

    private fun seedCapture(){
        model.captureEmg(sample(1,100));model.captureEmg(sample(2,300))
        assertEquals(2,model.state.value.flow!!.emg!!.observedFrames)
        assertEquals(200L,model.state.value.flow!!.emg!!.durationMs)
    }

    private fun assertPausedCapture(){
        val before=model.state.value.flow!!
        assertTrue(before.paused)
        model.captureEmg(sample(3,500))
        assertEquals(before,model.state.value.flow)
        assertEquals(before,SportRules.tick(before))
        assertTrue(model.state.value.reports.isEmpty())
    }

    @Test fun stopPausesAndSeversCaptureWithoutResumeOnStart(){
        launch()
        ui.runOnIdle{
            seedCapture()
            owner.registry.currentState=Lifecycle.State.CREATED
            assertPausedCapture()
            owner.registry.currentState=Lifecycle.State.RESUMED
            assertPausedCapture()
            // The existing Continue action calls resume; lifecycle start itself must not.
            model.resume();model.captureEmg(sample(4,2000))
            assertEquals(3,model.state.value.flow!!.emg!!.observedFrames)
            assertEquals(200L,model.state.value.flow!!.emg!!.durationMs)
        }
    }

    @Test fun leavingTrainingPausesAndReentryDoesNotResume(){
        launch()
        ui.runOnIdle{seedCapture();training.value=false}
        ui.runOnIdle{assertPausedCapture();training.value=true}
        ui.runOnIdle{
            assertPausedCapture()
            model.resume();model.captureEmg(sample(4,2000))
            assertEquals(3,model.state.value.flow!!.emg!!.observedFrames)
            assertEquals(200L,model.state.value.flow!!.emg!!.durationMs)
        }
    }

    @Test fun savedFlowThenCompleteRouteAndStopNeverCreateAnotherReport(){
        launch()
        lateinit var saved:SportReport
        ui.runOnIdle{
            seedCapture();assertTrue(model.log("8","0"));model.end()
            saved=model.save("手工保存")!!
            assertNull(model.state.value.flow)
            training.value=false
        }
        ui.runOnIdle{
            owner.registry.currentState=Lifecycle.State.CREATED
            owner.registry.currentState=Lifecycle.State.RESUMED
            owner.registry.currentState=Lifecycle.State.CREATED
            assertNull(model.state.value.flow)
            assertEquals(listOf(saved),model.state.value.reports)
        }
    }
}
