import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { configureRequestSecurity } from '@/shared/api/http'
import { generationApi } from './generation'

describe('generation HTTP boundaries', () => {
  const fetchMock = vi.fn<typeof fetch>()
  beforeEach(() => {
    vi.stubGlobal('fetch', fetchMock); fetchMock.mockReset()
    configureRequestSecurity({ getCsrfToken: async () => ({ token: 'csrf', headerName: 'X-CSRF-TOKEN' }), getContext: () => 1, onError: () => {} })
    fetchMock.mockImplementation(async () => new Response(JSON.stringify({ code: 'OK', message: 'success', data: {} }), { headers: { 'Content-Type': 'application/json' } }))
  })
  afterEach(() => { configureRequestSecurity(null); vi.unstubAllGlobals() })
  it('sends only operation and target identifiers, retaining session CSRF protection', async () => {
    await generationApi.start('resume/id', 'op-1', 'target-1')
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/resume/v1/resumes/resume%2Fid/generations')
    expect(JSON.parse(init!.body as string)).toEqual({ operationId: 'op-1', targetId: 'target-1' })
    expect(new Headers(init!.headers).get('X-CSRF-TOKEN')).toBe('csrf')
    expect(init).toMatchObject({ credentials: 'same-origin', cache: 'no-store' })
  })
  it('reads capabilities and an exact authorized task without publishing client approvals', async () => {
    await generationApi.capabilities(); await generationApi.get('resume-1', 'task/id')
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual(['/api/resume/v1/generation-capabilities', '/api/resume/v1/resumes/resume-1/generations/task%2Fid'])
    expect(fetchMock.mock.calls.every(([, init]) => !init?.body)).toBe(true)
  })
})
