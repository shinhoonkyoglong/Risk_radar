-- =====================================================================
-- AI 리스크 요약 (F217, docs/service-design.md 5-6)
--   작성: 이승엽
--   - 기업 + 점수 기준일마다 하나. 입력이 회원과 무관해서 회원끼리 같이 쓴다 (호출 비용 절약)
--   - 점수가 다시 계산돼 기준일이 바뀌면 새 행이 생긴다. 지난 행은 기록으로 둔다
--   - 메모·회원 정보는 입력에 넣지 않으므로 탈퇴 시 지울 것이 없다
-- =====================================================================

CREATE TABLE company_ai_summary (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    corp_code      CHAR(8)       NOT NULL,
    base_date      DATE          NOT NULL,                -- 요약에 쓴 점수 기준일
    content        TEXT          NOT NULL,                -- 요약 줄 (줄바꿈 구분)
    model          VARCHAR(60)   NOT NULL,                -- 응답한 모델
    input_tokens   INT           NULL,
    output_tokens  INT           NULL,
    created_at     DATETIME      NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_corp_base_date (corp_code, base_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
