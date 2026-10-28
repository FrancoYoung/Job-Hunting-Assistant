import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useCampusCollection } from './useCampusCollection'
import * as api from '../api/business'
vi.mock('../api/business', () => ({ campusSources: vi.fn(), campusRuns: vi.fn(), collectCampus: vi.fn(), messageOf: (e: Error) => e.message }))
const result = (status: string, errorCode = ''): api.Resource<api.CampusBatch> => ({ id: 'test-run', revision: 1, updatedAt: '', value: { status, startedAt: '2026-10-28T12:00:00Z', finishedAt: null, results: [{ source: 'NETEASE_INTERNS', status, scanned: 10, received: 2, created: status === 'SUCCEEDED' ? 2 : 0, updated: 0, preserved: 0, skipped: 0, bounded: true, errorCode }] } })
let dispose: (() => void) | undefined
async function setup() {
  const updated = vi.fn(), model = useCampusCollection(updated)
  dispose = model.dispose; await model.initialize(); return { ...model, updated }
}
beforeEach(() => {
  vi.useFakeTimers(); vi.clearAllMocks()
  vi.mocked(api.campusSources).mockResolvedValue([{ id: 'NETEASE_INTERNS', name: '网易', scope: '国内实习', url: 'https://hr.163.com' }])
  vi.mocked(api.campusRuns).mockResolvedValue([])
})
afterEach(() => { dispose?.(); vi.useRealTimers() })
describe('官方采集任务与运行进度', () => {
  it('启动后阻止重复采集，完成后刷新列表并停止轮询', async () => {
    vi.mocked(api.collectCampus).mockResolvedValue(result('RUNNING'))
    const m = await setup(); await m.collect(); await m.collect()
    expect(api.collectCampus).toHaveBeenCalledTimes(1)
    expect(api.collectCampus).toHaveBeenCalledWith(['NETEASE_INTERNS'])
    expect(m.running.value).toBe(true); expect(m.notice.value).toContain('任务已启动')
    vi.mocked(api.campusRuns).mockResolvedValue([result('SUCCEEDED')])
    await vi.advanceTimersByTimeAsync(2500)
    expect(m.updated).toHaveBeenCalledTimes(1); expect(m.runs.value[0].value.results[0].created).toBe(2); expect(m.running.value).toBe(false)
    const calls = vi.mocked(api.campusRuns).mock.calls.length
    await vi.advanceTimersByTimeAsync(5000); expect(api.campusRuns).toHaveBeenCalledTimes(calls)
  })
  it('重新进入页面恢复运行任务，失败原因可见，不发起重复任务', async () => {
    vi.mocked(api.campusRuns).mockResolvedValueOnce([result('RUNNING')]).mockResolvedValue([result('FAILED', 'JOBS_SOURCE_UNAVAILABLE')])
    const m = await setup(); expect(m.running.value).toBe(true)
    await vi.advanceTimersByTimeAsync(2500)
    expect(m.runs.value[0].value.status).toBe('FAILED'); expect(m.errorText(m.runs.value[0].value.results[0].errorCode)).toContain('来源连接失败')
    expect(api.collectCampus).not.toHaveBeenCalled()
  })
  it('启动被限流时保留错误，仍同步服务端运行记录', async () => {
    vi.mocked(api.collectCampus).mockRejectedValue(new Error('同一来源至少间隔一分钟'))
    const m = await setup(); await m.collect()
    expect(m.error.value).toContain('同一来源至少间隔一分钟'); expect(m.notice.value).not.toContain('任务已启动')
  })
  it('网络临时失败继续轮询，离开页面则停止', async () => {
    vi.mocked(api.campusRuns).mockResolvedValueOnce([result('RUNNING')]).mockRejectedValueOnce(new Error('网络失败')).mockResolvedValue([result('SUCCEEDED')])
    const m = await setup(); await vi.advanceTimersByTimeAsync(2500); expect(m.error.value).toContain('网络失败')
    await vi.advanceTimersByTimeAsync(2500); expect(m.running.value).toBe(false); expect(m.error.value).toBe('')
    m.dispose(); const count = vi.mocked(api.campusRuns).mock.calls.length
    await vi.advanceTimersByTimeAsync(10000); expect(api.campusRuns).toHaveBeenCalledTimes(count)
  })
})
