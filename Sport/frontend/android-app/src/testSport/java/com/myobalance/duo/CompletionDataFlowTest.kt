package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

/** Numeric fixtures test the contract, not a claim that F packets contain RMS/μV. */
class CompletionDataFlowTest {
    private val move=SportMovement("test-move","测试动作","上肢","推","目标肌","观察肌","自重",listOf("居家"),"基础","自然动作",2,8,0,"test")
    private fun report(emg:SportEmgReport?=null)=SportReport("test-report",listOf(SportDose(move)),SportOrigin(),0,61,
        listOf(SportSetLog(move.id,move.name,1,8,0.0,mode=SportMode.ORDINARY)),emptyList(),"",source="ordinary",emg=emg)
    private fun ready():SportEmgReport {
        val values=listOf(80.0,-10.0,5.0,-20.0,10.0,40.0,1200.0)
        return SportEmgReport(source="adc",transport="ble",configuredChannels=2,observedFrames=2,validFrames=2,durationMs=200,
            lastFrame=SportEmgFrame(Frame(123,"obs","ok",1.0,2.0,2.0,"none"),move.id,1,source="adc",calibrated=true),
            metrics=SportEmgContract.metricIds.zip(values).associate { (id,value)->id to SportEmgMetric(value,null) })
    }
    @Test fun legacyReportKeepsUnavailableValues() {
        assertEquals(listOf("—","—","待对比","—","—","—","—"),completionMetricHelp(report()).map{it.displayValue})
        assertEquals("当前报告暂无有效肌电分析数据。",completionCaptureSummary(report()))
    }
    @Test fun allSevenSavedValuesReachTheirOwnTiles() {
        val help=completionMetricHelp(report(ready()))
        assertEquals(listOf("80","-10","5","-20","10","40","1200"),help.map{it.displayValue})
        assertEquals(listOf("%","%","%","%","%","%","μV·s"),help.map{it.unit})
        assertTrue(help.all{it.sections.last().body.contains("已保存的分析值")})
        assertFalse(help.any{it.sections.last().body.contains("报告暂无")})
    }
    @Test fun invalidAndSimulatedResultsNeverBecomeDisplayedMeasurements() {
        listOf(ready().copy(source="demo"),ready().copy(configuredChannels=1),ready().copy(validFrames=0),
            ready().copy(lastFrame=ready().lastFrame!!.copy(calibrated=false)),ready().copy(truncated=true)).forEach { emg->
            assertEquals("—",completionMetricHelp(report(emg)).first().displayValue)
        }
        val invalid=ready().copy(metrics=ready().metrics+("ratio" to SportEmgMetric(Double.NaN,null)))
        assertEquals("—",completionMetricHelp(report(invalid)).first().displayValue)
    }
    @Test fun unavailableMetricShowsItsSpecificReasonInTheQuestionPanel() {
        val emg=ready().copy(metrics=ready().metrics+("iemg" to SportEmgMetric(null,"raw_emg_required")))
        val tile=completionMetricHelp(report(emg)).last()
        assertEquals("—",tile.displayValue)
        assertTrue(tile.sections.last().body.contains("明确时间单位"))
        assertFalse(tile.availability.isBlank())
    }
    @Test fun receiptObservationIsNotCalledMuscleActivationTime() {
        val text=completionCaptureSummary(report(ready().copy(transport="wifi_snapshot",gaps=1,interruptions=1)))
        assertTrue(text.contains("已观察 2 帧"));assertTrue(text.contains("接收观察 0.2 秒"))
        assertTrue(text.contains("可能漏帧"));assertTrue(text.contains("非原始波形"));assertTrue(text.contains("未证明 μV 标定"))
    }
    @Test fun everyReasonHasAnExplanation() {
        SportEmgContract.reasons.forEach{assertTrue(completionMissingReason(it).length>8)}
        assertTrue(completionMissingReason("future-reason").isNotBlank())
    }
    @Test fun reportRuleCopiesAcquisitionWithoutChangingManualTrainingSource() {
        var flow=SportRules.begin("test-flow",listOf(SportDose(move)),mode=SportMode.ORDINARY)
        flow=SportRules.advance(flow);flow=SportRules.log(flow,8,0.0)
        val emg=ready()
        val saved=SportRules.report(SportRules.end(flow.copy(emg=emg)),100L,"测试")!!
        assertEquals(emg,saved.emg);assertEquals("ordinary",saved.source)
        assertEquals(1,saved.logs.size);assertEquals(8,saved.logs.single().reps)
        assertEquals(2 to 50,completionSummary(saved.copy(seconds=61)).let{it.minutes to it.completion})
    }
    @Test fun savedMetricsNeedTransportAndAFrameInsideTheReportPlan() {
        val initial = ready()
        listOf(initial.copy(transport="none"),
            initial.copy(lastFrame=initial.lastFrame!!.copy(movementId="another-plan")),
            initial.copy(lastFrame=initial.lastFrame!!.copy(set=3))).forEach { invalid ->
            val tiles=completionMetricHelp(report(invalid))
            assertEquals(listOf("—","—","待对比","—","—","—","—"),tiles.map{it.displayValue})
            assertTrue(tiles.all { it.availability.contains("条件不足") })
        }
    }

    @Test fun presentingDoesNotModifyTheReportOrResults() {
        val input=report(ready());val original=input.copy(emg=input.emg!!.copy(metrics=input.emg.metrics.toMap()))
        completionMetricHelp(input);completionCaptureSummary(input)
        assertEquals(original,input)
    }
}
