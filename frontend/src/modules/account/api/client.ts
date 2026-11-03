import { request, type CsrfToken } from '@/shared/api/http'
import type { ModuleStatus } from '@/shared/types/module'
import type { AccountCredentials, AccountIdentity, AccountStatusChange, AdminUser, AdminUsersPage, AdminUsersQuery, AuthenticationResult, GuestSessionResult, LogoutResult } from './types'
import type { ContinuationCapabilities, ContinuationContext, ContinuationTargetChange, DeletionConfirmation, DeletionJob, DeletionJobsPage, DeletionPreview, FlowIntent, ProfileTransfer, TransferResolution } from './types'
export const getModuleStatus = () => request<ModuleStatus>('/api/account/status')
export const getAccountIdentity = () => request<AccountIdentity>('/api/account/me')
export const getAccountCsrf = () => request<CsrfToken>('/api/account/csrf')

function post<T>(path: string, data: unknown): Promise<T> {
  return request<T>(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })
}
export const registerAccount = (credentials: AccountCredentials) => post<AuthenticationResult>('/api/account/register', credentials)
export const loginAccount = (credentials: AccountCredentials) => post<AuthenticationResult>('/api/account/login', credentials)
export const logoutAccount = () => post<LogoutResult>('/api/account/logout', {})
export const changeAccountPassword = (currentPassword: string, newPassword: string) =>
  post<{ changed: boolean; reauthenticationRequired: boolean }>('/api/account/password', { currentPassword, newPassword })
export const createGuestSession = () => post<GuestSessionResult>('/api/account/guest-session', {})
export interface AccountAvatar { image: string | null }
export const loadAccountAvatar = () => request<AccountAvatar>('/api/account/avatar')
export const uploadAccountAvatar = (file: File) => request<AccountAvatar>('/api/account/avatar', { method: 'PUT', headers: { 'Content-Type': file.type || 'application/octet-stream' }, body: file })
export const clearAccountAvatar = () => request<AccountAvatar>('/api/account/avatar', { method: 'DELETE' })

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

export const createFlowIntent = (context: ContinuationContext) => post<FlowIntent>('/api/account/flow-intents', context)
export const getContinuationCapabilities = () => request<ContinuationCapabilities>('/api/account/continuation/capabilities')
export const getFlowIntent = (intentId: string) => request<FlowIntent>(`/api/account/flow-intents/${encodeURIComponent(intentId)}`)
export const claimFlowIntent = (intentId: string) => post<FlowIntent>(`/api/account/flow-intents/${encodeURIComponent(intentId)}/claim`, {})
export const getProfileTransfer = (transferId: string) => request<ProfileTransfer>(`/api/account/transfers/${encodeURIComponent(transferId)}`)
export const inspectProfileTransfer = (transferId: string) => post<ProfileTransfer>(`/api/account/transfers/${encodeURIComponent(transferId)}/inspect`, {})
export const applyProfileTransfer = (transferId: string, resolution: TransferResolution) => post<ProfileTransfer>(`/api/account/transfers/${encodeURIComponent(transferId)}/apply`, resolution)
export const retryProfileTransfer = (transferId: string) => post<ProfileTransfer>(`/api/account/transfers/${encodeURIComponent(transferId)}/retry`, {})
export const continueIntentTarget = (intentId: string, expectedVersion: number) => post<FlowIntent>(`/api/account/flow-intents/${encodeURIComponent(intentId)}/target-continuation`, { expectedVersion })
export function changeIntentTarget(intentId: string, change: ContinuationTargetChange): Promise<FlowIntent> {
  return request<FlowIntent>(`/api/account/flow-intents/${encodeURIComponent(intentId)}/target`, {
    method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(change),
  })
}

export const getDeletionPreview = (userId: string) => request<DeletionPreview>(`/api/admin/users/${encodeURIComponent(userId)}/deletion-preview`)
export const createDeletionJob = (userId: string, confirmation: DeletionConfirmation) => post<DeletionJob>(`/api/admin/users/${encodeURIComponent(userId)}/deletion-jobs`, confirmation)
export const getDeletionJob = (jobId: string) => request<DeletionJob>(`/api/admin/deletion-jobs/${encodeURIComponent(jobId)}`)
export const retryDeletionJob = (jobId: string) => post<DeletionJob>(`/api/admin/deletion-jobs/${encodeURIComponent(jobId)}/retry`, {})
export const getDeletionJobs = (page = 1, size = 20) => request<DeletionJobsPage>(`/api/admin/deletion-jobs?${new URLSearchParams({ page: String(page), size: String(size) })}`)
