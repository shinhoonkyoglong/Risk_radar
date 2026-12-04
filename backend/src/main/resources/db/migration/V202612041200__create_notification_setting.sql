-- =====================================================================
-- 알림 설정 (docs/service-design.md 1장, 합의서 8장)
--   작성: 이승엽
--   - 설정을 바꾼 적 없는 회원은 행이 없다. 이때 기본값은 NotificationSetting.DEFAULT (아래 DEFAULT와 같다)
--   - 탈퇴 시 MemberWithdrawalService가 지운다 (회원 행은 익명화만 하고 남기므로 FK CASCADE로는 안 지워짐)
-- =====================================================================

CREATE TABLE notification_setting (
    member_id            BIGINT    NOT NULL,
    grade_down_enabled   BOOLEAN   NOT NULL DEFAULT TRUE,    -- 등급 하락 알림
    high_event_enabled   BOOLEAN   NOT NULL DEFAULT FALSE,   -- HIGH 위험 이벤트 알림 (CRITICAL은 항상 켜짐)
    updated_at           DATETIME  NOT NULL,
    PRIMARY KEY (member_id),
    CONSTRAINT fk_notification_setting_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
