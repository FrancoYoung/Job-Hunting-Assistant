import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { configureRequestSecurity } from '@/shared/api/http'
import { aiApi } from './ai'
import { photoApi } from './photos'
describe('P5 HTTP trust and artifact boundaries', () => {
  const fetchMock = vi.fn<typeof fetch>()
  beforeEach(() => {
    vi.stubGlobal('fetch', fetchMock); fetchMock.mockReset()
    configureRequestSecurity({ getCsrfToken: async () => ({ token: 'csrf', headerName: 'X-CSRF-TOKEN' }), getContext: () => 1, onError: () => {} })
    fetchMock.mockImplementation(async () => new Response(JSON.stringify({ code: 'OK', message: 'ok', data: {} }), { headers: { 'Content-Type': 'application/json' } }))
  })
  afterEach(() => { configureRequestSecurity(null); vi.unstubAllGlobals() })
  it('submits optimization needs and saved-base selectors without document, owner or validation claims', async () => {
    await aiApi.createCandidate('resume/id', { operationId: 'op', expectedVersionId: 'v', expectedRevision: 'r', message: '精简已有描述' })
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/resume/v1/resumes/resume%2Fid/candidates')
    expect(JSON.parse(init!.body as string)).toEqual({ operationId: 'op', expectedVersionId: 'v', expectedRevision: 'r', message: '精简已有描述' })
    expect(new Headers(init!.headers).get('X-CSRF-TOKEN')).toBe('csrf'); expect(init).toMatchObject({ credentials: 'same-origin', cache: 'no-store' })
  })
  it('confirms or abandons using only the idempotent task selector and retries notifications separately', async () => {
    await aiApi.confirm('r', 'task'); await aiApi.abandon('r', 'task'); await aiApi.retryNotification('r', 'task')
    expect(fetchMock.mock.calls.slice(0, 2).map(([, init]) => JSON.parse(init!.body as string))).toEqual([{ taskId: 'task' }, { taskId: 'task' }])
    expect(fetchMock.mock.calls[2][0]).toBe('/api/resume/v1/resumes/r/candidates/task/notification/retry'); expect(fetchMock.mock.calls[2][1]?.body).toBeUndefined()
  })
  it('creates candidate previews through their separate endpoint and never requests formal download', async () => {
    await aiApi.candidateExport('r', 'candidate/id')
    expect(fetchMock.mock.calls[0][0]).toBe('/api/resume/v1/resumes/r/exports/candidates/candidate%2Fid')
    fetchMock.mockResolvedValueOnce(new Response('%PDF-candidate', { headers: { 'Content-Type': 'application/pdf' } }))
    await aiApi.candidatePdf('r', 'export')
    expect(fetchMock.mock.calls[1][0]).toBe('/api/resume/v1/resumes/r/exports/export/file?download=false')
  })
  it('scores the server-read saved snapshot without accepting client supplied facts or targets', async () => {
    await aiApi.createScore('r', { operationId: 'op', expectedVersionId: 'v', expectedRevision: 'rev' })
    expect(JSON.parse(fetchMock.mock.calls[0][1]!.body as string)).toEqual({ operationId: 'op', expectedVersionId: 'v', expectedRevision: 'rev' })
  })
  it('binds both photo preview and explicit application to the selected digest', async () => {
    fetchMock.mockResolvedValueOnce(new Response('png', { headers: { 'Content-Type': 'image/png' } }))
    await photoApi.file('r', 'asset/id', 'sha-selected')
    expect(fetchMock.mock.calls[0][0]).toBe('/api/resume/v1/resumes/r/photo-options/asset%2Fid/file?sha256=sha-selected')
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ credentials: 'same-origin', cache: 'no-store', redirect: 'error' })
    await photoApi.apply('r', { operationId: 'op', expectedVersionId: 'v', expectedRevision: 'rev', assetId: 'asset/id', expectedSha256: 'sha-selected' })
    expect(JSON.parse(fetchMock.mock.calls[1][1]!.body as string)).toEqual({ operationId: 'op', expectedVersionId: 'v', expectedRevision: 'rev', assetId: 'asset/id', expectedSha256: 'sha-selected' })
    expect(new Headers(fetchMock.mock.calls[1][1]!.headers).get('X-CSRF-TOKEN')).toBe('csrf')
  })
  it('rejects non-PNG photo responses instead of rendering arbitrary server data', async () => {
    fetchMock.mockResolvedValue(new Response('<html>proxy error</html>', { headers: { 'Content-Type': 'text/html' } }))
    await expect(photoApi.file('r', 'a', 'sha')).rejects.toMatchObject({ code: 'INVALID_CONTENT' })
  })
})
