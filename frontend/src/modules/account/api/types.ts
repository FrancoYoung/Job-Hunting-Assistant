export interface CurrentUser { userId: string; username: string; role: "STUDENT" | "ADMIN" }

export interface AccountIdentity {
  kind: 'ANONYMOUS' | 'GUEST' | 'USER'
  user: CurrentUser | null
  guestAvailable: boolean
}
// The browser receives no guest credential or trusted guest ID; the server reads its HttpOnly cookie.
export type CurrentActor = { kind: 'ANONYMOUS' } | { kind: 'GUEST' } | { kind: 'USER'; user: CurrentUser }
export interface GuestSessionResult { guestAvailable: boolean; expiresAt: string }
export interface AccountCredentials { username: string; password: string }
export interface AuthenticationResult { user: CurrentUser; authenticated: boolean }
export interface LogoutResult { loggedOut: boolean }
export type SessionStatus = 'LOADING' | 'ANONYMOUS' | 'GUEST' | 'AUTHENTICATED' | 'EXPIRED' | 'DISABLED' | 'ERROR'
export type AccountOperation = 'LOGIN' | 'REGISTER' | 'LOGOUT' | 'GUEST'

export type AccountStatus = 'ACTIVE' | 'DISABLED' | 'DELETING' | 'DELETED'
export interface AdminUser {
  userId: string
  username: string
  role: CurrentUser['role']
  status: AccountStatus
  createdAt: string
  rowVersion: number
}
export interface AdminUsersPage { items: AdminUser[]; page: number; size: number; total: number }
export interface AdminUsersQuery { query: string; status: AccountStatus | ''; page: number; size: number }
export interface AccountStatusChange { status: 'ACTIVE' | 'DISABLED'; expectedVersion: number }
