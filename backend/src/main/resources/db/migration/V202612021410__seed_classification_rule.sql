-- =====================================================================
-- 초기 분류 규칙 (합의서 3장 EventType, 4-2)
--   작성: 이승엽
--   - 대상 기업 249곳의 2019-01 ~ 2026-12 실제 공시 제목 약 9만 건에 돌려 보고 정했다
--   - 키워드는 공백·가운뎃점을 지운 형태 (EventClassifier가 제목도 같은 방식으로 정리한다)
--   - priority: 상장폐지 100 > 회생·파산 95 > 부도 90 > 실질심사 80 > 관리종목 75 > 감사의견 70 > 자본잠식 69
--               > 횡령·배임 65 > 불성실공시 60 > 관리종목 우려 50 > 매매거래정지 40 > 소송 34 > 최대주주 33
--               > 사채 32 > 유상증자 31
--   - 회사 공시의 "철회" 제목은 규칙보다 먼저 철회로 처리한다 (4-3). 원 공시명에 이 규칙을 다시 돌려 유형을 얻는다
--   - 이후 변경은 관리자 화면(F214) 또는 새 마이그레이션으로. 이 파일은 수정하지 않는다
-- =====================================================================

INSERT INTO classification_rule
    (name, include_keywords, exclude_keywords, filer_condition, event_type, severity, priority, created_at, updated_at)
VALUES
    ('상장폐지 사유 발생', '["상장폐지사유발생"]', '["해소", "미진행"]', 'EXCHANGE', 'DELISTING_CAUSE', 'CRITICAL', 100, NOW(), NOW()),
    ('상장폐지 결정', '["상장폐지결정"]', '["효력정지", "가처분", "이전상장"]', 'EXCHANGE', 'DELISTING_CAUSE', 'CRITICAL', 100, NOW(), NOW()),
    ('정리매매 개시', '["정리매매개시"]', NULL, 'EXCHANGE', 'DELISTING_CAUSE', 'CRITICAL', 100, NOW(), NOW()),
    ('상장폐지 기준 해당', '["상장폐지기준해당"]', NULL, 'EXCHANGE', 'DELISTING_CAUSE', 'CRITICAL', 100, NOW(), NOW()),

    ('회생절차 개시 신청·결정', '["회생절차개시"]', '["기각", "취하", "종결", "보류", "항고", "해소", "취소", "종속회사", "자회사", "피보증", "출자법인", "답변", "M&A", "정지해제"]', 'ANY', 'REHABILITATION', 'CRITICAL', 95, NOW(), NOW()),
    ('회생절차 폐지', '["회생절차폐지"]', '["종속회사", "자회사", "피보증", "출자법인"]', 'COMPANY', 'REHABILITATION', 'CRITICAL', 95, NOW(), NOW()),
    ('파산 신청', '["파산신청"]', '["기각", "취하", "해소", "항고", "파산신청설", "종속회사", "자회사", "피보증", "출자법인", "답변"]', 'ANY', 'REHABILITATION', 'CRITICAL', 95, NOW(), NOW()),
    ('파산 선고', '["파산선고"]', '["종속회사", "자회사", "피보증", "출자법인"]', 'ANY', 'REHABILITATION', 'CRITICAL', 95, NOW(), NOW()),

    ('부도 발생', '["부도발생"]', '["종속회사", "자회사", "피보증", "출자법인", "부도설", "계약상대방"]', 'COMPANY', 'DEFAULT_ON_DEBT', 'CRITICAL', 90, NOW(), NOW()),
    ('사채 원리금 미지급', '["원리금미지급"]', '["종속회사", "자회사"]', 'COMPANY', 'DEFAULT_ON_DEBT', 'CRITICAL', 90, NOW(), NOW()),
    ('기한의 이익 상실', '["기한의이익상실"]', '["종속회사", "자회사"]', 'COMPANY', 'DEFAULT_ON_DEBT', 'CRITICAL', 90, NOW(), NOW()),
    ('은행 거래 정지', '["거래정지"]', '["매매거래정지", "해제"]', 'COMPANY', 'DEFAULT_ON_DEBT', 'CRITICAL', 89, NOW(), NOW()),

    ('상장적격성 실질심사 대상 결정', '["실질심사대상결정"]', '["제외", "기한"]', 'EXCHANGE', 'LISTING_REVIEW', 'HIGH', 80, NOW(), NOW()),
    ('상장적격성 실질심사 사유 발생', '["실질심사사유발생"]', '["미진행"]', 'EXCHANGE', 'LISTING_REVIEW', 'HIGH', 80, NOW(), NOW()),
    ('상장적격성 실질심사 대상(사유 발생)', '["실질심사대상(사유발생)"]', NULL, 'EXCHANGE', 'LISTING_REVIEW', 'HIGH', 80, NOW(), NOW()),
    ('상장적격성 실질심사 사유 추가', '["실질심사사유추가"]', '["미진행", "우려"]', 'EXCHANGE', 'LISTING_REVIEW', 'HIGH', 80, NOW(), NOW()),

    ('관리종목 지정', '["관리종목지정"]', '["우려", "해제", "사유추가", "미진행", "내부결산"]', 'EXCHANGE', 'MANAGED_STOCK', 'HIGH', 75, NOW(), NOW()),
    ('투자유의 안내 (관리종목)', '["투자유의안내"]', '["상장폐지"]', 'EXCHANGE', 'MANAGED_STOCK', 'HIGH', 75, NOW(), NOW()),
    ('내부결산 관리종목·상장폐지 사유 발생', '["내부결산시점"]', '["종속회사", "자회사"]', 'COMPANY', 'MANAGED_STOCK', 'HIGH', 75, NOW(), NOW()),

    ('감사의견 조회공시 요구', '["조회공시요구", "감사의견"]', '["답변"]', 'EXCHANGE', 'AUDIT_RUMOR', 'HIGH', 70, NOW(), NOW()),

    ('자본잠식 사실 발생', '["자본잠식"]', '["종속회사", "자회사", "해소"]', 'COMPANY', 'CAPITAL_IMPAIRMENT_DISCLOSURE', 'HIGH', 69, NOW(), NOW()),

    ('횡령', '["횡령"]', '["진행사항", "답변", "종속회사", "자회사", "기간변경"]', 'ANY', 'EMBEZZLEMENT', 'HIGH', 65, NOW(), NOW()),
    ('배임', '["배임"]', '["횡령", "진행사항", "답변", "종속회사", "자회사", "기간변경"]', 'ANY', 'EMBEZZLEMENT', 'HIGH', 65, NOW(), NOW()),

    ('불성실공시법인 지정', '["불성실공시법인지정"]', '["예고", "미지정"]', 'EXCHANGE', 'UNFAITHFUL_DISCLOSURE', 'MEDIUM', 60, NOW(), NOW()),
    ('불성실공시법인 지정예고', '["불성실공시법인지정예고"]', '["미지정"]', 'EXCHANGE', 'UNFAITHFUL_DISCLOSURE', 'LOW', 60, NOW(), NOW()),

    ('관리종목 지정 우려', '["관리종목", "우려"]', NULL, 'EXCHANGE', 'MANAGED_WARNING', 'LOW', 50, NOW(), NOW()),

    ('매매거래정지 (투자자 보호)', '["매매거래정지", "투자자보호"]', '["해제", "기간변경"]', 'EXCHANGE', 'TRADING_HALT', 'MEDIUM', 40, NOW(), NOW()),
    ('매매거래정지 (풍문·보도)', '["매매거래정지", "풍문"]', '["해제", "기간변경"]', 'EXCHANGE', 'TRADING_HALT', 'MEDIUM', 40, NOW(), NOW()),

    ('소송 등의 제기', '["소송등의제기"]', '["판결", "미만", "종속회사", "자회사"]', 'COMPANY', 'LAWSUIT', 'MEDIUM', 34, NOW(), NOW()),

    ('최대주주 변경', '["최대주주변경"]', '["소유주식변동신고서", "담보", "해제", "취소"]', 'COMPANY', 'MAJOR_SHAREHOLDER_CHANGE', 'MEDIUM', 33, NOW(), NOW()),

    ('사채권 발행 결정 (전환·신주인수권부·교환)', '["사채권발행결정"]', '["종속회사", "자회사"]', 'COMPANY', 'CONVERTIBLE_BOND', 'MEDIUM', 32, NOW(), NOW()),
    ('전환사채 발행 결정', '["전환사채발행결정"]', '["종속회사", "자회사"]', 'COMPANY', 'CONVERTIBLE_BOND', 'MEDIUM', 32, NOW(), NOW()),
    ('CB 발행 결정', '["CB발행결정"]', '["종속회사", "자회사"]', 'COMPANY', 'CONVERTIBLE_BOND', 'MEDIUM', 32, NOW(), NOW()),

    ('유상증자 결정', '["유상증자", "결정"]', '["가액", "종속회사", "자회사", "결과", "무상증자", "판결", "가처분"]', 'COMPANY', 'CAPITAL_INCREASE', 'MEDIUM', 31, NOW(), NOW());
