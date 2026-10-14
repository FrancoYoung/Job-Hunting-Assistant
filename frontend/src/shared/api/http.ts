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

export async function request<T>(url: string, init?: RequestInit): Promise<T> {
  const currentSecurity = security
  const context = currentSecurity?.getContext()
  const method = (init?.method ?? 'GET').toUpperCase()
  const headers = new Headers(init?.headers)
  headers.set('Accept', 'application/json')
  try {
    if (!['GET', 'HEAD', 'OPTIONS'].includes(method) && /^\/api(?:\/|$)/.test(url)) {
      if (!currentSecurity) throw new ApiError(0, 'CSRF_NOT_READY', '安全令牌尚未准备，请刷新页面后重试。')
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
    try { parsed = await response.json() } catch { throw new ApiError(response.status, 'INVALID_RESPONSE', '服务器未返回有效 JSON，请检查后端或开发代理。') }
    if (!parsed || typeof parsed !== 'object' || !('code' in parsed) || typeof parsed.code !== 'string' || !('data' in parsed)) {
      throw new ApiError(response.status, 'INVALID_RESPONSE', '接口响应不符合约定的格式。')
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
