// 백엔드 공통 응답 (common/response) 과 회원·인증 DTO (auth/web/AuthDtos) 를 옮긴 타입.
// 백엔드 DTO를 바꾸면 여기도 같이 고친다.

export interface ApiError {
  /** ErrorCode 이름 (예: UNAUTHORIZED, ONBOARDING_REQUIRED) */
  code: string
  message: string
}

export interface ApiResponse<T> {
  success: boolean
  data: T | null
  error: ApiError | null
}

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
}

export type MemberRole = 'USER' | 'ADMIN'
export type MemberStatus = 'PENDING' | 'ACTIVE' | 'WITHDRAWN'

/** common/code/IndustryGroup */
export const INDUSTRY_GROUPS = [
  'SEMICONDUCTOR_ELECTRONICS',
  'AUTO_PARTS',
  'CHEMICAL_MATERIAL',
  'BIO_PHARMA',
  'STEEL_METAL',
  'MACHINERY',
  'CONSTRUCTION',
  'FOOD_BEVERAGE',
  'CONSUMER_RETAIL',
  'IT_SOFTWARE',
  'MEDIA_ENTERTAINMENT',
  'TRANSPORT_LOGISTICS',
  'ENERGY_UTILITY',
  'HOLDING',
  'ETC',
] as const
export type IndustryGroup = (typeof INDUSTRY_GROUPS)[number]

/** common/code/RiskGrade (좋은 순서. 순서를 바꾸지 않는다) */
export const RISK_GRADES = ['NORMAL', 'WATCH', 'CAUTION', 'DANGER'] as const
export type RiskGrade = (typeof RISK_GRADES)[number]

export interface Member {
  id: number
  nickname: string | null
  department: string | null
  role: MemberRole
  status: MemberStatus
  industryGroups: IndustryGroup[]
}

export interface TokenResponse {
  accessToken: string
  tokenType: 'Bearer'
  /** Access 토큰 유효 시간(초) */
  expiresIn: number
  member: Member
}

export interface OnboardingRequest {
  department: string
  industryGroups: IndustryGroup[]
  privacyAgreed: boolean
}

export interface ProfileRequest {
  department: string
  industryGroups: IndustryGroup[]
}
