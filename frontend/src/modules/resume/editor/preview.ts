import { reactive } from 'vue'
import { errorMessage, exportError, type ExportView, type WorkspaceApi } from '../api/workspace'

export interface PreviewTarget { resumeId: string; versionId: string; revision: string }
const sameTarget = (a: PreviewTarget | null, b: PreviewTarget) => !!a && a.resumeId === b.resumeId && a.versionId === b.versionId && a.revision === b.revision
export class PreviewController {
  readonly state = reactive<{ target: PreviewTarget | null; job: ExportView | null; successful: ExportView | null; url: string; working: boolean; error: string }>({
    target: null, job: null, successful: null, url: '', working: false, error: '',
  })
  get target(): PreviewTarget | null { return this.state.target }
  private generation = 0
  constructor(private api: Pick<WorkspaceApi, 'exports' | 'export' | 'exportStatus' | 'pdf'>,
    private sleep: () => Promise<void> = () => new Promise(resolve => setTimeout(resolve, 650)),
    private urls = { create: (blob: Blob) => URL.createObjectURL(blob), revoke: (url: string) => URL.revokeObjectURL(url) }) { }
  setTarget(target: PreviewTarget | null): void {
    if (target && sameTarget(this.target, target)) return
    const clear = !target || this.target?.resumeId !== target.resumeId
    this.generation++
    this.state.target = target ? { ...target } : null
    this.state.job = null; this.state.working = false; this.state.error = ''
    if (clear) this.clearPdf()
  }
  get matchesTarget(): boolean {
    return !!this.state.successful && !!this.target && sameTarget(this.state.successful, this.target)
  }
  private clearPdf(): void {
    if (this.state.url) this.urls.revoke(this.state.url)
    this.state.url = ''; this.state.successful = null
  }
  dispose(): void { this.generation++; this.state.target = null; this.state.working = false; this.state.job = null; this.state.error = ''; this.clearPdf() }
  private active(ticket: number, target: PreviewTarget): boolean { return ticket === this.generation && sameTarget(this.target, target) }
  private valid(job: ExportView, target: PreviewTarget): boolean { return job.scope === 'SAVED' && sameTarget(job, target) }
  private async attach(job: ExportView, target: PreviewTarget, ticket: number): Promise<void> {
    if (!this.active(ticket, target) || !this.valid(job, target)) return
    const blob = await this.api.pdf(job.resumeId, job.exportId)
    if (!this.active(ticket, target)) return
    const url = this.urls.create(blob)
    this.clearPdf(); this.state.url = url; this.state.successful = job
  }
  async existing(): Promise<void> {
    if (!this.target) return
    const target = { ...this.target }, ticket = ++this.generation
    this.state.working = true; this.state.error = ''
    try {
      const jobs = (await this.api.exports(target.resumeId, target.versionId, target.revision)).filter(job => this.valid(job, target))
      if (!this.active(ticket, target)) return
      const latest = jobs[0]
      this.state.job = latest ?? null
      const success = jobs.find(job => job.status === 'SUCCEEDED')
      if (success) await this.attach(success, target, ticket)
      if (latest && this.active(ticket, target)) await this.observe(latest, target, ticket)
    } catch (error) { if (this.active(ticket, target)) this.state.error = errorMessage(error) }
    finally { if (this.active(ticket, target)) this.state.working = false }
  }
  async generate(): Promise<void> {
    if (!this.target) return
    const target = { ...this.target }, ticket = ++this.generation
    this.state.working = true; this.state.error = ''; this.state.job = null
    try {
      const job = await this.api.export(target.resumeId, target.versionId, target.revision)
      if (!this.active(ticket, target)) return
      if (!this.valid(job, target)) throw new Error('Mismatched render response')
      await this.observe(job, target, ticket)
    } catch (error) { if (this.active(ticket, target)) this.state.error = errorMessage(error) }
    finally { if (this.active(ticket, target)) this.state.working = false }
  }
  private async observe(initial: ExportView, target: PreviewTarget, ticket: number): Promise<void> {
    let job = initial
    for (let attempt = 0; attempt < 180 && this.active(ticket, target); attempt++) {
      if (!this.valid(job, target)) throw new Error('Mismatched render response')
      this.state.job = job
      if (job.status === 'SUCCEEDED') {
        if (this.state.successful?.exportId !== job.exportId) await this.attach(job, target, ticket)
        return
      }
      if (job.status === 'FAILED' || job.status === 'CANCELLED') { this.state.error = exportError(job.errorCode ?? job.status); return }
      await this.sleep()
      if (!this.active(ticket, target)) return
      job = await this.api.exportStatus(target.resumeId, job.exportId)
    }
    if (this.active(ticket, target)) this.state.error = '任务仍在处理，已保存内容不受影响。可点击“检查已有预览”再次查询。'
  }
  async download(): Promise<{ blob: Blob; exportId: string } | null> {
    const job = this.state.successful, ticket = this.generation
    if (!job) return null
    // Fetch again so a blob retained in the page cannot bypass current download authorization.
    const blob = await this.api.pdf(job.resumeId, job.exportId, true)
    return ticket === this.generation ? { blob, exportId: job.exportId } : null
  }
}
