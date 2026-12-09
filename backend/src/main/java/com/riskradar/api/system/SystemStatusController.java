package com.riskradar.api.system;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.common.response.ApiResponse;
import com.riskradar.pipeline.freshness.DataFreshnessService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "대시보드", description = "대시보드, 데이터 기준일")
@RestController
public class SystemStatusController {

    private final DataFreshnessService freshnessService;

    public SystemStatusController(DataFreshnessService freshnessService) {
        this.freshnessService = freshnessService;
    }

    @Operation(summary = "데이터 기준일·지연", description = """
            점수·주가·재무 기준일, Job별 마지막 성공 시각, 지연·품질 게이트 보류 여부 (합의서 10장).
            문제가 있으면 delayed=true이고 message에 화면 안내 문구가 온다.""")
    @GetMapping("/api/system/status")
    public ApiResponse<SystemStatus> status() {
        return ApiResponse.ok(SystemStatus.from(freshnessService.current()));
    }
}
