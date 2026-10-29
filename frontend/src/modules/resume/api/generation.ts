import { ApiError, request } from '@/shared/api/http'

export interface GenerationCapabilities {
  sourceReady: boolean; modelReady: boolean; validatorReady: boolean; ready: boolean; blockers: string[]
}
export type GenerationStatus = 'QUEUED' | 'GENERATING' | 'VALIDATING' | 'PDF_PENDING' | 'SUCCEEDED' | 'FAILED' | 'SAVED_PDF_FAILED'
export interface GenerationTask {
  taskId: string; resumeId: string; targetId: string; status: GenerationStatus
  contentStatus: 'NOT_SAVED' | 'SAVED'
  pdfStatus: 'NOT_REQUESTED' | 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED'
  errorCode: string | null; versionId: string | null; revision: string | null; exportId: string | null
  createdAt: string; updatedAt: string
}
const path = (resumeId: string) => `/api/resume/v1/resumes/${encodeURIComponent(resumeId)}/generations`
export const generationApi = {
  capabilities: () => request<GenerationCapabilities>('/api/resume/v1/generation-capabilities'),
  start: (resumeId: string, operationId: string, targetId: string) => request<GenerationTask>(path(resumeId), {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ operationId, targetId }),
  }),
  get: (resumeId: string, taskId: string) => request<GenerationTask>(`${path(resumeId)}/${encodeURIComponent(taskId)}`),
}
export type GenerationApi = typeof generationApi
export const generationPending = (task: GenerationTask | null): boolean => !!task && ['QUEUED', 'GENERATING', 'VALIDATING', 'PDF_PENDING'].includes(task.status)
export function generationError(error: unknown): string {
  const code = typeof error === 'string' ? error : error instanceof ApiError ? error.code : ''
  const messages: Record<string, string> = {
    PROFILE_NOT_READY: '已确认经历尚不可读取，请先在经历库中完成确认。',
    PROFILE_UNAVAILABLE: '经历库暂不可用；手动填写和保存仍可使用。',
    SOURCE_UNAVAILABLE: '经历或岗位服务暂不可用，尚未生成正式内容。',
    MODEL_UNAVAILABLE: '生成模型尚未就绪，暂不能启动定向生成。',
    VALIDATOR_UNAVAILABLE: '事实校验服务尚未就绪，不会保存未经校验的 AI 内容。',
    DEPENDENCY_NOT_READY: '定向生成所需的经历、模型或事实校验尚未就绪。',
    VALIDATION_FAILED: '生成内容未通过事实校验，没有写入正式简历。',
    VALIDATION_REJECTED: '生成内容存在事实冲突，没有写入正式简历。',
    INVALID_MODEL_OUTPUT: '模型返回的内容不符合要求，没有写入正式简历。',
    INVALID_CONTENT: '输入或生成内容不符合要求，请检查岗位目标后重试。',
    GENERATION_REQUIRES_EMPTY_RESUME: '此简历已有正文。首次生成只用于空草稿，现有内容可继续手动编辑。',
    GENERATION_IN_PROGRESS: '这份简历已有生成任务正在处理，请等待已有任务完成。',
    GENERATION_DEPENDENCY_NOT_READY: '定向生成所需的经历、模型或事实校验尚未就绪。',
    INPUT_BASIS_MISMATCH: '经历或岗位依据发生变化，本次结果未保存；请检查后发起新的生成任务。',
    REQUEST_TOO_LARGE: '已确认经历或岗位资料超出本次生成的大小限制，请精简资料后重试。',
    GENERATION_TIMEOUT: '生成或校验超时，没有将未通过校验的内容写入简历。',
    VALIDATION_INVALID: '事实校验未返回有效结论，没有写入正式简历。',
    GENERATION_FAILED: '生成未完成，正式简历未被本次结果替换，请检查后重试。',
    AI_NOT_CONFIGURED: '生成模型尚未配置，暂不能启动定向生成。',
    AI_UNAVAILABLE: '生成模型暂不可用，请稍后重新检查任务。',
    AI_INVALID_CONTENT: '模型返回的内容不符合要求，没有写入正式简历。',
    AI_INTERRUPTED: '模型调用被中断，尚未保存本次生成内容。',
    FACT_VALIDATION_FAILED: '生成内容未通过事实校验，没有写入正式简历。',
    INVALID_GENERATION_INPUT: '已确认经历或岗位目标不满足生成要求，请检查后重试。',
    REVISION_CONFLICT: '这份简历已被手动保存或其他页面更新，本次生成不能覆盖它。',
    GENERATION_NOT_ALLOWED: '此简历已有正文。首次生成只用于空草稿，现有内容可继续手动编辑。',
    RESOURCE_NOT_FOUND: '简历、岗位或生成任务不存在、已删除，或不属于当前账号。',
    UNAUTHENTICATED: '登录已失效，请重新登录后查询任务。',
    BUSY: '生成任务已满，请稍后重试。',
    WORKER_UNAVAILABLE: '生成任务服务暂不可用，请稍后重试。',
    WORKER_INTERRUPTED: '任务被服务重启中断，可检查保存状态后重试。',
    TIMEOUT: '生成或校验超时，没有将未通过校验的内容写入简历。',
    STORAGE_UNAVAILABLE: '存储暂不可用，请重新检查这次请求；已有内容仍保留。',
    NETWORK_ERROR: '连接中断，请重新检查这次请求，避免重复启动。',
    NOT_IMPLEMENTED: '当前服务未启用此能力，手动编辑仍可使用。',
  }
  return messages[code] ?? '生成未完成，请检查任务状态后重试；不会把未经校验的内容当作成功结果。'
}
