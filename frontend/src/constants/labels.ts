// 공통 코드의 화면 표시명. 백엔드는 코드 이름만 보내고 표시명은 프런트엔드가 관리한다 (IndustryGroup 주석).
import type {
  AuditOpinion,
  CapitalImpairment,
  CompanySort,
  EventType,
  IndustryGroup,
  Market,
  MemberRole,
  RiskGrade,
  Severity,
} from '@/api/types'

export const INDUSTRY_GROUP_LABELS: Record<IndustryGroup, string> = {
  SEMICONDUCTOR_ELECTRONICS: '반도체·전자',
  AUTO_PARTS: '자동차·부품',
  CHEMICAL_MATERIAL: '화학·소재',
  BIO_PHARMA: '바이오·제약',
  STEEL_METAL: '철강·금속',
  MACHINERY: '기계',
  CONSTRUCTION: '건설',
  FOOD_BEVERAGE: '음식료',
  CONSUMER_RETAIL: '소비재·유통',
  IT_SOFTWARE: 'IT·소프트웨어',
  MEDIA_ENTERTAINMENT: '미디어·엔터테인먼트',
  TRANSPORT_LOGISTICS: '운송·물류',
  ENERGY_UTILITY: '에너지·유틸리티',
  HOLDING: '지주회사',
  ETC: '기타',
}

export const RISK_GRADE_LABELS: Record<RiskGrade, string> = {
  NORMAL: '정상',
  WATCH: '관심',
  CAUTION: '주의',
  DANGER: '위험',
}

export const MEMBER_ROLE_LABELS: Record<MemberRole, string> = {
  USER: '여신 담당자',
  ADMIN: '관리자',
}

export const MARKET_LABELS: Record<Market, string> = {
  KOSPI: '코스피',
  KOSDAQ: '코스닥',
}

export const COMPANY_SORT_LABELS: Record<CompanySort, string> = {
  SCORE: '리스크 점수순',
  GRADE_CHANGE: '등급 변동일순',
  NAME: '기업명순',
}

export const EVENT_TYPE_LABELS: Record<EventType, string> = {
  REHABILITATION: '회생·파산',
  DEFAULT_ON_DEBT: '부도·채무 불이행',
  DELISTING_CAUSE: '상장폐지 사유 발생',
  AUDIT_RUMOR: '감사의견 비적정설',
  LISTING_REVIEW: '상장적격성 실질심사',
  MANAGED_STOCK: '관리종목 지정',
  CAPITAL_IMPAIRMENT_DISCLOSURE: '자본잠식 공시',
  EMBEZZLEMENT: '횡령·배임',
  TRADING_HALT: '매매거래 정지',
  MAJOR_SHAREHOLDER_CHANGE: '최대주주 변경',
  CAPITAL_INCREASE: '유상증자 결정',
  CONVERTIBLE_BOND: '전환사채 등 발행',
  LAWSUIT: '소송 제기',
  MANAGED_WARNING: '관리종목 지정 우려',
  UNFAITHFUL_DISCLOSURE: '불성실공시법인 지정',
}

export const SEVERITY_LABELS: Record<Severity, string> = {
  CRITICAL: '심각',
  HIGH: '높음',
  MEDIUM: '보통',
  LOW: '낮음',
}

export const AUDIT_OPINION_LABELS: Record<AuditOpinion, string> = {
  CLEAN: '적정',
  QUALIFIED: '한정',
  ADVERSE: '부적정',
  DISCLAIMER: '의견거절',
}

export const CAPITAL_IMPAIRMENT_LABELS: Record<CapitalImpairment, string> = {
  NONE: '없음',
  PARTIAL: '부분 잠식',
  FULL: '완전 잠식',
}
