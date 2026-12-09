-- =====================================================================
-- 회원·인증 테이블 (docs/service-design.md 1장)
--   작성: 이승엽
--   - notification, notification_setting, member_portfolio, audit_log 는 해당 기능을 만들 때 별도 마이그레이션으로 추가
-- =====================================================================

-- 회원
CREATE TABLE member (
    id                 BIGINT       PRIMARY KEY AUTO_INCREMENT,
    kakao_id           BIGINT       NULL,               -- 카카오 회원번호. 탈퇴 시 NULL
    nickname           VARCHAR(50)  NULL,               -- 카카오 닉네임. 탈퇴 시 NULL
    department         VARCHAR(50)  NULL,               -- 추가 정보. 탈퇴 시 NULL
    role               VARCHAR(10)  NOT NULL,           -- MemberRole: USER / ADMIN
    status             VARCHAR(10)  NOT NULL,           -- MemberStatus: PENDING / ACTIVE / WITHDRAWN
    privacy_agreed_at  DATETIME     NULL,               -- 개인정보 수집 동의 시각 (추가 정보 입력 때)
    created_at         DATETIME     NOT NULL,
    updated_at         DATETIME     NOT NULL,
    withdrawn_at       DATETIME     NULL,
    UNIQUE KEY uk_kakao (kakao_id)                      -- NULL은 여러 개 허용 (탈퇴 회원)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 담당 업종 (합의서 7-1)
CREATE TABLE member_industry (
    member_id       BIGINT       NOT NULL,
    industry_group  VARCHAR(30)  NOT NULL,              -- IndustryGroup
    PRIMARY KEY (member_id, industry_group),
    CONSTRAINT fk_member_industry_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Refresh 토큰 (원문은 저장하지 않고 SHA-256 해시만)
CREATE TABLE refresh_token (
    id          BIGINT    PRIMARY KEY AUTO_INCREMENT,
    member_id   BIGINT    NOT NULL,
    token_hash  CHAR(64)  NOT NULL,
    expires_at  DATETIME  NOT NULL,
    revoked_at  DATETIME  NULL,
    created_at  DATETIME  NOT NULL,
    UNIQUE KEY uk_token (token_hash),
    INDEX idx_member (member_id),
    CONSTRAINT fk_refresh_token_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
