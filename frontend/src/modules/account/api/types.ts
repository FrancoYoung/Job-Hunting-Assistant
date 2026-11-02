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
export type AccountOperation = 'LOGIN' | 'REGISTER' | 'LOGOUT' | 'GUEST' | 'PASSWORD'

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

export interface ContinuationContext {
  routeName: 'ResumeEditorPage'
  action: 'GENERATE_RESUME'
  draftId: string
  draftRevision: string
  targetId: string
  targetRevision: string
}
export interface ContinuationCapabilities { profileReady: boolean; targetReady: boolean; ready: boolean }
export type IntentState = 'WAITING_LOGIN' | 'WAITING_PROFILE' | 'WAITING_TARGET' | 'READY' | 'EXPIRED'
export type TransferState = 'PENDING' | 'CHECKING' | 'NEEDS_RESOLUTION' | 'READY' | 'RUNNING' | 'COMPLETED' | 'RETRY_REQUIRED' | 'BLOCKED_DEPENDENCY' | 'CANCELLED'
export type TargetContinuationState = 'PENDING' | 'RUNNING' | 'READY' | 'NEEDS_TARGET_SELECTION' | 'RETRY_REQUIRED' | 'BLOCKED_DEPENDENCY' | 'CANCELLED'
export interface FlowIntent extends ContinuationContext {
  intentId: string
  intentState: IntentState
  transferId: string | null
  transferState: TransferState | null
  targetState: TargetContinuationState
  contextVersion: number
  expiresAt: string
  targetDisplayName: string
  profileId: string | null
  profileRevision: string | null
  readyRoute: { name: 'ResumeEditorPage'; query: { intentId: string } } | null
}
export interface ProfileTransfer {
  transferId: string
  transferState: TransferState
  inspectionState: 'READY' | 'CONFLICT' | 'STALE' | null
  inspectionId: string | null
  inspectionExpiresAt: string | null
  conflictSummary: { affectedSections: string[]; itemCount: number } | null
  allowedActions: string[]
  profileId: string | null
  profileRevision: string | null
  retryAllowed: boolean
  attemptCount: number
  errorCode: string | null
}
export interface TransferResolution { inspectionId: string; resolutionToken: string | null }
export interface ContinuationTargetChange { targetId: string; targetRevision: string; expectedVersion: number }

export type CleanupModule = 'profile' | 'jobs' | 'resume' | 'aitools'
export interface DeletionPreview {
  user: AdminUser
  expectedVersion: number
  dependencies: { module: CleanupModule | 'account'; ready: boolean }[]
  canDelete: boolean
  blockReason: 'DEPENDENCY_NOT_READY' | 'ACCOUNT_STATE_CONFLICT' | null
  impactCategories: string[]
  existingJobId?: string | null
}
export type DeletionState = 'PENDING' | 'PREPARING' | 'CLEANING' | 'FINALIZING' | 'RETRY_REQUIRED' | 'BLOCKED_DEPENDENCY' | 'COMPLETED'
export type DeletionStepState = 'PENDING' | 'RUNNING' | 'IN_PROGRESS' | 'COMPLETED' | 'RETRY_REQUIRED' | 'BLOCKED_DEPENDENCY'
export interface DeletionStep {
  module: CleanupModule
  phase: 'PREPARE' | 'CLEANUP'
  state: DeletionStepState
  attemptCount: number
  errorCode: string | null
  retryAllowed: boolean
  nextRetryAt: string | null
}
export interface DeletionJob {
  jobId: string
  targetUserId: string
  state: DeletionState
  accountStatus: AccountStatus
  steps: DeletionStep[]
  retryAllowed: boolean
  createdAt: string
  completedAt: string | null
  errorCode: string | null
}
export interface DeletionConfirmation { confirmationUsername: string; expectedVersion: number }
export interface DeletionJobsPage { items: DeletionJob[]; page: number; size: number; total: number }
