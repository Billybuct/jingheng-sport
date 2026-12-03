package com.myobalance.duo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/** Requires the explicitly enabled, memory-only backend/api-service/fixture.mjs. */
@RunWith(AndroidJUnit4::class)
class PortalApiAppTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var portal:PortalModel
    private val secret get()=InstrumentationRegistry.getArguments().getString("qaPassword")?:error("Missing QA fixture password")
    @Before fun setup(){ui.runOnUiThread{data=TestStore();portal=data.model(PortalModel::class.java);portal.configure("http://10.0.2.2:18765")}}
    @After fun close(){ui.runOnUiThread{portal.logout();data.close()}}
    private fun login(name:String){ui.runOnUiThread{portal.login(name,secret)};ui.waitUntil(18000){!portal.state.value.busy};assertNull(portal.state.value.error);assertFalse(portal.state.value.session!!.demo)}
    @Test fun nativeLoginUsesServerIdentityAndRestoresEncryptedSession(){
        login("QA-PAT-A");assertEquals(PortalRole.PATIENT,portal.state.value.session!!.user.role)
        val prefs=data.app.getSharedPreferences("rehab_portal_v4",0);assertFalse(prefs.getString("token","")!!.contains(secret));assertNotNull(prefs.getString("iv",null))
        lateinit var restored:PortalModel;ui.runOnUiThread{restored=data.model(PortalModel::class.java,"restore")};ui.waitUntil(18000){!restored.state.value.busy};assertEquals("QA-PAT-A",restored.state.value.session!!.user.id)
        ui.runOnUiThread{portal.logout()};assertNull(portal.state.value.session);assertNull(prefs.getString("token",null))
    }
    @Test fun patientReadsOwnPlanAndActualReportCounts(){login("QA-PAT-A");ui.runOnUiThread{portal.selectPatient("QA-PAT-A")};ui.waitUntil(18000){!portal.state.value.busy};assertEquals("QA clinician instruction",portal.state.value.prescription!!.getJSONArray("timeline").getJSONObject(0).getString("instruction"));ui.runOnUiThread{portal.report("QA-REPORT")};ui.waitUntil(18000){!portal.state.value.busy};assertEquals(71,portal.state.value.report!!.getJSONObject("artifact").getInt("frame_count"));ui.runOnUiThread{portal.selectPatient("QA-PAT-B")};assertEquals("forbidden_patient",portal.state.value.error)}
    @Test fun doctorAndAdminHaveSeparateBackendAccess(){login("QA-DOC");ui.runOnUiThread{portal.patients()};ui.waitUntil(18000){!portal.state.value.busy};assertEquals(listOf("QA-PAT-A"),portal.state.value.patients.map{it.getString("id")});ui.runOnUiThread{portal.logout()};login("QA-ADM");ui.runOnUiThread{portal.admin("accounts")};ui.waitUntil(18000){!portal.state.value.busy};assertEquals(4,portal.state.value.adminItems.size);ui.runOnUiThread{portal.selectPatient("QA-PAT-A")};assertEquals("forbidden_patient",portal.state.value.error)}
    @Test fun loginScreenRoleChoiceCannotImpersonateDoctor(){
        val model=data.model(RehabModel::class.java);ui.runOnUiThread{model.settings(language="zh")};ui.setContent{ProductApp(data.model(DeviceModel::class.java),{},{},model,portal)}
        ui.onNodeWithTag("role-DOCTOR").assertDoesNotExist();ui.onNodeWithTag("username").performScrollTo().performTextInput("QA-PAT-A");ui.onNodeWithTag("password").performScrollTo().performTextInput(secret);ui.onNodeWithTag("consent").performScrollTo().performClick();ui.onNodeWithTag("login-submit").performScrollTo().performClick()
        ui.waitUntil(18000){portal.state.value.session!=null&&!portal.state.value.busy};ui.onNodeWithTag("patient-home").assertExists();ui.onNodeWithTag("doctor-home").assertDoesNotExist();ui.snapshot("rehab-vfour-online-patient")
    }
}
