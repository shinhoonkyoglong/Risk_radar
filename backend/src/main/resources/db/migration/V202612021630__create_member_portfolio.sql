-- =====================================================================
-- 담당 기업 (docs/service-design.md 1장, 합의서 7장·8장)
--   작성: 이승엽
--   - company.is_target = TRUE 인 기업만 넣는다 (PortfolioService에서 검사)
--   - 회원당 최대 50곳
--   - 탈퇴 시 MemberWithdrawalService가 지운다 (회원 행은 익명화만 하고 남기므로 FK CASCADE로는 안 지워짐)
-- =====================================================================

CREATE TABLE member_portfolio (
    member_id   BIGINT    NOT NULL,
    corp_code   CHAR(8)   NOT NULL,
    created_at  DATETIME  NOT NULL,                     -- 이 시각 이후 알림만 생성 (합의서 8장)
    PRIMARY KEY (member_id, corp_code),
    INDEX idx_corp (corp_code),                         -- 알림 생성 시 기업 → 담당자 조회
    CONSTRAINT fk_member_portfolio_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
