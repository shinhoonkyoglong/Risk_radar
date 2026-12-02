"""재무·감사의견 API 실제 응답 확인 (재무 수집 Job 설계 전 확인용).

확인할 것
  1. 다중회사 주요계정(fnlttMultiAcnt)이 기업 여러 곳을 한 번에 주는지, 계정 이름·자본금·누적값(thstrm_add_amount)·접수번호가 있는지
  2. 단일회사 주요계정(fnlttSinglAcnt)과 값이 같은지
  3. 감사의견 API 응답 모양 (당기·전기·전전기 행, 감사의견 원본 값)

실행: python verify/probe_financial.py   → verify/output/financial/ 에 원본 JSON + summary.txt
"""
import json
import time
from pathlib import Path

import requests

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "verify" / "output" / "financial"
OUT.mkdir(parents=True, exist_ok=True)
DART = "https://opendart.fss.or.kr/api"


def load_key():
    for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines():
        if line.strip().startswith("DART_API_KEY="):
            return line.split("=", 1)[1].strip()
    raise SystemExit(".env에 DART_API_KEY가 없습니다")


KEY = load_key()
lines = []


def log(*args):
    s = " ".join(str(a) for a in args)
    print(s)
    lines.append(s)


def get(path, **params):
    params["crtfc_key"] = KEY
    r = requests.get(f"{DART}/{path}", params=params, timeout=30)
    r.raise_for_status()
    time.sleep(0.2)
    return r.json()


def save(name, data):
    (OUT / name).write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")


CORPS = {
    "00126380": "삼성전자",
    "00122694": "범양건영",
    "00106119": "금양",
    "00148443": "제일파마홀딩스",
    "00469799": "이엔플러스",
}
REPORTS = {"11013": "1분기", "11012": "반기", "11014": "3분기", "11011": "사업보고서"}

# 1. 다중회사 주요계정
for code, label in REPORTS.items():
    j = get("fnlttMultiAcnt.json", corp_code=",".join(CORPS), bsns_year="2024", reprt_code=code)
    save(f"multi_2024_{code}.json", j)
    rows = j.get("list", [])
    log(f"\n[다중 {label} {code}] status={j.get('status')} {j.get('message')} 행 {len(rows)}")
    if rows:
        log("  필드:", sorted(rows[0].keys()))
    by_corp = {}
    for r in rows:
        by_corp.setdefault(r.get("corp_code"), set()).add((r.get("fs_div"), r.get("rcept_no")))
    for cc, name in CORPS.items():
        log(f"  {name}: {sorted(by_corp.get(cc, []))}")
    for r in rows:
        if r.get("corp_code") == "00122694":
            log(f"    {r.get('fs_div')} {r.get('sj_div')} {r.get('account_nm')!r} 당기={r.get('thstrm_amount')} "
                f"누적={r.get('thstrm_add_amount')} 기간={r.get('thstrm_dt')}")

# 2. 단일회사 주요계정 (비교)
for code in ("11014", "11011"):
    j = get("fnlttSinglAcnt.json", corp_code="00122694", bsns_year="2024", reprt_code=code)
    save(f"single_범양건영_2024_{code}.json", j)
    log(f"\n[단일 범양건영 {code}] status={j.get('status')} 행 {len(j.get('list', []))}")
    for r in j.get("list", [])[:30]:
        log(f"    {r.get('fs_div')} {r.get('sj_div')} {r.get('account_nm')!r} 당기={r.get('thstrm_amount')} "
            f"누적={r.get('thstrm_add_amount')} rcept_no={r.get('rcept_no')}")

# 3. 감사의견
for cc in ("00122694", "00106119", "00126380"):
    for year in ("2023", "2024"):
        j = get("accnutAdtorNmNdAdtOpinion.json", corp_code=cc, bsns_year=year, reprt_code="11011")
        save(f"audit_{CORPS[cc]}_{year}.json", j)
        log(f"\n[감사의견 {CORPS[cc]} {year}] status={j.get('status')} {j.get('message')}")
        for r in j.get("list", []):
            log(f"    rcept_no={r.get('rcept_no')} bsns_year={r.get('bsns_year')!r} "
                f"adt_opinion={r.get('adt_opinion')!r} 감사인={r.get('adtor')!r}")

(OUT / "summary.txt").write_text("\n".join(lines), encoding="utf-8")
print(f"\n저장: {OUT}")
