package com.riskradar.admin.rule;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.Audited;
import com.riskradar.classifier.ClassificationRuleService;
import com.riskradar.classifier.ClassificationRuleService.Preview;
import com.riskradar.classifier.ClassificationRuleService.RuleRequest;
import com.riskradar.classifier.ClassificationRuleService.RuleView;
import com.riskradar.classifier.EventReviewService;
import com.riskradar.classifier.EventReviewService.ReviewItem;
import com.riskradar.classifier.ReviewDecision;
import com.riskradar.common.classification.ClassificationSummary;
import com.riskradar.common.classification.EventClassificationService;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.response.ApiResponse;
import com.riskradar.common.response.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 분류 규칙 관리·검수·재분류 (F214, 합의서 9장). {@code /api/admin/**}는 ADMIN만, 요청은 모두 감사 로그에 남는다.
 */
@Tag(name = "관리자 - 분류 규칙")
@RestController
@RequestMapping("/api/admin")
public class ClassificationAdminController {

    /** 재분류 한 번에 다룰 기간. 실제 공시 1년치(약 1만 건)가 10초 안팎 */
    static final long MAX_RECLASSIFY_DAYS = 366;

    private final ClassificationRuleService ruleService;
    private final EventReviewService reviewService;
    private final EventClassificationService classificationService;

    public ClassificationAdminController(ClassificationRuleService ruleService, EventReviewService reviewService,
            EventClassificationService classificationService) {
        this.ruleService = ruleService;
        this.reviewService = reviewService;
        this.classificationService = classificationService;
    }

    @Operation(summary = "분류 규칙 목록", description = "우선순위 높은 순 (분류기가 적용하는 순서). 꺼진 규칙도 나온다.")
    @GetMapping("/rules")
    public ApiResponse<List<RuleView>> rules() {
        return ApiResponse.ok(ruleService.list());
    }

    @Operation(summary = "분류 규칙 추가", description = "키워드는 공백·가운뎃점을 지우고 저장한다. 다음 분류부터 쓰인다.")
    @Audited(action = AuditAction.ADMIN_RULE_CREATE)
    @PostMapping("/rules")
    public ApiResponse<RuleView> create(@AuthenticationPrincipal AuthMember me, @RequestBody RuleRequest request) {
        return ApiResponse.ok(ruleService.create(request, me.id()));
    }

    @Operation(summary = "분류 규칙 수정", description = "끄기도 여기서 한다 (enabled=false). 지난 공시에 반영하려면 재분류.")
    @Audited(action = AuditAction.ADMIN_RULE_UPDATE, target = "id")
    @PutMapping("/rules/{id}")
    public ApiResponse<RuleView> update(@AuthenticationPrincipal AuthMember me, @PathVariable long id,
            @RequestBody RuleRequest request) {
        return ApiResponse.ok(ruleService.update(id, request, me.id()));
    }

    @Operation(summary = "분류 규칙 미리 보기", description = "저장하지 않고 최근 365일 공시에 돌려 걸리는 공시를 보여 준다.")
    @PostMapping("/rules/preview")
    public ApiResponse<Preview> preview(@RequestBody RuleRequest request) {
        return ApiResponse.ok(ruleService.preview(request));
    }

    @Operation(summary = "확인 필요 이벤트", description = "원 공시를 못 찾은 정정 공시, 철회할 이벤트를 못 찾은 철회 공시. 최근 공시부터.")
    @GetMapping("/disclosures/needs-review")
    public ApiResponse<PageResponse<ReviewItem>> needsReview(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(reviewService.list(page, size));
    }

    @Operation(summary = "확인 필요 이벤트 처리", description = """
            ACTIVATE: 새 이벤트로 인정(점수에 반영), DISMISS: 이벤트로 보지 않음. 철회 공시는 DISMISS만.
            결정은 재분류 뒤에도 유지된다. 확인 필요 상태가 아니면 404, 분류가 실행 중이면 409.""")
    @Audited(action = AuditAction.ADMIN_EVENT_REVIEW, target = "rceptNo")
    @PostMapping("/disclosures/{rceptNo}/review")
    public ApiResponse<Void> review(@AuthenticationPrincipal AuthMember me, @PathVariable String rceptNo,
            @RequestBody ReviewRequest request) {
        reviewService.decide(rceptNo, request.decision(), me.id());
        return ApiResponse.ok();
    }

    @Operation(summary = "기간 재분류", description = """
            공시 접수일 기준 from~to(최대 366일)를 지금 규칙으로 다시 분류한다. 끝날 때까지 기다린다.
            다른 분류가 실행 중이면 처리 건수가 모두 0으로 온다. 지난 점수는 다시 계산하지 않는다(다음 점수 Job부터 반영).""")
    @Audited(action = AuditAction.ADMIN_RECLASSIFY)
    @PostMapping("/reclassify")
    public ApiResponse<ClassificationSummary> reclassify(@RequestBody ReclassifyRequest request) {
        LocalDate from = request.from();
        LocalDate to = request.to();
        if (from == null || to == null || from.isAfter(to)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "기간(from ≤ to)을 넣어 주세요.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_RECLASSIFY_DAYS) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "재분류는 한 번에 " + MAX_RECLASSIFY_DAYS + "일까지입니다.");
        }
        return ApiResponse.ok(classificationService.reclassify(from, to));
    }

    public record ReviewRequest(ReviewDecision decision) {
    }

    public record ReclassifyRequest(LocalDate from, LocalDate to) {
    }
}
