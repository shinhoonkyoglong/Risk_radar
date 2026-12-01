package com.riskradar.auth.kakao;

/** 카카오 인증 서버 연동. 테스트에서는 가짜 구현으로 바꾼다. */
public interface KakaoClient {

    /**
     * 인가 코드로 카카오 토큰을 받고, 그 토큰으로 회원 정보를 조회한다.
     *
     * @throws com.riskradar.common.exception.BusinessException 코드가 잘못됐거나 카카오 응답이 실패하면 {@code KAKAO_AUTH_FAILED}
     */
    KakaoUser fetchUser(String authorizationCode);
}
