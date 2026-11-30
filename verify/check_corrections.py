"""
정정·철회 공시 조사 (합의서 12장 안건 1·2번, 14장 체크리스트)

  [1] 정정 공시는 원 공시와 며칠 뒤에 나오나?  → 정정 연결 기간(초안 90일) 결정
  [2] 철회 공시는 제목·비고(rm)로 어떻게 식별되나? → 철회 식별 규칙 결정

대상: 최근 N개월(기본 6개월)의 주요사항보고(B) + 거래소공시(I), 유가증권·코스닥 상장사
      (위험 이벤트가 나오는 공시 유형만 본다)

실행:  python verify/check_corrections.py            # 최근 6개월
       python verify/check_corrections.py --months 3
결과:  verify/output/corrections/ 아래 CSV + summary.txt
       (DART 원본 응답은 raw_list.csv로 캐시 → 다시 실행하면 API를 다시 부르지 않음. 새로 받으려면 --refresh)
"""
import argparse
import re
import sys
import time
from datetime import date, datetime, timedelta
from pathlib import Path

import pandas as pd
import requests

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "verify" / "output" / "corrections"
OUT.mkdir(parents=True, exist_ok=True)

LIST_URL = "https://opendart.fss.or.kr/api/list.json"
TYPES = {"B": "주요사항보고", "I": "거래소공시"}
LISTED = {"Y", "K"}                     # 유가증권, 코스닥
GAP_BUCKETS = [7, 30, 60, 90, 180]      # 정정까지 걸린 일수 구간
WITHDRAW_WORDS = ["철회", "번복", "취소"]  # 철회 성격 단어 (제목)

log_lines = []


def log(*args):
    msg = " ".join(str(a) for a in args)
    print(msg)
    log_lines.append(msg)


def load_env():
    env = {}
    for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip()
    return env


# ---------------------------------------------------------------------------
# 수집
# ---------------------------------------------------------------------------
def month_windows(months):
    """DART list API는 corp_code 없이 조회하면 기간이 최대 3개월이라 나눠서 조회한다."""
    end = date.today()
    start = end - timedelta(days=30 * months)
    windows = []
    cur = start
    while cur <= end:
        nxt = min(cur + timedelta(days=89), end)
        windows.append((cur, nxt))
        cur = nxt + timedelta(days=1)
    return windows


def fetch_list(key, bgn, end, ty):
    rows, page = [], 1
    while True:
        params = {
            "crtfc_key": key, "bgn_de": bgn.strftime("%Y%m%d"), "end_de": end.strftime("%Y%m%d"),
            "pblntf_ty": ty, "last_reprt_at": "N",   # N: 원 공시와 정정 공시를 모두 받는다
            "page_no": page, "page_count": 100,
        }
        for attempt in range(3):
            try:
                data = requests.get(LIST_URL, params=params, timeout=30).json()
                break
            except Exception as e:
                if attempt == 2:
                    raise
                log(f"  재시도 ({e})")
                time.sleep(2)
        status = data.get("status")
        if status == "013":            # 조회된 데이터 없음
            break
        if status != "000":
            log(f"  [오류] {ty} {bgn}~{end} page {page}: {status} {data.get('message')}")
            if status == "020":        # 요청 제한 초과
                sys.exit(1)
            break
        rows.extend(data["list"])
        total_page = int(data.get("total_page", 1))
        if page == 1:
            log(f"  {TYPES[ty]} {bgn}~{end}: {data.get('total_count')}건, {total_page}페이지")
        if page >= total_page:
            break
        page += 1
        time.sleep(0.15)
    for r in rows:
        r["pblntf_ty"] = ty
    return rows


def collect(key, months, refresh):
    cache = OUT / "raw_list.csv"
    if cache.exists() and not refresh:
        log(f"캐시 사용: {cache} (새로 받으려면 --refresh)")
        return pd.read_csv(cache, dtype=str).fillna("")
    rows = []
    for bgn, end in month_windows(months):
        for ty in TYPES:
            rows.extend(fetch_list(key, bgn, end, ty))
    df = pd.DataFrame(rows).fillna("")
    df = df.drop_duplicates("rcept_no")
    df.to_csv(cache, index=False, encoding="utf-8-sig")
    return df


# ---------------------------------------------------------------------------
# 제목 정리 (합의서 2-3 title_normalized, 4-2 일치 판단과 같은 방식)
# ---------------------------------------------------------------------------
PREFIX_RE = re.compile(r"^\s*((?:\[[^\]]*\]\s*)+)")


def split_title(title):
    """'[기재정정]유상증자결정' → ('[기재정정]', '유상증자결정')"""
    m = PREFIX_RE.match(title)
    prefix = re.sub(r"\s+", "", m.group(1)) if m else ""
    rest = title[m.end():] if m else title
    return prefix, rest


def base_key(rest):
    """비교용: 공백 제거, 가운뎃점 통일, 끝의 (사유) 괄호는 유지"""
    s = re.sub(r"\s+", "", rest)
    return re.sub(r"[ㆍ·•]", "·", s)


def prepare(df):
    df = df[df["corp_cls"].isin(LISTED)].copy()
    df["rcept_date"] = pd.to_datetime(df["rcept_dt"], format="%Y%m%d")
    parts = df["report_nm"].map(split_title)
    df["prefix"] = parts.map(lambda p: p[0])
    df["base"] = parts.map(lambda p: base_key(p[1]))
    df["is_correction"] = df["prefix"].str.contains("정정")
    df["rm_정"] = df["rm"].str.contains("정")
    df["rm_철"] = df["rm"].str.contains("철")
    return df.sort_values("rcept_no").reset_index(drop=True)


# ---------------------------------------------------------------------------
# [1] 정정 공시 → 원 공시 연결
# ---------------------------------------------------------------------------
def analyze_corrections(df):
    log("\n" + "=" * 70)
    log("[1] 정정 공시는 원 공시 며칠 뒤에 나오나")
    log("=" * 70)

    log("\n제목 앞 접두어 종류 (상위 15)")
    for p, n in df.loc[df["prefix"] != "", "prefix"].value_counts().head(15).items():
        log(f"  {n:6d}  {p}")

    corr = df[df["is_correction"]]
    log(f"\n정정 공시 {len(corr)}건 / 전체 {len(df)}건")

    # 같은 기업 + 같은 base 제목 + 접수번호가 더 앞선 공시 중 가장 최근 것 = 원 공시 후보
    # (정정의 정정도 있으므로 접두어 유무와 상관없이 바로 앞 버전과 연결한 값,
    #  그리고 접두어 없는 최초 원 공시와 연결한 값을 둘 다 본다)
    links = []
    grouped = {k: g for k, g in df.groupby(["corp_code", "base"])}
    for _, c in corr.iterrows():
        g = grouped[(c["corp_code"], c["base"])]
        before = g[g["rcept_no"] < c["rcept_no"]]
        prev = before.iloc[-1] if len(before) else None
        originals = before[before["prefix"] == ""]
        first = originals.iloc[0] if len(originals) else None
        links.append({
            "corp_name": c["corp_name"], "corp_code": c["corp_code"], "flr_nm": c["flr_nm"],
            "rcept_no": c["rcept_no"], "rcept_dt": c["rcept_dt"], "report_nm": c["report_nm"],
            "prev_rcept_no": prev["rcept_no"] if prev is not None else "",
            "gap_prev_days": (c["rcept_date"] - prev["rcept_date"]).days if prev is not None else None,
            "orig_rcept_no": first["rcept_no"] if first is not None else "",
            "gap_orig_days": (c["rcept_date"] - first["rcept_date"]).days if first is not None else None,
        })
    links = pd.DataFrame(links)
    links.to_csv(OUT / "correction_links.csv", index=False, encoding="utf-8-sig")

    found = links["gap_orig_days"].notna()
    log(f"\n원 공시를 찾은 정정: {found.sum()}건 / 못 찾음: {(~found).sum()}건")
    log("  (못 찾은 건 = 원 공시가 조회 기간 이전이거나, 정정하면서 제목이 바뀐 경우)")
    if found.any():
        gaps = links.loc[found, "gap_orig_days"]
        log("\n원 공시 → 정정까지 걸린 일수 (최초 원 공시 기준)")
        log(f"  중앙값 {gaps.median():.0f}일 / 평균 {gaps.mean():.1f}일 / 최대 {gaps.max():.0f}일")
        for b in GAP_BUCKETS:
            pct = (gaps <= b).mean() * 100
            log(f"  {b:4d}일 이내: {pct:5.1f}%")
        log(f"  {GAP_BUCKETS[-1]}일 초과: {(gaps > GAP_BUCKETS[-1]).sum()}건")

    nf = links[~found]
    if len(nf):
        log("\n원 공시를 못 찾은 정정 제목 예시 (상위 10)")
        for t, n in nf["report_nm"].map(lambda t: base_key(split_title(t)[1])).value_counts().head(10).items():
            log(f"  {n:5d}  {t}")

    # 비고 '정' 표시: 원 공시 쪽에 붙는지 확인
    log(f"\n비고(rm)에 '정'이 붙은 공시: {df['rm_정'].sum()}건 "
        f"(그중 접두어 없는 원 공시 {(df['rm_정'] & (df['prefix'] == '')).sum()}건)")
    return links


# ---------------------------------------------------------------------------
# [2] 철회 공시 식별
# ---------------------------------------------------------------------------
def analyze_withdrawals(df):
    log("\n" + "=" * 70)
    log("[2] 철회 공시는 어떻게 식별되나")
    log("=" * 70)

    # (a) 제목에 철회 성격 단어가 들어간 공시
    pat = "|".join(WITHDRAW_WORDS)
    titled = df[df["report_nm"].str.contains(pat)]
    log(f"\n(a) 제목에 {'/'.join(WITHDRAW_WORDS)}가 들어간 공시: {len(titled)}건")
    log("  제목 유형 (상위 25, 접두어 제거)")
    for (t, f), n in titled.groupby(["base", "flr_nm"]).size().sort_values(ascending=False).head(25).items():
        exch = "거래소" if "시장본부" in f else "회사"
        log(f"  {n:5d}  [{exch}] {t}")
    titled[["corp_name", "corp_code", "flr_nm", "rcept_no", "rcept_dt", "report_nm", "rm"]].to_csv(
        OUT / "withdraw_titles.csv", index=False, encoding="utf-8-sig")

    # (b) 비고에 '철'이 붙은 공시 = 나중에 철회된 원 공시 (DART가 사후에 표시)
    marked = df[df["rm_철"]]
    log(f"\n(b) 비고(rm)에 '철'이 붙은 공시(철회된 원 공시): {len(marked)}건")
    log("  제목 유형 (상위 15)")
    for t, n in marked["base"].value_counts().head(15).items():
        log(f"  {n:5d}  {t}")

    # (c) '철' 표시 원 공시 → 같은 기업의 이후 철회 제목 공시 연결
    rows = []
    for _, o in marked.iterrows():
        later = titled[(titled["corp_code"] == o["corp_code"]) & (titled["rcept_no"] > o["rcept_no"])]
        w = later.iloc[0] if len(later) else None
        rows.append({
            "corp_name": o["corp_name"], "orig_rcept_no": o["rcept_no"], "orig_dt": o["rcept_dt"],
            "orig_report_nm": o["report_nm"],
            "withdraw_rcept_no": w["rcept_no"] if w is not None else "",
            "withdraw_dt": w["rcept_dt"] if w is not None else "",
            "withdraw_report_nm": w["report_nm"] if w is not None else "",
            "withdraw_flr_nm": w["flr_nm"] if w is not None else "",
            "gap_days": (w["rcept_date"] - o["rcept_date"]).days if w is not None else None,
        })
    pairs = pd.DataFrame(rows)
    pairs.to_csv(OUT / "withdraw_pairs.csv", index=False, encoding="utf-8-sig")
    if len(pairs):
        ok = pairs["gap_days"].notna()
        log(f"\n(c) 철회된 원 공시 중 이후 '철회' 제목 공시를 찾은 것: {ok.sum()} / {len(pairs)}건")
        if ok.any():
            g = pairs.loc[ok, "gap_days"]
            log(f"  원 공시 → 철회까지: 중앙값 {g.median():.0f}일 / 최대 {g.max():.0f}일")
            log("  짝 예시 (최대 10쌍)")
            for _, p in pairs[ok].head(10).iterrows():
                log(f"   {p['orig_dt']} {p['orig_report_nm']}")
                log(f"   → {p['withdraw_dt']} {p['withdraw_report_nm']} ({p['withdraw_flr_nm']})")
    log("\n  ※ (b)의 '철' 표시는 철회된 '뒤에' 원 공시에 붙는 현재 상태라서,")
    log("    백테스트 시점 규칙(6-4)에는 철회 공시 자체의 접수일(status_effective_date)이 필요하다.")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--months", type=int, default=6)
    ap.add_argument("--refresh", action="store_true")
    args = ap.parse_args()

    key = load_env()["DART_API_KEY"]
    log(f"실행: {datetime.now():%Y-%m-%d %H:%M} / 최근 {args.months}개월 / 유형 {', '.join(TYPES.values())}")
    df = prepare(collect(key, args.months, args.refresh))
    log(f"상장사 공시 {len(df)}건 ({df['rcept_dt'].min()} ~ {df['rcept_dt'].max()})")

    analyze_corrections(df)
    analyze_withdrawals(df)

    (OUT / "summary.txt").write_text("\n".join(log_lines), encoding="utf-8")
    print(f"\n결과 저장: {OUT}")


if __name__ == "__main__":
    main()
