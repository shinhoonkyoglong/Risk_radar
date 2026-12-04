-- =====================================================================
-- 알림 (합의서 8장)
--   작성: 이승엽
--   - 중복 방지: 같은 회원에게 같은 근거(ref_key)로 한 번만
--   - 탈퇴 시 MemberWithdrawalService가 지운다 (회원 행은 익명화만 하고 남기므로 FK CASCADE로는 안 지워짐)
-- =====================================================================

CREATE TABLE notification (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    member_id   BIGINT       NOT NULL,
    type        VARCHAR(20)  NOT NULL,                  -- NotificationType: GRADE_DOWN / RISK_EVENT
    corp_code   CHAR(8)      NOT NULL,
    ref_key     VARCHAR(20)  NOT NULL,                  -- GRADE_DOWN: base_date / RISK_EVENT: rcept_no
    title       VARCHAR(200) NOT NULL,                  -- 생성 시점 문구 고정
    read_at     DATETIME     NULL,
    created_at  DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notification (member_id, type, corp_code, ref_key),
    INDEX idx_member_unread (member_id, read_at),
    CONSTRAINT fk_notification_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
