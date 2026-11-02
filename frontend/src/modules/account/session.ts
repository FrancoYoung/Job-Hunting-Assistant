import { computed, readonly, ref } from 'vue'
import { ApiError, configureRequestSecurity, type CsrfToken, type RequestErrorEvent } from '@/shared/api/http'
import { changeAccountPassword, createGuestSession, getAccountCsrf, getAccountIdentity, loginAccount, logoutAccount, registerAccount } from './api/client'
import type { AccountCredentials, AccountOperation, AuthenticationResult, CurrentActor, CurrentUser, SessionStatus } from './api/types'
import { clearPendingContinuation, reconcilePendingContinuation, rememberExpiredOwner } from './pendingContinuation'

const status = ref<SessionStatus>('LOADING')
const user = ref<CurrentUser | null>(null)
const error = ref<ApiError | null>(null)
const notice = ref('')
const busy = ref<AccountOperation | null>(null)
const guestAvailable = ref(false)
const guestExpiresAt = ref<string | null>(null)
// Modules can watch this value to discard private state and reject responses from an old identity.
const epoch = ref(0)
const isAuthenticated = computed(() => status.value === 'AUTHENTICATED' && user.value !== null)
const actor = computed<CurrentActor | null>(() => {
  if (isAuthenticated.value && user.value) return { kind: 'USER', user: user.value }
  if (status.value === 'GUEST') return { kind: 'GUEST' }
  if (status.value === 'ANONYMOUS') return { kind: 'ANONYMOUS' }
  return null
})
let initialized = false
let initialization: Promise<void> | null = null
let guestInitialization: Promise<void> | null = null
let csrf: CsrfToken | null = null
let csrfRequest: Promise<CsrfToken> | null = null
let csrfVersion = 0

function resetCsrf(): void {
  csrfVersion += 1
  csrf = null
  csrfRequest = null
}

async function getCsrfToken(): Promise<CsrfToken> {
  if (csrf) return csrf
  if (csrfRequest) return csrfRequest
  const version = csrfVersion
  const task = getAccountCsrf().then((token) => {
    if (!token || typeof token.token !== 'string' || !token.token ||
      typeof token.headerName !== 'string' || !/^[A-Za-z0-9-]+$/.test(token.headerName)) {
      throw new ApiError(200, 'INVALID_RESPONSE', '安全令牌响应不符合约定，请重试。')
    }
    if (version !== csrfVersion) throw new ApiError(0, 'SESSION_CHANGED', '登录状态已变化，请重试。')
    csrf = token
    return token
  }).finally(() => { if (csrfRequest === task) csrfRequest = null })
  csrfRequest = task
  return task
}

function asApiError(cause: unknown): ApiError {
  if (cause instanceof ApiError && cause.status === 501 && cause.code === 'NOT_IMPLEMENTED') {
    return new ApiError(501, cause.code, '当前后端未启用账号数据库。请使用 MySQL 模式启动后，点击“重新连接”。', cause.data)
  }
  return cause instanceof ApiError ? cause : new ApiError(0, 'REQUEST_FAILED', '请求未完成，请重试。')
}

function validUser(value: unknown): value is CurrentUser {
  if (!value || typeof value !== 'object') return false
  const candidate = value as CurrentUser
  return typeof candidate.userId === 'string' && Boolean(candidate.userId) &&
    typeof candidate.username === 'string' && Boolean(candidate.username) &&
    ['STUDENT', 'ADMIN'].includes(candidate.role)
}

function discardIdentity(nextStatus: SessionStatus, cause?: ApiError): void {
  if (nextStatus === 'EXPIRED') rememberExpiredOwner(user.value?.userId ?? null)
  if (nextStatus === 'DISABLED') clearPendingContinuation()
  epoch.value += 1
  user.value = null
  guestAvailable.value = false
  guestExpiresAt.value = null
  status.value = nextStatus
  error.value = cause ?? null
  resetCsrf()
  initialized = true
}

function handleRequestError(event: RequestErrorEvent): void {
  // An old response cannot sign out an account established after that request began.
  if (event.context !== epoch.value) return
  // Explicit logout owns the identity transition. An older business request must not
  // cancel logout or recreate reauthentication references while its request is pending.
  if (['LOGOUT', 'PASSWORD'].includes(busy.value ?? '') && !['/api/account/csrf', '/api/account/logout', '/api/account/password'].includes(event.url)) return
  if (event.error.code === 'CSRF_INVALID') {
    resetCsrf()
    notice.value = '安全令牌已失效，请再次点击完成原操作。'
    // Fetch a fresh token, but never repeat the original write request.
    void getCsrfToken().catch(() => {})
    return
  }
  if (['ACCOUNT_DISABLED', 'ACCOUNT_DELETING', 'ACCOUNT_NOT_WRITABLE'].includes(event.error.code)) {
    if (status.value !== 'DISABLED') discardIdentity('DISABLED', event.error)
    return
  }
  if (event.error.status === 401 && event.error.code !== 'INVALID_CREDENTIALS' &&
    !['/api/account/login', '/api/account/register'].includes(event.url)) {
    // The epoch changes on the first 401; sibling requests from that epoch are then ignored.
    if (status.value !== 'EXPIRED') discardIdentity('EXPIRED', event.error)
  }
}

configureRequestSecurity({ getCsrfToken, getContext: () => epoch.value, onError: handleRequestError })

async function initialize(options: { force?: boolean } = {}): Promise<void> {
  if (initialization) return initialization
  if (busy.value || (initialized && !options.force)) return
  const requestEpoch = epoch.value
  status.value = 'LOADING'
  error.value = null
  const task = (async () => {
    try {
      await getCsrfToken()
      const identity = await getAccountIdentity()
      if (requestEpoch !== epoch.value) return
      if (!identity || !['ANONYMOUS', 'GUEST', 'USER'].includes(identity.kind) ||
        typeof identity.guestAvailable !== 'boolean' ||
        (identity.kind === 'USER' ? !validUser(identity.user) : identity.user !== null) ||
        (identity.kind === 'GUEST' && !identity.guestAvailable) ||
        (identity.kind === 'ANONYMOUS' && identity.guestAvailable)) {
        throw new ApiError(200, 'INVALID_RESPONSE', '身份响应不符合约定，请重试。')
      }
      const nextUser = identity.kind === 'USER' ? identity.user : null
      reconcilePendingContinuation(nextUser?.userId ?? null, remoteIdentityChanged)
      remoteIdentityChanged = false
      const nextStatus = nextUser ? 'AUTHENTICATED' : identity.kind === 'GUEST' ? 'GUEST' : 'ANONYMOUS'
      if (user.value?.userId !== nextUser?.userId || user.value?.role !== nextUser?.role ||
        guestAvailable.value !== identity.guestAvailable) epoch.value += 1
      user.value = nextUser
      guestAvailable.value = identity.guestAvailable
      if (!identity.guestAvailable) guestExpiresAt.value = null
      status.value = nextStatus
      initialized = true
    } catch (cause) {
      if (requestEpoch !== epoch.value) return
      discardIdentity('ERROR', asApiError(cause))
      initialized = true
    }
  })().finally(() => {
    if (initialization === task) initialization = null
    if (remoteRefreshPending && !busy.value) {
      remoteRefreshPending = false
      void initialize({ force: true })
    }
  })
  initialization = task
  return task
}

async function refreshCsrfAfterChange(): Promise<void> {
  resetCsrf()
  try { await getCsrfToken() }
  catch { notice.value = '账号状态已更新，安全令牌暂未加载；下一次操作时将重新获取。' }
}

async function authenticate(operation: 'LOGIN' | 'REGISTER', credentials: AccountCredentials): Promise<AuthenticationResult> {
  if (busy.value) throw new ApiError(0, 'OPERATION_PENDING', '正在处理账号操作，请稍候。')
  await initialize()
  if (busy.value) throw new ApiError(0, 'OPERATION_PENDING', '正在处理账号操作，请稍候。')
  if (status.value === 'LOADING') throw new ApiError(0, 'SESSION_UNKNOWN', '正在确认登录状态，请稍后重试。')
  if (status.value === 'ERROR') throw error.value ?? new ApiError(0, 'SESSION_UNKNOWN', '无法确认登录状态，请重试。')
  busy.value = operation
  notice.value = ''
  const requestEpoch = epoch.value
  try {
    const normalized = { username: credentials.username.trim(), password: credentials.password }
    const result = await (operation === 'LOGIN' ? loginAccount(normalized) : registerAccount(normalized))
    if (requestEpoch !== epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '登录状态已变化，请重试。')
    if (!result || typeof result.authenticated !== 'boolean' || !validUser(result.user)) {
      throw new ApiError(200, 'INVALID_RESPONSE', '账号响应不符合约定，请查询登录状态后继续。')
    }
    epoch.value += 1
    user.value = result.authenticated ? result.user : null
    if (result.authenticated) reconcilePendingContinuation(result.user.userId)
    status.value = result.authenticated ? 'AUTHENTICATED' : guestAvailable.value ? 'GUEST' : 'ANONYMOUS'
    error.value = null
    initialized = true
    if (!result.authenticated) notice.value = '账号已创建，请使用刚才的用户名和密码登录。'
    await refreshCsrfAfterChange()
    broadcastInvalidation()
    return result
  } finally { busy.value = null }
}

async function ensureGuest(): Promise<void> {
  if (guestInitialization) return guestInitialization
  const task = (async () => {
    await initialize()
    if (isAuthenticated.value || status.value === 'GUEST') return
    if (status.value === 'ERROR') throw error.value ?? new ApiError(0, 'SESSION_UNKNOWN', '无法确认身份，请重试。')
    if (status.value !== 'ANONYMOUS') throw new ApiError(0, 'LOGIN_REQUIRED', '请重新登录后继续。')
    if (busy.value) throw new ApiError(0, 'OPERATION_PENDING', '正在处理账号操作，请稍候。')
    busy.value = 'GUEST'
    notice.value = ''
    const requestEpoch = epoch.value
    try {
      const result = await createGuestSession()
      if (requestEpoch !== epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '身份已变化，请确认后重试。')
      if (!result || result.guestAvailable !== true || typeof result.expiresAt !== 'string' || !Number.isFinite(Date.parse(result.expiresAt))) {
        throw new ApiError(200, 'INVALID_RESPONSE', '无法确认游客空间的创建结果，请重试。')
      }
      epoch.value += 1
      guestAvailable.value = true
      guestExpiresAt.value = result.expiresAt
      user.value = null
      status.value = 'GUEST'
      error.value = null
      broadcastInvalidation()
    } catch (cause) {
      if (requestEpoch === epoch.value) {
        const failure = asApiError(cause)
        discardIdentity('ERROR', failure.status === 501
          ? new ApiError(501, failure.code, '当前 local 开发模式不提供游客空间，请启动 MySQL 模式后重试。', failure.data)
          : failure)
      }
      throw cause
    } finally { busy.value = null }
  })().finally(() => { if (guestInitialization === task) guestInitialization = null })
  guestInitialization = task
  return task
}

async function logout(): Promise<void> {
  if (busy.value) throw new ApiError(0, 'OPERATION_PENDING', '正在处理账号操作，请稍候。')
  clearPendingContinuation()
  busy.value = 'LOGOUT'
  notice.value = ''
  const requestEpoch = epoch.value
  try {
    // The container may have expired the session that issued the cached token. Refresh before
    // the single logout write so the server can clear stale identity and issue an anonymous token.
    resetCsrf()
    await getCsrfToken()
    if (requestEpoch !== epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '登录状态已变化，请重新确认。')
    const result = await logoutAccount()
    if (requestEpoch !== epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '登录状态已变化，请重新确认。')
    if (!result || result.loggedOut !== true) throw new ApiError(200, 'INVALID_RESPONSE', '无法确认退出结果，请重试。')
    discardIdentity('ANONYMOUS')
    initialized = true
    await refreshCsrfAfterChange()
    broadcastInvalidation()
  } catch (cause) {
    // A transport error leaves server-side logout uncertain. Hide private state and require a fresh query.
    if (requestEpoch === epoch.value) discardIdentity('ERROR', asApiError(cause))
    throw cause
  } finally { busy.value = null }
}

// Broadcast only invalidation. Another tab must query the server rather than trust a user in a message.
let channel: BroadcastChannel | null = null
let remoteRefreshPending = false
let remoteIdentityChanged = false
if (typeof window !== 'undefined' && typeof BroadcastChannel !== 'undefined') {
  channel = new BroadcastChannel('job-assistant-account')
  channel.onmessage = (event: MessageEvent) => {
    if (event.data !== 'IDENTITY_CHANGED') return
    remoteIdentityChanged = true
    rememberExpiredOwner(null)
    discardIdentity('LOADING')
    initialized = false
    if (busy.value || initialization) remoteRefreshPending = true
    else void initialize({ force: true })
  }
}
import.meta.hot?.dispose(() => channel?.close())
function broadcastInvalidation(): void { channel?.postMessage('IDENTITY_CHANGED') }

async function completeRemoteRefresh<T>(task: () => Promise<T>): Promise<T> {
  try { return await task() }
  finally {
    if (remoteRefreshPending && !busy.value) {
      remoteRefreshPending = false
      await initialize({ force: true })
    }
  }
}

const session = {
  status: readonly(status), user: readonly(user), error: readonly(error), notice: readonly(notice),
  busy: readonly(busy), epoch: readonly(epoch), isAuthenticated,
  actor: readonly(actor), guestAvailable: readonly(guestAvailable), guestExpiresAt: readonly(guestExpiresAt),
  initialize,
  retry: () => initialize({ force: true }),
  login: (credentials: AccountCredentials) => completeRemoteRefresh(() => authenticate('LOGIN', credentials)),
  register: (credentials: AccountCredentials) => completeRemoteRefresh(() => authenticate('REGISTER', credentials)),
  logout: () => completeRemoteRefresh(logout),
  changePassword: (currentPassword: string, newPassword: string) => completeRemoteRefresh(async () => {
    if (busy.value || !isAuthenticated.value) throw new ApiError(0, 'LOGIN_REQUIRED', '请先登录后重试。')
    busy.value = 'PASSWORD'
    const requestEpoch = epoch.value
    try {
      const result = await changeAccountPassword(currentPassword, newPassword)
      if (requestEpoch !== epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '登录状态已变化，请重新登录。')
      if (result?.changed !== true || result.reauthenticationRequired !== true) {
        const failure = new ApiError(200, 'INVALID_RESPONSE', '无法确认修改结果，请重新登录后检查。')
        discardIdentity('ERROR', failure)
        throw failure
      }
      clearPendingContinuation(); discardIdentity('ANONYMOUS')
      notice.value = '密码已修改，请使用新密码重新登录。'
      await refreshCsrfAfterChange(); broadcastInvalidation()
    } catch (cause) {
      // A lost response may follow a committed password update. Require identity recovery.
      if (requestEpoch === epoch.value && (!(cause instanceof ApiError) || cause.status === 0 || cause.status >= 500)) {
        discardIdentity('ERROR', new ApiError(0, 'PASSWORD_CHANGE_UNCERTAIN', '无法确认密码修改结果，请重新登录后检查。'))
        broadcastInvalidation()
      }
      throw cause
    } finally { busy.value = null }
  }),
  ensureGuest: () => completeRemoteRefresh(ensureGuest),
  clearNotice: () => { notice.value = '' },
}

export function useAccountSession() { return session }
