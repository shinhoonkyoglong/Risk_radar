-- =====================================================================
-- 경계 테이블 초기 스키마 (인터페이스 합의서 2-3)
--   작성: 신훈교 / 리뷰: 이승엽
--   - classification_rule(4-2)과 서비스 전용 테이블(service-design.md)은 이승엽이 별도 마이그레이션으로 추가
--   - market_holiday 데이터는 별도 마이그레이션으로 넣는다
--   - 이미 병합된 이 파일은 수정하지 않는다. 변경은 새 V 파일로
--   - Batch 메타 테이블(V202611301700)보다 뒤 번호로 둔다: 이미 1700이 적용된 DB에도 순서대로 적용되도록
-- =====================================================================

-- 기업
CREATE TABLE company (
    corp_code       CHAR(8)      PRIMARY KEY,          -- DART 고유번호
    stock_code      VARCHAR(6)   NOT NULL,             -- 종목코드 (문자열, 근거 A)
    corp_name       VARCHAR(100) NOT NULL,
    market          VARCHAR(10)  NOT NULL,             -- Market
    industry_code   VARCHAR(10),                       -- DART 기업개황 induty_code (KSIC 코드, 자릿수는 기업마다 다를 수 있음)
    industry_name   VARCHAR(100),                      -- KSIC 코드표로 채운 업종명 (DART는 업종명을 주지 않음, 7-1)
    industry_group  VARCHAR(20),                       -- IndustryGroup (필터·담당 업종용 묶음, 7-1). 업종코드 없으면 NULL
    listing_status  VARCHAR(10)  NOT NULL,             -- ListingStatus (상장폐지 기업도 백테스트에 포함)
    delisted_date   DATE         NULL,
    fs_div          CHAR(3)      NULL,                 -- 기업 단위 고정 재무제표 구분 (CFS/OFS), 5-2 참고
    is_target       BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_at      DATETIME     NOT NULL,
    INDEX idx_stock_code (stock_code)                  -- UNIQUE 아님: 폐지 종목코드 재사용 가능성 대비
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 수집한 공시 (분류기 입력)
CREATE TABLE disclosure_staging (
    rcept_no          CHAR(14)     PRIMARY KEY,        -- DART 접수번호
    corp_code         CHAR(8)      NOT NULL,
    report_name       VARCHAR(300) NOT NULL,           -- 원본 제목
    title_normalized  VARCHAR(300) NOT NULL,           -- 연속 공백을 한 칸으로 정리한 제목 (근거 E)
    filer_name        VARCHAR(100) NOT NULL,           -- 제출인 (회사명 / 유가증권시장본부 / 코스닥시장본부)
    is_exchange       BOOLEAN      NOT NULL,           -- 거래소 공시 여부
    rcept_date        DATE         NOT NULL,
    collected_at      DATETIME     NOT NULL,
    classified_at     DATETIME     NULL,               -- 이승엽이 갱신
    INDEX idx_unclassified (classified_at),
    INDEX idx_corp_date (corp_code, rcept_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 위험 이벤트 (분류기 출력)
CREATE TABLE risk_event (
    id               BIGINT       PRIMARY KEY AUTO_INCREMENT,
    corp_code        CHAR(8)      NOT NULL,
    rcept_no         CHAR(14)     NOT NULL,            -- NOT NULL (유니크 키 중복 방지)
    event_type       VARCHAR(40)  NOT NULL,            -- EventType
    severity         VARCHAR(10)  NOT NULL,            -- Severity
    event_date       DATE         NOT NULL,            -- 사건 발생일. 정정 이벤트는 원 이벤트 날짜를 승계 (감쇠·타임라인 기준)
    disclosed_date   DATE         NOT NULL,            -- 이 행의 공시 접수일 (백테스트: 이 날부터 알 수 있음)
    status           VARCHAR(15)  NOT NULL,            -- EventStatus (현재 상태)
    status_effective_date DATE    NULL,                -- CORRECTED·WITHDRAWN이 된 날 = 정정·철회 공시 접수일 (처리 시각 아님)
    origin_rcept_no  CHAR(14)     NULL,                -- 정정·철회로 대체된 원 공시 접수번호 (4-3)
    rule_id          BIGINT       NULL,
    created_at       DATETIME     NOT NULL,
    updated_at       DATETIME     NOT NULL,
    UNIQUE KEY uk_event (rcept_no),                    -- 공시 1건 = 이벤트 최대 1개 (4-2). 재분류 시 이 키로 upsert
    INDEX idx_corp_date (corp_code, event_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 감사의견 (감사의견 API, 근거 D)
CREATE TABLE audit_opinion (
    corp_code       CHAR(8)      NOT NULL,
    fiscal_year     SMALLINT     NOT NULL,
    rcept_no        CHAR(14)     NOT NULL,             -- 사업보고서 접수번호
    opinion         VARCHAR(12)  NOT NULL,             -- AuditOpinion
    raw_opinion     VARCHAR(50)  NOT NULL,             -- 원본 값 (적정의견, 의견거절 …)
    disclosed_date  DATE         NOT NULL,             -- 접수번호 앞 8자리
    is_latest       BOOLEAN      NOT NULL,             -- 같은 사업연도 중 최신 (정정 사업보고서 대비)
    PRIMARY KEY (corp_code, fiscal_year, rcept_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- API 응답 한 건에 당기·전기·전전기 3개 연도가 같이 온다 (실제 확인).
-- 요청한 사업연도의 "(당기)" 행만 저장하고 전기·전전기 행은 버린다 (중복·과거 수정 방지).

-- 재무비율 (분기, 버전별 저장: 5-1 참고)
CREATE TABLE financial_ratio (
    corp_code            CHAR(8)       NOT NULL,
    fiscal_year          SMALLINT      NOT NULL,
    quarter              TINYINT       NOT NULL,       -- 1~4
    source_rcept_no      CHAR(14)      NOT NULL,       -- 원본 보고서 접수번호 (정정 시 새 버전)
    disclosed_date       DATE          NOT NULL,       -- 접수번호 앞 8자리. 백테스트는 이 날짜 기준
    is_latest            BOOLEAN       NOT NULL,       -- 같은 분기 중 최신 버전 여부 (서비스 화면은 이것만 사용)
    fs_div               CHAR(3)       NOT NULL,       -- CFS / OFS
    q4_derived           BOOLEAN       NOT NULL,       -- 4분기를 연간 − 3분기 누적으로 계산했는지 (근거 I)
    total_assets         DECIMAL(20,0),
    total_liabilities    DECIMAL(20,0),
    total_equity         DECIMAL(20,0),
    capital_stock        DECIMAL(20,0),                -- 자본금 (근거 J)
    revenue              DECIMAL(20,0),                -- 해당 분기 단독 값
    operating_income     DECIMAL(20,0),
    net_income           DECIMAL(20,0),
    debt_ratio           DECIMAL(9,2),                 -- %, 자본 ≤ 0이면 NULL (5-3)
    operating_margin     DECIMAL(9,2),                 -- %, 매출 0이면 NULL
    capital_impairment   VARCHAR(10),                  -- CapitalImpairment, 자본 데이터 없으면 NULL
    PRIMARY KEY (corp_code, fiscal_year, quarter, source_rcept_no),
    INDEX idx_latest (corp_code, is_latest)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 일별 주가
CREATE TABLE stock_price_daily (
    corp_code     CHAR(8)        NOT NULL,
    trade_date    DATE           NOT NULL,
    close_price   DECIMAL(15,0)  NOT NULL,
    volume        BIGINT,
    market_cap    DECIMAL(20,0),
    PRIMARY KEY (corp_code, trade_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 거래소 휴장일 (영업일 판단, 10장). 주말은 넣지 않고 평일 휴장일만 넣는다
CREATE TABLE market_holiday (
    holiday_date  DATE         PRIMARY KEY,
    name          VARCHAR(50)  NOT NULL                -- 예: 설날, 연말 휴장
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- 데이터는 Flyway 마이그레이션으로 넣는다 (모든 프로필 공통). 매년 거래소 발표 후 새 마이그레이션 파일로 다음 해를 추가

-- 리스크 점수 (일별)
-- 점수 Job은 매일 대상 기업 "전체"를 계산한다 (변경분만 계산하지 않음).
--   이벤트 감쇠·AUDIT_RUMOR 90일 만료·"최근 N개월" 기간·3개월 주가 하락률은 새 데이터 없이도 날짜만 지나면 바뀌기 때문.
--   → is_target = TRUE 인 기업은 base_date마다 반드시 1행 존재 (상장폐지 기업은 delisted_date 이후 계산 중단)
--   → base_date는 주말·휴장일을 포함한 **매일**(달력 기준). 감쇠·기간 만료가 날짜 단위로 진행되기 때문.
--     휴장일에는 주가 근거가 직전 영업일 주가로 계산된다 (ref_key의 기간 끝이 직전 영업일)
CREATE TABLE risk_score (
    corp_code      CHAR(8)      NOT NULL,
    base_date      DATE         NOT NULL,
    total_score    INT          NOT NULL,
    grade          VARCHAR(10)  NOT NULL,              -- RiskGrade
    prev_grade     VARCHAR(10)  NULL,                  -- 직전 base_date 행의 등급 (최초 계산이면 NULL)
    grade_changed  BOOLEAN      NOT NULL,
    rule_version   VARCHAR(20)  NOT NULL,              -- 점수 규칙 버전 (가중치 조정 추적)
    calculated_at  DATETIME     NOT NULL,
    PRIMARY KEY (corp_code, base_date),
    INDEX idx_grade_changed (base_date, grade_changed)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 기업별 최신 점수 요약 (서비스 목록·정렬·대시보드용, 기업당 1행)
-- 점수 Job이 risk_score를 쓰는 같은 트랜잭션에서 갱신한다.
-- 서비스는 목록 화면에서 risk_score의 "기업별 최신 행" 쿼리 대신 이 테이블을 company와 조인해 쓴다.
CREATE TABLE company_risk_latest (
    corp_code               CHAR(8)      PRIMARY KEY,
    base_date               DATE         NOT NULL,     -- 이 행이 반영한 risk_score 기준일
    total_score             INT          NOT NULL,
    grade                   VARCHAR(10)  NOT NULL,     -- RiskGrade
    prev_grade              VARCHAR(10)  NULL,
    last_grade_change_date  DATE         NULL,         -- 마지막으로 등급이 바뀐 base_date (F101 "등급 변동일순" 정렬)
    last_grade_change_from  VARCHAR(10)  NULL,         -- 그때 바뀌기 전 등급 (대시보드 "최근 등급 하락": 등급 순서로 비교)
    updated_at              DATETIME     NOT NULL,
    INDEX idx_score (total_score),
    INDEX idx_grade (grade),
    INDEX idx_grade_change (last_grade_change_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- 갱신 규칙
--   · base_date가 기존 값보다 같거나 최신일 때만 덮어쓴다 (과거 기준일 재실행이 최신 요약을 되돌리지 않도록)
--   · grade_changed = TRUE 이면 last_grade_change_date = base_date, last_grade_change_from = prev_grade
--   · 백테스트(backtest_score)는 이 테이블을 건드리지 않는다
--   · 요약이 의심되면 risk_score에서 언제든 다시 만들 수 있다 (파생 테이블)

-- 점수 근거
CREATE TABLE risk_score_reason (
    id              BIGINT        PRIMARY KEY AUTO_INCREMENT,
    corp_code       CHAR(8)       NOT NULL,
    base_date       DATE          NOT NULL,
    reason_type     VARCHAR(10)   NOT NULL,            -- ReasonType
    reason_code     VARCHAR(40)   NOT NULL,            -- ReasonCode
    risk_group      VARCHAR(30)   NOT NULL,            -- RiskGroup (6-2)
    measured_value  DECIMAL(20,4) NULL,
    threshold_value DECIMAL(20,4) NULL,
    base_score      INT           NOT NULL,            -- 규칙 원래 점수
    decay_factor    DECIMAL(3,2)  NOT NULL DEFAULT 1.00, -- 이벤트 경과 감쇠 (6개월 후 0.50)
    score           INT           NOT NULL,            -- base_score × decay_factor, 정수 반올림(HALF_UP) (예: 25 × 0.50 = 12.5 → 13)
    applied         BOOLEAN       NOT NULL,            -- 같은 그룹 최댓값이라 총점에 반영됐는지
    ref_rcept_no    CHAR(14)      NULL,                -- 공시·보고서 근거일 때
    ref_key         VARCHAR(40)   NULL,                -- 재무: 2026Q3 / 주가: 2026-08-27~2026-11-27
    INDEX idx_corp_date (corp_code, base_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 백테스트 실행 (서비스용 risk_score와 분리: 6-4)
CREATE TABLE backtest_run (
    id             BIGINT       PRIMARY KEY AUTO_INCREMENT,
    rule_version   VARCHAR(20)  NOT NULL,
    from_date      DATE         NOT NULL,
    to_date        DATE         NOT NULL,
    status         VARCHAR(10)  NOT NULL,              -- JobStatus
    detection_rate DECIMAL(5,2) NULL,                  -- 탐지율 %
    false_alarm_rate DECIMAL(5,2) NULL,                -- 오경보율 %
    avg_lead_days  INT          NULL,                  -- 부실 발생 평균 며칠 전 탐지
    created_at     DATETIME     NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE backtest_score (
    run_id         BIGINT       NOT NULL,
    corp_code      CHAR(8)      NOT NULL,
    base_date      DATE         NOT NULL,
    total_score    INT          NOT NULL,
    grade          VARCHAR(10)  NOT NULL,
    PRIMARY KEY (run_id, corp_code, base_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 배치 실행 이력
CREATE TABLE batch_job_log (
    id            BIGINT       PRIMARY KEY AUTO_INCREMENT,
    job_name      VARCHAR(50)  NOT NULL,
    status        VARCHAR(10)  NOT NULL,               -- JobStatus
    started_at    DATETIME     NOT NULL,
    ended_at      DATETIME     NULL,
    read_count    INT          NOT NULL DEFAULT 0,
    write_count   INT          NOT NULL DEFAULT 0,
    fail_count    INT          NOT NULL DEFAULT 0,
    message       VARCHAR(500) NULL,                   -- 실패·보류 사유
    INDEX idx_job_started (job_name, started_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
