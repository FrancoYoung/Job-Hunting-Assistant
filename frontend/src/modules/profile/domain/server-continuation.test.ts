import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { createServerGuestDraft, createContinuationResolution, transferIdFromQuery, continuationTasks, continuationTaskStatus } from './server-continuation'
import { clearLoginReceipt, loginReceiptKey, readLoginReceipt, saveLoginReceipt } from './login-receipt'
import { emptyProfile } from './profile'
import type { ContinuationReview, ProfileLoginReceipt } from '../api/types'

const fixedNow = Date.UTC(2030, 0, 1)
const expiry = new Date(fixedNow + 60000).toISOString()
const receipt: ProfileLoginReceipt = { receipt: 'fixture-login-receipt', expiresAt: expiry }
function profile(id = 'fictional-profile', revision = 0) { return { ...emptyProfile(), profileId: id, revision } }
function deferred<T>() { let resolve!: (value: T) => void; const promise = new Promise<T>(done => { resolve = done }); return { promise, resolve } }
function storage() {
  const values = new Map<string, string>()
  return { getItem: (key: string) => values.get(key) ?? null, setItem: (key: string, value: string) => { values.set(key, value) }, removeItem: (key: string) => { values.delete(key) } }
}
function guestFixture() {
  const identity = { status: 'GUEST', epoch: 1 }
  const local = { document: profile('local-draft', 2), dirty: false, saved: true, busy: false, externalChanged: false }
  const read = vi.fn(async () => profile('server-draft', 4))
  const save = vi.fn(async () => profile('server-draft', 5))
  const prepareLogin = vi.fn(async () => receipt)
  const storeReceipt = vi.fn()
  const model = createServerGuestDraft({ read, save, prepareLogin, storeReceipt, local: () => local, identity: () => identity })
  return { identity, local, read, save, prepareLogin, storeReceipt, model }
}
function review(completed = false, origin: 'PROFILE' | 'ACCOUNT' = 'PROFILE'): ContinuationReview {
  return { transferId: 'fixture-transfer', inspectionId: completed ? null : 'fixture-inspection', expiresAt: completed ? null : expiry,
    guest: profile('server-draft', 4), account: profile('account-draft', 1), completed, result: completed ? profile('account-draft', 2) : null, origin }
}
function resolutionFixture() {
  const identity = { authenticated: true, epoch: 1 }; let now = fixedNow
  const read = vi.fn(async () => review())
  const inspect = vi.fn(async () => review())
  const inspectAccount = vi.fn(async () => ({ transferId: 'fixture-transfer', inspectionId: 'fixture-inspection' }))
  const claim = vi.fn(async () => review())
  const sign = vi.fn(async () => ({ resolutionToken: 'fixture-resolution' }))
  const applyAccount = vi.fn(async () => ({ transferId: 'fixture-transfer', transferState: 'COMPLETED' as const }))
  const applyProfile = vi.fn(async () => review(true))
  const clearReceipt = vi.fn()
  const model = createContinuationResolution({ read, inspect, inspectAccount, claim, sign, applyAccount, applyProfile, clearReceipt, identity: () => identity, now: () => now })
  return { identity, read, inspect, inspectAccount, claim, sign, applyAccount, applyProfile, clearReceipt, model, expire: () => { now = fixedNow + 60001 } }
}

describe('server guest drafts', () => {
  it('reads the server revision before an explicit upload and leaves the local revision alone', async () => {
    const f = guestFixture(); const before = structuredClone(f.local.document)
    await f.model.upload(true); expect(f.save).not.toHaveBeenCalled()
    await f.model.inspect(); await f.model.upload(false); expect(f.save).not.toHaveBeenCalled()
    await f.model.upload(true)
    expect(f.save).toHaveBeenCalledExactlyOnceWith(before, 4)
    expect(f.model.state.reference).toEqual({ draftId: 'server-draft', revision: '5' })
    expect(f.local.document).toEqual(before)
  })
  it('ignores a late server preview when the identity changes', async () => {
    const f = guestFixture(); const request = deferred<ReturnType<typeof profile>>()
    f.read.mockImplementationOnce(() => request.promise)
    const inspecting = f.model.inspect(); f.identity.epoch++; f.identity.status = 'AUTHENTICATED'
    request.resolve(profile('server-draft', 4)); await inspecting
    expect(f.model.state.preview).toBeNull(); expect(f.model.state.error).toContain('身份或本机草稿已经变化')
  })
  it('does not upload unsaved edits or a changed local revision', async () => {
    const f = guestFixture(); await f.model.inspect(); f.local.dirty = true
    await f.model.upload(true); expect(f.save).not.toHaveBeenCalled()
    f.local.dirty = false; f.local.document.revision++
    await f.model.upload(true); expect(f.save).not.toHaveBeenCalled()
  })
  it('keeps local content and does not claim success on conflicts or dependency failures', async () => {
    const f = guestFixture(); await f.model.inspect()
    f.save.mockRejectedValueOnce(new ApiError(409, 'PROFILE_CONFLICT', 'fixture conflict'))
    await f.model.upload(true)
    expect(f.model.state.reference).toBeNull(); expect(f.model.state.error).toContain('重新读取')
    f.read.mockRejectedValueOnce(new ApiError(503, 'DEPENDENCY_NOT_READY', 'fixture unavailable'))
    await f.model.inspect(); expect(f.model.state.error).toContain('暂不可用'); expect(f.local.document.revision).toBe(2)
  })
  it('only stores an opaque login receipt after the saved server reference is prepared', async () => {
    const f = guestFixture(); await f.model.inspect(); await f.model.upload(true); await f.model.prepareLogin()
    expect(f.prepareLogin).toHaveBeenCalledExactlyOnceWith({ draftId: 'server-draft', revision: '5' })
    expect(f.storeReceipt).toHaveBeenCalledExactlyOnceWith(receipt)
    expect(f.model.state.receiptExpiresAt).toBe(expiry); expect(f.local.document.revision).toBe(2)
  })
  it('does not publish a login receipt into a different identity context', async () => {
    const f = guestFixture(); await f.model.inspect(); await f.model.upload(true)
    const request = deferred<ProfileLoginReceipt>(); f.prepareLogin.mockImplementationOnce(() => request.promise)
    const preparing = f.model.prepareLogin(); f.identity.status = 'AUTHENTICATED'; f.identity.epoch++
    request.resolve(receipt); await preparing
    expect(f.storeReceipt).not.toHaveBeenCalled(); expect(f.model.state.receiptExpiresAt).toBe('')
  })
})

describe('bounded login receipt storage', () => {
  it('stores only the opaque receipt and expiry, never the resume or identity', () => {
    const cache = storage()
    saveLoginReceipt(cache, { ...receipt, resume: 'private fictional body', guestId: 'not-allowed' } as ProfileLoginReceipt)
    expect(JSON.parse(cache.getItem(loginReceiptKey)!)).toEqual(receipt)
    expect(readLoginReceipt(cache)).toEqual(receipt)
  })
  it('preserves malformed storage and avoids clearing a newer receipt', () => {
    const cache = storage(); cache.setItem(loginReceiptKey, '{broken')
    expect(() => readLoginReceipt(cache)).toThrow('无法读取'); expect(cache.getItem(loginReceiptKey)).toBe('{broken')
    saveLoginReceipt(cache, receipt); clearLoginReceipt(cache, 'another-receipt'); expect(readLoginReceipt(cache)).toEqual(receipt)
    clearLoginReceipt(cache, receipt.receipt); expect(readLoginReceipt(cache)).toBeNull()
  })
})

describe('durable profile continuation review', () => {
  it('rejects route arrays and outside URLs without fetching a task', async () => {
    expect(transferIdFromQuery(['fixture-transfer'])).toBeNull(); expect(transferIdFromQuery('https://example.invalid')).toBeNull()
    const f = resolutionFixture(); await f.model.load(['fixture-transfer']); expect(f.read).not.toHaveBeenCalled()
  })
  it('binds only after an explicit claim and applies PROFILE tasks through B', async () => {
    const f = resolutionFixture(); await f.model.claim(receipt)
    expect(f.claim).toHaveBeenCalledExactlyOnceWith(receipt.receipt)
    await f.model.submit('MERGE', false); expect(f.sign).not.toHaveBeenCalled()
    await f.model.submit('MERGE', true)
    expect(f.sign).toHaveBeenCalledExactlyOnceWith('fixture-transfer', 'fixture-inspection', 'MERGE')
    expect(f.applyProfile).toHaveBeenCalledExactlyOnceWith('fixture-transfer', 'fixture-inspection', 'fixture-resolution')
    expect(f.applyAccount).not.toHaveBeenCalled(); expect(f.clearReceipt).toHaveBeenCalledExactlyOnceWith(receipt.receipt)
    expect(f.model.state.review?.completed).toBe(true)
  })
  it('applies ACCOUNT tasks through A without inventing a completed state or clearing another receipt', async () => {
    const f = resolutionFixture(); f.read.mockResolvedValue(review(false, 'ACCOUNT'))
    f.applyAccount.mockResolvedValueOnce({ transferId: 'fixture-transfer', transferState: 'RUNNING' } as never)
    await f.model.load('fixture-transfer', 'ACCOUNT'); await f.model.submit('REPLACE', true)
    expect(f.applyAccount).toHaveBeenCalledExactlyOnceWith('fixture-transfer', 'fixture-inspection', 'fixture-resolution')
    expect(f.applyProfile).not.toHaveBeenCalled(); expect(f.clearReceipt).not.toHaveBeenCalled()
    expect(f.model.state.review?.completed).toBe(false); expect(f.model.state.message).toContain('尚未确认完成')
  })
  it('requires a new explicit inspection when the saved inspection has expired', async () => {
    const f = resolutionFixture(); await f.model.load('fixture-transfer'); f.expire()
    await f.model.submit('MERGE', true); expect(f.sign).not.toHaveBeenCalled()
    await f.model.inspect(); expect(f.inspect).toHaveBeenCalledExactlyOnceWith('fixture-transfer')
    expect(f.applyProfile).not.toHaveBeenCalled()
    expect(f.inspectAccount).not.toHaveBeenCalled()
  })
  it('reinspects ACCOUNT tasks through A and then reads the matching B snapshot', async () => {
    const f = resolutionFixture(); f.read.mockResolvedValue(review(false, 'ACCOUNT'))
    await f.model.load('fixture-transfer', 'ACCOUNT'); f.read.mockClear()
    await f.model.inspect()
    expect(f.inspectAccount).toHaveBeenCalledExactlyOnceWith('fixture-transfer')
    expect(f.read).toHaveBeenCalledExactlyOnceWith('fixture-transfer')
    expect(f.inspectAccount.mock.invocationCallOrder[0]).toBeLessThan(f.read.mock.invocationCallOrder[0]!)
    expect(f.inspect).not.toHaveBeenCalled(); expect(f.applyAccount).not.toHaveBeenCalled(); expect(f.applyProfile).not.toHaveBeenCalled()
    expect(f.model.state.review?.origin).toBe('ACCOUNT')
  })
  it('does not adopt a B review whose inspection differs from the latest A result', async () => {
    const f = resolutionFixture(); f.read.mockResolvedValue(review(false, 'ACCOUNT'))
    await f.model.load('fixture-transfer', 'ACCOUNT')
    f.inspectAccount.mockResolvedValueOnce({ transferId: 'fixture-transfer', inspectionId: 'another-inspection' })
    await f.model.inspect()
    expect(f.model.state.error).toContain('尚未一致'); expect(f.inspect).not.toHaveBeenCalled()
    expect(f.applyAccount).not.toHaveBeenCalled(); expect(f.sign).not.toHaveBeenCalled()
  })
  it('does not submit a signed choice after the account identity changes', async () => {
    const f = resolutionFixture(); await f.model.claim(receipt)
    const request = deferred<{ resolutionToken: string }>(); f.sign.mockImplementationOnce(() => request.promise)
    const submitting = f.model.submit('MERGE', true); f.identity.epoch++
    request.resolve({ resolutionToken: 'fixture-resolution' }); await submitting
    expect(f.applyProfile).not.toHaveBeenCalled(); expect(f.clearReceipt).not.toHaveBeenCalled()
  })
  it('does not fabricate completion on a conflict and retains the login receipt', async () => {
    const f = resolutionFixture(); await f.model.claim(receipt)
    f.applyProfile.mockRejectedValueOnce(new ApiError(409, 'PROFILE_CONFLICT', 'fixture conflict'))
    await f.model.submit('REPLACE', true)
    expect(f.model.state.review?.completed).toBe(false); expect(f.clearReceipt).not.toHaveBeenCalled()
    expect(f.model.state.error).toContain('重新读取')
  })
  it('accepts completed reviews without an inspection and never replays apply', async () => {
    const f = resolutionFixture(); f.claim.mockResolvedValueOnce(review(true))
    await f.model.claim(receipt); await f.model.submit('MERGE', true)
    expect(f.clearReceipt).toHaveBeenCalledExactlyOnceWith(receipt.receipt)
    expect(f.sign).not.toHaveBeenCalled(); expect(f.applyProfile).not.toHaveBeenCalled()
  })
})

describe('owned continuation task metadata', () => {
  it('retains expired owned tasks for explicit recovery and exposes only metadata', () => {
    const tasks = continuationTasks([{ transferId: 'fixture-transfer', inspectionId: 'expired-inspection', expiresAt: new Date(fixedNow - 1).toISOString(),
      completed: false, origin: 'PROFILE', receipt: 'must-not-leak', body: 'private fictional body' }])
    expect(tasks).toEqual([{ transferId: 'fixture-transfer', inspectionId: 'expired-inspection', expiresAt: new Date(fixedNow - 1).toISOString(), completed: false, origin: 'PROFILE' }])
    expect(continuationTaskStatus(tasks[0]!, fixedNow)).toBe('需重新检查')
    expect(continuationTaskStatus({ ...tasks[0]!, completed: true }, fixedNow)).toBe('已完成')
    expect(continuationTaskStatus({ ...tasks[0]!, expiresAt: expiry }, fixedNow)).toBe('待确认迁移')
  })
  it('rejects malformed task lists and unsafe route references', () => {
    expect(() => continuationTasks({ items: [] })).toThrow('响应无效')
    expect(() => continuationTasks([{ transferId: 'https://example.invalid', inspectionId: null, expiresAt: null, completed: false, origin: 'PROFILE' }])).toThrow('响应无效')
    expect(() => continuationTasks([{ transferId: 'fixture-transfer', inspectionId: null, expiresAt: 'invalid', completed: false, origin: 'PROFILE' }])).toThrow('响应无效')
  })
})
