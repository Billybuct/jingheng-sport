package com.myobalance.duo

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Synthetic state is confined to this UI test. No account, backend or stored history is used.
@RunWith(AndroidJUnit4::class)
class AgentPageLayoutTest {
    @get:Rule val ui = createComposeRule()
    private val signedIn = SportCloudState(endpoint="http://127.0.0.1:18765", restoring=false,
        user=SportCloudUser("ui-test", "测试用户", "athlete"))
    private var sent = mutableListOf<String>()
    private var logins = 0
    private var retries = 0
    private var discards = 0

    private fun show(state:SportCloudState=signedIn) {
        ui.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    AgentConversationScreen(state, {sent.add(it)}, {retries++}, {discards++}, {}, {logins++})
                }
            }
        }
        ui.waitForIdle()
    }

    @Test fun emptyChatUsesWelcomeCardGreetingAndThreeQuestions() {
        show()
        ui.onNodeWithText("竞衡助手").assertExists()
        ui.onNodeWithText("已登录 · 随时陪你训练").assertExists()
        ui.onNodeWithText("你好，今天想从哪里开始？").assertExists()
        ui.onNodeWithTag("agent_welcome_card").assertExists()
        ui.onNodeWithTag("agent_welcome_greeting").assertExists()
        ui.onAllNodesWithText("今天适合练什么？").onFirst().assertExists()
        ui.onNodeWithText("肩颈紧张怎么放松？").assertExists()
        ui.onNodeWithText("帮我调整本周计划").assertExists()
        ui.onNodeWithText("看看动作示范").assertDoesNotExist()
        ui.onNodeWithText("先聊聊训练计划").assertDoesNotExist()
        ui.onNodeWithText("最近肩颈有点紧，想放松一下。").assertDoesNotExist()
        ui.onNodeWithTag("agent_input").assertExists()
    }

    @Test fun promptOnlyFillsDraftWithoutSending() {
        show()
        ui.onNodeWithText("肩颈紧张怎么放松？").performClick()
        ui.onNodeWithTag("agent_input").assertTextEquals("肩颈紧张怎么放松？")
        assertTrue(sent.isEmpty())
    }

    @Test fun actualUserAndAssistantMessagesUseOppositeSides() {
        show(signedIn.copy(messages=listOf(
            SportAgentMessage("u1", "user", "用户测试消息", "2026-11-18T01:41:00Z"),
            SportAgentMessage("a1", "assistant", "助手测试消息", "2026-11-18T01:42:00Z"))))
        val mine=ui.onNodeWithTag("agent_bubble_u1").getUnclippedBoundsInRoot()
        val assistant=ui.onNodeWithTag("agent_bubble_a1").getUnclippedBoundsInRoot()
        assertTrue("User bubble is on the right", mine.left>assistant.left)
        ui.onNodeWithTag("agent_welcome_card").assertDoesNotExist()
        ui.onNodeWithText("看看动作示范").assertExists()
        ui.onAllNodesWithContentDescription("助手头像").onFirst().assertExists()
    }

    @Test fun explicitSendCallsExistingCallbackAndClearsDraft() {
        show()
        ui.onNodeWithTag("agent_input").performTextInput("测试草稿")
        ui.onNodeWithTag("agent_send").performClick()
        assertEquals(listOf("测试草稿"), sent)
        ui.onNodeWithTag("agent_input").assertTextEquals("")
    }

    @Test fun loggedOutSendNavigatesWithoutDiscardingDraft() {
        show(signedIn.copy(user=null))
        ui.onNodeWithTag("agent_input").performTextInput("保留这条草稿")
        ui.onNodeWithTag("agent_send").performClick()
        assertEquals(1, logins)
        assertTrue(sent.isEmpty())
        ui.onNodeWithTag("agent_input").assertTextEquals("保留这条草稿")
    }

    @Test fun pendingQuestionStaysVisibleAndNewDraftIsNotLost() {
        show(signedIn.copy(error="请求尚未确认", pendingAgent=SportPendingAgent("pending-test", "原始待确认问题", null)))
        ui.onNodeWithText("原始待确认问题").assertExists()
        ui.onNodeWithTag("agent_welcome_card").assertDoesNotExist()
        ui.onNodeWithTag("agent_input").performTextInput("稍后发送的问题")
        ui.onNodeWithTag("agent_send").assertIsNotEnabled()
        ui.onNodeWithTag("agent_input").assertTextEquals("稍后发送的问题")
        ui.onNodeWithText("重试").performClick()
        ui.onNodeWithText("放弃").performClick()
        assertEquals(1, retries)
        assertEquals(1, discards)
        assertTrue(sent.isEmpty())
    }

    @Test fun firstSendSwitchesToConversationBeforeTheReplyArrives() {
        val live=mutableStateOf(signedIn)
        ui.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    AgentConversationScreen(live.value, {message->
                        sent.add(message)
                        live.value=live.value.copy(busy=true,pendingAgent=SportPendingAgent("first-send",message,null))
                    }, {}, {}, {}, {})
                }
            }
        }
        ui.onNodeWithTag("agent_welcome_card").assertExists()
        ui.onNodeWithText("肩颈紧张怎么放松？").performClick()
        ui.onNodeWithTag("agent_send").performClick()
        assertEquals(listOf("肩颈紧张怎么放松？"),sent)
        ui.onNodeWithTag("agent_welcome_card").assertDoesNotExist()
        ui.onNodeWithTag("agent_conversation_card").assertExists()
        ui.onNodeWithTag("agent_bubble_pending-first-send").assertExists()
        ui.runOnIdle {
            live.value=live.value.copy(busy=false,pendingAgent=null,activeConversationId="new-conversation",messages=listOf(
                SportAgentMessage("u1","user","肩颈紧张怎么放松？","2026-11-18T01:41:00Z"),
                SportAgentMessage("a1","assistant","这是测试回调的回复","2026-11-18T01:42:00Z")))
        }
        ui.onNodeWithTag("agent_bubble_a1").assertExists()
        ui.onNodeWithTag("agent_welcome_suggestions").assertDoesNotExist()
        ui.onNodeWithText("看看动作示范").assertExists()
    }

    @Test fun selectedHistoryDoesNotShowWelcomeWhileLoading() {
        show(signedIn.copy(activeConversationId="history",busy=true))
        ui.onNodeWithTag("agent_conversation_card").assertExists()
        ui.onNodeWithTag("agent_welcome_card").assertDoesNotExist()
    }

    @Test fun longHistoryScrollsAboveTheFixedComposer() {
        val history=(1..24).map { SportAgentMessage("message-$it", if(it%2==0) "assistant" else "user",
            "真实消息渲染测试 $it", "2026-11-18T01:41:00Z") }
        show(signedIn.copy(messages=history))
        ui.onNodeWithTag("agent_messages").performScrollToNode(hasText("真实消息渲染测试 24"))
        val bubble=ui.onNodeWithTag("agent_bubble_message-24").getUnclippedBoundsInRoot()
        val composer=ui.onNodeWithTag("agent_composer").getUnclippedBoundsInRoot()
        assertTrue("History must not be covered by composer", bubble.bottom<=composer.top)
        ui.onNodeWithTag("agent_input").assertIsDisplayed()
    }
}
