import { reactive } from 'vue'
import type { AiApi } from '../api/ai'
import { aiError } from '../api/ai'
import { exportError, type ExportView } from '../api/workspace'
export interface CandidatePreviewTarget { resumeId: string; taskId: string; baseVersionId: string; baseRevision: string }
export class CandidatePreviewController {
  readonly state = reactive<{ target: CandidatePreviewTarget | null; job: ExportView | null; url: string; working: boolean; error: string }>({ target: null, job: null, url: '', working: false, error: '' })
  private generation = 0
  constructor(private api: Pick<AiApi, 'candidateExport' | 'exportStatus' | 'candidatePdf'>,
    private sleep: () => Promise<void> = () => new Promise(resolve => setTimeout(resolve, 650)),
    private urls = { create: (blob: Blob) => URL.createObjectURL(blob), revoke: (url: string) => URL.revokeObjectURL(url) }) {}
  setTarget(target: CandidatePreviewTarget | null): void {
    if (JSON.stringify(target) === JSON.stringify(this.state.target)) return
    this.clear(); this.state.target = target ? { ...target } : null
  }
  clear(): void {
    this.generation++; if (this.state.url) this.urls.revoke(this.state.url)
    this.state.target = null; this.state.job = null; this.state.url = ''; this.state.working = false; this.state.error = ''
  }
  private valid(job: ExportView, target: CandidatePreviewTarget): boolean {
    return job.scope === 'CANDIDATE' && job.resumeId === target.resumeId && job.versionId === target.baseVersionId && job.revision === target.baseRevision
  }
  async generate(): Promise<void> {
    if (!this.state.target || this.state.working) return
    const target = { ...this.state.target }, ticket = ++this.generation
    this.state.working = true; this.state.error = ''
    try {
      let job = await this.api.candidateExport(target.resumeId, target.taskId)
      const exportId = job.exportId
      for (let i = 0; i < 180; i++) {
        if (ticket !== this.generation) return
        if (!this.valid(job, target) || job.exportId !== exportId) throw new Error('Mismatched candidate preview')
        this.state.job = job
        if (job.status === 'SUCCEEDED') {
          const blob = await this.api.candidatePdf(target.resumeId, job.exportId)
          if (ticket !== this.generation) return
          if (this.state.url) this.urls.revoke(this.state.url)
          this.state.url = this.urls.create(blob); return
        }
        if (['FAILED', 'CANCELLED'].includes(job.status)) { this.state.error = exportError(job.errorCode); return }
        await this.sleep(); if (ticket !== this.generation) return
        job = await this.api.exportStatus(target.resumeId, exportId)
      }
      if (ticket === this.generation) this.state.error = '候选预览仍在处理，可稍后再次检查。正式简历保持不变。'
    } catch (error) { if (ticket === this.generation) this.state.error = aiError(error) }
    finally { if (ticket === this.generation) this.state.working = false }
  }
}
