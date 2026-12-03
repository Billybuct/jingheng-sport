package com.myobalance.duo
import org.junit.Assert.*
import org.junit.Test

class RehabDomainTest {
    private val plan=RehabPlan(demoPatients.first().id)
    private fun prepared():RehabFlow{var f=RehabRules.begin("rehab-test",plan,RehabMode.LEFT_PAIR,null);f=RehabRules.confirm(f);f=RehabRules.rest(RehabRules.check(f,true));repeat(5){f=RehabRules.tick(f)};f=RehabRules.reference(f);repeat(4){f=RehabRules.tick(f)};return RehabRules.start(f)}
    @Test fun fourModesKeepTheirOwnMetrics(){assertEquals(4,RehabMode.entries.size);assertEquals("左右对称性",RehabMode.BILATERAL_BICEPS.metric);assertEquals("共同收缩趋势",RehabMode.LEFT_PAIR.metric);assertNotEquals(RehabMode.LEFT_PAIR.ch2,RehabMode.BILATERAL_BICEPS.ch2)}
    @Test fun planStageSumMustEqualDuration(){assertTrue(plan.valid());assertEquals(12,plan.stages.sumOf{it.minutes});assertFalse(plan.copy(duration=11).valid())}
    @Test fun invalidPlanAndPainRejected(){assertThrows(IllegalArgumentException::class.java){RehabRules.begin("x",plan.copy(frequency=0),RehabMode.LEFT_PAIR,null)};assertThrows(IllegalArgumentException::class.java){RehabRules.begin("x",plan,RehabMode.LEFT_PAIR,11)}}
    @Test fun missingContentCannotPublish(){assertFalse(plan.copy(stages=plan.stages.map{it.copy(target="")}).valid());assertFalse(plan.copy(patientId="other").valid());assertFalse(plan.copy(totalSessions=0).valid())}
    @Test fun cannotBypassPlacementOrCalibration(){val f=RehabRules.confirm(RehabRules.begin("x",plan,RehabMode.LEFT_PAIR,null));assertEquals(f,RehabRules.rest(f));assertEquals(f,RehabRules.start(f));assertEquals(f,RehabRules.reference(f))}
    @Test fun referenceIsSeparateAfterRest(){var f=RehabRules.rest(RehabRules.check(RehabRules.confirm(RehabRules.begin("x",plan,RehabMode.LEFT_PAIR,null)),true));repeat(5){f=RehabRules.tick(f)};assertEquals(RehabCalibration.REFERENCE_WAIT,f.calibration);assertEquals(f,RehabRules.start(f));assertEquals(RehabCalibration.REFERENCE,RehabRules.reference(f).calibration)}
    @Test fun pauseDoesNotAccumulateTime(){val f=RehabRules.pause(RehabRules.tick(prepared()));assertEquals(f,RehabRules.tick(f));assertEquals(2,RehabRules.tick(RehabRules.resume(f)).seconds)}
    @Test fun stageTransitionUsesPrescribedMinutes(){var f=prepared();repeat(60){f=RehabRules.tick(f)};assertEquals(1,f.stageIndex);assertEquals(60,f.seconds);assertEquals(0,f.stageSeconds)}
    @Test fun skipNeverAddsFakeDuration(){val f=RehabRules.skipStage(RehabRules.tick(prepared()));assertEquals(1,f.seconds);assertEquals(listOf(0),f.skippedStages);assertEquals(1,f.stageIndex)}
    @Test fun emptyOrActiveReportsCannotSave(){assertNull(RehabRules.report(prepared(),null,0));assertNull(RehabRules.report(RehabRules.end(prepared()),null,0))}
    @Test fun reportDoesNotInventClinicalMetrics(){val r=RehabRules.report(RehabRules.end(RehabRules.tick(prepared())),null,123)!!;assertNull(r.painBefore);assertNull(r.painAfter);assertNull(r.symmetry);assertNull(r.coContraction);assertEquals("demo",r.source);assertTrue(RehabRules.canReview(plan.patientId,r));assertFalse(RehabRules.canReview(demoPatients.last().id,r))}
    @Test fun finishedAllStagesHasNoSkips(){var f=prepared();repeat(720){f=RehabRules.tick(f)};assertEquals(4,f.step);assertFalse(f.active);assertEquals(720,f.seconds);assertTrue(f.skippedStages.isEmpty())}
    @Test fun newPlanDoesNotMutateSessionSnapshot(){val f=prepared();val new=plan.copy(version=2,stages=plan.stages.map{it.copy(title="新标题")});assertEquals(1,f.plan.version);assertNotEquals(new.stages,f.plan.stages)}
}
