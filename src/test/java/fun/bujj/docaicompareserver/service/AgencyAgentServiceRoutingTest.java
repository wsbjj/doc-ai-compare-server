package fun.bujj.docaicompareserver.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatStreamEventVO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgencyAgentServiceRoutingTest {

    @Test
    void returnsWorkbenchHelpForCapabilityQuestionWithoutCallingRouter() {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);

        List<AgencyAgentChatStreamEventVO> events =
                service.autoChatStream("你可以做什么", null, null, null).collectList().block();

        assertEquals(1, events.size());
        AgencyAgentChatStreamEventVO event = events.get(0);
        assertEquals("ROUTE", event.getType());
        assertEquals("WORKBENCH_HELP", event.getRouteStatus());
        assertNull(event.getAgentId());
        assertTrue(event.getContent().contains("Vue 登录页"));
    }

    @Test
    void returnsWorkbenchHelpForAgentListQuestionWithoutCallingRouter() {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);

        List<AgencyAgentChatStreamEventVO> events =
                service.autoChatStream("有哪些 Agent？", null, null, null).collectList().block();

        assertEquals(1, events.size());
        AgencyAgentChatStreamEventVO event = events.get(0);
        assertEquals("ROUTE", event.getType());
        assertEquals("WORKBENCH_HELP", event.getRouteStatus());
        assertTrue(event.getContent().contains("自动选择合适的 Agent"));
    }

    @Test
    void doesNotTreatBusinessTaskContainingHelpPhraseAsWorkbenchHelp() {
        assertFalse(AgencyAgentService.isWorkbenchHelpQuestion("帮我写一份自动路由是什么的介绍文档", null));
    }

    @Test
    void parsesRouteDecisionFromMarkdownCodeBlock() {
        String raw = """
                ```json
                {
                  "status": "MATCHED",
                  "agentId": "engineering-frontend-developer",
                  "confidence": 0.86,
                  "reason": "用户请求涉及前端页面",
                  "candidates": []
                }
                ```
                """;

        AgencyAgentService.AgentRouteDecision decision =
                AgencyAgentService.readRouteDecision(new ObjectMapper(), raw);

        assertEquals("MATCHED", decision.getStatus());
        assertEquals("engineering-frontend-developer", decision.getAgentId());
        assertEquals(0.86, decision.getConfidence());
    }

    @Test
    void convertsLowConfidenceMatchToClarification() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();

        AgencyAgentService.AgentRouteDecision decision = AgencyAgentService.readRouteDecision(new ObjectMapper(), """
                {
                  "status": "MATCHED",
                  "agentId": "engineering-frontend-developer",
                  "confidence": 0.6,
                  "reason": "可能是前端任务",
                  "candidates": []
                }
                """);

        AgencyAgentService.AgentRouteDecision validated = service.validateRouteDecision(decision);

        assertEquals("NEEDS_CLARIFICATION", validated.getStatus());
        assertEquals("engineering-frontend-developer", validated.getCandidates().get(0).getAgentId());
    }

    @Test
    void keepsVagueTaskAsClarification() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();

        AgencyAgentService.AgentRouteDecision decision = AgencyAgentService.readRouteDecision(new ObjectMapper(), """
                {
                  "status": "NEEDS_CLARIFICATION",
                  "confidence": 0.4,
                  "clarificationQuestion": "你希望处理的是前端页面、后端接口，还是文档分析？",
                  "candidates": []
                }
                """);

        AgencyAgentService.AgentRouteDecision validated = service.validateRouteDecision(decision);

        assertEquals("NEEDS_CLARIFICATION", validated.getStatus());
        assertEquals("你希望处理的是前端页面、后端接口，还是文档分析？", validated.getClarificationQuestion());
    }

    @Test
    void validatesWorkbenchHelpWithoutAgentId() {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);

        AgencyAgentService.AgentRouteDecision decision = AgencyAgentService.readRouteDecision(new ObjectMapper(), """
                {
                  "status": "WORKBENCH_HELP",
                  "confidence": 0.9,
                  "reason": "用户在询问工作台能力",
                  "candidates": []
                }
                """);

        AgencyAgentService.AgentRouteDecision validated = service.validateRouteDecision(decision);

        assertEquals("WORKBENCH_HELP", validated.getStatus());
        assertNull(validated.getAgentId());
    }

    @Test
    void convertsCloseCandidateScoresToClarification() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();

        AgencyAgentService.AgentRouteDecision decision = AgencyAgentService.readRouteDecision(new ObjectMapper(), """
                {
                  "status": "MATCHED",
                  "agentId": "engineering-frontend-developer",
                  "confidence": 0.80,
                  "reason": "可能是前端任务",
                  "candidates": [
                    {"agentId": "engineering-frontend-developer", "confidence": 0.80, "reason": "前端页面"},
                    {"agentId": "engineering-backend-architect", "confidence": 0.76, "reason": "也可能涉及接口"}
                  ]
                }
                """);

        AgencyAgentService.AgentRouteDecision validated = service.validateRouteDecision(decision);

        assertEquals("NEEDS_CLARIFICATION", validated.getStatus());
        assertTrue(validated.getClarificationQuestion().contains("多个 Agent"));
    }

    @Test
    void rejectsUnknownMatchedAgentId() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();

        AgencyAgentService.AgentRouteDecision decision = AgencyAgentService.readRouteDecision(new ObjectMapper(), """
                {
                  "status": "MATCHED",
                  "agentId": "missing-agent",
                  "confidence": 0.95,
                  "reason": "不存在",
                  "candidates": []
                }
                """);

        assertThrows(AgencyAgentService.RouteDecisionException.class, () -> service.validateRouteDecision(decision));
    }

    @Test
    void retriesWithRepairPromptAfterInvalidJson() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();
        AtomicInteger calls = new AtomicInteger();

        AgencyAgentService.AgentRouteDecision decision = service.routeAgentWithCaller("用户要做 Vue 登录页",
                (systemPrompt, userPrompt) -> calls.incrementAndGet() == 1
                        ? "不是 JSON"
                        : """
                        {
                          "status": "MATCHED",
                          "agentId": "engineering-frontend-developer",
                          "confidence": 0.91,
                          "reason": "Vue 页面开发",
                          "candidates": []
                        }
                        """);

        assertEquals(2, calls.get());
        assertEquals("MATCHED", decision.getStatus());
        assertEquals("engineering-frontend-developer", decision.getAgentId());
    }

    @Test
    void stopsAfterThreeInvalidRouteAttempts() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();
        AtomicInteger calls = new AtomicInteger();

        assertThrows(IllegalStateException.class, () ->
                service.routeAgentWithCaller("用户要处理一下", (systemPrompt, userPrompt) -> {
                    calls.incrementAndGet();
                    return "仍然不是 JSON";
                }));

        assertEquals(3, calls.get());
    }
}
