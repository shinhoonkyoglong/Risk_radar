-- =====================================================================
-- 공시 이벤트 분류 규칙 (합의서 4-2), risk_event 상태 변경 공시 컬럼 (4-3)
--   작성: 이승엽
--   - 키워드는 JSON 배열. 공백·가운뎃점을 지운 형태로 비교한다 (EventClassifier)
--   - 초기 규칙은 다음 마이그레이션(V202612021410)에서 넣는다
-- =====================================================================

CREATE TABLE classification_rule (
    id               BIGINT       PRIMARY KEY AUTO_INCREMENT,
    name             VARCHAR(100) NOT NULL,                -- 관리자 화면 표시용 (예: "횡령·배임")
    include_keywords VARCHAR(500) NOT NULL,                -- JSON 배열. 모두 포함해야 일치 (AND)
    exclude_keywords VARCHAR(500) NULL,                    -- JSON 배열. 하나라도 포함되면 불일치 (OR)
    filer_condition  VARCHAR(10)  NOT NULL DEFAULT 'ANY',  -- FilerCondition: ANY / EXCHANGE / COMPANY
    event_type       VARCHAR(40)  NOT NULL,                -- EventType
    severity         VARCHAR(10)  NOT NULL,                -- Severity (EventType 기본 심각도와 다르게 줄 수 있음)
    priority         INT          NOT NULL,                -- 클수록 우선
    enabled          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       DATETIME     NOT NULL,
    updated_at       DATETIME     NOT NULL,
    updated_by       BIGINT       NULL                     -- 수정한 관리자 member_id (화면 표시용)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 이벤트를 CORRECTED·WITHDRAWN으로 바꾼 정정·철회 공시. 재분류할 때 같은 철회를 두 번 적용하지 않고,
-- 그 공시의 효과만 되돌리기 위해 쓴다 (4-4 재분류). 관리자 검수 화면에서 근거 공시 링크로도 쓴다
ALTER TABLE risk_event
    ADD COLUMN status_rcept_no CHAR(14) NULL AFTER status_effective_date,
    ADD INDEX idx_status_rcept (status_rcept_no);
