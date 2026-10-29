import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { configureRequestSecurity } from '@/shared/api/http'
import { workspaceApi } from './workspace'
import { documentFixture, receiptFixture, savedFixture, viewFixture } from '../editor/fixtures.test-support'

describe('resume HTTP client', () => {
  const fetchMock = vi.fn<typeof fetch>()
  beforeEach(() => {
    fetchMock.mockReset(); vi.stubGlobal('fetch', fetchMock)
    configureRequestSecurity({ getCsrfToken: async () => ({ token: 'test-csrf', headerName: 'X-CSRF-TOKEN' }), getContext: () => 1, onError: () => {} })
  })
  afterEach(() => { configureRequestSecurity(null); vi.unstubAllGlobals() })
  const ok = (data: unknown) => new Response(JSON.stringify({ code: 'OK', message: '', data }), { headers: { 'Content-Type': 'application/json' } })
  it('sends only the strict P2 save fields with session CSRF', async () => {
    fetchMock.mockResolvedValue(ok(receiptFixture()))
    const body = { operationId: 'op', expectedVersionId: 'version-1', expectedRevision: 'r1', document: documentFixture() }
    await workspaceApi.save('resume/id', body)
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/resume/v1/resumes/resume%2Fid/save')
    expect(JSON.parse(init!.body as string)).toEqual(body)
    expect(Object.keys(JSON.parse(init!.body as string)).sort()).toEqual(['document', 'expectedRevision', 'expectedVersionId', 'operationId'])
    expect(new Headers(init!.headers).get('X-CSRF-TOKEN')).toBe('test-csrf')
    expect(init).toMatchObject({ credentials: 'same-origin', cache: 'no-store' })
  })
  it('restores and deletes using precise source and concurrency fields', async () => {
    fetchMock.mockImplementation(async () => ok(receiptFixture()))
    const summary = viewFixture().resume, source = savedFixture('history-r')
    await workspaceApi.restore(summary, source, 'restore-op'); await workspaceApi.delete(summary, 'delete-op')
    expect(JSON.parse(fetchMock.mock.calls[0][1]!.body as string)).toEqual({ operationId: 'restore-op', sourceVersionId: 'version-1', sourceRevision: 'history-r', expectedVersionId: 'version-1', expectedRevision: 'r1' })
    expect(JSON.parse(fetchMock.mock.calls[1][1]!.body as string)).toEqual({ operationId: 'delete-op', expectedVersionId: 'version-1', expectedRevision: 'r1' })
  })
  it('compiles only an explicitly saved version and revision', async () => {
    fetchMock.mockResolvedValue(ok({}))
    await workspaceApi.export('resume-1', 'version-1', 'r2')
    expect(JSON.parse(fetchMock.mock.calls[0][1]!.body as string)).toEqual({ versionId: 'version-1', revision: 'r2' })
  })
  it('uses the same protected PDF endpoint and validates media type and bytes', async () => {
    fetchMock.mockImplementation(async () => new Response('%PDF-1.7\nbytes', { headers: { 'Content-Type': 'application/pdf', 'Cache-Control': 'private, no-store' } }))
    const preview = await workspaceApi.pdf('resume-1', 'export-1')
    const download = await workspaceApi.pdf('resume-1', 'export-1', true)
    expect(await preview.text()).toBe(await download.text())
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual(['/api/resume/v1/resumes/resume-1/exports/export-1/file?download=false', '/api/resume/v1/resumes/resume-1/exports/export-1/file?download=true'])
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ cache: 'no-store', credentials: 'same-origin', redirect: 'error' })
    expect(new Headers(fetchMock.mock.calls[0][1]?.headers).get('Accept')).toBe('application/pdf, application/json')
    fetchMock.mockResolvedValue(new Response('<html>login</html>', { headers: { 'Content-Type': 'text/html' } }))
    await expect(workspaceApi.pdf('resume-1', 'export-1')).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
    fetchMock.mockResolvedValue(new Response('not a pdf', { headers: { 'Content-Type': 'application/pdf' } }))
    await expect(workspaceApi.pdf('resume-1', 'export-1')).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
    fetchMock.mockResolvedValue(ok({ file: 'not-a-pdf' }))
    await expect(workspaceApi.pdf('resume-1', 'export-1')).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
  })
  it('does not expose raw compiler or proxy error body', async () => {
    fetchMock.mockResolvedValue(new Response(JSON.stringify({ code: 'EXPORT_NOT_READY', message: '/private/compiler/path and content' }), { status: 409 }))
    await expect(workspaceApi.pdf('resume-1', 'export-1')).rejects.toMatchObject({ code: 'EXPORT_NOT_READY', message: 'PDF 暂不可访问，请检查登录状态或重新生成。' })
  })
})
