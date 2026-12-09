-- =====================================================================
-- 감사 로그 (docs/service-design.md 1장, 4장)
--   작성: 이승엽
--   - 개인정보를 넣지 않는다: 닉네임·IP·요청 본문 저장 안 함
--   - member 와 FK를 두지 않는다. 탈퇴한 회원도 익명 id로 남고, 기록 저장이 회원 처리에 묶이지 않도록
-- =====================================================================

CREATE TABLE audit_log (
    id             BIGINT        PRIMARY KEY AUTO_INCREMENT,
    member_id      BIGINT        NULL,                  -- 로그인 전 요청이면 NULL. 탈퇴 후에도 익명 ID로 남음
    action         VARCHAR(40)   NOT NULL,              -- AuditAction
    http_method    VARCHAR(10)   NOT NULL,
    request_uri    VARCHAR(300)  NOT NULL,              -- 쿼리스트링 제외
    target_id      VARCHAR(40)   NULL,                  -- corp_code, rule id, job name 등
    result_status  INT           NOT NULL,              -- HTTP 상태 코드
    created_at     DATETIME      NOT NULL,
    INDEX idx_member_time (member_id, created_at),
    INDEX idx_action_time (action, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
