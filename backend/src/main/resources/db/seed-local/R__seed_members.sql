-- =====================================================================
-- 로컬 전용 회원 seed (합의서 14-1, docs/service-design.md 2-4)
--   작성: 이승엽
--   - 카카오 없이 POST /api/auth/dev-login {"memberId": n} 으로 로그인할 때 쓴다
--   - id 1~4는 seed 전용. 카카오로 실제 로그인한 회원은 5번부터 생긴다
--   - kakao_id는 실제 회원번호와 겹치지 않게 900000001부터 쓴다
--   - 담당 기업(member_portfolio)·알림(notification) seed는 해당 테이블을 만들 때 추가한다
-- =====================================================================

-- 다시 실행돼도 깨지지 않게 seed 대상만 지우고 넣는다 (member_industry·refresh_token은 FK CASCADE)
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
