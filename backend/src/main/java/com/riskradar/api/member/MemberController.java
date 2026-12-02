package com.riskradar.api.member;

import java.util.Set;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.Audited;
import com.riskradar.auth.web.AuthDtos.MemberResponse;
import com.riskradar.auth.web.RefreshTokenCookies;
import com.riskradar.common.code.IndustryGroup;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Tag(name = "회원", description = "내 정보, 추가 정보 입력, 탈퇴")
@RestController
@RequestMapping("/api/members/me")
public class MemberController {

    private final MemberService memberService;
    private final MemberWithdrawalService withdrawalService;
    private final RefreshTokenCookies refreshTokenCookies;

    public MemberController(MemberService memberService, MemberWithdrawalService withdrawalService,
            RefreshTokenCookies refreshTokenCookies) {
        this.memberService = memberService;
        this.withdrawalService = withdrawalService;
        this.refreshTokenCookies = refreshTokenCookies;
    }

    @Operation(summary = "내 정보", description = "PENDING 회원도 호출할 수 있다 (추가 정보 입력 화면으로 보낼지 판단용).")
    @GetMapping
    public ApiResponse<MemberResponse> me(@AuthenticationPrincipal AuthMember me) {
        return ApiResponse.ok(MemberResponse.from(memberService.getMe(me.id())));
    }

    @Operation(summary = "추가 정보 입력", description = "최초 로그인 후 부서·담당 업종·개인정보 동의를 받고 ACTIVE로 바꾼다. PENDING 회원만.")
    @Audited(action = AuditAction.MEMBER_UPDATE)
    @PostMapping("/onboarding")
    public ApiResponse<MemberResponse> onboarding(@AuthenticationPrincipal AuthMember me,
            @Valid @RequestBody OnboardingRequest request) {
        return ApiResponse.ok(MemberResponse.from(
                memberService.completeOnboarding(me.id(), request.department(), request.industryGroups())));
    }

    @Operation(summary = "내 정보 수정", description = "부서·담당 업종을 바꾼다.")
    @Audited(action = AuditAction.MEMBER_UPDATE)
    @PatchMapping
    public ApiResponse<MemberResponse> update(@AuthenticationPrincipal AuthMember me,
            @Valid @RequestBody ProfileRequest request) {
        return ApiResponse.ok(MemberResponse.from(
                memberService.updateProfile(me.id(), request.department(), request.industryGroups())));
    }

    @Operation(summary = "탈퇴", description = "개인정보(카카오 회원번호·닉네임·부서)를 즉시 지우고 담당 업종·토큰을 삭제한 뒤 "
            + "카카오 연결을 끊는다. Refresh 쿠키도 지운다. 마지막 관리자는 탈퇴할 수 없다(409 LAST_ADMIN).")
    @Audited(action = AuditAction.WITHDRAW)
    @DeleteMapping
    public ResponseEntity<ApiResponse<Void>> withdraw(@AuthenticationPrincipal AuthMember me) {
        withdrawalService.withdraw(me.id());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookies.clear().toString())
                .body(ApiResponse.ok());
    }

    public record OnboardingRequest(
            @NotBlank @Size(max = 50) String department,
            @NotNull @Size(max = 15) Set<IndustryGroup> industryGroups,
            @AssertTrue(message = "개인정보 수집에 동의해야 합니다.") boolean privacyAgreed) {
    }

    public record ProfileRequest(
            @NotBlank @Size(max = 50) String department,
            @NotNull @Size(max = 15) Set<IndustryGroup> industryGroups) {
    }
}
