import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { computed } from 'vue'
import type { ExportView } from '../api/workspace'
import { PreviewController } from './preview'
import { apiFixture, deferred, exportFixture } from './fixtures.test-support'

const target = (revision = 'r1') => ({ resumeId: 'resume-1', versionId: 'version-1', revision })
function setup() {
  const api = apiFixture(), urls = { create: vi.fn(() => `blob:pdf-${Math.random()}`), revoke: vi.fn() }
  const preview = new PreviewController(api, async () => {}, urls)
  preview.setTarget(target()); return { api, urls, preview }
}
describe('saved PDF preview concurrency and failure behavior', () => {
  it('ignores late success from an older revision while preserving the new preview', async () => {
    const { api, preview } = setup(), old = deferred<ExportView>()
    api.export.mockReturnValueOnce(old.promise).mockResolvedValueOnce(exportFixture({ exportId: 'new', revision: 'r2' }))
    const oldRequest = preview.generate(); preview.setTarget(target('r2')); await preview.generate()
    const currentUrl = preview.state.url
    old.resolve(exportFixture({ exportId: 'old' })); await oldRequest
    expect(preview.state.successful?.exportId).toBe('new'); expect(preview.state.url).toBe(currentUrl)
    expect(api.pdf).toHaveBeenCalledTimes(1); expect(api.pdf).toHaveBeenCalledWith('resume-1', 'new')
  })
  it('ignores late blob delivery after changing the target or clearing the session', async () => {
    const { api, preview, urls } = setup(), blob = deferred<Blob>()
    api.pdf.mockReturnValueOnce(blob.promise)
    const pending = preview.generate()
    await vi.waitFor(() => expect(api.pdf).toHaveBeenCalled())
    preview.dispose(); blob.resolve(new Blob(['%PDF-old'])); await pending
    expect(preview.state.url).toBe(''); expect(preview.state.successful).toBeNull(); expect(urls.create).not.toHaveBeenCalled()
  })
  it('retains the prior artifact when a newer saved revision overflows', async () => {
    const { api, preview, urls } = setup()
    await preview.generate(); const previousUrl = preview.state.url
    preview.setTarget(target('r2'))
    api.export.mockResolvedValue(exportFixture({ exportId: 'failed', revision: 'r2', status: 'FAILED', errorCode: 'OVERFLOW', pdfSha256: null }))
    await preview.generate()
    expect(preview.state.url).toBe(previousUrl); expect(preview.state.successful?.revision).toBe('r1')
    expect(preview.matchesTarget).toBe(false); expect(preview.state.error).toContain('精简')
    expect(urls.revoke).not.toHaveBeenCalled()
  })
  it('reactively marks the prior PDF stale as soon as a new revision is saved', async () => {
    const { preview } = setup(); await preview.generate()
    const matches = computed(() => preview.matchesTarget)
    expect(matches.value).toBe(true)
    preview.setTarget(target('r2'))
    expect(matches.value).toBe(false)
  })
  it('allows an explicit retry after an interrupted worker and replaces the old artifact once successful', async () => {
    const { api, preview, urls } = setup()
    await preview.generate(); const oldUrl = preview.state.url
    preview.setTarget(target('r2'))
    api.export.mockResolvedValueOnce(exportFixture({ exportId: 'failed', revision: 'r2', status: 'FAILED', errorCode: 'WORKER_INTERRUPTED' }))
      .mockResolvedValueOnce(exportFixture({ exportId: 'restarted', revision: 'r2', status: 'QUEUED' }))
    api.exportStatus.mockResolvedValue(exportFixture({ exportId: 'restarted', revision: 'r2' }))
    await preview.generate(); expect(preview.state.error).toContain('重启')
    await preview.generate()
    expect(preview.matchesTarget).toBe(true); expect(preview.state.error).toBe('')
    expect(preview.state.successful?.exportId).toBe('restarted'); expect(urls.revoke).toHaveBeenCalledWith(oldUrl)
  })
  it('queries the exact saved revision and excludes candidates or other revisions from a cached listing', async () => {
    const { api, preview } = setup()
    api.exports.mockResolvedValue([exportFixture({ exportId: 'candidate', scope: 'CANDIDATE' }), exportFixture({ exportId: 'different', revision: 'r9' }), exportFixture({ exportId: 'right' })])
    await preview.existing()
    expect(api.exports).toHaveBeenCalledWith('resume-1', 'version-1', 'r1')
    expect(preview.state.successful?.exportId).toBe('right'); expect(api.pdf).toHaveBeenCalledTimes(1)
  })
  it('rejects mismatched export responses instead of displaying their content', async () => {
    const { api, preview } = setup()
    api.export.mockResolvedValue(exportFixture({ resumeId: 'another-resume' })); await preview.generate()
    expect(preview.state.successful).toBeNull(); expect(api.pdf).not.toHaveBeenCalled(); expect(preview.state.error).not.toBe('')
  })
  it('reauthorizes every download instead of handing out the retained browser blob', async () => {
    const { api, preview } = setup()
    await preview.generate()
    const expired = new ApiError(401, 'UNAUTHENTICATED', 'expired'); api.pdf.mockRejectedValueOnce(expired)
    await expect(preview.download()).rejects.toBe(expired)
    expect(api.pdf).toHaveBeenLastCalledWith('resume-1', 'export-1', true)
    expect(preview.state.url).toMatch(/^blob:/)
  })
  it('revokes private object URLs on resume change', async () => {
    const { preview, urls } = setup(); await preview.generate(); const old = preview.state.url
    preview.setTarget({ ...target(), resumeId: 'another-resume' })
    expect(urls.revoke).toHaveBeenCalledWith(old); expect(preview.state.successful).toBeNull(); expect(preview.state.url).toBe('')
  })
})
