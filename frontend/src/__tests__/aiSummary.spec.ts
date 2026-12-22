import { flushPromises, mount } from '@vue/test-utils'
import { AxiosError, AxiosHeaders } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { aiSummaryApi } from '@/api/aiSummary'
import type { AiSummary } from '@/api/types'
import AiSummarySection from '@/components/AiSummarySection.vue'

const SUMMARY: AiSummary = {
  corpCode: '00126380',
  baseDate: '2026-12-09',
  lines: ['유상증자 결정 공시로 20점이 반영됨', '부채비율 312.5%로 기준을 넘음'],
  evidence: [{ rceptNo: '20261102000001', title: '유상증자결정', disclosedDate: '2026-11-02' }],
  model: 'claude-opus-5-5',
  createdAt: '2026-12-10T09:30:00+09:00',
}

function apiError(status: number, code: string, message: string) {
  const headers = new AxiosHeaders()
  return new AxiosError('fail', 'ERR_BAD_RESPONSE', { headers }, null, {
    status,
    statusText: '',
    headers,
    config: { headers },
    data: { success: false, data: null, error: { code, message } },
  })
}

describe('AI 요약', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
  })

  it('저장된 요약이 있으면 버튼 없이 바로 보여 준다', async () => {
    vi.spyOn(aiSummaryApi, 'find').mockResolvedValue(SUMMARY)
    const create = vi.spyOn(aiSummaryApi, 'create')

    const wrapper = mount(AiSummarySection, {
      props: { corpCode: '00126380', baseDate: '2026-12-09' },
    })
    await flushPromises()

    expect(wrapper.findAll('.lines li').map((li) => li.text())).toEqual(SUMMARY.lines)
    expect(wrapper.find('button').exists()).toBe(false)
    expect(wrapper.find('.evidence a').attributes('href')).toContain('rcpNo=20261102000001')
    expect(wrapper.text()).toContain('투자 권유가 아닙니다')
    expect(create).not.toHaveBeenCalled()
  })

  it('없으면 버튼을 눌러 만든다', async () => {
    vi.spyOn(aiSummaryApi, 'find').mockResolvedValue(null)
    const create = vi.spyOn(aiSummaryApi, 'create').mockResolvedValue(SUMMARY)

    const wrapper = mount(AiSummarySection, {
      props: { corpCode: '00126380', baseDate: '2026-12-09' },
    })
    await flushPromises()
    expect(wrapper.find('.lines').exists()).toBe(false)

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(create).toHaveBeenCalledWith('00126380')
    expect(wrapper.findAll('.lines li')).toHaveLength(2)
  })

  it('점수 계산 전이면 조회하지 않는다', async () => {
    const find = vi.spyOn(aiSummaryApi, 'find')

    const wrapper = mount(AiSummarySection, { props: { corpCode: '00126380', baseDate: null } })
    await flushPromises()

    expect(find).not.toHaveBeenCalled()
    expect(wrapper.find('button').exists()).toBe(false)
    expect(wrapper.text()).toContain('점수를 계산한 뒤에')
  })

  it('만들기에 실패하면 서버 메시지를 보이고 다시 누를 수 있다', async () => {
    vi.spyOn(aiSummaryApi, 'find').mockResolvedValue(null)
    vi.spyOn(aiSummaryApi, 'create').mockRejectedValue(
      apiError(503, 'AI_NOT_CONFIGURED', 'AI 요약 기능이 설정되지 않았습니다.'),
    )

    const wrapper = mount(AiSummarySection, {
      props: { corpCode: '00126380', baseDate: '2026-12-09' },
    })
    await flushPromises()
    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.find('[role="alert"]').text()).toContain('설정되지 않았습니다')
    expect(wrapper.find('button').attributes('disabled')).toBeUndefined()
  })
})
