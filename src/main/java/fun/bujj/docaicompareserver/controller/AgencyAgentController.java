package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentChatResponseVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDepartmentVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentDetailVO;
import fun.bujj.docaicompareserver.model.vo.AgencyAgentSummaryVO;
import fun.bujj.docaicompareserver.service.AgencyAgentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Agent 工作台接口。
 */
@Slf4j
@RestController
@RequestMapping("/api/agency-agents")
@RequiredArgsConstructor
public class AgencyAgentController {

    private final AgencyAgentService agencyAgentService;

    @GetMapping("/departments")
    public Result<List<AgencyAgentDepartmentVO>> getDepartments() {
        return Result.success(agencyAgentService.getDepartments());
    }

    @GetMapping("/agents")
    public Result<List<AgencyAgentSummaryVO>> listAgents(
            @RequestParam(value = "departmentId", required = false) String departmentId,
            @RequestParam(value = "keyword", required = false) String keyword) {
        return Result.success(agencyAgentService.listAgents(departmentId, keyword));
    }

    @GetMapping("/agents/{id}")
    public Result<AgencyAgentDetailVO> getAgent(@PathVariable String id) {
        try {
            return Result.success(agencyAgentService.getAgentDetail(id));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @PostMapping(value = "/agents/{id}/chat", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<AgencyAgentChatResponseVO> chat(
            @PathVariable String id,
            @RequestParam(value = "message", required = false) String message,
            @RequestParam(value = "historyJson", required = false) String historyJson,
            @RequestParam(value = "files", required = false) List<MultipartFile> files) {
        try {
            return Result.success(agencyAgentService.chat(id, message, historyJson, files));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        } catch (Exception e) {
            log.error("Agent 工作台运行失败, id={}", id, e);
            return Result.error("Agent 运行失败: " + e.getMessage());
        }
    }
}
