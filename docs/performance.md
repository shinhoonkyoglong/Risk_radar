# 성능 측정 (5주차)

서비스 API가 실제 규모 데이터에서 얼마나 빨리 응답하는지, 데이터가 쌓이면 느려지는 곳이 있는지 확인한다.
측정일 2026-12-08, 측정 이승엽.

## 1. 요약

- 측정한 14개 시나리오 중 아래 두 API를 뺀 12개는 한 명씩 부를 때 **p95 60ms 이하**, 20명이 동시에 부를 때 **p95 190ms 이하**다.
  주요 쿼리는 모두 인덱스를 타거나 수천 행 이하만 읽는다.
- 느린 곳은 두 군데이고 둘 다 **데이터가 쌓일수록 더 느려진다** (4장).

| API | 원인 | 지금 | 고친 뒤 (확인 방법) |
|---|---|---|---|
| `GET /api/system/status` (모든 화면이 5분마다, 대시보드 진입 때) | 주가 최신일 `MAX(trade_date)`가 주가 테이블 전체(49만 행)를 읽는다 | p50 124ms, 동시 20명 p50 832ms | p50 32ms, 동시 20명 p50 162ms (측정 DB에 인덱스 추가 후 다시 측정) |
| `GET /api/admin/batch/jobs` (배치 모니터링 화면) | Job별 마지막 실행을 상관 서브쿼리로 찾아 실행 기록 행 수의 제곱만큼 읽는다 | p50 989ms, 동시 20명 p50 7.4초 | 해당 쿼리 963ms → 1.3ms (`EXPLAIN ANALYZE`) |

## 2. 환경

| 항목 | 값 |
|---|---|
| PC | Intel i7-10750H (6코어 12스레드), 메모리 16GB, Windows 10 |
| DB | MySQL 8.4.13 (Docker Desktop, 설정 기본값: `innodb_buffer_pool_size` 128MB) |
| 서버 | Java 21, `./gradlew bootRun` (local 프로필, 로그 INFO), 포트 8090 |
| 부하 도구 | `backend/perf/load.mjs` (Node 26, 같은 PC에서 실행) |

- 같은 PC에서 DB·서버·부하 도구를 함께 돌렸으므로 절대값보다 **API 사이의 차이와 원인**을 보는 용도다.
- 로그인한 요청은 가장 단순한 API(`/api/notifications/unread-count`)도 약 14ms 걸린다.
  인증 때 회원 조회 1번 + 본 쿼리를 Docker Desktop을 거쳐 왕복하는 시간이 대부분이다. 로그인이 필요 없는 요청은 3~4ms.

## 3. 데이터

실제 대상 기업 규모(249곳, 2019-01 ~ 2026-12)에 맞춘 합성 데이터를 측정 전용 DB `riskradar_perf`에 넣었다 (`backend/perf/perf_seed.sql`).
로컬 개발 DB(`riskradar`)는 건드리지 않는다.

| 테이블 | 행 수 | 기준 |
|---|---:|---|
| `company` | 2,749 | 대상 249 + 대상 아닌 상장사 2,500 |
| `stock_price_daily` | 488,538 | 대상 기업 × 거래일 1,962일 |
| `risk_score` | 488,538 | 점수 Job이 매일 대상 기업 전체 계산 |
| `risk_score_reason` | 2,931,228 | 점수 1행당 근거 6행 |
| `financial_ratio` | 8,492 | 2019Q1 ~ 2026Q3, 10%는 정정 전 버전 |
| `disclosure_staging` | 89,640 | 합의서 6장의 실제 공시 수(89,698건)에 맞춤 |
| `risk_event` | 6,545 | 공시의 약 7%. 확인 필요 191건, 정정·철회 각 238건 |
| `notification` | 100,000 | 회원 50명 × 2,000건 |
| `batch_job_log` | 3,650 | Job 5개 × 2년 |

전체 약 600MB.

## 4. 결과

### 4-1. 한 명씩 (동시 1, 시나리오당 200건, 워밍업 50건 제외)

| API | p50 (ms) | p95 (ms) | p99 (ms) | 최대 (ms) |
|---|---:|---:|---:|---:|
| 기업 목록 (기본: 점수순) | 26.1 | 47.0 | 57.9 | 65.9 |
| 기업 목록 (등급·시장 필터) | 19.7 | 32.0 | 40.4 | 47.5 |
| 기업 목록 (이름 검색) | 16.1 | 28.4 | 34.7 | 55.7 |
| 기업 목록 (담당 기업) | 16.9 | 26.4 | 36.6 | 49.4 |
| 기업 목록 (뒤쪽 페이지) | 20.1 | 33.7 | 43.5 | 47.5 |
| 기업 상세 | 32.9 | 45.5 | 53.2 | 59.6 |
| 기업 추이 (12개월) | 21.3 | 32.5 | 38.3 | 42.3 |
| 기업 추이 (84개월, 최대) | 37.7 | 59.2 | 65.4 | 80.7 |
| 대시보드 | 24.8 | 38.8 | 50.9 | 57.9 |
| 알림 목록 | 22.9 | 33.9 | 39.0 | 43.5 |
| 안 읽은 알림 수 | 13.6 | 23.6 | 34.5 | 35.8 |
| **데이터 기준일** | **123.5** | **148.6** | **171.6** | **212.6** |
| 검수 대기 목록 (관리자) | 15.5 | 24.1 | 29.8 | 34.6 |
| **배치 Job 현황 (관리자)** | **988.8** | **1131.4** | **1218.9** | **1254.5** |

### 4-2. 20명이 동시에 (동시 20, 시나리오당 1,000건)

| API | p50 (ms) | p95 (ms) | p99 (ms) | 처리량 (건/초) |
|---|---:|---:|---:|---:|
| 기업 목록 (기본: 점수순) | 92.2 | 146.9 | 177.6 | 206 |
| 기업 목록 (등급·시장 필터) | 69.0 | 111.2 | 137.7 | 273 |
| 기업 목록 (이름 검색) | 57.3 | 107.0 | 135.6 | 311 |
| 기업 목록 (담당 기업) | 58.8 | 101.8 | 150.2 | 314 |
| 기업 목록 (뒤쪽 페이지) | 92.2 | 138.5 | 166.1 | 209 |
| 기업 상세 | 118.7 | 173.8 | 209.6 | 163 |
| 기업 추이 (12개월) | 62.5 | 91.6 | 104.4 | 307 |
| 기업 추이 (84개월, 최대) | 135.6 | 189.7 | 216.6 | 142 |
| 대시보드 | 92.5 | 139.3 | 162.8 | 208 |
| 알림 목록 | 81.4 | 115.1 | 127.6 | 239 |
| 안 읽은 알림 수 | 40.3 | 60.4 | 113.6 | 465 |
| **데이터 기준일** | **831.7** | **1194.8** | **1374.1** | **24** |
| 검수 대기 목록 (관리자) | 64.9 | 102.3 | 122.5 | 294 |
| **배치 Job 현황 (관리자)** | **7440.1** | **8016.6** | **8421.1** | **3** |

### 4-3. 주요 쿼리 실행 계획 (`EXPLAIN ANALYZE`)

| 쿼리 | 읽는 방식 | 실행 시간 |
|---|---|---:|
| 기업 목록 건수·목록 | `company` 전체(2,749행)에서 대상만 거른 뒤 요약 테이블·담당 기업을 PK로 조인 | 2~8ms |
| 기업 추이 주가 (84개월) | `stock_price_daily` PK 범위 (기업 1곳, 1,719행) | 0.9ms |
| 대시보드 위험 이벤트 | `risk_event` 전체(6,545행) 스캔 후 최근 3일 거름 | 7.7ms |
| 검수 대기 목록 | `risk_event` 전체 스캔 후 `NEEDS_REVIEW`만 정렬 | 2.1ms |
| 알림 목록 | `idx_member_unread`로 회원의 알림 2,000행 → 정렬 | 4.9ms |
| **주가 최신일** `MAX(trade_date)` | **`stock_price_daily` PK 전체 스캔 (488,538행)** | **121ms** |
| **Job별 마지막 실행** (상관 서브쿼리) | **바깥 3,650행마다 같은 Job 730행을 다시 읽음 (약 267만 행)** | **963ms** |

## 5. 개선 제안

### 5-1. 주가 최신일 인덱스 (신훈교 담당: `pipeline.freshness`, 경계 테이블)

`DataFreshnessService.current()`의 `SELECT MAX(trade_date) FROM stock_price_daily`는 PK가 `(corp_code, trade_date)`라
`trade_date`만으로는 인덱스를 쓸 수 없어 테이블 전체를 읽는다. 주가는 매일 249행씩 늘어나므로 계속 느려진다.
이 API는 로그인한 모든 화면이 5분마다 부르고, 배치 모니터링 화면도 안에서 부른다.

```sql
-- 새 마이그레이션 (예: V2026120xxxxx__add_stock_price_trade_date_index.sql)
CREATE INDEX idx_trade_date ON stock_price_daily (trade_date);
```

측정 DB에 이 인덱스를 넣고 다시 잰 결과: 쿼리 121ms → 0.0004ms, API p50 124ms → 32ms, 동시 20명 p50 832ms → 162ms.
(인덱스 크기는 49만 행 기준 9.5MB. 주가 적재 때 쓰기 비용이 조금 늘어난다)

### 5-2. Job별 마지막 실행 쿼리 (신훈교 담당: `admin.batch.BatchMonitorService`)

```sql
-- 지금: 바깥 행마다 서브쿼리를 다시 실행
SELECT ... FROM batch_job_log l
WHERE l.id = (SELECT MAX(id) FROM batch_job_log WHERE job_name = l.job_name)

-- 제안: Job별 MAX(id)를 한 번만 구해 조인 (DataFreshnessService의 보류 판정 쿼리와 같은 방식)
SELECT ... FROM batch_job_log l
JOIN (SELECT job_name, MAX(id) AS id FROM batch_job_log GROUP BY job_name) last ON last.id = l.id
```

측정 DB에서 963ms → 1.3ms. 실행 기록은 Job 5개가 매일 쌓이므로(백필·재실행이 있으면 더) 지금 방식은 1년 뒤 약 250ms, 2년 뒤 약 1초가 된다.

### 5-3. 지금은 괜찮지만 데이터가 늘면 볼 곳 (이승엽)

- 대시보드 위험 이벤트·검수 대기 목록은 `risk_event`를 전부 읽는다. 이벤트는 1년에 약 800건씩 늘어 몇 년 안에는 문제없다.
  대상 기업이 크게 늘면 `(status, disclosed_date)` 인덱스를 추가한다.
- 알림 목록은 회원의 알림을 모두 읽고 정렬한다. 회원 한 명에게 알림이 수만 건 쌓이면 `(member_id, created_at, id)` 인덱스를 추가한다.

## 6. 다시 재는 방법

```bash
# 1. 측정 DB 만들기 (한 번만)
docker exec riskradar-mysql mysql -uroot -proot -e "CREATE DATABASE IF NOT EXISTS riskradar_perf; GRANT ALL ON riskradar_perf.* TO 'riskradar'@'%';"

# 2. 측정 DB로 서버 실행 (Flyway가 테이블을 만든다. 로컬 seed는 넣지 않는다)
cd backend
DB_NAME=riskradar_perf SERVER_PORT=8090 SPRING_FLYWAY_LOCATIONS=classpath:db/migration LOGGING_LEVEL_COM_RISKRADAR=info ./gradlew bootRun

# 3. 합성 데이터 넣기 (약 1분, 다시 넣으면 기존 데이터를 지우고 새로 만든다)
docker exec -i riskradar-mysql mysql -uroot -proot riskradar_perf < perf/perf_seed.sql

# 4. 측정
node perf/load.mjs http://localhost:8090 1 200      # 한 명씩
node perf/load.mjs http://localhost:8090 20 1000    # 20명 동시
ONLY=기준일 node perf/load.mjs http://localhost:8090 1 200   # 일부 API만
```

## 7. 한계

- DB·서버·부하 도구가 한 PC에 있어 서로 CPU를 나눠 쓴다. 공용 서버(dev)에서 재면 숫자가 달라진다.
- 합성 데이터라 실제 분포(기업별 공시 수 편차, 이벤트가 몰리는 날)와 다르다. 행 수와 기간은 실제 규모에 맞췄다.
- 배치 Job 실행 시간(수집·점수 계산)은 재지 않았다. 신훈교 배치 안정화 테스트에서 본다.
- 브라우저 화면 그리기 시간은 재지 않았다.
