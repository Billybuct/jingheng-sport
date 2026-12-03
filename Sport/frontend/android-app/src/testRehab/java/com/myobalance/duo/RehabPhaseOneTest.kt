package com.myobalance.duo
import org.junit.Assert.*
import org.junit.Test

class RehabPhaseOneTest {
    private fun report()=RehabReport("id",demoPatients.first().id,RehabMode.BILATERAL_BICEPS,RehabPlan(demoPatients.first().id),1,5,null,null,emptyList(),emptyList())
    @Test fun demoIsNeverValid(){assertFalse(report().valid);assertTrue(report().needsReview);assertFalse(report().eligibleForTrend())}
    @Test fun demoRemainsExcludedEvenWithLongDuration(){assertFalse(report().copy(seconds=7200).eligibleForTrend())}
    @Test fun metricsAreNotInvented(){assertNull(report().symmetry);assertNull(report().coContraction)}
    @Test fun missingPainAndZeroAreDistinct(){assertNull(report().painBefore);assertEquals(0,report().copy(painBefore=0).painBefore)}
    @Test fun cannotStartFromReferenceWait(){val p=RehabPlan(demoPatients.first().id);val f=RehabRules.begin("id",p,RehabMode.RIGHT_PAIR,null).copy(step=2,calibration=RehabCalibration.REFERENCE_WAIT);assertEquals(f,RehabRules.start(f))}
    @Test fun endedUnsavedSessionRemainsIntactInRules(){val f=RehabRules.end(RehabRules.begin("id",RehabPlan(demoPatients.first().id),RehabMode.RIGHT_PAIR,null));assertEquals(4,f.step);assertNull(RehabRules.report(f,null,1));assertEquals("id",f.id)}
    @Test fun planApprovalIsRequired(){assertThrows(IllegalArgumentException::class.java){RehabRules.begin("id",RehabPlan(demoPatients.first().id).copy(approved=false),RehabMode.LEFT_PAIR,null)}}
    @Test fun templatesRemainSevenStagesTwelveMinutes(){assertEquals(7,rehabTemplate.size);assertEquals(listOf(1,2,3,1,3,1,1),rehabTemplate.map{it.minutes})}
}
