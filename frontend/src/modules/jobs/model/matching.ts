/** Internal result view model; existing public JobTarget contract is unchanged. */
export type MatchStatus = 'MATCHED' | 'PARTIAL' | 'UNMET' | 'UNKNOWN'
export type MatchReason = 'SUPPORTED' | 'LOWER_LEVEL' | 'EXPLICIT_ABSENCE' | 'NO_EVIDENCE' | 'UNKNOWN_LEVEL' | 'CONFLICT'
export type MatchAction = 'USE_EVIDENCE' | 'SUPPLEMENT_FACTS' | 'LEARN' | 'RESOLVE_CONFLICT'

export interface MatchItem {
  requirement: {
    id: string; key: string; label: string; group: 'CORE' | 'BONUS'; weight: number
    requiredLevel: number | null; sourceQuote: string; learningAdvice: string
  }
  status: MatchStatus
  reason: MatchReason
  credit: number
  evidence: { key: string; factId: string; quote: string; level: number | null; explicitlyAbsent: boolean }[]
  action: MatchAction
  nextStep: string
}

export interface MatchResult {
  profileId: string; profileRevision: string; targetId: string; targetRevision: string
  normalizationVersion: string
  rule: { version: string; corePercent: number; bonusPercent: number }
  status: 'CALCULATED' | 'NOT_COMPUTABLE'
  score: number | null
  evidenceCoverage: number | null
  items: MatchItem[]
  rejectedEvidence: { key: string; factId: string; reason: 'FACT_NOT_FOUND' | 'FACT_UNCONFIRMED' | 'QUOTE_MISMATCH' }[]
}

export type MatchView = { state: 'idle' } | { state: 'loading'; message?: string } | { state: 'error'; message: string }
  | { state: 'ready'; result: MatchResult; stale: boolean }

export const statusLabels: Record<MatchStatus, string> = {
  MATCHED: '有证据支持', PARTIAL: '部分满足', UNMET: '已明确不满足', UNKNOWN: '待补充或核对',
}
export const reasonLabels: Record<MatchReason, string> = {
  SUPPORTED: '事实支持该项要求', LOWER_LEVEL: '已确认程度低于岗位要求',
  EXPLICIT_ABSENCE: '已确认没有相关能力或经历', NO_EVIDENCE: '未找到有效证据，不代表不会',
  UNKNOWN_LEVEL: '已有相关经历，但程度尚不明确', CONFLICT: '事实存在冲突，需要重新确认',
}
export const actionLabels: Record<MatchAction, string> = {
  USE_EVIDENCE: '可用作选材依据', SUPPLEMENT_FACTS: '补充真实经历', LEARN: '学习与实践建议', RESOLVE_CONFLICT: '核对冲突事实',
}
