import type { ResumeSnapshot } from '@/modules/resume'
import type { ProfileSnapshot } from '@/modules/profile'
import type { ChangeProposal } from './types'
import { accountRequest as request } from './accountRequest'

export interface CopilotInfo { configured: boolean; model: string; mode: string; csrfHeader: string; csrfToken: string; storageMode?: 'MYSQL' | 'MEMORY'; retentionDays?: number; promptVersion?: string }
export interface ConversationSummary { id: string; state: string; source: string; createdAt: string; expiresAt: string; title: string; resumeId: string | null; versionId: string | null }
export interface CopilotStart {
  resumeId?: string; versionId?: string; localResume?: ResumeSnapshot; localFacts?: ProfileSnapshot
  localConfirmed: boolean; externalProcessingConsent: boolean
  allowAutonomousChanges?: boolean
  shareResumeContact?: boolean
  targetId?: string
  expectedResumeRevision?: string
}
export interface AnswerSyncInput { id: string; question: string; answer: string; factId?: string }
export interface AnswerSubmission { requestId: string; answers: AnswerSyncInput[]; allowProfileSync: boolean }
export interface CopilotResult {
  status: 'READY' | 'BLOCKED'; source: string; requirements: string[]
  checks: { sectionId: string; status: string; factIds: string[]; reason: string; evidence: { factId: string; quote: string }[] }[]
  proposal: ChangeProposal
}
export interface CopilotConversation {
  id: string; state: 'OPEN' | 'CHATTING' | 'ENDING' | 'END_FAILED' | 'ENDED'; source: string; expiresAt: string
  base: ResumeSnapshot; messages: { role: string; content: string }[]; taskId: string | null
  result: CopilotResult | null; errorCode: string | null; errorMessage: string | null
  target?: import('@/modules/jobs').JobTargetDetails | null
  analysis?: { gaps: { requirement: string; status: 'COVERED' | 'AVAILABLE' | 'MISSING'; factIds: string[]; reason: string; question: string }[] } | null
  scoreOrigin?: { scoreId: string; suggestionId: string; sectionId: string; dimension: string; target: import('@/modules/jobs').JobTarget | null } | null
  adoption?: { status: 'ADOPTED' | 'NOT_ADOPTED' | 'UNAVAILABLE'; resumeId: string; versionId: string | null;
    versionNumber: number; label: string | null; savedAt: string | null; currentVersion: boolean; selectedSectionIds?: string[] | null } | null
  autoAdoption?: { state: 'PENDING' | 'RUNNING' | 'FAILED' | 'DONE'; message: string | null } | null
  assistantIntent?: 'DISCUSS' | 'CLARIFY' | 'EDIT'
  questions?: { id: string; prompt: string; options: string[]; kind?: 'FACT' | 'PREFERENCE' | null }[]
  allowAutonomousChanges?: boolean
  shareResumeContact?: boolean
}
const root = '/api/ai-tools/copilot'
let info: CopilotInfo | null = null
export async function openCopilotSession() { info = await request<CopilotInfo>(`${root}/session`); return info }
export async function mutate<T>(path: string, body?: unknown, method = 'POST'): Promise<T> {
  return request<T>(`${root}${path}`, { method, headers: { 'Content-Type': 'application/json' },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }) })
}
export const startCopilot = (input: CopilotStart) => mutate<CopilotConversation>('/conversations', input)
export const getConversation = (id: string, signal?: AbortSignal) =>
  request<CopilotConversation>(`${root}/conversations/${encodeURIComponent(id)}`, signal ? { signal } : undefined)
export const listConversations = () => request<ConversationSummary[]>(`${root}/conversations`)
export const sendCopilotMessage = (id: string, requestId: string, content: string) =>
  mutate<CopilotConversation>(`/conversations/${encodeURIComponent(id)}/messages`, { requestId, content })
export const endCopilot = (id: string) => mutate<CopilotConversation>(`/conversations/${encodeURIComponent(id)}/end`)
export const syncCopilotAnswers = (id: string, submission: AnswerSubmission) =>
  mutate<CopilotConversation>(`/conversations/${encodeURIComponent(id)}/answers/sync`, submission)
export const analyzeExperiences = (id: string) => mutate<CopilotConversation>(`/conversations/${encodeURIComponent(id)}/analysis`)
export const deleteConversation = (id: string) => mutate<void>(`/conversations/${encodeURIComponent(id)}`, undefined, 'DELETE')
export const getProposal = (taskId: string) => request<ChangeProposal>(`${root}/proposals/${encodeURIComponent(taskId)}`)
export const testCopilotConnection = () => mutate<{ connected: boolean; model: string; promptVersion: string }>('/connection-test', {})
