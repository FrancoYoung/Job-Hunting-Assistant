import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ContinuationContext, FlowIntent } from './api/types'

const student = { userId: 'user-demo-1', username: 'student_1', role: 'STUDENT' }
const credentials = { username: 'student_1', password: 'demo-password-1' }
const context: ContinuationContext = { routeName: 'ResumeEditorPage', action: 'GENERATE_RESUME', draftId: 'draft-demo',
  draftRevision: 'draft-v1', targetId: 'target-demo', targetRevision: 'target-v1' }
const flow: FlowIntent = { ...context, intentId: '11111111-1111-4111-8111-111111111111', intentState: 'WAITING_TARGET',
  transferId: null, transferState: null, targetState: 'PENDING', contextVersion: 1, expiresAt: '2030-01-01T10:00:00Z',
  targetDisplayName: '示例岗位', profileId: 'profile-demo', profileRevision: 'profile-v1', readyRoute: null }
let storage: Map<string, string>
function response(data: unknown, status = 200, code = 'OK') { return new Response(JSON.stringify({ code, message: code, data }), { status }) }
function csrf() { return response({ token: 'csrf-demo', headerName: 'X-CSRF-TOKEN' }) }
function identity(user: typeof student | null = student) { return response({ kind: user ? 'USER' : 'ANONYMOUS', user, guestAvailable: false }) }
function makeFetch() { return vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(identity()) }
function loginResponses(fetchMock: ReturnType<typeof vi.fn>, user = student) {
  fetchMock.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(response({ authenticated: true, user })).mockResolvedValueOnce(csrf())
}
async function expireAtCreation(fetchMock: ReturnType<typeof vi.fn>) {
  vi.stubGlobal('fetch', fetchMock.mockResolvedValueOnce(response(null, 401, 'UNAUTHENTICATED')))
  const bridge = await import('./continuation')
  const pending = await import('./pendingContinuation')
  const { useAccountSession } = await import('./session')
  await expect(bridge.startContinuation(context)).rejects.toMatchObject({ status: 401 })
  return { bridge, pending, session: useAccountSession() }
}
beforeEach(() => {
  vi.resetModules()
  storage = new Map()
  vi.stubGlobal('sessionStorage', { getItem: (key: string) => storage.get(key) ?? null,
    setItem: (key: string, value: string) => { storage.set(key, value) }, removeItem: (key: string) => { storage.delete(key) } })
})
afterEach(() => { vi.unstubAllGlobals(); vi.restoreAllMocks() })

describe('same-tab reauthentication continuation', () => {
  it('saves only allowlisted references after 401 and requires explicit confirmation after login', async () => {
    const fetchMock = makeFetch()
    const { bridge, pending, session } = await expireAtCreation(fetchMock)
    expect(session.status.value).toBe('EXPIRED')
    expect(pending.readPendingContinuation()).toMatchObject({ ownerUserId: student.userId, context })
    const serialized = [...storage.values()][0]!
    expect(serialized).not.toContain('csrf-demo')
    expect(serialized).not.toContain(credentials.password)
    loginResponses(fetchMock)
    await session.login(credentials)
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/flow-intents')).toHaveLength(1)
    fetchMock.mockResolvedValueOnce(response(flow, 201))
    const restored = await bridge.resumePendingContinuation()
    expect(restored.location).toEqual({ name: 'AccountContinuationPage', query: { intentId: flow.intentId } })
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/flow-intents')).toHaveLength(2)
    expect(JSON.parse(fetchMock.mock.calls.at(-1)![1].body)).toEqual(context)
    expect(pending.readPendingContinuation()).toBeNull()
    expect(storage.size).toBe(0)
    expect(fetchMock.mock.calls.some(([url]) => String(url).startsWith('/api/resume'))).toBe(false)
  })

  it('restores references after a refresh without creating an intent during initialization or login', async () => {
    await expireAtCreation(makeFetch())
    vi.resetModules()
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(identity(null))
    vi.stubGlobal('fetch', fetchMock)
    const { useAccountSession } = await import('./session')
    const pending = await import('./pendingContinuation')
    await useAccountSession().initialize()
    expect(pending.readPendingContinuation()?.context).toEqual(context)
    fetchMock.mockResolvedValueOnce(response({ authenticated: true, user: student })).mockResolvedValueOnce(csrf())
    await useAccountSession().login(credentials)
    expect(pending.readPendingContinuation()?.ownerUserId).toBe(student.userId)
    expect(fetchMock.mock.calls.some(([url]) => url === '/api/account/flow-intents')).toBe(false)
  })

  it('clears the previous account references when a different user logs in', async () => {
    const fetchMock = makeFetch()
    const { bridge, pending, session } = await expireAtCreation(fetchMock)
    loginResponses(fetchMock, { ...student, userId: 'user-demo-2', username: 'student_2' })
    await session.login(credentials)
    expect(pending.readPendingContinuation()).toBeNull()
    await expect(bridge.resumePendingContinuation()).rejects.toMatchObject({ status: 410 })
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/flow-intents')).toHaveLength(1)
  })

  it('does not let a late 401 restore references after explicit logout', async () => {
    let finish!: (response: Response) => void
    const fetchMock = makeFetch().mockImplementationOnce(() => new Promise<Response>((resolve) => { finish = resolve }))
    vi.stubGlobal('fetch', fetchMock)
    const { startContinuation } = await import('./continuation')
    const { useAccountSession } = await import('./session')
    const pending = await import('./pendingContinuation')
    const creation = startContinuation(context).catch((cause: unknown) => cause)
    await vi.waitFor(() => expect(finish).toBeDefined())
    fetchMock.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(response({ loggedOut: true })).mockResolvedValueOnce(csrf())
    await useAccountSession().logout()
    finish(response(null, 401, 'UNAUTHENTICATED'))
    expect(await creation).toMatchObject({ status: 401 })
    expect(useAccountSession().status.value).toBe('ANONYMOUS')
    expect(pending.readPendingContinuation()).toBeNull()
    expect(storage.size).toBe(0)
  })

  it('clears pending references at the start of explicit logout even if logout transport fails', async () => {
    const fetchMock = makeFetch()
    const { pending, session } = await expireAtCreation(fetchMock)
    fetchMock.mockRejectedValueOnce(new Error('offline'))
    await expect(session.logout()).rejects.toMatchObject({ code: 'NETWORK_ERROR' })
    expect(pending.readPendingContinuation()).toBeNull()
    expect(pending.getExpiredOwner()).toBeNull()
  })

  it('does not recreate pending references or cancel logout when an older 401 arrives during logout', async () => {
    let finishCreation!: (response: Response) => void
    let finishLogout!: (response: Response) => void
    const fetchMock = makeFetch().mockImplementationOnce(() => new Promise<Response>((resolve) => { finishCreation = resolve }))
    vi.stubGlobal('fetch', fetchMock)
    const { startContinuation } = await import('./continuation')
    const { useAccountSession } = await import('./session')
    const pending = await import('./pendingContinuation')
    const creation = startContinuation(context).catch((cause: unknown) => cause)
    await vi.waitFor(() => expect(finishCreation).toBeDefined())
    fetchMock.mockResolvedValueOnce(csrf()).mockImplementationOnce(() => new Promise<Response>((resolve) => { finishLogout = resolve }))
      .mockResolvedValueOnce(csrf())
    const logout = useAccountSession().logout()
    await vi.waitFor(() => expect(finishLogout).toBeDefined())
    finishCreation(response(null, 401, 'UNAUTHENTICATED'))
    await creation
    expect(pending.readPendingContinuation()).toBeNull()
    finishLogout(response({ loggedOut: true }))
    await logout
    expect(useAccountSession().status.value).toBe('ANONYMOUS')
    expect(storage.size).toBe(0)
  })

  it('preserves a known owner when authentication expired before startContinuation is called', async () => {
    const fetchMock = makeFetch().mockResolvedValueOnce(response(null, 401, 'UNAUTHENTICATED'))
    vi.stubGlobal('fetch', fetchMock)
    const { useAccountSession } = await import('./session')
    const { request } = await import('@/shared/api/http')
    await useAccountSession().initialize()
    await expect(request('/api/private')).rejects.toMatchObject({ status: 401 })
    const { startContinuation } = await import('./continuation')
    await expect(startContinuation(context)).rejects.toMatchObject({ status: 401 })
    const pending = await import('./pendingContinuation')
    expect(pending.readPendingContinuation()?.ownerUserId).toBe(student.userId)
    expect(fetchMock.mock.calls.some(([url]) => url === '/api/account/flow-intents')).toBe(false)
  })

  it('asks the server to revalidate references and discards a rejected stale selection', async () => {
    const fetchMock = makeFetch()
    const { bridge, pending, session } = await expireAtCreation(fetchMock)
    loginResponses(fetchMock)
    await session.login(credentials)
    fetchMock.mockResolvedValueOnce(response(null, 409, 'REVISION_CONFLICT'))
    await expect(bridge.resumePendingContinuation()).rejects.toMatchObject({ code: 'REVISION_CONFLICT' })
    expect(session.status.value).toBe('AUTHENTICATED')
    expect(pending.readPendingContinuation()).toBeNull()
  })

  it('does not accept a cross-tab message as identity and clears references after confirmed remote logout', async () => {
    let receive!: (event: { data: unknown }) => void
    class TestChannel { set onmessage(listener: typeof receive) { receive = listener } postMessage = vi.fn(); close = vi.fn() }
    vi.stubGlobal('window', {})
    vi.stubGlobal('BroadcastChannel', TestChannel)
    const fetchMock = makeFetch()
    const { pending, session } = await expireAtCreation(fetchMock)
    receive({ data: { user: { ...student, role: 'ADMIN' } } })
    expect(pending.readPendingContinuation()).not.toBeNull()
    fetchMock.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(identity(null))
    receive({ data: 'IDENTITY_CHANGED' })
    await vi.waitFor(() => expect(session.status.value).toBe('ANONYMOUS'))
    expect(pending.readPendingContinuation()).toBeNull()
  })

  it.each([true, false])('reconciles pending references with a server-confirmed cross-tab user (same owner: %s)', async (sameOwner) => {
    let receive!: (event: { data: unknown }) => void
    class TestChannel { set onmessage(listener: typeof receive) { receive = listener } postMessage = vi.fn(); close = vi.fn() }
    vi.stubGlobal('window', {})
    vi.stubGlobal('BroadcastChannel', TestChannel)
    const fetchMock = makeFetch()
    const { pending, session } = await expireAtCreation(fetchMock)
    const remoteUser = sameOwner ? student : { ...student, userId: 'user-demo-2', username: 'student_2' }
    fetchMock.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(identity(remoteUser))
    receive({ data: 'IDENTITY_CHANGED' })
    await vi.waitFor(() => expect(session.status.value).toBe('AUTHENTICATED'))
    expect(Boolean(pending.readPendingContinuation())).toBe(sameOwner)
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/flow-intents')).toHaveLength(1)
  })
})

describe('pending reference storage validation', () => {
  it('stores only exact fields and removes expired references before any recovery', async () => {
    const now = vi.spyOn(Date, 'now').mockReturnValue(1_800_000_000_000)
    const pending = await import('./pendingContinuation')
    expect(pending.savePendingContinuation(student.userId, { ...context, body: 'private', token: 'secret' } as ContinuationContext)).toBe(true)
    expect(pending.readPendingContinuation()?.context).toEqual(context)
    expect([...storage.values()][0]).not.toContain('private')
    now.mockReturnValue(1_800_000_000_000 + 30 * 60 * 1000)
    expect(pending.readPendingContinuation()).toBeNull()
    expect(storage.size).toBe(0)
  })

  it.each(['extra-field', 'external-route', 'invalid-json', 'future-timestamp'])('rejects %s on a fresh load', async (mutation) => {
    const pending = await import('./pendingContinuation')
    pending.savePendingContinuation(student.userId, context)
    const [key, text] = [...storage.entries()][0]!
    const record = JSON.parse(text)
    if (mutation === 'extra-field') record.context.password = 'private'
    if (mutation === 'external-route') record.context.routeName = 'https://example.invalid'
    if (mutation === 'future-timestamp') { record.createdAt = Date.now() + 60_000; record.expiresAt = record.createdAt + 30 * 60 * 1000 }
    storage.set(key, mutation === 'invalid-json' ? '{oops' : JSON.stringify(record))
    vi.resetModules()
    const fresh = await import('./pendingContinuation')
    expect(fresh.readPendingContinuation()).toBeNull()
    expect(storage.size).toBe(0)
  })

  it('fails conservatively when sessionStorage is unavailable', async () => {
    vi.stubGlobal('sessionStorage', { getItem: () => { throw new Error('blocked') }, setItem: () => { throw new Error('blocked') }, removeItem: () => { throw new Error('blocked') } })
    const pending = await import('./pendingContinuation')
    expect(pending.readPendingContinuation()).toBeNull()
    expect(pending.savePendingContinuation(student.userId, context)).toBe(false)
  })
})
