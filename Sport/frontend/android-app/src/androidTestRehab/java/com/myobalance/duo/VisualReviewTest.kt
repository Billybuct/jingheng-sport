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
class VisualReviewTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var model:RehabModel
    private lateinit var portal:PortalModel
    @Before fun setup(){ui.runOnUiThread{data=TestStore();model=data.model(RehabModel::class.java);portal=data.model(PortalModel::class.java);model.settings(language="zh")}}
    @After fun cleanup(){ui.runOnUiThread{data.close()}}
    private fun launch(large:Boolean=false){ui.setContent{CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,if(large)1.5f else 1f)){ProductApp(data.model(DeviceModel::class.java),{},{},model,portal)}}}
    private fun click(tag:String){val n=ui.onNodeWithTag(tag);if(runCatching{n.assertIsDisplayed()}.isFailure)n.performScrollTo();n.performClick()}
    @Test fun loginPreviewAndConsent(){
        launch();PortalRole.entries.forEach{ui.onNodeWithTag("role-${it.name}").assertDoesNotExist()}
        ui.onNodeWithTag("login-submit").assertIsDisplayed().assertIsNotEnabled();ui.onNodeWithTag("demo-entry").assertIsDisplayed();ui.snapshot("visual-login")
        click("privacy-details");ui.onNodeWithText("仅连接你信任的机构服务；正式账号数据与本机演示分开。密码不在手机保存，退出后清除本机登录令牌。").assertExists();ui.onNodeWithText("知道了").performClick()
        ui.onNodeWithTag("username").performTextInput("visual-test");ui.onNodeWithTag("password").performTextInput("synthetic-only");ui.onNodeWithTag("login-submit").performScrollTo().assertIsNotEnabled();click("consent");ui.onNodeWithTag("login-submit").assertIsEnabled()
        assertNull(portal.state.value.session)
    }
    @Test fun homePreviewAndFourModes(){
        ui.runOnUiThread{portal.demo(PortalRole.PATIENT,demoPatients.first().id)};launch()
        ui.onNodeWithTag("start-plan").assertIsDisplayed();ui.snapshot("visual-home");click("tab-task");RehabMode.entries.forEach{ui.onNodeWithTag("mode-${it.name}").assertExists()}
        click("mode-RIGHT_PAIR");ui.onNodeWithTag("mode-RIGHT_PAIR").assertIsSelected();click("task-start");ui.onNodeWithText("继续演示").assertExists();assertNull(model.state.value.flow)
        ui.onNodeWithText("取消").performClick();click("tab-patient");click("my-profile");ui.onNodeWithTag("patient-home").assertDoesNotExist()
    }
    @Test fun elderEnglishControlsReachable(){
        ui.runOnUiThread{model.settings(elder=true,language="en");portal.demo(PortalRole.PATIENT,demoPatients.first().id)};launch(true)
        ui.onNodeWithTag("tab-trends").assertDoesNotExist();ui.onNodeWithTag("start-plan").performScrollTo().assertIsDisplayed();ui.snapshot("visual-elder-english")
        click("my-records");ui.onNodeWithTag("records-page").assertExists()
    }
    @Test fun roleAndExplicitDemoRemainSeparate(){
        launch();ui.onNodeWithTag("role-DOCTOR").assertDoesNotExist();click("demo-entry");click("role-DOCTOR");ui.onNodeWithTag("role-DOCTOR").assertIsSelected();assertNull(portal.state.value.session)
        click("role-PATIENT");click("demo-b");ui.onNodeWithTag("patient-home").assertExists();assertEquals(demoPatients.last().id,portal.state.value.session!!.user.id);assertTrue(portal.state.value.session!!.demo)
    }
}
