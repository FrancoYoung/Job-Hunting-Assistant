import type { JobTarget } from '@/modules/jobs'
import type { CopilotConversation } from './copilot'
import { mutate } from './copilot'
import { accountRequest as request } from './accountRequest'

export interface ScoreQuote { sectionId: string; quote: string; factIds: string[] }
export interface ScoreDimension { code: string; label: string; weight: number; score: number; level: number | null; reason: string; evidence: ScoreQuote[] }
export interface ScoreSuggestion { id: string; dimension: string; sectionId: string; issue: string; action: string; kind: 'REPHRASE' | 'CONFIRM_FACT'; factIds: string[] }
export interface ScoreReport {
  id: string; conversationId: string; requestId: string; createdAt: string; expiresAt: string
  source: string; resumeId: string; baseVersionId: string; baseRevision: string; profileRevision: string
  target: JobTarget | null; targetStatus: 'NO_TARGET' | 'EVALUATED' | 'NO_CORE_REQUIREMENTS'
  contextHash: string; rubricVersion: string; model: string; overall: number; dimensions: ScoreDimension[]
  requirements: { id: string; text: string; status: 'FULL' | 'PARTIAL' | 'MISSING' | 'UNVERIFIED'; reason: string; evidence: ScoreQuote[] }[]
  suggestions: ScoreSuggestion[]
}
export interface SavedScorePanel {
  versionId: string; revision: string; profileRevision: string
  targetTitle: string; company: string; sections: { sectionId: string; title: string }[]
  reports: ScoreReport[]
}
export interface ScoreRequest {
  requestId: string; localTarget?: JobTarget; externalProcessingConsent: boolean
  expectedVersionId?: string; expectedRevision?: string
}
export const getScorePanel = (conversationId: string) =>
  request<SavedScorePanel>(`/api/ai-tools/copilot/conversations/${encodeURIComponent(conversationId)}/score-panel`)
export const createScore = (conversationId: string, input: ScoreRequest) => mutate<ScoreReport>(`/conversations/${encodeURIComponent(conversationId)}/scores`, input)
export const listScores = (conversationId: string) => request<ScoreReport[]>(`/api/ai-tools/copilot/conversations/${encodeURIComponent(conversationId)}/scores`)
export const getScore = (id: string) => request<ScoreReport>(`/api/ai-tools/copilot/scores/${encodeURIComponent(id)}`)
export const optimizeScore = (id: string, suggestionId: string, requestId: string) =>
  mutate<CopilotConversation>(`/scores/${encodeURIComponent(id)}/suggestions/${encodeURIComponent(suggestionId)}/conversation`, { requestId })
