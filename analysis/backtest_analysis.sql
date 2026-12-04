-- =====================================================================
-- 리스크레이더 백테스트 분석 (신훈교)
--   입력: backtest_score (가장 최근 백테스트 run), tmp_bt_label (analysis/labels.sql)
--   평가 규칙 (BacktestMetrics와 같음)
--     · 부실 기업: 부실 발생 전 365일 안의 기준일에 점수 ≥ 기준이면 탐지. 발생 전 1년이 평가 기간 밖이면 제외
--     · 정상 기업: 평가 기간 중 한 번이라도 점수 ≥ 기준이면 오경보
--   실행: docker exec -i riskradar-mysql mysql ... < analysis/labels.sql 다음에 이 파일
-- =====================================================================

SET @run := (SELECT MAX(id) FROM backtest_run WHERE status = 'SUCCESS');
SET @from := (SELECT from_date FROM backtest_run WHERE id = @run);
SET @to := (SELECT to_date FROM backtest_run WHERE id = @run);
SELECT @run AS run_id, @from AS from_date, @to AS to_date;

-- 1) 평가 대상: 부실 기업은 발생 전 1년 창의 최고점·첫 경보일, 정상 기업은 기간 최고점
DROP TABLE IF EXISTS tmp_bt_eval;
CREATE TABLE tmp_bt_eval AS
SELECT l.corp_code, l.label, l.distress_date, l.first_signal,
       MAX(s.total_score) AS max_score,
       MIN(CASE WHEN s.total_score >= 40 THEN s.base_date END) AS first_caution,
       MIN(CASE WHEN s.total_score >= 20 THEN s.base_date END) AS first_watch
FROM tmp_bt_label l
JOIN backtest_score s ON s.run_id = @run AND s.corp_code = l.corp_code
WHERE (l.label = 'DISTRESSED' AND s.base_date >= l.distress_date - INTERVAL 365 DAY AND s.base_date < l.distress_date)
   OR  l.label = 'NORMAL'
GROUP BY l.corp_code, l.label, l.distress_date, l.first_signal;

DELETE FROM tmp_bt_eval
WHERE label = 'DISTRESSED' AND (distress_date - INTERVAL 365 DAY < @from OR distress_date > @to);

SELECT label, COUNT(*) AS companies FROM tmp_bt_eval GROUP BY label;

-- 2) 경보 기준별 탐지율·오경보율 (기준을 바꾸면 무엇을 얻고 잃는지)
WITH th AS (SELECT 20 t UNION ALL SELECT 30 UNION ALL SELECT 40 UNION ALL SELECT 50 UNION ALL SELECT 60 UNION ALL SELECT 80)
SELECT th.t AS threshold,
       ROUND(100 * SUM(e.label = 'DISTRESSED' AND e.max_score >= th.t) / SUM(e.label = 'DISTRESSED'), 1) AS detection_pct,
       ROUND(100 * SUM(e.label = 'NORMAL' AND e.max_score >= th.t) / SUM(e.label = 'NORMAL'), 1) AS false_alarm_pct,
       SUM(e.label = 'DISTRESSED' AND e.max_score >= th.t) AS detected,
       SUM(e.label = 'NORMAL' AND e.max_score >= th.t) AS false_alarms
FROM th CROSS JOIN tmp_bt_eval e
GROUP BY th.t ORDER BY th.t;

-- 3) 선행 일수 분포 (주의 40점 기준): 얼마나 일찍 잡았나
SELECT CASE WHEN DATEDIFF(distress_date, first_caution) < 90 THEN '1) 90일 미만'
            WHEN DATEDIFF(distress_date, first_caution) < 180 THEN '2) 90~180일'
            WHEN DATEDIFF(distress_date, first_caution) < 270 THEN '3) 180~270일'
            ELSE '4) 270일 이상' END AS lead_bucket,
       COUNT(*) AS companies, ROUND(AVG(DATEDIFF(distress_date, first_caution))) AS avg_days
FROM tmp_bt_eval WHERE label = 'DISTRESSED' AND first_caution IS NOT NULL
GROUP BY lead_bucket ORDER BY lead_bucket;

-- 4) 첫 부실 신호 유형별 탐지 (어떤 유형의 부실을 잘/못 잡나)
SELECT first_signal, COUNT(*) AS companies, SUM(first_caution IS NOT NULL) AS detected,
       ROUND(AVG(DATEDIFF(distress_date, first_caution))) AS avg_lead_days
FROM tmp_bt_eval WHERE label = 'DISTRESSED'
GROUP BY first_signal ORDER BY companies DESC;

-- 5) 놓친 부실 기업: 발생 전 1년 동안 무엇이 보였나 (최고점, 그 전 이벤트·재무·감사의견)
SELECT c.corp_name, c.industry_group, e.distress_date, e.first_signal, e.max_score,
       (SELECT GROUP_CONCAT(DISTINCT r.event_type ORDER BY r.event_type)
        FROM risk_event r WHERE r.corp_code = e.corp_code AND r.status <> 'NEEDS_REVIEW'
          AND r.disclosed_date BETWEEN e.distress_date - INTERVAL 365 DAY AND e.distress_date - INTERVAL 1 DAY) AS events_before,
       (SELECT CONCAT(f.fiscal_year, 'Q', f.quarter, ' 부채비율 ', IFNULL(f.debt_ratio, '-'), ' 영업이익 ', IFNULL(f.operating_income, '-'),
                      ' ', IFNULL(f.capital_impairment, '-'))
        FROM financial_ratio f WHERE f.corp_code = e.corp_code AND f.disclosed_date < e.distress_date
        ORDER BY f.fiscal_year DESC, f.quarter DESC, f.source_rcept_no DESC LIMIT 1) AS last_financial,
       (SELECT CONCAT(a.fiscal_year, ' ', a.opinion) FROM audit_opinion a
        WHERE a.corp_code = e.corp_code AND a.disclosed_date < e.distress_date
        ORDER BY a.fiscal_year DESC, a.rcept_no DESC LIMIT 1) AS last_audit
FROM tmp_bt_eval e JOIN company c USING (corp_code)
WHERE e.label = 'DISTRESSED' AND e.first_caution IS NULL
ORDER BY e.max_score DESC;

-- 6) 오경보 정상 기업: 왜 올라갔나 (기간 중 이벤트 유형, 최고점)
SELECT c.corp_name, c.industry_group, e.max_score,
       (SELECT MIN(s.base_date) FROM backtest_score s WHERE s.run_id = @run AND s.corp_code = e.corp_code AND s.total_score >= 40) AS first_caution,
       (SELECT COUNT(*) FROM backtest_score s WHERE s.run_id = @run AND s.corp_code = e.corp_code AND s.total_score >= 40) AS caution_weeks,
       (SELECT GROUP_CONCAT(x.event_type, ':', x.n ORDER BY x.n DESC SEPARATOR ', ')
        FROM (SELECT event_type, COUNT(*) n FROM risk_event r WHERE r.corp_code = e.corp_code AND r.status = 'ACTIVE'
              GROUP BY event_type) x) AS events
FROM tmp_bt_eval e JOIN company c USING (corp_code)
WHERE e.label = 'NORMAL' AND e.max_score >= 40
ORDER BY caution_weeks DESC;

-- 7) 업종별 결과
SELECT c.industry_group,
       SUM(e.label = 'DISTRESSED') AS distressed, SUM(e.label = 'DISTRESSED' AND e.first_caution IS NOT NULL) AS detected,
       SUM(e.label = 'NORMAL') AS normal, SUM(e.label = 'NORMAL' AND e.max_score >= 40) AS false_alarms
FROM tmp_bt_eval e JOIN company c USING (corp_code)
GROUP BY c.industry_group ORDER BY distressed DESC, normal DESC;

-- 8) 서비스 점수(최근 1년)에서 경보(주의 이상)를 만든 근거 영역: 재무·이벤트·시장 중 무엇이 점수를 끌어올리나
SELECT x.reason_type, COUNT(*) AS reasons, SUM(x.score) AS total_points,
       ROUND(100 * SUM(x.score) / SUM(SUM(x.score)) OVER (), 1) AS share_pct
FROM risk_score_reason x
JOIN risk_score s ON s.corp_code = x.corp_code AND s.base_date = x.base_date AND s.grade IN ('CAUTION', 'DANGER')
WHERE x.applied AND x.base_date >= CURDATE() - INTERVAL 364 DAY
GROUP BY x.reason_type ORDER BY total_points DESC;

-- 9) 같은 기간 점수 분포 (정상/부실 기업의 평가 기간 최고점)
SELECT label, CASE WHEN max_score < 20 THEN '0~19' WHEN max_score < 40 THEN '20~39' WHEN max_score < 60 THEN '40~59' ELSE '60+' END AS max_band,
       COUNT(*) AS companies
FROM tmp_bt_eval GROUP BY label, max_band ORDER BY label, max_band;

DROP TABLE IF EXISTS tmp_bt_eval;
DROP TABLE IF EXISTS tmp_bt_label;
