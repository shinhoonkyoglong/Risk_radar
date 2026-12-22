# 인터페이스 합의서 (최종안)

> 리스크레이더(가제): 이승엽(서비스·이벤트 분류) ↔ 신훈교(파이프라인·관리자)
> 이승엽 초안 + 신훈교 초안(실제 API 호출 결과 근거) + 상호 리뷰를 합친 버전입니다.
> 1주차 첫날 회의에서 **12장 "회의에서 정할 것"**만 결정하고 확정합니다. 확정 후 변경은 **상대 리뷰가 있는 MR**로만 합니다.

---

## 0. 요약

| # | 접점 | 결정 |
|---|---|---|
| 1 | 경계 테이블 | 2장 스키마. 테이블마다 쓰는 사람은 한 명 |
| 2 | 공통 코드 | `common` 패키지 Enum, DB에는 문자열 코드 저장 |
| 3 | 이벤트 분류 | `disclosure_staging` 테이블 기반 연결. **Classifier(순수 함수) + Resolver(DB, 정정·철회 처리)** |
| 4 | 수집 대상 기업 | seed CSV로 고정. 담당 기업은 대상 기업 안에서만 선택 |
| 5 | 알림 | 등급 하락은 점수 Job 종료 후, 위험 이벤트는 **분류 직후** Spring 이벤트 → 서비스가 담당자별 알림 생성 (8장) |
| 6 | 점수 근거 | 구조화된 값 + **위험 그룹별 최댓값만 반영**(이중 계산 방지) |
| 7 | 관리자 기능 | `/api/admin/**`, 보안 설정은 이승엽, 배치 API는 신훈교 |
| 8 | 데이터 신선도 | 상태 API 하나로 수집 시각 + **데이터 기준일** 제공 |
| 9 | 공통 기반 | 단일 Spring Boot + 패키지 분리, Flyway(타임스탬프 버전), KST 고정 |

---

## 1. 근거: 실제 데이터에서 확인한 사실

> 2026-11-27 DART·금융위 API 호출 결과 (`verify/check_data.py`, `verify/output/`)

| # | 확인한 사실 | 반영 위치 |
|---|---|---|
| A | KIND 엑셀에서 종목코드 `009140`이 `9140`으로 앞자리 0이 사라짐 | 코드는 항상 문자열 (11장) |
| B | 2020년에 있다가 사라진 종목 310개에 합병·우선주도 섞여 있음 | 기업 식별자는 DART 고유번호 (2장) |
| C | 금융위 주가 API는 상장폐지 종목도 과거 시세 조회 가능, 하루 1회 호출로 전 종목 수신 | 주가는 일자별 전체 수집 (2장) |
| D | 감사의견 API 값이 `적정` / `적정의견`으로 섞이고, `None` 행·줄바꿈이 있음. 실제 의견거절 기업은 `의견거절`로 나옴 | `audit_opinion` 테이블 + 표준 코드 (2장, 3장) |
| E | 거래소 공시(제출인: 유가증권시장본부·코스닥시장본부)에 위험 신호가 몰려 있음. 제목은 `제목 + 여러 칸 공백 + (사유)` 형태 | `filer_name`, `title_normalized` (2장) |
| F | 삼성전자가 "최대주주등소유주식변동신고서"를 매달 냄 | 분류 규칙에 제외 키워드 (4장) |
| G | 감사 시즌에 "조회공시요구 (감사의견 비적정설)"이 감사보고서보다 먼저 나옴 | `AUDIT_RUMOR` (3장) |
| H | 최근 관리종목 다수가 시가총액·주가 미달 사유 | `MANAGED_WARNING`은 LOW (3장) |
| I | 분기보고서는 해당 분기 값 + 누적 값, 사업보고서는 연간 값만 | 4분기 = 연간 − 3분기 누적 (2장) |
| J | 재무 API 응답에 보고서 접수번호가 있고 앞 8자리가 공시일. `자본금` 계정 포함 | `disclosed_date`, 부분·완전 자본잠식 구분 (2장) |

> 2026-11-30 정정·철회 공시 6개월치 조사 (주요사항보고서 + 거래소 공시 25,242건, `verify/check_corrections.py`, 신훈교)

| # | 확인한 사실 | 반영 위치 |
|---|---|---|
| K | 정정 공시 6,167건의 접두어: `[기재정정]` 5,910 / `[첨부정정]` 255 / `[정정명령부과]` 2 (겹쳐 붙기도 함). 이와 별도로 `[첨부추가]` 52건 | 정정 접두어 목록 (4-3) |
| L | 원 공시 → 정정까지 중앙값 37일, 90일 이내 79%. 위험 유형별 90일 이내: 유상증자 86%, 전환사채 77%, 최대주주변경 79%, 소송 85%, 회생 67%. 원 공시를 180일 전까지 볼 수 있는 정정 중 34%가 90~180일 사이 | 연결 기간 365일 (4-3) |
| M | 같은 제목의 원 공시 후보가 2개 이상인 정정이 33% (위험 유형만 36%). 대부분 몇 주 간격이고, 비고 `정` 표시는 후보 모두에 붙어 있어 구분이 안 됨 | 가장 최근 후보와 연결 + 알려진 한계 (4-3, 13장) |
| N | 철회는 비고 `철` 표시로 식별할 수 없음 (0건). 회사가 `기타주요경영사항(<원 공시명>철회)` 형태로 낸다 (6개월 시장 전체 69건). 제목에 `취소`가 든 공시는 대부분 취소소송 | 제목 기반 철회 식별 (4-3) |
| O | 거래소 `불성실공시법인지정(예고)(공시번복)` 공시가 6개월에 약 40건. `불성실공시법인미지정`도 있음 | `UNFAITHFUL_DISCLOSURE` (3장) |

### 데이터 출처

| 출처 | 용도 | 수집 방식 | 비고 |
|---|---|---|---|
| DART OpenAPI | 기업 개황, 공시 목록, 재무, 감사의견 | API (일 2만 건 한도) | |
| 금융위원회 주식시세정보 (공공데이터포털) | 일별 주가 | API (일 1만 건 한도, 하루 1회 전 종목) | 2020년 이후, 공공누리 제4유형(출처표시·비영리·변경금지) |
| **KIND (한국거래소 기업공시채널)** | 관리종목·상장폐지 기업 목록 → **백테스트 정답 라벨과 대상 기업 선정에만 사용** | 엑셀 수작업 다운로드 | 이용 조건 확인 필요. 원본 재배포·화면 노출 안 함 |

---

## 2. 경계 테이블

### 2-1. 테이블별 소유권

| 테이블 | 쓰기 | 읽기 |
|---|---|---|
| `company` | 신훈교 | 양쪽 |
| `disclosure_staging` | 신훈교 (수집), 이승엽 (`classified_at`만) | 이승엽 |
| `risk_event` | **이승엽** (분류기) | 양쪽 |
| `audit_opinion` | 신훈교 | 양쪽 |
| `financial_ratio` | 신훈교 | 양쪽 |
| `stock_price_daily` | 신훈교 | 양쪽 |
| `market_holiday` | 신훈교 (Flyway) | 양쪽 |
| `risk_score` | 신훈교 | 양쪽 |
| `company_risk_latest` | 신훈교 (점수 Job) | 이승엽 (목록·대시보드) |
| `risk_score_reason` | 신훈교 | 이승엽 |
| `batch_job_log` | 신훈교 | 양쪽 |
| `backtest_run`, `backtest_score` | 신훈교 | 신훈교 (발표·관리자 화면) |
| `classification_rule` | 이승엽 | 이승엽 |
| `member`, `member_portfolio`, `member_industry`, `notification`, `notification_setting`, `refresh_token`, `audit_log` | 이승엽 | 이승엽 |

> 서비스 전용 테이블의 스키마와 인증·탈퇴·감사 로그 규칙은 [서비스 설계](service-design.md)에 둔다 (알림은 8장).

### 2-2. 공통 규칙
- 기업 식별자는 **`corp_code`** (DART 고유번호, 8자리). 종목코드는 속성으로만 사용 (근거 B)
- 계산할 수 없는 값은 0이 아니라 **NULL** ("0"과 "모름"을 구분)
- 모든 Job은 **자연 키 기반 upsert**로 멱등성 보장

### 2-3. 스키마

```sql
-- 기업
CREATE TABLE company (
    corp_code       CHAR(8)      PRIMARY KEY,          -- DART 고유번호
    stock_code      VARCHAR(6)   NOT NULL,             -- 종목코드 (문자열, 근거 A)
    corp_name       VARCHAR(100) NOT NULL,
    market          VARCHAR(10)  NOT NULL,             -- Market
    industry_code   VARCHAR(10),                       -- DART 기업개황 induty_code (KSIC 코드, 자릿수는 기업마다 다를 수 있음)
    industry_name   VARCHAR(100),                      -- KSIC 코드표로 채운 업종명 (DART는 업종명을 주지 않음, 7-1)
    industry_group  VARCHAR(30),                       -- IndustryGroup (필터·담당 업종용 묶음, 7-1). 업종코드 없으면 NULL. V202612021050에서 20→30 (SEMICONDUCTOR_ELECTRONICS 25자)
    listing_status  VARCHAR(10)  NOT NULL,             -- ListingStatus (상장폐지 기업도 백테스트에 포함)
    delisted_date   DATE         NULL,
    fs_div          CHAR(3)      NULL,                 -- 기업 단위 고정 재무제표 구분 (CFS/OFS), 5-2 참고
    is_target       BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_at      DATETIME     NOT NULL,
    INDEX idx_stock_code (stock_code)                  -- UNIQUE 아님: 폐지 종목코드 재사용 가능성 대비
);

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
);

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
    status_rcept_no  CHAR(14)     NULL,                -- CORRECTED·WITHDRAWN으로 바꾼 정정·철회 공시 접수번호 (V202612021400 추가, 4-4 재분류)
    origin_rcept_no  CHAR(14)     NULL,                -- 정정·철회로 대체된 원 공시 접수번호 (4-3)
    rule_id          BIGINT       NULL,
    created_at       DATETIME     NOT NULL,
    updated_at       DATETIME     NOT NULL,
    UNIQUE KEY uk_event (rcept_no),                    -- 공시 1건 = 이벤트 최대 1개 (4-2). 재분류 시 이 키로 upsert
    INDEX idx_corp_date (corp_code, event_date)
);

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
);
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
);

-- 일별 주가
CREATE TABLE stock_price_daily (
    corp_code     CHAR(8)        NOT NULL,
    trade_date    DATE           NOT NULL,
    close_price   DECIMAL(15,0)  NOT NULL,
    volume        BIGINT,
    market_cap    DECIMAL(20,0),
    PRIMARY KEY (corp_code, trade_date)
);

-- 거래소 휴장일 (영업일 판단, 10장). 주말은 넣지 않고 평일 휴장일만 넣는다
CREATE TABLE market_holiday (
    holiday_date  DATE         PRIMARY KEY,
    name          VARCHAR(50)  NOT NULL                -- 예: 설날, 연말 휴장
);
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
);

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
);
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
);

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
);

CREATE TABLE backtest_score (
    run_id         BIGINT       NOT NULL,
    corp_code      CHAR(8)      NOT NULL,
    base_date      DATE         NOT NULL,
    total_score    INT          NOT NULL,
    grade          VARCHAR(10)  NOT NULL,
    PRIMARY KEY (run_id, corp_code, base_date)
);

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
);
```

---

## 3. 공통 코드

- 위치: `common` 패키지 Enum / DB 저장: `@Enumerated(EnumType.STRING)` (순서 번호 저장 금지)
- 코드 추가는 자유, **삭제·이름 변경은 상대와 합의**

| Enum | 코드 | 의미 |
|---|---|---|
| `RiskGrade` | `NORMAL` / `WATCH` / `CAUTION` / `DANGER` | 정상(0~19) / 관심(20~39) / 주의(40~59) / 위험(60+) |
| `Market` | `KOSPI` / `KOSDAQ` | |
| `ListingStatus` | `LISTED` / `DELISTED` | |
| `Severity` | `CRITICAL` / `HIGH` / `MEDIUM` / `LOW` | |
| `EventStatus` | `ACTIVE` / `CORRECTED` / `WITHDRAWN` / `NEEDS_REVIEW` | 유효 / 정정되어 대체됨 / 철회됨 / 확인 필요 |
| `ReasonType` | `FINANCIAL` / `EVENT` / `MARKET` | |
| `JobStatus` | `RUNNING` / `SUCCESS` / `FAILED` / `HELD` | HELD = 품질 게이트로 반영 보류 |
| `AuditOpinion` | `CLEAN` / `QUALIFIED` / `ADVERSE` / `DISCLAIMER` | 적정 / 한정 / 부적정 / 의견거절 |
| `CapitalImpairment` | `NONE` / `PARTIAL` / `FULL` | 없음 / 부분(자본총계 < 자본금) / 완전(자본총계 ≤ 0) |
| `IndustryGroup` | `SEMICONDUCTOR_ELECTRONICS` / `AUTO_PARTS` / `CHEMICAL_MATERIAL` / `BIO_PHARMA` / `STEEL_METAL` / `MACHINERY` / `CONSTRUCTION` / `FOOD_BEVERAGE` / `CONSUMER_RETAIL` / `IT_SOFTWARE` / `MEDIA_ENTERTAINMENT` / `TRANSPORT_LOGISTICS` / `ENERGY_UTILITY` / `HOLDING` / `ETC` | 업종 묶음 (7-1). 초안이며 실제 대상 기업 분포를 보고 조정 |

### 감사의견 원본 → 표준 코드 (근거 D)

| 원본 값 | 코드 |
|---|---|
| 적정, 적정의견 | `CLEAN` |
| 한정, 한정의견 | `QUALIFIED` |
| 부적정, 부적정의견 | `ADVERSE` |
| 의견거절, 거절 | `DISCLAIMER` |
| None, 빈 값 | 행 무시 |
| 짧은 검토의견 (예: `예외사항 없음(검토)`) | 행 무시 (감사의견이 아님, 경고도 남기지 않음) |
| 그 외 | 저장하지 않고 `batch_job_log`에 경고 기록 (규칙 추가 후 재처리) |

- 짧은 값에 표시가 붙어 오면(`적정(별도,연결)`, `별도 : 적정 연결 : 한정`) 의견 단어를 찾아 가장 나쁜 것으로 본다
- 감사보고서 문장으로 오면 핵심 표현으로 판단한다: `의견거절`·`의견을 표명하지 않` → `DISCLAIMER`, `부적정` → `ADVERSE`, `한정의견`·`제외하고는` → `QUALIFIED`, `공정하게 표시하고 있습니다`·`적정하게 표시` → `CLEAN`
- 아직 판단하지 않는 실제 값: `공정`(뜻이 애매), 회계법인 이름이 의견 칸에 온 경우. 경고로 남는다

### `EventType` (공시 제목 기반)

| 코드 | 의미 | 실제 제목 예시 | 기본 심각도 |
|---|---|---|---|
| `REHABILITATION` | 회생·파산 | 회생절차개시신청 | CRITICAL |
| `DEFAULT_ON_DEBT` | 부도·채무 불이행 | | CRITICAL |
| `DELISTING_CAUSE` | 상장폐지 사유 발생 | 주권매매거래정지 (상장폐지사유 발생) | CRITICAL |
| `AUDIT_RUMOR` | 감사의견 비적정설 | 조회공시요구(풍문또는보도) (감사의견 비적정설) | HIGH |
| `LISTING_REVIEW` | 상장적격성 실질심사 | 기타시장안내 (상장적격성 실질심사 대상 결정) | HIGH |
| `MANAGED_STOCK` | 관리종목 지정 (재무·감사 사유) | 관리종목지정 | HIGH |
| `CAPITAL_IMPAIRMENT_DISCLOSURE` | 자본잠식 공시 | …완전자본잠식사실발생 | HIGH |
| `EMBEZZLEMENT` | 횡령·배임 | 횡령ㆍ배임혐의발생 | HIGH |
| `TRADING_HALT` | 매매거래 정지 (투자자 보호·풍문 사유) | 주권매매거래정지(투자자보호). 중요내용공시·무상증자·액면분할 같은 기술적 정지는 제외 | MEDIUM |
| `MAJOR_SHAREHOLDER_CHANGE` | 최대주주 변경 | 최대주주변경 | MEDIUM |
| `CAPITAL_INCREASE` | 유상증자 결정 | 유상증자결정 | MEDIUM |
| `CONVERTIBLE_BOND` | 전환사채 등 발행 | 전환사채권발행결정 | MEDIUM |
| `LAWSUIT` | 소송 제기 | 소송등의제기 | MEDIUM |
| `MANAGED_WARNING` | 관리종목 지정 우려 (시총·주가 미달) | 기타시장안내(관리종목지정우려종목) (시가총액 200억원 미달) | LOW (근거 H) |
| `UNFAITHFUL_DISCLOSURE` | 불성실공시법인 지정·지정예고 (거래소 제재) | 불성실공시법인지정(공시번복) | MEDIUM (근거 O) |

- 감사의견 자체는 `EventType`이 아니라 **`audit_opinion` 테이블**로 받는다 (공시 제목보다 정확, 근거 D)
- 매매거래 정지 공시는 괄호 안 사유를 보고 `DELISTING_CAUSE` 등 더 구체적인 유형을 우선 적용
- `UNFAITHFUL_DISCLOSURE`는 거래소 공시(`filer_condition = EXCHANGE`)만, 규칙 두 개로 나눈다
  - `불성실공시법인지정` → MEDIUM / `불성실공시법인지정예고` → **LOW** (규칙의 `severity`로 지정)
  - `불성실공시법인지정예고` 제목 안에 `불성실공시법인지정`이 그대로 들어 있으므로, **지정(MEDIUM) 규칙에 제외 키워드 `예고`**를 넣어 예고 공시에는 예고(LOW) 규칙만 걸리게 한다 (priority에 기대지 않고 규칙끼리 겹치지 않게)
  - `불성실공시법인미지정`은 지정하지 않는다는 뜻이므로 두 규칙 모두 **제외 키워드 `미지정`**으로 반드시 뺀다

    | 규칙 | 포함 키워드 | 제외 키워드 | 심각도 |
    |---|---|---|---|
    | 불성실공시 지정 | `불성실공시법인지정` | `예고`, `미지정` | MEDIUM |
    | 불성실공시 지정예고 | `불성실공시법인지정예고` | `미지정` | LOW |

  - 벌점이 쌓이면 상장적격성 실질심사로 이어질 수 있어 선행 신호로 본다. 점수는 백테스트를 보고 정한다
- 근거 코드는 유형마다 하나(`EVENT_UNFAITHFUL_DISCLOSURE`)라 코드만으로는 지정·예고를 구분할 수 없다. 그래서 **이벤트 점수는 `(ReasonCode, Severity)` 조합으로 정한다** (12장 4번). 점수 엔진은 `risk_event.severity`를 함께 읽는다

### `ReasonCode`

| 코드 | 영역 | 위험 그룹 | 의미 |
|---|---|---|---|
| `DEBT_RATIO_OVER` | FINANCIAL | `LEVERAGE` | 부채비율 기준 초과 |
| `CONSECUTIVE_OPERATING_LOSS` | FINANCIAL | `PROFITABILITY` | 연속 영업손실 |
| `CAPITAL_IMPAIRMENT_PARTIAL` | FINANCIAL | `CAPITAL` | 부분 자본잠식 |
| `CAPITAL_IMPAIRMENT_FULL` | FINANCIAL | `CAPITAL` | 완전 자본잠식 |
| `AUDIT_NON_CLEAN` | EVENT | `AUDIT` | 감사의견 비적정 (`audit_opinion`) |
| `EVENT_<EventType>` | EVENT | 6-2 표 | 이벤트 발생 (예: `EVENT_EMBEZZLEMENT`) |
| `PRICE_DROP_3M` | MARKET | `MARKET` | 3개월 주가 하락률 기준 초과 |
| `MARKET_CAP_DROP` | MARKET | `MARKET` | 시가총액 급감 |
| `FUNDING_REPEAT` | EVENT | `FUNDING_REPEAT` | 최근 1년 전환사채·유상증자·최대주주 변경 3건 이상 (점수 규칙 v2) |

---

## 4. 이벤트 분류 연결

### 4-1. 구조: 테이블 기반 + 두 단계 분리 (모두 이승엽)

```
disclosure_staging (classified_at IS NULL)
   │
   ▼
EventClassifier  ── 순수 함수: 공시 1건 + 규칙 목록 → 이벤트 후보 0~1개 (DB 접근 없음, 단위 테스트 대상)
   │
   ▼
EventResolver    ── DB 사용: 후보를 신규 저장 / 정정 갱신 / 철회 무효 처리
   │
   ▼
risk_event, disclosure_staging.classified_at 갱신
```

```java
// common 패키지 (1주차)
public interface EventClassificationService {
    /** classified_at이 NULL인 공시를 분류해 risk_event에 반영하고 classified_at을 갱신한다. */
    ClassificationSummary classifyPending();

    /** 기간 내 공시를 다시 분류한다. (규칙 변경 시 관리자 재분류) */
    ClassificationSummary reclassify(LocalDate from, LocalDate to);
}

public record ClassificationSummary(int total, int classified, int needsReview, int skipped) {}
```

### 4-2. 분류 규칙 (`classification_rule`)

**공시 1건 = 이벤트 최대 1개.** 여러 규칙에 걸리면 `priority`가 가장 높은 규칙 하나만 적용한다.
- 이유: 위험 공시는 대부분 한 가지 사건이고, 겹치는 경우(예: `주권매매거래정지 (상장폐지사유 발생)` → `TRADING_HALT` + `DELISTING_CAUSE`)는 더 구체적인 유형 하나가 맞다 (3장)
- 정정 공시의 원 공시 연결(4-3)이 1:1이 되고, 재분류 때 유형이 바뀌어도 `rcept_no` 하나로 덮어쓸 수 있다 (옛 유형 행이 남지 않음)
- priority가 같으면 `id`가 작은 규칙 우선, 이 경우 분류 로그에 경고

```sql
CREATE TABLE classification_rule (
    id               BIGINT       PRIMARY KEY AUTO_INCREMENT,
    name             VARCHAR(100) NOT NULL,            -- 관리자 화면 표시용 (예: "횡령·배임")
    include_keywords VARCHAR(500) NOT NULL,            -- JSON 배열. 모두 포함해야 일치 (AND)
    exclude_keywords VARCHAR(500) NULL,                -- JSON 배열. 하나라도 포함되면 불일치 (OR)
    filer_condition  VARCHAR(10)  NOT NULL DEFAULT 'ANY', -- FilerCondition: ANY / EXCHANGE / COMPANY
    event_type       VARCHAR(40)  NOT NULL,            -- EventType
    severity         VARCHAR(10)  NOT NULL,            -- Severity (EventType 기본 심각도와 다르게 줄 수 있음)
    priority         INT          NOT NULL,            -- 클수록 우선
    enabled          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       DATETIME     NOT NULL,
    updated_at       DATETIME     NOT NULL,
    updated_by       BIGINT       NULL                 -- 수정한 관리자 member_id (audit_log와 별개로 화면 표시용)
);
```

**일치 판단 (EventClassifier)**
- 비교 대상은 `title_normalized`에서 다시 **공백과 가운뎃점(`ㆍ`, `·`, `•` 등)을 모두 지운** 문자열. 키워드도 같은 방식으로 정리해서 저장 (예: `횡령ㆍ배임` = `횡령·배임` = `횡령 배임` → `횡령배임`)
  - 가운뎃점을 하나로 통일하지 않고 지운 이유: `횡령 배임`(공백)과 `횡령ㆍ배임`(가운뎃점)이 같아지려면 둘 다 지워야 한다
- `정정명령부과(…제출주요사항보고서(전환사채권발행결정))`처럼 대괄호 없이 오는 금융감독원 정정명령은 이벤트로 보지 않는다 (안에 원 공시명이 있어 규칙에 걸리므로 먼저 뺀다). 실제 정정 보고서는 `[기재정정]`으로 따로 들어온다
- **초기 규칙 34개** (`V202612021410__seed_classification_rule.sql`): 대상 기업 249곳의 2019-01 ~ 2026-12 공시 제목 89,698건에 돌려 보고 정했다. 이벤트 약 5,500건(6%)
  - 회사·거래소가 같은 사건을 따로 공시하면(예: 회사 `회생절차개시신청` + 거래소 `주권매매거래정지기간변경(회생절차개시신청)`) 이벤트가 2개 생긴다. 같은 유형이라 위험 그룹(6-2)에서 하나만 반영된다
  - 공통 제외 키워드: `종속회사`·`자회사`(자회사 공시), `피보증`·`출자법인`, `답변`(조회공시 답변), `해소`·`기각`·`취하`·`해제` 등 반대 의미
  - 거래소 후속 안내(`…기한안내`, `…절차미진행`, `…제외결정` 등)는 빼고, 사건이 생긴 공시만 잡는다
- 제목 앞 대괄호 접두어(`[기재정정]` 등)는 떼고 비교하고, 뗀 접두어는 후보에 담아 Resolver로 넘긴다 (4-3)
- OR 조건은 규칙을 여러 개로 나눈다 (예: "회생절차개시신청", "파산신청" → 규칙 2개, 같은 `event_type`)
- `filer_condition`: `EXCHANGE` = `is_exchange = TRUE`인 거래소 공시만, `COMPANY` = 회사 제출 공시만
  - 예: `관리종목지정`은 거래소 공시만 (`EXCHANGE`), `횡령ㆍ배임혐의발생`은 둘 다 (`ANY`)
- 제외 키워드 예: `최대주주` 규칙에서 `소유주식변동신고서` 제외 (근거 F)

**규칙 관리**
- 초기 규칙은 Flyway 마이그레이션(`V…__seed_classification_rule.sql`)으로 넣는다. 로컬 전용 seed가 아니라 모든 프로필 공통
- 규칙 수정 후 과거 공시에 반영하려면 관리자가 `reclassify(from, to)`를 실행한다 (자동 재분류 안 함)
- `FilerCondition` Enum은 `classifier` 패키지 안에만 둔다 (경계 밖에서 안 씀)

### 4-3. 정정·철회 처리 (EventResolver)

**정정** (근거 K·L·M)
- 정정 공시는 **새 접수번호**로 들어오므로 원 공시를 찾아 연결한다.
- 정정 접두어: `[기재정정]`, `[첨부정정]`, `[첨부추가]`, `[정정명령부과]`. 여러 개가 겹쳐 붙을 수 있으므로 앞에서부터 모두 뗀다
- 원 공시 찾는 규칙: **같은 기업 + 같은 이벤트 유형 + 접두어를 뗀 제목이 같음 + 365일 이내** 중 **접수번호가 바로 앞인(가장 최근)** `ACTIVE` 이벤트
  - 기간을 90일에서 365일로 늘린 이유: 90일로 자르면 정정 3건 중 1건이 연결에 실패한다 (근거 L). 대상이 250개사라 탐색 비용은 문제없다
  - 상한을 두는 이유: 같은 제목을 해마다 내는 공시가 오래전 공시에 연결되지 않도록
  - 같은 제목 후보가 여러 개면 가장 최근 것과 연결한다 (근거 M). 실제 원 공시가 더 오래된 쪽이어도 구분할 방법이 없다. 같은 유형은 위험 그룹(6-2)에서 최댓값 하나만 반영되므로 총점 영향은 작고, 감쇠 시작일이 조금 달라질 수 있다 (13장)
  - 찾으면: 원 이벤트 `CORRECTED`, 새 이벤트 `ACTIVE` + `origin_rcept_no` 기록
    - 새 이벤트의 `event_date`는 **원 이벤트 날짜를 승계** (감쇠가 다시 시작되거나 타임라인에 늦게 보이지 않도록)
    - 새 이벤트의 `disclosed_date`는 정정 공시 접수일
  - 못 찾으면: 새 이벤트 `NEEDS_REVIEW` → 관리자 검수 목록
    - 관리자가 결정하면(9-1) 그 결정을 따른다: 인정 → `ACTIVE`, 무시 → 이벤트 행을 만들지 않음. 결정은 재분류해도 유지된다

**철회** (근거 N)
- DART 비고의 `철` 표시는 쓰지 않는다 (실제로 0건, 붙더라도 철회된 뒤의 현재 상태라 백테스트 시점 규칙에 쓸 수 없음)
- 식별: **회사 공시**(`is_exchange = FALSE`)이고 제목에 `철회`가 들어 있으면 철회 공시로 본다
  - 형태: `기타주요경영사항(<원 공시명>철회)`. 변형 `…-철회)`, `…철회의건)`도 같이 처리
  - `취소`는 철회로 보지 않는다 (대부분 취소소송)
- 처리 순서
  1. 제목에서 `<원 공시명>`을 뽑는다 (예: `유상증자결정(제3자배정)`)
  2. 뽑은 이름을 **분류 규칙(4-2)에 한 번 돌려 EventType을 얻는다.** 원 공시 제목(`주요사항보고서(유상증자결정)`)과 문자열이 달라 제목으로는 비교하지 않는다
  3. EventType이 **안 나오면 무시**한다 (예: `자기전환사채매도결정철회`, `유형자산양수결정철회`처럼 원래 위험 이벤트가 아닌 공시의 철회). 이벤트를 만들지 않고 `classified_at`만 갱신
  4. EventType이 나오면 **같은 기업 + 같은 유형 + 365일 이내** 중 가장 최근 `ACTIVE` 이벤트를 `WITHDRAWN`으로 바꾼다. 철회 공시 자체는 이벤트 행을 만들지 않는다
  5. 그런 이벤트가 없으면 철회 공시로 새 이벤트를 `NEEDS_REVIEW`로 만든다 (뽑은 EventType으로)
     - 관리자는 무시만 할 수 있다(9-1). 철회 공시는 위험 사건이 아니므로 `ACTIVE`로 인정하지 않는다

**공통**
- 상태를 바꿀 때 `status_effective_date` = **정정·철회 공시의 접수일** (백필로 나중에 처리해도 처리 시각이 아니라 공시일)
- 점수에는 `status = ACTIVE`만 반영

### 4-4. 실행 순서

```
공시 수집 Job (신훈교)
  ├─ Step 1: 공시 수집 (chunk) → disclosure_staging 저장·커밋
  └─ Step 2: 분류 (Tasklet) → classifyPending() 호출 → 결과 건수를 batch_job_log에 기록

리스크 점수 Job (신훈교, 매일 1회)
  ├─ Step 1: 분류 (Tasklet) → 미분류 공시가 남아 있으면 classifyPending()
  └─ Step 2: 점수 계산
```

- **트랜잭션 경계 (리뷰 반영)**: chunk 트랜잭션 안에서 `classifyPending()`을 부르면 분류기 트랜잭션이 바깥 트랜잭션에 합쳐져, 수집이 커밋되기 전에 알림 이벤트가 나갈 수 있다. 그래서 **두 가지를 함께** 적용한다
  - (a) 호출은 수집 chunk가 아니라 **별도 Step**에서 한다. 수집 Step이 커밋된 뒤라 분류기가 새 공시를 확실히 읽을 수 있다
  - (b) 분류기는 **`REQUIRES_NEW`**(`TransactionTemplate`)로 자기 트랜잭션을 연다. Tasklet Step도 Spring Batch가 기본으로 트랜잭션을 걸기 때문에, (a)만으로는 바깥 트랜잭션에 합쳐질 수 있다
  - (b)만 쓰면 안 되는 이유: 같은 chunk 안에서 부르면 새 트랜잭션은 다른 커넥션이라 아직 커밋되지 않은 수집 행을 못 본다
  - 알림 이벤트(`RiskEventsClassifiedEvent`)는 분류기의 `REQUIRES_NEW` 트랜잭션이 커밋된 **뒤에** 발행한다 (8장)

- **처리 순서**: 항상 `rcept_no` 오름차순으로 처리한다. 백필로 정정 공시가 원 공시와 같은 묶음에 들어와도 원 공시가 먼저 저장돼야 연결(4-3)이 된다
- **동시 실행 방지**: `classifyPending()`·`reclassify()`는 공시 수집 Job, 점수 Job, 관리자 재분류에서 동시에 불릴 수 있으므로 **한 번에 하나만** 실행한다 (MySQL `GET_LOCK('event_classification')`). 락을 못 잡으면 기다리지 않고 건너뛰고 건수가 모두 0인 요약을 반환한다 (다음 호출이 남은 공시를 처리). `skipped`는 "규칙에 안 걸린 공시 수"라는 원래 뜻으로만 쓴다
  - 구현 메모 (리뷰 반영): `GET_LOCK`은 **커넥션 단위**라 잡은 커넥션과 `RELEASE_LOCK` 하는 커넥션이 같아야 한다. 커넥션 풀에서 매번 다른 연결을 받으면 락이 안 풀리거나 남의 락을 풀 수 있다
  - 그래서 락 전용 커넥션 하나를 `DataSource.getConnection()`으로 직접 받아 `GET_LOCK` → 분류 작업 → `RELEASE_LOCK` → 반납까지 `try-finally`로 쥐고 있는다. 분류 작업 자체의 `REQUIRES_NEW` 트랜잭션은 다른 커넥션을 써도 된다 (분류 1회에 커넥션 2개 사용)
  - 프로세스가 죽어 커넥션이 끊기면 MySQL이 락을 자동으로 푼다
- **예외 격리**: 분류 중 예외는 공시 단위로 잡아 로그에 남기고 `classified_at`은 갱신하지 않는다 (다음 실행에 재시도). 분류 실패가 호출한 수집 Job을 실패로 만들지 않는다
- **재분류**: 기간 안 공시의 `risk_event`를 `rcept_no` 기준으로 덮어쓰고, 규칙에 더 이상 안 걸리면 해당 행을 삭제한다. 원 공시가 기간 밖에 있는 정정·철회 공시도 원 공시를 찾을 수 있도록 연결 탐색은 기간과 상관없이 365일 전까지 본다 (4-3). 재분류 후 과거 `risk_score`는 다시 계산하지 않는다 (다음 점수 Job부터 반영)
  - 같은 철회가 두 번 적용되지 않도록, 상태를 바꾼 공시를 `status_rcept_no`에 남긴다. 재분류는 먼저 **기간 안 공시가 바꾼 상태만 `ACTIVE`로 되돌리고** 공시를 순서대로 다시 처리한다
  - 기간 **밖**(나중) 정정·철회가 바꾼 상태는 유지한다 (유형이 그대로일 때)
  - 같은 기간을 여러 번 재분류해도 결과가 같다 (통합 테스트로 확인)
- **처리량**: 규칙에 안 걸리고 이벤트 행도 없는 공시(실제 94%)는 묶음(500건)마다 `classified_at`을 한 번에 갱신한다. 실제 공시 89,698건 분류에 약 1분 (로컬)
- **철회 공시의 정정**(`[기재정정]기타주요경영사항(…철회)`)은 원 철회가 이미 처리했으므로 무시한다

### 4-5. 병렬 개발
- 1주차: 이승엽이 아무것도 하지 않는 `classifyPending()` 임시 구현체를 먼저 올림
- 신훈교는 임시 구현체를 호출하는 상태로 수집 Job 개발 → 2주차에 실제 구현체로 교체

---

## 5. 재무 데이터 규칙 (신훈교)

### 5-1. 정정 보고서 버전 관리
- 같은 분기라도 접수번호가 다르면 **새 행으로 저장**, 최신 버전만 `is_latest = TRUE`
- **서비스 화면**: `is_latest = TRUE`만 사용
- **백테스트**: 기준일 D에는 `disclosed_date ≤ D`인 버전 중 가장 최근 것만 사용 ("그날 알 수 있었던 값")

### 5-2. 연결·별도 우선 구분 (2026-12-03 개정)
- 기업 단위 **우선 구분**: 수집 기간에 연결(CFS)이 한 번이라도 있으면 CFS, 없으면 OFS. `company.fs_div`에 저장
- 분기마다 우선 구분 재무제표가 있으면 그것을, **없으면 다른 구분으로 채우고** 실제로 쓴 구분을 `financial_ratio.fs_div`에 남긴다
- 4분기 손익(연간 − 3분기 누적)은 사업보고서와 **같은 구분**의 3분기 누적으로만 계산한다. 같은 구분의 3분기가 없으면 손익은 NULL
- 개정 이유: 처음 안은 "고정값이 없는 분기는 비워 둔다"였다. 실제로 돌려 보니 자회사가 생기거나 없어진 기업은 연결을 낸 해가 1~2년뿐이어도 나머지 몇 년이 통째로 비었다 (예: 2019년만 연결인 기업은 2020~2026년 재무가 없음, 2024년부터 연결인 기업은 2019~2023년이 없음). 백테스트에서 놓친 부실 기업을 분석하다 발견 (신훈교)
- 한계: 같은 기업의 분기 사이에 연결·별도가 섞일 수 있다. 연속 영업손실처럼 분기를 이어 보는 규칙은 구분이 바뀌는 지점에서 기준이 달라질 수 있다 (13장)

### 5-3. 계산 규칙
| 항목 | 규칙 |
|---|---|
| 분기 단독 값 | 1~3분기: 보고서의 해당 분기 값 / 4분기: 사업보고서 연간 − 3분기 누적 (`q4_derived = TRUE`) |
| 부채비율 | 부채총계 ÷ 자본총계 × 100. **자본총계 ≤ 0이면 NULL** |
| 영업이익률 | 영업이익 ÷ 매출액 × 100. 매출 0 또는 없음이면 NULL |
| 자본잠식 | 자본총계 ≤ 0 → `FULL` / 자본총계 < 자본금 → `PARTIAL` / 그 외 `NONE` / 데이터 없음 → NULL |
| 공시일 | 보고서 접수번호 앞 8자리 (근거 J) |
| 금융업 | 재무구조가 달라 수집 대상에서 제외 (판단 기준과 지주회사 예외는 7-1) |

### 5-4. 백필 수집 기간
| 데이터 | 시작 | 이유 |
|---|---|---|
| 점수·백테스트 기준일 | 2020-01 | 주가 데이터가 2020년부터라서 (13장) |
| **공시 (`disclosure_staging`)** | **2019-01** | 정정·철회 연결이 365일 전까지 원 공시를 찾는다 (4-3). 2020년부터 모으면 2020년 초 정정들이 2019년 원 공시를 못 찾아 `NEEDS_REVIEW`로 몰린다 |

- 2019년 공시도 분류되므로, 2019년 하반기 이벤트는 2020년 초 기준일 점수의 "최근 N개월" 규칙에 반영된다. 그날 이미 알 수 있었던 정보라 맞는 동작이다 (6-4)

---

## 6. 점수 근거와 이중 계산 방지

### 6-1. 저장과 표시
- 저장: `risk_score_reason`에 구조화된 값 (신훈교)
- 화면: `reason_code`별 문장 템플릿으로 변환 (이승엽)

| reason_code | 저장 예시 | 화면 표시 |
|---|---|---|
| `DEBT_RATIO_OVER` | measured=230, threshold=200, score=15, ref_key=2026Q3 | 부채비율 230% (기준 200% 초과) +15 · 2026년 3분기 |
| `EVENT_EMBEZZLEMENT` | ref_rcept_no=…, base=25, decay=0.50, score=13 | 횡령·배임 공시 (2026-05-02) +13 (6개월 경과로 감소) · 원문 링크 |
| `PRICE_DROP_3M` | measured=-45.3, threshold=-40, score=15, ref_key=2026-08-27~2026-11-27 | 3개월 주가 -45.3% (기준 -40% 이하) +15 |
| `applied = FALSE`인 근거 | | 회색으로 "같은 위험으로 중복 반영 안 됨" 표시 |

### 6-2. 위험 그룹: 그룹 안에서는 가장 큰 점수 하나만 반영

| 위험 그룹 | 묶이는 신호 | 이유 |
|---|---|---|
| `CAPITAL` | 재무 `CAPITAL_IMPAIRMENT_*` + 이벤트 `CAPITAL_IMPAIRMENT_DISCLOSURE` | 같은 자본잠식 |
| `AUDIT` | `AUDIT_NON_CLEAN` + `EVENT_AUDIT_RUMOR` | 소문과 실제 결과 |
| `LISTING` | `DELISTING_CAUSE`, `LISTING_REVIEW`, `MANAGED_STOCK`, `MANAGED_WARNING` | 같은 상장 유지 위험 |
| `MARKET` | `PRICE_DROP_3M` + `MARKET_CAP_DROP` | 같은 주가 하락 |
| `LEVERAGE`, `PROFITABILITY` | 각 재무 지표 | 단독 |
| `FUNDING_REPEAT` | 자금조달·지배구조 변경 반복 (v2) | 개별 이벤트는 같은 유형끼리 한 번만 반영돼 "반복"을 못 봐서 따로 센다. 개별 이벤트 점수와 함께 더한다 |
| 그 외 이벤트 | 이벤트 유형별 단독 그룹 | |

- 반영된 근거는 `applied = TRUE`, 나머지는 `applied = FALSE`로 **둘 다 저장** (화면에서 "왜 이 점수인지" 설명 가능)

### 6-3. 비적정설 → 실제 감사의견 대체
- 비적정설 공시가 가리키는 사업연도 = **공시일 기준 직전 사업연도** (감사 시즌이 연초이므로)
- 해당 사업연도의 `audit_opinion`이 있으면 **결과와 상관없이** `AUDIT_RUMOR` 점수는 반영하지 않는다
  - 실제 비적정 → `AUDIT_NON_CLEAN`으로 대체
  - 실제 적정 → 소문 해소, 점수 0
- 감사의견이 끝내 안 나오는 경우(반기 검토의견 관련 소문 등)를 위해 `AUDIT_RUMOR`는 **공시 후 90일이 지나면 자동 만료**
- 대체 판단에 쓰는 `audit_opinion`도 6-4 시점 규칙을 따른다 (백테스트에서는 기준일까지 공시된 의견만)

### 6-4. 백테스트: "그 시점에 알 수 있었던 정보"만 사용

| 데이터 | 서비스 (현재) | 백테스트 기준일 D |
|---|---|---|
| `financial_ratio` | `is_latest = TRUE` | 분기별로 `disclosed_date ≤ D` 중 최신 버전 |
| `audit_opinion` | `is_latest = TRUE` | 사업연도별로 `disclosed_date ≤ D` 중 최신 버전 |
| `risk_event` | `status = ACTIVE` | `disclosed_date ≤ D` 이고 (`status_effective_date`가 NULL 이거나 `> D`) 이며 `NEEDS_REVIEW`가 아닌 것 |
| `stock_price_daily` | 전체 | `trade_date ≤ D` |
| 점수 저장 | `risk_score` | **`backtest_score`** (run별 저장, 서비스 점수 덮어쓰기 방지) |

- 예: 3월에 나온 공시가 5월에 철회되면, 4월 기준일에는 유효한 이벤트로 계산된다
- 예: 정정 이벤트(`disclosed_date` 6월, `event_date` 3월 승계)는 6월 이후 기준일에만 보인다. 그 전에는 원 이벤트가 쓰인다
- 점수 엔진은 "기준일 D + 조회 모드(서비스/백테스트)"를 받아 같은 코드로 계산한다

---

## 7. 수집 대상 기업

- 목록: `src/main/resources/seed/target_companies.csv` (신훈교)
  - 컬럼: `corp_code, stock_code, corp_name, listing_status, note`
  - 구성: **비금융업 약 250개** = 부실 사례 약 50개 + 정상 기업 약 200개(업종별 고르게)
  - 부실 사례는 감사의견 비적정, 자본잠식, 상장적격성 실질심사, 상장폐지 사유 기업 (시총·주가 미달만으로 관리종목이 된 곳은 제외, 근거 H)
- 기업 마스터 수집 시 CSV에 있는 기업만 `is_target = TRUE`
- 담당자는 화면에서 `is_target = TRUE`인 기업 중에서만 **담당 기업을 직접 선택** (이승엽, MVP)
- 관리자 배정 방식은 실제 은행에 더 가깝지만 배정 화면이 추가되므로 **심화 기능**으로 미룸
- 대상 밖 기업 추가(추가 즉시 개별 백필)는 심화 기능

### 7-1. 업종 분류

DART 기업개황 API는 업종코드(`induty_code`, 한국표준산업분류 KSIC)만 주고 **업종명은 주지 않는다.** 코드도 세분류까지 내려가서 250개 기업이 수십~수백 개 코드로 흩어지므로, 그대로는 필터나 "담당 업종" 입력에 쓸 수 없다.

| 용도 | 사용하는 값 |
|---|---|
| 기업 상세의 업종 표시 | `industry_name` (KSIC 코드표의 이름) |
| 기업 목록 업종 필터 (F102) | `industry_group` (14개 묶음) |
| 회원 "담당 업종" 입력 (F103) | `industry_group`, 여러 개 선택 |
| 대상 기업 업종 고르게 구성 (7장) | `industry_group`별 기업 수 확인 |
| 금융업 제외 (5-3) | KSIC 대분류 K(금융 및 보험업, 중분류 64~66)이면 대상에서 제외. **단 `64992`(지주회사)는 코드만으로 판단하지 않는다** (아래) |

**지주회사(`64992`) 처리**
- LG·SK·CJ 같은 일반 지주사와 KB금융 같은 금융지주가 모두 `64992`라 코드로는 구분되지 않는다
- `target_companies.csv`를 작성할 때 **수작업으로 판단**한다: 주요 자회사가 은행·보험·증권 등 금융업이면 금융지주로 보고 제외, 그 외는 포함
- 판단 근거는 `target_companies.csv`의 `note`에 남긴다 (예: `일반지주(주요 자회사 제조업)`)
- 포함한 일반 지주사의 `industry_group`은 `HOLDING`

**seed 파일**
- `seed/ksic_codes.csv`: `code, name` — 통계청 KSIC 코드표 (`industry_name` 채우기용). 작성 신훈교
- `seed/industry_group_mapping.csv`: `ksic_prefix, industry_group` — KSIC 코드 앞자리 → 묶음. 작성 이승엽 (필터·회원 화면 기준), 리뷰 신훈교
  - 예: `261` → `SEMICONDUCTOR_ELECTRONICS`, `30` → `AUTO_PARTS`, `21` → `BIO_PHARMA`, `41` → `CONSTRUCTION`, `64992` → `HOLDING`
  - 접두어가 **가장 길게 일치하는** 행을 적용 (예: `26`과 `261`이 모두 있으면 `261`)
  - 파일 위치는 `target_companies.csv`와 같은 `backend/src/main/resources/seed/`
  - DART `induty_code`는 **3~5자리가 섞여 온다** (대상 250곳 확인: `701`, `2612`, `70113` 등). 그래서 3자리로만 오는 코드도 걸리도록 접두어를 잡았다 (예: 신약개발사가 `701`로 와서 `7011`이 아니라 `701` → `BIO_PHARMA`)
  - `715`(회사 본부, 지주회사 중 `64992`가 아닌 곳)도 `HOLDING`. 금융지주인지는 `64992`와 같이 `target_companies.csv` 작성 때 수작업으로 판단한다
  - 대상 250곳에 적용하면 `ETC`는 1곳 (`739` 기타 과학기술 서비스, 범위가 넓어 매핑하지 않음)

**채우는 규칙 (기업 마스터 수집 Job, 신훈교)**
- 업종코드 없음 → `industry_name`, `industry_group` 모두 NULL ("모름", 2-2 규칙)
- 업종코드는 있는데 매핑 없음 → `industry_group = ETC` + `batch_job_log`에 경고 (매핑 추가 후 재처리)
- KSIC 코드표에 없는 코드 → `industry_name` NULL + 경고 (KSIC 개정 차수 차이 가능성)
- 1주차에 대상 기업의 실제 `induty_code` 값을 뽑아 자릿수·KSIC 차수를 확인하고 매핑을 확정한다

**서비스 쪽 (이승엽)**
- 회원 담당 업종은 `member_industry (member_id, industry_group)` 테이블에 저장
- 담당 업종은 기업 목록의 **기본 필터**와 담당 기업 선택 화면의 **추천 순서**에만 쓴다 (권한·알림 대상에는 영향 없음, 알림은 `member_portfolio` 기준)
- `IndustryGroup` 화면 표시명(예: "반도체·전자")은 프런트엔드 코드표로 관리

---

## 8. 알림

파이프라인은 회원 정보를 모르고, "점수 계산이 끝났다"는 사실만 알린다. 알림은 **두 종류**이고 발생 시점이 다르다.

| 알림 유형 (`NotificationType`) | 언제 | 근거 데이터 |
|---|---|---|
| `GRADE_DOWN` 등급 하락 | 점수 Job 종료 후 (하루 1회) | `risk_score.grade_changed = TRUE` 이고 등급이 **하락**한 경우만 |
| `RISK_EVENT` 위험 이벤트 | **분류 직후** (공시 수집 Job마다, 하루 여러 번) | 새로 저장된 `ACTIVE` 이벤트 중 심각도 기준 이상 |

- 위험 이벤트 알림을 점수 Job까지 기다리면 공시 후 최대 하루가 늦어져 "조기" 경보의 의미가 줄어든다. 분류기와 알림은 둘 다 이승엽 담당이므로 분류 직후 바로 만든다
- 등급 **상승**(개선)은 알림을 보내지 않고 대시보드·기업 상세에서만 보여 준다
- 등급 하락 판단은 문자열 비교가 아니라 `RiskGrade` Enum 순서로 한다 (`NORMAL < WATCH < CAUTION < DANGER`). Enum 선언 순서를 바꾸지 않는다

```java
// common 패키지
public record RiskScoreCalculatedEvent(LocalDate baseDate, int gradeChangedCount) {}   // 신훈교 발행
public record RiskEventsClassifiedEvent(List<Long> newEventIds) {}                     // 이승엽(분류기) 발행
```

| 단계 | 담당 | 내용 |
|---|---|---|
| 1 | 신훈교 | 점수 Job 종료 시 `RiskScoreCalculatedEvent` 발행 |
| 2 | 이승엽 | 수신 → `risk_score`에서 `base_date` 기준 `grade_changed = TRUE` 중 하락만 조회 → `member_portfolio`로 담당자를 찾아 `GRADE_DOWN` 생성 (`notification_setting.grade_down_enabled`를 끈 회원 제외) |
| 3 | 이승엽 | `classifyPending()`이 커밋한 뒤 `RiskEventsClassifiedEvent` 발행 (새로 `ACTIVE`로 저장된 이벤트 id) |
| 4 | 이승엽 | 수신 → 아래 조건에 맞는 이벤트만 담당자에게 `RISK_EVENT` 생성 |

**위험 이벤트 알림 조건** (모두 만족해야 함)
- `status = ACTIVE` (`NEEDS_REVIEW`는 관리자 검수 전이므로 알림 안 함)
- 심각도 `CRITICAL`은 항상 알림, `HIGH`는 회원의 `notification_setting`에서 켠 경우만
- **`disclosed_date`가 최근 3일 이내** (오늘과 그 전 3일, 즉 `disclosed_date >= 오늘 - 3일`로 오늘 포함 4일. 월요일에 금요일 공시가 빠지지 않도록) — `created_at`(처리 시각) 기준이 아니다. 백필이나 재분류로 과거 공시가 다시 저장돼도 알림이 쏟아지지 않도록
- 정정 이벤트(`origin_rcept_no` 있음)는 알림 안 함 (원 이벤트로 이미 알림)
- `reclassify()`는 이벤트를 발행하지 않는다

**알림 테이블과 중복 방지**

```sql
CREATE TABLE notification (
    id          BIGINT       PRIMARY KEY AUTO_INCREMENT,
    member_id   BIGINT       NOT NULL,
    type        VARCHAR(20)  NOT NULL,     -- NotificationType: GRADE_DOWN / RISK_EVENT
    corp_code   CHAR(8)      NOT NULL,
    ref_key     VARCHAR(20)  NOT NULL,     -- GRADE_DOWN: base_date('2026-12-08') / RISK_EVENT: rcept_no
    title       VARCHAR(200) NOT NULL,     -- 생성 시점 문구 고정 (예: "○○전자 등급 하락: 관심 → 주의")
    read_at     DATETIME     NULL,
    created_at  DATETIME     NOT NULL,
    UNIQUE KEY uk_notification (member_id, type, corp_code, ref_key),
    INDEX idx_member_unread (member_id, read_at)
);
```

- 중복 방지: `UNIQUE (member_id, type, corp_code, ref_key)`. 같은 기업에 같은 날 위험 공시가 2건 나와도 공시마다 따로 알림이 간다 (이전 안 `(member_id, corp_code, base_date, type)`은 2건이 1건으로 합쳐졌음)
- 담당 기업을 **나중에 추가**한 경우 과거 알림은 만들지 않는다 (추가 시점 이후부터)
  - 등급 하락은 기준일까지 담당한 회원, 위험 이벤트는 이벤트가 저장되기 전부터 담당한 회원에게만 보낸다
  - `HIGH` 알림도 설정을 바꾼 뒤에 저장된 이벤트부터 보낸다 (켜자마자 지난 이벤트 알림이 오지 않도록)
- **발행 시점**: 점수 Job은 모든 점수 트랜잭션을, 분류기는 자기 `REQUIRES_NEW` 분류 트랜잭션(4-4)을 커밋한 **뒤에** 발행한다. 분류기는 수집 chunk가 아니라 별도 Step에서 불리므로 수집이 커밋되기 전에 알림이 나가지 않는다
- **리스너**: 그래서 `@TransactionalEventListener`가 아니라 **`@EventListener`** 를 쓴다
  - `@TransactionalEventListener`는 발행 쪽에 트랜잭션이 없으면 에러 없이 무시되어 알림이 하나도 생기지 않는다
  - 분류기 이벤트는 Tasklet Step의 바깥 트랜잭션 안에서 발행될 수 있으므로, 리스너는 **`@Transactional(propagation = REQUIRES_NEW)`** 로 알림을 저장한다 (바깥 트랜잭션에 합쳐지지 않도록)
  - 리스너는 자체 트랜잭션으로 알림을 저장하고, 예외는 잡아서 로그만 남긴다 (알림 실패가 점수 Job을 실패로 만들지 않도록)
- 테스트: "점수 Job 실행 → 등급 하락 기업 담당자에게 알림 생성", "공시 분류 → CRITICAL 이벤트 담당자에게 알림 생성", "백필로 저장된 과거 CRITICAL 이벤트 → 알림 없음"을 통합 테스트로 확인 (조용히 무시되는 문제를 잡기 위해)
- **유실 복구**: Spring 이벤트가 유실돼도 `grade_changed`와 `risk_event`가 테이블에 남아 있다. `RiskScoreCalculatedEvent`를 처리할 때 최근 3일 안에 공시된 알림 대상 이벤트도 한 번 더 훑는다 (중복 키 덕분에 이미 보낸 알림은 다시 안 생김)

**화면 전달 (웹 알림)**
- WebSocket·SSE는 쓰지 않고 **폴링**: 프런트엔드가 `GET /api/notifications/unread-count`를 60초마다, 그리고 화면 이동 시 호출. 점수가 하루 단위라 실시간 연결이 필요 없음
- 브라우저 푸시 알림(Notification API)은 쓰지 않는다 (심화)

---

## 9. 관리자 기능

| API | 메서드 | 담당 | 내용 |
|---|---|---|---|
| `/api/admin/batch/jobs` | GET | 신훈교 | Job 현황: 실행 주기, 실행 중 여부, 마지막 실행(상태·읽음·저장·실패 건수·메시지), 마지막 성공, 최근 7일 실패 수, 신선도 경고 |
| `/api/admin/batch/jobs/runs` | GET | 신훈교 | 실행 이력 (`batch_job_log`, 최근부터, `jobName`·`status` 필터, 페이징 `size` 1~100) |
| `/api/admin/batch/jobs/{jobName}/runs` | POST | 신훈교 | Job 수동 실행·재실행, 202 (같은 Job 실행 중이면 409). 선택 `from`·`to`(yyyy-MM-dd)로 기간을 주면 백필 |
| `/api/admin/rules` | GET / POST | 이승엽 | 분류 규칙 목록(우선순위 높은 순)·추가 |
| `/api/admin/rules/{id}` | PUT | 이승엽 | 분류 규칙 수정. 지우지 않고 `enabled = false`로 끈다 (`risk_event.rule_id`가 참조) |
| `/api/admin/rules/preview` | POST | 이승엽 | 저장 전 미리 보기: 최근 365일 공시 중 이 규칙에 걸리는 수와 최근 30건 (다른 규칙과의 우선순위는 따지지 않음) |
| `/api/admin/disclosures/needs-review` | GET | 이승엽 | 확인 필요 이벤트 목록 (공시일 최신순, 페이징) |
| `/api/admin/disclosures/{rceptNo}/review` | POST | 이승엽 | 확인 필요 이벤트 결정 `{decision: ACTIVATE \| DISMISS}` (9-1) |
| `/api/admin/reclassify` | POST | 이승엽 | 기간 재분류 `{from, to}` (`reclassify(from, to)`). 한 번에 366일까지, 끝날 때까지 기다려 요약을 돌려준다 |

- 화면 담당은 기획서 분배를 따른다: **배치 모니터링 화면 = 신훈교**, 분류 규칙·확인 필요 공시 화면 = 이승엽
- 배치 모니터링 구현 (2026-12-07)
  - 백필은 따로 API를 두지 않고 실행 API에 기간을 준다 (처음 표의 `/backfill`, `/run`은 `/runs` 하나로 합침)
  - 실행 주기 문구는 `PipelineScheduler.SCHEDULES`에 둔다. cron을 바꾸면 같이 바꾼다
  - 정기 실행이 꺼진 서버(local)에서는 화면 위에 안내를 띄운다 (`schedulerEnabled`)
  - 실행 기록이 `RUNNING`으로 남아 있어도 이 서버에서 돌고 있지 않을 수 있다 (서버 재시작 때 `FAILED`로 정리됨, 10장)
- `/api/admin/**` 전체 `ROLE_ADMIN` 검사 (이승엽, 보안 설정)
- 관리자 API의 변경 요청과 권한 거부는 모두 `audit_log`에 기록. 조회(GET)는 기록하지 않는다 (화면이 주기적으로 다시 읽어 행만 쌓임, [서비스 설계](service-design.md) 4장)
- 재분류는 `disclosure_staging`으로 다시 돌리므로 DART 재호출 불필요
- 규칙 키워드는 저장할 때 공백·가운뎃점을 지우고 중복을 뺀다 (4-2와 같은 정리). 포함 키워드는 1개 이상
- 재분류와 검수 결정은 분류 락(4-4)을 같이 쓴다. 검수 결정 때 락을 못 잡으면 409 `CLASSIFICATION_RUNNING`. 재분류는 락을 못 잡으면 건수 0인 요약이 와서 "다른 분류 실행 중"과 "기간에 공시 없음"을 화면에서 구분하지 못한다

### 9-1. 확인 필요 이벤트 검수 (`event_review`)

```sql
CREATE TABLE event_review (
    rcept_no     CHAR(14)    NOT NULL PRIMARY KEY,   -- 정정·철회 공시 접수번호
    decision     VARCHAR(10) NOT NULL,               -- ACTIVATE / DISMISS
    reviewed_by  BIGINT      NULL,                   -- 관리자 member.id (탈퇴해도 결정은 남김)
    reviewed_at  DATETIME    NOT NULL
);
```

- `NEEDS_REVIEW` 이벤트만 결정할 수 있다. 이미 처리됐으면 404 `REVIEW_EVENT_NOT_FOUND`
- `ACTIVATE`(정정 공시만): 이벤트를 `ACTIVE`로 바꾼다. 다음 점수 Job부터 반영
- `DISMISS`: 이벤트 행을 지운다
- 결정을 `risk_event` 상태가 아니라 따로 저장하는 이유: 재분류는 `risk_event`를 다시 만들므로 상태에만 남기면 결정이 사라진다. Resolver가 원 공시를 못 찾았을 때 이 테이블을 보고 결정을 다시 적용한다 (4-3). 새 상태 코드를 만들지 않으므로 점수 계산(`NEEDS_REVIEW` 제외)은 바꿀 필요가 없다
- 나중에 원 공시를 찾게 되면(백필 등) 결정과 상관없이 보통 정정으로 처리한다

---

## 10. 데이터 신선도

```
GET /api/system/status   (로그인 사용자 누구나)
```

```json
{
  "scoreBaseDate": "2026-12-08",
  "dataBaseDate": {
    "price": "2026-12-05",
    "financial": "2026Q3"
  },
  "lastSuccessAt": {
    "DISCLOSURE_COLLECT": "2026-12-08T14:00:12+09:00",
    "STOCK_PRICE_COLLECT": "2026-12-08T13:30:05+09:00",
    "RISK_SCORE": "2026-12-08T08:10:41+09:00"
  },
  "delayed": false,
  "message": null
}
```

- `lastSuccessAt`은 **수집한 시각**, `dataBaseDate`는 **데이터 자체의 기준일**. 주가는 당일 데이터가 없어 항상 전 영업일 이전 (근거 C)
- 담당: API는 이승엽, 지연 판단 기준과 기준일 산출은 신훈교
- API 구현 (2026-12-07): `DataFreshnessService.current()`를 위 모양으로 바꿔 준다. 로그인(`ACTIVE`) 회원만 부른다 (추가 정보 입력 전 회원은 쓸 화면이 없음)
  - `delayed`는 지연 **또는 품질 게이트 보류**면 `true`. 화면은 `message`로 둘을 구분한다
  - `lastSuccessAt`에는 성공한 적 있는 Job이 모두 들어간다 (위 예시의 세 Job만이 아님)
- 지연 기준: 공시 6시간, 점수 1일 이상 성공 없음. 주가는 "지금 있어야 할 거래일"보다 2영업일 이상 밀리면 지연
  - 금융위 주가 API는 기준일 **다음 영업일 13시 이후** 갱신되고, 수집은 평일 13:30 (2026-12-04 변경, 이전 07:30)
  - 있어야 할 거래일: 영업일 14시 이후면 전 영업일, 그 전(새벽·주말)이면 그보다 하루 더 앞 영업일. 예) 화 15시 → 월, 토요일 → 목
  - 주가가 아예 없으면 "주가 데이터 없음"
- 품질 게이트 보류 해제 (2026-12-04 추가)
  - 점수: 직전 정기 실행도 보류였으면 실제 변화로 보고 반영 (보고서 제출 마감일처럼 등급이 한꺼번에 바뀌는 날). 최대 하루 늦게 반영
  - 사람이 확인한 뒤 바로 반영: 명령줄 `--riskradar.quality.force=true` (주가·재무·점수 공통, 보류 대신 경고로 남김). 점수는 `from`을 준 수동 실행도 검사하지 않음
  - 명령줄로 Job을 이어 실행할 때 보류되면 뒤 Job은 실행하지 않고 종료 코드 2
- 점수 규칙 버전이 바뀌면 이전 버전 행과는 등급을 비교하지 않는다 (버전이 바뀐 첫날은 등급 변동 없음). v1 등급과 v2 등급을 비교해 생기는 가짜 등급 하락 알림·보류를 막기 위함
- **영업일 판단**: 한국거래소가 매년 발표하는 휴장일을 `market_holiday` 테이블(2-3)에 Flyway로 넣어 관리 (공휴일·연말 휴장 12/31 포함, 주말은 코드에서 판단). 영업일 판단 코드와 SQL seed가 같은 테이블을 쓴다. 공휴일 API는 거래소 연말 휴장을 모르기 때문에 쓰지 않음
  - 보조 확인: 영업일인데 주가 API가 0건을 주면 수집 실패로 보고 `batch_job_log`에 기록
- 화면: 상단에 "점수 12/08 기준 · 주가 12/05 기준", 지연 시 "일부 데이터 수집이 지연되고 있어요"
- 품질 게이트 보류(`HELD`) 시: "검증 실패로 이전 데이터를 표시 중이에요"

---

## 11. 공통 기반

### 프로젝트 구조: 단일 Spring Boot 프로젝트 + 패키지 분리

```
com.riskradar
 ├─ common       공통 Enum, 이벤트 클래스, 응답·예외 형식, 유틸   (공동)
 ├─ pipeline     수집, 품질 게이트, 재무 계산, 점수 엔진, 스케줄러 (신훈교)
 ├─ classifier   공시 이벤트 분류 (Classifier + Resolver)           (이승엽)
 ├─ api          기업·대시보드·알림·마이페이지 API                  (이승엽)
 ├─ auth         카카오 OAuth, JWT, 보안 설정, 감사 로그            (이승엽)
 └─ admin        관리자 API (배치는 신훈교, 규칙은 이승엽)
```

- 멀티모듈은 도입 비용이 커서 사용하지 않음
- **의존성 규칙**: `pipeline`은 `api`, `auth`를 참조하지 않음. 서로 필요한 건 `common`을 통해서만 연결

### 실행 환경

| 프로필 | 용도 | 스케줄러 |
|---|---|---|
| `local` | 각자 개발 (Docker MySQL + 샘플 데이터) | 꺼짐 |
| `dev` | 공용 서버 (실제 데이터 축적, 시연) | 켜짐 |
| `test` | 테스트 | 꺼짐 |

- 스케줄러 on/off: `riskradar.scheduler.enabled`

### DB 변경 관리 (Flyway)
- 파일 이름: `V{yyyyMMddHHmm}__{설명}.sql` (예: `V202612011030__create_company.sql`). 동시에 만들어도 번호가 안 겹치도록 타임스탬프 사용
- 이미 병합된 마이그레이션 파일은 수정하지 않고 새 파일로 변경
- 스키마는 Flyway만 바꾼다. DB 접근은 SQL을 직접 쓴다: 인증·회원은 MyBatis 매퍼(`resources/mapper`), 조회·집계·배치 적재는 JdbcTemplate (JPA 미사용)

### 공통 규칙

| 항목 | 규칙 |
|---|---|
| 시간대 | Asia/Seoul 고정 (JVM, MySQL, Jackson) |
| 날짜·시간 | 코드·DB는 `LocalDate` / `LocalDateTime` (KST). DART 날짜(`20261127`)는 수집 시 바로 변환 |
| JSON 형식 | 날짜는 `2026-12-08`. 일시는 **오프셋 포함** `2026-12-08T14:00:12+09:00` (`common`의 Jackson 직렬화 설정 하나로 `LocalDateTime` → KST 오프셋 부착). 브라우저 `new Date()`가 사용자 PC 시간대와 상관없이 같은 시각으로 해석하도록 |
| 코드 값 | 종목코드·고유번호·접수번호는 **항상 문자열** (근거 A) |
| 금액 | 원 단위 `BigDecimal` → `DECIMAL(20,0)` |
| 비율 | % 단위 `BigDecimal`, 소수 2자리 (`DECIMAL(9,2)`), `HALF_UP` |
| 점수 | `int`. 감쇠 등 소수가 생기면 정수로 `HALF_UP` 반올림한 뒤 저장. 총점 = `applied = TRUE`인 근거 `score`의 합 (골든 테스트 기준) |
| 비밀 정보 | API 키·DB 비밀번호는 환경변수 / `.env`, Git 업로드 금지 |

### 공통 응답 형식

```json
// 성공
{ "success": true, "data": { ... }, "error": null }

// 실패
{ "success": false, "data": null, "error": { "code": "COMPANY_NOT_FOUND", "message": "기업을 찾을 수 없습니다." } }

// 목록 (페이징)
{ "success": true, "data": { "content": [ ... ], "page": 0, "size": 20, "totalElements": 284 }, "error": null }
```

---

## 12. 회의에서 정할 것

| # | 안건 | 초안 |
|---|---|---|
| 1 | 정정 공시 연결 기간 | **결정: 365일 이내 같은 제목의 바로 앞 공시와 연결** (4-3, 근거 L·M) |
| 2 | 철회 공시 식별 방법 | **결정: 회사 공시 + 제목의 `철회`, 원 공시명을 분류 규칙으로 EventType 판정 후 연결. 비위험 철회는 무시** (4-3, 근거 N) |
| 3 | 지연 판단 기준 | 공시 6시간 / 주가 2영업일 / 점수 1일 |
| 4 | 점수 규칙 초기값 | README 8장 표 + 부분·완전 자본잠식 점수 구분. **이벤트 점수는 `(ReasonCode, Severity)` 기준** (같은 유형이라도 심각도별로 점수가 다를 수 있음, 예: 불성실공시 지정 MEDIUM / 예고 LOW) |
| 5 | 이벤트 유형 범위 | 유상증자·전환사채·소송은 정상 기업에도 흔해 오경보가 많을 수 있음. MEDIUM으로 포함하되, 백테스트에서 오경보가 많으면 점수를 낮추거나 제외 |
| 6 | 점수 재계산 범위 | 변경분만이 아니라 **매일 대상 기업 전체** 재계산 (감쇠·기간 규칙 때문). 목록·대시보드용 `company_risk_latest` 요약 테이블 추가 (2-3) |

> 리뷰에서 결정된 것: 담당 기업은 MVP에서 담당자 직접 선택(관리자 배정은 심화), 배치 모니터링 화면은 신훈교 유지, 불성실공시법인 지정을 `UNFAITHFUL_DISCLOSURE`로 추가 (지정 MEDIUM / 예고 LOW / 미지정 제외, 근거 O)

---

## 13. 알려진 한계 (발표·README에 명시)

- **과거 정정 전 재무값은 복원할 수 없음** (2026-12-02 실제 확인): DART 재무·감사의견 API는 조회 시점의 최신 정정본만 준다. 예: 범양건영 2024 사업보고서는 3월 원본이 아니라 8월 정정본(`20250814003868`)만 온다. 그래서 백필한 과거 데이터는 정정본 값이고, `disclosed_date`도 정정일이라 백테스트에는 **늦게** 반영된다 (미래 정보 누수는 없고 보수적인 쪽). 버전 관리(5-1)는 매일 수집을 시작한 이후부터 완전히 적용된다
  - **4분기 값은 3분기 정정에 따라 바뀐다**: 4분기 손익은 연간 − 3분기 누적이라, 사업보고서 접수번호는 그대로인데 3분기 보고서가 나중에 정정되면 같은 4분기 행의 값이 덮어써진다. 백테스트에서 그 사이 기준일의 4분기 손익은 정정 후 값을 쓰게 된다 (사업보고서 이후 3분기 정정은 드물어 영향은 작다)
  - **연결·별도가 섞일 수 있음**: 우선 구분 재무제표가 없는 분기는 다른 구분으로 채운다 (5-2). 분기를 이어 보는 규칙(연속 영업손실)은 구분이 바뀌는 지점에서 기준이 달라질 수 있다
- **주가 데이터는 2020년 이후**: 금융위 API 제공 범위. 더 긴 백테스트가 필요하면 KRX OPEN API(2010년~) 검토
- **공시 제목 기반 분류**: 본문을 읽지 않으므로 제목만으로 판단이 어려운 공시는 `NEEDS_REVIEW`로 남는다
- **같은 제목 공시가 여러 개면 정정은 가장 최근 것과 연결된다**: 같은 기업이 같은 제목 공시를 짧은 간격으로 여러 번 내면(정정의 약 1/3, 근거 M), 실제로는 더 오래된 공시의 정정이어도 가장 최근 공시와 연결된다. 비고 표시로도 구분할 수 없다. 같은 유형은 위험 그룹에서 최댓값만 반영되므로 총점 영향은 작고, 감쇠 시작일이 달라질 수 있다
- **정정·철회 연결은 365일까지**: 원 공시 후 365일이 지나 나온 정정·철회, 정정하면서 제목이 바뀐 공시는 연결하지 못하고 `NEEDS_REVIEW`로 남는다
  - 실제 공시로 돌려 보니 정정 약 2,650건 중 131건(5%)이 `NEEDS_REVIEW`. 그중 75건은 2019년 공시로, 원 공시가 백필 시작(2019-01) 전이라 못 찾은 경우다
- **같은 사건이 이벤트 여러 개로 잡힐 수 있음**: 회사 공시와 거래소 공시, 거래정지 기간변경 안내가 각각 이벤트가 된다. 점수는 위험 그룹에서 하나만 반영되지만, 타임라인과 위험 이벤트 알림은 중복될 수 있어 화면·알림 쪽에서 같은 날 같은 유형을 묶어 보여 준다
- **포트폴리오의 부실 비율이 현실보다 높음**: 부실 약 50 + 정상 약 200(20%)은 실제 여신 포트폴리오보다 훨씬 높다. 그래서 백테스트는 **탐지율(부실 기업 중 사전에 "주의" 이상으로 잡은 비율)과 오경보율(정상 기업 중 "주의" 이상으로 잘못 올라간 비율)을 함께** 보고하고, 이 구성의 한계를 발표에 밝힌다

---

## 14. 1주차 체크리스트

- [ ] 이 합의서 확정 (12장 안건 결정)
- [ ] Spring Boot 프로젝트 생성, 패키지 구조·프로필·공통 응답 형식 커밋 (공동)
- [ ] Flyway 초기 마이그레이션으로 2장 스키마 생성 (신훈교 작성, 이승엽 리뷰)
- [ ] `common` Enum·이벤트 클래스·`EventClassificationService` 인터페이스 커밋 (공동)
- [ ] `classifyPending()` 임시 구현체 (이승엽)
- [ ] 샘플 데이터 seed: 기업 20곳, **14-1 필수 케이스 포함** (경계 테이블: 신훈교 / 서비스 테이블: 이승엽)
- [ ] `target_companies.csv` 초안 (신훈교)
- [ ] Docker Compose로 로컬 MySQL 실행 환경 (공동)
- [ ] 정정 보고서가 있는 기업으로 재무 API 응답 확인 (신훈교, 13장)
- [x] 정정·철회 공시 제목 조사 → 12장 1·2번 결정 (신훈교, 근거 K~O)
- [ ] KIND 데이터 이용 조건 확인, 기획서 README 데이터 출처에 KIND 추가 (신훈교)
- [ ] `market_holiday` Flyway 마이그레이션 작성 (2020~2027 거래소 휴장일, 백필·백테스트 기간 포함) (신훈교)
- [ ] 대상 기업 실제 `induty_code` 확인, `seed/ksic_codes.csv` (신훈교), `seed/industry_group_mapping.csv` (이승엽) 작성 (7-1)

### 14-1. 로컬 샘플 seed 필수 케이스

> 서비스 화면은 파이프라인이 완성되기 전까지 이 seed만으로 개발한다. 화면의 모든 분기(빈 값, 회색 근거, 등급 하락, 지연 표시 등)를 seed로 재현할 수 있어야 한다.

**공통 규칙**
- 위치: `src/main/resources/db/seed-local/` (Flyway 반복 스크립트 `R__seed_*.sql`). `local` 프로필에서만 `spring.flyway.locations`에 추가하고, `dev`·`test`에는 넣지 않는다
- 날짜는 고정 날짜가 아니라 **`CURDATE()` 기준 상대 날짜**로 쓴다 (예: `CURDATE() - INTERVAL 3 DAY`). 그래야 언제 실행해도 대시보드의 "오늘의 위험 이벤트"·"최근 등급 하락"이 비지 않는다
  - 주의: Flyway 반복 스크립트는 **파일 내용이 바뀔 때만** 다시 실행되므로 날짜는 마지막 적용 시점에 고정된다. 날짜를 오늘로 다시 맞추려면 로컬 DB를 초기화한다 (`docker compose down -v` 후 재기동)
  - 스크립트는 다시 실행돼도 깨지지 않게 맨 앞에서 seed 대상 행을 지우고 넣는다
- 기업은 실제 `corp_code`·기업명을 쓰되, 점수·이벤트는 가짜 값이어도 된다
- 경계 테이블 seed는 신훈교, 서비스 테이블 seed(`member`, `member_portfolio`, `notification` 등)는 이승엽이 작성

**기업 (`company`, 20곳)**
- [ ] KOSPI·KOSDAQ 섞어서, 업종 4개 이상
- [ ] `DELISTED` 기업 1곳 이상 (`delisted_date` 있음)
- [ ] `is_target = FALSE` 기업 1곳 (담당 기업 선택에서 막히는지 확인용)
- [ ] `industry_code`·`industry_name`·`industry_group`이 NULL인 기업 1곳, `industry_group = ETC`인 기업 1곳

**점수 (`risk_score`, `company_risk_latest`)**
- [ ] 등급 4개(`NORMAL`~`DANGER`) 각각 2곳 이상
- [ ] 기업마다 최근 **90일치 일별 점수** (점수 추이 차트용, 빠진 날짜 없음)
- [ ] 최신 기준일에 **등급 하락** 2곳, **등급 상승** 1곳 (`grade_changed = TRUE`)
- [ ] 최근 7일 안에 등급이 하락한 기업 1곳 이상 (대시보드 "최근 등급 하락")
- [ ] `company_risk_latest`는 `risk_score` 최신 행과 일치

**점수 근거 (`risk_score_reason`)**
- [ ] `FINANCIAL`·`EVENT`·`MARKET` 세 영역 모두
- [ ] 같은 위험 그룹에 근거 2개 → 하나는 `applied = FALSE` (회색 표시 확인)
- [ ] `decay_factor < 1.00`인 이벤트 근거 1건 이상
- [ ] `ref_rcept_no`(공시 원문 링크)와 `ref_key`(재무 분기, 주가 기간)가 모두 있는 행
- [ ] 근거가 하나도 없는 `NORMAL` 기업 1곳 (빈 화면 확인)

**재무 (`financial_ratio`, `audit_opinion`)**
- [ ] 기업마다 최근 8개 분기
- [ ] `capital_impairment = FULL` (→ `debt_ratio` NULL) 1곳, `PARTIAL` 1곳
- [ ] `q4_derived = TRUE`인 4분기 행
- [ ] 같은 분기에 정정 버전 2행 (`is_latest` TRUE/FALSE 각 1행, 화면에 최신만 나오는지 확인)
- [ ] 매출 0이라 `operating_margin` NULL인 행 (차트 끊김 표시 확인)
- [ ] 감사의견 `CLEAN` 다수 + `DISCLAIMER` 1곳

**주가 (`stock_price_daily`)**
- [ ] 기업마다 최근 1년, 주말과 `market_holiday`의 날짜 제외 (seed SQL에서 `NOT EXISTS`로 걸러냄. `market_holiday`는 seed보다 먼저 적용되는 일반 마이그레이션)
- [ ] 3개월 -40% 이상 급락한 기업 1곳 (`PRICE_DROP_3M` 근거와 일치)
- [ ] 상장폐지 기업은 `delisted_date` 이후 데이터 없음

**이벤트 (`risk_event`, `disclosure_staging`)**
- [ ] 심각도 4개(`CRITICAL`~`LOW`) 모두
- [ ] 상태 4개 모두: `ACTIVE`, `CORRECTED`(+ 대체한 새 이벤트의 `origin_rcept_no`), `WITHDRAWN`, `NEEDS_REVIEW` (관리자 검수 화면용)
- [ ] 최근 1~2일 안에 공시된 `CRITICAL` 이벤트 1건 (대시보드 "오늘의 위험 이벤트", 알림 확인용)
- [ ] `disclosure_staging`에 `classified_at` NULL 행 몇 건 (분류기 연동 확인용)
- 분류기 단위 테스트용 공시 제목 데이터는 이승엽이 `verify/output`의 실제 제목으로 따로 만든다 (seed와 별개)

**배치·신선도 (`batch_job_log`)**
- [ ] Job별 `SUCCESS` 이력
- [ ] `FAILED` 1건, `HELD` 1건 (관리자 화면, "검증 실패로 이전 데이터 표시" 문구 확인)
- [ ] 마지막 성공이 지연 기준을 넘은 Job 1개를 만들 수 있는 별도 스크립트 (`delayed = true` 화면 확인용, 기본 seed에는 넣지 않음)

**서비스 테이블 (이승엽)**
- [ ] `ROLE_ADMIN` 회원 1명, `ROLE_USER` 회원 2명 (카카오 없이 `POST /api/auth/dev-login`으로 로그인, [서비스 설계](service-design.md) 2-4)
- [ ] 담당 기업 5곳 이상인 회원 1명, 담당 기업 없는 회원 1명
- [ ] 읽음·안 읽음 알림 각 몇 건

---

## 부록: 변경 이력 (누가 무엇을 제안했나)

| 내용 | 제안 |
|---|---|
| 기본 구조, 소유권, 분류기 연결·임시 구현체, 알림 Spring 이벤트, 상태 API, Flyway 타임스탬프, 프로필 | 이승엽 초안 |
| 실제 데이터 근거(1장), `audit_opinion` 분리, `filer_name`·`title_normalized`, EventType 추가(`AUDIT_RUMOR`, `DELISTING_CAUSE`, `LISTING_REVIEW`, `MANAGED_WARNING`), 제외 키워드, `listing_status`, `stock_code` UNIQUE 제거, `q4_derived`, `ref_key`, `decay_factor`, `rule_version`, 데이터 기준일 | 신훈교 초안·리뷰 |
| Classifier/Resolver 분리와 정정·철회 연결, `rcept_no` NOT NULL, 이중 계산 방지, 재무 버전 관리, 연결·별도 기업 단위 고정, 자본잠식 시 부채비율 NULL | 이승엽 리뷰 |
| 위험 그룹 일반화와 `applied` 컬럼, 비적정설은 실제 의견 확인 시 결과와 무관하게 대체, 부분·완전 자본잠식 구분(`capital_stock`), 백필 정정값 한계 | 리뷰 반영 중 추가 |
| KIND 출처 명시, 휴장일 기준, 담당 기업 MVP 방식, 배치 화면 담당 유지, 탐지율·오경보율 함께 보고 | 이승엽 2차 리뷰 |
| `@EventListener`로 변경, 이벤트 상태 시점(`status_effective_date`), `backtest_score` 분리, 정정 이벤트 날짜 승계, 감사의견 버전·비적정설 사업연도 | 이승엽 3차 리뷰 |
| 이벤트 `disclosed_date` 분리, 감사의견 당기 행만 저장, 비적정설 90일 만료, 6-4 시점 규칙 표, `backtest_run` 지표 | 3차 리뷰 반영 중 추가 |
| 점수 매일 전체 재계산(변경분 계산 폐기), `company_risk_latest` 요약 테이블 | 이승엽 4차 리뷰 (12장 6번 안건) |
| JSON 일시 오프셋(+09:00) 포함으로 통일, 감쇠 점수 정수 HALF_UP 반올림(예시 12 → 13), 총점 정의 | 이승엽 4차 리뷰 |
| 로컬 샘플 seed 필수 케이스(14-1), 상대 날짜·`local` 전용 Flyway 위치 | 이승엽 4차 리뷰 |
| 업종 분류(7-1): `industry_group`·`IndustryGroup` 추가, KSIC 코드표·묶음 매핑 seed, 금융업 제외 기준 | 이승엽 4차 리뷰 |
| 공시 1건 = 이벤트 최대 1개(`uk_event`를 `rcept_no` 단독으로), `classification_rule` 스키마·`filer_condition`·키워드 정리 규칙, 분류 처리 순서·락·예외 격리·재분류 규칙 | 이승엽 4차 리뷰 |
| 알림 2종 분리(등급 하락은 점수 Job 후, 위험 이벤트는 분류 직후), 이벤트 알림 조건(`disclosed_date` 3일 이내·정정 제외), `notification` 스키마·중복 키 변경, 유실 복구, 폴링 방식 | 이승엽 4차 리뷰 |
| 서비스 전용 테이블·인증·탈퇴(익명화)·감사 로그를 [서비스 설계](service-design.md)로 분리, `refresh_token` 추가 | 이승엽 4차 리뷰 |
| 지주회사(`64992`) 수작업 판단·`HOLDING` 묶음, 분류기 트랜잭션 경계(별도 Step + `REQUIRES_NEW`), `market_holiday` 테이블(CSV 대체), `risk_score` 매일 기준일 명시, `GET_LOCK` 커넥션 메모 | 신훈교 PR #1 리뷰 |
| 정정·철회 조사 근거(K~O), 정정 접두어 목록, 연결 기간 365일 + 바로 앞 동명 공시, 제목 기반 철회 식별(EventType 판정, 비위험 철회 무시), `UNFAITHFUL_DISCLOSURE`, 12장 1·2번 결정, 13장 한계 2개 | 신훈교 조사 + 이승엽 리뷰 |
| 불성실공시 지정 규칙에 제외 키워드 `예고`, 이벤트 점수 `(ReasonCode, Severity)` 기준, 근거 K 건수 정정, 공시 백필 2019-01부터(5-4) | 신훈교 PR #3 리뷰 |
| 업종 묶음 매핑 작성(7-1): 대상 기업 실제 `induty_code`(3~5자리)로 확인, `715` 회사 본부도 `HOLDING` | 이승엽 |
| 분류기 구현(4장): 가운뎃점은 지우고 비교, `정정명령부과(…)` 제외, 초기 규칙 34개(실제 공시 9만 건으로 확인), `TRADING_HALT`는 투자자 보호·풍문 사유만, `risk_event.status_rcept_no` 추가(재분류 시 정정·철회 중복 적용 방지), 13장 한계 2개 보강 | 이승엽 |
| 연결·별도 우선 구분 + 분기별 대체(5-2 개정, 놓친 부실 분석에서 발견), 점수 규칙 v2 `FUNDING_REPEAT`, 품질 게이트 기준·주가 날짜 공백 점검(10장) | 신훈교 |
| 점수 품질 게이트 연속 보류 해제·강제 반영, 주가 수집 13:30 이동과 지연 기준 재정의, 보류 시 명령줄 종료 코드, 규칙 버전이 다른 행과 등급 비교 안 함(10장) | 이승엽 PR 리뷰 → 신훈교 반영 |
| 알림 구현(8장): 담당 추가·`HIGH` 설정 변경 이전의 일은 알리지 않는 기준을 구체화 | 이승엽 |
| 데이터 신선도 API 구현(10장): `delayed`에 품질 게이트 보류 포함, `ACTIVE` 회원만, `lastSuccessAt`은 성공한 Job 전부 | 이승엽 |
| 이벤트 알림 기간 "최근 3일"을 오늘 포함 4일로 명시(8장) | 신훈교 #24 리뷰 → 이승엽 반영 |
| 배치 모니터링 구현(9장): Job 현황·실행 이력 API와 화면, 백필은 실행 API의 기간으로 통합 | 신훈교 |
| 관리자 조회(GET)는 감사 로그에서 제외, 변경·권한 거부만 기록(9장) | 신훈교 #26 리뷰 → 이승엽 반영 |
| 감사의견 매핑 보강(3장): `거절` → `DISCLAIMER`, 문장 `적정하게 표시` → `CLEAN`, 짧은 검토의견은 경고 없이 무시 (2026-12-07 재무 수집 경고에서 확인) | 신훈교 |
| 분류 규칙 관리 구현(9장): 규칙 미리 보기 API, 확인 필요 이벤트 결정 API와 `event_review` 테이블(9-1, 재분류해도 결정 유지), 재분류 한 번에 366일까지 | 이승엽 |
| 성능(10장·9장): `stock_price_daily(trade_date)` 인덱스 추가(데이터 기준일 p50 124ms → 32ms), 배치 현황의 Job별 마지막 실행을 상관 서브쿼리 대신 JOIN으로(약 1초 → 1.3ms). 근거 docs/performance.md 5장 | 이승엽 측정 → 신훈교 반영 |
| DB 접근(11장): 인증·회원(`member`·`refresh_token`·`audit_log`)의 JPA를 MyBatis 매퍼로 교체, JPA·QueryDSL 의존성 제거. 스키마는 그대로라 마이그레이션 없음. `PageResponse`의 Spring Data `Page` 변환 메서드(미사용) 삭제 | 이승엽 |
