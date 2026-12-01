"""
API 키 동작 확인 (새 환경 세팅 후 1회 실행)

  - DART OpenAPI: 삼성전자 기업개황 조회
  - 금융위원회 주식시세정보: 삼성전자 최근 시세 1건 조회

실행:  python verify/check_keys.py
"""
import sys
from pathlib import Path

import requests

ROOT = Path(__file__).resolve().parent.parent
ENV_PATH = ROOT / ".env"

DART_URL = "https://opendart.fss.or.kr/api/company.json"
STOCK_URL = "https://apis.data.go.kr/1160100/GetStockSecuritiesInfoService_V2/getStockPriceInfo_V2"
SAMSUNG_CORP_CODE = "00126380"
SAMSUNG_STOCK_CODE = "005930"


def load_env():
    if not ENV_PATH.exists():
        print(f"[실패] .env 파일이 없습니다: {ENV_PATH}")
        sys.exit(1)
    env = {}
    for line in ENV_PATH.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip()
    return env


def check_dart(key):
    print("\n[DART] 삼성전자 기업개황 조회")
    try:
        r = requests.get(DART_URL, params={"crtfc_key": key, "corp_code": SAMSUNG_CORP_CODE}, timeout=30)
        data = r.json()
    except Exception as e:
        print(f"  [실패] 요청 오류: {e}")
        return False
    status = data.get("status")
    if status == "000":
        print(f"  [성공] {data.get('corp_name')} / 종목코드 {data.get('stock_code')} / 업종코드 {data.get('induty_code')}")
        return True
    # 010: 미등록 키, 011: 사용할 수 없는 키, 020: 요청 제한 초과 등
    print(f"  [실패] status={status} message={data.get('message')}")
    return False


def check_stock(key):
    print("\n[금융위] 삼성전자 최근 시세 조회")
    # 키가 이미 URL 인코딩되어 있으므로 params로 넘기지 않고 URL에 직접 붙인다 (이중 인코딩 방지)
    url = f"{STOCK_URL}?serviceKey={key}&resultType=json&numOfRows=1&pageNo=1&likeSrtnCd={SAMSUNG_STOCK_CODE}"
    try:
        r = requests.get(url, timeout=60)
        data = r.json()
    except ValueError:
        print(f"  [실패] JSON이 아닌 응답 (HTTP {r.status_code}): {r.text[:300]}")
        print("  → 키가 틀렸거나, 공공데이터포털에서 활용 신청 승인이 안 됐을 수 있습니다.")
        return False
    except Exception as e:
        print(f"  [실패] 요청 오류: {e}")
        return False
    try:
        header = data["response"]["header"]
        items = data["response"]["body"]["items"]["item"]
        item = items[0] if isinstance(items, list) else items
        print(f"  [성공] {item['itmsNm']} / 기준일 {item['basDt']} / 종가 {int(item['clpr']):,}원")
        return True
    except (KeyError, TypeError, IndexError):
        print(f"  [실패] 예상과 다른 응답: {str(data)[:300]}")
        return False


def main():
    env = load_env()
    missing = [k for k in ("DART_API_KEY", "DATA_GO_KR_KEY") if not env.get(k)]
    if missing:
        print(f"[실패] .env에 값이 없습니다: {', '.join(missing)}")
        sys.exit(1)

    ok_dart = check_dart(env["DART_API_KEY"])
    ok_stock = check_stock(env["DATA_GO_KR_KEY"])

    print("\n" + "=" * 40)
    print(f"DART: {'OK' if ok_dart else 'FAIL'} / 금융위: {'OK' if ok_stock else 'FAIL'}")
    sys.exit(0 if ok_dart and ok_stock else 1)


if __name__ == "__main__":
    main()
