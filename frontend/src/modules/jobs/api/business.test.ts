import { configureRequestSecurity } from '@/shared/api/http'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from './business'
const response = (data: unknown, status = 200) => new Response(JSON.stringify({ code: status === 200 ? 'OK' : 'JOBS_REVISION_CONFLICT', message: '记录已变化', data }), { status, headers: { 'Content-Type': 'application/json' } })
beforeEach(() => configureRequestSecurity({ getCsrfToken: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'account-token' }), getContext: () => 1, onError: () => {} }))
afterEach(() => { vi.unstubAllGlobals(); configureRequestSecurity(null) })
describe('C 业务接口契约', () => {
  it('官方采集使用管理员入口、所选来源和共享 CSRF 防护，运行结果按原样返回', async () => {
    const fetch = vi.fn().mockImplementation(async () => response({ id: 'batch', value: { status: 'RUNNING' } })); vi.stubGlobal('fetch', fetch)
    const run = await api.collectCampus(['NETEASE_INTERNS', 'LENOVO_CAMPUS'])
    expect(run.value.status).toBe('RUNNING')
    expect(fetch.mock.calls[0][0]).toBe('/api/jobs/admin/public-collection/runs')
    expect(JSON.parse(fetch.mock.calls[0][1].body)).toEqual({ sources: ['NETEASE_INTERNS', 'LENOVO_CAMPUS'] })
    expect(new Headers(fetch.mock.calls[0][1].headers).get('X-CSRF-TOKEN')).toBe('account-token')
    await api.campusSources(); await api.campusRuns()
    expect(fetch.mock.calls.slice(1).map(call => call[0])).toEqual(['/api/jobs/admin/public-collection/sources', '/api/jobs/admin/public-collection/runs'])
  })
  it('推荐保留全部当前筛选条件', async () => {
    const fetch = vi.fn().mockImplementation(async () => response([])); vi.stubGlobal('fetch', fetch)
    const filters = { keyword: 'Java & 数据', categoryId: 'backend', city: '上海', directionId: 'java', education: '本科' }
    await api.recommend('profiles', filters, { expectedProfileRevision: 'v2' })
    expect(fetch.mock.calls[0][0]).toBe('/api/jobs/recommendations')
    expect(JSON.parse(fetch.mock.calls[0][1].body)).toEqual({ expectedProfileRevision: 'v2', ...filters })
    await api.recommend('recruitments', filters, { expectedProfileRevision: 'v2' })
    expect(fetch.mock.calls[1][0]).toBe('/api/jobs/recruitment-recommendations')
    expect(JSON.parse(fetch.mock.calls[1][1].body)).toEqual({ expectedProfileRevision: 'v2', ...filters })
    await api.recommend('recruitments', filters, { includeAlternatives: true })
    expect(fetch.mock.calls[2][0]).toBe('/api/jobs/recruitment-recommendations')
    expect(JSON.parse(fetch.mock.calls[2][1].body)).toEqual({ includeAlternatives: true, ...filters })
    expect(fetch).toHaveBeenCalledTimes(3)
  })
  it('JD 匹配先核对档案，再选定目标并计算', async () => {
    const fetch = vi.fn()
      .mockResolvedValueOnce(response({ revision: 'facts-v3' }))
      .mockResolvedValueOnce(response({ id: 'snapshot-jd', revision: 1 }))
      .mockResolvedValueOnce(response({ value: { result: { score: 80 } } }))
    vi.stubGlobal('fetch', fetch)
    const result = await api.analyzeTarget('JD', 'jd-1', 4)
    expect(fetch.mock.calls.map(call => call[0])).toEqual(['/api/jobs/profile-revision', '/api/jobs/target-snapshots', '/api/jobs/matches'])
    expect(JSON.parse(fetch.mock.calls[1][1].body)).toEqual({ sourceType: 'JD', sourceId: 'jd-1', sourceRevision: 4 })
    expect(JSON.parse(fetch.mock.calls[2][1].body)).toEqual({ snapshotId: 'snapshot-jd', expectedProfileRevision: 'facts-v3' })
    expect(result.assessment.value.result.score).toBe(80)
  })
  it('档案不可用时不创建多余目标或显示匹配成功', async () => {
    const fetch = vi.fn().mockResolvedValue(response(null, 503)); vi.stubGlobal('fetch', fetch)
    await expect(api.analyzeTarget('JD', 'jd-1', 4)).rejects.toMatchObject({ status: 503 })
    expect(fetch).toHaveBeenCalledTimes(1)
  })
  it('筛选参数编码，默认不读取管理员列表', async () => {
    const fetch = vi.fn().mockResolvedValue(response({ items: [], total: 0, page: 1, size: 20 }))
    vi.stubGlobal('fetch', fetch)
    await api.listPostings('recruitments', { city: '上海', keyword: 'Java & 数据', education: '本科', page: '2' })
    const url = new URL(fetch.mock.calls[0][0], 'http://localhost')
    expect(url.pathname).toBe('/api/jobs/recruitments')
    expect(url.searchParams.get('keyword')).toBe('Java & 数据')
    expect(url.searchParams.get('city')).toBe('上海')
    expect(url.searchParams.get('education')).toBe('本科')
  })
  it('详情按编码后的标识读取，找不到时保留真实错误', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ id: 'job-1' })).mockResolvedValueOnce(response(null, 404))
    vi.stubGlobal('fetch', fetch)
    await expect(api.getPosting('recruitments', 'job-1')).resolves.toMatchObject({ id: 'job-1' })
    expect(fetch.mock.calls[0][0]).toBe('/api/jobs/recruitments/job-1')
    await expect(api.getPosting('recruitments', 'missing')).rejects.toMatchObject({ status: 404 })
  })
  it('更新携带修订，冲突直接交由页面提示而不是覆盖', async () => {
    const fetch = vi.fn().mockResolvedValue(response(null, 409)); vi.stubGlobal('fetch', fetch)
    const existing = { id: 'job1', revision: 4, updatedAt: '', value: api.emptyPosting() }
    await expect(api.savePosting('profiles', existing.value, existing)).rejects.toMatchObject({ status: 409 })
    expect(fetch.mock.calls[0][1].method).toBe('PATCH')
    expect(JSON.parse(fetch.mock.calls[0][1].body).baseRevision).toBe(4)
  })
  it('匹配只提交目标与档案修订，不接受用户ID或客户端分数', async () => {
    const fetch = vi.fn().mockResolvedValue(response({})); vi.stubGlobal('fetch', fetch)
    await api.matchTarget('snapshot1', 'revision2')
    expect(JSON.parse(fetch.mock.calls[0][1].body)).toEqual({ snapshotId: 'snapshot1', expectedProfileRevision: 'revision2' })
  })
  it('没有最近分析时给出操作提示，只查询记录，不创建匹配', async () => {
    const fetch = vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'JOBS_NOT_FOUND', message: '记录不存在或不可访问', data: null }), { status: 404 }))
    vi.stubGlobal('fetch', fetch)
    await expect(api.latestMatch('RECRUITMENT', 'job-1')).rejects.toMatchObject({
      status: 404, code: 'JOBS_NOT_FOUND', message: expect.stringContaining('暂无可查看的匹配记录'),
    })
    expect(fetch).toHaveBeenCalledOnce()
    expect(fetch.mock.calls[0][0]).toBe('/api/jobs/matches/latest?sourceType=RECRUITMENT&sourceId=job-1')
  })
  it('AI 与采集失败状态不会在客户端被转换为成功状态', async () => {
    const fetch = vi.fn().mockResolvedValue(response({ id: 'run1', value: { status: 'FAILED', errorCode: 'JOBS_SOURCE_NOT_CONFIGURED' } })); vi.stubGlobal('fetch', fetch)
    expect((await api.collect()).value.status).toBe('FAILED')
  })
  it('归档与目标选择使用正确路径和修订', async () => {
    const fetch = vi.fn().mockImplementation(async () => response({})); vi.stubGlobal('fetch', fetch)
    await api.archivePosting('recruitments', { id: 'id/1', revision: 2, updatedAt: '', value: api.emptyPosting() })
    expect(fetch.mock.calls[0][0]).toBe('/api/jobs/admin/recruitments/id%2F1?revision=2')
    expect(fetch.mock.calls[0][1].method).toBe('DELETE')
    await api.selectTarget('JD', 'analysis1', 3)
    expect(JSON.parse(fetch.mock.calls[1][1].body)).toEqual({ sourceType: 'JD', sourceId: 'analysis1', sourceRevision: 3 })
  })
})
