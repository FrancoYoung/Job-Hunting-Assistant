import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { PhotoController } from './photos'
import { deferred, receiptFixture, savedFixture } from './fixtures.test-support'
function fixture() {
  const options = { ready: true, items: [{ assetId: 'photo-1', sha256: 'photo-sha-1', label: '可选照片', widthPx: 300, heightPx: 400 }, { assetId: 'photo-2', sha256: 'photo-sha-2', label: '另一照片', widthPx: 300, heightPx: 400 }] }
  const api = { options: vi.fn().mockResolvedValue(options), file: vi.fn().mockResolvedValue(new Blob(['png'], { type: 'image/png' })), apply: vi.fn().mockResolvedValue(receiptFixture()) }
  const urls = { create: vi.fn(() => 'blob:photo'), revoke: vi.fn() }, photos = new PhotoController(api, () => 'photo-operation', urls)
  photos.setContext(savedFixture(), false); return { api, urls, photos }
}
describe('explicit trusted photo selection', () => {
  it('does not select or apply a photo merely by listing options', async () => {
    const { api, photos } = fixture(); await photos.load(); await photos.apply()
    expect(photos.state.selected).toBe(''); expect(api.file).not.toHaveBeenCalled(); expect(api.apply).not.toHaveBeenCalled()
  })
  it('fails closed for unavailable providers and unknown option IDs', async () => {
    const { api, photos } = fixture(); api.options.mockResolvedValueOnce({ ready: false, items: [] }); await photos.load(); await photos.select('photo-1')
    await photos.load(); await photos.select('arbitrary-private-id'); expect(api.file).not.toHaveBeenCalled(); expect(api.apply).not.toHaveBeenCalled()
  })
  it('requires explicit application on a clean saved base and posts only trusted identifiers', async () => {
    const { api, photos } = fixture(); await photos.load(); await photos.select('photo-1'); expect(api.apply).not.toHaveBeenCalled()
    photos.setContext(savedFixture(), true); await photos.apply(); expect(api.apply).not.toHaveBeenCalled()
    photos.setContext(savedFixture(), false); await photos.apply()
    expect(api.file).toHaveBeenCalledWith('resume-1', 'photo-1', 'photo-sha-1')
    expect(api.apply).toHaveBeenCalledWith('resume-1', { operationId: 'photo-operation', expectedVersionId: 'version-1', expectedRevision: 'r1', assetId: 'photo-1', expectedSha256: 'photo-sha-1' })
  })
  it('reuses the operation after an uncertain apply failure and preserves the selected preview', async () => {
    const { api, photos } = fixture(); await photos.load(); await photos.select('photo-1'); api.apply.mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR', 'lost'))
    await photos.apply(); expect(photos.state.url).toBe('blob:photo'); await photos.apply()
    expect(api.apply.mock.calls[1]).toEqual(api.apply.mock.calls[0]); expect(photos.state.receipt?.revision).toBe('r2')
  })
  it('ignores a late image for an older selection and revokes private URLs on clear', async () => {
    const { api, urls, photos } = fixture(), late = deferred<Blob>(); await photos.load(); api.file.mockReturnValueOnce(late.promise)
    const first = photos.select('photo-1'); await photos.select('photo-2'); late.resolve(new Blob(['old'])); await first
    expect(photos.state.selected).toBe('photo-2'); expect(urls.create).toHaveBeenCalledOnce(); photos.clear(); expect(urls.revoke).toHaveBeenCalledWith('blob:photo')
  })
  it('ignores late options and apply receipts after account or saved-base changes', async () => {
    const { api, photos } = fixture(), late = deferred<ReturnType<typeof receiptFixture>>()
    await photos.load(); await photos.select('photo-1'); api.apply.mockReturnValue(late.promise)
    const applying = photos.apply(); photos.setContext(savedFixture('r3'), false); late.resolve(receiptFixture()); await applying
    expect(photos.state.receipt).toBeNull(); expect(photos.state.selected).toBe(''); expect(photos.state.url).toBe('')
  })
  it('invalidates selection when a list refresh reveals changed bytes behind the same asset ID', async () => {
    const { api, photos } = fixture(); await photos.load(); await photos.select('photo-1')
    api.options.mockResolvedValue({ ready: true, items: [{ assetId: 'photo-1', sha256: 'new-sha', label: '照片', widthPx: 300, heightPx: 400 }] })
    await photos.load(); await photos.apply(); expect(photos.state.selected).toBe(''); expect(photos.state.url).toBe(''); expect(api.apply).not.toHaveBeenCalled()
  })
})
