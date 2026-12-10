package com.riskradar.api.ai;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.Audited;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "AI 요약", description = "기업 리스크 AI 요약 (F217)")
@RestController
@RequestMapping("/api/companies/{corpCode}/ai-summary")
public class AiSummaryController {

    private final AiSummaryService service;

    public AiSummaryController(AiSummaryService service) {
        this.service = service;
    }

    @Operation(summary = "AI 요약 조회", description = "지금 점수 기준일에 만들어 둔 요약. 없으면 data가 null (Claude를 부르지 않는다).")
    @GetMapping
    public ApiResponse<AiSummary> find(@AuthenticationPrincipal AuthMember me, @PathVariable String corpCode) {
        return ApiResponse.ok(service.find(me.id(), corpCode));
    }

    @Operation(summary = "AI 요약 만들기", description = """
            점수 근거·이벤트·재무·감사의견을 Claude로 3~5줄 요약한다. 같은 기준일 요약이 있으면 그대로 준다.
            점수 계산 전 409 AI_SUMMARY_NOT_READY, 키 없음 503 AI_NOT_CONFIGURED, 호출 실패 502 AI_SUMMARY_FAILED.""")
    @Audited(action = AuditAction.AI_SUMMARY_CREATE, target = "corpCode")
    @PostMapping
    public ApiResponse<AiSummary> create(@AuthenticationPrincipal AuthMember me, @PathVariable String corpCode) {
        return ApiResponse.ok(service.create(me.id(), corpCode));
    }
}
