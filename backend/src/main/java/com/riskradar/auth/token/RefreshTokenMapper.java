package com.riskradar.auth.token;

import java.time.LocalDateTime;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Refresh 토큰 매퍼 (MyBatis, SQL은 resources/mapper/auth/RefreshTokenMapper.xml) */
@Mapper
public interface RefreshTokenMapper {

    /** 새 토큰. 만든 id를 {@code token.id}에 채운다 */
    int insert(RefreshToken token);

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** 아직 폐기되지 않았으면 폐기한다 */
    int revoke(@Param("id") long id, @Param("now") LocalDateTime now);

    int revokeAllByMemberId(@Param("memberId") long memberId, @Param("now") LocalDateTime now);

    /** 탈퇴: 그 회원의 Refresh 토큰을 모두 지운다 */
    int deleteAllByMemberId(long memberId);
}
