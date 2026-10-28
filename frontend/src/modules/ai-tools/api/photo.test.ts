import { configureRequestSecurity } from '@/shared/api/http'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { generatePhoto, openPhotoSession, uploadPhoto } from './photo'

const response = (data: unknown, status = 200, code = 'OK') => new Response(JSON.stringify({ code, message: code, data }), { status })
beforeEach(() => configureRequestSecurity({ getCsrfToken: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'account-token' }), getContext: () => 1, onError: () => {} }))
afterEach(() => { vi.unstubAllGlobals(); configureRequestSecurity(null) })
describe('photo requests', () => {
  it('sends the selected suit and collar fit without claiming it is already saved', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'token' }))
      .mockResolvedValueOnce(response({ id: 'photo-id', preview: { outfit: 'dark-suit' }, saved: null }))
    vi.stubGlobal('fetch', fetch)
    await openPhotoSession()
    const result = await generatePhoto('photo-id', { size: 'one-inch', background: '438EDB', beauty: 0,
      outfit: 'dark-suit', outfitScale: 105, outfitX: 1, outfitY: -2 })
    expect(JSON.parse((fetch.mock.calls[1]![1] as RequestInit).body as string)).toMatchObject({ outfit: 'dark-suit', outfitScale: 105, outfitX: 1, outfitY: -2 })
    expect(result.saved).toBeNull()
  })
  it('uses server-issued CSRF token and preserves image body', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ engineAvailable: true, csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'session-token' }))
      .mockResolvedValueOnce(response({ id: 'photo-id', preview: null }))
    vi.stubGlobal('fetch', fetch)
    await openPhotoSession()
    const image = new Blob(['image'], { type: 'image/jpeg' })
    await uploadPhoto(image)
    const init = fetch.mock.calls[1]![1] as RequestInit
    expect(init.body).toBe(image)
    expect(init.credentials).toBe('same-origin')
    expect(new Headers(init.headers).get('X-CSRF-TOKEN')).toBe('account-token')
    expect(new Headers(init.headers).get('Content-Type')).toBe('image/jpeg')
  })
  it('uses A CSRF errors without automatically replaying a business request', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'ignored' }))
      .mockResolvedValueOnce(response(null, 403, 'CSRF_INVALID'))
    vi.stubGlobal('fetch', fetch); await openPhotoSession()
    await expect(generatePhoto('photo-id', { size: 'one-inch', background: 'FFFFFF', beauty: 0 })).rejects.toMatchObject({ code: 'CSRF_INVALID' })
    expect(fetch).toHaveBeenCalledTimes(2)
  })
  it('does not retry an inference failure or report successful preview', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'token' }))
      .mockResolvedValueOnce(response(null, 503, 'MODEL_UNAVAILABLE'))
    vi.stubGlobal('fetch', fetch)
    await openPhotoSession()
    await expect(generatePhoto('photo-id', { size: 'two-inch', background: '438EDB', beauty: 1 })).rejects.toMatchObject({ code: 'MODEL_UNAVAILABLE' })
    expect(fetch).toHaveBeenCalledTimes(2)
  })
})
