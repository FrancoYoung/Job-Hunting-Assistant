import { describe, expect, it, vi } from 'vitest'
import { blankResumeVersion, deferredResumeCreation } from './blankDraft'
import type { ResumeCreate, ResumeView } from '../api/types'

const result: ResumeView = { id: 'saved', name: '简历', currentVersionId: 'v1', revision: 1, versions: [], storageMode: 'MYSQL' }
function body(): Omit<ResumeCreate, 'requestId'> {
  const version = blankResumeVersion('technical')
  version.contact.name = '测试同学'
  return { name: ' 测试简历 ', targetId: 'target', factIds: ['f1'], language: 'en', design: version.design, contact: version.contact }
}
describe('deferred blank resume', () => {
  it('enters a template without creating a server record or copying catalog examples', () => {
    const create = vi.fn(), draft = blankResumeVersion('sidebar')
    deferredResumeCreation(create)
    expect(create).not.toHaveBeenCalled()
    expect(draft.design.templateId).toBe('sidebar')
    expect(draft.id).toBe('')
    expect(draft.snapshot.sections).toEqual([])
    expect(Object.values(draft.contact).every(v => v === '')).toBe(true)
    expect(blankResumeVersion('untrusted').design.templateId).toBe('minimal')
  })
  it('refuses an empty body and preserves metadata on first real addition', async () => {
    const create = vi.fn().mockResolvedValue(result), state = deferredResumeCreation(create)
    await expect(state.submit({ ...body(), factIds: [] })).rejects.toThrow('经历')
    await expect(state.submit({ ...body(), name: ' ' })).rejects.toThrow('名称')
    expect(create).not.toHaveBeenCalled()
    expect(await state.submit(body())).toEqual(result)
    expect(create).toHaveBeenCalledWith(expect.objectContaining({ ...body(), name: '测试简历', requestId: expect.any(String) }))
    expect(state.pending.value).toBeNull()
  })
  it('deduplicates clicks and retries an uncertain save with the exact same payload', async () => {
    let reject!: (e: Error) => void
    const create = vi.fn().mockImplementationOnce(() => new Promise((_, no) => { reject = no })).mockResolvedValue(result)
    const state = deferredResumeCreation(create), source = body()
    const first = state.submit(source)
    expect(await state.submit(body())).toBeNull()
    source.factIds.push('f2'); source.design.color = '#ffffff'; source.contact!.name = '改名'
    reject(new Error('connection lost after commit'))
    await expect(first).rejects.toThrow('connection lost')
    expect(state.pending.value).not.toBeNull()
    expect(await state.submit()).toEqual(result)
    expect(create).toHaveBeenCalledTimes(2)
    expect(create.mock.calls[1]![0]).toEqual(create.mock.calls[0]![0])
    expect(create.mock.calls[1]![0].factIds).toEqual(['f1'])
    expect(create.mock.calls[1]![0].contact.name).toBe('测试同学')
  })
  it('allows correcting a definite rejection but retains a conflicting receipt for reconciliation', async () => {
    const create = vi.fn().mockRejectedValueOnce({ status: 400 }).mockRejectedValueOnce({ status: 409 })
    const state = deferredResumeCreation(create)
    await expect(state.submit(body())).rejects.toEqual({ status: 400 })
    expect(state.pending.value).toBeNull()
    await expect(state.submit(body())).rejects.toEqual({ status: 409 })
    expect(state.pending.value).not.toBeNull()
  })
  it('releases the intent only for an explicit source rejection and resubmits updated revisions', async () => {
    const conflict = { status: 409, code: 'RESUME_SOURCE_CHANGED' }
    const create = vi.fn().mockRejectedValueOnce(conflict).mockResolvedValue(result)
    const state = deferredResumeCreation(create)
    await expect(state.submit({ ...body(), expectedProfileRevision: '1' })).rejects.toEqual(conflict)
    expect(state.pending.value).toBeNull()
    await state.submit({ ...body(), expectedProfileRevision: '2' })
    expect(create.mock.calls[1]![0].requestId).not.toEqual(create.mock.calls[0]![0].requestId)
    expect(create.mock.calls[1]![0].expectedProfileRevision).toBe('2')
  })
  it('discards a late response after leaving the draft or changing identity', async () => {
    let resolve!: (v: ResumeView) => void
    const create = vi.fn(() => new Promise<ResumeView>(yes => { resolve = yes }))
    const state = deferredResumeCreation(create), first = state.submit(body())
    state.reset(); resolve(result)
    expect(await first).toBeNull()
    expect(state.pending.value).toBeNull()
    expect(state.saving.value).toBe(false)
  })
})
