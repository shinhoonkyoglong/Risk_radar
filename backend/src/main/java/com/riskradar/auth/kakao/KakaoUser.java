package com.riskradar.auth.kakao;

/** 카카오에서 받은 회원 정보. 동의 항목은 닉네임만 (docs/service-design.md 2-1). */
public record KakaoUser(long id, String nickname) {
}
