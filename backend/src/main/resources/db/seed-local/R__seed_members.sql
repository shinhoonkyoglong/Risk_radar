-- =====================================================================
-- 로컬 전용 회원 seed (합의서 14-1, docs/service-design.md 2-4)
--   작성: 이승엽
--   - 카카오 없이 POST /api/auth/dev-login {"memberId": n} 으로 로그인할 때 쓴다
--   - id 1~4는 seed 전용. 카카오로 실제 로그인한 회원은 5번부터 생긴다
--   - kakao_id는 실제 회원번호와 겹치지 않게 900000001부터 쓴다
--   - 담당 기업·알림은 경계 테이블 seed(R__seed_boundary_tables, 이름순으로 먼저 실행)에서 골라 넣는다
-- =====================================================================

-- 다시 실행돼도 깨지지 않게 seed 대상만 지우고 넣는다 (담당 업종·담당 기업·알림·토큰은 FK CASCADE)
DELETE FROM member WHERE id IN (1, 2, 3, 4);

INSERT INTO member (id, kakao_id, nickname, department, role, status, privacy_agreed_at, created_at, updated_at)
VALUES
    (1, 900000001, '관리자', '리스크관리부', 'ADMIN', 'ACTIVE', NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY),
    (2, 900000002, '김여신', '기업여신1부', 'USER', 'ACTIVE', NOW() - INTERVAL 20 DAY, NOW() - INTERVAL 20 DAY, NOW() - INTERVAL 20 DAY),
    (3, 900000003, '이심사', '기업여신2부', 'USER', 'ACTIVE', NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 10 DAY),
    -- 카카오 가입만 하고 추가 정보를 입력하지 않은 회원 (추가 정보 입력 화면 확인용)
    (4, 900000004, '신입사원', NULL, 'USER', 'PENDING', NULL, NOW() - INTERVAL 1 DAY, NOW() - INTERVAL 1 DAY);

INSERT INTO member_industry (member_id, industry_group)
VALUES
    (1, 'SEMICONDUCTOR_ELECTRONICS'),
    (2, 'SEMICONDUCTOR_ELECTRONICS'),
    (2, 'AUTO_PARTS'),
    (2, 'CONSTRUCTION'),
    (3, 'BIO_PHARMA');

-- 김여신: 점수 높은 대상 기업 8곳 담당. 이심사: 담당 기업 없음 (빈 화면 확인용)
INSERT INTO member_portfolio (member_id, corp_code, created_at)
SELECT 2, l.corp_code, NOW() - INTERVAL 20 DAY
FROM company_risk_latest l JOIN company c ON c.corp_code = l.corp_code AND c.is_target
ORDER BY l.total_score DESC, l.corp_code LIMIT 8;

-- 담당 기업의 등급 하락과 CRITICAL 이벤트. 3일 넘은 알림은 읽은 것으로 둔다
INSERT INTO notification (member_id, type, corp_code, ref_key, title, read_at, created_at)
SELECT n.member_id, n.type, n.corp_code, n.ref_key, n.title,
       IF(n.at < NOW() - INTERVAL 3 DAY, n.at + INTERVAL 1 HOUR, NULL), n.at
FROM (
    SELECT p.member_id, 'GRADE_DOWN' AS type, r.corp_code, CAST(r.base_date AS CHAR) AS ref_key,
           CONCAT(c.corp_name, ' 등급 하락: ', ELT(FIELD(r.prev_grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER'), '정상', '관심', '주의', '위험'),
                  ' → ', ELT(FIELD(r.grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER'), '정상', '관심', '주의', '위험')) AS title,
           TIMESTAMP(r.base_date, '08:10:00') AS at
    FROM member_portfolio p
    JOIN company c ON c.corp_code = p.corp_code
    JOIN risk_score r ON r.corp_code = p.corp_code AND r.grade_changed
         AND FIELD(r.grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER') > FIELD(r.prev_grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER')
    WHERE p.member_id = 2
    UNION ALL
    SELECT p.member_id, 'RISK_EVENT', e.corp_code, e.rcept_no,
           CONCAT(c.corp_name, ' 위험 이벤트: ', CASE e.event_type WHEN 'REHABILITATION' THEN '회생·파산'
                  WHEN 'DEFAULT_ON_DEBT' THEN '부도·채무 불이행' ELSE '상장폐지 사유 발생' END),
           TIMESTAMP(e.disclosed_date, '18:06:00')
    FROM member_portfolio p
    JOIN company c ON c.corp_code = p.corp_code
    JOIN risk_event e ON e.corp_code = p.corp_code AND e.severity = 'CRITICAL' AND e.status = 'ACTIVE'
    WHERE p.member_id = 2
) n
ORDER BY n.at;
