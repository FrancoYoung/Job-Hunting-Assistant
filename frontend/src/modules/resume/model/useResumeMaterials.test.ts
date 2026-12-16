import { effectScope, nextTick } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import { getMaterialEvidence, getTargetDetails, type MaterialEvidence, type JobTargetDetails } from '@/modules/jobs'
import type { ConfirmedProfile, Experience } from '@/modules/profile'
import { getResumeFacts } from '../api/client'
import { useResumeMaterials } from './useResumeMaterials'

vi.mock('../api/client', () => ({ getResumeFacts: vi.fn() }))
vi.mock('@/modules/jobs', () => ({ getMaterialEvidence: vi.fn(), getTargetDetails: vi.fn() }))
vi.mock('@/modules/profile', () => ({ usableExperience: (fact: Experience) => fact.confirmed }))

const job = (id: string) => ({ target: { targetId: id, revision: '1', title: id } }) as JobTargetDetails
const facts = (ids: string[]) => ({ revision: '2', experiences: ids.map(factId => ({
  factId, confirmed: true, module: 'PROJECT', title: factId, originalText: '实际经历',
})) }) as ConfirmedProfile
const matches = (id: string): MaterialEvidence => ({
  targetId: id, targetRevision: '1', profileRevision: '2',
  requirements: [{ label: id, group: 'CORE', weight: 1, factIds: [id] }],
})
let scope = effectScope()
function mount() {
  scope = effectScope()
  vi.mocked(getResumeFacts).mockResolvedValue(facts(['test', 'web']))
  vi.mocked(getTargetDetails).mockImplementation(async id => job(id))
  vi.mocked(getMaterialEvidence).mockImplementation(async id => matches(id))
  return scope.run(useResumeMaterials)!
}
afterEach(() => { scope.stop(); vi.resetAllMocks() })
it('岗位读取失败时不自动创建通用稿，单独重试岗位不重读经历', async () => {
  const ui = mount()
  vi.mocked(getTargetDetails).mockRejectedValueOnce(new Error('offline'))
  ui.refresh('web')
  await vi.waitFor(() => expect(ui.targetError.value).not.toBe(''))
  expect(ui.selected.value).toEqual([])
  await ui.readTarget('web')
  await vi.waitFor(() => expect(ui.selected.value).toEqual(['web']))
  expect(getResumeFacts).toHaveBeenCalledOnce()
  expect(getMaterialEvidence).toHaveBeenCalledWith('web', '2')
})
it('改选岗位后忽略迟到的建议，账号切换不保留旧请求', async () => {
  const ui = mount()
  let resolve!: (result: MaterialEvidence) => void
  vi.mocked(getMaterialEvidence).mockImplementationOnce(() => new Promise(done => { resolve = done }))
  ui.refresh('test')
  await vi.waitFor(() => expect(ui.matching.value).toBe(true))
  ui.pick(job('web'))
  await vi.waitFor(() => expect(ui.selected.value).toEqual(['web']))
  resolve(matches('test'))
  await nextTick()
  expect(ui.selected.value).toEqual(['web'])
  let late!: (result: ConfirmedProfile) => void
  vi.mocked(getResumeFacts).mockImplementationOnce(() => new Promise(done => { late = done }))
  const pending = ui.readFacts()
  ui.reset()
  late(facts(['private']))
  await pending
  expect(ui.facts.value).toBeNull()
  expect(ui.selected.value).toEqual([])
  expect(ui.target.value).toBeNull()
  expect(ui.evidence.value).toBeNull()
})
it('手动修改顺序以后换岗或重试不覆盖选择，重新读取时剔除不可用经历', async () => {
  const ui = mount()
  ui.refresh('')
  await vi.waitFor(() => expect(ui.selected.value).toEqual(['test', 'web']))
  ui.move(1, -1)
  ui.pick(job('test'))
  await vi.waitFor(() => expect(ui.plan.value.suggested).toEqual(['test']))
  expect(ui.selected.value).toEqual(['web', 'test'])
  vi.mocked(getResumeFacts).mockResolvedValue(facts(['web']))
  await ui.readFacts()
  await vi.waitFor(() => expect(ui.evidence.value?.targetId).toBe('test'))
  expect(ui.selected.value).toEqual(['web'])
  expect(ui.coverage.value.referenced).toBe(0)
})
it('拒绝不同版本的建议；网络失败后可手选或只重试选材', async () => {
  const ui = mount()
  vi.mocked(getMaterialEvidence).mockResolvedValueOnce({ ...matches('test'), profileRevision: '1' })
    .mockRejectedValueOnce(new Error('offline'))
  ui.refresh('test')
  await vi.waitFor(() => expect(ui.stale.value).toBe(true))
  expect(ui.evidence.value).toBeNull()
  ui.refresh()
  await vi.waitFor(() => expect(ui.matchError.value).not.toBe(''))
  ui.choose(['web'])
  await ui.suggest()
  expect(ui.matchError.value).toBe('')
  expect(ui.selected.value).toEqual(['web'])
  expect(ui.plan.value.suggested).toEqual(['test'])
  expect(getResumeFacts).toHaveBeenCalledTimes(2)
  expect(getTargetDetails).toHaveBeenCalledTimes(2)
})
