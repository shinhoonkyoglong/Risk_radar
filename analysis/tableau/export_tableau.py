"""태블로용 데이터 추출 (리스크레이더 백테스트·점수).

로컬 MySQL(docker riskradar-mysql)에서 SQL로 뽑아 analysis/tableau/data/*.csv (UTF-8 BOM)로 저장한다.
실행: python analysis/tableau/export_tableau.py
  · 백테스트는 rule_version별 가장 최근 성공 run을 쓴다 (v1, v2 비교)
  · 정답 라벨은 seed/target_companies.csv의 note ("부실: 날짜 …" / "정상 …")
"""
import csv
import io
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "analysis" / "tableau" / "data"
OUT.mkdir(parents=True, exist_ok=True)
MYSQL = ["docker", "exec", "-i", "riskradar-mysql", "mysql", "--default-character-set=utf8mb4",
         "-uriskradar", "-priskradar", "riskradar", "-B"]

LABELS = (ROOT / "analysis" / "labels.sql").read_text(encoding="utf-8")

QUERIES = {
    # 1) 경보 기준별 탐지율·오경보율 (v1·v2 트레이드오프 곡선)
    "backtest_tradeoff": """
WITH runs AS (SELECT rule_version, MAX(id) id FROM backtest_run WHERE status = 'SUCCESS' GROUP BY rule_version),
ev AS (
  SELECT r.rule_version, l.corp_code, l.label, MAX(s.total_score) max_score
  FROM runs r JOIN backtest_score s ON s.run_id = r.id
  JOIN backtest_run br ON br.id = r.id
  JOIN tmp_bt_label l ON l.corp_code = s.corp_code
  WHERE (l.label = 'DISTRESSED' AND s.base_date >= l.distress_date - INTERVAL 365 DAY AND s.base_date < l.distress_date
         AND l.distress_date - INTERVAL 365 DAY >= br.from_date AND l.distress_date <= br.to_date)
     OR l.label = 'NORMAL'
  GROUP BY r.rule_version, l.corp_code, l.label),
th AS (SELECT 10 t UNION ALL SELECT 20 UNION ALL SELECT 30 UNION ALL SELECT 40 UNION ALL SELECT 50
       UNION ALL SELECT 60 UNION ALL SELECT 70 UNION ALL SELECT 80 UNION ALL SELECT 100)
SELECT ev.rule_version, th.t AS threshold,
       ROUND(100 * SUM(label = 'DISTRESSED' AND max_score >= th.t) / SUM(label = 'DISTRESSED'), 1) AS detection_pct,
       ROUND(100 * SUM(label = 'NORMAL' AND max_score >= th.t) / SUM(label = 'NORMAL'), 1) AS false_alarm_pct,
       SUM(label = 'DISTRESSED') AS distressed, SUM(label = 'NORMAL') AS normal
FROM ev CROSS JOIN th GROUP BY ev.rule_version, th.t ORDER BY ev.rule_version, th.t""",

    # 2) 주간 점수 (최신 규칙 run): 부실 기업은 '부실 발생까지 남은 주'도 같이
    "weekly_scores": """
SELECT c.corp_code, c.corp_name, c.market, c.industry_group, l.label, l.distress_date, l.first_signal,
       s.base_date, s.total_score, s.grade,
       CASE WHEN l.label = 'DISTRESSED' THEN FLOOR(DATEDIFF(s.base_date, l.distress_date) / 7) END AS weeks_from_distress
FROM backtest_score s
JOIN (SELECT MAX(id) id FROM backtest_run WHERE status = 'SUCCESS') r ON s.run_id = r.id
JOIN company c ON c.corp_code = s.corp_code
JOIN tmp_bt_label l ON l.corp_code = s.corp_code""",

    # 3) 부실 기업별 탐지 결과 (첫 경보일, 선행 일수)
    "distress_detection": """
SELECT c.corp_name, c.industry_group, l.distress_date, l.first_signal,
       MAX(s.total_score) AS max_score_before,
       MIN(CASE WHEN s.total_score >= 40 THEN s.base_date END) AS first_caution,
       DATEDIFF(l.distress_date, MIN(CASE WHEN s.total_score >= 40 THEN s.base_date END)) AS lead_days,
       MIN(CASE WHEN s.total_score >= 40 THEN s.base_date END) IS NOT NULL AS detected
FROM tmp_bt_label l
JOIN backtest_score s ON s.corp_code = l.corp_code
JOIN (SELECT MAX(id) id, MIN(from_date) f FROM backtest_run WHERE status = 'SUCCESS'
      AND id = (SELECT MAX(id) FROM backtest_run WHERE status = 'SUCCESS')) r ON s.run_id = r.id
JOIN company c ON c.corp_code = l.corp_code
WHERE l.label = 'DISTRESSED' AND s.base_date >= l.distress_date - INTERVAL 365 DAY AND s.base_date < l.distress_date
  AND l.distress_date - INTERVAL 365 DAY >= r.f
GROUP BY c.corp_name, c.industry_group, l.distress_date, l.first_signal""",

    # 4) 오늘 기준 점수와 근거 (서비스 점수)
    "today_reasons": """
SELECT c.corp_name, c.industry_group, r.base_date, r.total_score, r.grade,
       x.reason_type, x.reason_code, x.risk_group, x.score, x.applied, x.measured_value, x.threshold_value, x.ref_key
FROM risk_score r JOIN company c USING (corp_code)
JOIN risk_score_reason x ON x.corp_code = r.corp_code AND x.base_date = r.base_date
WHERE r.base_date = (SELECT MAX(base_date) FROM risk_score)""",

    # 5) 최근 1년 일별 등급 분포 (서비스 점수)
    "daily_grade_mix": """
SELECT base_date, grade, COUNT(*) AS companies FROM risk_score
WHERE base_date >= (SELECT MAX(base_date) FROM risk_score) - INTERVAL 364 DAY
GROUP BY base_date, grade""",
}


def run(sql):
    script = LABELS + "\n" + sql.strip().rstrip(";") + ";\nDROP TABLE IF EXISTS tmp_bt_label;\n"
    try:
        res = subprocess.run(MYSQL, input=script.encode("utf-8"), capture_output=True)
    except FileNotFoundError as e:
        (OUT / "export_error.txt").write_text(f"docker 실행 실패: {e}", encoding="utf-8")
        raise
    if res.returncode != 0:
        err = res.stderr.decode("utf-8", "replace")
        (OUT / "export_error.txt").write_text(err, encoding="utf-8")
        raise SystemExit(err)
    text = res.stdout.decode("utf-8")
    rows = [line.split("\t") for line in text.splitlines()]
    return [[None if v == "NULL" else v for v in r] for r in rows]


for name, sql in QUERIES.items():
    rows = run(sql)
    path = OUT / f"{name}.csv"
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        csv.writer(f).writerows(["" if v is None else v for v in r] for r in rows)
    print(f"{name}: {len(rows) - 1}행 → {path.relative_to(ROOT)}")
