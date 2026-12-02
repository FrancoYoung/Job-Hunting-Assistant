import { request } from '@/shared/api/http'
import type { ModuleStatus } from '@/shared/types/module'
import type { ProfileTransfer } from '@/modules/account'
import type { ProfileDocument, Preferences, ProfileSnapshot, ProfileCheck, MigrationPreview, MigrationRequest, ImportPreview, PdfOriginal, PdfImportResult, ConfirmedProfile, ContinuationReview, ContinuationStrategy, ProfileLoginReceipt, ServerDraftReference, ProfileContinuationTask } from './types'
export const getModuleStatus = () => request<ModuleStatus>('/api/profile/status')

function json(method: string, data?: unknown): RequestInit {
  // A configures the shared request client with the current session's exact CSRF header/token.
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) }
}
export const loadProfile = () => request<ProfileDocument>('/api/profile')
export const saveProfile = (document: ProfileDocument, expectedRevision: number) => request<ProfileDocument>('/api/profile', json('PUT', { document, expectedRevision }))
export const loadConfirmedSnapshot = () => request<ProfileSnapshot>('/api/profile/snapshot')
export const loadSnapshotAt = (revision: number) => request<ProfileSnapshot>(`/api/profile/snapshots/${revision}`)
export const loadCompleteness = () => request<ProfileCheck>('/api/profile/completeness')
export const savePreferences = (preferences: Preferences, expectedRevision: number) => request<ProfileDocument>('/api/profile/preferences', json('PUT', { preferences, expectedRevision }))
export const previewMigration = (draft: ProfileDocument) => request<MigrationPreview>('/api/profile/migration/preview', json('POST', draft))
export const confirmMigration = (data: MigrationRequest) => request<ProfileDocument>('/api/profile/migration/confirm', json('POST', data))
export const previewTextImport = (text: string, useAi = false) => request<ImportPreview>('/api/profile/imports/text/preview', json('POST', { text, useAi }))
export const loadConfirmedProfile = () => request<ConfirmedProfile>('/api/profile/confirmed')
export const loadConfirmedProfileAt = (revision: number) => request<ConfirmedProfile>(`/api/profile/confirmed/${revision}`)
export const uploadPdf = (file: File, useAi = false) => request<PdfImportResult>('/api/profile/imports/pdf', {
  method: 'POST', headers: { 'Content-Type': 'application/pdf', 'X-Pdf-Filename': encodeURIComponent(file.name), 'X-Import-Ai': String(useAi) }, body: file,
})
export const loadOriginals = () => request<PdfOriginal[]>('/api/profile/originals')
export const deleteOriginal = (importId: string) => request<void>(`/api/profile/originals/${encodeURIComponent(importId)}`, json('DELETE'))
export const originalDownloadUrl = (importId: string) => `/api/profile/originals/${encodeURIComponent(importId)}/content`
export const readServerGuestDraft = () => request<ProfileDocument>('/api/profile/guest-draft')
export const saveServerGuestDraft = (document: ProfileDocument, expectedRevision: number) => request<ProfileDocument>('/api/profile/guest-draft', json('PUT', { expectedRevision, document }))
export const readContinuationReview = (transferId: string) => request<ContinuationReview>(`/api/profile/continuation/${encodeURIComponent(transferId)}`)
export const createContinuationResolution = (transferId: string, inspectionId: string, strategy: ContinuationStrategy) =>
  request<{ resolutionToken: string }>(`/api/profile/continuation/${encodeURIComponent(transferId)}/resolution`, json('POST', { inspectionId, strategy }))
export const prepareProfileLogin = (reference: ServerDraftReference) => request<ProfileLoginReceipt>('/api/profile/guest-draft/login-receipt', json('POST', { draftId: reference.draftId, revision: reference.revision }))
export const claimProfileContinuation = (receipt: string) => request<ContinuationReview>('/api/profile/continuation/claim', json('POST', { receipt }))
export const inspectProfileContinuation = (transferId: string) => request<ContinuationReview>(`/api/profile/continuation/${encodeURIComponent(transferId)}/inspect`, json('POST'))
export const applyProfileContinuation = (transferId: string, inspectionId: string, resolutionToken: string) =>
  request<ContinuationReview>(`/api/profile/continuation/${encodeURIComponent(transferId)}/apply`, json('POST', { inspectionId, resolutionToken }))
export const inspectAccountProfileContinuation = (transferId: string) =>
  request<ProfileTransfer>(`/api/account/transfers/${encodeURIComponent(transferId)}/inspect`, json('POST', {}))
export const readProfileContinuations = () => request<ProfileContinuationTask[]>('/api/profile/continuations')
