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
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class RehabAppTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var model:RehabModel
    private lateinit var portal:PortalModel
    @Before fun setup(){ui.runOnUiThread{data=TestStore();model=data.model(RehabModel::class.java);portal=data.model(PortalModel::class.java);model.settings(language="zh")}}
    @After fun cleanup(){ui.runOnUiThread{data.close()}}
    private fun launch(large:Boolean=false){ui.setContent{
        if(large)CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,1.5f)){ProductApp(data.model(DeviceModel::class.java),{},{},model,portal)}
        else ProductApp(data.model(DeviceModel::class.java),{},{},model,portal)
    }}
    private fun demo(role:PortalRole=PortalRole.PATIENT,id:String=demoPatients.first().id){ui.runOnUiThread{portal.demo(role,id)}}
    private fun click(tag:String){val node=ui.onNodeWithTag(tag);if(runCatching{node.assertIsDisplayed()}.isFailure)node.performScrollTo();node.performClick()}
    @Test fun startupShowsLoginAndConsentIsRequired(){launch();ui.onNodeWithTag("login-page").assertExists();ui.onNodeWithTag("patient-home").assertDoesNotExist();ui.snapshot("rehab-vfour-login");click("username");ui.onNodeWithTag("username").performTextInput("test");ui.onNodeWithTag("password").performScrollTo().performTextInput("not-a-real-password");ui.onNodeWithTag("login-submit").performScrollTo().assertIsNotEnabled();click("consent");ui.onNodeWithTag("login-submit").assertIsEnabled()}
    @Test fun explicitDemoSelectsPatientB(){launch();click("demo-entry");ui.onNodeWithText("体验患者 B").assertExists();click("demo-b");ui.onNodeWithTag("patient-home").assertExists();assertEquals(demoPatients.last().id,portal.state.value.session!!.user.id);assertTrue(portal.state.value.session!!.demo)}
    @Test fun rehabHasFourComparisonModesNotSportBasket(){demo();launch();ui.onNodeWithTag("patient-home").assertExists();ui.snapshot("task-home");click("tab-task");RehabMode.entries.forEach{ui.onNodeWithTag("mode-${it.name}").assertExists()};ui.onNodeWithText("今日训练单").assertDoesNotExist();ui.snapshot("task-plan")}
    @Test fun doctorPlanDoesNotNavigateToPatient(){demo(PortalRole.DOCTOR);launch();click("select-REHAB-DEMO-B");click("edit-plan");ui.onNodeWithTag("plan-editor").assertExists();ui.onNodeWithText("总时长（分钟）").assertExists();assertEquals(PortalRole.DOCTOR,portal.state.value.session!!.user.role);ui.snapshot("rehab-vfour-doctor-plan")}
    @Test fun reportOwnershipIdempotencyAndDoctorRoute(){
        ui.runOnUiThread{assertTrue(model.begin(demoPatients.first().id,RehabMode.LEFT_PAIR,null));model.confirm();model.check(true);model.rest()}
        ui.waitUntil(9000){model.state.value.flow?.calibration==RehabCalibration.REFERENCE_WAIT}
        ui.runOnUiThread{model.reference()};ui.waitUntil(8000){model.state.value.flow?.calibration==RehabCalibration.READY}
        ui.runOnUiThread{model.start()};ui.waitUntil(4000){(model.state.value.flow?.seconds?:0)>0}
        ui.runOnUiThread{model.end();assertNotNull(model.save(null));assertNotNull(model.save(null));assertEquals(1,model.state.value.reports.size)}
        val report=model.state.value.reports.single();assertNull(model.find(demoPatients.last().id,report.id));assertNull(report.symmetry);assertNull(report.coContraction);assertFalse(report.valid);assertTrue(report.needsReview)
        val prefs=data.app.getSharedPreferences("rehab_domain_v2",0);val saved=JSONObject(prefs.getString("domain",null)!!)
        assertEquals(3,saved.getInt("schemaVersion"));val row=saved.getJSONArray("reports").getJSONObject(0);assertEquals("demo",row.getString("source"));assertFalse(row.getBoolean("valid"));assertTrue(row.getBoolean("needsReview"))
        ui.runOnUiThread{val restored=data.model(RehabModel::class.java,"report-restore");assertEquals("demo",restored.state.value.reports.single().source);assertFalse(restored.state.value.reports.single().eligibleForTrend())}
        demo(PortalRole.DOCTOR);launch();click("select-REHAB-DEMO-A");click("report-${report.id}");ui.onNodeWithTag("report-page").assertExists();assertEquals(PortalRole.DOCTOR,portal.state.value.session!!.user.role);ui.snapshot("rehab-vfour-report")
    }
    @Test fun corruptStorageIsNotOverwritten(){val prefs=data.app.getSharedPreferences("rehab_domain_v2",0);prefs.edit().putString("domain","broken-test-json").commit();ui.runOnUiThread{val other=data.model(RehabModel::class.java,"corrupt");assertFalse(other.publish(RehabPlan(demoPatients.first().id)));assertFalse(other.begin(demoPatients.first().id,RehabMode.LEFT_PAIR,null))};assertEquals("broken-test-json",prefs.getString("domain",null))}
    @Test fun processRestoreKeepsPatientSnapshotAndInvalidatesCalibration(){ui.runOnUiThread{model.begin(demoPatients.first().id,RehabMode.RIGHT_PAIR,2);model.confirm();model.check(true);model.rest();val restored=data.model(RehabModel::class.java,"restored").state.value.flow!!;assertEquals(1,restored.step);assertFalse(restored.checked);assertFalse(restored.active);assertEquals(RehabMode.RIGHT_PAIR,restored.mode);assertEquals(2,restored.painBefore)}}
    @Test fun remoteCannotSendBeforeConnection(){demo();launch();ui.onNodeWithTag("device-status").performClick();ui.onNodeWithTag("command-1").assertIsNotEnabled();ui.onNodeWithTag("command-3").assertIsNotEnabled();ui.onNodeWithTag("command-5").assertIsNotEnabled();ui.runOnUiThread{data.model(DeviceModel::class.java).notice("隔离测试：权限未授权")};ui.onNodeWithText("隔离测试：权限未授权").assertExists();ui.onNodeWithText("知道了").performClick();ui.onNodeWithText("隔离测试：权限未授权").assertDoesNotExist()}
    @Test fun endedUnsavedSessionCannotBeOverwritten(){ui.runOnUiThread{assertTrue(model.begin(demoPatients.first().id,RehabMode.RIGHT_PAIR,null));val id=model.state.value.flow!!.id;model.end();assertFalse(model.begin(demoPatients.first().id,RehabMode.LEFT_PAIR,null));assertEquals(id,model.state.value.flow!!.id);assertTrue(model.discard());assertNull(model.state.value.flow);assertTrue(model.begin(demoPatients.first().id,RehabMode.LEFT_PAIR,null))}}
    @Test fun legacySchemaMigratesWithOriginalBackup(){ui.runOnUiThread{model.begin(demoPatients.first().id,RehabMode.LEFT_PAIR,null)};val prefs=data.app.getSharedPreferences("rehab_domain_v2",0);val old=JSONObject(prefs.getString("domain",null)!!).apply{remove("schemaVersion")}.toString();prefs.edit().putString("domain",old).remove("domain_pre_v3").commit();ui.runOnUiThread{val migrated=data.model(RehabModel::class.java,"migration");assertTrue(migrated.publish(RehabPlan(demoPatients.first().id)))};assertEquals(old,prefs.getString("domain_pre_v3",null));assertEquals(3,JSONObject(prefs.getString("domain",null)!!).getInt("schemaVersion"))}
    @Test fun futureSchemaRefusesOverwrite(){val prefs=data.app.getSharedPreferences("rehab_domain_v2",0);val raw="{\"schemaVersion\":999}";prefs.edit().putString("domain",raw).commit();ui.runOnUiThread{assertFalse(data.model(RehabModel::class.java,"future").publish(RehabPlan(demoPatients.first().id)))};assertEquals(raw,prefs.getString("domain",null))}
    @Test fun englishElderModeKeepsFourStableTabsAndReachableContent(){demo();ui.runOnUiThread{model.settings(elder=true,language="en")};launch(true);listOf("patient","task","messages","me").forEach{ui.onNodeWithTag("tab-$it").assertExists()};ui.onNodeWithTag("start-plan").performScrollTo().assertIsDisplayed();ui.snapshot("task-elder-english");ui.onNodeWithTag("tab-me").performClick();click("language-en");click("legacy-entry");ui.onNodeWithTag("legacy-scope-page").assertExists();ui.runOnUiThread{val restored=data.model(RehabModel::class.java,"settings");assertTrue(restored.state.value.elder);assertEquals("en",restored.state.value.language)}}
    @Test fun languageSwitchKeepsNavigationAndMode(){demo();launch();ui.onNodeWithTag("tab-me").performClick();click("language-en");ui.onNodeWithTag("tab-task").performClick();ui.onNodeWithTag("mode-RIGHT_PAIR").performScrollTo().performClick();ui.onNodeWithTag("mode-RIGHT_PAIR").assertIsSelected()}
    @Test fun demoStartHasExplicitConsentAndPainRemainsUnknown(){demo();launch();click("start-plan");ui.onNodeWithText("继续演示").performClick();ui.onNodeWithTag("training-step-0").assertExists();assertNull(model.state.value.flow!!.painBefore);click("confirm-plan");ui.onNodeWithTag("start-rest").assertIsNotEnabled();ui.onNodeWithTag("placement-check").performScrollTo().performClick();ui.onNodeWithTag("start-rest").assertIsEnabled()}
    @Test fun logoutClearsRoleAndNavigation(){demo(PortalRole.DOCTOR);launch();click("select-REHAB-DEMO-B");click("logout");ui.onNodeWithText("确认").performClick();ui.onNodeWithTag("login-page").assertExists();ui.onNodeWithTag("doctor-patient").assertDoesNotExist();assertNull(portal.state.value.session)}
    @Test fun patientCannotBorrowOtherDemoPatientProfile(){demo();launch();ui.runOnUiThread{portal.selectPatient(demoPatients.last().id)};assertEquals("forbidden_patient",portal.state.value.error);assertNotEquals(demoPatients.last().id,portal.state.value.selectedPatient)}
    @Test fun administratorHasNoPatientNavigation(){demo(PortalRole.ADMIN);launch();ui.onNodeWithTag("admin-accounts").assertExists();ui.onNodeWithTag("tab-patient").assertDoesNotExist();ui.snapshot("rehab-vfour-admin")}
    @Test fun reportExportsArePrivateAndPreserveMissingValues(){
        val doc=ReportDoc("左右肱二头肌","SES-QA-001","2026/11/07 02:00","隔离测试",
            metrics=listOf(ReportMetric("训练时长","12:00"),ReportMetric("左右对称性","—"),ReportMetric("数据来源","隔离测试")),
            sections=listOf(ReportSection("数据质量",null,rows=listOf("数据来源" to "隔离测试，非患者资料","对称性" to "—","测试文本" to "=1+1")))
                +listOf(ReportSection("分页检查",null,lines=(1..55).map{"测试行 $it：中文报告分页检查，不代表真实训练数据。"})),
            disclaimer="本页由自动化测试生成，是合成内容，不是患者资料。")
        val csv=ReportExport.artifact(data.app,doc,"csv");val pdf=ReportExport.artifact(data.app,doc,"pdf")
        try{assertTrue(csv.readText().contains("\"'=1+1\""));assertTrue(csv.readText().contains("对称性\",\"—"));assertEquals("%PDF",pdf.inputStream().use{val head=ByteArray(4);assertEquals(4,it.read(head));String(head)});val uri=androidx.core.content.FileProvider.getUriForFile(data.app,"${data.app.packageName}.reports",pdf);assertEquals("content",uri.scheme)
            // Keep a clearly named synthetic QA copy for host-side PDF rendering.
            pdf.copyTo(java.io.File(data.app.cacheDir,"qa-export-synthetic.pdf"),overwrite=true)
        }finally{csv.delete();pdf.delete()}
    }
    @Test fun twoConsecutiveDemoSessionsSaveAndRestartWithoutRefresh(){demo();launch();repeat(2){
        click("start-plan");ui.onNodeWithText("继续演示").performClick();click("confirm-plan");click("placement-check");click("start-rest")
        ui.waitUntil(9000){model.state.value.flow?.calibration==RehabCalibration.REFERENCE_WAIT};click("start-reference")
        ui.waitUntil(8000){model.state.value.flow?.calibration==RehabCalibration.READY};click("begin-training")
        ui.waitUntil(4000){(model.state.value.flow?.seconds?:0)>0};click("stop-now");click("save-report");ui.onNodeWithTag("report-page").assertExists();click("report-home");ui.onNodeWithTag("patient-home").assertExists()
    };assertEquals(2,model.state.value.reports.size);assertNotEquals(model.state.value.reports[0].id,model.state.value.reports[1].id)}
}
