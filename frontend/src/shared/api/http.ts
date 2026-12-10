export interface ApiResponse<T> { code: string; message: string; data: T }
export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string, public data: unknown = null) {
    super(message)
    this.name = 'ApiError'
  }
}

export interface CsrfToken { token: string; headerName: string }
export interface RequestErrorEvent { error: ApiError; url: string; method: string; context: unknown }
interface RequestSecurity {
  getCsrfToken: () => Promise<CsrfToken>
  getContext: () => unknown
  onError: (event: RequestErrorEvent) => void
}
let security: RequestSecurity | null = null

/** The account module supplies tokens and handles session events; HTTP does not infer identity. */
export function configureRequestSecurity(configuration: RequestSecurity | null): void { security = configuration }

/** Authenticated POST streaming reuses A's CSRF, account epoch and failure handling. */
export async function requestStream<T>(url: string, init: RequestInit, consume: (response: Response) => Promise<T>): Promise<T> {
  const current = security, context = current?.getContext()
  try {
    if (!current) throw new ApiError(0, 'CSRF_NOT_READY', '页面安全校验尚未就绪，请刷新页面后重试。')
    const csrf = await current.getCsrfToken(), headers = new Headers(init.headers)
    if (context !== current.getContext()) throw new ApiError(0, 'SESSION_CHANGED', '登录身份已变化，请重新读取。')
    headers.set(csrf.headerName, csrf.token); headers.set('Accept', 'text/event-stream')
    let response: Response
    try { response = await fetch(url, { ...init, headers, credentials: 'same-origin', cache: 'no-store' }) }
    catch (e) { if (e instanceof Error && e.name === 'AbortError') throw e; throw new ApiError(0, 'NETWORK_ERROR', '流式连接失败，消息已保留，请检查网络后重试。') }
    if (context !== current.getContext()) { await response.body?.cancel(); throw new ApiError(0, 'SESSION_CHANGED', '登录身份已变化，请重新读取。') }
    if (!response.ok) { const body = await response.json().catch(() => null); throw new ApiError(response.status, body?.code || 'REQUEST_FAILED', body?.message || '请求失败，请重试。') }
    if (!response.headers.get('content-type')?.includes('text/event-stream')) { await response.body?.cancel(); throw new ApiError(response.status, 'INVALID_RESPONSE', '服务端未返回流式响应。') }
    const value = await consume(response)
    if (context !== current.getContext()) throw new ApiError(0, 'SESSION_CHANGED', '登录身份已变化，请重新读取。')
    return value
  } catch (e) {
    if (e instanceof ApiError) current?.onError({ error: e, url, method: 'POST', context })
    throw e
  }
}

export async function request<T>(url: string, init?: RequestInit): Promise<T> {
  const currentSecurity = security
  const context = currentSecurity?.getContext()
  const method = (init?.method ?? 'GET').toUpperCase()
  const headers = new Headers(init?.headers)
  headers.set('Accept', 'application/json')
  try {
    if (!['GET', 'HEAD', 'OPTIONS'].includes(method) && /^\/api(?:\/|$)/.test(url)) {
      if (!currentSecurity) throw new ApiError(0, 'CSRF_NOT_READY', '页面安全校验尚未就绪，请刷新页面后重试。')
      const csrf = await currentSecurity.getCsrfToken()
      if (context !== currentSecurity.getContext()) {
        throw new ApiError(0, 'SESSION_CHANGED', '登录状态已变化，请确认当前账号后重试。')
      }
      headers.set(csrf.headerName, csrf.token)
    }
    let response: Response
    try {
      response = await fetch(url, { cache: 'no-store', ...init, credentials: 'same-origin', headers })
    } catch {
      throw new ApiError(0, 'NETWORK_ERROR', '无法连接服务器，请检查网络后重试。')
    }
    let parsed: unknown
    try { parsed = await response.json() } catch { throw new ApiError(response.status, 'INVALID_RESPONSE', '服务响应异常，请刷新页面或稍后重试。') }
    if (!parsed || typeof parsed !== 'object' || !('code' in parsed) || typeof parsed.code !== 'string' || !('data' in parsed)) {
      throw new ApiError(response.status, 'INVALID_RESPONSE', '服务返回数据异常，请稍后重试。')
    }
    const body = parsed as ApiResponse<T>
    if (!response.ok || body.code !== 'OK') {
      throw new ApiError(response.status, body.code, typeof body.message === 'string' ? body.message : '请求失败', body.data)
    }
    return body.data
  } catch (error) {
    if (error instanceof ApiError) currentSecurity?.onError({ error, url, method, context })
    throw error
  }
}
