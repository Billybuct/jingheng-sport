package com.myobalance.duo

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskJourneyTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var model:RehabModel
    private lateinit var portal:PortalModel
    @Before fun setup(){ui.runOnUiThread{data=TestStore();model=data.model(RehabModel::class.java);portal=data.model(PortalModel::class.java);model.settings(language="zh")}}
    @After fun close(){ui.runOnUiThread{data.close()}}
    private fun launch(){ui.setContent{ProductApp(data.model(DeviceModel::class.java),{},{},model,portal)}}
    private fun click(tag:String){val n=ui.onNodeWithTag(tag);if(runCatching{n.assertIsDisplayed()}.isFailure)n.performScrollTo();n.performClick()}
    private fun prepare(){
        ui.runOnUiThread{assertTrue(model.begin(demoPatients.first().id,RehabMode.LEFT_PAIR,null));model.confirm();model.check(true);model.rest()}
        ui.waitUntil(9000){model.state.value.flow?.calibration==RehabCalibration.REFERENCE_WAIT}
        ui.runOnUiThread{model.reference()};ui.waitUntil(8000){model.state.value.flow?.calibration==RehabCalibration.READY}
        ui.runOnUiThread{model.start()};ui.waitUntil(4000){(model.state.value.flow?.seconds?:0)>0}
    }
    @Test fun leavingPausesAndNormalFinishNeedsConfirmationThenNewSessionResets(){
        prepare();val id=model.state.value.flow!!.id;ui.runOnUiThread{portal.demo(PortalRole.PATIENT)};launch();click("start-plan")
        ui.onNodeWithTag("demo-wave").assertDoesNotExist();ui.snapshot("task-training")
        click("header-back");assertFalse(model.state.value.flow!!.active);ui.onNodeWithText("离开训练页面？").assertExists();ui.onNodeWithText("确认").performClick();ui.onNodeWithTag("patient-home").assertExists()
        click("start-plan");assertEquals(id,model.state.value.flow!!.id);click("end-training");ui.onNodeWithText("结束本次训练？").assertExists();assertEquals(3,model.state.value.flow!!.step);ui.onNodeWithText("取消").performClick();assertEquals(3,model.state.value.flow!!.step)
        click("end-training");ui.onNodeWithText("结束并查看").performClick();ui.onNodeWithTag("training-step-4").assertExists();ui.snapshot("task-result-unsaved");assertTrue(model.state.value.reports.isEmpty())
        click("save-report");val r=model.state.value.reports.single();ui.onNodeWithTag("report-page").assertExists();ui.snapshot("task-result-saved");click("report-again");ui.onNodeWithText("继续演示").performClick()
        assertNotEquals(id,model.state.value.flow!!.id);assertEquals(0,model.state.value.flow!!.step);assertFalse(model.state.value.flow!!.checked);assertEquals(RehabCalibration.NONE,model.state.value.flow!!.calibration);assertEquals(r,model.state.value.reports.single());ui.snapshot("task-preparation")
    }
    @Test fun messagesShowApprovedGuidanceButNeverDrafts(){
        ui.runOnUiThread{portal.demo(PortalRole.DOCTOR);portal.selectPatient(demoPatients.first().id);portal.saveAdvice("QA-DRAFT-NOT-FOR-PATIENT",false);portal.saveAdvice("QA-APPROVED-FEEDBACK",true);portal.demo(PortalRole.PATIENT)}
        launch();click("tab-messages");ui.onNodeWithText("QA-APPROVED-FEEDBACK").assertExists();ui.onNodeWithText("QA-DRAFT-NOT-FOR-PATIENT").assertDoesNotExist();click("messages-refresh");ui.onNodeWithText("QA-APPROVED-FEEDBACK").assertExists();assertEquals(PortalRole.PATIENT,portal.state.value.session!!.user.role)
    }
    @Test fun reviewedDemoMessageOpensItsOwnRecord(){
        prepare();ui.runOnUiThread{model.end();val r=model.save(null)!!;assertTrue(model.review(r.patientId,r.id,"QA-REVIEW-LOCAL-DEMO"));portal.demo(PortalRole.PATIENT)}
        val r=model.state.value.reports.single();launch();click("tab-messages");click("message-report-${r.id}");ui.onNodeWithTag("report-page").assertExists();ui.onNodeWithText("QA-REVIEW-LOCAL-DEMO").assertExists();click("report-details");ui.onNodeWithText(r.id).assertExists();assertEquals(demoPatients.first().id,portal.state.value.session!!.user.id)
    }
    @Test fun narrowLargeFontKeepsFourTabsAndPreparationReachable(){
        ui.runOnUiThread{portal.demo(PortalRole.PATIENT);model.settings(elder=true,language="en")}
        ui.setContent{CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,1.5f)){Box(Modifier.width(320.dp)){ProductApp(data.model(DeviceModel::class.java),{},{},model,portal)}}}
        listOf("patient","task","messages","me").forEach{ui.onNodeWithTag("tab-$it").assertIsDisplayed()};click("start-plan");ui.onNodeWithText("Continue in demo").performClick();ui.onNodeWithTag("training-step-0").assertExists();click("confirm-plan");ui.onNodeWithTag("start-rest").performScrollTo().assertIsNotEnabled();ui.snapshot("task-narrow-elder")
    }
}
