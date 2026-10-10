import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, request } from './http'

afterEach(() => vi.unstubAllGlobals())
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
})
