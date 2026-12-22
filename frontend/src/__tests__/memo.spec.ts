import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { memoApi } from '@/api/memo'
import type { CompanyMemo } from '@/api/types'
import MemoSection from '@/components/MemoSection.vue'

function memo(id: number, content: string, edited = false): CompanyMemo {
  return {
    id,
    corpCode: '00126380',
    content,
    createdAt: '2026-12-09T10:00:00+09:00',
    updatedAt: edited ? '2026-12-09T11:30:00+09:00' : '2026-12-09T10:00:00+09:00',
  }
}

function page(content: CompanyMemo[], totalElements = content.length) {
  return { content, page: 0, size: 20, totalElements }
}

describe('내 메모', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
  })

  it('목록을 보여 주고 수정한 메모에 표시를 단다', async () => {
    vi.spyOn(memoApi, 'list').mockResolvedValue(
      page([memo(2, '두 번째', true), memo(1, '첫 번째')]),
    )

    const wrapper = mount(MemoSection, { props: { corpCode: '00126380' } })
    await flushPromises()

    const items = wrapper.findAll('.memos li')
    expect(items.map((li) => li.find('.content').text())).toEqual(['두 번째', '첫 번째'])
    expect(items[0]!.text()).toContain('수정됨 2026-12-09 11:30')
    expect(items[1]!.text()).not.toContain('수정됨')
  })

  it('빈 내용은 저장할 수 없고, 저장한 메모는 맨 위에 붙는다', async () => {
    vi.spyOn(memoApi, 'list').mockResolvedValue(page([memo(1, '기존')]))
    const create = vi.spyOn(memoApi, 'create').mockResolvedValue(memo(3, '새 메모'))

    const wrapper = mount(MemoSection, { props: { corpCode: '00126380' } })
    await flushPromises()
    const save = wrapper.find('form.write button[type="submit"]')

    await wrapper.find('#memo-new').setValue('   ')
    expect(save.attributes('disabled')).toBeDefined()

    await wrapper.find('#memo-new').setValue('새 메모')
    await wrapper.find('form.write').trigger('submit')
    await flushPromises()

    expect(create).toHaveBeenCalledWith('00126380', '새 메모')
    expect(wrapper.findAll('.memos .content').map((p) => p.text())).toEqual(['새 메모', '기존'])
    expect((wrapper.find('#memo-new').element as HTMLTextAreaElement).value).toBe('')
  })

  it('삭제는 확인을 받은 뒤에만 한다', async () => {
    vi.spyOn(memoApi, 'list').mockResolvedValue(page([memo(1, '지울 메모')]))
    const remove = vi.spyOn(memoApi, 'remove').mockResolvedValue(undefined)
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)

    const wrapper = mount(MemoSection, { props: { corpCode: '00126380' } })
    await flushPromises()
    const button = () => wrapper.find('.link.danger')

    await button().trigger('click')
    expect(remove).not.toHaveBeenCalled()

    await button().trigger('click')
    await flushPromises()
    expect(confirm).toHaveBeenCalledTimes(2)
    expect(remove).toHaveBeenCalledWith(1)
    expect(wrapper.text()).toContain('아직 적은 메모가 없어요.')
  })

  it('더 보기는 이 화면에서 새로 쓴 메모와 겹치는 항목을 빼고 붙인다', async () => {
    const first = Array.from({ length: 20 }, (_, i) => memo(40 - i, `메모 ${40 - i}`))
    vi.spyOn(memoApi, 'list')
      .mockResolvedValueOnce(page(first, 25))
      // 새 메모가 하나 생겨 다음 쪽 첫 항목이 이미 받은 메모(21)와 겹친다
      .mockResolvedValueOnce(page([memo(21, '메모 21'), memo(20, '메모 20')], 26))
    vi.spyOn(memoApi, 'create').mockResolvedValue(memo(41, '메모 41'))

    const wrapper = mount(MemoSection, { props: { corpCode: '00126380' } })
    await flushPromises()
    await wrapper.find('#memo-new').setValue('메모 41')
    await wrapper.find('form.write').trigger('submit')
    await flushPromises()
    await wrapper.find('.more').trigger('click')
    await flushPromises()

    const ids = wrapper.findAll('.memos .content').map((p) => p.text())
    expect(ids).toHaveLength(22)
    expect(new Set(ids).size).toBe(22)
    expect(ids[ids.length - 1]).toBe('메모 20')
  })
})
