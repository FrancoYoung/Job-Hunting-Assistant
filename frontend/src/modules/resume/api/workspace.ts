import { ApiError, request } from '@/shared/api/http'
import type { ResumeDocumentV1, SavedResumeRevisionV1 } from './contracts-v1'

export interface ResumeSummary { resumeId: string; title: string; currentVersionId: string | null; currentRevision: string | null; createdAt: string; updatedAt: string }
export interface ResumeView { resume: ResumeSummary; content: SavedResumeRevisionV1 | null }
export interface MutationReceipt { operationId: string; kind: string; resumeId: string; versionId: string | null; revision: string | null; taskId: string | null; appliedAt: string }
export interface VersionSummary { versionId: string; origin: string; sourceVersionId: string | null; headRevision: string; createdAt: string }
export interface SaveRequest { operationId: string; expectedVersionId: string | null; expectedRevision: string | null; document: ResumeDocumentV1 }
export interface ExportView {
  exportId: string; resumeId: string; versionId: string; revision: string; inputHash: string
  status: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED'
  errorCode: string | null; createdAt: string; updatedAt: string; current: boolean; scope: 'SAVED' | 'CANDIDATE'; pdfSha256: string | null
}
const root = '/api/resume/v1/resumes'
const path = (id: string) => `${root}/${encodeURIComponent(id)}`
const post = <T>(url: string, body: unknown) => request<T>(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
export const operationId = (): string => crypto.randomUUID()

export const workspaceApi = {
  list: () => request<ResumeSummary[]>(root),
  create: (title: string, operation = operationId()) => post<MutationReceipt>(root, { operationId: operation, title }),
  get: (id: string) => request<ResumeView>(path(id)),
  rename: (id: string, title: string, operation = operationId()) => post<MutationReceipt>(`${path(id)}/rename`, { operationId: operation, title }),
  save: (id: string, body: SaveRequest) => post<MutationReceipt>(`${path(id)}/save`, body),
  copy: (resume: ResumeSummary, title: string, operation = operationId()) => post<MutationReceipt>(`${path(resume.resumeId)}/copy`, {
    operationId: operation, title, sourceVersionId: resume.currentVersionId, sourceRevision: resume.currentRevision,
  }),
  delete: (resume: ResumeSummary, operation = operationId()) => post<MutationReceipt>(`${path(resume.resumeId)}/delete`, {
    operationId: operation, expectedVersionId: resume.currentVersionId, expectedRevision: resume.currentRevision,
  }),
  versions: (id: string) => request<VersionSummary[]>(`${path(id)}/versions`),
  revision: (id: string, version: string, revision?: string) => request<SavedResumeRevisionV1>(
    `${path(id)}/versions/${encodeURIComponent(version)}${revision ? `?revision=${encodeURIComponent(revision)}` : ''}`),
  restore: (resume: ResumeSummary, source: SavedResumeRevisionV1, operation = operationId()) => post<MutationReceipt>(`${path(resume.resumeId)}/restore`, {
    operationId: operation, sourceVersionId: source.versionId, sourceRevision: source.revision,
    expectedVersionId: resume.currentVersionId, expectedRevision: resume.currentRevision,
  }),
  exports: (id: string, versionId: string, revision: string) => request<ExportView[]>(`${path(id)}/exports?${new URLSearchParams({ versionId, revision })}`),
  export: (id: string, versionId: string, revision: string) => post<ExportView>(`${path(id)}/exports`, { versionId, revision }),
  exportStatus: (id: string, exportId: string) => request<ExportView>(`${path(id)}/exports/${encodeURIComponent(exportId)}`),
  pdf: async (id: string, exportId: string, download = false): Promise<Blob> => {
    let response: Response
    try { response = await fetch(`${path(id)}/exports/${encodeURIComponent(exportId)}/file?download=${download}`, {
      credentials: 'same-origin', cache: 'no-store', redirect: 'error', headers: { Accept: 'application/pdf, application/json' },
    }) } catch { throw new ApiError(0, 'NETWORK_ERROR', '无法下载 PDF，请检查连接后重试。') }
    if (!response.ok) {
      let error: { code?: string; message?: string } = {}
      try { error = await response.json() } catch { /* Never show an arbitrary proxy/server body. */ }
      throw new ApiError(response.status, error.code ?? 'PDF_UNAVAILABLE', 'PDF 暂不可访问，请检查登录状态或重新生成。')
    }
    if (!response.headers.get('Content-Type')?.startsWith('application/pdf'))
      throw new ApiError(response.status, 'INVALID_RESPONSE', '服务器没有返回有效 PDF。')
    const blob = await response.blob()
    if (blob.size === 0 || blob.size > 16 * 1024 * 1024 || await blob.slice(0, 5).text() !== '%PDF-')
      throw new ApiError(response.status, 'INVALID_RESPONSE', 'PDF 文件格式或大小不符合要求。')
    return blob
  },
}
export type WorkspaceApi = typeof workspaceApi

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    const messages: Record<string, string> = {
      REVISION_CONFLICT: '这份简历已在其他页面更新。你的输入仍保留；请先核对最新版本，再决定如何合并。',
      RESOURCE_NOT_FOUND: '简历或文件不存在、已删除，或不属于当前账号。',
      UNAUTHENTICATED: '登录已失效，请重新登录。',
      NOT_IMPLEMENTED: '当前服务未启用简历数据库，请连接已配置的 MySQL 后端。',
      STORAGE_UNAVAILABLE: '存储暂时不可用，输入已保留；请稍后重试同一次操作。',
      INVALID_CONTENT: '内容格式不合法，请检查必填项、链接及长度后重试。',
      PHOTO_DEPENDENCY_NOT_READY: '照片服务尚未接入，暂不能保存新的照片引用。',
    }
    return messages[error.code] ?? error.message
  }
  return '操作未完成，输入已保留，请稍后重试。'
}
export function exportError(code: string | null): string {
  const messages: Record<string, string> = {
    OVERFLOW: '内容超出 A4 单页。请精简描述、减少重复条目，或在允许范围内调整排版后重新保存。',
    FONT_MISSING: '内容包含当前字体无法显示的字符，或固定字体缺失。请检查特殊字符后重试。',
    TIMEOUT: 'PDF 编译超时，已保存的内容不受影响，可以重试。',
    BUSY: '编译任务已满，请稍后重试。',
    RUNTIME_MISSING: 'PDF 编译环境尚未配置，请联系项目维护者。',
    RUNTIME_NOT_FROZEN: 'PDF 运行资源尚未准备完成，请联系项目维护者。',
    RESOURCE_CHANGED: '固定排版资源已变化，当前 PDF 未更新，请联系项目维护者。',
    PHOTO_MISSING: '此修订的照片资源不可用，不能用另一张照片替代生成。',
    RENDERER_UNAVAILABLE: 'PDF 编译服务暂不可用，已保存内容仍保留，请稍后重试。',
    WORKER_INTERRUPTED: '服务重启中断了编译，已保存内容仍在，可以重试。',
    INTERRUPTED: '服务重启中断了编译，已保存内容仍在，可以重试。',
    CANCELLED: '任务已取消，未更新当前 PDF。',
  }
  return messages[code ?? ''] ?? 'PDF 未能生成。已保存内容仍保留，请稍后重试。'
}
