import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { GenerationController } from './generation'
import type { GenerationCapabilities, GenerationTask } from '../api/generation'
import { deferred } from './fixtures.test-support'

const ready: GenerationCapabilities = { sourceReady: true, modelReady: true, validatorReady: true, ready: true, blockers: [] }
const task = (status: GenerationTask['status'] = 'QUEUED', overrides: Partial<GenerationTask> = {}): GenerationTask => ({
  taskId: 'task-1', resumeId: 'resume-1', targetId: 'target-1', status, contentStatus: 'NOT_SAVED', pdfStatus: 'NOT_REQUESTED',
  errorCode: null, versionId: null, revision: null, exportId: null, createdAt: '2026-10-29T00:00:00Z', updatedAt: '2026-10-29T00:00:00Z', ...overrides,
})
const success = () => task('SUCCEEDED', { contentStatus: 'SAVED', pdfStatus: 'SUCCEEDED', versionId: 'version-1', revision: 'revision-1', exportId: 'export-1' })
function fixture() {
  const api = { capabilities: vi.fn().mockResolvedValue(ready), start: vi.fn().mockResolvedValue(success()), get: vi.fn().mockResolvedValue(success()) }
  let operation = 0
  const received = vi.fn()
  const controller = new GenerationController(api, async () => {}, () => `operation-${++operation}`, received)
  return { api, controller, received }
}
describe('first generation controller', () => {
  it('fails closed when dependencies are unavailable without blocking manual editing', async () => {
    const { api, controller } = fixture()
    api.capabilities.mockResolvedValue({ ...ready, validatorReady: false, ready: false, blockers: ['VALIDATOR_UNAVAILABLE'] })
    await controller.load('resume-1'); controller.state.targetId = 'target-1'; await controller.submit()
    expect(api.start).not.toHaveBeenCalled(); expect(controller.state.task).toBeNull()
    expect(controller.state.capabilities?.ready).toBe(false)
  })
  it('keeps the same operation on an ambiguous start failure and never sends local biography', async () => {
    const { api, controller } = fixture()
    api.start.mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR', 'lost'))
    await controller.load('resume-1'); controller.state.targetId = 'target-1'; await controller.submit()
    expect(controller.pendingRequest).toBe(true); expect(controller.state.error).toContain('重新检查')
    await controller.submit()
    expect(api.start.mock.calls).toEqual([['resume-1', 'operation-1', 'target-1'], ['resume-1', 'operation-1', 'target-1']])
    expect(controller.state.task?.status).toBe('SUCCEEDED')
  })
  it('explicit retry of a terminal failed task uses a new operation', async () => {
    const { api, controller } = fixture()
    api.start.mockResolvedValueOnce(task('FAILED', { errorCode: 'FACT_VALIDATION_FAILED' }))
    await controller.load('resume-1'); controller.state.targetId = 'target-1'; await controller.submit()
    expect(controller.state.error).toContain('没有写入正式简历')
    await controller.submit(true)
    expect(api.start.mock.calls[1]).toEqual(['resume-1', 'operation-2', 'target-1'])
  })
  it('retains the target but unlocks correction after a definitive request rejection', async () => {
    const { api, controller } = fixture()
    api.start.mockRejectedValueOnce(new ApiError(404, 'RESOURCE_NOT_FOUND', 'untrusted backend details'))
    await controller.load('resume-1'); controller.state.targetId = 'target-missing'; await controller.submit()
    expect(controller.pendingRequest).toBe(false); expect(controller.state.targetId).toBe('target-missing')
    expect(controller.state.error).not.toContain('untrusted')
    controller.state.targetId = 'target-1'; await controller.submit()
    expect(api.start.mock.calls[1]).toEqual(['resume-1', 'operation-2', 'target-1'])
  })
  it('separates saved content from PDF failure and never restarts model work for saved results', async () => {
    const { api, controller } = fixture()
    api.start.mockResolvedValue(task('PDF_PENDING', { contentStatus: 'SAVED', pdfStatus: 'RUNNING', versionId: 'version-1', revision: 'revision-1', exportId: 'export-1' }))
    api.get.mockResolvedValue(task('SAVED_PDF_FAILED', { contentStatus: 'SAVED', pdfStatus: 'FAILED', errorCode: 'OVERFLOW', versionId: 'version-1', revision: 'revision-1', exportId: 'export-1' }))
    await controller.load('resume-1'); controller.state.targetId = 'target-1'; await controller.submit()
    expect(controller.state.task).toMatchObject({ status: 'SAVED_PDF_FAILED', contentStatus: 'SAVED', errorCode: 'OVERFLOW' })
    await controller.submit(true); expect(api.start).toHaveBeenCalledOnce()
  })
  it('does not invent success for a missing PDF or wrong task identity', async () => {
    const { api, controller, received } = fixture()
    api.start.mockResolvedValue(task('SUCCEEDED', { contentStatus: 'SAVED', versionId: 'version-1', revision: 'revision-1' }))
    await controller.load('resume-1'); controller.state.targetId = 'target-1'; await controller.submit()
    expect(controller.state.task).toBeNull(); expect(received).not.toHaveBeenCalled()
    api.start.mockResolvedValue(success()); api.start.mockResolvedValueOnce({ ...success(), resumeId: 'other-resume' })
    await controller.submit(); expect(controller.state.task).toBeNull(); expect(received).not.toHaveBeenCalled()
  })
  it('survives page reload with capability and exact task status loaded together', async () => {
    const { api, controller } = fixture()
    await controller.load('resume-1', 'task-1')
    expect(controller.state.capabilities).toEqual(ready)
    expect(controller.state.task).toEqual(success()); expect(controller.state.targetId).toBe('target-1')
    expect(api.start).not.toHaveBeenCalled(); expect(api.get).toHaveBeenCalledWith('resume-1', 'task-1')
  })
  it('ignores late reads and start receipts after account or resume changes', async () => {
    const { api, controller, received } = fixture(), caps = deferred<GenerationCapabilities>(), start = deferred<GenerationTask>()
    api.capabilities.mockReturnValueOnce(caps.promise)
    const old = controller.load('resume-1'); await controller.load('resume-2')
    caps.resolve({ ...ready, ready: false }); await old
    expect(controller.state.capabilities?.ready).toBe(true)
    await controller.load('resume-1'); controller.state.targetId = 'target-1'; api.start.mockReturnValue(start.promise)
    const sending = controller.submit(); controller.clear(); start.resolve(success()); await sending
    expect(controller.state.task).toBeNull(); expect(controller.state.targetId).toBe(''); expect(received).not.toHaveBeenCalled()
  })
  it('does not issue duplicate start requests while a submission or poll is running', async () => {
    const { api, controller } = fixture(), start = deferred<GenerationTask>()
    await controller.load('resume-1'); controller.state.targetId = 'target-1'; api.start.mockReturnValue(start.promise)
    const sending = controller.submit(); await controller.submit(true)
    expect(api.start).toHaveBeenCalledOnce(); start.resolve(success()); await sending
  })
  it('rejects mismatched polling responses and preserves the last known task on transport failure', async () => {
    const { api, controller } = fixture()
    await controller.load('resume-1'); controller.state.targetId = 'target-1'
    api.start.mockResolvedValue(task()); api.get.mockResolvedValue({ ...success(), taskId: 'other-task' })
    await controller.submit(); expect(controller.state.task?.status).toBe('QUEUED'); expect(controller.state.error).not.toBe('')
    api.get.mockRejectedValue(new ApiError(0, 'NETWORK_ERROR', 'lost'))
    await controller.check(); expect(controller.state.task?.taskId).toBe('task-1')
  })
})
