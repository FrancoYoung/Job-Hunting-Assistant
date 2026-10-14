import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ContinuationContext, FlowIntent, ProfileTransfer } from './api/types'

const intentId = '11111111-1111-4111-8111-111111111111'
const transferId = '22222222-2222-4222-8222-222222222222'
const context: ContinuationContext = { routeName: 'ResumeEditorPage', action: 'GENERATE_RESUME', draftId: 'draft-demo', draftRevision: '版本:一', targetId: 'target-demo', targetRevision: ' target revision ' }
const flow: FlowIntent = { ...context, intentId, intentState: 'WAITING_LOGIN', transferId: null, transferState: null, targetState: 'PENDING', contextVersion: 1,
  expiresAt: '2030-01-01T10:00:00Z', targetDisplayName: '示例岗位', profileId: null, profileRevision: null, readyRoute: null }
function response(data: unknown, status = 200, code = 'OK') { return new Response(JSON.stringify({ code, message: code, data }), { status }) }
beforeEach(() => vi.resetModules())
afterEach(() => vi.unstubAllGlobals())

describe('public continuation bridge', () => {
  it('creates with exact references and returns only an opaque navigation context', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(response({ token: 'csrf-demo', headerName: 'X-CSRF-TOKEN' }))
      .mockResolvedValueOnce(response({ kind: 'GUEST', user: null, guestAvailable: true }))
      .mockResolvedValueOnce(response(flow, 201))
    vi.stubGlobal('fetch', fetchMock)
    const { startContinuation } = await import('./continuation')
    const result = await startContinuation({ ...context, userId: 'spoofed', experience: 'not allowed' } as ContinuationContext)
    expect(JSON.parse((fetchMock.mock.calls[2][1] as RequestInit).body as string)).toEqual(context)
    expect(result.location).toEqual({ name: 'AccountPage', query: { intentId } })
    expect(new Headers((fetchMock.mock.calls[2][1] as RequestInit).headers).get('X-CSRF-TOKEN')).toBe('csrf-demo')
  })

  it('does not return a successful entry when dependencies reject creation', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(response({ token: 'csrf-demo', headerName: 'X-CSRF-TOKEN' }))
      .mockResolvedValueOnce(response({ kind: 'GUEST', user: null, guestAvailable: true }))
      .mockResolvedValueOnce(response(null, 503, 'DEPENDENCY_NOT_READY')))
    const { startContinuation } = await import('./continuation')
    const { useAccountSession } = await import('./session')
    await expect(startContinuation(context)).rejects.toMatchObject({ code: 'DEPENDENCY_NOT_READY' })
    expect(useAccountSession().status.value).toBe('GUEST')
  })

  it('passes the exact resolution token supplied by B without inventing a choice or storing it', async () => {
    const transfer: ProfileTransfer = { transferId, transferState: 'RUNNING', inspectionState: 'CONFLICT', inspectionId: 'inspection-demo',
      inspectionExpiresAt: '2030-01-01T10:00:00Z', conflictSummary: null, allowedActions: [], profileId: null, profileRevision: null,
      retryAllowed: false, attemptCount: 1, errorCode: null }
    const fetchMock = vi.fn().mockResolvedValueOnce(response({ token: 'csrf-demo', headerName: 'X-CSRF-TOKEN' }))
      .mockResolvedValueOnce(response(transfer, 202))
    vi.stubGlobal('fetch', fetchMock)
    const { applyContinuationResolution } = await import('./continuation')
    await applyContinuationResolution(transferId, 'inspection-demo', ' B validated token ')
    expect(JSON.parse((fetchMock.mock.calls[1][1] as RequestInit).body as string)).toEqual({ inspectionId: 'inspection-demo', resolutionToken: ' B validated token ' })
    expect(fetchMock.mock.calls[1][0]).toBe(`/api/account/transfers/${transferId}/apply`)
  })
})
