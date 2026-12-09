-- company.industry_group 길이 수정 (20 → 30)
--   IndustryGroup 값 중 SEMICONDUCTOR_ELECTRONICS가 25자라 VARCHAR(20)에 들어가지 않는다
--   (로컬 seed 적용 중 Data too long 오류로 발견). member_industry.industry_group(VARCHAR(30))과 맞춘다
ALTER TABLE company MODIFY industry_group VARCHAR(30) NULL;
