package com.myobalance.duo

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AgentPagePresentationTest {
    private val state = SportCloudState(endpoint="http://127.0.0.1:18765", restoring=false,
        user=SportCloudUser("test-user", "测试用户", "athlete"))
    private val now = Instant.parse("2026-11-18T04:00:00Z")
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test fun emptyConversationShowsWelcome() {
        assertTrue(agentShowsWelcome(state))
    }
    @Test fun existingMessagesKeepConversationLayout() {
        for (role in listOf("user", "assistant")) {
            val message=SportAgentMessage("message",role,"测试消息","2026-11-18T01:41:00Z")
            assertFalse(agentShowsWelcome(state.copy(messages=listOf(message))))
        }
    }
    @Test fun firstPendingRequestAlreadyUsesConversationLayout() {
        val pending=SportPendingAgent("pending-message","第一个问题",null)
        assertFalse(agentShowsWelcome(state.copy(pendingAgent=pending,busy=true)))
        assertFalse(agentShowsWelcome(state.copy(pendingAgent=pending,error="请求待确认")))
    }
    @Test fun selectedConversationDoesNotResetToWelcomeWhileMessagesLoad() {
        assertFalse(agentShowsWelcome(state.copy(activeConversationId="existing-conversation",busy=true)))
    }
    @Test fun loginAndLoadingDoNotInventConversationHistory() {
        assertTrue(agentShowsWelcome(state.copy(user=null)))
        assertTrue(agentShowsWelcome(state.copy(busy=true)))
    }

    @Test fun validDraftCanBeSent() { assertTrue(agentCanSend(state, "训练建议")) }
    @Test fun blankOrOverlongDraftCannotBeSent() {
        assertFalse(agentCanSend(state, "   "))
        assertFalse(agentCanSend(state, "字".repeat(4001)))
    }
    @Test fun busyOrRestoringStateCannotSend() {
        assertFalse(agentCanSend(state.copy(busy=true), "训练建议"))
        assertFalse(agentCanSend(state.copy(restoring=true), "训练建议"))
    }
    @Test fun unresolvedRequestBlocksNewSend() {
        val pending = SportPendingAgent("pending-message", "原问题", null)
        assertFalse(agentCanSend(state.copy(pendingAgent=pending), "新问题"))
    }
    @Test fun loggedOutDraftCanNavigateToLogin() {
        assertTrue(agentCanSend(state.copy(user=null), "请先登录"))
    }
    @Test fun sameLocalDateUsesTodayAndActualMessageTime() {
        assertEquals("今天 09:41", agentTimeLabel("2026-11-18T01:41:00Z", now, zone))
    }
    @Test fun previousLocalDateUsesYesterday() {
        assertEquals("昨天 09:41", agentTimeLabel("2026-11-17T01:41:00Z", now, zone))
    }
    @Test fun olderMessagesShowTheirActualDate() {
        assertEquals("11月16日 09:41", agentTimeLabel("2026-11-16T01:41:00Z", now, zone))
    }
    @Test fun emptyOrInvalidTimestampFallsBackToCurrentTime() {
        assertEquals("今天 12:00", agentTimeLabel(null, now, zone))
        assertEquals("今天 12:00", agentTimeLabel("invalid", now, zone))
    }
}
