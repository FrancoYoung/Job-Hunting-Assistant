import { configureRequestSecurity } from '@/shared/api/http'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { openCopilotSession } from './copilot'
import { createScore, getScorePanel, optimizeScore, listScores } from './score'
const response = (data: unknown, status = 200, code = 'OK') => new Response(JSON.stringify({ code, message: code, data }), { status })
beforeEach(() => configureRequestSecurity({ getCsrfToken: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'account-token' }), getContext: () => 1, onError: () => {} }))
afterEach(() => { vi.unstubAllGlobals(); configureRequestSecurity(null) })
describe('resume scoring', () => {
  it('reads the saved version and pins it when scoring within the original conversation', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ versionId: 'v4', revision: 'revision-4', reports: [] }))
      .mockResolvedValueOnce(response({ baseVersionId: 'v4' }))
    vi.stubGlobal('fetch', fetch)
    const saved = await getScorePanel('c/1')
    expect(fetch.mock.calls[0]![0]).toBe('/api/ai-tools/copilot/conversations/c%2F1/score-panel')
    await createScore('c/1', { requestId: 'q1', externalProcessingConsent: true,
      expectedVersionId: saved.versionId, expectedRevision: saved.revision })
    expect(fetch.mock.calls[1]![0]).toBe('/api/ai-tools/copilot/conversations/c%2F1/scores')
    expect(JSON.parse(fetch.mock.calls[1]![1].body)).toEqual({ requestId: 'q1', externalProcessingConsent: true,
      expectedVersionId: 'v4', expectedRevision: 'revision-4' })
  })
  it('sends selected target and stable request ID with CSRF and never a provider key', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'token' })).mockResolvedValueOnce(response({ overall: 61, targetStatus: 'NO_TARGET' }))
    vi.stubGlobal('fetch', fetch); await openCopilotSession()
    const result = await createScore('c1', { requestId: 'q1', externalProcessingConsent: true })
    const init = fetch.mock.calls[1]![1] as RequestInit
    expect(JSON.parse(init.body as string)).toEqual({ requestId: 'q1', externalProcessingConsent: true })
    expect(new Headers(init.headers).get('X-CSRF-TOKEN')).toBe('account-token'); expect(new Headers(init.headers).has('Authorization')).toBe(false)
    expect(result.targetStatus).toBe('NO_TARGET')
  })
  it('never makes up a score or automatically retries when the key is blank', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'token' })).mockResolvedValueOnce(response(null, 503, 'AI_NOT_CONFIGURED'))
    vi.stubGlobal('fetch', fetch); await openCopilotSession()
    await expect(createScore('c1', { requestId: 'q1', externalProcessingConsent: true })).rejects.toMatchObject({ code: 'AI_NOT_CONFIGURED' })
    expect(fetch).toHaveBeenCalledTimes(2)
  })
  it('hands off only server-issued score and suggestion IDs, not modified candidate text', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'token' }))
      .mockResolvedValueOnce(response({ id: 'new-conversation', state: 'OPEN', scoreOrigin: { scoreId: 'score1', suggestionId: 's1' }, result: null }))
    vi.stubGlobal('fetch', fetch); await openCopilotSession()
    const result = await optimizeScore('score1', 's1', 'h1')
    expect(fetch.mock.calls[1]![0]).toBe('/api/ai-tools/copilot/scores/score1/suggestions/s1/conversation')
    expect(JSON.parse((fetch.mock.calls[1]![1] as RequestInit).body as string)).toEqual({ requestId: 'h1' })
    expect(result.result).toBeNull(); expect(result.scoreOrigin?.scoreId).toBe('score1')
  })
  it('propagates invalidated versions and encodes context IDs', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response(null, 409, 'STALE_SCORE'))
    vi.stubGlobal('fetch', fetch)
    await expect(listScores('c/1')).rejects.toMatchObject({ code: 'STALE_SCORE' })
    expect(fetch.mock.calls[0]![0]).toBe('/api/ai-tools/copilot/conversations/c%2F1/scores')
  })
})
