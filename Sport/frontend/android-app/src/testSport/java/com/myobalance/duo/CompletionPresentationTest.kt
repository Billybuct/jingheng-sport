package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class CompletionPresentationTest {
    @Test fun sevenMetricExplanationsHaveFixedMetadata() {
        val help = completionMetricHelp()
        assertEquals(listOf("ratio", "difference", "trend", "rms", "asymmetry", "coactivation", "iemg"), help.map { it.id })
        assertEquals(listOf("反应比值", "左右差值", "相对变化趋势", "RMS 相对变化", "左右不对称百分比", "共激活指数", "iEMG 累计肌电活动"), help.map { it.title })
        assertEquals(listOf("左右肌电反应对比", "左右肌电幅度差", "同条件下的变化", "较本次初始的变化", "左右差异占比", "两路肌肉的共同活动", "本次累计肌肉使用量"), help.map { it.subtitle })
        assertEquals(listOf("", "%", "", "%", "%", "%", "μV·s"), help.map { it.unit })
    }

    @Test fun eachMetricKeepsOnlyTheTwoRequestedExplanationSections() {
        completionMetricHelp().forEach { metric ->
            assertEquals(listOf("这项指标看什么", "为什么要看它"), metric.sections.map { it.heading })
            metric.sections.forEach { section ->
                assertTrue("${metric.id}/${section.heading}: ${section.body.length}", section.body.length in 35..85)
            }
        }
    }

    @Test fun explanationsKeepTheRequestedInterpretationBoundaries() {
        val help = completionMetricHelp().associate { it.id to it.sections.joinToString("\n") { section -> section.body } }
        fun includes(id: String, vararg fragments: String) {
            fragments.forEach { assertTrue("$id must explain $it", help.getValue(id).contains(it)) }
        }
        includes("ratio", "不是肌力", "达标线")
        includes("difference", "左侧较高为正", "右侧较高为负", "好坏评分")
        includes("trend", "动作方式", "不能仅凭趋势解释原因")
        includes("rms", "相对起点", "不能单独证明肌肉疲劳")
        includes("asymmetry", "不再保留左右方向", "不是肌力评估")
        includes("coactivation", "不是左右平衡", "越高越好")
        includes("iemg", "幅度和持续时长", "不是力量、热量或训练成效评分")
    }

    @Test fun metricValuesStayUnavailableRatherThanFabricated() {
        assertEquals(listOf("—", "—", "待对比", "—", "—", "—", "—"), completionMetricHelp().map { it.displayValue })
        val unavailable = CompletionMetricHelp("id", "title", "subtitle", sections = emptyList())
        assertEquals("—", unavailable.displayValue)
        assertEquals("", unavailable.unit)
    }

    @Test fun nullReportHasZeroSummary() {
        assertEquals(0 to 0, summarize(null))
    }

    @Test fun emptyAndZeroSetPlansHaveZeroCompletion() {
        assertEquals(0 to 0, summarize(report(sets = 0, completedSets = 1)))
        assertEquals(0 to 0, summarize(report(completedSets = 1).copy(plan = emptyList())))
    }

    @Test fun minutesKeepLegacyUpwardRounding() {
        listOf(0 to 0, 1 to 1, 60 to 1, 61 to 2, 120 to 2).forEach { (seconds, minutes) ->
            assertEquals(minutes to 0, summarize(report(seconds = seconds)))
        }
    }

    @Test fun threeOfFourLoggedSetsMeansSeventyFivePercent() {
        assertEquals(2 to 75, summarize(report(seconds = 61, completedSets = 3)))
    }

    @Test fun completionKeepsLogCountAndIntegerDivision() {
        val report = report(sets = 3, completedSets = 1).let { r ->
            r.copy(logs = r.logs.map { it.copy(movementId = "unmatched", set = 99, reps = 0) })
        }
        assertEquals(0 to 33, summarize(report))
    }

    @Test fun completionIsNotNewlyClamped() {
        assertEquals(0 to 125, summarize(report(completedSets = 5)))
    }

    @Test fun originalReportAndItsCollectionsRemainUnchanged() {
        val original = report(seconds = 61, completedSets = 3)
        val snapshot = original.copy(
            plan = original.plan.map { it.copy(movement = it.movement.copy(scenes = it.movement.scenes.toList())) },
            logs = original.logs.map { it.copy() }, skipped = original.skipped.map { it.copy() },
            movementModes = original.movementModes.toMap()
        )
        val plan = original.plan
        val logs = original.logs
        assertEquals(2 to 75, summarize(original))
        assertEquals(snapshot, original)
        assertSame(plan, original.plan)
        assertSame(logs, original.logs)
    }

    private fun summarize(report: SportReport?): Pair<Int, Int> {
        val summary = completionSummary(report)
        return summary.minutes to summary.completion
    }

    private fun report(seconds: Int = 0, sets: Int = 4, completedSets: Int = 0): SportReport {
        val movement = SportMovement("move", "测试动作", "上肢", "推", "目标肌", "观察肌", "自重",
            listOf("家庭"), "入门", "动作提示", sets, 8, 30, "v1")
        return SportReport(
            "report", listOf(SportDose(movement)), SportOrigin(), 123L, seconds,
            (1..completedSets).map { SportSetLog(movement.id, movement.name, it, 8, 0.0) },
            listOf(SportSkipped(movement.id, 4, "测试保留")), "原始感受", source = "demo",
            coachReview = "原始备注", movementModes = mapOf(movement.id to SportMode.DEMO)
        )
    }
}
