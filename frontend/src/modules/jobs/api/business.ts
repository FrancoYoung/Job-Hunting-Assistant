import { ApiError, request } from '@/shared/api/http'
import type { MatchItem, MatchResult } from '../model/matching'
export type Kind = 'profiles' | 'recruitments'
export interface Resource<T> { id: string; revision: number; updatedAt: string; value: T }
export interface Page<T> { items: T[]; total: number; page: number; size: number }
export interface Category { name: string; parentId: string }
export interface Posting {
  title: string; categoryId: string; directionId: string; company: string; responsibilities: string; rawJd: string
  requirements: MatchItem['requirement'][]
  conditions: { city: string; education: string; grade: string }
  status: string; source: string; sourceUrl: string; sourceKey: string; validUntil: string | null
  sourceEvidence?: { provider: string; retrievedAt: string; publishedDate: string; employmentType: string; cities: string[]; reviewAfter: string; contentHash: string } | null
}
export interface Draft { rawText: string; status: string; parser: string; candidate: Posting; errorCode: string }
export interface Snapshot { sourceType: string; sourceId: string; sourceRevision: number; target: Posting }
export interface Assessment { snapshotId: string; result: MatchResult }
export interface Run { source: string; status: string; received: number; created: number; skipped: number; errorCode: string; startedAt: string; finishedAt: string | null }
export interface Recommendation {
  posting: Resource<Posting>
  match: MatchResult | null
  conditions: { field: string; expected: string; actual: string; status: string }[]
  basis?: 'EXPERIENCE' | 'PREFERENCE' | 'DISCOVERY'
  experienceTitles?: Record<string, string>
}
export interface Capabilities { storage: string; aiConfigured: boolean; sourceConfigured: boolean }
export type ProfileStatus = 'LOGIN_REQUIRED' | 'NOT_READY' | 'EMPTY' | 'READY' | 'UNAVAILABLE'
export interface RecommendationFilters { keyword: string; categoryId: string; city: string; directionId: string; education?: string }
type RecommendationOptions = { expectedProfileRevision: string; includeAlternatives?: false } | { expectedProfileRevision?: string; includeAlternatives: true }
export const emptyPosting = (): Posting => ({ title: '', categoryId: '', directionId: '', company: '', responsibilities: '', rawJd: '', requirements: [], conditions: { city: '', education: '', grade: '' }, status: 'DRAFT', source: 'MANUAL', sourceUrl: '', sourceKey: '', validUntil: null })
const root = '/api/jobs'
const encode = encodeURIComponent
function write<T>(path: string, method: string, body?: unknown) {
  // A's shared request supplies the session and CSRF token.
  return request<T>(root + path, { method, headers: { 'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) })
}
export const capabilities = () => request<Capabilities>(root + '/capabilities')
export const profileReadiness = () => request<{ status: ProfileStatus }>(root + '/profile-readiness')
export const categories = () => request<Resource<Category>[]>(root + '/categories')
export const listPostings = (kind: Kind, query: Record<string, string>, admin = false) => request<Page<Resource<Posting>>>(`${root}/${admin ? 'admin/' : ''}${kind}?${new URLSearchParams(query)}`)
export const getPosting = (kind: Kind, id: string) => request<Resource<Posting>>(`${root}/${kind}/${encode(id)}`)
export const savePosting = (kind: Kind, value: Posting, existing?: Resource<Posting>) => existing ? write<Resource<Posting>>(`/admin/${kind}/${encode(existing.id)}`, 'PATCH', { baseRevision: existing.revision, value }) : write<Resource<Posting>>(`/admin/${kind}`, 'POST', value)
export const archivePosting = (kind: Kind, value: Resource<Posting>) => write<Resource<Posting>>(`/admin/${kind}/${encode(value.id)}?revision=${value.revision}`, 'DELETE')
export const saveCategory = (value: Category, existing?: Resource<Category>) => existing ? write<Resource<Category>>(`/admin/categories/${encode(existing.id)}`, 'PATCH', { baseRevision: existing.revision, value }) : write<Resource<Category>>('/admin/categories', 'POST', value)
export const deleteCategory = (value: Resource<Category>) => write<void>(`/admin/categories/${encode(value.id)}?revision=${value.revision}`, 'DELETE')
export const listJdAnalyses = () => request<Resource<Draft>[]>(`${root}/jd-analyses`)
export const createJd = (rawText: string) => write<Resource<Draft>>('/jd-analyses', 'POST', { rawText })
export const getJd = (id: string) => request<Resource<Draft>>(`${root}/jd-analyses/${encode(id)}`)
export const parseJd = (draft: Resource<Draft>) => write<Resource<Draft>>(`/jd-analyses/${encode(draft.id)}/parse`, 'POST', { baseRevision: draft.revision })
export const confirmJd = (draft: Resource<Draft>, value: Posting) => write<Resource<Draft>>(`/jd-analyses/${encode(draft.id)}/confirm`, 'POST', { baseRevision: draft.revision, value })
export const listTargetSnapshots = () => request<Resource<Snapshot>[]>(`${root}/target-snapshots`)
export const selectTarget = (sourceType: string, sourceId: string, sourceRevision: number) => write<Resource<Snapshot>>('/target-snapshots', 'POST', { sourceType, sourceId, sourceRevision })
export const getTargetDetails = (id: string) => request<import('./types').JobTargetDetails>(`${root}/target-snapshots/${encode(id)}/details`)
export const getMaterialEvidence = (id: string, profileRevision: string) =>
  request<import('./types').MaterialEvidence>(`${root}/target-snapshots/${encode(id)}/materials?${new URLSearchParams({ profileRevision })}`)
export const profileRevision = () => request<{ revision: string }>(root + '/profile-revision')
export const matchTarget = (snapshotId: string, expectedProfileRevision: string) => write<Resource<Assessment>>('/matches', 'POST', { snapshotId, expectedProfileRevision })
export async function analyzeTarget(sourceType: string, sourceId: string, sourceRevision: number) {
  const profile = await profileRevision()
  const snapshot = await selectTarget(sourceType, sourceId, sourceRevision)
  const assessment = await matchTarget(snapshot.id, profile.revision)
  return { snapshot, assessment }
}
export async function latestMatch(sourceType: string, sourceId: string) {
  try {
    return await request<{ assessment: Resource<Assessment>; stale: boolean }>(`${root}/matches/latest?${new URLSearchParams({ sourceType, sourceId })}`)
  } catch (error) {
    if (error instanceof ApiError && error.code === 'JOBS_NOT_FOUND') {
      throw new ApiError(error.status, error.code, '该岗位暂无可查看的匹配记录。请先点击“分析经历匹配”。')
    }
    throw error
  }
}
export const recommend = (kind: Kind, filters: RecommendationFilters, options: RecommendationOptions) =>
  write<Recommendation[]>(kind === 'profiles' ? '/recommendations' : '/recruitment-recommendations', 'POST', { ...filters, ...options })
export const collectionRuns = () => request<Resource<Run>[]>(root + '/admin/collection-runs')
export interface CampusSource { id: string; name: string; scope: string; url: string }
export interface CampusResult {
  source: string; status: string; scanned: number; received: number; created: number; updated: number
  preserved: number; skipped: number; bounded: boolean; errorCode: string
  failedDetails?: number; failedPages?: number
}
export interface CampusBatch { status: string; startedAt: string; finishedAt: string | null; results: CampusResult[] }
export const campusSources = () => request<CampusSource[]>(root + '/admin/public-collection/sources')
export const campusRuns = () => request<Resource<CampusBatch>[]>(root + '/admin/public-collection/runs')
export const collectCampus = (sources: string[]) => write<Resource<CampusBatch>>('/admin/public-collection/runs', 'POST', { sources })
export const collect = () => write<Resource<Run>>('/admin/collection-runs', 'POST', {})
export const seedCatalog = () => write<{ created: number }>('/admin/seed-catalog', 'POST', {})
export const messageOf = (error: unknown) => error instanceof Error ? error.message : '操作失败，请稍后重试'
