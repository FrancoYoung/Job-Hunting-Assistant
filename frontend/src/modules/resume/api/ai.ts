import { ApiError, request } from '@/shared/api/http'
import type { ResumeDocumentV1 } from './contracts-v1'
import { workspaceApi, type ExportView, type MutationReceipt } from './workspace'

export interface AiCapabilities { candidatesReady: boolean; scoresReady: boolean; notificationsReady: boolean; legacyComponentsReady: boolean; blockers: string[] }
export interface CandidateView {
  taskId: string; resumeId: string; state: 'PENDING' | 'READY' | 'BLOCKED' | 'CONFIRMED' | 'ABANDONED' | 'FAILED' | 'STALE' | 'EXPIRED'
  baseVersionId: string; baseRevision: string; current: boolean; candidateDocument: ResumeDocumentV1 | null
  changes: string[]; conflicts: string[]; contentSha256: string | null; expiresAt: string | null; errorCode: string | null
}
export interface ScoreBinding {
  ownerUserId: string; resumeId: string; versionId: string; revision: string; contentSha256: string
  profileRevision: string; profileSha256: string; targetId: string; targetRevision: string; targetSha256: string
}
export interface ScoreReport {
  scoreId: string; binding: ScoreBinding; overall: number; dimensions: { label: string; score: number; reason: string }[]
  suggestions: string[]; rubricVersion: string; createdAt: string; expiresAt: string
}
export interface ScoreView { taskId: string; resumeId: string; state: 'PENDING' | 'READY' | 'FAILED' | 'STALE' | 'EXPIRED'; current: boolean; report: ScoreReport | null; errorCode: string | null }
export interface NotificationView { eventId: string; taskId: string; state: 'PENDING' | 'SENT'; attempts: number; errorCode: string | null }
export interface TaskView { taskId: string; resumeId: string; kind: string; baseVersionId: string; baseRevision: string; state: string; createdAt: string; updatedAt: string }
export interface AiRequest { operationId: string; expectedVersionId: string; expectedRevision: string }
const path = (id: string) => `/api/resume/v1/resumes/${encodeURIComponent(id)}`
const candidatePath = (id: string, task: string) => `${path(id)}/candidates/${encodeURIComponent(task)}`
const post = <T>(url: string, body?: unknown) => request<T>(url, { method: 'POST', ...(body === undefined ? {} : { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }) })
export const aiApi = {
  capabilities: () => request<AiCapabilities>('/api/resume/v1/ai-capabilities'),
  createCandidate: (id: string, input: AiRequest & { message: string }) => post<CandidateView>(`${path(id)}/candidates`, input),
  candidate: (id: string, task: string) => request<CandidateView>(candidatePath(id, task)),
  confirm: (id: string, taskId: string) => post<MutationReceipt>(`${path(id)}/candidates/confirm`, { taskId }),
  abandon: (id: string, taskId: string) => post<TaskView>(`${path(id)}/candidates/abandon`, { taskId }),
  notification: (id: string, task: string) => request<NotificationView>(`${candidatePath(id, task)}/notification`),
  retryNotification: (id: string, task: string) => post<NotificationView>(`${candidatePath(id, task)}/notification/retry`),
  createScore: (id: string, input: AiRequest) => post<ScoreView>(`${path(id)}/scores`, input),
  score: (id: string, task: string) => request<ScoreView>(`${path(id)}/scores/${encodeURIComponent(task)}`),
  candidateExport: (id: string, task: string) => post<ExportView>(`${path(id)}/exports/candidates/${encodeURIComponent(task)}`),
  exportStatus: workspaceApi.exportStatus,
  candidatePdf: (id: string, exportId: string) => workspaceApi.pdf(id, exportId, false),
}
export type AiApi = typeof aiApi
export function aiError(error: unknown): string {
  const code = typeof error === 'string' ? error : error instanceof ApiError ? error.code : ''
  const messages: Record<string, string> = {
    AI_DEPENDENCY_NOT_READY: 'AI 服务尚未提供适配当前简历的接口；可继续手动编辑。',
    DEPENDENCY_NOT_READY: 'AI 服务尚未就绪；可继续手动编辑。',
    CANDIDATE_UNAVAILABLE: '候选服务尚未就绪，没有替换正式简历。',
    SCORE_UNAVAILABLE: '评分服务尚未就绪，不会显示替代评分。',
    INPUT_BASIS_REQUIRED: '这份简历尚未关联已确认经历与岗位依据，暂不能进行 AI 分析。',
    UNVERIFIED_MANUAL_CONTENT: '手工新增或改写的内容尚未确认，请先在经历库核实；不会自动当作已确认事实。',
    AI_BUSY: 'AI 任务服务繁忙，请稍后重试。',
    AI_TIMEOUT: 'AI 服务超时；正式简历保持不变，可检查任务后重试。',
    AI_INTERRUPTED: 'AI 请求被中断，可检查已有任务状态后重试。',
    AI_UNAVAILABLE: 'AI 服务暂不可用，已有简历可继续手动编辑。',
    AI_INVALID_RESPONSE: 'AI 返回内容不符合当前简历协议，没有写入正式版本。',
    AI_PROVIDER_FAILED: 'AI 服务未完成本次任务，可检查任务后重试。',
    AI_NOTIFICATION_FAILED: '正文已保存，但候选状态通知未完成，可单独重试通知。',
    IDEMPOTENCY_CONFLICT: '本次操作编号已用于其他输入，请发起新的任务。',
    TASK_STATE_CONFLICT: '候选状态已变化，请检查状态后继续。',
    REVISION_CONFLICT: '当前简历已变化，旧候选不能确认。请以最新保存内容重新生成候选。',
    CANDIDATE_STATE_CONFLICT: '候选状态已变化，请重新检查；不会重复保存。',
    CANDIDATE_EXPIRED: '候选已过期，请以当前已保存内容重新发起。',
    VALIDATION_BINDING_MISMATCH: '候选与事实校验依据不一致，不能确认保存。',
    FACT_VALIDATION_REJECTED: '候选存在事实冲突，不能确认保存。',
    VALIDATION_UNAVAILABLE: '事实校验尚未就绪，不能把候选保存为正式内容。',
    VALIDATION_TIMEOUT: '事实校验超时，正式简历保持不变。',
    INVALID_CONTENT: '请求或返回内容不符合要求，请检查后重试。',
    RESOURCE_NOT_FOUND: '所选任务不存在、已失效，或不属于当前账号。',
    NETWORK_ERROR: '连接中断；请重试当前操作或检查状态，不会重复创建版本。',
    BUSY: '任务服务繁忙，请稍后重试。',
    UNAUTHENTICATED: '登录已失效，请重新登录。',
  }
  return messages[code] ?? '操作未完成，请检查任务状态后重试；已有简历和本地输入仍保留。'
}
