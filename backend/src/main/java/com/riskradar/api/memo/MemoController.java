package com.riskradar.api.memo;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import com.riskradar.common.response.ApiResponse;
import com.riskradar.common.response.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "기업 메모", description = "기업별 내 메모 (작성한 회원만 본다)")
@RestController
@RequestMapping("/api")
public class MemoController {

    private final MemoService memoService;

    public MemoController(MemoService memoService) {
        this.memoService = memoService;
    }

    @Operation(summary = "이 기업의 내 메모", description = "최근 작성부터. 대상 기업이 아니면 404 COMPANY_NOT_FOUND.")
    @GetMapping("/companies/{corpCode}/memos")
    public ApiResponse<PageResponse<CompanyMemo>> list(@AuthenticationPrincipal AuthMember me,
            @PathVariable String corpCode, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(memoService.list(me.id(), corpCode, page, size));
    }

    @Operation(summary = "메모 작성", description = "앞뒤 공백을 지우고 1~1000자 (아니면 400 INVALID_REQUEST). "
            + "대상 기업이면 담당 기업이 아니어도 된다.")
    @Audited(action = AuditAction.MEMO_CREATE, target = "corpCode")
    @PostMapping("/companies/{corpCode}/memos")
    public ApiResponse<CompanyMemo> create(@AuthenticationPrincipal AuthMember me, @PathVariable String corpCode,
            @RequestBody MemoRequest request) {
        return ApiResponse.ok(memoService.create(me.id(), corpCode, request.content()));
    }

    @Operation(summary = "메모 수정", description = "본인 메모만 (아니면 404 MEMO_NOT_FOUND).")
    @Audited(action = AuditAction.MEMO_UPDATE, target = "id")
    @PutMapping("/memos/{id}")
    public ApiResponse<CompanyMemo> update(@AuthenticationPrincipal AuthMember me, @PathVariable long id,
            @RequestBody MemoRequest request) {
        return ApiResponse.ok(memoService.update(me.id(), id, request.content()));
    }

    @Operation(summary = "메모 삭제", description = "본인 메모만 (아니면 404 MEMO_NOT_FOUND).")
    @Audited(action = AuditAction.MEMO_DELETE, target = "id")
    @DeleteMapping("/memos/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal AuthMember me, @PathVariable long id) {
        memoService.delete(me.id(), id);
        return ApiResponse.ok();
    }

    /** 길이 검사는 앞뒤 공백을 지운 뒤 서비스에서 한다 */
    public record MemoRequest(String content) {
    }
}
