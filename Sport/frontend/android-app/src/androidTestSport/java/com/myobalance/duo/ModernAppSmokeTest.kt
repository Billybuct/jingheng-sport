package com.myobalance.duo

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL

@RunWith(AndroidJUnit4::class)
class ModernAppSmokeTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var model:SportModel
    private lateinit var cloud:SportCloudModel

    @Before fun setup(){
        assumeTrue(runCatching{
            (URL("http://10.0.2.2:18768/v1/health/ready").openConnection() as HttpURLConnection).run{
                connectTimeout=2_000;readTimeout=2_000;responseCode==200
            }
        }.getOrDefault(false))
        ui.runOnUiThread{data=TestStore();model=data.model(SportModel::class.java);cloud=data.model(SportCloudModel::class.java)}
    }

    @After fun cleanup(){if(::data.isInitialized)ui.runOnUiThread{data.close()}}

    @Test fun replicatedUiUsesRealLoginAgentAndTrainingState(){
        ui.setContent{ModernPreviewApp(data.model(DeviceModel::class.java),{},{},model,cloud)}
        ui.waitUntil(12_000){ui.onAllNodesWithText("Welcome").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("竞衡 · 智能运动康复").performClick()
        ui.onAllNodes(hasSetTextAction()).onLast().performTextClearance()
        ui.onAllNodes(hasSetTextAction()).onLast().performTextInput("http://10.0.2.2:18768")
        ui.onNodeWithText("完成").performClick()
        val loginFields=ui.onAllNodes(hasSetTextAction())
        loginFields.onFirst().performTextInput("modernsmoke")
        loginFields.onLast().performTextInput("ModernSmoke2026")
        ui.onAllNodesWithText("Sign in").onLast().performClick()
        ui.waitUntil(20_000){cloud.state.value.user?.id=="ATH-MODERN-SMOKE"}
        ui.waitForIdle()

        if(ui.onAllNodesWithText("完善档案").fetchSemanticsNodes().isNotEmpty()){
            ui.onNodeWithText("如何称呼你").performTextInput("复刻验收")
            ui.onNodeWithText("170").performTextInput("170")
            ui.onNodeWithText("60").performTextInput("60")
            ui.onNodeWithText("25").performTextInput("25")
            ui.onNodeWithText("继续").performClick()
            ui.onNodeWithText("开始使用").performClick()
        }
        ui.waitUntil(10_000){ui.onAllNodesWithText("今日训练").fetchSemanticsNodes().isNotEmpty()}
        ui.snapshot("modern-home")

        ui.onNodeWithContentDescription("竞衡助手").performClick()
        ui.onNodeWithText("问问竞衡 Agent…").performTextInput("给我一个安全的肩部热身建议")
        ui.onNodeWithText("↑").performClick()
        ui.waitUntil(120_000){cloud.state.value.messages.any{it.role=="assistant"}}
        assertTrue(cloud.state.value.messages.last().content.isNotBlank())
        ui.snapshot("modern-agent")

        ui.onNodeWithContentDescription("首页").performClick()
        ui.onNodeWithText("开始训练").performClick()
        ui.waitUntil(8_000){ui.onAllNodesWithText("训练中").fetchSemanticsNodes().isNotEmpty()}
        repeat(40){
            if(model.state.value.flow==null)return@repeat
            val phase=model.state.value.flow!!.phase
            val label=when(phase){SportPhase.REST->"下一组";SportPhase.SUMMARY->"保存训练";else->"完成本组"}
            ui.onNodeWithText(label).performClick();ui.waitForIdle()
        }
        ui.waitUntil(10_000){model.state.value.reports.isNotEmpty()}
        ui.onNodeWithText("训练完成").assertExists()
        ui.snapshot("modern-complete")
    }
}
