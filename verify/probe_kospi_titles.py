"""
유가증권시장 부실 관련 공시가 DART의 어느 공시 유형으로 나오는지 확인 (1회용)

유가증권시장에서 부실 절차를 겪은 기업 몇 곳의 2020년 이후 거래소공시(I)를
세부 유형(I001~I006)별로 모두 받아, 위험 관련 단어가 든 제목만 출력한다.

실행:  python verify/probe_kospi_titles.py
"""
import sys
import time
from pathlib import Path

import pandas as pd
import requests

ROOT = Path(__file__).resolve().parent.parent
CORPS = ROOT / "verify" / "output" / "target" / "cache" / "corp_codes.csv"
NAMES = ["쌍용자동차", "케이지모빌리티", "KG모빌리티", "웅진에너지", "국보", "쌍방울", "대유위니아", "위니아", "이아이디"]
DETAIL = {"I001": "수시공시", "I002": "공정공시", "I003": "시장조치/안내", "I004": "지분공시", "I005": "증권투자회사", "I006": "채권공시"}
WORDS = ["상장폐지", "실질심사", "관리종목", "회생", "파산", "감사의견", "매매거래정지", "자본잠식"]


def load_env():
    env = {}
    for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip()
    return env


def main():
    key = load_env()["DART_API_KEY"]
    corps = pd.read_csv(CORPS, dtype=str).fillna("")
    found = corps[corps.corp_name.isin(NAMES)]
    if found.empty:
        sys.exit("[실패] 기업을 찾지 못했습니다")
    for _, c in found.iterrows():
        print(f"\n=== {c.corp_name} ({c.corp_code}, 종목코드 '{c.stock_code}')")
        for dty, label in DETAIL.items():
            rows, page = [], 1
            while True:
                d = requests.get("https://opendart.fss.or.kr/api/list.json", params={
                    "crtfc_key": key, "corp_code": c.corp_code, "bgn_de": "20200101", "end_de": "20261130",
                    "pblntf_detail_ty": dty, "page_no": page, "page_count": 100}, timeout=60).json()
                if d.get("status") != "000":
                    break
                rows += d["list"]
                if page >= int(d["total_page"]):
                    break
                page += 1
                time.sleep(0.15)
            hits = [r for r in rows if any(w in r["report_nm"].replace(" ", "") for w in WORDS)]
            if rows:
                print(f"  [{dty} {label}] 전체 {len(rows)}건, 위험 단어 {len(hits)}건")
                for r in hits[:6]:
                    print(f"     {r['rcept_dt']}  {r['flr_nm']:10s}  {' '.join(r['report_nm'].split())}")
            time.sleep(0.15)


if __name__ == "__main__":
    main()
