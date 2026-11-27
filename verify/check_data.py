"""
데이터 가능성 검증 스크립트 (기획서 리스크 8, 9, 10번)

  [8] 상장폐지 종목의 과거 주가가 금융위 주식시세 API로 조회되는가
  [9] 감사의견을 DART API로 판별할 수 있는가 / 관리종목 기업의 공시 제목은 어떻게 생겼나
  [10] 분기·연간 재무에서 4분기 단독 실적을 계산할 수 있는가

실행:  python verify/check_data.py
결과:  verify/output/ 아래에 파일로 저장 (콘솔에도 요약 출력)
"""
import io
import json
import time
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

import pandas as pd
import requests

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "verify" / "output"
OUT.mkdir(parents=True, exist_ok=True)

KIND_XLS = Path(r"C:\Users\SSAFY\Downloads\data.xls")  # KIND 관리종목 엑셀


def load_env():
    env = {}
    for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip()
    return env


ENV = load_env()
DART_KEY = ENV["DART_API_KEY"]
STOCK_KEY = ENV["DATA_GO_KR_KEY"]  # 이미 URL 인코딩된 키

DART = "https://opendart.fss.or.kr/api"
STOCK = "https://apis.data.go.kr/1160100/service/GetStockSecuritiesInfoService/getStockPriceInfo"
STOCK_V2 = "https://apis.data.go.kr/1160100/GetStockSecuritiesInfoService_V2/getStockPriceInfo_V2"

log_lines = []


def log(*args):
    msg = " ".join(str(a) for a in args)
    print(msg)
    log_lines.append(msg)


def save_json(name, data):
    (OUT / name).write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")


def dart_get(path, **params):
    params["crtfc_key"] = DART_KEY
    r = requests.get(f"{DART}/{path}", params=params, timeout=30)
    r.raise_for_status()
    time.sleep(0.2)
    return r


# ---------------------------------------------------------------------------
# 0. DART 고유번호 ↔ 종목코드 매핑
# ---------------------------------------------------------------------------
def load_corp_codes():
    cache = OUT / "corp_codes.csv"
    if cache.exists():
        return pd.read_csv(cache, dtype=str).fillna("")
    r = dart_get("corpCode.xml")
    z = zipfile.ZipFile(io.BytesIO(r.content))
    root = ET.fromstring(z.read(z.namelist()[0]))
    rows = [{c.tag: (c.text or "").strip() for c in item} for item in root.iter("list")]
    df = pd.DataFrame(rows)
    df.to_csv(cache, index=False, encoding="utf-8-sig")
    return df


# ---------------------------------------------------------------------------
# 금융위 주식시세 API
# ---------------------------------------------------------------------------
def stock_get(url, **params):
    # 키는 이미 인코딩되어 있으므로 URL에 직접 붙인다
    q = "&".join(f"{k}={v}" for k, v in params.items())
    full = f"{url}?serviceKey={STOCK_KEY}&resultType=json&{q}"
    r = requests.get(full, timeout=60)
    time.sleep(0.2)
    try:
        return r.json()
    except ValueError:
        return {"_raw": r.text[:500], "_status": r.status_code}


def stock_items(resp):
    try:
        body = resp["response"]["body"]
        items = body["items"]["item"] if body["items"] else []
        return items if isinstance(items, list) else [items], int(body.get("totalCount", 0))
    except (KeyError, TypeError):
        return None, 0


def check_8_delisted_prices():
    log("\n" + "=" * 70)
    log("[8] 상장폐지 종목의 과거 주가 조회")
    log("=" * 70)

    url = STOCK_V2
    probe = stock_get(url, numOfRows=1, pageNo=1, basDt="20200102")
    items, _ = stock_items(probe)
    if items is None:
        log("  V2 엔드포인트 응답 이상, 구버전 엔드포인트로 재시도:", str(probe)[:300])
        url = STOCK
        probe = stock_get(url, numOfRows=1, pageNo=1, basDt="20200102")
        items, _ = stock_items(probe)
        if items is None:
            log("  ❌ 주식시세 API 호출 실패:", str(probe)[:500])
            log("     → 키 승인 직후라면 1~2시간 뒤 다시 실행")
            return
    log("  사용 엔드포인트:", url)

    def all_codes(bas_dt):
        resp = stock_get(url, numOfRows=5000, pageNo=1, basDt=bas_dt)
        items, total = stock_items(resp)
        return {i["srtnCd"]: i["itmsNm"] for i in (items or [])}, total

    old, old_total = all_codes("20200102")
    new, new_total = all_codes("20261125")
    log(f"  2020-01-02 종목 수: {len(old)} (totalCount {old_total})")
    log(f"  2026-11-25 종목 수: {len(new)} (totalCount {new_total})")
    if not new:
        new, _ = all_codes("20261124")
        log(f"  (2026-11-24로 재시도) 종목 수: {len(new)}")

    gone = {c: n for c, n in old.items() if c not in new}
    log(f"  2020년엔 있었는데 지금은 없는 종목(상장폐지·코드변경 등): {len(gone)}개")
    sample = list(gone.items())[:5]
    log("  예시:", sample)

    results = []
    for code, name in sample[:3]:
        resp = stock_get(url, numOfRows=3000, pageNo=1, likeSrtnCd=code,
                         beginBasDt="20200101", endBasDt="20261126")
        items, total = stock_items(resp)
        items = items or []
        dates = sorted(i["basDt"] for i in items)
        info = {"code": code, "name": name, "rows": len(items),
                "first": dates[0] if dates else None, "last": dates[-1] if dates else None}
        results.append(info)
        log(f"  - {name}({code}): {len(items)}일치, {info['first']} ~ {info['last']}")
    save_json("8_delisted_prices.json", {"gone_count": len(gone), "gone_sample": sample, "history": results})

    ok = any(r["rows"] > 0 for r in results)
    log("  ✅ 상장폐지 종목도 과거 시세 조회 가능" if ok else "  ❌ 상장폐지 종목 과거 시세 조회 불가")


# ---------------------------------------------------------------------------
# [9] 감사의견 + 관리종목 공시 제목
# ---------------------------------------------------------------------------
def pick_kind_companies(corp, n=4):
    df = pd.read_excel(KIND_XLS, dtype=str)
    df.columns = ["code", "name", "price", "updown", "diff", "rate", "vol", "amt", "designated"][: len(df.columns)]
    df["code"] = df["code"].str.zfill(6)
    df = df[~df["name"].str.contains("스팩|리츠|SPAC", na=False)]
    m = df.merge(corp, left_on="code", right_on="stock_code", how="inner")
    return m.head(n)[["code", "name", "corp_code", "designated"]].to_dict("records")


def check_9_audit_and_titles(corp):
    log("\n" + "=" * 70)
    log("[9] 감사의견 API / 관리종목 기업의 공시 제목")
    log("=" * 70)

    targets = pick_kind_companies(corp)
    samsung = corp[corp["stock_code"] == "005930"].iloc[0]
    targets.append({"code": "005930", "name": "삼성전자", "corp_code": samsung["corp_code"], "designated": "-"})

    audit_out, titles_out = {}, {}
    for t in targets:
        log(f"\n  ▶ {t['name']} ({t['code']}, 관리종목 지정일 {t['designated']})")
        audit_out[t["name"]] = {}
        for year in ("2023", "2024", "2025"):
            j = dart_get("accnutAdtorNmNdAdtOpinion.json", corp_code=t["corp_code"],
                         bsns_year=year, reprt_code="11011").json()
            audit_out[t["name"]][year] = j
            if j.get("status") == "000":
                ops = {(str(r.get("bsns_year")), str(r.get("adt_opinion"))) for r in j["list"]}
                log(f"    감사의견 {year} 사업보고서: {sorted(ops)}")
            else:
                log(f"    감사의견 {year} 사업보고서: 없음 ({j.get('status')} {j.get('message')})")

        j = dart_get("list.json", corp_code=t["corp_code"], bgn_de="20250101",
                     end_de="20261127", page_count=100).json()
        titles = [(x["rcept_dt"], x["report_nm"].strip(), x.get("flr_nm", "")) for x in j.get("list", [])]
        titles_out[t["name"]] = titles
        risky = [x for x in titles if any(k in x[1] for k in
                 ("관리종목", "감사의견", "거래정지", "상장폐지", "회생", "횡령", "배임", "최대주주", "의견거절", "한정"))]
        log(f"    공시 {len(titles)}건 중 위험 키워드 포함 {len(risky)}건")
        for r in risky[:8]:
            log(f"      {r[0]} | {r[1]} | {r[2]}")

    save_json("9_audit_opinion.json", audit_out)
    save_json("9_disclosure_titles.json", titles_out)


# ---------------------------------------------------------------------------
# [10] 분기 / 연간 재무 → 4분기 계산
# ---------------------------------------------------------------------------
def check_10_quarterly(corp):
    log("\n" + "=" * 70)
    log("[10] 분기·연간 영업이익 구조 (4분기 = 연간 − 3분기 누적?)")
    log("=" * 70)

    samsung = corp[corp["stock_code"] == "005930"].iloc[0]["corp_code"]
    reports = {"11013": "1분기", "11012": "반기", "11014": "3분기", "11011": "사업보고서"}
    raw, table = {}, []
    for code, label in reports.items():
        j = dart_get("fnlttSinglAcnt.json", corp_code=samsung, bsns_year="2024", reprt_code=code).json()
        raw[label] = j
        for r in j.get("list", []):
            if r["account_nm"] in ("매출액", "영업이익") and r["fs_div"] == "CFS":
                table.append({
                    "보고서": label, "계정": r["account_nm"],
                    "thstrm_nm": r.get("thstrm_nm"),
                    "thstrm_amount(당기)": r.get("thstrm_amount"),
                    "thstrm_add_amount(누적)": r.get("thstrm_add_amount"),
                })
    save_json("10_samsung_2024_raw.json", raw)
    df = pd.DataFrame(table)
    log(df.to_string(index=False))

    def num(s):
        try:
            return int(str(s).replace(",", ""))
        except (ValueError, TypeError):
            return None

    op = df[df["계정"] == "영업이익"].set_index("보고서")
    try:
        annual = num(op.loc["사업보고서", "thstrm_amount(당기)"])
        q3_cum = num(op.loc["3분기", "thstrm_add_amount(누적)"])
        q1 = num(op.loc["1분기", "thstrm_amount(당기)"])
        q2 = num(op.loc["반기", "thstrm_amount(당기)"])
        q3 = num(op.loc["3분기", "thstrm_amount(당기)"])
        q4 = annual - q3_cum
        log(f"\n  연간 {annual:,} − 3분기 누적 {q3_cum:,} = 4분기 {q4:,}")
        log(f"  검산: 1Q {q1:,} + 2Q {q2:,} + 3Q {q3:,} = {q1 + q2 + q3:,} (3분기 누적과 같아야 함)")
        log("  ✅ 4분기 계산 가능" if q1 + q2 + q3 == q3_cum else "  ⚠️ 분기 합과 누적이 다름 → 원본 확인 필요")
    except (KeyError, TypeError) as e:
        log("  ❌ 계산 실패:", e)


def check_9b_non_clean_opinions(corp):
    """시장 전체 거래소공시에서 감사의견 비적정 사례를 찾고, 그 회사의 감사의견 API 응답을 본다."""
    log("\n" + "=" * 70)
    log("[9-b] 감사의견 비적정 사례 찾기 (2026-03~05 거래소공시)")
    log("=" * 70)
    keys = ("의견거절", "한정", "부적정", "감사의견")
    hits = []
    for page in range(1, 41):
        j = dart_get("list.json", bgn_de="20260301", end_de="20260531", pblntf_ty="I",
                     page_no=page, page_count=100).json()
        for x in j.get("list", []):
            if any(k in x["report_nm"] for k in keys):
                hits.append((x["rcept_dt"], x["corp_name"], x["corp_code"], x["report_nm"].strip()))
        if page >= int(j.get("total_page", 1)):
            break
    log(f"  감사의견 관련 거래소공시 {len(hits)}건 (조회 페이지 {page})")
    for h in hits[:15]:
        log(f"    {h[0]} | {h[1]} | {h[3]}")

    seen, out = set(), {}
    for _, name, cc, _ in hits:
        if cc in seen or len(seen) >= 4:
            continue
        seen.add(cc)
        j = dart_get("accnutAdtorNmNdAdtOpinion.json", corp_code=cc, bsns_year="2025", reprt_code="11011").json()
        out[name] = j
        if j.get("status") == "000":
            ops = sorted({(str(r.get("bsns_year")), str(r.get("adt_opinion"))) for r in j["list"]})
            log(f"  ▶ {name} 2025 사업보고서 감사의견: {ops}")
        else:
            log(f"  ▶ {name} 2025 사업보고서 감사의견: 없음 ({j.get('status')} {j.get('message')})")
    save_json("9b_non_clean.json", {"hits": hits, "audit": out})


if __name__ == "__main__":
    import sys
    corp = load_corp_codes()
    if "9" in sys.argv[1:]:
        for fn in (check_9_audit_and_titles, check_9b_non_clean_opinions):
            try:
                fn(corp)
            except Exception as e:
                log(f"  ❌ {fn.__name__} 실패: {e!r}")
        (OUT / "summary_9.txt").write_text("\n".join(log_lines), encoding="utf-8")
        sys.exit(0)
    listed = corp[corp["stock_code"] != ""]
    log(f"DART 고유번호 전체 {len(corp):,}개 / 종목코드 있는 기업 {len(listed):,}개")

    for fn in (check_10_quarterly, check_9_audit_and_titles):
        try:
            fn(corp)
        except Exception as e:  # 한 항목이 실패해도 나머지는 계속
            log(f"  ❌ {fn.__name__} 실패: {e!r}")
    try:
        check_8_delisted_prices()
    except Exception as e:
        log(f"  ❌ check_8 실패: {e!r}")

    (OUT / "summary.txt").write_text("\n".join(log_lines), encoding="utf-8")
    print("\n결과 저장:", OUT)
