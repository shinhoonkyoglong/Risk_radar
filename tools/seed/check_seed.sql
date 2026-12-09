-- 로컬 seed 검증 (합의서 14-1 체크리스트). 모든 행이 PASS여야 한다
-- 실행: docker exec -i riskradar-mysql mysql -uroot -proot --default-character-set=utf8mb4 riskradar < tools/seed/check_seed.sql
SELECT check_name, IF(ok, 'PASS', 'FAIL') AS result, detail FROM (

-- 기업
SELECT '기업 20곳' AS check_name, COUNT(*) = 20 AS ok, CONCAT(COUNT(*), '곳') AS detail FROM company
UNION ALL SELECT 'KOSPI·KOSDAQ 섞임', COUNT(DISTINCT market) = 2, GROUP_CONCAT(DISTINCT market) FROM company
UNION ALL SELECT '업종 묶음 4개 이상', COUNT(DISTINCT industry_group) >= 4, CONCAT(COUNT(DISTINCT industry_group), '개') FROM company
UNION ALL SELECT 'DELISTED + delisted_date', SUM(listing_status = 'DELISTED' AND delisted_date IS NOT NULL) >= 1, CONCAT(SUM(listing_status = 'DELISTED'), '곳') FROM company
UNION ALL SELECT 'is_target FALSE 1곳', SUM(NOT is_target) = 1, CONCAT(SUM(NOT is_target), '곳') FROM company
UNION ALL SELECT '업종 NULL 1곳', SUM(industry_code IS NULL AND industry_name IS NULL AND industry_group IS NULL) >= 1, '' FROM company
UNION ALL SELECT 'industry_group ETC 1곳', SUM(industry_group = 'ETC') >= 1, '' FROM company

-- 점수
UNION ALL SELECT '등급 4개 각 2곳 이상', MIN(cnt) >= 2 AND COUNT(*) = 4, GROUP_CONCAT(CONCAT(grade, ':', cnt))
  FROM (SELECT grade, COUNT(*) cnt FROM company_risk_latest GROUP BY grade) g
UNION ALL SELECT '상장 기업 90일 점수 빠짐 없음', MIN(cnt) = 90 AND MAX(cnt) = 90, CONCAT(MIN(cnt), '~', MAX(cnt), '일')
  FROM (SELECT r.corp_code, COUNT(*) cnt FROM risk_score r JOIN company c USING (corp_code)
        WHERE c.listing_status = 'LISTED' AND r.base_date > CURDATE() - INTERVAL 90 DAY GROUP BY r.corp_code) x
UNION ALL SELECT '오늘 등급 하락 2곳', SUM(grade_changed AND
         FIELD(grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER') > FIELD(prev_grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER')) = 2, ''
  FROM risk_score WHERE base_date = CURDATE()
UNION ALL SELECT '오늘 등급 상승 1곳', SUM(grade_changed AND
         FIELD(grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER') < FIELD(prev_grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER')) = 1, ''
  FROM risk_score WHERE base_date = CURDATE()
UNION ALL SELECT '최근 7일 등급 하락 기업', COUNT(*) >= 1, CONCAT(COUNT(*), '곳') FROM company_risk_latest
  WHERE last_grade_change_date >= CURDATE() - INTERVAL 7 DAY
    AND FIELD(grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER') > FIELD(last_grade_change_from, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER')
UNION ALL SELECT 'latest = risk_score 최신 행', COUNT(*) = 0, CONCAT(COUNT(*), '건 불일치') FROM company_risk_latest l
  JOIN risk_score r ON r.corp_code = l.corp_code AND r.base_date = l.base_date
  WHERE r.total_score <> l.total_score OR r.grade <> l.grade
     OR l.base_date <> (SELECT MAX(base_date) FROM risk_score x WHERE x.corp_code = l.corp_code)

-- 근거
UNION ALL SELECT '근거 3개 영역', COUNT(DISTINCT reason_type) = 3, GROUP_CONCAT(DISTINCT reason_type) FROM risk_score_reason
UNION ALL SELECT '같은 그룹 applied=FALSE', SUM(NOT applied) >= 1, '' FROM risk_score_reason
UNION ALL SELECT 'decay < 1.00', SUM(decay_factor < 1) >= 1, '' FROM risk_score_reason
UNION ALL SELECT 'ref_rcept_no·ref_key 행', SUM(ref_rcept_no IS NOT NULL) >= 1 AND SUM(ref_key IS NOT NULL) >= 1, '' FROM risk_score_reason
UNION ALL SELECT '근거 없는 NORMAL', COUNT(*) >= 1, '' FROM company_risk_latest l
  WHERE l.grade = 'NORMAL' AND NOT EXISTS (SELECT 1 FROM risk_score_reason r WHERE r.corp_code = l.corp_code)
UNION ALL SELECT '총점 = applied 근거 합', COUNT(*) = 0, CONCAT(COUNT(*), '곳 불일치') FROM company_risk_latest l
  LEFT JOIN (SELECT corp_code, base_date, SUM(IF(applied, score, 0)) s FROM risk_score_reason GROUP BY corp_code, base_date) r
    ON r.corp_code = l.corp_code AND r.base_date = l.base_date
  JOIN company c ON c.corp_code = l.corp_code
  WHERE c.listing_status = 'LISTED' AND IFNULL(r.s, 0) <> l.total_score
UNION ALL SELECT '근거 공시가 risk_event에 있음', COUNT(*) = 0, CONCAT(COUNT(*), '건 없음') FROM risk_score_reason r
  WHERE r.reason_type = 'EVENT' AND r.reason_code <> 'AUDIT_NON_CLEAN'
    AND NOT EXISTS (SELECT 1 FROM risk_event e WHERE e.rcept_no = r.ref_rcept_no)

-- 재무
UNION ALL SELECT '재무 최근 7~8분기', MIN(cnt) >= 7, CONCAT(MIN(cnt), '~', MAX(cnt), '분기')
  FROM (SELECT corp_code, COUNT(*) cnt FROM financial_ratio WHERE is_latest GROUP BY corp_code) x
UNION ALL SELECT 'FULL(부채비율 NULL)·PARTIAL', SUM(capital_impairment = 'FULL' AND debt_ratio IS NULL) >= 1 AND SUM(capital_impairment = 'PARTIAL') >= 1, '' FROM financial_ratio
UNION ALL SELECT 'q4_derived 행', SUM(q4_derived) >= 1, '' FROM financial_ratio
UNION ALL SELECT '정정 버전 2행', COUNT(*) >= 1, '' FROM (SELECT corp_code, fiscal_year, quarter FROM financial_ratio
  GROUP BY corp_code, fiscal_year, quarter HAVING SUM(is_latest) = 1 AND SUM(NOT is_latest) = 1) x
UNION ALL SELECT '매출 0 → 영업이익률 NULL', SUM(revenue = 0 AND operating_margin IS NULL) >= 1, '' FROM financial_ratio
UNION ALL SELECT '감사의견 CLEAN 다수 + DISCLAIMER', SUM(opinion = 'DISCLAIMER') = 1 AND SUM(opinion = 'CLEAN') >= 10, '' FROM audit_opinion

-- 주가
UNION ALL SELECT '주가 주말 없음', SUM(DAYOFWEEK(trade_date) IN (1, 7)) = 0, '' FROM stock_price_daily
UNION ALL SELECT '주가 휴장일 없음', COUNT(*) = 0, '' FROM stock_price_daily s JOIN market_holiday h ON h.holiday_date = s.trade_date
UNION ALL SELECT '3개월 -40% 급락 1곳', COUNT(*) = 1, CONCAT(COUNT(*), '곳') FROM (
  SELECT s.corp_code FROM stock_price_daily s
  WHERE s.trade_date = (SELECT MAX(trade_date) FROM stock_price_daily x WHERE x.corp_code = s.corp_code)
    AND s.close_price <= 0.6 * (SELECT close_price FROM stock_price_daily y WHERE y.corp_code = s.corp_code
                                AND y.trade_date <= s.trade_date - INTERVAL 89 DAY ORDER BY y.trade_date DESC LIMIT 1)) x
UNION ALL SELECT '폐지 기업 폐지일 이후 주가 없음', COUNT(*) = 0, '' FROM stock_price_daily s
  JOIN company c USING (corp_code) WHERE c.delisted_date IS NOT NULL AND s.trade_date > c.delisted_date

-- 이벤트
UNION ALL SELECT '심각도 4개', COUNT(DISTINCT severity) = 4, GROUP_CONCAT(DISTINCT severity) FROM risk_event
UNION ALL SELECT '상태 4개', COUNT(DISTINCT status) = 4, GROUP_CONCAT(DISTINCT status) FROM risk_event
UNION ALL SELECT 'CORRECTED 대체 이벤트 origin 연결', COUNT(*) >= 1, '' FROM risk_event n
  JOIN risk_event o ON o.rcept_no = n.origin_rcept_no AND o.status = 'CORRECTED' AND n.event_date = o.event_date
UNION ALL SELECT '최근 2일 CRITICAL', SUM(severity = 'CRITICAL' AND disclosed_date >= CURDATE() - INTERVAL 2 DAY) >= 1, '' FROM risk_event
UNION ALL SELECT '미분류 공시', SUM(classified_at IS NULL) >= 1, CONCAT(SUM(classified_at IS NULL), '건') FROM disclosure_staging
UNION ALL SELECT '이벤트마다 staging 행', COUNT(*) = 0, '' FROM risk_event e
  WHERE NOT EXISTS (SELECT 1 FROM disclosure_staging d WHERE d.rcept_no = e.rcept_no)

-- 배치
UNION ALL SELECT 'Job별 SUCCESS', COUNT(DISTINCT job_name) >= 3, GROUP_CONCAT(DISTINCT job_name) FROM batch_job_log WHERE status = 'SUCCESS'
UNION ALL SELECT 'FAILED 1 + HELD 1', SUM(status = 'FAILED') >= 1 AND SUM(status = 'HELD') >= 1, '' FROM batch_job_log
) checks;
