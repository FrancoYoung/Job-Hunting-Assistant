import { reactive } from 'vue'
import { aiError, type AiApi, type AiCapabilities, type AiRequest, type CandidateView, type NotificationView, type ScoreReport, type ScoreView } from '../api/ai'
import type { SavedResumeRevisionV1 } from '../api/contracts-v1'
import type { MutationReceipt } from '../api/workspace'
import { CandidatePreviewController } from './candidatePreview'

const expired = (value: string | null) => !!value && (!Number.isFinite(Date.parse(value)) || Date.parse(value) <= Date.now())
export function scoreMatches(report: ScoreReport, saved: SavedResumeRevisionV1): boolean {
  const b = report.binding, basis = saved.basis
  return !!basis && b.ownerUserId === saved.ownerUserId && b.resumeId === saved.resumeId && b.versionId === saved.versionId && b.revision === saved.revision &&
    b.profileRevision === basis.profile.revision && b.targetId === basis.target.targetId && b.targetRevision === basis.target.revision &&
    !!b.contentSha256 && !!b.profileSha256 && !!b.targetSha256
}
export class AiController {
  readonly state = reactive<{
    saved: SavedResumeRevisionV1 | null; dirty: boolean; capabilities: AiCapabilities | null; checking: boolean; message: string
    candidate: CandidateView | null; score: ScoreView | null; scoreStale: boolean; notification: NotificationView | null; receipt: MutationReceipt | null
    candidateWorking: boolean; scoreWorking: boolean; mutationWorking: boolean; notificationWorking: boolean
    candidateError: string; scoreError: string; notificationError: string; capabilityError: string; notice: string
  }>({ saved: null, dirty: false, capabilities: null, checking: false, message: '', candidate: null, score: null, scoreStale: false,
    notification: null, receipt: null, candidateWorking: false, scoreWorking: false, mutationWorking: false, notificationWorking: false,
    candidateError: '', scoreError: '', notificationError: '', capabilityError: '', notice: '' })
  readonly preview: CandidatePreviewController
  private context = 0; private candidateCall = 0; private scoreCall = 0; private capabilityCall = 0
  private candidatePending: { signature: string; input: AiRequest & { message: string } } | null = null
  private scorePending: { signature: string; input: AiRequest } | null = null
  constructor(private api: AiApi, private sleep: () => Promise<void> = () => new Promise(resolve => setTimeout(resolve, 650)),
    private newId: () => string = () => crypto.randomUUID(),
    private received: (kind: 'candidate' | 'score', taskId: string) => void = () => {}, preview?: CandidatePreviewController) {
    this.preview = preview ?? new CandidatePreviewController(api, sleep)
  }
  get candidateCurrent(): boolean {
    const c = this.state.candidate, s = this.state.saved
    return !!c && !!s && c.resumeId === s.resumeId && c.baseVersionId === s.versionId && c.baseRevision === s.revision && c.current && !expired(c.expiresAt)
  }
  get canConfirm(): boolean { return this.candidateCurrent && !this.state.dirty && this.state.candidate?.state === 'READY' && !this.state.mutationWorking }
  get candidateInputReady(): boolean { return !this.state.receipt && !!this.state.saved?.basis && this.state.saved.document.sections.every(s => s.entries.every(e => e.bullets.every(b => b.verification === 'CONFIRMED'))) }
  get scoreInputReady(): boolean { return !this.state.receipt && !!this.state.saved?.basis }
  get scoreCurrent(): boolean {
    const s = this.state.score, saved = this.state.saved
    return !!saved && !!s?.report && s.state === 'READY' && s.current && !this.state.receipt && !this.state.dirty && !this.state.scoreStale && !expired(s.report.expiresAt) && scoreMatches(s.report, saved)
  }
  clear(): void {
    this.context++; this.candidateCall++; this.scoreCall++; this.capabilityCall++; this.preview.clear()
    this.candidatePending = null; this.scorePending = null
    Object.assign(this.state, { saved: null, dirty: false, capabilities: null, checking: false, message: '', candidate: null, score: null, scoreStale: false,
      notification: null, receipt: null, candidateWorking: false, scoreWorking: false, mutationWorking: false, notificationWorking: false,
      candidateError: '', scoreError: '', notificationError: '', capabilityError: '', notice: '' })
  }
  setContext(saved: SavedResumeRevisionV1 | null, dirty: boolean): void {
    if (!saved || this.state.saved?.resumeId !== saved.resumeId) this.clear()
    if (this.state.saved?.revision !== saved?.revision) this.state.receipt = null
    if (this.state.saved?.revision !== saved?.revision || this.state.dirty !== dirty) {
      this.scoreCall++; this.state.scoreWorking = false; this.state.scoreStale = !!this.state.score
      this.preview.clear()
    }
    this.state.saved = saved; this.state.dirty = dirty
    this.selectPreview()
  }
  private selectPreview(): void {
    const c = this.state.candidate
    this.preview.setTarget(c && this.candidateCurrent && !this.state.dirty && ['READY', 'BLOCKED'].includes(c.state) && c.candidateDocument
      ? { resumeId: c.resumeId, taskId: c.taskId, baseVersionId: c.baseVersionId, baseRevision: c.baseRevision } : null)
  }
  async capabilities(): Promise<void> {
    const context = this.context, call = ++this.capabilityCall; this.state.checking = true; this.state.capabilityError = ''
    try { const value = await this.api.capabilities(); if (context === this.context && call === this.capabilityCall) this.state.capabilities = value }
    catch (error) { if (context === this.context && call === this.capabilityCall) { this.state.capabilities = null; this.state.capabilityError = aiError(error) } }
    finally { if (context === this.context && call === this.capabilityCall) this.state.checking = false }
  }
  async createCandidate(newAttempt = false): Promise<void> {
    const saved = this.state.saved, message = this.state.message.trim()
    if (!saved || this.state.dirty || this.state.candidateWorking || this.state.mutationWorking || !this.state.capabilities?.candidatesReady) return
    if (this.state.receipt) { this.state.candidateError = '请先载入候选已保存的新版本，再发起新的 AI 操作。'; return }
    if (!this.candidateInputReady) { this.state.candidateError = aiError(saved.basis ? 'UNVERIFIED_MANUAL_CONTENT' : 'INPUT_BASIS_REQUIRED'); return }
    if (!message) { this.state.candidateError = '请填写希望调整的内容。'; return }
    const fields = { expectedVersionId: saved.versionId, expectedRevision: saved.revision, message }, signature = JSON.stringify(fields)
    if (newAttempt || this.candidatePending?.signature !== signature) this.candidatePending = { signature, input: { operationId: this.newId(), ...fields } }
    const call = ++this.candidateCall, context = this.context
    this.state.candidateWorking = true; this.state.candidateError = ''; this.state.notice = ''
    try {
      const value = await this.api.createCandidate(saved.resumeId, this.candidatePending.input)
      if (context !== this.context || call !== this.candidateCall) return
      if (value.baseVersionId !== saved.versionId || value.baseRevision !== saved.revision) throw new Error('Mismatched candidate base')
      await this.observeCandidate(value, context, call)
    } catch (error) { if (context === this.context && call === this.candidateCall) this.state.candidateError = aiError(error) }
    finally { if (context === this.context && call === this.candidateCall) this.state.candidateWorking = false }
  }
  async checkCandidate(taskId = this.state.candidate?.taskId): Promise<void> {
    const saved = this.state.saved
    if (!saved || !taskId || this.state.candidateWorking || this.state.mutationWorking) return
    const call = ++this.candidateCall, context = this.context; this.state.candidateWorking = true; this.state.candidateError = ''
    try {
      const value = await this.api.candidate(saved.resumeId, taskId)
      if (context !== this.context || call !== this.candidateCall) return
      if (value.taskId !== taskId) throw new Error('Mismatched task')
      await this.observeCandidate(value, context, call)
    } catch (error) { if (context === this.context && call === this.candidateCall) this.state.candidateError = aiError(error) }
    finally { if (context === this.context && call === this.candidateCall) this.state.candidateWorking = false }
  }
  private async observeCandidate(initial: CandidateView, context: number, call: number): Promise<void> {
    let value = initial
    for (let i = 0; i < 180; i++) {
      if (context !== this.context || call !== this.candidateCall) return
      if (value.resumeId !== this.state.saved?.resumeId || value.taskId !== initial.taskId || value.baseRevision !== initial.baseRevision ||
        value.baseVersionId !== initial.baseVersionId || (value.state === 'READY' && (!value.candidateDocument || !value.contentSha256 || !value.expiresAt || !Number.isFinite(Date.parse(value.expiresAt)) || value.conflicts.length))) throw new Error('Invalid candidate')
      this.state.candidate = value; this.received('candidate', value.taskId); this.selectPreview()
      if (value.state !== 'PENDING') {
        if (value.state === 'FAILED') this.state.candidateError = aiError(value.errorCode)
        return
      }
      await this.sleep(); if (context !== this.context || call !== this.candidateCall) return
      value = await this.api.candidate(initial.resumeId, initial.taskId)
    }
    this.state.notice = '候选仍在处理中，可稍后检查任务。'
  }
  async confirm(): Promise<void> {
    if (!this.canConfirm) return
    const candidate = this.state.candidate!, context = this.context
    this.state.mutationWorking = true; this.state.candidateError = ''
    try {
      const receipt = await this.api.confirm(candidate.resumeId, candidate.taskId)
      if (context !== this.context) return
      if (receipt.resumeId !== candidate.resumeId || receipt.taskId !== candidate.taskId || !receipt.versionId || !receipt.revision) throw new Error('Invalid confirmation receipt')
      this.state.receipt = receipt; this.state.candidate = { ...candidate, state: 'CONFIRMED' }; this.preview.clear()
      this.scoreCall++; this.state.scoreWorking = false; this.state.scoreStale = true
      this.state.notice = '候选已保存为新版本。可载入保存结果；正在输入的文字不会被自动替换。'
      await this.checkNotification()
    } catch (error) { if (context === this.context) this.state.candidateError = aiError(error) }
    finally { if (context === this.context) this.state.mutationWorking = false }
  }
  async abandon(): Promise<void> {
    const candidate = this.state.candidate, context = this.context
    if (!candidate || this.state.mutationWorking || ['CONFIRMED', 'ABANDONED'].includes(candidate.state)) return
    this.state.mutationWorking = true; this.state.candidateError = ''
    try {
      const task = await this.api.abandon(candidate.resumeId, candidate.taskId)
      if (context !== this.context) return
      if (task.taskId !== candidate.taskId || task.resumeId !== candidate.resumeId || task.state !== 'ABANDONED') throw new Error('Invalid abandon receipt')
      this.candidateCall++; this.state.candidateWorking = false; this.state.candidate = { ...candidate, state: 'ABANDONED' }; this.preview.clear()
      this.state.notice = '候选已放弃，没有新增正式版本。'
    } catch (error) { if (context === this.context) this.state.candidateError = aiError(error) }
    finally { if (context === this.context) this.state.mutationWorking = false }
  }
  async checkNotification(retry = false): Promise<void> {
    const c = this.state.candidate, context = this.context
    if (!c || c.state !== 'CONFIRMED' || this.state.notificationWorking) return
    this.state.notificationWorking = true; this.state.notificationError = ''
    try {
      const value = await (retry ? this.api.retryNotification(c.resumeId, c.taskId) : this.api.notification(c.resumeId, c.taskId))
      if (context !== this.context || this.state.candidate?.taskId !== c.taskId) return
      if (value.taskId !== c.taskId) throw new Error('Invalid notification')
      this.state.notification = value
    } catch (error) { if (context === this.context) this.state.notificationError = '正文保存不受影响；通知状态读取失败，可单独重试通知。' }
    finally { if (context === this.context) this.state.notificationWorking = false }
  }
  async createScore(newAttempt = false): Promise<void> {
    const saved = this.state.saved
    if (!saved || this.state.dirty || this.state.scoreWorking || !this.state.capabilities?.scoresReady) return
    if (this.state.receipt) { this.state.scoreError = '请先载入候选已保存的新版本，再发起新的评分。'; return }
    if (!this.scoreInputReady) { this.state.scoreError = aiError('INPUT_BASIS_REQUIRED'); return }
    const fields = { expectedVersionId: saved.versionId, expectedRevision: saved.revision }, signature = JSON.stringify(fields)
    if (newAttempt || this.scorePending?.signature !== signature) this.scorePending = { signature, input: { operationId: this.newId(), ...fields } }
    await this.runScore(() => this.api.createScore(saved.resumeId, this.scorePending!.input))
  }
  async checkScore(taskId = this.state.score?.taskId): Promise<void> {
    const saved = this.state.saved
    if (!saved || !taskId || this.state.scoreWorking) return
    await this.runScore(() => this.api.score(saved.resumeId, taskId), taskId)
  }
  private async runScore(load: () => Promise<ScoreView>, expectedTask?: string): Promise<void> {
    const saved = this.state.saved!, context = this.context, call = ++this.scoreCall
    this.state.scoreWorking = true; this.state.scoreError = ''
    try {
      let value = await load(), taskId = expectedTask ?? value.taskId
      for (let i = 0; i < 180; i++) {
        if (context !== this.context || call !== this.scoreCall) return
        if (value.resumeId !== saved.resumeId || value.taskId !== taskId || (value.state === 'READY' && (!value.report || !scoreMatches(value.report, saved) || !Number.isFinite(value.report.overall) || value.report.overall < 0 || value.report.overall > 100))) throw new Error('Invalid score binding')
        this.state.score = value; this.state.scoreStale = this.state.dirty; this.received('score', value.taskId)
        if (value.state !== 'PENDING') { if (value.state === 'FAILED') this.state.scoreError = aiError(value.errorCode); return }
        await this.sleep(); if (context !== this.context || call !== this.scoreCall) return
        value = await this.api.score(saved.resumeId, taskId)
      }
      this.state.scoreError = '评分仍在处理中，可稍后检查任务。'
    } catch (error) { if (context === this.context && call === this.scoreCall) this.state.scoreError = aiError(error) }
    finally { if (context === this.context && call === this.scoreCall) this.state.scoreWorking = false }
  }
  useSuggestion(index: number): void { if (this.scoreCurrent) this.state.message = this.state.score!.report!.suggestions[index] ?? this.state.message }
}
