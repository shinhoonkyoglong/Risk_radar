// 공통 코드의 화면 표시명. 백엔드는 코드 이름만 보내고 표시명은 프런트엔드가 관리한다 (IndustryGroup 주석).
import type { CompanySort, IndustryGroup, Market, MemberRole, RiskGrade } from '@/api/types'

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
