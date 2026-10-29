import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { aiApi, type AiCapabilities, type CandidateView, type ScoreView } from '../api/ai'
import type { SavedResumeRevisionV1 } from '../api/contracts-v1'
import { AiController } from './ai'
import { deferred, documentFixture, exportFixture, receiptFixture, savedFixture } from './fixtures.test-support'

const ready: AiCapabilities = { candidatesReady: true, scoresReady: true, notificationsReady: true, legacyComponentsReady: false, blockers: [] }
const confirmedDocument = () => { const doc = documentFixture(); doc.sections[0].entries[0].bullets[0].verification = 'CONFIRMED'; doc.sections[0].entries[0].bullets[0].factIds = ['f1']; return doc }
const saved = (revision = 'r1'): SavedResumeRevisionV1 => ({ ...savedFixture(revision), document: confirmedDocument(), basis: {
  profile: { profileId: 'profile', revision: 'p1', facts: [{ factId: 'f1', module: 'project', originalText: '已确认描述', confirmed: true }] },
  target: { targetId: 'target', revision: 't1', title: '岗位', sourceType: 'JD', coreRequirements: ['职责'], bonusRequirements: [] },
} })
const candidate = (overrides: Partial<CandidateView> = {}): CandidateView => ({ taskId: 'candidate-1', resumeId: 'resume-1', state: 'READY', baseVersionId: 'version-1', baseRevision: 'r1', current: true,
  candidateDocument: documentFixture(), changes: ['精简描述'], conflicts: [], contentSha256: 'sha', expiresAt: '2099-01-01T00:00:00Z', errorCode: null, ...overrides })
const score = (): ScoreView => ({ taskId: 'score-1', resumeId: 'resume-1', state: 'READY', current: true, errorCode: null, report: {
  scoreId: 'score-1', binding: { ownerUserId: 'owner-1', resumeId: 'resume-1', versionId: 'version-1', revision: 'r1', contentSha256: 'content', profileRevision: 'p1', profileSha256: 'profile', targetId: 'target', targetRevision: 't1', targetSha256: 'target' },
  overall: 75, dimensions: [{ label: '表达', score: 75, reason: '可更简洁' }], suggestions: ['精简已有职责'], rubricVersion: 'v1', createdAt: '2026-10-29T00:00:00Z', expiresAt: '2099-01-01T00:00:00Z',
} })
function fixture(sleep: () => Promise<void> = async () => {}) {
  const api = { ...aiApi, capabilities: vi.fn().mockResolvedValue(ready), createCandidate: vi.fn().mockResolvedValue(candidate()), candidate: vi.fn().mockResolvedValue(candidate()),
    confirm: vi.fn().mockResolvedValue({ ...receiptFixture(), taskId: 'candidate-1', kind: 'CONFIRM' }),
    abandon: vi.fn().mockResolvedValue({ taskId: 'candidate-1', resumeId: 'resume-1', state: 'ABANDONED' }),
    notification: vi.fn().mockResolvedValue({ eventId: 'event', taskId: 'candidate-1', state: 'PENDING', attempts: 1, errorCode: 'NOT_READY' }),
    retryNotification: vi.fn().mockResolvedValue({ eventId: 'event', taskId: 'candidate-1', state: 'SENT', attempts: 2, errorCode: null }),
    createScore: vi.fn().mockResolvedValue(score()), score: vi.fn().mockResolvedValue(score()),
    candidateExport: vi.fn().mockResolvedValue(exportFixture({ scope: 'CANDIDATE' })), exportStatus: vi.fn(), candidatePdf: vi.fn(),
  }
  let n = 0; const received = vi.fn(), ai = new AiController(api, sleep, () => `op-${++n}`, received)
  ai.setContext(saved(), false); ai.state.capabilities = ready; ai.state.message = '精简已有描述'
  return { api, ai, received }
}
describe('candidate and score lifecycle boundaries', () => {
  it('fails closed for missing providers while retaining the requested wording', async () => {
    const { api, ai } = fixture(); ai.state.capabilities = { ...ready, candidatesReady: false, scoresReady: false }
    await ai.createCandidate(); await ai.createScore()
    expect(api.createCandidate).not.toHaveBeenCalled(); expect(api.createScore).not.toHaveBeenCalled(); expect(ai.state.message).toBe('精简已有描述')
  })
  it('requires a trusted basis and does not promote manual content into confirmed candidate facts', async () => {
    const { api, ai } = fixture(); ai.setContext(savedFixture(), false); await ai.createCandidate(); await ai.createScore()
    expect(api.createCandidate).not.toHaveBeenCalled(); expect(api.createScore).not.toHaveBeenCalled()
    ai.setContext({ ...saved(), document: documentFixture() }, false); await ai.createCandidate(); await ai.createScore()
    expect(api.createCandidate).not.toHaveBeenCalled(); expect(api.createScore).toHaveBeenCalledOnce()
    expect(ai.state.candidateError).toContain('尚未确认')
  })
  it('retries an ambiguous candidate request with the same operation and sends no client approvals', async () => {
    const { api, ai } = fixture(); api.createCandidate.mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR', 'private details'))
    await ai.createCandidate(); await ai.createCandidate()
    expect(api.createCandidate.mock.calls[0]).toEqual(['resume-1', { operationId: 'op-1', expectedVersionId: 'version-1', expectedRevision: 'r1', message: '精简已有描述' }])
    expect(api.createCandidate.mock.calls[1]).toEqual(api.createCandidate.mock.calls[0]); expect(ai.state.message).toBe('精简已有描述')
  })
  it('uses a new operation only for an explicit new candidate attempt', async () => {
    const { api, ai } = fixture(); api.createCandidate.mockResolvedValueOnce(candidate({ state: 'FAILED', errorCode: 'AI_FAILED' }))
    await ai.createCandidate(); await ai.createCandidate(true)
    expect(api.createCandidate.mock.calls[1][1].operationId).toBe('op-2')
  })
  it('separates confirmation success from failed notification and retries only the notification', async () => {
    const { api, ai } = fixture(); await ai.createCandidate(); api.notification.mockRejectedValue(new Error('offline'))
    await ai.confirm(); expect(ai.state.receipt?.revision).toBe('r2'); expect(ai.state.candidate?.state).toBe('CONFIRMED')
    expect(ai.state.notificationError).toContain('正文保存不受影响'); await ai.checkNotification(true); await ai.confirm()
    expect(api.confirm).toHaveBeenCalledOnce(); expect(api.retryNotification).toHaveBeenCalledWith('resume-1', 'candidate-1')
    expect(ai.state.notification?.state).toBe('SENT')
  })
  it('blocks duplicate confirmations while the first receipt is pending', async () => {
    const { api, ai } = fixture(), receipt = deferred<ReturnType<typeof receiptFixture>>()
    await ai.createCandidate(); api.confirm.mockReturnValue(receipt.promise)
    const sending = ai.confirm(); await ai.confirm(); expect(api.confirm).toHaveBeenCalledOnce()
    receipt.resolve({ ...receiptFixture(), taskId: 'candidate-1' }); await sending
  })
  it('invalidates old scores and blocks new AI work until a confirmed version is loaded', async () => {
    const { api, ai } = fixture(); await ai.createCandidate(); await ai.createScore(); expect(ai.scoreCurrent).toBe(true)
    await ai.confirm(); expect(ai.scoreCurrent).toBe(false); expect(ai.candidateInputReady).toBe(false); expect(ai.scoreInputReady).toBe(false)
    await ai.checkScore(); expect(ai.scoreCurrent).toBe(false)
    await ai.createCandidate(true); await ai.createScore(true); expect(api.createCandidate).toHaveBeenCalledOnce(); expect(api.createScore).toHaveBeenCalledOnce()
    ai.setContext(saved('r2'), false); expect(ai.candidateInputReady).toBe(true); expect(ai.scoreInputReady).toBe(true); expect(ai.scoreCurrent).toBe(false)
  })
  it('retains the candidate on revision conflict and never confirms a changed or dirty base', async () => {
    const { api, ai } = fixture(); await ai.createCandidate(); api.confirm.mockRejectedValue(new ApiError(409, 'REVISION_CONFLICT', 'conflict'))
    await ai.confirm(); expect(ai.state.receipt).toBeNull(); expect(ai.state.candidate?.state).toBe('READY')
    ai.setContext(saved(), true); expect(ai.canConfirm).toBe(false); await ai.confirm()
    ai.setContext(saved('r2'), false); expect(ai.canConfirm).toBe(false); await ai.confirm(); expect(api.confirm).toHaveBeenCalledOnce()
  })
  it('abandonment invalidates late candidate polling and creates no saved receipt', async () => {
    const gate = deferred<void>(), { api, ai } = fixture(() => gate.promise)
    api.createCandidate.mockResolvedValue(candidate({ state: 'PENDING', candidateDocument: null }))
    const creating = ai.createCandidate(); await vi.waitFor(() => expect(ai.state.candidate?.state).toBe('PENDING'))
    await ai.abandon(); gate.resolve(); await creating
    expect(ai.state.candidate?.state).toBe('ABANDONED'); expect(ai.state.receipt).toBeNull(); expect(api.confirm).not.toHaveBeenCalled()
  })
  it('rejects ready candidates with mismatched identities or unresolved conflicts', async () => {
    const { api, ai } = fixture(); api.createCandidate.mockResolvedValueOnce(candidate({ resumeId: 'other' }))
    await ai.createCandidate(); expect(ai.state.candidate).toBeNull()
    api.createCandidate.mockResolvedValueOnce(candidate({ conflicts: ['事实冲突'] })); await ai.createCandidate(true)
    expect(ai.state.candidate).toBeNull(); expect(ai.canConfirm).toBe(false)
  })
  it('does not attach results after session clearing', async () => {
    const { api, ai, received } = fixture(), late = deferred<CandidateView>(), caps = deferred<AiCapabilities>()
    api.createCandidate.mockReturnValue(late.promise); api.capabilities.mockReturnValue(caps.promise)
    const creating = ai.createCandidate(), checking = ai.capabilities(); ai.clear(); late.resolve(candidate()); caps.resolve(ready)
    await Promise.all([creating, checking]); expect(ai.state.candidate).toBeNull(); expect(ai.state.capabilities).toBeNull(); expect(received).not.toHaveBeenCalled()
  })
  it.each(['revision', 'targetRevision', 'ownerUserId'] as const)('rejects scores for a different %s', async field => {
    const { api, ai } = fixture(), wrong = score(); wrong.report!.binding[field] = 'different'
    api.createScore.mockResolvedValue(wrong); await ai.createScore()
    expect(ai.state.score).toBeNull(); expect(ai.scoreCurrent).toBe(false)
  })
  it('marks a score stale immediately on manual edits and keeps its suggestions out of candidate input', async () => {
    const { api, ai } = fixture(); await ai.createScore(); expect(ai.scoreCurrent).toBe(true)
    ai.setContext(saved(), true); ai.useSuggestion(0); expect(ai.scoreCurrent).toBe(false); expect(ai.state.message).toBe('精简已有描述')
    ai.setContext(saved(), false); expect(ai.scoreCurrent).toBe(false); expect(api.createCandidate).not.toHaveBeenCalled()
  })
  it('rejects late scores after editing or changing saved revision', async () => {
    const { api, ai, received } = fixture(), late = deferred<ScoreView>()
    api.createScore.mockReturnValue(late.promise); const scoring = ai.createScore(); ai.setContext(saved('r2'), false)
    late.resolve(score()); await scoring; expect(ai.state.score).toBeNull(); expect(received).not.toHaveBeenCalled()
  })
  it('keeps a score request operation stable on retry and never saves a suggestion directly', async () => {
    const { api, ai } = fixture(); api.createScore.mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR', 'lost'))
    await ai.createScore(); await ai.createScore(); expect(api.createScore.mock.calls[1]).toEqual(api.createScore.mock.calls[0])
    ai.useSuggestion(0); expect(ai.state.message).toBe('精简已有职责'); expect(api.confirm).not.toHaveBeenCalled(); expect(api.createCandidate).not.toHaveBeenCalled()
  })
})
