import { describe, expect, it } from 'vitest'

import { fromRouteQuery, PAGE_SIZE, toRouteQuery } from '@/views/companyListQuery'

describe('기업 목록 조건 ↔ 주소창 쿼리', () => {
  it('처음 들어오면(쿼리 없음) 담당 업종으로 시작한다', () => {
    expect(fromRouteQuery({}, ['BIO_PHARMA', 'CONSTRUCTION'])).toEqual({
      industryGroup: ['BIO_PHARMA', 'CONSTRUCTION'],
      grade: [],
      market: [],
      mine: false,
      keyword: '',
      sort: 'SCORE',
      page: 0,
      size: PAGE_SIZE,
    })
  })

  it('업종을 모두 끈 상태는 쿼리에 sort가 남아 담당 업종으로 되돌아가지 않는다', () => {
    const query = toRouteQuery({ ...fromRouteQuery({}, ['BIO_PHARMA']), industryGroup: [] })

    expect(query).toEqual({ sort: 'SCORE' })
    expect(fromRouteQuery({ sort: 'SCORE' }, ['BIO_PHARMA']).industryGroup).toEqual([])
  })

  it('왕복해도 조건이 같다', () => {
    const state = {
      industryGroup: ['HOLDING' as const],
      grade: ['DANGER' as const, 'CAUTION' as const],
      market: ['KOSDAQ' as const],
      mine: true,
      keyword: '삼성',
      sort: 'GRADE_CHANGE' as const,
      page: 3,
      size: PAGE_SIZE,
    }
    const raw = toRouteQuery(state) as Record<string, string | string[]>

    expect(fromRouteQuery(raw, [])).toEqual(state)
  })

  it('모르는 값·잘못된 페이지·중복은 버린다', () => {
    const state = fromRouteQuery(
      { grade: ['DANGER', 'BAD', 'DANGER'], market: 'NYSE', sort: 'PRICE', page: '-1' },
      [],
    )

    expect(state.grade).toEqual(['DANGER'])
    expect(state.market).toEqual([])
    expect(state.sort).toBe('SCORE')
    expect(state.page).toBe(0)
  })
})
