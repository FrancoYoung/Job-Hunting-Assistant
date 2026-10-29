import { describe, expect, it, vi } from 'vitest'
import type { ExportView } from '../api/workspace'
import { CandidatePreviewController } from './candidatePreview'
import { deferred, exportFixture } from './fixtures.test-support'
const target = { resumeId: 'resume-1', taskId: 'candidate-1', baseVersionId: 'version-1', baseRevision: 'r1' }
function fixture() {
  const api = { candidateExport: vi.fn().mockResolvedValue(exportFixture({ scope: 'CANDIDATE' })), exportStatus: vi.fn(), candidatePdf: vi.fn().mockResolvedValue(new Blob(['%PDF-candidate'])) }
  const urls = { create: vi.fn(() => 'blob:temporary'), revoke: vi.fn() }, preview = new CandidatePreviewController(api, async () => {}, urls)
  preview.setTarget(target); return { api, urls, preview }
}
describe('temporary candidate PDF isolation', () => {
  it('uses only the candidate endpoint and provides no formal download action', async () => {
    const { api, preview } = fixture(); await preview.generate()
    expect(api.candidateExport).toHaveBeenCalledWith('resume-1', 'candidate-1'); expect(api.candidatePdf).toHaveBeenCalledWith('resume-1', 'export-1')
    expect(preview.state.url).toBe('blob:temporary'); expect('download' in preview).toBe(false)
  })
  it('rejects a formal PDF returned in place of the candidate', async () => {
    const { api, preview } = fixture(); api.candidateExport.mockResolvedValue(exportFixture({ scope: 'SAVED' })); await preview.generate()
    expect(api.candidatePdf).not.toHaveBeenCalled(); expect(preview.state.url).toBe('')
  })
  it('rejects polling that swaps the export identity even when the base revision is identical', async () => {
    const { api, preview } = fixture(); api.candidateExport.mockResolvedValue(exportFixture({ scope: 'CANDIDATE', status: 'RUNNING' }))
    api.exportStatus.mockResolvedValue(exportFixture({ scope: 'CANDIDATE', exportId: 'another-candidate-export' })); await preview.generate()
    expect(api.candidatePdf).not.toHaveBeenCalled(); expect(preview.state.error).not.toBe('')
  })
  it('drops late private blobs and revokes preview URLs when the candidate or account changes', async () => {
    const { api, urls, preview } = fixture(); await preview.generate(); preview.setTarget({ ...target, taskId: 'candidate-2' })
    expect(urls.revoke).toHaveBeenCalledWith('blob:temporary')
    const late = deferred<Blob>(); api.candidatePdf.mockReturnValue(late.promise)
    const work = preview.generate(); await vi.waitFor(() => expect(api.candidatePdf).toHaveBeenCalledTimes(2))
    preview.clear(); late.resolve(new Blob(['private'])); await work; expect(urls.create).toHaveBeenCalledOnce(); expect(preview.state.url).toBe('')
  })
})
