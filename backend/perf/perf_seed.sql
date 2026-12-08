-- 성능 측정용 합성 데이터 (riskradar_perf 전용. 로컬 개발 DB에 넣지 않는다)
-- 규모: 대상 기업 @targets곳, 2019-01-02 ~ 오늘 (실제 대상 249곳 · 공시 약 9만 건 · 이벤트 약 6%에 맞춤)
-- 실행: docker exec -i riskradar-mysql mysql -uroot -proot riskradar_perf < perf_seed.sql
-- 규모를 바꾸려면 아래 @targets만 고친다

SET @targets = 249;           -- 대상 기업 (is_target = TRUE)
SET @others = 2500;           -- 대상 아닌 상장사 (기업 목록·검색에서 걸러지는 행)
SET @disclosures = 360;       -- 기업당 공시 수 (8년)
SET @members = 50;            -- 회원 (담당 기업 30곳, 알림 2,000건씩)
SET SESSION cte_max_recursion_depth = 100000;
SET unique_checks = 0;
SET foreign_key_checks = 0;

-- 비우기 (Flyway가 넣은 분류 규칙·휴장일은 남긴다)
TRUNCATE notification;
TRUNCATE member_portfolio;
TRUNCATE member_industry;
TRUNCATE refresh_token;
TRUNCATE audit_log;
TRUNCATE event_review;
DELETE FROM member;
ALTER TABLE member AUTO_INCREMENT = 1;
TRUNCATE risk_score_reason;
TRUNCATE risk_score;
TRUNCATE company_risk_latest;
TRUNCATE stock_price_daily;
TRUNCATE financial_ratio;
TRUNCATE audit_opinion;
TRUNCATE risk_event;
TRUNCATE disclosure_staging;
TRUNCATE batch_job_log;
TRUNCATE company;

-- 보조 테이블
DROP TABLE IF EXISTS perf_seq;
CREATE TABLE perf_seq (n INT PRIMARY KEY);
INSERT INTO perf_seq
WITH RECURSIVE s (n) AS (SELECT 0 UNION ALL SELECT n + 1 FROM s WHERE n < 9999)
SELECT n FROM s;

DROP TABLE IF EXISTS perf_day;
CREATE TABLE perf_day (d DATE PRIMARY KEY, n INT NOT NULL, UNIQUE KEY (n));
INSERT INTO perf_day (d, n)
SELECT d, ROW_NUMBER() OVER (ORDER BY d) - 1
FROM (SELECT DATE_ADD('2019-01-02', INTERVAL n DAY) AS d FROM perf_seq) x
WHERE d <= CURDATE() AND WEEKDAY(d) < 5 AND d NOT IN (SELECT holiday_date FROM market_holiday);
SET @days = (SELECT COUNT(*) FROM perf_day);
SET @span = DATEDIFF(CURDATE(), '2019-01-02');

-- 기업
INSERT INTO company (corp_code, stock_code, corp_name, market, industry_code, industry_name, industry_group,
                     listing_status, delisted_date, fs_div, is_target, updated_at)
SELECT LPAD(90000000 + n, 8, '0'), LPAD(n, 6, '0'),
       CONCAT(ELT(n % 10 + 1, '한국', '대한', '동양', '삼일', '태평', '신성', '우리', '미래', '대성', '한일'),
              ELT(n % 7 + 1, '전자', '화학', '건설', '바이오', '정밀', '산업', '홀딩스'), n),
       IF(n % 3 = 0, 'KOSPI', 'KOSDAQ'), LPAD(n % 900, 5, '1'), '업종명',
       ELT(n % 15 + 1, 'SEMICONDUCTOR_ELECTRONICS', 'AUTO_PARTS', 'CHEMICAL_MATERIAL', 'BIO_PHARMA', 'STEEL_METAL',
           'MACHINERY', 'CONSTRUCTION', 'FOOD_BEVERAGE', 'CONSUMER_RETAIL', 'IT_SOFTWARE', 'MEDIA_ENTERTAINMENT',
           'TRANSPORT_LOGISTICS', 'ENERGY_UTILITY', 'HOLDING', 'ETC'),
       IF(n % 33 = 5, 'DELISTED', 'LISTED'), IF(n % 33 = 5, '2024-06-28', NULL), 'CFS',
       n < @targets, NOW()
FROM perf_seq WHERE n < @targets + @others;

-- 주가: 대상 기업 × 거래일
INSERT INTO stock_price_daily (corp_code, trade_date, close_price, volume, market_cap)
SELECT LPAD(90000000 + s.n, 8, '0'), d.d, 5000 + (s.n * 131 + d.n * 17) % 90000, 10000 + (s.n * d.n) % 900000,
       (5000 + (s.n * 131 + d.n * 17) % 90000) * 10000000
FROM perf_seq s JOIN perf_day d WHERE s.n < @targets;

-- 점수: 대상 기업 × 거래일 (점수 Job이 매일 전체 계산)
INSERT INTO risk_score (corp_code, base_date, total_score, grade, prev_grade, grade_changed, rule_version, calculated_at)
SELECT corp_code, d, score, grade, prev, prev IS NOT NULL AND prev <> grade, 'v1', NOW()
FROM (SELECT LPAD(90000000 + s.n, 8, '0') AS corp_code, d.d,
             (s.n * 37 + d.n DIV 20) % 100 AS score,
             CASE WHEN (s.n * 37 + d.n DIV 20) % 100 < 30 THEN 'NORMAL'
                  WHEN (s.n * 37 + d.n DIV 20) % 100 < 50 THEN 'WATCH'
                  WHEN (s.n * 37 + d.n DIV 20) % 100 < 70 THEN 'CAUTION' ELSE 'DANGER' END AS grade,
             CASE WHEN d.n = 0 THEN NULL
                  WHEN (s.n * 37 + (d.n - 1) DIV 20) % 100 < 30 THEN 'NORMAL'
                  WHEN (s.n * 37 + (d.n - 1) DIV 20) % 100 < 50 THEN 'WATCH'
                  WHEN (s.n * 37 + (d.n - 1) DIV 20) % 100 < 70 THEN 'CAUTION' ELSE 'DANGER' END AS prev
      FROM perf_seq s JOIN perf_day d WHERE s.n < @targets) x;

-- 점수 근거: 점수 1행당 6행
INSERT INTO risk_score_reason (corp_code, base_date, reason_type, reason_code, risk_group, measured_value,
                               threshold_value, base_score, decay_factor, score, applied, ref_rcept_no, ref_key)
SELECT r.corp_code, r.base_date, IF(k.n < 3, 'FINANCIAL', 'EVENT'),
       ELT(k.n + 1, 'DEBT_RATIO_OVER', 'CONSECUTIVE_OPERATING_LOSS', 'AUDIT_NON_CLEAN', 'EVENT_LAWSUIT',
           'EVENT_CONVERTIBLE_BOND', 'PRICE_DROP_3M'),
       ELT(k.n + 1, 'LEVERAGE', 'PROFITABILITY', 'AUDIT', 'LAWSUIT', 'CONVERTIBLE_BOND', 'MARKET'),
       210.5, 200, 10 + k.n * 3, 1.00, 10 + k.n * 3, k.n % 2 = 0, NULL, '2026Q3'
FROM risk_score r JOIN perf_seq k ON k.n < 6;

-- 요약 테이블
INSERT INTO company_risk_latest (corp_code, base_date, total_score, grade, prev_grade, last_grade_change_date,
                                 last_grade_change_from, updated_at)
SELECT r.corp_code, r.base_date, r.total_score, r.grade, r.prev_grade,
       DATE_SUB(CURDATE(), INTERVAL CAST(SUBSTRING(r.corp_code, 6) AS UNSIGNED) % 40 DAY),
       IF(CAST(SUBSTRING(r.corp_code, 6) AS UNSIGNED) % 2 = 0 AND r.grade <> 'NORMAL', 'NORMAL', 'DANGER'), NOW()
FROM risk_score r WHERE r.base_date = (SELECT MAX(d) FROM perf_day);

-- 재무: 대상 기업 × 2019Q1 ~ 2026Q3, 10%는 정정 전 버전이 하나 더 있다
INSERT INTO financial_ratio (corp_code, fiscal_year, quarter, source_rcept_no, disclosed_date, is_latest, fs_div,
                             q4_derived, total_assets, total_liabilities, total_equity, capital_stock, revenue,
                             operating_income, net_income, debt_ratio, operating_margin, capital_impairment)
SELECT LPAD(90000000 + s.n, 8, '0'), 2019 + q.n DIV 4, q.n % 4 + 1,
       CONCAT(2019 + q.n DIV 4, '0515', LPAD(s.n * 40 + q.n, 6, '0')) , MAKEDATE(2019 + q.n DIV 4, 135), TRUE, 'CFS',
       q.n % 4 = 3, 1000000000000, 600000000000, 400000000000, 50000000000, 250000000000 + s.n * 1000000,
       10000000000 - (s.n % 5) * 5000000000, 5000000000, 150.00, 4.00, 'NONE'
FROM perf_seq s JOIN perf_seq q ON q.n < 31 WHERE s.n < @targets;
INSERT INTO financial_ratio (corp_code, fiscal_year, quarter, source_rcept_no, disclosed_date, is_latest, fs_div,
                             q4_derived, total_assets, total_liabilities, total_equity, capital_stock, revenue,
                             operating_income, net_income, debt_ratio, operating_margin, capital_impairment)
SELECT corp_code, fiscal_year, quarter, CONCAT(LEFT(source_rcept_no, 8), '9', RIGHT(source_rcept_no, 5)),
       disclosed_date, FALSE, fs_div, q4_derived, total_assets, total_liabilities, total_equity, capital_stock,
       revenue, operating_income, net_income, debt_ratio, operating_margin, capital_impairment
FROM financial_ratio WHERE (fiscal_year + quarter + CAST(SUBSTRING(corp_code, 6) AS UNSIGNED)) % 10 = 0;

-- 감사의견: 대상 기업 × 2019 ~ 2025
INSERT INTO audit_opinion (corp_code, fiscal_year, rcept_no, opinion, raw_opinion, disclosed_date, is_latest)
SELECT LPAD(90000000 + s.n, 8, '0'), 2019 + y.n, CONCAT(2020 + y.n, '0320', LPAD(s.n * 10 + y.n, 6, '0')),
       IF(s.n % 50 = 7, 'QUALIFIED', 'CLEAN'), '적정의견', MAKEDATE(2020 + y.n, 79), TRUE
FROM perf_seq s JOIN perf_seq y ON y.n < 7 WHERE s.n < @targets;

-- 공시: 대상 기업 × @disclosures건, 기간 전체에 고르게
INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                                rcept_date, collected_at, classified_at)
SELECT CONCAT(DATE_FORMAT(dt, '%Y%m%d'), LPAD(seq, 6, '0')), corp_code, title, title, '제출인', k % 5 = 0, dt, NOW(), NOW()
FROM (SELECT LPAD(90000000 + s.n, 8, '0') AS corp_code, s.n * 400 + k.n AS seq, k.n AS k,
             DATE_ADD('2019-01-02', INTERVAL (k.n * @span DIV @disclosures + s.n % 7) % (@span + 1) DAY) AS dt,
             ELT(k.n % 6 + 1, '분기보고서', '주요사항보고서(유상증자결정)', '[기재정정]소송등의제기ㆍ신청',
                 '전환사채권발행결정', '최대주주변경', '임원ㆍ주요주주특정증권등소유상황보고서') AS title
      FROM perf_seq s JOIN perf_seq k ON k.n < @disclosures WHERE s.n < @targets) x;

-- 위험 이벤트: 공시의 약 6%. 상태 90% ACTIVE, 나머지는 정정·철회·확인 필요
INSERT INTO risk_event (corp_code, rcept_no, event_type, severity, event_date, disclosed_date, status,
                        status_effective_date, origin_rcept_no, rule_id, created_at, updated_at)
SELECT corp_code, rcept_no,
       ELT(g % 8 + 1, 'LAWSUIT', 'CONVERTIBLE_BOND', 'CAPITAL_INCREASE', 'MAJOR_SHAREHOLDER_CHANGE', 'TRADING_HALT',
           'EMBEZZLEMENT', 'MANAGED_STOCK', 'DEFAULT_ON_DEBT'),
       ELT(g % 4 + 1, 'CRITICAL', 'HIGH', 'MEDIUM', 'LOW'), rcept_date, rcept_date,
       CASE WHEN g % 30 = 1 THEN 'CORRECTED' WHEN g % 30 = 2 THEN 'WITHDRAWN' WHEN g % 30 = 3 THEN 'NEEDS_REVIEW'
            ELSE 'ACTIVE' END,
       IF(g % 30 IN (1, 2), rcept_date, NULL), NULL, 1, NOW(), NOW()
FROM (SELECT d.*, CAST(RIGHT(rcept_no, 6) AS UNSIGNED) AS h, CAST(RIGHT(rcept_no, 6) AS UNSIGNED) DIV 16 AS g FROM disclosure_staging d) x
WHERE h % 16 = 0 OR h % 16 = 3 AND h % 7 = 0;

-- 회원·담당 기업·알림
INSERT INTO member (id, kakao_id, nickname, department, role, status, privacy_agreed_at, created_at, updated_at)
SELECT n + 1, 800000000 + n, CONCAT('측정', n + 1), '기업여신부', IF(n = 0, 'ADMIN', 'USER'), 'ACTIVE',
       NOW() - INTERVAL 400 DAY, NOW() - INTERVAL 400 DAY, NOW() - INTERVAL 400 DAY
FROM perf_seq WHERE n < @members;

INSERT INTO member_portfolio (member_id, corp_code, created_at)
SELECT m.n + 1, LPAD(90000000 + (m.n * 7 + j.n) % @targets, 8, '0'), NOW() - INTERVAL 400 DAY
FROM perf_seq m JOIN perf_seq j ON j.n < 30 WHERE m.n < @members;

INSERT INTO notification (member_id, type, corp_code, ref_key, title, read_at, created_at)
SELECT m.n + 1, IF(j.n % 2 = 0, 'RISK_EVENT', 'GRADE_DOWN'), LPAD(90000000 + (m.n * 7 + j.n % 30) % @targets, 8, '0'),
       CONCAT('k', j.n), '알림 제목', IF(j.n < 20, NULL, NOW()), NOW() - INTERVAL j.n HOUR
FROM perf_seq m JOIN perf_seq j ON j.n < 2000 WHERE m.n < @members;

-- 배치 실행 기록: Job 5개 × 2년
INSERT INTO batch_job_log (job_name, status, started_at, ended_at, read_count, write_count, fail_count, message)
SELECT ELT(j.n + 1, 'COMPANY_MASTER', 'DISCLOSURE_COLLECT', 'STOCK_PRICE', 'FINANCIAL_COLLECT', 'RISK_SCORE'),
       'SUCCESS', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL d.n DAY), '06:00:00') - INTERVAL j.n HOUR,
       TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL d.n DAY), '06:05:00') - INTERVAL j.n HOUR, 100, 100, 0, NULL
FROM perf_seq d JOIN perf_seq j ON j.n < 5 WHERE d.n < 730 ORDER BY 3;

DROP TABLE perf_seq;
DROP TABLE perf_day;
SET unique_checks = 1;
SET foreign_key_checks = 1;

ANALYZE TABLE company, stock_price_daily, risk_score, risk_score_reason, company_risk_latest, financial_ratio,
    audit_opinion, disclosure_staging, risk_event, member_portfolio, notification, batch_job_log;
