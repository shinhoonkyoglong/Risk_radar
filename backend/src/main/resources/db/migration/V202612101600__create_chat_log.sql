-- =====================================================================
-- AI 챗봇 기록 (F218, docs/service-design.md 5-7)
--   작성: 이승엽
--   성공한 질문만 남기고, 하루 사용 한도도 이 기록으로 센다.
--   회원이 직접 쓴 글이라 탈퇴 시 같이 삭제한다 (3장).
-- =====================================================================
CREATE TABLE chat_log (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    member_id      BIGINT        NOT NULL,
    question       TEXT          NOT NULL,              -- 이번 질문 (이전 대화는 남기지 않음)
    answer         TEXT          NOT NULL,
    tool_calls     JSON          NOT NULL,              -- 실행한 도구 이름·입력·오류 여부 (품질 점검용)
    model          VARCHAR(60)   NOT NULL,              -- 실제로 응답한 모델
    input_tokens   INT           NULL,                  -- 모든 라운드 합
    output_tokens  INT           NULL,
    created_at     DATETIME      NOT NULL,
    PRIMARY KEY (id),
    KEY idx_chat_log_member_created (member_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
