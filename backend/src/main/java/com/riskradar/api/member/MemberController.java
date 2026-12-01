package com.riskradar.api.member;

import java.util.Set;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.auth.web.AuthDtos.MemberResponse;
import com.riskradar.common.code.IndustryGroup;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Tag(name = "회원", description = "내 정보, 추가 정보 입력")
@RestController
@RequestMapping("/api/members/me")
public class MemberController {

    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @Operation(summary = "내 정보", description = "PENDING 회원도 호출할 수 있다 (추가 정보 입력 화면으로 보낼지 판단용).")
    @GetMapping
    public ApiResponse<MemberResponse> me(@AuthenticationPrincipal AuthMember me) {
        return ApiResponse.ok(MemberResponse.from(memberService.getMe(me.id())));
    }

    @Operation(summary = "추가 정보 입력", description = "최초 로그인 후 부서·담당 업종·개인정보 동의를 받고 ACTIVE로 바꾼다. PENDING 회원만.")
    @PostMapping("/onboarding")
    public ApiResponse<MemberResponse> onboarding(@AuthenticationPrincipal AuthMember me,
            @Valid @RequestBody OnboardingRequest request) {
        return ApiResponse.ok(MemberResponse.from(
                memberService.completeOnboarding(me.id(), request.department(), request.industryGroups())));
    }

    @Operation(summary = "내 정보 수정", description = "부서·담당 업종을 바꾼다.")
    @PatchMapping
    public ApiResponse<MemberResponse> update(@AuthenticationPrincipal AuthMember me,
            @Valid @RequestBody ProfileRequest request) {
        return ApiResponse.ok(MemberResponse.from(
                memberService.updateProfile(me.id(), request.department(), request.industryGroups())));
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
