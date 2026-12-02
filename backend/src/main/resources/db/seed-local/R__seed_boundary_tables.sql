-- =====================================================================
-- 로컬 샘플 seed: 경계 테이블 (합의서 14-1, 작성 신훈교)
--   - local 프로필에서만 적용 (db/seed-local). dev·test에는 들어가지 않는다
--   - 날짜는 모두 CURDATE() 기준 상대 날짜. 반복 스크립트는 파일이 바뀔 때만 다시 실행되므로
--     날짜를 오늘로 다시 맞추려면 로컬 DB 초기화: docker compose down -v 후 재기동
--   - 기업은 실제 corp_code·기업명, 점수·이벤트·재무·주가는 가짜 값
--   - 다시 실행돼도 깨지지 않도록 맨 앞에서 seed 기업의 행을 지우고 넣는다
--   - 검증: tools/seed/check_seed.sql
-- =====================================================================

-- ---------------------------------------------------------------------
-- 0. seed 기업 정의 (임시 테이블)
--    s_before: 변동 전 점수, jn: 며칠 전에 등급이 바뀌었나(-1 = 변동 없음), s_after: 변동 후 점수(= 최신 점수)
--    min_n: 점수가 있는 가장 최근 날 (상장폐지 기업은 폐지일 이후 계산 중단)
-- ---------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_seed_company;
CREATE TEMPORARY TABLE tmp_seed_company (
    idx INT, corp_code CHAR(8), stock_code VARCHAR(6), corp_name VARCHAR(100), market VARCHAR(10),
    industry_code VARCHAR(10), industry_name VARCHAR(100), industry_group VARCHAR(30),
    listing_status VARCHAR(10), delisted_n INT, is_target BOOLEAN,
    s_before INT, jn INT, s_after INT, min_n INT,
    assets BIGINT, debt_ratio INT, revenue BIGINT, margin DECIMAL(5,2), impairment VARCHAR(10),
    price INT, shares BIGINT
);
INSERT INTO tmp_seed_company VALUES
-- idx corp_code   stock   이름             시장      업종코드  업종명                         묶음                         상태      폐지 대상   전  jn  후  min  자산(원)        부채% 분기매출(원)     마진%   자본잠식   주가    주식수
( 1, '00153861', '009410', '태영건설',       'KOSPI',  '41221', '토목 건설업',                  'CONSTRUCTION',              'LISTED',   NULL, TRUE,  52, 40, 70,  0, 3200000000000,   0, 450000000000,  -6.50, 'FULL',     2500,  58000000),
( 2, '00125974', '001470', '삼부토건',       'KOSPI',  '41221', '토목 건설업',                  'CONSTRUCTION',              'LISTED',   NULL, TRUE,  50,  0, 65,  0,  420000000000, 180,  45000000000,  -3.20, 'NONE',     1200, 120000000),
( 3, '00806972', '127160', '매직마이크로',   'KOSDAQ', '262',   '전자부품 제조업',              'SEMICONDUCTOR_ELECTRONICS', 'DELISTED',   30, TRUE,  72, -1, 72, 30,   60000000000, 310,   5000000000, -12.00, 'NONE',      800,  40000000),
( 4, '00138242', '003620', 'KG모빌리티',     'KOSPI',  '301',   '자동차용 엔진 및 자동차 제조업', 'AUTO_PARTS',                'LISTED',   NULL, TRUE,  43, -1, 43,  0, 4100000000000, 245, 950000000000,  -1.80, 'NONE',     5200, 190000000),
( 5, '00106119', '001570', '금양',           'KOSPI',  '201',   '기초 화학물질 제조업',         'CHEMICAL_MATERIAL',         'LISTED',   NULL, TRUE,  30,  0, 50,  0,  900000000000, 170, 120000000000,   2.10, 'NONE',    15000,  58000000),
( 6, '00126089', '000300', 'DH오토넥스',     'KOSPI',  '303',   '자동차 부품 제조업',           'AUTO_PARTS',                'LISTED',   NULL, TRUE,  47,  0, 35,  0,  700000000000, 210, 160000000000,   0.90, 'PARTIAL',   600, 230000000),
( 7, '01051092', '241820', '피씨엘',         'KOSDAQ', '213',   '의약품 제조업',                'BIO_PHARMA',                'LISTED',   NULL, TRUE,  25, -1, 25,  0,   45000000000,  90,   1500000000, -40.00, 'NONE',     2100,  30000000),
( 8, '00627029', '099520', 'DGI',            'KOSDAQ', '26519', '기타 전자기기 제조업',         'SEMICONDUCTOR_ELECTRONICS', 'LISTED',   NULL, TRUE,  10,  5, 25,  0,   80000000000, 120,  12000000000,   3.50, 'NONE',     3100,  25000000),
( 9, '01084364', '208860', '다산디엠씨',     'KOSDAQ', '58222', '응용 소프트웨어 개발 및 공급업', 'IT_SOFTWARE',               'LISTED',   NULL, TRUE,  35, -1, 35,  0,   30000000000, 140,   4000000000,   1.20, 'NONE',     1700,  20000000),
(10, '01077577', '215360', '우리산업',       'KOSDAQ', '303',   '자동차 부품 제조업',           'AUTO_PARTS',                'LISTED',   NULL, TRUE,   0, -1,  0,  0,  250000000000,  95,  70000000000,   6.20, 'NONE',    16000,  10000000),
(11, '00141413', '012280', '영화금속',       'KOSPI',  '303',   '자동차 부품 제조업',           'AUTO_PARTS',                'LISTED',   NULL, TRUE,  10, -1, 10,  0,  180000000000, 110,  45000000000,   4.10, 'NONE',     1500,  40000000),
(12, '00109718', '003960', '사조대림',       'KOSPI',  '10211', '수산물 가공 및 저장 처리업',    'FOOD_BEVERAGE',             'LISTED',   NULL, TRUE,   5, -1,  5,  0, 1300000000000, 130, 480000000000,   5.30, 'NONE',    38000,   9000000),
(13, '00170877', '018120', '진로발효',       'KOSDAQ', '11121', '주정 제조업',                  'FOOD_BEVERAGE',             'LISTED',   NULL, TRUE,  15, -1, 15,  0,  150000000000, 230,  25000000000,   8.00, 'NONE',    21000,   7500000),
(14, '00260408', '036580', '팜스코',         'KOSPI',  '108',   '동물용 사료 및 조제식품 제조업', 'FOOD_BEVERAGE',             'LISTED',   NULL, TRUE,   8, -1,  8,  0, 1100000000000, 150, 380000000000,   2.40, 'NONE',     2900,  37000000),
(15, '01267684', '284740', '쿠쿠홈시스',     'KOSPI',  '762',   '개인 및 가정용품 임대업',      'ETC',                       'LISTED',   NULL, TRUE,  10, -1, 10,  0,  900000000000,  80, 250000000000,  12.50, 'NONE',    22000,  22000000),
(16, '00148443', '002620', '제일파마홀딩스', 'KOSPI',  NULL,    NULL,                           NULL,                        'LISTED',   NULL, TRUE,   6, -1,  6,  0,  700000000000, 100, 200000000000,   1.50, 'NONE',     9500,  15000000),
(17, '00186452', '029480', '광무',           'KOSDAQ', '26410', '유선 통신장비 제조업',         'SEMICONDUCTOR_ELECTRONICS', 'LISTED',   NULL, TRUE,  15, -1, 15,  0,   70000000000,  60,   9000000000,  -5.00, 'NONE',      900,  60000000),
(18, '00413417', '073560', '우리손에프앤지', 'KOSDAQ', '101',   '도축, 육류 가공 및 저장 처리업', 'FOOD_BEVERAGE',             'LISTED',   NULL, FALSE, 10, -1, 10,  0,  200000000000, 120,  40000000000,   3.00, 'NONE',     1300,  80000000),
(19, '00145668', '001840', '이화공영',       'KOSDAQ', '411',   '건물 건설업',                  'CONSTRUCTION',              'LISTED',   NULL, TRUE,  10, -1, 10,  0,   90000000000, 140,  25000000000,   1.10, 'NONE',     2600,  19000000),
(20, '01099667', '217480', '에스디생명공학', 'KOSDAQ', '20423', '화장품 제조업',                'CHEMICAL_MATERIAL',         'LISTED',   NULL, TRUE,  15, -1, 15,  0,   60000000000, 260,  10000000000,   0.80, 'NONE',     1100,  35000000);

-- ---------------------------------------------------------------------
-- 1. 기존 seed 행 지우기
-- ---------------------------------------------------------------------
DELETE FROM risk_score_reason   WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM company_risk_latest WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM risk_score          WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM risk_event          WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM disclosure_staging  WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM audit_opinion       WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM financial_ratio     WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM stock_price_daily   WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM company             WHERE corp_code IN (SELECT corp_code FROM tmp_seed_company);
DELETE FROM batch_job_log       WHERE message LIKE '[seed]%';

-- ---------------------------------------------------------------------
-- 2. company
-- ---------------------------------------------------------------------
INSERT INTO company (corp_code, stock_code, corp_name, market, industry_code, industry_name, industry_group,
                     listing_status, delisted_date, fs_div, is_target, updated_at)
SELECT corp_code, stock_code, corp_name, market, industry_code, industry_name, industry_group,
       listing_status, IF(delisted_n IS NULL, NULL, CURDATE() - INTERVAL delisted_n DAY), 'CFS', is_target, NOW()
FROM tmp_seed_company;

-- ---------------------------------------------------------------------
-- 3. risk_score: 기업마다 최근 90일 일별 점수 (상장폐지 기업은 폐지일까지)
--    등급: 0~19 NORMAL / 20~39 WATCH / 40~59 CAUTION / 60~ DANGER
--    변동 없는 구간은 ±2 안에서 흔들리게 해서 차트가 평평하지 않게 (등급 경계는 넘지 않음)
-- ---------------------------------------------------------------------
INSERT INTO risk_score (corp_code, base_date, total_score, grade, prev_grade, grade_changed, rule_version, calculated_at)
WITH RECURSIVE d (n) AS (
    SELECT 0 UNION ALL SELECT n + 1 FROM d WHERE n < 89
), s AS (
    SELECT c.corp_code, CURDATE() - INTERVAL d.n DAY AS base_date,
           CASE WHEN d.n <= c.jn THEN c.s_after
                ELSE GREATEST(0, c.s_before + IF(d.n > c.min_n, MOD(d.n * 7, 5) - 2, 0)) END AS score
    FROM tmp_seed_company c JOIN d ON d.n >= c.min_n
), g AS (
    SELECT corp_code, base_date, score,
           CASE WHEN score >= 60 THEN 'DANGER' WHEN score >= 40 THEN 'CAUTION'
                WHEN score >= 20 THEN 'WATCH' ELSE 'NORMAL' END AS grade
    FROM s
)
SELECT corp_code, base_date, score, grade,
       LAG(grade) OVER w,
       IFNULL(LAG(grade) OVER w <> grade, FALSE),
       'seed-v0',
       TIMESTAMP(base_date, '08:10:00')
FROM g
WINDOW w AS (PARTITION BY corp_code ORDER BY base_date);

-- ---------------------------------------------------------------------
-- 4. company_risk_latest: risk_score 최신 행과 일치
-- ---------------------------------------------------------------------
INSERT INTO company_risk_latest (corp_code, base_date, total_score, grade, prev_grade,
                                 last_grade_change_date, last_grade_change_from, updated_at)
SELECT r.corp_code, r.base_date, r.total_score, r.grade, r.prev_grade, ch.base_date, ch.prev_grade, NOW()
FROM risk_score r
JOIN (SELECT corp_code, MAX(base_date) AS mb FROM risk_score GROUP BY corp_code) m
  ON m.corp_code = r.corp_code AND m.mb = r.base_date
LEFT JOIN (SELECT corp_code, MAX(base_date) AS lc FROM risk_score WHERE grade_changed GROUP BY corp_code) l
  ON l.corp_code = r.corp_code
LEFT JOIN risk_score ch ON ch.corp_code = l.corp_code AND ch.base_date = l.lc
WHERE r.corp_code IN (SELECT corp_code FROM tmp_seed_company);

-- ---------------------------------------------------------------------
-- 5. 공시 이벤트 (risk_event, disclosure_staging)
--    접수번호: 날짜 8자리 + '7' + 일련번호 5자리 (가짜, 14자리)
-- ---------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_seed_event;
CREATE TEMPORARY TABLE tmp_seed_event (
    id INT, corp_code CHAR(8), n INT, title VARCHAR(300), filer VARCHAR(100), is_exchange BOOLEAN,
    event_type VARCHAR(40), severity VARCHAR(10), status VARCHAR(15), eff_n INT, origin_id INT, event_n INT,
    rcept_no CHAR(14)
);
INSERT INTO tmp_seed_event (id, corp_code, n, title, filer, is_exchange, event_type, severity, status, eff_n, origin_id, event_n) VALUES
-- id  기업        며칠전 제목                                                       제출인              거래소  유형                       심각도      상태           상태일 원공시 사건일
( 1, '00125974',   1, '회생절차개시신청',                                          '삼부토건',          FALSE, 'REHABILITATION',          'CRITICAL', 'ACTIVE',        NULL, NULL, NULL),
( 2, '00153861',  40, '주권매매거래정지 (상장폐지사유 발생)',                      '유가증권시장본부',  TRUE,  'DELISTING_CAUSE',         'CRITICAL', 'ACTIVE',        NULL, NULL, NULL),
( 3, '00153861',  41, '관리종목지정 (자본잠식률 50% 이상)',                        '유가증권시장본부',  TRUE,  'MANAGED_STOCK',           'HIGH',     'ACTIVE',        NULL, NULL, NULL),
( 4, '00138242', 190, '횡령ㆍ배임혐의발생',                                        'KG모빌리티',        FALSE, 'EMBEZZLEMENT',            'HIGH',     'ACTIVE',        NULL, NULL, NULL),
( 5, '00106119',  60, '감사보고서 제출 지연 및 비적정설에 대한 조회공시 요구',     '유가증권시장본부',  TRUE,  'AUDIT_RUMOR',             'HIGH',     'ACTIVE',        NULL, NULL, NULL),
( 6, '00106119',  20, '최대주주변경',                                              '금양',              FALSE, 'MAJOR_SHAREHOLDER_CHANGE', 'MEDIUM',  'ACTIVE',        NULL, NULL, NULL),
( 7, '00627029',   5, '불성실공시법인지정',                                        '코스닥시장본부',    TRUE,  'UNFAITHFUL_DISCLOSURE',   'MEDIUM',   'ACTIVE',        NULL, NULL, NULL),
( 8, '00627029',  10, '투자주의환기종목지정',                                      '코스닥시장본부',    TRUE,  'MANAGED_WARNING',         'LOW',      'ACTIVE',        NULL, NULL, NULL),
( 9, '01084364',  30, '기타시장안내 (상장적격성 실질심사 사유 발생)',              '코스닥시장본부',    TRUE,  'LISTING_REVIEW',          'HIGH',     'ACTIVE',        NULL, NULL, NULL),
(10, '01051092',  15, '주요사항보고서(유상증자결정)',                              '피씨엘',            FALSE, 'CAPITAL_INCREASE',        'MEDIUM',   'CORRECTED',       12, NULL, NULL),
(11, '01051092',  12, '[기재정정]주요사항보고서(유상증자결정)',                    '피씨엘',            FALSE, 'CAPITAL_INCREASE',        'MEDIUM',   'ACTIVE',        NULL,   10,   15),
(12, '00141413',  25, '최대주주변경',                                              '영화금속',          FALSE, 'MAJOR_SHAREHOLDER_CHANGE', 'MEDIUM',  'ACTIVE',        NULL, NULL, NULL),
(13, '00109718', 200, '소송등의제기ㆍ신청(일정금액 이상의 청구)',                  '사조대림',          FALSE, 'LAWSUIT',                 'LOW',      'ACTIVE',        NULL, NULL, NULL),
(14, '00260408', 100, '주요사항보고서(유상증자결정)',                              '팜스코',            FALSE, 'CAPITAL_INCREASE',        'LOW',      'ACTIVE',        NULL, NULL, NULL),
(15, '01267684',  50, '주요사항보고서(전환사채권발행결정)',                        '쿠쿠홈시스',        FALSE, 'CONVERTIBLE_BOND',        'LOW',      'ACTIVE',        NULL, NULL, NULL),
(16, '00148443', 150, '소송등의제기ㆍ신청(일정금액 이상의 청구)',                  '제일파마홀딩스',    FALSE, 'LAWSUIT',                 'LOW',      'ACTIVE',        NULL, NULL, NULL),
(17, '00145668',  70, '주요사항보고서(유상증자결정)',                              '이화공영',          FALSE, 'CAPITAL_INCREASE',        'MEDIUM',   'WITHDRAWN',       60, NULL, NULL),
(18, '00186452',   3, '주권매매거래정지 (기타)',                                   '코스닥시장본부',    TRUE,  'TRADING_HALT',            'MEDIUM',   'NEEDS_REVIEW',  NULL, NULL, NULL),
(19, '00806972', 120, '주권매매거래정지 (상장폐지사유 발생)',                      '코스닥시장본부',    TRUE,  'DELISTING_CAUSE',         'CRITICAL', 'ACTIVE',        NULL, NULL, NULL);
UPDATE tmp_seed_event SET rcept_no = CONCAT(DATE_FORMAT(CURDATE() - INTERVAL n DAY, '%Y%m%d'), '7', LPAD(id, 5, '0'));

INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                                rcept_date, collected_at, classified_at)
SELECT rcept_no, corp_code, title, REGEXP_REPLACE(title, ' +', ' '), filer, is_exchange,
       CURDATE() - INTERVAL n DAY, TIMESTAMP(CURDATE() - INTERVAL n DAY, '18:05:00'),
       TIMESTAMP(CURDATE() - INTERVAL n DAY, '18:06:00')
FROM tmp_seed_event;

INSERT INTO risk_event (corp_code, rcept_no, event_type, severity, event_date, disclosed_date, status,
                        status_effective_date, origin_rcept_no, rule_id, created_at, updated_at)
SELECT e.corp_code, e.rcept_no, e.event_type, e.severity,
       CURDATE() - INTERVAL IFNULL(e.event_n, e.n) DAY,          -- 정정 이벤트는 원 이벤트 날짜 승계
       CURDATE() - INTERVAL e.n DAY,
       e.status,
       IF(e.eff_n IS NULL, NULL, CURDATE() - INTERVAL e.eff_n DAY),
       -- 원 공시 접수번호: 원 이벤트의 공시일(= 승계한 사건일) + 원 이벤트 id로 만든다
       -- (MySQL은 임시 테이블을 한 쿼리에서 두 번 열 수 없어 자기 조인 대신 계산)
       IF(e.origin_id IS NULL, NULL,
          CONCAT(DATE_FORMAT(CURDATE() - INTERVAL e.event_n DAY, '%Y%m%d'), '7', LPAD(e.origin_id, 5, '0'))),
       NULL, NOW(), NOW()
FROM tmp_seed_event e;

-- 철회 공시 자체 (이벤트 행은 만들지 않음, 4-3): 이화공영 유상증자 철회
INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                                rcept_date, collected_at, classified_at)
VALUES (CONCAT(DATE_FORMAT(CURDATE() - INTERVAL 60 DAY, '%Y%m%d'), '700020'), '00145668',
        '기타주요경영사항(유상증자결정(제3자배정)철회)', '기타주요경영사항(유상증자결정(제3자배정)철회)', '이화공영', FALSE,
        CURDATE() - INTERVAL 60 DAY, TIMESTAMP(CURDATE() - INTERVAL 60 DAY, '18:05:00'),
        TIMESTAMP(CURDATE() - INTERVAL 60 DAY, '18:06:00'));

-- 아직 분류 안 된 공시 (classified_at NULL, 분류기 연동 확인용)
INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                                rcept_date, collected_at, classified_at)
VALUES
(CONCAT(DATE_FORMAT(CURDATE(), '%Y%m%d'), '700021'), '00125974', '주권매매거래정지  (회생절차 개시신청)', '주권매매거래정지 (회생절차 개시신청)', '유가증권시장본부', TRUE,  CURDATE(), NOW(), NULL),
(CONCAT(DATE_FORMAT(CURDATE(), '%Y%m%d'), '700022'), '00106119', '감사보고서제출',                         '감사보고서제출',                       '금양',             FALSE, CURDATE(), NOW(), NULL),
(CONCAT(DATE_FORMAT(CURDATE(), '%Y%m%d'), '700023'), '00627029', '타법인주식및출자증권취득결정',           '타법인주식및출자증권취득결정',         'DGI',              FALSE, CURDATE(), NOW(), NULL),
(CONCAT(DATE_FORMAT(CURDATE(), '%Y%m%d'), '700024'), '01084364', '기타시장안내 (상장적격성 실질심사 관련 안내)', '기타시장안내 (상장적격성 실질심사 관련 안내)', '코스닥시장본부', TRUE, CURDATE(), NOW(), NULL);

-- ---------------------------------------------------------------------
-- 6. financial_ratio: 기업마다 최근 8개 분기 (공시일이 오늘 이후인 분기는 뺌)
--    FULL 자본잠식: 자본 < 0 → debt_ratio NULL / PARTIAL: 0 < 자본 < 자본금
-- ---------------------------------------------------------------------
INSERT INTO financial_ratio (corp_code, fiscal_year, quarter, source_rcept_no, disclosed_date, is_latest, fs_div, q4_derived,
                             total_assets, total_liabilities, total_equity, capital_stock, revenue, operating_income,
                             net_income, debt_ratio, operating_margin, capital_impairment)
WITH RECURSIVE k (k) AS (
    SELECT 1 UNION ALL SELECT k + 1 FROM k WHERE k < 8
), q AS (
    SELECT k.k, YEAR(CURDATE() - INTERVAL 3 * k.k MONTH) AS fy, QUARTER(CURDATE() - INTERVAL 3 * k.k MONTH) AS qt
    FROM k
), base AS (
    SELECT c.*, q.k, q.fy, q.qt,
           MAKEDATE(q.fy, 1) + INTERVAL q.qt * 3 MONTH - INTERVAL 1 DAY
               + INTERVAL IF(q.qt = 4, 80, 44) DAY AS disclosed,
           ROUND(c.assets * (1 - 0.01 * q.k)) AS a,
           CASE WHEN c.corp_code = '01051092' AND q.k = 2 THEN 0
                ELSE ROUND(c.revenue * (1 + 0.03 * MOD(q.k, 3))) END AS rev
    FROM tmp_seed_company c CROSS JOIN q
), v AS (
    SELECT b.*,
           CASE b.impairment WHEN 'FULL' THEN -ROUND(b.a * 0.1) ELSE ROUND(b.a * 100 / (100 + b.debt_ratio)) END AS eq,
           ROUND(b.rev * b.margin / 100) AS oi
    FROM base b
)
SELECT corp_code, fy, qt,
       CONCAT(DATE_FORMAT(disclosed, '%Y%m%d'), '8', LPAD(idx, 3, '0'), LPAD(k, 2, '0')),
       disclosed, TRUE, 'CFS', qt = 4,
       a, a - eq, eq,
       CASE impairment WHEN 'FULL' THEN ROUND(a * 0.05) WHEN 'PARTIAL' THEN ROUND(eq * 1.6) ELSE ROUND(eq * 0.2) END,
       rev, oi, ROUND(oi * 0.7),
       IF(eq <= 0, NULL, ROUND((a - eq) * 100 / eq, 2)),
       IF(rev = 0, NULL, ROUND(oi * 100 / rev, 2)),
       impairment
FROM v
WHERE disclosed <= CURDATE();

-- 정정 버전: 진로발효 2분기 전 보고서를 고친 것처럼, 같은 분기에 옛 버전 1행 추가 (is_latest = FALSE)
INSERT INTO financial_ratio (corp_code, fiscal_year, quarter, source_rcept_no, disclosed_date, is_latest, fs_div, q4_derived,
                             total_assets, total_liabilities, total_equity, capital_stock, revenue, operating_income,
                             net_income, debt_ratio, operating_margin, capital_impairment)
SELECT corp_code, fiscal_year, quarter,
       CONCAT(DATE_FORMAT(disclosed_date - INTERVAL 20 DAY, '%Y%m%d'), '6', SUBSTRING(source_rcept_no, 10, 5)),
       disclosed_date - INTERVAL 20 DAY, FALSE, fs_div, q4_derived,
       total_assets, total_liabilities, total_equity, capital_stock,
       ROUND(revenue * 1.10), ROUND(operating_income * 1.25), ROUND(net_income * 1.25),
       debt_ratio, ROUND(operating_income * 1.25 * 100 / (revenue * 1.10), 2), capital_impairment
FROM financial_ratio
WHERE corp_code = '00170877'
  AND (fiscal_year, quarter) = (YEAR(CURDATE() - INTERVAL 6 MONTH), QUARTER(CURDATE() - INTERVAL 6 MONTH));

-- ---------------------------------------------------------------------
-- 7. audit_opinion: 최근 2개 사업연도. 금양 최근 연도는 의견거절
-- ---------------------------------------------------------------------
INSERT INTO audit_opinion (corp_code, fiscal_year, rcept_no, opinion, raw_opinion, disclosed_date, is_latest)
WITH y (back) AS (SELECT 1 UNION ALL SELECT 2)
SELECT c.corp_code, YEAR(CURDATE()) - y.back,
       CONCAT(YEAR(CURDATE()) - y.back + 1, '0320', '9', LPAD(c.idx, 3, '0'), LPAD(y.back, 2, '0')),
       IF(c.corp_code = '00106119' AND y.back = 1, 'DISCLAIMER', 'CLEAN'),
       IF(c.corp_code = '00106119' AND y.back = 1, '의견거절', '적정의견'),
       MAKEDATE(YEAR(CURDATE()) - y.back + 1, 1) + INTERVAL 2 MONTH + INTERVAL 19 DAY,
       TRUE
FROM tmp_seed_company c CROSS JOIN y
WHERE c.listing_status = 'LISTED';

-- ---------------------------------------------------------------------
-- 8. stock_price_daily: 최근 1년, 주말·휴장일 제외. 상장폐지 기업은 폐지일 이후 없음
--    삼부토건만 최근 3개월 동안 -45% 하락 (PRICE_DROP_3M 근거와 일치)
-- ---------------------------------------------------------------------
INSERT INTO stock_price_daily (corp_code, trade_date, close_price, volume, market_cap)
WITH RECURSIVE d (n) AS (
    SELECT 1 UNION ALL SELECT n + 1 FROM d WHERE n < 365
), p AS (
    SELECT c.corp_code, c.idx, c.shares, CURDATE() - INTERVAL d.n DAY AS td,
           CASE WHEN c.corp_code = '00125974'
                THEN ROUND(c.price * IF(d.n >= 91, 1, 1 - 0.45 * (91 - d.n) / 90))
                ELSE ROUND(c.price * (1 + 0.08 * SIN(d.n / 15 + c.idx))) END AS close_price,
           d.n
    FROM tmp_seed_company c JOIN d ON d.n > IFNULL(c.delisted_n, 0)
)
SELECT corp_code, td, close_price, 100000 + MOD(n * 37 + idx * 101, 50000), close_price * shares
FROM p
WHERE DAYOFWEEK(td) NOT IN (1, 7)
  AND NOT EXISTS (SELECT 1 FROM market_holiday h WHERE h.holiday_date = p.td);

-- ---------------------------------------------------------------------
-- 9. risk_score_reason: 최신 기준일 근거. applied = TRUE 점수 합 = 최신 total_score
--    (상장폐지 기업은 근거 없음, 우리산업은 근거 없는 NORMAL)
-- ---------------------------------------------------------------------
SET @fin_key = CONCAT(YEAR(CURDATE() - INTERVAL 3 MONTH), 'Q', QUARTER(CURDATE() - INTERVAL 3 MONTH));
SET @price_key = CONCAT(DATE_FORMAT(CURDATE() - INTERVAL 91 DAY, '%Y-%m-%d'), '~', DATE_FORMAT(CURDATE() - INTERVAL 1 DAY, '%Y-%m-%d'));

INSERT INTO risk_score_reason (corp_code, base_date, reason_type, reason_code, risk_group, measured_value, threshold_value,
                               base_score, decay_factor, score, applied, ref_rcept_no, ref_key)
SELECT r.corp_code, CURDATE(), r.reason_type, r.reason_code, r.risk_group, r.measured, r.threshold,
       r.base_score, r.decay, ROUND(r.base_score * r.decay), r.applied,
       e.rcept_no,
       CASE r.ref WHEN 'FIN' THEN @fin_key WHEN 'PRICE' THEN @price_key END
FROM (
    -- 기업        유형         근거 코드                          위험 그룹                   측정값    기준값  기본점수 감쇠  반영  이벤트id 참조
    SELECT '00153861' AS corp_code, 'FINANCIAL' AS reason_type, 'CAPITAL_IMPAIRMENT_FULL' AS reason_code, 'CAPITAL' AS risk_group,
           NULL AS measured, NULL AS threshold, 30 AS base_score, 1.00 AS decay, TRUE AS applied, NULL AS event_id, 'FIN' AS ref
    UNION ALL SELECT '00153861', 'EVENT',     'EVENT_DELISTING_CAUSE',          'LISTING',                  NULL,    NULL, 40, 1.00, TRUE,     2, NULL
    UNION ALL SELECT '00153861', 'EVENT',     'EVENT_MANAGED_STOCK',            'LISTING',                  NULL,    NULL, 20, 1.00, FALSE,    3, NULL
    UNION ALL SELECT '00125974', 'EVENT',     'EVENT_REHABILITATION',           'REHABILITATION',           NULL,    NULL, 50, 1.00, TRUE,     1, NULL
    UNION ALL SELECT '00125974', 'MARKET',    'PRICE_DROP_3M',                  'MARKET',                 -45.00, -40.00, 15, 1.00, TRUE,  NULL, 'PRICE'
    UNION ALL SELECT '00138242', 'FINANCIAL', 'DEBT_RATIO_OVER',                'LEVERAGE',               245.00, 200.00, 15, 1.00, TRUE,  NULL, 'FIN'
    UNION ALL SELECT '00138242', 'FINANCIAL', 'CONSECUTIVE_OPERATING_LOSS',     'PROFITABILITY',            2.00,   2.00, 15, 1.00, TRUE,  NULL, 'FIN'
    UNION ALL SELECT '00138242', 'EVENT',     'EVENT_EMBEZZLEMENT',             'EMBEZZLEMENT',             NULL,    NULL, 25, 0.50, TRUE,     4, NULL
    UNION ALL SELECT '00106119', 'EVENT',     'AUDIT_NON_CLEAN',                'AUDIT',                    NULL,    NULL, 40, 1.00, TRUE,  NULL, NULL
    UNION ALL SELECT '00106119', 'EVENT',     'EVENT_AUDIT_RUMOR',              'AUDIT',                    NULL,    NULL, 30, 1.00, FALSE,    5, NULL
    UNION ALL SELECT '00106119', 'EVENT',     'EVENT_MAJOR_SHAREHOLDER_CHANGE', 'MAJOR_SHAREHOLDER_CHANGE', NULL,    NULL, 10, 1.00, TRUE,     6, NULL
    UNION ALL SELECT '00126089', 'FINANCIAL', 'CAPITAL_IMPAIRMENT_PARTIAL',     'CAPITAL',                  NULL,    NULL, 20, 1.00, TRUE,  NULL, 'FIN'
    UNION ALL SELECT '00126089', 'FINANCIAL', 'DEBT_RATIO_OVER',                'LEVERAGE',               210.00, 200.00, 15, 1.00, TRUE,  NULL, 'FIN'
    UNION ALL SELECT '01051092', 'FINANCIAL', 'CONSECUTIVE_OPERATING_LOSS',     'PROFITABILITY',            4.00,   2.00, 15, 1.00, TRUE,  NULL, 'FIN'
    UNION ALL SELECT '01051092', 'EVENT',     'EVENT_CAPITAL_INCREASE',         'CAPITAL_INCREASE',         NULL,    NULL, 10, 1.00, TRUE,    11, NULL
    UNION ALL SELECT '00627029', 'EVENT',     'EVENT_UNFAITHFUL_DISCLOSURE',    'UNFAITHFUL_DISCLOSURE',    NULL,    NULL, 10, 1.00, TRUE,     7, NULL
    UNION ALL SELECT '00627029', 'MARKET',    'MARKET_CAP_DROP',                'MARKET',                 -32.00, -30.00, 10, 1.00, TRUE,  NULL, 'PRICE'
    UNION ALL SELECT '00627029', 'EVENT',     'EVENT_MANAGED_WARNING',          'LISTING',                  NULL,    NULL,  5, 1.00, TRUE,     8, NULL
    UNION ALL SELECT '01084364', 'EVENT',     'EVENT_LISTING_REVIEW',           'LISTING',                  NULL,    NULL, 35, 1.00, TRUE,     9, NULL
    UNION ALL SELECT '00141413', 'EVENT',     'EVENT_MAJOR_SHAREHOLDER_CHANGE', 'MAJOR_SHAREHOLDER_CHANGE', NULL,    NULL, 10, 1.00, TRUE,    12, NULL
    UNION ALL SELECT '00109718', 'EVENT',     'EVENT_LAWSUIT',                  'LAWSUIT',                  NULL,    NULL, 10, 0.50, TRUE,    13, NULL
    UNION ALL SELECT '00170877', 'FINANCIAL', 'DEBT_RATIO_OVER',                'LEVERAGE',               230.00, 200.00, 15, 1.00, TRUE,  NULL, 'FIN'
    UNION ALL SELECT '00260408', 'EVENT',     'EVENT_CAPITAL_INCREASE',         'CAPITAL_INCREASE',         NULL,    NULL, 10, 0.80, TRUE,    14, NULL
    UNION ALL SELECT '01267684', 'EVENT',     'EVENT_CONVERTIBLE_BOND',         'CONVERTIBLE_BOND',         NULL,    NULL, 10, 1.00, TRUE,    15, NULL
    UNION ALL SELECT '00148443', 'EVENT',     'EVENT_LAWSUIT',                  'LAWSUIT',                  NULL,    NULL, 10, 0.60, TRUE,    16, NULL
    UNION ALL SELECT '00186452', 'FINANCIAL', 'CONSECUTIVE_OPERATING_LOSS',     'PROFITABILITY',            3.00,   2.00, 15, 1.00, TRUE,  NULL, 'FIN'
    UNION ALL SELECT '00413417', 'MARKET',    'MARKET_CAP_DROP',                'MARKET',                 -31.00, -30.00, 10, 1.00, TRUE,  NULL, 'PRICE'
    UNION ALL SELECT '00145668', 'MARKET',    'MARKET_CAP_DROP',                'MARKET',                 -33.00, -30.00, 10, 1.00, TRUE,  NULL, 'PRICE'
    UNION ALL SELECT '01099667', 'FINANCIAL', 'DEBT_RATIO_OVER',                'LEVERAGE',               260.00, 200.00, 15, 1.00, TRUE,  NULL, 'FIN'
) r
LEFT JOIN tmp_seed_event e ON e.id = r.event_id;

-- 감사의견 근거는 감사보고서 접수번호를 참조
UPDATE risk_score_reason rr
JOIN audit_opinion a ON a.corp_code = rr.corp_code AND a.opinion = 'DISCLAIMER'
SET rr.ref_rcept_no = a.rcept_no
WHERE rr.reason_code = 'AUDIT_NON_CLEAN' AND rr.corp_code = '00106119';

-- ---------------------------------------------------------------------
-- 10. batch_job_log: Job별 최근 성공 + 실패 1건 + 보류(HELD) 1건
--     지연 화면 확인은 tools/seed/delay_stock_job.sql (기본 seed에는 넣지 않음)
-- ---------------------------------------------------------------------
INSERT INTO batch_job_log (job_name, status, started_at, ended_at, read_count, write_count, fail_count, message)
WITH RECURSIVE d (n) AS (SELECT 0 UNION ALL SELECT n + 1 FROM d WHERE n < 6),
j (job_name, hhmm, cnt) AS (
    SELECT 'DISCLOSURE_COLLECT', '14:00:00', 180 UNION ALL
    SELECT 'STOCK_PRICE_COLLECT', '07:30:00', 250 UNION ALL
    SELECT 'FINANCIAL_COLLECT', '06:00:00', 40 UNION ALL
    SELECT 'RISK_SCORE', '08:10:00', 250
)
SELECT j.job_name, 'SUCCESS',
       TIMESTAMP(CURDATE() - INTERVAL d.n DAY, IF(d.n = 0 AND j.job_name = 'DISCLOSURE_COLLECT' AND CURTIME() < '14:00:00', '00:30:00', j.hhmm)),
       TIMESTAMP(CURDATE() - INTERVAL d.n DAY, IF(d.n = 0 AND j.job_name = 'DISCLOSURE_COLLECT' AND CURTIME() < '14:00:00', '00:30:00', j.hhmm)) + INTERVAL 3 MINUTE,
       j.cnt, j.cnt, 0, '[seed]'
FROM j CROSS JOIN d;

INSERT INTO batch_job_log (job_name, status, started_at, ended_at, read_count, write_count, fail_count, message) VALUES
('STOCK_PRICE_COLLECT', 'FAILED', TIMESTAMP(CURDATE() - INTERVAL 3 DAY, '06:30:00'), TIMESTAMP(CURDATE() - INTERVAL 3 DAY, '06:31:00'),
 0, 0, 1, '[seed] 금융위 API 응답 지연 (read timeout). 07:30 재실행으로 복구'),
('FINANCIAL_COLLECT', 'HELD', TIMESTAMP(CURDATE() - INTERVAL 2 DAY, '05:00:00'), TIMESTAMP(CURDATE() - INTERVAL 2 DAY, '05:04:00'),
 40, 0, 0, '[seed] 품질 게이트: 응답 건수 급감 (40 → 3). 반영 중단, 직전 데이터 유지');

DROP TEMPORARY TABLE IF EXISTS tmp_seed_event;
DROP TEMPORARY TABLE IF EXISTS tmp_seed_company;
