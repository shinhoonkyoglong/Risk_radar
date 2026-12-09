"""
대상 기업 목록 초안 만들기 (합의서 7장, 7-1)

  부실 사례 약 50개 + 정상 기업 약 200개(업종별 고르게), 비금융업

  [부실] 2020-07 ~ 2025-12 거래소 시장조치 공시에서 아래 신호가 있었던 기업
         상장폐지사유 발생 / 상장적격성 실질심사 / 관리종목 지정(자본잠식·감사의견 등)
         시총·주가 미달 등으로만 관리종목이 된 곳은 제외 (근거 H)
  [정상] 2020-01-02와 최근 거래일에 모두 상장돼 있고, 위 신호가 한 번도 없던 유가증권·코스닥 기업
  [제외] 금융업(KSIC 64~66). 단 지주회사(64992)는 note에 "확인필요"로 남긴다 (수작업 판단, 7-1)
         스팩, 리츠

실행:  python verify/build_target_companies.py
       (처음엔 DART·금융위 API를 수천 번 불러 20~30분 걸린다. 결과는 캐시돼서 다시 돌리면 금방 끝남)
결과:
  backend/src/main/resources/seed/target_companies.csv   ← 초안 (합의서 컬럼만)
  verify/output/target/candidates.csv                    ← 검토용 (후보 전체 + 신호·업종 정보)
  verify/output/target/summary.txt
"""
import io
import json
import random
import re
import sys
import time
import zipfile
import xml.etree.ElementTree as ET
from collections import Counter, defaultdict
from datetime import date, timedelta
from pathlib import Path

import pandas as pd
import requests

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "verify" / "output" / "target"
CACHE = OUT / "cache"
SEED = ROOT / "backend" / "src" / "main" / "resources" / "seed" / "target_companies.csv"
OUT.mkdir(parents=True, exist_ok=True)
CACHE.mkdir(parents=True, exist_ok=True)

DART = "https://opendart.fss.or.kr/api"
STOCK_URL = "https://apis.data.go.kr/1160100/GetStockSecuritiesInfoService_V2/getStockPriceInfo_V2"

SIGNAL_FROM, SIGNAL_TO = date(2020, 7, 1), date(2025, 12, 31)   # 부실로 뽑을 첫 신호 기간. 2020 상반기는 주가 이력이 짧아 백테스트 선행 기간 부족
COLLECT_FROM, COLLECT_TO = date(2020, 1, 1), date.today()        # 신호 수집 기간. 정상 기업은 이 기간 내내 신호가 없어야 한다
N_DISTRESSED, N_NORMAL = 50, 200
N_KOSPI_DISTRESSED_MIN = 8     # 부실이 코스닥에 몰리므로 유가증권 부실 사례를 최소 이만큼 먼저 넣는다
RANDOM_SEED = 42

# 층화 추출용 "임시" 업종 묶음 (KSIC 앞 2자리). 최종 매핑은 seed/industry_group_mapping.csv (이승엽)
TMP_GROUP = {
    **dict.fromkeys(["10", "11", "12"], "FOOD_BEVERAGE"),
    **dict.fromkeys(["13", "14", "15", "16", "17", "18", "32", "33", "45", "46", "47", "55", "56"], "CONSUMER_RETAIL"),
    **dict.fromkeys(["19", "35", "36"], "ENERGY_UTILITY"),
    **dict.fromkeys(["20", "22", "23"], "CHEMICAL_MATERIAL"),
    **dict.fromkeys(["21", "70"], "BIO_PHARMA"),
    **dict.fromkeys(["24", "25"], "STEEL_METAL"),
    "26": "SEMICONDUCTOR_ELECTRONICS",
    **dict.fromkeys(["27", "28", "29", "31"], "MACHINERY"),
    "30": "AUTO_PARTS",
    **dict.fromkeys(["41", "42"], "CONSTRUCTION"),
    **dict.fromkeys(["49", "50", "51", "52"], "TRANSPORT_LOGISTICS"),
    **dict.fromkeys(["58", "61", "62", "63"], "IT_SOFTWARE"),
    **dict.fromkeys(["59", "60", "90", "91"], "MEDIA_ENTERTAINMENT"),
}

# 지주회사(64992, 715) 수작업 판단 결과 (7-1): 주요 자회사가 금융업이 아니면 일반지주로 포함. 근거는 note에 남긴다
# 715(회사 본부)로 오는 지주회사도 있어서 64992와 같이 본다 (PR #12)
HOLDING_INDUTY = ("64992", "715")
HOLDING_NOTES = {
    "000640": "일반지주(주요 자회사 제약)",
    "002620": "일반지주(주요 자회사 제약)",
    "007860": "일반지주(주요 자회사 자동차부품)",
    "054620": "일반지주(주요 자회사 디스플레이·반도체 장비)",
    "180640": "일반지주(주요 자회사 항공·운송)",
    "005740": "일반지주(주요 자회사 식품)",
    "000320": "일반지주(주요 자회사 도료)",
    "000140": "일반지주(주요 자회사 주류)",
    "007540": "일반지주(주요 자회사 식품)",
}

# 이름으로는 안 걸리지만 사람이 금융지주로 판단해 제외한 곳 (7-1)
FINANCIAL_HOLDING_MANUAL = {
    "035610": "솔본: 주요 자회사 벤처캐피털(KSIC 64 금융업)",
}
# 참고: 커밋된 target_companies.csv는 715 반영 전 실행 결과에서 위 두 판단(솔본 제외, 제일파마홀딩스 HOLDING)만
#       손으로 고친 것이다. 지금 다시 돌리면 후보 묶음이 바뀌어 정상 기업 선택이 일부 달라질 수 있다

log_lines = []


def log(*a):
    s = " ".join(str(x) for x in a)
    print(s)
    log_lines.append(s)


def load_env():
    env = {}
    for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip()
    return env


ENV = load_env()
DART_KEY, STOCK_KEY = ENV["DART_API_KEY"], ENV["DATA_GO_KR_KEY"]


def get_json(url, params=None, tries=6):
    """DART가 연결을 끊거나 늦게 응답하면 점점 길게 기다렸다가 다시 시도 (5·10·20·40·80초)"""
    for i in range(tries):
        try:
            return requests.get(url, params=params, timeout=60).json()
        except Exception as e:
            if i == tries - 1:
                raise
            wait = 5 * 2 ** i
            log(f"  재시도 {i + 1}/{tries - 1}: {wait}초 후 ({type(e).__name__})")
            time.sleep(wait)


# ---------------------------------------------------------------------------
# 1. DART 고유번호 전체
# ---------------------------------------------------------------------------
def load_corp_codes():
    path = CACHE / "corp_codes.csv"
    if path.exists():
        return pd.read_csv(path, dtype=str).fillna("")
    log("DART 고유번호 파일 받는 중...")
    r = requests.get(f"{DART}/corpCode.xml", params={"crtfc_key": DART_KEY}, timeout=120)
    xml = zipfile.ZipFile(io.BytesIO(r.content)).read("CORPCODE.xml")
    rows = [{c.tag: (c.text or "").strip() for c in e} for e in ET.fromstring(xml).iter("list")]
    df = pd.DataFrame(rows)[["corp_code", "corp_name", "stock_code"]]
    df.to_csv(path, index=False, encoding="utf-8-sig")
    return df


# ---------------------------------------------------------------------------
# 2. 거래소 시장조치 공시 (관리종목·상장폐지사유·실질심사 등)
# ---------------------------------------------------------------------------
def load_market_actions():
    path = CACHE / "market_actions_2020_today.csv"
    if path.exists():
        return pd.read_csv(path, dtype=str).fillna("")
    rows = []
    cur = COLLECT_FROM
    while cur <= COLLECT_TO:
        end = min(cur + timedelta(days=89), COLLECT_TO)
        page = 1
        while True:
            data = get_json(f"{DART}/list.json", {
                "crtfc_key": DART_KEY, "bgn_de": cur.strftime("%Y%m%d"), "end_de": end.strftime("%Y%m%d"),
                "pblntf_detail_ty": "I003",          # 거래소공시 > 시장조치/안내
                "page_no": page, "page_count": 100})
            st = data.get("status")
            if st == "013":
                break
            if st != "000":
                sys.exit(f"[DART 오류] {st} {data.get('message')}")
            rows += data["list"]
            if page == 1:
                log(f"  시장조치 공시 {cur}~{end}: {data['total_count']}건")
            if page >= int(data["total_page"]):
                break
            page += 1
            time.sleep(0.12)
        cur = end + timedelta(days=1)
    df = pd.DataFrame(rows).fillna("")
    df.to_csv(path, index=False, encoding="utf-8-sig")
    return df


COMPANY_DISTRESS = {                       # 회사가 직접 내는 수시공시 중 부실 신호
    "의견거절또는완전자본잠식": "감사의견·완전자본잠식",
    "형식적상장폐지": "상장폐지사유발생",
    "회생절차개시": "회생절차",
    "회생절차폐지": "회생절차",
    "파산신청": "파산",
}


def load_disclosure_notices():
    """수시공시(I001) 중 유가증권시장본부 안내 + 회사의 부실 관련 수시공시만 남긴다.
    유가증권시장의 상장폐지·실질심사 안내는 시장조치/안내(I003)가 아니라 여기로 나온다 (probe_kospi_titles.py로 확인)"""
    # 90일 구간마다 따로 저장한다: 중간에 끊겨도 다시 실행하면 받은 구간은 건너뛰고 이어서 받는다
    part_dir = CACHE / "notices_I001"
    part_dir.mkdir(exist_ok=True)
    keep_words = "|".join(COMPANY_DISTRESS)
    parts = []
    cur = COLLECT_FROM
    while cur <= COLLECT_TO:
        end = min(cur + timedelta(days=89), COLLECT_TO)
        part = part_dir / f"{cur:%Y%m%d}_{end:%Y%m%d}.csv"
        if part.exists():
            parts.append(pd.read_csv(part, dtype=str).fillna(""))
            cur = end + timedelta(days=1)
            continue
        rows, page, total_kept = [], 1, 0
        while True:
            data = get_json(f"{DART}/list.json", {
                "crtfc_key": DART_KEY, "bgn_de": cur.strftime("%Y%m%d"), "end_de": end.strftime("%Y%m%d"),
                "pblntf_detail_ty": "I001", "page_no": page, "page_count": 100})
            st = data.get("status")
            if st == "013":
                break
            if st != "000":
                sys.exit(f"[DART 오류] {st} {data.get('message')}")
            for r in data["list"]:
                t = re.sub(r"\s+", "", r["report_nm"])
                if r["flr_nm"] == "유가증권시장본부" or re.search(keep_words, t):
                    rows.append(r)
                    total_kept += 1
            if page == 1:
                log(f"  수시공시 {cur}~{end}: {data['total_count']}건 ({data['total_page']}페이지)")
            if page >= int(data["total_page"]):
                break
            page += 1
            time.sleep(0.25)               # 너무 빨리 부르면 DART가 연결을 끊는다
        log(f"    → 남긴 것 {total_kept}건 (구간 저장)")
        cols = ["corp_code", "corp_name", "stock_code", "corp_cls", "report_nm", "rcept_no", "flr_nm", "rcept_dt", "rm"]
        df = pd.DataFrame(rows, columns=cols).fillna("")
        df.to_csv(part, index=False, encoding="utf-8-sig")
        parts.append(df)
        cur = end + timedelta(days=1)
    log(f"  수시공시 구간 {len(parts)}개 완료")
    return pd.concat(parts, ignore_index=True)


INCLUDE_WORDS = ["상장폐지사유발생", "상장적격성실질심사", "회생절차", "파산"]
SKIP_WORDS = ["해제", "해소", "미해당", "미지정", "취소", "철회", "우려", "예고", "연기",
              "제외", "취하", "신청설", "종결", "인가", "기각"]   # 실질심사 대상 제외결정, 회생신청 취하, 파산신청설(풍문), 파산·회생 신청 기각은 부실 신호가 아님
MANAGED_BAD = ["시가총액", "주가", "거래량", "분산", "사외이사", "감사위원회"]           # 근거 H 등: 부실로 보지 않음
MANAGED_GOOD = ["자본잠식", "의견", "감사보고서", "감사범위", "손실", "매출액", "미제출", "부도", "회생", "파산"]   # "감사위원회"가 걸리지 않도록 "감사" 단독은 안 씀


def classify_signal(title, filer=""):
    """부실 신호면 종류 문자열, 아니면 None"""
    t = re.sub(r"\s+", "", title)
    if any(w in t for w in SKIP_WORDS):
        return None
    if filer == "유가증권시장본부":            # 유가증권시장 안내는 제목 형식이 코스닥과 다르다
        if "실질심사" in t:
            return "상장적격성실질심사"
        if "상장폐지" in t and re.search(r"이의신청|상장공시위원회|감사의견|효력정지", t):
            return "상장폐지사유발생"
        if "관리종목지정" in t:
            return "관리종목지정(기타)"
        return None                          # "상장폐지관련"만 있는 안내는 합병·자진상폐일 수 있어 신호로 보지 않음
    for w, kind in COMPANY_DISTRESS.items():
        if w in t:
            return kind
    for w in INCLUDE_WORDS:
        if w in t:
            return w
    if "관리종목지정" in t:
        reason = t.split("관리종목지정", 1)[1]
        if any(w in reason for w in MANAGED_GOOD):
            return "관리종목지정(" + next(w for w in MANAGED_GOOD if w in reason) + ")"
        if any(w in reason for w in MANAGED_BAD):
            return "SKIP_BAD"             # 시총·주가 미달 등. 정상 후보에서도 빼기 위해 표시만
        return "관리종목지정(기타)"
    return None


TOUCH_WORDS = ["관리종목", "상장폐지", "실질심사", "회생", "파산"]


def touched_corps(actions):
    """우려·해제·제외 안내까지 포함해 위험 관련 시장조치가 한 번이라도 있던 기업 (정상 후보에서 뺀다)"""
    t = actions.report_nm.str.replace(r"\s+", "", regex=True)
    return set(actions.loc[t.str.contains("|".join(TOUCH_WORDS)), "corp_code"])


def signals_by_corp(actions):
    sig = defaultdict(list)
    for _, r in actions.iterrows():
        kind = classify_signal(r["report_nm"], r.get("flr_nm", ""))
        if kind:
            sig[r["corp_code"]].append((r["rcept_dt"], kind, r["report_nm"].strip(), r["stock_code"], r["corp_name"]))
    return sig


# ---------------------------------------------------------------------------
# 3. 금융위 주가: 특정 날짜의 전 종목
# ---------------------------------------------------------------------------
def market_on(d):
    path = CACHE / f"prices_{d:%Y%m%d}.json"
    if path.exists():
        return json.loads(path.read_text(encoding="utf-8"))
    url = f"{STOCK_URL}?serviceKey={STOCK_KEY}&resultType=json&numOfRows=5000&pageNo=1&basDt={d:%Y%m%d}"
    items = get_json(url)["response"]["body"]["items"]
    items = items["item"] if items else []
    items = items if isinstance(items, list) else [items]
    m = {i["srtnCd"]: {"name": i["itmsNm"], "market": i["mrktCtg"]} for i in items}
    path.write_text(json.dumps(m, ensure_ascii=False), encoding="utf-8")
    time.sleep(0.3)
    return m


def latest_market():
    d = date.today() - timedelta(days=1)
    for _ in range(15):
        if d.weekday() < 5:
            m = market_on(d)
            if m:
                return d, m
        d -= timedelta(days=1)
    sys.exit("[실패] 최근 거래일 주가를 찾지 못했습니다")


def find_code_by_name(name, around):
    """상장폐지 기업: 신호 날짜 무렵 시세에서 이름으로 종목코드 찾기"""
    clean = re.sub(r"\(주\)|㈜|주식회사|\s", "", name)
    d = around
    for _ in range(10):
        if d.weekday() < 5:
            for code, v in market_on(d).items():
                if re.sub(r"\s", "", v["name"]) == clean and v["market"] in ("KOSPI", "KOSDAQ"):
                    return code, v["market"]
        d -= timedelta(days=1)
    return "", ""


# ---------------------------------------------------------------------------
# 4. DART 기업개황 (업종코드)
# ---------------------------------------------------------------------------
_company_cache_path = CACHE / "company.json"
_company_cache = json.loads(_company_cache_path.read_text(encoding="utf-8")) if _company_cache_path.exists() else {}


def company(corp_code):
    if corp_code not in _company_cache:
        d = get_json(f"{DART}/company.json", {"crtfc_key": DART_KEY, "corp_code": corp_code})
        _company_cache[corp_code] = {k: d.get(k, "") for k in ("corp_name", "corp_cls", "induty_code", "stock_code")}
        if len(_company_cache) % 100 == 0:
            _company_cache_path.write_text(json.dumps(_company_cache, ensure_ascii=False), encoding="utf-8")
            log(f"  기업개황 {len(_company_cache)}건 조회")
        time.sleep(0.12)
    return _company_cache[corp_code]


def save_company_cache():
    _company_cache_path.write_text(json.dumps(_company_cache, ensure_ascii=False), encoding="utf-8")


def exclusion(name, induty, stock_code=""):
    """제외 사유 또는 None. 지주회사는 'HOLDING'"""
    if stock_code in FINANCIAL_HOLDING_MANUAL:
        return "금융업"               # 금융지주 수작업 판단 (7-1)
    if re.search(r"스팩|기업인수목적", name):
        return "스팩"
    if re.search(r"리츠|REIT", name, re.I):
        return "리츠"
    if induty.startswith(HOLDING_INDUTY):
        if re.search(r"금융|신한지주", name):
            return "금융업"               # 금융지주 (7-1). 이름으로 거르고, 나머지 지주사는 아래 HOLDING_NOTES로 사람이 판단
        return "HOLDING"
    if induty[:2] in ("64", "65", "66"):
        return "금융업"
    return None


# ---------------------------------------------------------------------------
def main():
    random.seed(RANDOM_SEED)
    corps = load_corp_codes()
    log(f"DART 고유번호 {len(corps)}개 (종목코드 있는 곳 {(corps.stock_code != '').sum()}개)")

    log("\n[1] 거래소 시장조치 공시 수집")
    actions = load_market_actions()
    log("\n[1-2] 수시공시 수집 (유가증권시장본부 안내 + 회사 부실 공시). 처음엔 오래 걸림")
    notices = load_disclosure_notices()
    log(f"수시공시에서 남긴 것 {len(notices)}건")
    actions = pd.concat([actions, notices], ignore_index=True).drop_duplicates("rcept_no")
    sig = signals_by_corp(actions)
    log(f"시장조치 공시 {len(actions)}건 → 신호 있는 기업 {len(sig)}개")
    kinds = Counter(k for v in sig.values() for _, k, *_ in v)
    for k, n in kinds.most_common():
        log(f"  {n:5d}  {k}")

    log("\n[2] 주가 기준 상장 기업")
    d0 = date(2020, 1, 2)
    m0 = market_on(d0)
    d1, m1 = latest_market()
    log(f"  {d0}: {len(m0)}종목 / 최근 거래일 {d1}: {len(m1)}종목")

    # ---------------- 부실 후보 ----------------
    log("\n[3] 부실 후보")
    distressed = []
    for corp, items in sig.items():
        real = [x for x in items if x[1] != "SKIP_BAD"]
        if not real:
            continue
        real.sort()
        first = real[0]
        if not (SIGNAL_FROM <= date(int(first[0][:4]), int(first[0][4:6]), int(first[0][6:])) <= SIGNAL_TO):
            continue                      # 첫 신호가 너무 이르거나(이력 부족) 2026년 이후(아직 진행 중)
        info = company(corp)
        ex = exclusion(first[4], info["induty_code"], info.get("stock_code", ""))
        if ex in ("스팩", "리츠", "금융업"):
            continue
        stock_code, market = first[3], ""
        if stock_code in m1:
            market = m1[stock_code]["market"]
        else:
            fd = date(int(first[0][:4]), int(first[0][4:6]), int(first[0][6:]))
            stock_code, market = find_code_by_name(first[4], fd)
        if not stock_code or market not in ("KOSPI", "KOSDAQ"):
            continue
        kinds_set = sorted({x[1] for x in real})
        strength = (len(kinds_set) + (2 if "상장폐지사유발생" in kinds_set else 0)
                    + (1 if "상장적격성실질심사" in kinds_set else 0) + (1 if "감사의견·완전자본잠식" in kinds_set else 0))
        distressed.append({
            "corp_code": corp, "stock_code": stock_code, "corp_name": first[4],
            "listing_status": "LISTED" if stock_code in m1 else "DELISTED",
            "group": "DISTRESSED", "market": market, "induty_code": info["induty_code"],
            "tmp_group": "HOLDING" if ex == "HOLDING" else TMP_GROUP.get(info["induty_code"][:2], "ETC"),
            "first_signal_date": f"{first[0][:4]}-{first[0][4:6]}-{first[0][6:]}",
            "signals": " / ".join(kinds_set), "strength": strength, "holding_check": ex == "HOLDING",
        })
    save_company_cache()
    log(f"  부실 후보 {len(distressed)}개 (금융·스팩·리츠, 종목코드 못 찾은 곳 제외)")

    # 연도별로 고르게, 연도 안에서는 신호가 강한 순
    ranked = sorted(distressed, key=lambda x: (-x["strength"], x["first_signal_date"]))
    picked_d = [x for x in ranked if x["market"] == "KOSPI"][:N_KOSPI_DISTRESSED_MIN]
    log(f"  유가증권 부실 후보 {sum(x['market'] == 'KOSPI' for x in distressed)}개 중 {len(picked_d)}개 먼저 선택")
    by_year = defaultdict(list)
    for x in ranked:
        if x not in picked_d:
            by_year[x["first_signal_date"][:4]].append(x)
    while len(picked_d) < N_DISTRESSED and any(by_year.values()):
        for y in sorted(by_year):
            if by_year[y] and len(picked_d) < N_DISTRESSED:
                picked_d.append(by_year[y].pop(0))
    log(f"  선택 {len(picked_d)}개: 연도별 {dict(sorted(Counter(x['first_signal_date'][:4] for x in picked_d).items()))}")
    log(f"  상장폐지 {sum(x['listing_status'] == 'DELISTED' for x in picked_d)}개 / 상장 유지 {sum(x['listing_status'] == 'LISTED' for x in picked_d)}개")

    # ---------------- 정상 후보 ----------------
    log("\n[4] 정상 후보 (기업개황 조회가 많아 오래 걸림)")
    any_signal = set(sig) | touched_corps(actions)            # 시총 미달·우려 안내 포함, 한 번이라도 있으면 제외
    listed = corps[(corps.stock_code != "") & corps.stock_code.isin(m0) & corps.stock_code.isin(m1)]
    listed = listed[listed.stock_code.map(lambda c: m1[c]["market"] in ("KOSPI", "KOSDAQ"))]
    listed = listed[~listed.corp_code.isin(any_signal)]
    log(f"  2020-01-02와 {d1}에 모두 상장, 신호 없음: {len(listed)}개")
    normal = []
    for _, r in listed.iterrows():
        info = company(r.corp_code)
        ex = exclusion(r.corp_name, info["induty_code"], r.stock_code)
        if ex in ("스팩", "리츠", "금융업") or info["corp_cls"] not in ("Y", "K"):
            continue
        normal.append({
            "corp_code": r.corp_code, "stock_code": r.stock_code, "corp_name": r.corp_name,
            "listing_status": "LISTED", "group": "NORMAL", "market": m1[r.stock_code]["market"],
            "induty_code": info["induty_code"],
            "tmp_group": "HOLDING" if ex == "HOLDING" else TMP_GROUP.get(info["induty_code"][:2], "ETC"),
            "first_signal_date": "", "signals": "", "strength": 0, "holding_check": ex == "HOLDING",
        })
    save_company_cache()
    log(f"  정상 후보 {len(normal)}개")

    # 업종 묶음별로 고르게: 묶음마다 같은 수, 모자라는 묶음 몫은 큰 묶음에 나눠 줌. ETC·HOLDING은 적게
    pools = defaultdict(list)
    for x in normal:
        pools[x["tmp_group"]].append(x)
    for g, p in pools.items():
        # 묶음마다 따로 섞는다: 한 묶음의 후보가 바뀌어도 다른 묶음의 선택은 그대로 유지되도록
        p.sort(key=lambda x: x["corp_code"])
        random.Random(f"{RANDOM_SEED}-{g}").shuffle(p)
        if g == "HOLDING":
            p.sort(key=lambda x: x["stock_code"] not in HOLDING_NOTES)   # 이미 판단한 지주사를 먼저
    quota = {g: 0 for g in pools}
    caps = {g: (len(p) if g not in ("ETC", "HOLDING") else min(len(p), 6)) for g, p in pools.items()}
    left = N_NORMAL
    while left > 0 and any(quota[g] < caps[g] for g in pools):
        for g in sorted(pools, key=lambda g: (g in ("ETC", "HOLDING"), g)):
            if left and quota[g] < caps[g]:
                quota[g] += 1
                left -= 1
    picked_n = [x for g in pools for x in pools[g][:quota[g]]]
    log(f"  선택 {len(picked_n)}개")
    for g, n in sorted(quota.items(), key=lambda t: -t[1]):
        log(f"    {g:28s} {n:3d}  (후보 {len(pools[g])})")

    # ---------------- 저장 ----------------
    def note(x):
        if x["group"] == "DISTRESSED":
            s = f"부실: {x['first_signal_date']} {x['signals']}"
        else:
            s = "정상: HOLDING" if x["holding_check"] else f"정상: {x['tmp_group']}(임시)"
        if x["holding_check"]:
            s += " / " + HOLDING_NOTES.get(x["stock_code"], "확인필요: 지주회사(64992/715) 금융지주 여부")
        return s

    final = picked_d + picked_n
    for x in final:
        x["note"] = note(x)
    seed = pd.DataFrame(final)[["corp_code", "stock_code", "corp_name", "listing_status", "note"]]
    SEED.parent.mkdir(parents=True, exist_ok=True)
    seed.to_csv(SEED, index=False, encoding="utf-8")

    for x in distressed + normal:
        x["picked"] = x in final
        x.setdefault("note", note(x))
    pd.DataFrame(distressed + normal).sort_values(["group", "picked"], ascending=[True, False]).to_csv(
        OUT / "candidates.csv", index=False, encoding="utf-8-sig")

    log(f"\n초안 {len(seed)}개 → {SEED.relative_to(ROOT)}")
    log(f"  시장: {dict(Counter(x['market'] for x in final))}")
    log(f"  지주회사 {sum(x['holding_check'] for x in final)}개 (판단 안 된 곳 {sum(x['holding_check'] and x['stock_code'] not in HOLDING_NOTES for x in final)}개)")
    (OUT / "summary.txt").write_text("\n".join(log_lines), encoding="utf-8")
    log(f"검토용 후보 전체 → {(OUT / 'candidates.csv').relative_to(ROOT)}")


if __name__ == "__main__":
    main()
