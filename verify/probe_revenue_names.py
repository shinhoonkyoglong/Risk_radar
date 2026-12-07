"""매출이 비는 기업의 손익 계정 이름 확인 (재무 수집 계정 매핑 보강용).
실행: python verify/probe_revenue_names.py  → verify/output/financial/revenue_names.txt"""
import json
import time
from pathlib import Path

import requests

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "verify" / "output" / "financial"
OUT.mkdir(parents=True, exist_ok=True)
KEY = next(l.split("=", 1)[1].strip() for l in (ROOT / ".env").read_text(encoding="utf-8").splitlines()
           if l.strip().startswith("DART_API_KEY="))
CSV = ROOT / "backend" / "src" / "main" / "resources" / "seed" / "target_companies.csv"
NAMES = ("한국경제", "케어랩스", "케이티스카이라이프")
corps = [l.split(",")[0] for l in CSV.read_text(encoding="utf-8").splitlines() if any(n in l for n in NAMES)]

lines = []
for code in ("11014", "11011"):
    j = requests.get("https://opendart.fss.or.kr/api/fnlttMultiAcnt.json", timeout=30, params={
        "crtfc_key": KEY, "corp_code": ",".join(corps), "bsns_year": "2024", "reprt_code": code}).json()
    time.sleep(0.2)
    lines.append(f"[{code}] status={j.get('status')}")
    for r in j.get("list", []):
        if r.get("sj_div") != "BS":
            lines.append(f"  {r.get('corp_code')} {r.get('fs_div')} {r.get('sj_div')} {r.get('account_nm')!r} "
                         f"{r.get('thstrm_amount')} 누적={r.get('thstrm_add_amount')}")
(OUT / "revenue_names.txt").write_text("\n".join(lines), encoding="utf-8")
print("\n".join(lines))
