package fun.bujj.docaicompareserver.service.ai.agent;

import fun.bujj.docaicompareserver.model.vo.DocCompareResponseVO;
import fun.bujj.docaicompareserver.service.ai.tool.CompareAgentTools;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import fun.bujj.docaicompareserver.common.utils.DocumentLoaderUtils;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 编排层：准备片段，调用 CompareAgentTools 实际完成比对。
 * 先不强依赖模型“主动函数调用”，而是直接调用工具，保证可用性。
 *
 * <p>
 * 无请求级可变字段，入参 {@link Resource} 由调用方提供，可多线程并发安全调用。
 */
@Service
@RequiredArgsConstructor
public class DocAgentOrchestrator {

    private final CompareAgentTools tools;

    public DocCompareResponseVO compareViaAgent(Resource a, Resource b) {
        List<Document> chunksA = DocumentLoaderUtils.loadAndSplit(a);
        List<Document> chunksB = DocumentLoaderUtils.loadAndSplit(b);
        List<String> segA = chunksA.stream().map(Document::getText).collect(Collectors.toList());
        List<String> segB = chunksB.stream().map(Document::getText).collect(Collectors.toList());
        return tools.compareSegments(segA, segB);
    }
}

