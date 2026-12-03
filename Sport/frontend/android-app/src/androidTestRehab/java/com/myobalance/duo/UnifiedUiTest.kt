package com.myobalance.duo

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UnifiedUiTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var model:RehabModel
    private lateinit var portal:PortalModel
    @Before fun setup(){ui.runOnUiThread{data=TestStore();model=data.model(RehabModel::class.java);portal=data.model(PortalModel::class.java);model.settings(language="zh")}}
    @After fun close(){ui.runOnUiThread{data.close()}}
    private fun launch(large:Boolean=false){ui.setContent{CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,if(large)1.5f else 1f)){ProductApp(data.model(DeviceModel::class.java),{},{},model,portal)}}}
    private fun demo(role:PortalRole){ui.runOnUiThread{portal.demo(role)}}
    private fun click(tag:String){val n=ui.onNodeWithTag(tag);if(runCatching{n.assertIsDisplayed()}.isFailure)n.performScrollTo();n.performClick()}
    @Test fun allPatientTabsAndChoicesRemainReachable(){
        demo(PortalRole.PATIENT);launch()
        click("tab-task");ui.onNodeWithTag("task-page").assertExists();ui.onNodeWithTag("tab-task").assertIsSelected();ui.onNodeWithTag("tab-patient").assertIsNotSelected()
        click("tab-messages");ui.onNodeWithTag("messages-page").assertExists();ui.onNodeWithTag("tab-messages").assertIsSelected();ui.snapshot("task-messages")
        click("tab-me");click("language-zh");ui.onNodeWithTag("language-zh").assertIsSelected();ui.onNodeWithTag("language-en").assertIsNotSelected();ui.snapshot("unified-me")
        click("me-records");ui.onNodeWithTag("records-page").assertExists();ui.snapshot("unified-records");click("records-trends");ui.onNodeWithTag("trends-page").assertExists();click("trend-mode-left_biceps_triceps");ui.onNodeWithTag("trend-mode-left_biceps_triceps").assertIsSelected();ui.onNodeWithTag("trend-mode-bilateral_biceps").assertIsNotSelected();ui.snapshot("unified-trends")
        click("header-back");click("header-back");click("me-advice");ui.onNodeWithTag("advice-page").assertExists();ui.snapshot("unified-advice")
    }
    @Test fun doctorDetailsAndPlanKeepClinicianIdentity(){
        demo(PortalRole.DOCTOR);launch();ui.onNodeWithTag("doctor-home").assertExists();ui.snapshot("unified-doctor")
        click("select-REHAB-DEMO-A");click("patient-profile");ui.onNodeWithTag("profile-editor").assertExists();ui.snapshot("unified-profile")
        click("header-back");click("edit-plan");ui.onNodeWithTag("plan-editor").assertExists();ui.snapshot("unified-plan")
        ui.onNode(hasSetTextAction() and hasText("总时长（分钟）")).performTextReplacement("13");click("header-back")
        ui.onNodeWithText("放弃本次方案修改？").assertExists();ui.onNodeWithText("取消").performClick();ui.onNodeWithTag("plan-editor").assertExists()
        assertEquals(12,model.plan(demoPatients.first().id)!!.duration)
        assertEquals(PortalRole.DOCTOR,portal.state.value.session!!.user.role)
    }
    @Test fun administratorTabsDoNotImpersonatePatient(){
        demo(PortalRole.ADMIN);launch();ui.snapshot("unified-admin")
        listOf("admin-devices" to "devices","admin-tasks" to "tasks","admin-audit" to "audit","admin" to "accounts").forEach{(tab,page)->click("tab-$tab");ui.onNodeWithTag("admin-$page").assertExists();ui.onNodeWithTag("tab-$tab").assertIsSelected()}
        ui.onNodeWithTag("tab-patient").assertDoesNotExist();assertEquals(PortalRole.ADMIN,portal.state.value.session!!.user.role)
    }
    @Test fun largeEnglishLoginPrivacyStillReadable(){
        ui.runOnUiThread{model.settings(elder=true,language="en")};launch(true)
        click("privacy-details");ui.onNodeWithTag("privacy-dialog").assertIsDisplayed();ui.onNodeWithText("OK").assertIsDisplayed();ui.snapshot("unified-large-privacy","privacy-dialog");ui.onNodeWithText("OK").performClick()
        click("demo-entry");click("demo-a");ui.onNodeWithTag("start-plan").performScrollTo().assertIsDisplayed();ui.onNodeWithTag("tab-me").performClick();click("language-en");ui.onNodeWithTag("language-en").assertIsSelected()
    }
}
