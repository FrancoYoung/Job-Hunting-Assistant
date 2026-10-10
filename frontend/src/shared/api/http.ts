export interface ApiResponse<T> { code: string; message: string; data: T }
export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) { super(message); this.name = 'ApiError' }
}
export async function request<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, { ...init, credentials: 'same-origin', headers: { Accept: 'application/json', ...init?.headers } })
  let parsed: unknown
  try { parsed = await response.json() } catch { throw new ApiError(response.status, 'INVALID_RESPONSE', '服务器未返回有效 JSON，请检查后端或开发代理。') }
  if (!parsed || typeof parsed !== 'object' || !('code' in parsed) || typeof parsed.code !== 'string' || !('data' in parsed)) {
    throw new ApiError(response.status, 'INVALID_RESPONSE', '接口响应不符合约定的格式。')
  }
  const body = parsed as ApiResponse<T>
  if (!response.ok || body.code !== 'OK') throw new ApiError(response.status, body.code ?? 'HTTP_ERROR', body.message ?? '请求失败')
  return body.data
}
