package com.riskradar.auth.kakao;

/** 카카오 인증 서버 연동. 테스트에서는 가짜 구현으로 바꾼다. */
public interface KakaoClient {

    /**
     * 인가 코드로 카카오 토큰을 받고, 그 토큰으로 회원 정보를 조회한다.
     *
     * @throws com.riskradar.common.exception.BusinessException 코드가 잘못됐거나 카카오 응답이 실패하면 {@code KAKAO_AUTH_FAILED}
     */
    KakaoUser fetchUser(String authorizationCode);

    /**
     * 카카오 연결 끊기 (탈퇴). 사용자 토큰을 보관하지 않으므로 Admin 키로 회원번호를 지정해 끊는다.
     * 실패해도 예외를 던지지 않는다. 탈퇴는 카카오 응답과 상관없이 완료돼야 한다 (docs/service-design.md 3장).
     *
     * @return 카카오가 연결 끊기를 확인했으면 true
     */
    boolean unlink(long kakaoId);
}
