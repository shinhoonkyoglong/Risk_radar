-- 데이터 지연 화면 확인용 (합의서 14-1 "지연 기준을 넘은 Job"). 기본 seed에는 넣지 않는다
-- 주가 수집 Job의 최근 3일 성공 기록을 지워서, 마지막 성공이 지연 기준(2영업일)을 넘게 만든다
-- 실행: docker exec -i riskradar-mysql mysql -uroot -proot riskradar < tools/seed/delay_stock_job.sql
-- 되돌리기: docker compose down -v 후 재기동 (seed가 다시 들어감)
DELETE FROM batch_job_log
WHERE job_name = 'STOCK_PRICE_COLLECT' AND status = 'SUCCESS'
  AND started_at >= CURDATE() - INTERVAL 3 DAY;
