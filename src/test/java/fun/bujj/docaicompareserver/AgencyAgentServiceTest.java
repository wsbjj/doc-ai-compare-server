package fun.bujj.docaicompareserver;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDepartmentVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDetailVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentSummaryVO;
import fun.bujj.docaicompareserver.service.AgencyAgentService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgencyAgentServiceTest {

    @Test
    void loadsBundledAgencyAgentsIndex() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();

        List<AgencyAgentDepartmentVO> departments = service.getDepartments();
        List<AgencyAgentSummaryVO> agents = service.listAgents(null, null);

        assertEquals(17, departments.size());
        assertEquals(215, agents.size());
        assertEquals(
                agents.size(),
                departments.stream().mapToInt(AgencyAgentDepartmentVO::getAgentCount).sum());
    }

    @Test
    void readsAgentMarkdownById() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();

        AgencyAgentDetailVO detail = service.getAgentDetail("project-management-studio-producer");

        assertEquals("工作室制片人", detail.getName());
        assertTrue(detail.getMarkdown().contains("# 工作室制片人"));
    }

    @Test
    void filtersAgentsAndRejectsUnknownId() throws Exception {
        AgencyAgentService service = new AgencyAgentService(new ObjectMapper(), null);
        service.loadIndex();

        List<AgencyAgentSummaryVO> agents = service.listAgents("engineering", "前端");

        assertFalse(agents.isEmpty());
        assertTrue(agents.stream().allMatch(agent -> "engineering".equals(agent.getDepartmentId())));
        assertThrows(IllegalArgumentException.class, () -> service.getAgentDetail("missing-agent"));
    }
}
