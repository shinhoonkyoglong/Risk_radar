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

/** api/notification/NotificationSetting. CRITICAL 이벤트는 항상 알리므로 설정이 없다 */
export interface NotificationSetting {
  gradeDownEnabled: boolean
  highEventEnabled: boolean
}

/** common/code/Market */
export const MARKETS = ['KOSPI', 'KOSDAQ'] as const
export type Market = (typeof MARKETS)[number]

/** common/code/ListingStatus */
export type ListingStatus = 'LISTED' | 'DELISTED'

/** api/company/CompanySort */
export const COMPANY_SORTS = ['SCORE', 'GRADE_CHANGE', 'NAME'] as const
export type CompanySort = (typeof COMPANY_SORTS)[number]

/** api/company/CompanySummary. 점수 계산 전이면 점수·등급 필드가 null */
export interface CompanySummary {
  corpCode: string
  stockCode: string
  corpName: string
  market: Market
  industryGroup: IndustryGroup | null
  industryName: string | null
  listingStatus: ListingStatus
  delistedDate: string | null
  /** 점수 기준일 (yyyy-MM-dd) */
  baseDate: string | null
  totalScore: number | null
  grade: RiskGrade | null
  lastGradeChangeDate: string | null
  /** 마지막 등급 변동 전 등급 */
  lastGradeChangeFrom: RiskGrade | null
  /** 내 담당 기업인지 */
  mine: boolean
}

/** GET /api/companies 조건. 배열이 비면 그 조건은 걸지 않는다 */
export interface CompanyListQuery {
  industryGroup: IndustryGroup[]
  grade: RiskGrade[]
  market: Market[]
  mine: boolean
  keyword: string
  sort: CompanySort
  page: number
  size: number
}

/** common/code/EventType */
export const EVENT_TYPES = [
  'REHABILITATION',
  'DEFAULT_ON_DEBT',
  'DELISTING_CAUSE',
  'AUDIT_RUMOR',
  'LISTING_REVIEW',
  'MANAGED_STOCK',
  'CAPITAL_IMPAIRMENT_DISCLOSURE',
  'EMBEZZLEMENT',
  'TRADING_HALT',
  'MAJOR_SHAREHOLDER_CHANGE',
  'CAPITAL_INCREASE',
  'CONVERTIBLE_BOND',
  'LAWSUIT',
  'MANAGED_WARNING',
  'UNFAITHFUL_DISCLOSURE',
] as const
export type EventType = (typeof EVENT_TYPES)[number]

/** common/code/Severity (높은 순서) */
export const SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'] as const
export type Severity = (typeof SEVERITIES)[number]
/** common/code/AuditOpinion */
export type AuditOpinion = 'CLEAN' | 'QUALIFIED' | 'ADVERSE' | 'DISCLAIMER'
/** common/code/CapitalImpairment */
export type CapitalImpairment = 'NONE' | 'PARTIAL' | 'FULL'

/** api/company/CompanyDetail.Reason. 문장은 views/companyDetail이 만든다 */
export interface ScoreReason {
  /** ReasonCode. 점수 엔진이 먼저 늘린 코드가 올 수 있어 문자열로 둔다 */
  reasonCode: string
  measuredValue: number | null
  thresholdValue: number | null
  baseScore: number
  decayFactor: number
  score: number
  /** false면 같은 위험 그룹의 더 큰 점수에 가려 총점에 반영되지 않음 */
  applied: boolean
  refRceptNo: string | null
  refKey: string | null
  eventDate: string | null
}

/** 분기 재무. 금액은 원, 비율·증감률은 %. 계산할 수 없으면 null */
export interface FinancialQuarter {
  fiscalYear: number
  quarter: number
  /** CFS 연결 / OFS 별도 */
  fsDiv: string
  totalAssets: number | null
  totalLiabilities: number | null
  totalEquity: number | null
  revenue: number | null
  operatingIncome: number | null
  netIncome: number | null
  debtRatio: number | null
  operatingMargin: number | null
  capitalImpairment: CapitalImpairment | null
  revenueYoy: number | null
  operatingIncomeYoy: number | null
}

export interface AuditOpinionItem {
  fiscalYear: number
  opinion: AuditOpinion
  rceptNo: string
  disclosedDate: string
}

export interface RiskEvent {
  rceptNo: string
  eventType: EventType
  severity: Severity
  eventDate: string
  disclosedDate: string
  status: 'ACTIVE' | 'WITHDRAWN'
  /** 철회된 날 */
  statusEffectiveDate: string | null
  title: string
}

/** GET /api/companies/{corpCode} */
export interface CompanyDetail {
  company: CompanySummary
  reasons: ScoreReason[]
  /** 최근 분기부터 */
  financials: FinancialQuarter[]
  auditOpinions: AuditOpinionItem[]
  /** 최근 사건부터 */
  events: RiskEvent[]
}

/** GET /api/companies/{corpCode}/trend. 날짜 오름차순 */
export interface CompanyTrend {
  from: string
  to: string
  scores: { date: string; score: number; grade: RiskGrade }[]
  prices: { date: string; closePrice: number }[]
}

/** api/notification/Notification */
export interface Notification {
  id: number
  type: 'GRADE_DOWN' | 'RISK_EVENT'
  corpCode: string
  title: string
  read: boolean
  createdAt: string
}

/** api/dashboard/Dashboard (F210) */
export interface Dashboard {
  portfolio: {
    /** 담당 기업 수 */
    total: number
    /** 네 등급이 모두 들어 있다 */
    grades: Record<RiskGrade, number>
    /** 점수 계산 전 */
    unscored: number
  }
  /** 최근 7일 등급 하락. 담당 기업 먼저, 최대 20개 */
  downgrades: CompanySummary[]
  /** 최근 3일 공시된 높음 이상 위험 이벤트. 담당 기업 먼저, 최대 20개 */
  riskEvents: DashboardRiskEvent[]
}

export interface DashboardRiskEvent {
  rceptNo: string
  corpCode: string
  corpName: string
  eventType: EventType
  severity: Severity
  eventDate: string
  disclosedDate: string
  /** 공시 제목 (원본 공시가 없으면 null) */
  title: string | null
  mine: boolean
}

/** GET /api/system/status (합의서 10장) */
export interface SystemStatus {
  scoreBaseDate: string | null
  dataBaseDate: {
    price: string | null
    /** 예: 2026Q3 */
    financial: string | null
  }
  /** Job 이름 → 마지막 성공 시각 */
  lastSuccessAt: Record<string, string>
  /** 지연되거나 품질 게이트로 보류된 데이터가 있음 */
  delayed: boolean
  /** 화면 안내 문구 (문제 없으면 null) */
  message: string | null
}

/** batch_job_log.status */
export const JOB_STATUSES = ['RUNNING', 'SUCCESS', 'FAILED', 'HELD'] as const
export type JobStatus = (typeof JOB_STATUSES)[number]

/** admin/batch/BatchOverview.JobRun: batch_job_log 한 행 */
export interface JobRun {
  id: number
  jobName: string
  status: JobStatus
  startedAt: string
  /** 실행 중이면 null */
  endedAt: string | null
  /** 실행 중이면 null */
  durationSeconds: number | null
  readCount: number
  writeCount: number
  failCount: number
  /** 결과 요약·실패 사유·품질 게이트 보류 사유 */
  message: string | null
}

/** admin/batch/BatchOverview.JobOverview */
export interface JobOverview {
  jobName: string
  /** 실행 주기 (정기 실행 없으면 null) */
  schedule: string | null
  running: boolean
  lastRun: JobRun | null
  lastSuccessAt: string | null
  /** 최근 failureWindowDays일 실패 횟수 */
  recentFailures: number
}

/** GET /api/admin/batch/jobs (F212) */
export interface BatchOverview {
  /** 정기 실행이 켜져 있는지 (dev 서버만) */
  schedulerEnabled: boolean
  failureWindowDays: number
  /** 정기 실행 Job 먼저 */
  jobs: JobOverview[]
  /** 데이터 신선도에서 지연·보류로 걸린 항목 */
  alerts: string[]
}

/** 기업 메모 (F215, docs/service-design.md 5-4). 작성한 회원만 본다 */
export interface CompanyMemo {
  id: number
  corpCode: string
  content: string
  createdAt: string
  /** createdAt과 다르면 수정된 메모 */
  updatedAt: string
}

/** 주간 리포트 (F216, docs/service-design.md 5-5) */
export interface ScoreAt {
  baseDate: string
  score: number
  grade: RiskGrade
}

export interface WeeklyReport {
  weekStart: string
  weekEnd: string
  /** 이번 주라 오늘까지만 본 리포트 */
  inProgress: boolean
  startBaseDate: string | null
  endBaseDate: string | null
  priceDate: string | null
  summary: {
    companies: number
    gradesBefore: Record<RiskGrade, number>
    unscoredBefore: number
    gradesAfter: Record<RiskGrade, number>
    unscoredAfter: number
    downgraded: number
    upgraded: number
    events: number
    memos: number
  }
  companies: {
    corpCode: string
    corpName: string
    stockCode: string
    listingStatus: ListingStatus
    before: ScoreAt | null
    after: ScoreAt | null
  }[]
  changes: WeeklyChange[]
  nearBoundary: {
    corpCode: string
    corpName: string
    score: number
    grade: RiskGrade
    nextGrade: RiskGrade
    gap: number
  }[]
  events: { corpCode: string; corpName: string; event: RiskEvent }[]
  financials: {
    corpCode: string
    corpName: string
    fiscalYear: number
    quarter: number
    disclosedDate: string
    rceptNo: string
    fsDiv: 'CFS' | 'OFS'
    debtRatio: number | null
    previousDebtRatio: number | null
    operatingMargin: number | null
    capitalImpairment: CapitalImpairment | null
  }[]
  auditOpinions: { corpCode: string; corpName: string; audit: AuditOpinionItem }[]
  prices: {
    corpCode: string
    corpName: string
    tradeDate: string
    closePrice: number
    weekChange: number | null
    threeMonthChange: number | null
  }[]
  memos: {
    id: number
    corpCode: string
    corpName: string
    content: string
    createdAt: string
    updatedAt: string
  }[]
}

export interface WeeklyChange {
  corpCode: string
  corpName: string
  stockCode: string
  listingStatus: ListingStatus
  /** 주 시작 전 점수가 없었으면 null */
  before: ScoreAt | null
  after: ScoreAt
  /** 총점에 반영된 점수가 달라진 근거. 새로 생긴 근거는 before가, 사라진 근거는 after가 null */
  reasons: {
    reasonCode: string
    before: ScoreReason | null
    after: ScoreReason | null
    delta: number
  }[]
  auditOpinions: AuditOpinionItem[]
}

/** AI 리스크 요약 (F217, docs/service-design.md 5-6) */
export interface AiSummary {
  corpCode: string
  /** 요약에 쓴 점수 기준일 */
  baseDate: string
  lines: string[]
  /** 요약에 넣은 이벤트·감사의견 공시 */
  evidence: AiSummaryEvidence[]
  model: string
  createdAt: string
}

export interface AiSummaryEvidence {
  rceptNo: string
  title: string
  disclosedDate: string | null
}

/** AI 챗봇 메시지. 대화는 서버에 이어 두지 않고 화면이 같이 보낸다 */
export interface ChatMessage {
  role: 'user' | 'assistant'
  content: string
}

export interface ChatAnswer {
  answer: string
  /** 답을 만들려고 조회한 데이터. corpCode가 있으면 기업 상세로 이동할 수 있다 */
  sources: ChatSource[]
  model: string
}

export interface ChatSource {
  label: string
  corpCode: string | null
}

/** 질문할 때 회원이 보고 있던 화면. 서버가 "이 기업"을 알아듣는 데 쓴다 */
export interface ChatScreen {
  /** 화면 이름 (라우트 제목) */
  page?: string
  /** 기업 상세 화면이면 그 기업 */
  corpCode?: string
}
