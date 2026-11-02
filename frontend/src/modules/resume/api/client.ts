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
export const getResumeFacts = () => privateRequest<ConfirmedProfile>('/facts')
export const createResume = (input: ResumeCreate) => write<ResumeView>('', input)
export const saveResume = (id: string, input: ResumeSave) => write<ResumeView>(`/${encodeURIComponent(id)}`, input, 'PUT')
export const confirmResume = (id: string, baseRevision: number, taskId: string, selectedSectionIds: string[]) => write<ResumeView>(`/${encodeURIComponent(id)}/confirm`, { baseRevision, taskId, selectedSectionIds })
export const restoreResume = (id: string, baseRevision: number, versionId: string, requestId: string) => write<ResumeView>(`/${encodeURIComponent(id)}/restore`, { baseRevision, versionId, requestId })
export const copyResume = (id: string, baseRevision: number, requestId: string) => write<ResumeView>(`/${encodeURIComponent(id)}/copy`, { baseRevision, requestId })
export const deleteResume = (id: string, revision: number) => privateRequest<void>(`/${encodeURIComponent(id)}?revision=${revision}`, { method: 'DELETE' })
export async function getResumePdf(id: string, versionId: string): Promise<Blob> {
  const session = useAccountSession(), epoch = session.epoch.value
  const response = await fetch(`${root}/${encodeURIComponent(id)}/versions/${encodeURIComponent(versionId)}/pdf`, { credentials: 'same-origin', cache: 'no-store' })
  if (session.epoch.value !== epoch) throw new Error('登录身份已变化，请重新读取简历。')
  if (!response.ok) { const body = await response.json().catch(() => null); throw new Error(body?.message ?? 'PDF 导出失败，已保存版本未改变。') }
  if (!(response.headers.get('content-type') ?? '').includes('application/pdf')) throw new Error('导出结果不是有效 PDF。')
  const blob = await response.blob()
  if (session.epoch.value !== epoch) throw new Error('登录身份已变化，请重新读取简历。')
  return blob
}
