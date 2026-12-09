# 로컬 전용 샘플 seed

- 합의서 14-1의 필수 케이스를 `R__seed_*.sql` 반복 마이그레이션으로 추가한다.
- `local` 프로필에서만 `spring.flyway.locations`에 포함된다 (`dev`·`test`에는 없음).
- 날짜는 `CURDATE()` 기준 상대 날짜로 쓴다. 날짜를 오늘로 다시 맞추려면 로컬 DB를 초기화한다 (`docker compose down -v`).
