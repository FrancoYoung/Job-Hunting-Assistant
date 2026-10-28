import { useAccountSession } from '@/modules/account'
import { request, ApiError } from '@/shared/api/http'

/** A supplies identity/CSRF. A response from a previous login epoch must not repopulate E's private UI. */
export async function accountRequest<T>(url: string, init?: RequestInit): Promise<T> {
  const session = useAccountSession()
  const epoch = session.epoch.value
  const value = await request<T>(url, init)
  if (session.epoch.value !== epoch) throw new ApiError(0, 'SESSION_CHANGED', '登录身份已变化，请重新读取资料。')
  return value
}
