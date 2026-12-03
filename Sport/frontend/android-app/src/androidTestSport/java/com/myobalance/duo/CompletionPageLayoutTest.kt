package com.myobalance.duo

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Only an isolated completion page and synthetic report: no account, model save, device or server.
@RunWith(AndroidJUnit4::class)
class CompletionPageLayoutTest {
    @get:Rule val ui = createComposeRule()
    private var homeCalls = 0
    private val movement = SportMovement("ui-move", "测试动作", "上肢", "测试", "目标肌", "观察肌",
        "无", listOf("居家"), "基础", "保持自然", 4, 10, 30, "ui-only")
    private val report = SportReport("ui-report", listOf(SportDose(movement)), SportOrigin(), 0L, 123,
        listOf(1, 2).map { SportSetLog(movement.id, movement.name, it, 10, 0.0, mode=SportMode.ORDINARY) },
        emptyList(), "测试", source="ordinary")
    private val ids = listOf("ratio", "difference", "trend", "rms", "asymmetry", "coactivation", "iemg")

    private fun show(width: Int = 360, height: Int = 780, fontScale: Float = 1f, value: SportReport? = report) {
        ui.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                MaterialTheme {
                    Box(Modifier.width(width.dp).height(height.dp)) {
                        SportCompletionPage(value, { homeCalls++ })
                    }
                }
            }
        }
        ui.waitForIdle()
    }

    @Test fun replacementUsesRealSummaryAndSevenUnavailableMetrics() {
        show()
        ui.onNodeWithText("训练完成").assertExists()
        ui.onNodeWithTag("completion_duration").assertTextEquals("3m")
        ui.onNodeWithTag("completion_progress").assertTextEquals("50%")
        ids.forEach { ui.onNodeWithTag("completion_metric_$it").assertExists() }
        ui.onAllNodesWithText("—").assertCountEquals(6)
        ui.onNodeWithText("待对比").assertExists()
        ui.onNodeWithText("当前报告暂无有效肌电分析数据。").assertExists()
    }

    @Test fun everyQuestionOpensItsOwnExplanationWithoutSavingOrNavigating() {
        show()
        val original = report.copy()
        ids.forEach { id ->
            ui.onNodeWithTag("completion_metric_$id").performScrollTo().performClick()
            ui.onNodeWithTag("completion_help_title").assertTextEquals(completionMetricHelp().single { it.id == id }.title)
            ui.onNodeWithText("这项指标看什么").assertIsDisplayed()
            ui.onNodeWithText("为什么要看它").assertIsDisplayed()
            ui.onNodeWithText("怎么算").assertDoesNotExist()
            ui.onNodeWithText("需要注意").assertDoesNotExist()
            ui.onNodeWithText("指标说明").assertDoesNotExist()
            ui.onNodeWithText("仅作信号说明，不用于诊断或训练效果评级。").assertDoesNotExist()
            ui.onNodeWithTag("completion_help_confirm").assertIsDisplayed().performClick()
            ui.onNodeWithTag("completion_help_title").assertDoesNotExist()
        }
        assertEquals(0, homeCalls)
        assertEquals(original, report)
    }

    @Test fun closeIconDismissesWithoutGoingHomeAndCanReopenAnotherQuestion() {
        show()
        ui.onNodeWithTag("completion_metric_ratio").performScrollTo().performClick()
        ui.onNodeWithContentDescription("关闭说明").performClick()
        ui.onNodeWithTag("completion_help_title").assertDoesNotExist()
        ui.onNodeWithTag("completion_metric_asymmetry").performScrollTo().performClick()
        ui.onNodeWithTag("completion_help_title").assertTextEquals("左右不对称百分比")
        assertEquals(0, homeCalls)
    }

    @Test fun shortNarrowScreenWithLargeTextKeepsHelpAndReturnReachable() {
        show(width=320, height=640, fontScale=1.5f)
        ui.onNodeWithTag("completion_metric_iemg").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("这项指标看什么").assertIsDisplayed()
        ui.onNodeWithText("为什么要看它").assertIsDisplayed()
        ui.onNodeWithTag("completion_help_confirm").assertIsDisplayed().performClick()
        ui.onNodeWithTag("completion_home").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, homeCalls)
    }

    @Test fun missingReportRemainsSafeAndDoesNotInventAnalysis() {
        show(value=null)
        ui.onNodeWithTag("completion_duration").assertTextEquals("0m")
        ui.onNodeWithTag("completion_progress").assertTextEquals("0%")
        ui.onNodeWithContentDescription("查看共激活指数说明").performScrollTo().performClick()
        ui.onNodeWithTag("completion_help_title").assertTextEquals("共激活指数")
        assertEquals(0, homeCalls)
    }
}
