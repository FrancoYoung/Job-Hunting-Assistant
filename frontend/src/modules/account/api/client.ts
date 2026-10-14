import { request, type CsrfToken } from '@/shared/api/http'
import type { ModuleStatus } from '@/shared/types/module'
import type { AccountCredentials, AccountIdentity, AccountStatusChange, AdminUser, AdminUsersPage, AdminUsersQuery, AuthenticationResult, GuestSessionResult, LogoutResult } from './types'
export const getModuleStatus = () => request<ModuleStatus>('/api/account/status')
export const getAccountIdentity = () => request<AccountIdentity>('/api/account/me')
export const getAccountCsrf = () => request<CsrfToken>('/api/account/csrf')

function post<T>(path: string, data: unknown): Promise<T> {
  return request<T>(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })
}
export const registerAccount = (credentials: AccountCredentials) => post<AuthenticationResult>('/api/account/register', credentials)
export const loginAccount = (credentials: AccountCredentials) => post<AuthenticationResult>('/api/account/login', credentials)
export const logoutAccount = () => post<LogoutResult>('/api/account/logout', {})
export const createGuestSession = () => post<GuestSessionResult>('/api/account/guest-session', {})

export function getAdminUsers(filters: AdminUsersQuery): Promise<AdminUsersPage> {
  const query = new URLSearchParams({ page: String(filters.page), size: String(filters.size) })
  if (filters.query.trim()) query.set('query', filters.query.trim())
  if (filters.status) query.set('status', filters.status)
  return request<AdminUsersPage>(`/api/admin/users?${query}`)
}

export function changeAccountStatus(userId: string, change: AccountStatusChange): Promise<AdminUser> {
  return request<AdminUser>(`/api/admin/users/${encodeURIComponent(userId)}/status`, {
    method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(change),
  })
}
