import { describe, expect, it } from 'vitest'

import { parseKeywords } from '@/api/admin'

describe('분류 규칙 키워드 입력', () => {
  it('쉼표·줄바꿈으로 나누고 빈 값과 중복을 뺀다', () => {
    expect(parseKeywords(' 횡령배임, 혐의발생 ,\n횡령배임,, ')).toEqual(['횡령배임', '혐의발생'])
    expect(parseKeywords('')).toEqual([])
  })
})
