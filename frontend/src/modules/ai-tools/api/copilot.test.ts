import { configureRequestSecurity } from '@/shared/api/http'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { openCopilotSession, sendCopilotMessage, endCopilot, getProposal, listConversations } from './copilot'
const response = (data: unknown, status = 200, code = 'OK') => new Response(JSON.stringify({ code, message: code, data }), { status })
beforeEach(() => configureRequestSecurity({ getCsrfToken: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'account-token' }), getContext: () => 1, onError: () => {} }))
afterEach(() => { vi.unstubAllGlobals(); configureRequestSecurity(null) })
describe('copilot workflow requests', () => {
  it('loads account history without caller-supplied ownership or AI processing', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response([{ id: 'c1', title: '项目经历', state: 'ENDED' }]))
    vi.stubGlobal('fetch', fetch)
    expect(await listConversations()).toEqual([{ id: 'c1', title: '项目经历', state: 'ENDED' }])
    expect(fetch.mock.calls[0]![0]).toBe('/api/ai-tools/copilot/conversations')
    expect(fetch.mock.calls[0]![1].body).toBeUndefined()
    expect(fetch).toHaveBeenCalledTimes(1)
  })
  it('sends stable message identity and CSRF without exposing a provider key', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ configured: true, csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'token' }))
      .mockResolvedValueOnce(response({ state: 'OPEN', messages: [] }))
    vi.stubGlobal('fetch', fetch)
    await openCopilotSession(); await sendCopilotMessage('c1', 'm1', '润色已有事实')
    const init = fetch.mock.calls[1]![1] as RequestInit
    expect(new Headers(init.headers).get('X-CSRF-TOKEN')).toBe('account-token')
    expect(new Headers(init.headers).has('Authorization')).toBe(false)
    expect(JSON.parse(init.body as string)).toEqual({ requestId: 'm1', content: '润色已有事实' })
  })
  it('uses A CSRF errors without automatically replaying a business request', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'ignored' }))
      .mockResolvedValueOnce(response(null, 403, 'CSRF_INVALID'))
    vi.stubGlobal('fetch', fetch); await openCopilotSession()
    await expect(endCopilot('c1')).rejects.toMatchObject({ code: 'CSRF_INVALID' })
    expect(fetch).toHaveBeenCalledTimes(2)
  })
  it('never silently retries or fabricates output on empty key or timeout', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ configured: false, csrfHeader: 'X-CSRF-TOKEN', csrfToken: 'token' }))
      .mockResolvedValueOnce(response(null, 503, 'AI_NOT_CONFIGURED'))
    vi.stubGlobal('fetch', fetch); await openCopilotSession()
    await expect(sendCopilotMessage('c1', 'm1', '润色')).rejects.toMatchObject({ code: 'AI_NOT_CONFIGURED' })
    expect(fetch).toHaveBeenCalledTimes(2)
  })
  it('uses session-scoped proposal retrieval and encodes identifiers', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response({ taskId: 't1', candidate: null, conflicts: ['证据不足'] }))
    vi.stubGlobal('fetch', fetch)
    const result = await getProposal('t/1')
    expect(fetch.mock.calls[0]![0]).toBe('/api/ai-tools/copilot/proposals/t%2F1')
    expect(result.candidate).toBeNull()
  })
})
