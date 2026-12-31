package com.cqust.campus.controller;

import com.cqust.campus.ai.retrieval.RetrievalEvalReport;
import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.service.AnswerEvalService;
import com.cqust.campus.service.RetrievalEvalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 评测接口（P1-11/P5-02）：检索基线（Recall@k/MRR）与四组对照生成评测。
 */
@RestController
@RequestMapping("/api/v1/kb")
@Tag(name = "知识库")
public class KbEvalController {

    private final RetrievalEvalService retrievalEvalService;
    private final AnswerEvalService answerEvalService;

    public KbEvalController(RetrievalEvalService retrievalEvalService,
                            AnswerEvalService answerEvalService) {
        this.retrievalEvalService = retrievalEvalService;
        this.answerEvalService = answerEvalService;
    }

    @PostMapping("/eval/answer")
    @PreAuthorize("hasAuthority('eval:view')")
    @AuditLog(module = "知识库", action = "生成对照评测")
    @Operation(summary = "四组对照生成评测（异步）：纯大模型/仅向量/混合RRF/混合+重排+工具")
    public Result<Map<String, Object>> runAnswer(@RequestParam(defaultValue = "12") int cases) {
        return Result.ok(answerEvalService.start(cases));
    }

    @PostMapping("/eval/run")
    @PreAuthorize("hasAuthority('eval:view')")
    @AuditLog(module = "知识库", action = "检索评测")
    @Operation(summary = "运行检索基线评测：VECTOR / BM25 / RRF / RERANK 四方案 Recall@k 与 MRR")
    public Result<RetrievalEvalReport> run(@RequestParam(defaultValue = "5") int k) {
        return Result.ok(retrievalEvalService.run(k));
    }
}
