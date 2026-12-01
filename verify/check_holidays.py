"""
휴장일 마이그레이션 검증 (market_holiday)

금융위 주가 API에서 삼성전자의 실제 거래일을 받아,
"평일인데 거래가 없던 날" = 실제 휴장일과 마이그레이션 파일의 날짜를 대조한다.

실행:  python verify/check_holidays.py
"""
import re
import sys
import time
from datetime import date, timedelta
from pathlib import Path

import requests

ROOT = Path(__file__).resolve().parent.parent
MIGRATION_DIR = ROOT / "backend" / "src" / "main" / "resources" / "db" / "migration"
STOCK_URL = "https://apis.data.go.kr/1160100/GetStockSecuritiesInfoService_V2/getStockPriceInfo_V2"
SAMSUNG = "005930"   # 2020년 이후 매매거래 정지가 없던 종목
START = date(2020, 1, 1)


def load_env():
    env = {}
    for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip()
    return env


def load_migration_holidays():
    files = sorted(MIGRATION_DIR.glob("V*__insert_market_holiday*.sql"))
    if not files:
        sys.exit(f"[실패] 휴장일 마이그레이션 파일이 없습니다: {MIGRATION_DIR}")
    holidays = {}
    for f in files:
        for d, name in re.findall(r"\('(\d{4}-\d{2}-\d{2})',\s*'([^']*)'\)", f.read_text(encoding="utf-8")):
            holidays[date.fromisoformat(d)] = name
    print(f"마이그레이션 휴장일 {len(holidays)}개 ({', '.join(f.name for f in files)})")
    return holidays


def fetch_trading_days(key):
    days = set()
    for year in range(START.year, date.today().year + 1):
        url = (f"{STOCK_URL}?serviceKey={key}&resultType=json&numOfRows=400&pageNo=1"
               f"&likeSrtnCd={SAMSUNG}&beginBasDt={year}0101&endBasDt={year}1231")
        data = requests.get(url, timeout=60).json()
        items = data["response"]["body"]["items"]
        items = items["item"] if items else []
        items = items if isinstance(items, list) else [items]
        got = {date(int(i["basDt"][:4]), int(i["basDt"][4:6]), int(i["basDt"][6:])) for i in items
               if i["srtnCd"] == SAMSUNG}
        print(f"  {year}년 거래일 {len(got)}일")
        days |= got
        time.sleep(0.3)
    return days


def main():
    key = load_env()["DATA_GO_KR_KEY"]
    holidays = load_migration_holidays()
    print("금융위 API에서 삼성전자 거래일 조회 중...")
    trading = fetch_trading_days(key)
    last = max(trading)
    print(f"거래일 데이터: {min(trading)} ~ {last}\n")

    # 평일인데 거래가 없던 날 = 실제 휴장일
    actual = set()
    d = START
    while d <= last:
        if d.weekday() < 5 and d not in trading:
            actual.add(d)
        d += timedelta(days=1)

    in_range = {d for d in holidays if START <= d <= last}
    missing = sorted(actual - in_range)        # 실제 휴장인데 파일에 없음
    extra = sorted(in_range - actual)          # 파일에는 있는데 실제로는 거래함

    print(f"검증 기간 {START} ~ {last}: 실제 휴장일 {len(actual)}일 / 파일 {len(in_range)}일")
    if missing:
        print("\n[누락] 실제로 휴장했는데 파일에 없는 날")
        for d in missing:
            print(f"  {d} ({'월화수목금'[d.weekday()]})")
    if extra:
        print("\n[잘못 들어감] 파일에는 있는데 실제로 거래가 있던 날")
        for d in extra:
            print(f"  {d} ({'월화수목금'[d.weekday()]}) {holidays[d]}")
    later = sorted(d for d in holidays if d > last)
    print(f"\n검증 못 한 미래 휴장일 {len(later)}일 ({later[0] if later else '-'} ~ {later[-1] if later else '-'}): 거래소 공지로 확인")
    print("\n결과:", "일치 ✅" if not missing and not extra else "불일치 ❌")
    sys.exit(0 if not missing and not extra else 1)


if __name__ == "__main__":
    main()
