import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Report from '../Report.vue'
import Reports from '../../admin/Reports.vue'

const params = { type: 'circle_post', id: '17' }
const go = vi.fn()
const createReport = vi.fn()
const confirm = vi.fn()
const getPendingReports = vi.fn()
const handleReport = vi.fn()
vi.mock('vue-router', () => ({ useRoute: () => ({ params }), useRouter: () => ({ go }) }))
vi.mock('@/api/report', () => ({
  reportApi: { createReport: (payload: unknown) => createReport(payload) }
}))
vi.mock('@/api/admin', () => ({
  adminApi: {
    getPendingReports: (filters: unknown) => getPendingReports(filters),
    handleReport: (id: number, data: unknown) => handleReport(id, data)
  }
}))
vi.mock('@/composables/useConfirm', () => ({
  useConfirm: () => ({ confirm, ConfirmDialog: () => null })
}))
vi.mock('@/utils', () => ({ formatDate: () => '' }))
vi.mock('@/utils/toast', () => ({ toast: { success: vi.fn(), error: vi.fn() } }))
vi.mock('@/utils/logger', () => ({ useLogger: () => ({ error: vi.fn() }) }))

beforeEach(() => {
  vi.resetAllMocks()
  params.type = 'circle_post'
  params.id = '17'
})

describe('reporting a campus post', () => {
  it('preserves the exact target and description within the single persisted reason', async () => {
    createReport.mockResolvedValue({ code: 200, data: 4 })
    const form = mount(Report)
    expect(form.get('h2').text()).toBe('举报校园动态')
    await form.get('input[value="spam"]').setValue()
    const detail = form.get('textarea')
    expect(Number(detail.attributes('maxlength')) + '垃圾广告：'.length).toBe(500)
    await detail.setValue('  请核实  ')
    await form.get('form').trigger('submit')
    await flushPromises()
    expect(createReport).toHaveBeenCalledWith({
      targetType: 'circle_post',
      targetId: 17,
      reason: '垃圾广告：请核实'
    })
    expect(go).toHaveBeenCalledWith(-1)
    form.unmount()
  })
  it.each([
    ['unknown', '17'],
    ['post', '17malformed'],
    ['circle_post', '0']
  ])('refuses %s/%s instead of guessing an article id', async (type, id) => {
    Object.assign(params, { type, id })
    const form = mount(Report)
    await form.get('input[value="spam"]').setValue()
    await form.get('form').trigger('submit')
    expect(createReport).not.toHaveBeenCalled()
    expect(go).not.toHaveBeenCalled()
    form.unmount()
  })
  it.each([
    [1, '驳回'],
    [2, '核实']
  ] as const)(
    'uses numeric status %i and the report id, not the content id',
    async (status, label) => {
      const record = {
        id: 4,
        status: 0,
        targetId: 17,
        targetType: 'circle_post',
        reason: '垃圾广告',
        reporter: { nickname: '同学' }
      }
      getPendingReports
        .mockResolvedValueOnce({ data: { records: [record], pages: 1, total: 1 } })
        .mockResolvedValue({ data: { records: [], pages: 0, total: 0 } })
      handleReport.mockResolvedValue({ code: 200 })
      confirm.mockResolvedValueOnce(false).mockResolvedValueOnce(true)
      const page = mount(Reports, { global: { stubs: { RouterLink: true } } })
      await flushPromises()
      const action = page.findAll('.report-actions button').find((item) => item.text() === label)!
      await action.trigger('click')
      await flushPromises()
      expect(handleReport).not.toHaveBeenCalled()
      await action.trigger('click')
      await flushPromises()
      if (status === 2) expect(confirm.mock.calls[1]![0]).toContain('下架校园动态 #17')
      expect(handleReport).toHaveBeenCalledWith(4, { status })
      expect(handleReport).toHaveBeenCalledTimes(1)
      page.unmount()
    }
  )
})
