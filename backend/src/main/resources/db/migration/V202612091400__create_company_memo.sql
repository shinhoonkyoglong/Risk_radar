-- =====================================================================
-- 기업 메모 (F215, docs/service-design.md 1장·5-4)
--   작성: 이승엽
--   - 작성한 회원만 본다. company.is_target = TRUE 인 기업만 (MemoService에서 검사)
--   - 탈퇴 시 MemberWithdrawalService가 지운다 (회원 행은 익명화만 하고 남기므로 FK CASCADE로는 안 지워짐)
-- =====================================================================

CREATE TABLE company_memo (
    id          BIGINT         NOT NULL AUTO_INCREMENT,
    member_id   BIGINT         NOT NULL,
    corp_code   CHAR(8)        NOT NULL,
    content     VARCHAR(1000)  NOT NULL,                -- 앞뒤 공백을 지우고 저장. 1~1000자
    created_at  DATETIME       NOT NULL,
    updated_at  DATETIME       NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_member_corp (member_id, corp_code, created_at),  -- 기업 상세의 내 메모 목록
    CONSTRAINT fk_company_memo_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
