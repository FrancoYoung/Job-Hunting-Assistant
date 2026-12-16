import { request, ApiError } from '@/shared/api/http'
import { useAccountSession } from '@/modules/account'
import type { ModuleStatus } from '@/shared/types/module'
import type { ConfirmedProfile } from '@/modules/profile'
import type { ResumeCreate, ResumeSave, ResumeSummary, ResumeView } from './types'
export const getModuleStatus = () => request<ModuleStatus>('/api/resume/status')
const root = '/api/resume'
async function privateRequest<T>(path: string, init?: RequestInit): Promise<T> {
  const session = useAccountSession(), epoch = session.epoch.value
  const result = await request<T>(root + path, init)
  if (session.epoch.value !== epoch) throw new ApiError(0, 'SESSION_CHANGED', '登录身份已变化，请重新读取简历。')
  return result
}
function write<T>(path: string, body: unknown, method = 'POST') { return privateRequest<T>(path, { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }) }
export const listResumes = () => privateRequest<ResumeSummary[]>('')
export const getResume = (id: string) => privateRequest<ResumeView>(`/${encodeURIComponent(id)}`)
export type ResumeFacts = ConfirmedProfile & { bodyOffsets?: Record<string, number> }
export const getResumeFacts = () => privateRequest<ResumeFacts>('/facts')
export const createResume = (input: ResumeCreate) => write<ResumeView>('', input)
export const saveResume = (id: string, input: ResumeSave) => write<ResumeView>(`/${encodeURIComponent(id)}`, input, 'PUT')
export const confirmResume = (id: string, baseRevision: number, taskId: string, selectedSectionIds: string[]) => write<ResumeView>(`/${encodeURIComponent(id)}/confirm`, { baseRevision, taskId, selectedSectionIds })
export const restoreResume = (id: string, baseRevision: number, versionId: string, requestId: string) => write<ResumeView>(`/${encodeURIComponent(id)}/restore`, { baseRevision, versionId, requestId })
export const copyResume = (id: string, baseRevision: number, requestId: string) => write<ResumeView>(`/${encodeURIComponent(id)}/copy`, { baseRevision, requestId })
export const deleteResume = (id: string, revision: number) => privateRequest<void>(`/${encodeURIComponent(id)}?revision=${revision}`, { method: 'DELETE' })
export interface ResumePdf {
  blob: Blob; revision: string; current: boolean; pages: number | null; lastPageLines: number | null
}
export async function getResumePdf(id: string, versionId: string): Promise<Blob> {
  return (await getResumePdfFile(id, versionId)).blob
}
export async function getResumePdfFile(id: string, versionId: string, expectedRevision?: string, currentOnly = false): Promise<ResumePdf> {
  const session = useAccountSession(), epoch = session.epoch.value
  const query = new URLSearchParams()
  if (expectedRevision) query.set('expectedRevision', expectedRevision)
  if (currentOnly) query.set('currentOnly', 'true')
  const response = await fetch(`${root}/${encodeURIComponent(id)}/versions/${encodeURIComponent(versionId)}/pdf${query.size ? '?' + query : ''}`, { credentials: 'same-origin', cache: 'no-store' })
  if (session.epoch.value !== epoch) throw new Error('登录身份已变化，请重新读取简历。')
  if (!response.ok) { const body = await response.json().catch(() => null); throw new ApiError(response.status, body?.code ?? 'PDF_FAILED', body?.message ?? 'PDF 导出失败，已保存版本未改变。') }
  if (!(response.headers.get('content-type') ?? '').includes('application/pdf')) throw new Error('导出结果不是有效 PDF。')
  const revision = response.headers.get('X-Resume-Revision') ?? ''
  const current = response.headers.get('X-Resume-Current') === 'true'
  if ((expectedRevision && revision !== expectedRevision) || (currentOnly && !current)) {
    throw new ApiError(409, 'RESUME_PDF_STALE', '无法核对当前简历，请重新读取后导出 PDF。')
  }
  const blob = await response.blob()
  if (await blob.slice(0, 5).text() !== '%PDF-') throw new Error('PDF 文件内容无效，请重试。')
  if (session.epoch.value !== epoch) throw new Error('登录身份已变化，请重新读取简历。')
  const count = (header: string) => {
    const value = Number(response.headers.get(header))
    return Number.isSafeInteger(value) && value > 0 ? value : null
  }
  return { blob, revision, current, pages: count('X-Resume-Pages'), lastPageLines: count('X-Resume-Last-Page-Lines') }
}
