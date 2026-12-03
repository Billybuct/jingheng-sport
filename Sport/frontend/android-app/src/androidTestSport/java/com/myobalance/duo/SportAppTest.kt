package com.myobalance.duo

import androidx.compose.ui.test.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class SportAppTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var model:SportModel
    @Before fun setup(){ui.runOnUiThread{data=TestStore();model=data.model(SportModel::class.java)}}
    @After fun cleanup(){ui.runOnUiThread{data.close()}}
    private fun launch(){ui.setContent{ProductApp(data.model(DeviceModel::class.java),{},{},model)}}
    private fun click(text:String){val node=ui.onNodeWithText(text);runCatching{node.performScrollTo()};node.assertIsDisplayed().performClick()}
    private fun profile(){model.profile("测试训练者","新手","建立训练习惯","居家")}
    private fun dose()=SportDose(model.catalog.first{it.area=="核心"},sets=1,reps=8,rest=0)
    private fun createReport():SportReport{profile();model.put(dose());assertTrue(model.begin());model.advance();assertTrue(model.log("8","0"));model.advance();return model.save("稳定")!!}
    @Test fun latestWebCatalogAndTeachingAreComplete(){
        assertEquals(72,model.catalog.size);assertEquals(setOf("肩部","胸部","背部","手臂","核心","臀部","腿部","小腿"),model.catalog.map{it.area}.toSet())
        assertEquals(72,model.catalog.map{it.id}.distinct().size);assertEquals(72,model.content.guides.size);assertEquals(72,model.content.poses.size);assertEquals(37,model.content.videos.size)
        assertEquals(12,model.catalog.count{it.emgSupport=="unavailable"});assertTrue(model.catalog.none{it.signalReviewed})
        model.content.guides.forEach{(id,g)->assertTrue("$id steps",g.steps.isNotEmpty());assertTrue("$id errors",g.errors.isNotEmpty());assertFalse(g.setup.contains("参考前面"))}
    }
    @Test fun onboardingAndNativeHome(){launch();ui.snapshot("sport-entry");click("进入个人训练");click("训练");click("完成个人建档");ui.onNodeWithText("昵称（不超过30字）").performTextInput("测试训练者");click("保存建档并进入今日");ui.onNodeWithText("今天练哪里").assertExists();ui.snapshot("sport-today")}
    @Test fun allEightAreasCanOpenOrdinaryMovement(){
        ui.runOnUiThread{profile()};launch();click("进入个人训练");click("训练");ui.onNodeWithText("核心").performScrollTo().performClick();ui.onNodeWithText("查看 死虫式").assertExists();click("查看 死虫式")
        ui.onNodeWithText("死虫式").assertExists();ui.onNodeWithText("动作步骤与准备",substring=true).assertExists();ui.snapshot("sport-movement")
        click("添加此动作");assertEquals(1,model.state.value.draft.size);assertEquals("核心",model.state.value.draft.single().movement.area)
    }
    @Test fun ordinaryTrainingNeverShowsSimulatedCalibration(){
        ui.runOnUiThread{profile();model.put(dose())};launch();click("进入个人训练");click("训练");click("进入今日训练单");ui.snapshot("sport-basket");click("确认训练单，开始")
        assertEquals(SportPhase.WARMUP,model.state.value.flow!!.phase);ui.onNodeWithText("进入5秒静息演示").assertDoesNotExist();ui.onNodeWithText("模拟通道标签检查").assertDoesNotExist()
        click("进入正式组");ui.onNodeWithText("本组实际次数").performScrollTo().performTextInput("8");ui.onNodeWithText("外加负荷 kg").performScrollTo().performTextInput("0");ui.snapshot("sport-active")
        click("记录本组并继续");click("进入训练复盘");click("保存本机训练报告")
        ui.onAllNodesWithText("普通训练 · 无肌电数据",substring=true).onFirst().assertExists();ui.snapshot("sport-report")
        assertEquals("ordinary",model.state.value.reports.single().source);assertNull(model.state.value.flow)
    }
    @Test fun secondRoundCanStartWithoutRefreshing(){
        ui.runOnUiThread{createReport()};launch();click("进入个人训练");click("训练");ui.onNodeWithText("我的").performClick();click("成长与徽章");click("查看全部训练记录");click("查看训练报告");click("复用本次训练单");ui.onNodeWithText("替换草稿并编辑").performClick();click("确认训练单，开始");click("进入正式组")
        ui.onNodeWithText("本组实际次数").performScrollTo().performTextInput("6");ui.onNodeWithText("外加负荷 kg").performScrollTo().performTextInput("0");click("记录本组并继续");click("进入训练复盘");click("保存本机训练报告")
        assertEquals(2,model.state.value.reports.size);assertEquals(2,model.state.value.reports.map{it.id}.distinct().size);assertFalse(model.state.value.reports.first().completed);assertNull(model.state.value.flow)
    }
    @Test fun pendingInputAndSnapshotRestorePaused(){ui.runOnUiThread{
        profile();model.put(dose());model.begin();model.advance();model.input("7","3.5")
        val restored=data.model(SportModel::class.java,"restored").state.value.flow!!
        assertTrue(restored.paused);assertEquals(SportPhase.ACTIVE,restored.phase);assertEquals("7",restored.inputReps);assertEquals("3.5",restored.inputLoad);assertEquals(SportMode.ORDINARY,restored.currentMode)
    }}
    @Test fun unsavedSummaryCannotBeOverwritten(){ui.runOnUiThread{profile();model.put(dose());model.begin();val id=model.state.value.flow!!.id;model.end();assertFalse(model.begin());assertEquals(id,model.state.value.flow!!.id);model.discard();assertTrue(model.begin())}}
    @Test fun reportSaveIsIdempotentAndDoesNotEraseEditedDraft(){ui.runOnUiThread{profile();model.put(dose());model.begin();model.advance();model.log("8","0");model.put(SportDose(model.catalog.first{it.area=="臀部"}));model.advance();val r=model.save("稳定")!!;assertEquals(r.id,model.save("重复点击")!!.id);assertEquals(1,model.state.value.reports.size);assertEquals(2,model.state.value.draft.size)}}
    @Test fun coachReceiveIsPreviewNotAutomaticTraining(){ui.runOnUiThread{profile();model.put(dose(),true);assertFalse(model.assign());model.membership(true,true,false);assertTrue(model.assign());val a=model.state.value.assignments.single();assertTrue(model.receive(a.id));assertNull(model.state.value.flow);assertEquals("coach",model.state.value.draftOrigin.kind);assertTrue(model.begin());model.put(SportDose(model.catalog.last()),true);assertTrue(model.assign());assertEquals(1,model.state.value.flow!!.origin.version);assertEquals(1,model.state.value.flow!!.plan.size);assertEquals(2,model.state.value.assignments.last().version)}}
    @Test fun reportGrantDoesNotSilentlyShareHistoryAndRevocationIsImmediate(){ui.runOnUiThread{val r=createReport();assertNull(model.report(r.id,true));model.membership(true,true,true);assertNull(model.report(r.id,true));assertTrue(model.shareReport(r.id));assertNotNull(model.report(r.id,true));model.membership(false,false,false);assertNull(model.report(r.id,true));assertNotNull(model.report(r.id));model.membership(true,true,true);assertNull(model.report(r.id,true))}}
    @Test fun coachReportStaysInCoachWorkspace(){
        ui.runOnUiThread{val r=createReport();model.membership(true,true,true);model.shareReport(r.id)}
        launch();click("进入教练工作台");ui.onNodeWithText("复盘",useUnmergedTree=false).performClick();click("查看并复盘");ui.onNodeWithText("教练端 · 获授权报告").assertExists();ui.onNodeWithText("个人端 · 本人报告").assertDoesNotExist();ui.snapshot("sport-coach-report")
    }
    @Test fun gymDoesNotExposeMemberReports(){ui.runOnUiThread{createReport();model.membership(true,true,true)};launch();click("进入场馆工作台");ui.onNodeWithText("查看成员报告").assertDoesNotExist();ui.onNodeWithText("本组实际次数").assertDoesNotExist();ui.snapshot("sport-gym")}
    @Test fun templatesPreserveDoseOrderAndRunningSession(){ui.runOnUiThread{
        profile();model.put(dose());model.saveTemplate("核心A");model.begin();val f=model.state.value.flow!!;model.put(SportDose(model.catalog.last()));val t=model.state.value.templates.single();model.importPlan(t.plan,true);assertEquals(2,model.state.value.draft.size);assertEquals(f,model.state.value.flow);model.importPlan(t.plan,false);assertEquals(1,model.state.value.draft.size);assertEquals(f.id,model.state.value.flow!!.id)
    }}
    @Test fun nutritionDoesNotLogReferenceUntilExplicitAction(){ui.runOnUiThread{
        assertTrue(model.fuelSettings(FuelSettings(confirmed=true)));val c=model.content;val refs=FuelRules.reference(c.foods,c.mealTemplates.getValue("家庭做饭"),"家庭做饭","均衡",2170,FuelRules.today());assertTrue(model.state.value.fuel.entries.isEmpty());assertTrue(model.food(refs.first().copy(id="meal-one")));assertEquals(1,model.state.value.fuel.entries.size);model.favoriteMeal(FuelRules.today(),"早餐");assertTrue(model.reuseMeal(model.state.value.fuel.favorites.single().id,FuelRules.today()));assertEquals(2,model.state.value.fuel.entries.size)
    }}
    @Test fun fuelHistoryEditsDoNotChangeTodayOrOldTargets(){ui.runOnUiThread{
        model.fuelSettings(FuelSettings(confirmed=true));val today=FuelRules.today();val f=FoodEntry("past",model.content.foods.first(),100.0,"午餐","2026-10-20");model.food(f);model.fuelSettings(FuelSettings(weight=70.0,confirmed=true));assertEquals("2026-10-20",model.state.value.fuel.entries.single().date);assertTrue(model.state.value.fuel.targets.containsKey(today));assertFalse(model.state.value.fuel.targets.containsKey("2026-10-20"));model.fuelSettings(FuelSettings(special=true));assertEquals(0,FuelRules.target(model.state.value.fuel.settings));assertEquals(1,model.state.value.fuel.entries.size)
    }}
    @Test fun nutritionEntryUiWorks(){
        ui.runOnUiThread{profile()};launch();click("进入个人训练");click("训练");click("燃料计划");click("手动记录一份食物")
        ui.onNodeWithText("可食份量g（1—2000）").performTextClearance();ui.onNodeWithText("可食份量g（1—2000）").performTextInput("150");ui.onNodeWithText("保存记录").performClick()
        assertEquals(150.0,model.state.value.fuel.entries.single().grams,0.0);ui.snapshot("sport-fuel")
    }
    @Test fun circleModerationAndTemplateImportHaveRealLocalState(){ui.runOnUiThread{
        profile();model.put(dose());assertTrue(model.post("测试标题","训练体会","训练分享",true));val id=model.state.value.posts.single().id;assertFalse(model.comment(id,"未审核时不可回复"));model.moderate(id,true,"");assertTrue(model.comment(id,"交流"));assertEquals("审核中",model.state.value.posts.single().comments.single().status);model.social(id,like=true);assertTrue(model.state.value.posts.single().liked);model.post("修改标题","重新审核","训练分享",false,editingId=id);assertEquals("审核中",model.state.value.posts.single().status);assertEquals(1,model.state.value.posts.single().plan.size)
    }}
    @Test fun versionTwoRecordsMigrateWithoutClearingOrInventingMetrics(){ui.runOnUiThread{
        val r=createReport();val old=SportCodec.encode(model.state.value.copy(reports=listOf(r.copy(source="demo",movementModes=emptyMap()))))
        listOf("schema","mode","templates","fuel","posts","sharedReports").forEach{old.remove(it)}
        data.app.getSharedPreferences("sport_domain_v2",0).edit().putString("domain",old.toString()).commit()
        val restored=data.model(SportModel::class.java,"migration").state.value
        assertEquals(1,restored.reports.size);assertEquals("demo",restored.reports.single().source);assertEquals(SportMode.ORDINARY,restored.mode);assertTrue(restored.sharedReports.isEmpty())
    }}
    @Test fun corruptedStorageIsPreservedAndNeverOverwritten(){ui.runOnUiThread{
        val prefs=data.app.getSharedPreferences("sport_domain_v2",0);prefs.edit().putString("domain","invalid-json").commit();val broken=data.model(SportModel::class.java,"broken");assertFalse(broken.profile("A","新手","目标","居家"));assertEquals("invalid-json",prefs.getString("domain",null))
    }}
    @Test fun fullStateReloadPreservesTemplatesFuelAndCommunity(){ui.runOnUiThread{
        profile();model.put(dose());model.saveTemplate("模板");model.food(FoodEntry("food",model.content.foods.first(),100.0,"午餐",FuelRules.today()));model.post("帖子","内容","训练分享",true);val reloaded=data.model(SportModel::class.java,"reload").state.value;assertEquals(1,reloaded.templates.size);assertEquals(1,reloaded.fuel.entries.size);assertEquals(1,reloaded.posts.size)
    }}
    @Test fun discardingSessionReturnsToBasketWithoutMissingPage(){
        ui.runOnUiThread{profile();model.put(dose());model.begin()};launch();click("进入个人训练");click("训练");click("继续未结束训练");click("数据来源与记录说明");click("明确放弃未保存会话");ui.onNodeWithText("确认放弃").performClick();ui.onNodeWithText("今日训练单").assertExists();ui.onNodeWithText("内容不可访问").assertDoesNotExist();assertNull(model.state.value.flow);assertEquals(1,model.state.value.draft.size)
    }
    @Test fun movementFooterStaysVisibleWhileAllTeachingRemainsAvailable(){
        ui.runOnUiThread{profile()};launch();click("进入个人训练");click("训练");click("核心");click("查看 死虫式")
        ui.onNodeWithText("添加此动作").assertIsDisplayed()
        click("动作步骤与准备");ui.onNodeWithText("器械 / 环境准备",substring=true).assertExists()
        ui.onNodeWithText("添加此动作").assertIsDisplayed()
        click("常见错误与难度调整");ui.onNodeWithText("更容易：",substring=true).assertExists()
        ui.onNodeWithText("添加此动作").assertIsDisplayed()
        ui.snapshot("sport-movement-details")
    }
    @Test fun workoutPrimaryAndSourceVisibleWithoutScrolling(){
        ui.runOnUiThread{profile();model.put(dose());model.begin();model.advance()};launch();click("进入个人训练");click("训练");click("继续未结束训练")
        ui.onNodeWithText("普通训练 · 无肌电数据").assertIsDisplayed()
        ui.onNodeWithText("记录本组并继续").assertIsDisplayed().assertIsNotEnabled()
        ui.onNodeWithText("暂停当前训练").assertIsDisplayed()
        ui.snapshot("sport-workout-layout")
    }
    @Test fun navigationUsesAccessibleLabelsAndRoleBoundaries(){
        ui.runOnUiThread{profile()};launch();click("进入个人训练")
        ui.onNodeWithTag("nav-discover").assertIsSelected()
        ui.onNodeWithText("我的").performClick();ui.onAllNodesWithText("我的",useUnmergedTree=true).onFirst().assertExists()
        ui.onNodeWithText("Duo圈子").performClick();ui.onNodeWithText("Duo圈子").assertIsSelected()
        ui.onNodeWithContentDescription("发布训练分享").assertExists()
        ui.onNodeWithText("竞衡").assertExists()
    }
    private fun launchNarrowLargeFont(){
        ui.setContent{
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.3f)){
                Box(Modifier.width(320.dp).fillMaxHeight()){ProductApp(data.model(DeviceModel::class.java),{},{},model)}
            }
        }
    }
    @Test fun narrowLargeFontWorkoutStacksInputsAndKeepsActionVisible(){
        ui.runOnUiThread{profile();model.put(dose());model.begin();model.advance()};launchNarrowLargeFont()
        click("进入个人训练");click("训练");click("继续未结束训练")
        ui.onNodeWithText("记录本组并继续").assertIsDisplayed()
        ui.onNodeWithText("本组实际次数").performScrollTo().performTextInput("7")
        ui.onNodeWithText("外加负荷 kg").performScrollTo().performTextInput("0")
        ui.onNodeWithText("记录本组并继续").assertIsDisplayed().assertIsEnabled()
        ui.snapshot("sport-narrow-large-workout")
        click("记录本组并继续");assertEquals(7,model.state.value.flow!!.logs.single().reps)
    }
    @Test fun narrowLargeFontMovementCanEditDoseWithoutLosingFooter(){
        ui.runOnUiThread{profile()};launchNarrowLargeFont();click("进入个人训练");click("训练");click("核心");click("查看 死虫式")
        ui.onNodeWithText("添加此动作").assertIsDisplayed()
        ui.onNodeWithText("组数1—10").performScrollTo().performTextClearance()
        ui.onNodeWithText("组数1—10").performTextInput("3")
        ui.onNodeWithText("添加此动作").assertIsDisplayed()
        ui.snapshot("sport-narrow-large-detail")
        click("添加此动作");assertEquals(3,model.state.value.draft.single().sets)
    }
    @Test fun remoteCannotSendBeforeConnection(){launch();click("进入个人训练");click("训练");ui.onNodeWithText("我的").performClick();click("独立设备遥控");ui.onNodeWithText("心电").assertIsNotEnabled();ui.onNodeWithText("运动").assertIsNotEnabled()}
}
