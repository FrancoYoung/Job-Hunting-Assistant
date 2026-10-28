import { configureRequestSecurity } from '@/shared/api/http'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from './business'
const response = (data: unknown, status = 200) => new Response(JSON.stringify({ code: status === 200 ? 'OK' : 'JOBS_REVISION_CONFLICT', message: '记录已变化', data }), { status, headers: { 'Content-Type': 'application/json' } })
beforeEach(() => configureRequestSecurity({ getCsrfToken: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'account-token' }), getContext: () => 1, onError: () => {} }))
afterEach(() => { vi.unstubAllGlobals(); configureRequestSecurity(null) })
describe('C 业务接口契约', () => {
  it('筛选参数编码，默认不读取管理员列表', async () => {
    const fetch = vi.fn().mockResolvedValue(response({ items: [], total: 0, page: 1, size: 20 }))
    vi.stubGlobal('fetch', fetch)
    await api.listPostings('recruitments', { city: '上海', keyword: 'Java & 数据', page: '2' })
    const url = new URL(fetch.mock.calls[0][0], 'http://localhost')
    expect(url.pathname).toBe('/api/jobs/recruitments')
    expect(url.searchParams.get('keyword')).toBe('Java & 数据')
    expect(url.searchParams.get('city')).toBe('上海')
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
