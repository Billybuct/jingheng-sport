package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class SportOrdinaryTest {
    private val preview=SportMovement("a","测试动作","肩部","中束","三角肌","斜方肌","哑铃",listOf("居家","健身房"),"基础控制","稳定控制",1,10,30,"test",emgSupport="preview")
    private val ordinary=preview.copy(id="b",name="普通动作",area="核心",emgSupport="unavailable")
    @Test fun defaultsToOrdinaryWarmupWithoutSourceOrCalibration(){val f=SportRules.begin("x",listOf(SportDose(preview)));assertEquals(SportPhase.WARMUP,f.phase);assertEquals(SportMode.ORDINARY,f.currentMode);assertEquals("",f.prepared)}
    @Test fun unsupportedDemoNormalizesEntirePlanToOrdinary(){val f=SportRules.begin("x",listOf(SportDose(ordinary)),mode=SportMode.DEMO);assertEquals(SportMode.ORDINARY,f.mode);assertEquals(SportPhase.WARMUP,f.phase)}
    @Test fun unknownCapabilityFailsClosed(){assertEquals(SportMode.ORDINARY,SportRules.modeFor(preview.copy(emgSupport="unexpected"),SportMode.DEMO))}
    @Test fun liveNeverEnabledByAContentFlag(){assertEquals(SportMode.ORDINARY,SportRules.modeFor(preview.copy(emgSupport="ready",signalReviewed=true),SportMode.LIVE))}
    @Test fun explicitPreviewStillUsesDemoPreparation(){assertEquals(SportPhase.SOURCE,SportRules.begin("x",listOf(SportDose(preview)),mode=SportMode.DEMO).phase)}
    @Test fun mixedPlanSkipsCalibrationOnUnsupportedAction(){var f=SportRules.begin("x",listOf(SportDose(ordinary),SportDose(preview)),mode=SportMode.DEMO);assertEquals(SportPhase.WARMUP,f.phase);f=SportRules.log(SportRules.advance(f),10,0.0);f=SportRules.advance(f);assertEquals(SportPhase.PLACEMENT,f.phase);assertEquals(SportMode.DEMO,f.currentMode);assertEquals(SportMode.ORDINARY,f.logs.single().mode)}
    @Test fun supportedToOrdinaryClearsAllPreparation(){var f=SportRules.begin("x",listOf(SportDose(preview),SportDose(ordinary)),mode=SportMode.DEMO).copy(phase=SportPhase.TRANSITION,prepared="old",checked=true);f=SportRules.advance(f);assertEquals(SportPhase.WARMUP,f.phase);assertFalse(f.checked);assertEquals("",f.prepared)}
    @Test fun staleCalibrationCannotSurviveOrdinaryRestore(){val f=SportRules.begin("x",listOf(SportDose(ordinary))).copy(phase=SportPhase.REFERENCE,prepared="stale",remaining=3);val restored=SportRules.background(f);assertTrue(restored.paused);assertEquals(SportPhase.WARMUP,restored.phase);assertEquals("",restored.prepared)}
    @Test fun ordinaryReportHasNoDemoMislabel(){var f=SportRules.begin("x",listOf(SportDose(ordinary)));f=SportRules.log(SportRules.advance(f),10,0.0);val r=SportRules.report(SportRules.advance(f),0,"稳定")!!;assertEquals("ordinary",r.source);assertEquals(SportMode.ORDINARY,r.modeFor("b"));assertEquals(SportMode.ORDINARY,r.logs.single().mode)}
    @Test fun mixedReportRecordsModePerAction(){val f=SportRules.begin("x",listOf(SportDose(ordinary),SportDose(preview)),mode=SportMode.DEMO).copy(phase=SportPhase.SUMMARY,logs=listOf(SportSetLog("b","普通动作",1,10,0.0,mode=SportMode.ORDINARY)));val r=SportRules.report(f,0,"")!!;assertEquals("mixed",r.source);assertEquals(SportMode.DEMO,r.modeFor("a"));assertEquals(SportMode.ORDINARY,r.modeFor("b"))}
    @Test fun inputsRestoreAndAreClearedOnlyAfterRecording(){val f=SportRules.input(SportRules.advance(SportRules.begin("x",listOf(SportDose(ordinary)))),"8","7.5");assertEquals("8",SportRules.background(f).inputReps);assertEquals("",SportRules.log(f,8,7.5).inputReps)}
    @Test fun pausedOrdinaryDoesNotTick(){val f=SportRules.pause(SportRules.begin("x",listOf(SportDose(ordinary))));assertEquals(f,SportRules.tick(f))}
    @Test fun reportsDoNotCountSkippedOrUnexecutedAsCompleted(){val f=SportRules.skip(SportRules.advance(SportRules.begin("x",listOf(SportDose(ordinary)))),"疲劳");assertFalse(SportRules.report(SportRules.advance(f),0,"")!!.completed)}
    @Test fun starterUsesSceneAndExperienceNotBmi(){val p=SportProfile("p","A","新手","力量训练","居家",15);val result=SportRules.starter(listOf(preview,preview.copy(id="c",difficulty="进阶控制"),preview.copy(id="d",scenes=listOf("健身房"))),p,"肩部");assertEquals(listOf("a"),result.map{it.movement.id});assertEquals(2,result.single().sets)}
    @Test fun rootAndRoleRoutesCannotCross(){assertTrue(SportNavigation.allowed("coach","coach/report/{id}"));assertFalse(SportNavigation.allowed("personal","coach/report/{id}"));assertFalse(SportNavigation.allowed("gym","report/{id}"));assertFalse(SportNavigation.allowed("coach","basket/{editor}","personal"));assertTrue(SportNavigation.allowed("coach","basket/{editor}","coach"))}
    @Test fun fuelRequiresConfirmation(){assertEquals(0,FuelRules.target(FuelSettings()));assertEquals(2170,FuelRules.target(FuelSettings(confirmed=true)))}
    @Test fun fuelGoalOffsetsMatchWeb(){val s=FuelSettings(confirmed=true);assertEquals(1970,FuelRules.target(s.copy(goal="减脂")));assertEquals(2320,FuelRules.target(s.copy(goal="增肌")))}
    @Test fun invalidOrSpecialDietDoesNotAutoRecommend(){listOf(FuelSettings(age=17,confirmed=true),FuelSettings(special=true,confirmed=true),FuelSettings(manual=900,confirmed=true),FuelSettings(weight=Double.NaN,confirmed=true)).forEach{assertEquals(0,FuelRules.target(it))}}
    @Test fun energyUses449AndDistributionDoesNotChangeTarget(){val f=Food("示例",10.0,20.0,5.0);assertEquals(165.0,f.kcal,0.0);val target=FuelRules.target(FuelSettings(confirmed=true));assertEquals(2170,target);assertEquals(listOf(.25,.55,.2),FuelRules.ratios("高碳"))}
    @Test fun foodsRejectInvalidMassAndMacros(){assertFalse(Food("坏数据",60.0,60.0,0.0).valid());assertFalse(Food("坏数据",Double.NaN,0.0,0.0).valid());assertFalse(FoodEntry("x",Food("米",2.0,25.0,1.0),0.0,"午餐",FuelRules.today()).valid())}
    @Test fun referenceNeverAutoLogsActualIntake(){val rows=FuelRules.reference(listOf(Food("饭",2.0,25.0,1.0)),listOf(MealPart("午餐",0,200.0)),"家庭做饭","均衡",2000,FuelRules.today());assertTrue(rows.all{it.id.startsWith("ref-")});assertTrue(rows.all{it.grams%5==0.0});assertEquals(1,rows.size)}
}
