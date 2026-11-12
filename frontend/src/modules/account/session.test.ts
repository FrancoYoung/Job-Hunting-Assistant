import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const student = { userId: 'user-demo-1', username: 'student_1', role: 'STUDENT' }
const credentials = { username: ' Student_1 ', password: '  demo-password  ' }

function response(data: unknown, status = 200, code = 'OK'): Response {
  return new Response(JSON.stringify({ code, message: code, data }), { status })
}
function csrf(token = 'token-before'): Response { return response({ token, headerName: 'X-CSRF-TOKEN' }) }
function anonymous(): Response { return response({ kind: 'ANONYMOUS', user: null, guestAvailable: false }) }
function authenticated(): Response { return response({ kind: 'USER', user: student, guestAvailable: false }) }

beforeEach(() => vi.resetModules())
afterEach(() => vi.unstubAllGlobals())

async function createSession(fetchMock: ReturnType<typeof vi.fn>) {
  vi.stubGlobal('fetch', fetchMock)
  const { useAccountSession } = await import('./session')
  const { request } = await import('@/shared/api/http')
  return { session: useAccountSession(), request }
}

describe('account session', () => {
  it('clears private identity and rotates CSRF after a confirmed password change', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockResolvedValueOnce(response({ changed: true, reauthenticationRequired: true })).mockResolvedValueOnce(csrf('after-password'))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    const previousEpoch = session.epoch.value
    await session.changePassword('old password 123', ' new password 456 ')
    expect(session.user.value).toBeNull(); expect(session.status.value).toBe('ANONYMOUS')
    expect(session.epoch.value).toBe(previousEpoch + 1); expect(session.notice.value).toContain('密码已修改')
    expect(JSON.parse(fetchMock.mock.calls[2]![1].body)).toEqual({ currentPassword: 'old password 123', newPassword: ' new password 456 ' })
    expect(fetchMock.mock.calls[2]![0]).toBe('/api/account/password')
  })
  it('an incorrect current password keeps the session available for a corrected attempt', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockResolvedValueOnce(response(null, 400, 'CURRENT_PASSWORD_INCORRECT'))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    await expect(session.changePassword('incorrect password', 'new password 123')).rejects.toMatchObject({ code: 'CURRENT_PASSWORD_INCORRECT' })
    expect(session.status.value).toBe('AUTHENTICATED'); expect(session.busy.value).toBeNull()
  })
  it('requires identity recovery when a password change response is lost', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockRejectedValueOnce(new TypeError('connection lost'))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    await expect(session.changePassword('old password 123', 'new password 456')).rejects.toBeDefined()
    expect(session.status.value).toBe('ERROR'); expect(session.user.value).toBeNull()
    expect(session.error.value?.code).toBe('PASSWORD_CHANGE_UNCERTAIN')
  })
  it('explains unavailable account persistence without exposing the internal English error', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(new Response(JSON.stringify({
      code: 'NOT_IMPLEMENTED', message: 'guest identity persistence (start with the mysql profile) business feature is not implemented yet', data: null,
    }), { status: 501, headers: { 'Content-Type': 'application/json' } }))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    expect(session.status.value).toBe('ERROR')
    expect(session.error.value?.message).toContain('账号服务暂不可用')
    expect(session.error.value?.message).not.toContain('business feature')
  })
  it('recognizes a server-confirmed guest without exposing a guest identifier', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(response({ kind: 'GUEST', user: null, guestAvailable: true }))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    expect(session.status.value).toBe('GUEST')
    expect(session.actor.value).toEqual({ kind: 'GUEST' })
    expect(session.guestAvailable.value).toBe(true)
    await session.ensureGuest()
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('deduplicates guest creation and only changes identity after the server confirms it', async () => {
    let finishGuest!: (response: Response) => void
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(anonymous())
      .mockImplementationOnce(() => new Promise<Response>((resolve) => { finishGuest = resolve }))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    const first = session.ensureGuest()
    const second = session.ensureGuest()
    await vi.waitFor(() => expect(finishGuest).toBeDefined())
    expect(session.status.value).toBe('ANONYMOUS')
    finishGuest(response({ guestAvailable: true, expiresAt: '2027-01-01T10:00:00Z' }))
    await Promise.all([first, second])
    expect(session.status.value).toBe('GUEST')
    expect(session.guestExpiresAt.value).toBe('2027-01-01T10:00:00Z')
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/guest-session')).toHaveLength(1)
    expect(new Headers((fetchMock.mock.calls[2][1] as RequestInit).headers).get('X-CSRF-TOKEN')).toBe('token-before')
  })

  it('does not invent guest identity when local mode rejects creation', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(anonymous())
      .mockResolvedValueOnce(response(null, 501, 'NOT_IMPLEMENTED'))
    const { session } = await createSession(fetchMock)
    await expect(session.ensureGuest()).rejects.toMatchObject({ code: 'NOT_IMPLEMENTED' })
    expect(session.status.value).toBe('ERROR')
    expect(session.actor.value).toBeNull()
    expect(session.guestAvailable.value).toBe(false)
    expect(session.error.value?.message).toContain('岗位浏览仍可继续')
  })

  it('keeps a confirmed user and its unbound guest flag without initiating migration', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(response({ kind: 'USER', user: student, guestAvailable: true }))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    await session.ensureGuest()
    expect(session.actor.value).toEqual({ kind: 'USER', user: student })
    expect(session.guestAvailable.value).toBe(true)
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('clears a confirmed guest after successful logout', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(response({ kind: 'GUEST', user: null, guestAvailable: true }))
      .mockResolvedValueOnce(csrf('fresh-before-logout'))
      .mockResolvedValueOnce(response({ loggedOut: true })).mockResolvedValueOnce(csrf('after-logout'))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    await session.logout()
    expect(session.status.value).toBe('ANONYMOUS')
    expect(session.actor.value).toEqual({ kind: 'ANONYMOUS' })
    expect(session.guestAvailable.value).toBe(false)
  })

  it('changes the epoch when the same account receives a different role', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockResolvedValueOnce(response({ kind: 'USER', user: { ...student, role: 'ADMIN' }, guestAvailable: false }))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    const priorEpoch = session.epoch.value
    await session.retry()
    expect(session.user.value?.role).toBe('ADMIN')
    expect(session.epoch.value).toBe(priorEpoch + 1)
  })

  it('deduplicates initialization and distinguishes connection failure from anonymous', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockRejectedValueOnce(new Error('offline'))
    const { session } = await createSession(fetchMock)
    await Promise.all([session.initialize(), session.initialize()])
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(session.status.value).toBe('ERROR')
    expect(session.user.value).toBeNull()
    fetchMock.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(anonymous())
    await session.retry()
    expect(session.status.value).toBe('ANONYMOUS')
  })

  it('sends normalized username and untouched password, then rotates its CSRF token', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(anonymous())
      .mockResolvedValueOnce(response({ authenticated: true, user: student }))
      .mockResolvedValueOnce(csrf('token-after-login'))
      .mockResolvedValueOnce(csrf('fresh-before-logout'))
      .mockResolvedValueOnce(response({ loggedOut: true })).mockResolvedValueOnce(csrf('token-after-logout'))
    const { session } = await createSession(fetchMock)
    await session.login(credentials)
    expect(session.status.value).toBe('AUTHENTICATED')
    expect(session.user.value).toEqual(student)
    const loginOptions = fetchMock.mock.calls[2][1] as RequestInit
    expect(JSON.parse(loginOptions.body as string)).toEqual({ username: 'Student_1', password: credentials.password })
    expect(new Headers(loginOptions.headers).get('X-CSRF-TOKEN')).toBe('token-before')
    const loginEpoch = session.epoch.value
    await session.logout()
    expect(session.status.value).toBe('ANONYMOUS')
    expect(session.user.value).toBeNull()
    expect(session.epoch.value).toBe(loginEpoch + 1)
    const logoutOptions = fetchMock.mock.calls[5][1] as RequestInit
    expect(new Headers(logoutOptions.headers).get('X-CSRF-TOKEN')).toBe('fresh-before-logout')
    expect(fetchMock.mock.calls.slice(4).map(([url]) => url)).toEqual(['/api/account/csrf', '/api/account/logout', '/api/account/csrf'])
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/logout')).toHaveLength(1)
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/csrf')).toHaveLength(4)
  })

  it('does not claim a session for a created account without authentication', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(anonymous())
      .mockResolvedValueOnce(response({ authenticated: false, user: student }, 201)).mockResolvedValueOnce(csrf('new-token'))
    const { session } = await createSession(fetchMock)
    const result = await session.register(credentials)
    expect(result.authenticated).toBe(false)
    expect(session.status.value).toBe('ANONYMOUS')
    expect(session.isAuthenticated.value).toBe(false)
    expect(session.notice.value).toContain('账号已创建')
  })

  it('keeps local-mode failures and credential failures as failures', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(anonymous())
      .mockResolvedValueOnce(response(null, 501, 'NOT_IMPLEMENTED'))
      .mockResolvedValueOnce(response(null, 401, 'INVALID_CREDENTIALS'))
    const { session } = await createSession(fetchMock)
    await expect(session.register(credentials)).rejects.toMatchObject({ code: 'NOT_IMPLEMENTED' })
    await expect(session.login(credentials)).rejects.toMatchObject({ code: 'INVALID_CREDENTIALS' })
    expect(session.status.value).toBe('ANONYMOUS')
    expect(session.epoch.value).toBe(0)
  })

  it('invalidates one time for concurrent 401 responses and clears private identity', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
    const { session, request } = await createSession(fetchMock)
    await session.initialize()
    const priorEpoch = session.epoch.value
    fetchMock.mockImplementation(() => Promise.resolve(response(null, 401, 'SESSION_EXPIRED')))
    const results = await Promise.allSettled([request('/api/private/one'), request('/api/private/two')])
    expect(results.every((result) => result.status === 'rejected')).toBe(true)
    expect(session.status.value).toBe('EXPIRED')
    expect(session.user.value).toBeNull()
    expect(session.epoch.value).toBe(priorEpoch + 1)
  })

  it('clears private identity when the server says the current account is no longer writable', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockResolvedValueOnce(response(null, 403, 'ACCOUNT_NOT_WRITABLE'))
    const { session, request } = await createSession(fetchMock)
    await session.initialize()
    const priorEpoch = session.epoch.value
    await expect(request('/api/private/resource')).rejects.toMatchObject({ code: 'ACCOUNT_NOT_WRITABLE' })
    expect(session.status.value).toBe('DISABLED')
    expect(session.user.value).toBeNull()
    expect(session.epoch.value).toBe(priorEpoch + 1)
  })

  it('ignores a late 401 from before a successful account change', async () => {
    let finishOldRequest!: (value: Response) => void
    const oldResponse = new Promise<Response>((resolve) => { finishOldRequest = resolve })
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockReturnValueOnce(oldResponse)
      .mockResolvedValueOnce(response({ authenticated: true, user: { ...student, userId: 'user-demo-2', username: 'student_2' } }))
      .mockResolvedValueOnce(csrf('new-token'))
    const { session, request } = await createSession(fetchMock)
    await session.initialize()
    const oldRequest = request('/api/private/old').catch((cause: unknown) => cause)
    await session.login(credentials)
    const currentEpoch = session.epoch.value
    finishOldRequest(response(null, 401, 'SESSION_EXPIRED'))
    await oldRequest
    expect(session.status.value).toBe('AUTHENTICATED')
    expect(session.user.value?.userId).toBe('user-demo-2')
    expect(session.epoch.value).toBe(currentEpoch)
  })

  it('refreshes an invalid CSRF token without replaying the write', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockResolvedValueOnce(response(null, 403, 'CSRF_INVALID')).mockResolvedValueOnce(csrf('fresh-token'))
      .mockResolvedValueOnce(response(null))
    const { session, request } = await createSession(fetchMock)
    await session.initialize()
    await expect(request('/api/private/save', { method: 'POST' })).rejects.toMatchObject({ code: 'CSRF_INVALID' })
    await request('/api/private/save', { method: 'POST' })
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/private/save')).toHaveLength(2)
    expect(new Headers((fetchMock.mock.calls[4][1] as RequestInit).headers).get('X-CSRF-TOKEN')).toBe('fresh-token')
    expect(session.status.value).toBe('AUTHENTICATED')
  })

  it('requires a status retry after an uncertain logout rather than exposing private identity', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockResolvedValueOnce(csrf('fresh-before-logout'))
      .mockRejectedValueOnce(new Error('network'))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    await expect(session.logout()).rejects.toMatchObject({ code: 'NETWORK_ERROR' })
    expect(session.status.value).toBe('ERROR')
    expect(session.user.value).toBeNull()
    expect(session.isAuthenticated.value).toBe(false)
    fetchMock.mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
    await session.retry()
    expect(session.status.value).toBe('AUTHENTICATED')
  })

  it('does not send logout if obtaining its fresh token fails and leaves identity unknown', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockRejectedValueOnce(new Error('network'))
    const { session } = await createSession(fetchMock)
    await session.initialize()
    await expect(session.logout()).rejects.toMatchObject({ code: 'NETWORK_ERROR' })
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual(['/api/account/csrf', '/api/account/me', '/api/account/csrf'])
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/logout')).toHaveLength(0)
    expect(session.status.value).toBe('ERROR')
    expect(session.user.value).toBeNull()
    expect(session.error.value?.code).toBe('NETWORK_ERROR')
    expect(session.busy.value).toBeNull()
  })

  it('prevents overlapping authentication submissions after initialization', async () => {
    let finishLogin!: (value: Response) => void
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(anonymous())
      .mockImplementationOnce(() => new Promise<Response>((resolve) => { finishLogin = resolve }))
      .mockResolvedValueOnce(csrf('new-token'))
    const { session } = await createSession(fetchMock)
    const first = session.login(credentials)
    const second = session.login(credentials).catch((cause: unknown) => cause)
    await vi.waitFor(() => expect(finishLogin).toBeDefined())
    finishLogin(response({ authenticated: true, user: student }))
    await first
    expect(await second).toMatchObject({ code: 'OPERATION_PENDING' })
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/login')).toHaveLength(1)
  })

  it('queries the server after another tab changes identity rather than trusting broadcast data', async () => {
    let receive!: (event: { data: unknown }) => void
    class TestChannel {
      set onmessage(listener: typeof receive) { receive = listener }
      postMessage = vi.fn()
      close = vi.fn()
    }
    vi.stubGlobal('window', {})
    vi.stubGlobal('BroadcastChannel', TestChannel)
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(authenticated())
      .mockResolvedValueOnce(csrf('fresh-token')).mockResolvedValueOnce(anonymous())
    const { session } = await createSession(fetchMock)
    await session.initialize()
    const priorEpoch = session.epoch.value
    receive({ data: { user: { ...student, role: 'ADMIN' } } })
    expect(session.user.value?.role).toBe('STUDENT')
    receive({ data: 'IDENTITY_CHANGED' })
    expect(session.user.value).toBeNull()
    expect(session.epoch.value).toBe(priorEpoch + 1)
    await vi.waitFor(() => expect(session.status.value).toBe('ANONYMOUS'))
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/account/me')).toHaveLength(2)
  })

  it('finishes a fresh identity query if a cross-tab change arrives during initialization', async () => {
    let receive!: (event: { data: unknown }) => void
    let finishOldIdentity!: (response: Response) => void
    class TestChannel {
      set onmessage(listener: typeof receive) { receive = listener }
      postMessage = vi.fn()
      close = vi.fn()
    }
    vi.stubGlobal('window', {})
    vi.stubGlobal('BroadcastChannel', TestChannel)
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf())
      .mockImplementationOnce(() => new Promise<Response>((resolve) => { finishOldIdentity = resolve }))
      .mockResolvedValueOnce(csrf('fresh-token')).mockResolvedValueOnce(anonymous())
    const { session } = await createSession(fetchMock)
    const initialQuery = session.initialize()
    await vi.waitFor(() => expect(finishOldIdentity).toBeDefined())
    receive({ data: 'IDENTITY_CHANGED' })
    finishOldIdentity(authenticated())
    await initialQuery
    await vi.waitFor(() => expect(session.status.value).toBe('ANONYMOUS'))
    expect(session.user.value).toBeNull()
  })
})
