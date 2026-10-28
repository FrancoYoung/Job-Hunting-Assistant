import { beforeEach, describe, expect, it, vi } from 'vitest'
import { request } from '@/shared/api/http'
import { readServerGuestDraft, saveServerGuestDraft, prepareProfileLogin, claimProfileContinuation, readContinuationReview,
  inspectProfileContinuation, createContinuationResolution, applyProfileContinuation, inspectAccountProfileContinuation, readProfileContinuations } from './client'
import { emptyProfile } from '../domain/profile'

vi.mock('@/shared/api/http', () => ({ request: vi.fn() }))
const call = vi.mocked(request)
beforeEach(() => { call.mockReset() })
describe('B continuation HTTP contracts', () => {
  it('reads before saving a document with only its expected server revision', async () => {
    const doc = emptyProfile(); await readServerGuestDraft(); await saveServerGuestDraft(doc, 3)
    expect(call.mock.calls[0]).toEqual(['/api/profile/guest-draft'])
    expect(call.mock.calls[1]).toEqual(['/api/profile/guest-draft', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ expectedRevision: 3, document: doc }) }])
  })
  it('prepares a login receipt with references only and claims without browser owner IDs', async () => {
    await prepareProfileLogin({ draftId: 'draft-id', revision: '4', userId: 'spoofed' } as never)
    await claimProfileContinuation('fixture-receipt')
    expect(JSON.parse(call.mock.calls[0]![1]!.body as string)).toEqual({ draftId: 'draft-id', revision: '4' })
    expect(JSON.parse(call.mock.calls[1]![1]!.body as string)).toEqual({ receipt: 'fixture-receipt' })
    expect(call.mock.calls[1]![0]).toBe('/api/profile/continuation/claim')
  })
  it('uses encoded resource paths and distinct inspection/sign/apply operations', async () => {
    await readContinuationReview('transfer/id'); await inspectProfileContinuation('transfer/id')
    await createContinuationResolution('transfer/id', 'inspection', 'REPLACE')
    await applyProfileContinuation('transfer/id', 'inspection', 'fixture-resolution')
    expect(call.mock.calls.map(args => args[0])).toEqual(['/api/profile/continuation/transfer%2Fid', '/api/profile/continuation/transfer%2Fid/inspect',
      '/api/profile/continuation/transfer%2Fid/resolution', '/api/profile/continuation/transfer%2Fid/apply'])
    expect(JSON.parse(call.mock.calls[2]![1]!.body as string)).toEqual({ inspectionId: 'inspection', strategy: 'REPLACE' })
    expect(JSON.parse(call.mock.calls[3]![1]!.body as string)).toEqual({ inspectionId: 'inspection', resolutionToken: 'fixture-resolution' })
  })
  it('uses A strict-body inspect for ACCOUNT tasks and a separate read-only owned list', async () => {
    await inspectAccountProfileContinuation('account/transfer'); await readProfileContinuations()
    expect(call.mock.calls[0]).toEqual(['/api/account/transfers/account%2Ftransfer/inspect', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}',
    }])
    expect(call.mock.calls[1]).toEqual(['/api/profile/continuations'])
  })
})
