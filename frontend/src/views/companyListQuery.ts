import type { LocationQuery, LocationQueryRaw } from 'vue-router'

import {
  COMPANY_SORTS,
  INDUSTRY_GROUPS,
  MARKETS,
  RISK_GRADES,
  type CompanyListQuery,
  type IndustryGroup,
} from '@/api/types'

export const PAGE_SIZE = 20

/**
 * 기업 목록 조건 ↔ 주소창 쿼리. 상세 화면에 갔다가 뒤로 와도 조건이 남도록 쿼리에 둔다.
 * - 쿼리가 하나도 없으면(처음 들어옴) 업종은 회원의 담당 업종으로 시작한다 (합의서 7-1 "기본 필터")
 * - 그래서 쿼리를 쓸 때는 sort를 항상 넣어, 업종을 모두 끈 상태와 처음 들어온 상태를 구분한다
 * - 모르는 값은 버린다 (손으로 고친 주소, 코드 변경)
 */
export function fromRouteQuery(
  query: LocationQuery,
  memberIndustries: IndustryGroup[],
): CompanyListQuery {
  const first = Object.keys(query).length === 0
  const page = Number(single(query.page))
  return {
    industryGroup: first ? [...memberIndustries] : pick(query.industryGroup, INDUSTRY_GROUPS),
    grade: pick(query.grade, RISK_GRADES),
    market: pick(query.market, MARKETS),
    mine: single(query.mine) === 'true',
    keyword: single(query.keyword) ?? '',
    sort: pick(query.sort, COMPANY_SORTS)[0] ?? 'SCORE',
    page: Number.isInteger(page) && page > 0 ? page : 0,
    size: PAGE_SIZE,
  }
}

export function toRouteQuery(state: CompanyListQuery): LocationQueryRaw {
  const keyword = state.keyword.trim()
  return {
    sort: state.sort,
    industryGroup: state.industryGroup.length ? state.industryGroup : undefined,
    grade: state.grade.length ? state.grade : undefined,
    market: state.market.length ? state.market : undefined,
    mine: state.mine ? 'true' : undefined,
    keyword: keyword || undefined,
    page: state.page > 0 ? String(state.page) : undefined,
  }
}

type QueryValue = LocationQuery[string] | undefined

function values(value: QueryValue): string[] {
  if (value == null) {
    return []
  }
  return (Array.isArray(value) ? value : [value]).filter((v): v is string => v != null)
}

function single(value: QueryValue): string | undefined {
  return values(value)[0]
}

function pick<T extends string>(value: QueryValue, allowed: readonly T[]): T[] {
  const found = values(value).filter((v): v is T => (allowed as readonly string[]).includes(v))
  return [...new Set(found)]
}
