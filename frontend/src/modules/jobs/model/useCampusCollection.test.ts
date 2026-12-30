import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import * as campus from './useCampusCollection'
import CampusCollectionPanel from '../components/CampusCollectionPanel.vue'
import * as api from '../api/business'
vi.mock('../api/business', () => ({ campusSources: vi.fn(), campusRuns: vi.fn(), collectCampus: vi.fn(), messageOf: (e: Error) => e.message }))
const result = (status: string, errorCode = ''): api.Resource<api.CampusBatch> => ({ id: 'test-run', revision: 1, updatedAt: '', value: { status, startedAt: '2026-10-28T12:00:00Z', finishedAt: null, results: [{ source: 'NETEASE_INTERNS', status, scanned: 10, received: 2, created: status === 'SUCCEEDED' ? 2 : 0, updated: 0, preserved: 0, skipped: 0, bounded: true, errorCode }] } })
let dispose: (() => void) | undefined
async function setup() {
  const updated = vi.fn(), model = campus.useCampusCollection(updated)
  dispose = model.dispose; await model.initialize(); return { ...model, updated }
}
beforeEach(() => {
  vi.useFakeTimers(); vi.clearAllMocks()
  vi.mocked(api.campusSources).mockResolvedValue([{ id: 'NETEASE_INTERNS', name: '网易', scope: '国内实习', url: 'https://hr.163.com' }])
  vi.mocked(api.campusRuns).mockResolvedValue([])
})
afterEach(() => { dispose?.(); vi.restoreAllMocks(); vi.useRealTimers() })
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
    expect(m.notice.value).toContain('采集成功。新增 2 条')
    expect(m.notice.value).not.toContain('已刷新')
    const calls = vi.mocked(api.campusRuns).mock.calls.length
    await vi.advanceTimersByTimeAsync(5000); expect(api.campusRuns).toHaveBeenCalledTimes(calls)
  })
  it('重新进入页面恢复运行任务，失败原因可见，不发起重复任务', async () => {
    vi.mocked(api.campusRuns).mockResolvedValueOnce([result('RUNNING')]).mockResolvedValue([result('FAILED', 'JOBS_SOURCE_UNAVAILABLE')])
    const m = await setup(); expect(m.running.value).toBe(true)
    await vi.advanceTimersByTimeAsync(2500)
    expect(m.runs.value[0].value.status).toBe('FAILED'); expect(m.errorText(m.runs.value[0].value.results[0].errorCode)).toContain('来源连接失败')
    expect(m.notice.value).toContain('采集失败')
    expect(m.notice.value).not.toMatch(/成功|已刷新/)
    expect(m.updated).not.toHaveBeenCalled()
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
  it('部分成功时按来源区分详情、列表页和业务跳过，保留已采集结果', async () => {
    const partial = result('PARTIAL', 'JOBS_SOURCE_CONNECT_TIMEOUT')
    Object.assign(partial.value.results[0], { created: 1, skipped: 1, failedDetails: 2, failedPages: 1 })
    partial.value.results.push({ ...result('SUCCEEDED').value.results[0], source: 'TME_CAMPUS' })
    vi.mocked(api.campusRuns).mockResolvedValueOnce([result('RUNNING')]).mockResolvedValue([partial])
    const m = await setup()
    await vi.advanceTimersByTimeAsync(2500)
    expect(m.notice.value).toContain('采集部分成功')
    expect(m.notice.value).toContain('已保存通过校验的职位')
    expect(m.notice.value).toContain('新增 3 条')
    expect(m.notice.value).not.toContain('已刷新')
    expect(m.updated).toHaveBeenCalledTimes(1)
    vi.spyOn(campus, 'useCampusCollection').mockReturnValueOnce(m)
    const html = await renderToString(createSSRApp(CampusCollectionPanel))
    expect(html).toContain('最近一次采集部分成功')
    expect(html).toContain('网易 · 部分成功')
    expect(html).toContain('职位详情读取失败 2 条 · 列表读取失败 1 页')
    expect(html).toContain('业务跳过 1')
    expect(html).toContain('连接企业官网超时')
    expect(html).toContain('JOBS_SOURCE_CONNECT_TIMEOUT')
    expect(html).toContain('TME_CAMPUS · 成功')
  })
  it('兼容不含失败计数的旧记录，整批失败时不显示成功提示', async () => {
    vi.mocked(api.campusRuns).mockResolvedValue([result('FAILED', 'JOBS_SOURCE_HTTP_429')])
    const m = await setup()
    vi.spyOn(campus, 'useCampusCollection').mockReturnValueOnce(m)
    const html = await renderToString(createSSRApp(CampusCollectionPanel))
    expect(html).toContain('最近一次采集失败')
    expect(html).toContain('企业官网限制了请求频率')
    expect(html).not.toMatch(/读取失败\s*\d+\s*[条页]|未找到符合范围|undefined|已刷新/)
  })
  it('成功但未找到职位和全部业务跳过分别提示，历史记录不重复刷新列表', async () => {
    const empty = result('SUCCEEDED')
    Object.assign(empty.value.results[0], { created: 0, received: 0 })
    const skipped = result('SUCCEEDED')
    Object.assign(skipped.value.results[0], { created: 0, skipped: 2 })
    vi.mocked(api.campusRuns).mockResolvedValueOnce([empty]).mockResolvedValue([skipped])
    const m = await setup()
    expect(m.notice.value).toContain('未找到符合范围的职位')
    await m.refresh()
    expect(m.notice.value).toContain('业务跳过 2 条')
    expect(m.notice.value).not.toMatch(/失败|未找到符合范围/)
    expect(m.updated).not.toHaveBeenCalled()
  })
  it('整批部分成功且仅一个来源失败时，不把成功来源零职位误报为失败', async () => {
    const mixed = result('PARTIAL')
    Object.assign(mixed.value.results[0], { status: 'SUCCEEDED', received: 0 })
    mixed.value.results.push({ ...result('FAILED', 'JOBS_SOURCE_TIMEOUT').value.results[0], source: 'TME_CAMPUS', received: 0, failedPages: 2 })
    vi.mocked(api.campusRuns).mockResolvedValue([mixed])
    const m = await setup()
    vi.spyOn(campus, 'useCampusCollection').mockReturnValueOnce(m)
    const html = await renderToString(createSSRApp(CampusCollectionPanel))
    expect(html).toContain('最近一次采集部分成功')
    expect(html).toMatch(/网易 · 成功[\s\S]*本次未找到符合范围的职位/)
    expect(html).toContain('本次未新增或更新职位')
    expect(html).not.toContain('已保存通过校验的职位')
    expect(html).toMatch(/TME_CAMPUS · 失败[\s\S]*列表读取失败 2 页/)
    expect(html).not.toContain('职位详情读取失败')
  })
  it.each([
    ['CONNECT_TIMEOUT', '连接企业官网超时'], ['TIMEOUT', '等待企业官网响应超时'],
    ['DNS', '域名'], ['TLS', '安全连接'], ['HTTP_429', '请求频率'], ['HTTP_503', 'HTTP 503'],
    ['INVALID_JSON', 'JSON'], ['SCHEMA_CHANGED', '数据结构'], ['UNAVAILABLE', '来源连接失败'], ['TOO_LARGE', '大小限制'],
  ])('解释来源错误 %s', async (code, hint) => {
    const m = await setup()
    expect(m.errorText('JOBS_SOURCE_' + code)).toContain(hint)
  })
  it('任务中断与单条导入校验失败分开说明', async () => {
    const m = await setup()
    expect(m.errorText('JOBS_COLLECTION_INTERRUPTED')).toContain('采集任务中断')
    expect(m.errorText('JOBS_SOME_ITEMS_SKIPPED')).toContain('未通过校验')
  })
  it('刷新请求尚未结束时不重复轮询，离开后不再触发岗位更新', async () => {
    vi.mocked(api.campusRuns).mockResolvedValueOnce([result('RUNNING')]).mockResolvedValue([result('SUCCEEDED')])
    const m = await setup()
    const polling = m.refresh()
    void m.refresh()
    m.dispose()
    await polling
    expect(api.campusRuns).toHaveBeenCalledTimes(2)
    expect(m.updated).not.toHaveBeenCalled()
    expect(vi.getTimerCount()).toBe(0)
  })
})
