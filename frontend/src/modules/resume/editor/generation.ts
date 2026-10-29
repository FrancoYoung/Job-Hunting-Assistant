import { reactive } from 'vue'
import { ApiError } from '@/shared/api/http'
import { generationError, generationPending, type GenerationApi, type GenerationCapabilities, type GenerationTask } from '../api/generation'

/** Tracks the command receipt separately from local editing; never replaces a user's draft. */
export class GenerationController {
  readonly state = reactive<{
    resumeId: string; targetId: string; capabilities: GenerationCapabilities | null; task: GenerationTask | null
    checking: boolean; working: boolean; error: string; notice: string
  }>({ resumeId: '', targetId: '', capabilities: null, task: null, checking: false, working: false, error: '', notice: '' })
  private generation = 0
  private context = 0
  private capabilityRequest = 0
  private pending: { resumeId: string; targetId: string; operationId: string } | null = null
  constructor(private api: GenerationApi,
    private sleep: () => Promise<void> = () => new Promise(resolve => setTimeout(resolve, 650)),
    private newId: () => string = () => crypto.randomUUID(),
    private received: (task: GenerationTask) => void = () => {}) { }
  get pendingRequest(): boolean { return this.pending !== null && this.state.task === null }
  get active(): boolean { return generationPending(this.state.task) }
  clear(): void {
    this.generation++; this.context++; this.capabilityRequest++; this.pending = null
    this.state.resumeId = ''; this.state.targetId = ''; this.state.capabilities = null; this.state.task = null
    this.state.checking = false; this.state.working = false; this.state.error = ''; this.state.notice = ''
  }
  async load(resumeId: string, taskId?: string): Promise<void> {
    this.clear(); this.state.resumeId = resumeId
    await Promise.all([this.capabilities(), taskId ? this.check(taskId) : Promise.resolve()])
  }
  async capabilities(): Promise<void> {
    const ticket = this.context, call = ++this.capabilityRequest; this.state.checking = true
    try {
      const value = await this.api.capabilities()
      if (ticket !== this.context || call !== this.capabilityRequest) return
      this.state.capabilities = value
    } catch (error) {
      if (ticket === this.context && call === this.capabilityRequest) { this.state.capabilities = null; this.state.error = generationError(error) }
    } finally { if (ticket === this.context && call === this.capabilityRequest) this.state.checking = false }
  }
  async submit(newAttempt = false): Promise<void> {
    if (this.state.working || this.active || !this.state.resumeId || !this.state.capabilities?.ready) return
    if (this.state.task?.contentStatus === 'SAVED') return
    const targetId = this.state.targetId.trim()
    if (!/^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$/.test(targetId)) { this.state.error = '请输入有效的岗位目标 ID。'; return }
    const resumeId = this.state.resumeId, ticket = ++this.generation
    if (newAttempt || this.pending?.targetId !== targetId || this.pending.resumeId !== resumeId)
      this.pending = { resumeId, targetId, operationId: this.newId() }
    const operationId = this.pending.operationId
    this.state.working = true; this.state.error = ''; this.state.notice = ''; this.state.task = null
    try {
      const task = await this.api.start(resumeId, operationId, targetId)
      if (ticket !== this.generation) return
      this.accept(task, resumeId, targetId)
      await this.observe(task, ticket)
    } catch (error) {
      if (ticket === this.generation) {
        // A definitive rejection permits editing the target; an uncertain receipt keeps its operation key.
        if (!this.state.task && error instanceof ApiError && [400, 401, 403, 404, 409, 413, 422].includes(error.status)) this.pending = null
        this.state.error = generationError(error)
      }
    }
    finally { if (ticket === this.generation) this.state.working = false }
  }
  private accept(task: GenerationTask, resumeId: string, targetId?: string, taskId?: string): void {
    if (task.resumeId !== resumeId || (targetId && task.targetId !== targetId) || (taskId && task.taskId !== taskId))
      throw new Error('Mismatched generation task')
    if (!task.taskId || !['QUEUED', 'GENERATING', 'VALIDATING', 'PDF_PENDING', 'SUCCEEDED', 'FAILED', 'SAVED_PDF_FAILED'].includes(task.status))
      throw new Error('Invalid generation task')
    if (task.contentStatus === 'SAVED' && (!task.versionId || !task.revision)) throw new Error('Missing saved revision')
    if (task.status === 'SUCCEEDED' && (task.contentStatus !== 'SAVED' || task.pdfStatus !== 'SUCCEEDED' || !task.exportId))
      throw new Error('Incomplete generation success')
    this.state.task = task; this.state.targetId = task.targetId; this.received(task)
  }
  async check(taskId = this.state.task?.taskId): Promise<void> {
    if (!taskId || !this.state.resumeId || this.state.working) return
    const resumeId = this.state.resumeId, ticket = ++this.generation
    this.state.working = true; this.state.error = ''; this.state.notice = ''
    try {
      const task = await this.api.get(resumeId, taskId)
      if (ticket !== this.generation) return
      this.accept(task, resumeId, undefined, taskId)
      await this.observe(task, ticket)
    } catch (error) { if (ticket === this.generation) this.state.error = generationError(error) }
    finally { if (ticket === this.generation) this.state.working = false }
  }
  private async observe(initial: GenerationTask, ticket: number): Promise<void> {
    let task = initial
    for (let i = 0; i < 180 && ticket === this.generation; i++) {
      if (!generationPending(task)) {
        if (task.status === 'FAILED') this.state.error = generationError(task.errorCode ?? '')
        return
      }
      await this.sleep()
      if (ticket !== this.generation) return
      task = await this.api.get(initial.resumeId, initial.taskId)
      if (ticket !== this.generation) return
      this.accept(task, initial.resumeId, initial.targetId, initial.taskId)
    }
    if (ticket === this.generation) this.state.notice = '任务仍在处理中，可稍后点击“检查任务”。'
  }
}
