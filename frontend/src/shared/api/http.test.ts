import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, configureRequestSecurity, request } from './http'

afterEach(() => { vi.unstubAllGlobals(); configureRequestSecurity(null) })
describe('HTTP envelope handling', () => {
  it('returns successful data without exposing transport envelope', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'OK', message: 'success', data: { owner: 'B' } }))))
    expect(await request('/api/profile/status')).toEqual({ owner: 'B' })
  })
  it('preserves authentication errors for callers rather than reporting success', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'UNAUTHENTICATED', message: 'Login required', data: null }), { status: 401 })))
    await expect(request('/api/private')).rejects.toMatchObject({ status: 401, code: 'UNAUTHENTICATED' })
  })
  it('handles a proxy HTML response as a readable error', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('<html>Unavailable</html>', { status: 502 })))
    await expect(request('/api/profile/status')).rejects.toBeInstanceOf(ApiError)
  })
  it('rejects valid JSON that is not an API envelope', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('null')))
    await expect(request('/api/profile/status')).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
  })
  it('preserves validation and retry details from error data', async () => {
    const data = { fieldErrors: { username: 'invalid' }, retryAfterSeconds: 60 }
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'VALIDATION_FAILED', message: 'Invalid', data }), { status: 400 })))
    await expect(request('/api/account/me')).rejects.toMatchObject({ data })
  })
  it('attaches the current CSRF header to writes without losing Headers inputs', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'OK', message: 'Saved', data: null })))
    vi.stubGlobal('fetch', fetchMock)
    configureRequestSecurity({ getCsrfToken: async () => ({ token: 'token-demo', headerName: 'X-CSRF-TOKEN' }), getContext: () => 1, onError: vi.fn() })
    await request('/api/account/login', { method: 'POST', headers: new Headers({ 'Content-Type': 'application/json' }), body: '{}' })
    const options = fetchMock.mock.calls[0][1] as RequestInit
    expect(new Headers(options.headers).get('X-CSRF-TOKEN')).toBe('token-demo')
    expect(new Headers(options.headers).get('Content-Type')).toBe('application/json')
    expect(options.credentials).toBe('same-origin')
  })
  it('rejects a write when its identity changes during token acquisition', async () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    let context = 1
    configureRequestSecurity({
      getCsrfToken: async () => { context = 2; return { token: 'token-demo', headerName: 'X-CSRF-TOKEN' } },
      getContext: () => context, onError: vi.fn(),
    })
    await expect(request('/api/account/logout', { method: 'POST' })).rejects.toMatchObject({ code: 'SESSION_CHANGED' })
    expect(fetchMock).not.toHaveBeenCalled()
  })
  it('reports a network error without leaking transport details', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('internal transport detail')))
    await expect(request('/api/account/me')).rejects.toMatchObject({ code: 'NETWORK_ERROR', status: 0 })
  })
})
