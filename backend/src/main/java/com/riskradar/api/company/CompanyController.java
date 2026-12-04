package com.riskradar.api.company;

import java.util.Set;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.api.company.CompanyQueryService.CompanyFilter;
import com.riskradar.auth.AuthMember;
import com.riskradar.common.code.IndustryGroup;
import com.riskradar.common.code.Market;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.response.ApiResponse;
import com.riskradar.common.response.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "기업", description = "기업 목록·필터")
@RestController
@RequestMapping("/api/companies")
public class CompanyController {

    private final CompanyQueryService queryService;

    public CompanyController(CompanyQueryService queryService) {
        this.queryService = queryService;
    }

    @Operation(summary = "기업 목록", description = """
            대상 기업 목록 (F101·F102). 같은 조건 안의 여러 값은 OR, 조건끼리는 AND.
            점수 계산 전인 기업은 점수·등급이 null이고 정렬에서 항상 뒤로 간다. 등급 조건을 주면 점수 없는 기업은 빠진다.""")
    @GetMapping
    public ApiResponse<PageResponse<CompanySummary>> list(
            @AuthenticationPrincipal AuthMember me,
            @Parameter(description = "업종 묶음 (여러 개)") @RequestParam(required = false) Set<IndustryGroup> industryGroup,
            @Parameter(description = "리스크 등급 (여러 개)") @RequestParam(required = false) Set<RiskGrade> grade,
            @Parameter(description = "시장 (여러 개)") @RequestParam(required = false) Set<Market> market,
            @Parameter(description = "true면 담당 기업만") @RequestParam(defaultValue = "false") boolean mine,
            @Parameter(description = "기업명 또는 종목코드") @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "SCORE") CompanySort sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        CompanyFilter filter = new CompanyFilter(industryGroup, grade, market, mine, keyword);
        return ApiResponse.ok(queryService.search(me.id(), filter, sort, page, size));
    }
}
