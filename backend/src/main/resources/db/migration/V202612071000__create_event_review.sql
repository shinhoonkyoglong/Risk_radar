-- =====================================================================
-- 확인 필요(NEEDS_REVIEW) 이벤트에 대한 관리자 결정 (합의서 4-3, 9장 / F214)
--   작성: 이승엽
--   - risk_event에 상태를 하나 더 만들지 않고 결정을 따로 둔다. 점수 계산(ScoreCalculator)은 그대로 둔다
--   - 분류기가 같은 공시를 다시 처리해도(재분류) 이 결정을 따른다
--       ACTIVATE: 원 공시를 못 찾은 정정 공시를 새 이벤트로 인정 → ACTIVE
--       DISMISS : 이벤트로 보지 않음 → risk_event 행을 지운다
--   - 재분류로 원 공시가 찾아지면 결정과 상관없이 정상 처리(정정 연결·철회)한다
-- =====================================================================

CREATE TABLE event_review (
    rcept_no     CHAR(14)    PRIMARY KEY,              -- 검토한 공시 (risk_event.rcept_no)
    decision     VARCHAR(10) NOT NULL,                 -- ReviewDecision: ACTIVATE / DISMISS
    reviewed_by  BIGINT      NULL,                     -- 결정한 관리자 member_id (화면 표시용, 탈퇴해도 남는다)
    reviewed_at  DATETIME    NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
