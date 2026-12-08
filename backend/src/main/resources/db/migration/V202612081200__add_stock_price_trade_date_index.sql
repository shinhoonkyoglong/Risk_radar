-- 데이터 기준일(/api/system/status)의 MAX(trade_date)가 주가 테이블 전체를 읽지 않도록 (합의서 10장)
-- PK가 (corp_code, trade_date)라 trade_date만으로는 PK를 쓰지 못함. 모든 화면이 5분마다 부르는 API
-- 측정 (이승엽, docs/performance.md 5장): p50 124ms → 32ms
CREATE INDEX idx_trade_date ON stock_price_daily (trade_date);
