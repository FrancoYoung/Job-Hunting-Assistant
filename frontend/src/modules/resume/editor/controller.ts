import { reactive, ref } from 'vue'
import { ApiError } from '@/shared/api/http'
import type { SavedResumeRevisionV1 } from '../api/contracts-v1'
import { errorMessage, operationId, type ResumeView, type SaveRequest, type WorkspaceApi } from '../api/workspace'
import { blankDocument, cloneDocument, documentIssue, fingerprint, normalizeDocument, type EditableDocument } from './document'
import { PreviewController } from './preview'

export class EditorController {
  readonly state = reactive<{ view: ResumeView | null; draft: EditableDocument; loading: boolean; saving: boolean; error: string; notice: string }>({
    view: null, draft: blankDocument(), loading: false, saving: false, error: '', notice: '',
  })
  readonly preview: PreviewController
  private generation = 0
  private initial = ref(fingerprint(this.state.draft))
  private pending: { signature: string; request: SaveRequest; recover: boolean } | null = null
  constructor(private api: WorkspaceApi, preview?: PreviewController) { this.preview = preview ?? new PreviewController(api) }
  get dirty(): boolean { return fingerprint(normalizeDocument(this.state.draft)) !== this.initial.value }
  get saved(): SavedResumeRevisionV1 | null { return this.state.view?.content ?? null }
  clear(): void {
    this.generation++; this.preview.dispose(); this.state.view = null; this.state.draft = blankDocument()
    this.initial.value = fingerprint(this.state.draft); this.pending = null
    this.state.loading = false; this.state.saving = false; this.state.error = ''; this.state.notice = ''
  }
  async load(id: string): Promise<void> {
    this.clear(); const ticket = this.generation; this.state.loading = true
    try {
      const view = await this.api.get(id)
      if (ticket !== this.generation) return
      this.state.view = view; this.state.draft = view.content ? cloneDocument(view.content.document) : blankDocument()
      this.initial.value = fingerprint(normalizeDocument(this.state.draft))
      this.selectSavedPreview()
      void this.preview.existing()
    } catch (error) { if (ticket === this.generation) this.state.error = errorMessage(error) }
    finally { if (ticket === this.generation) this.state.loading = false }
  }
  private selectSavedPreview(): void {
    const content = this.saved
    this.preview.setTarget(content ? { resumeId: content.resumeId, versionId: content.versionId, revision: content.revision } : null)
  }
  async save(updatePreview: boolean): Promise<void> {
    if (!this.state.view || this.state.saving) return
    this.state.error = ''; this.state.notice = ''
    const recovering = !!this.pending?.recover
    const issue = recovering ? null : documentIssue(this.state.draft)
    if (issue) { this.state.error = issue; return }
    if (!recovering && !this.dirty && this.saved) {
      this.state.notice = '没有内容变化，继续使用已保存修订。'
      if (updatePreview) await this.preview.generate()
      return
    }
    const target = this.state.view.resume.resumeId, ticket = this.generation
    const document = normalizeDocument(this.state.draft)
    const fields = { expectedVersionId: this.saved?.versionId ?? null, expectedRevision: this.saved?.revision ?? null, document }
    const signature = JSON.stringify(fields)
    if (!recovering && this.pending?.signature !== signature) this.pending = { signature, request: { operationId: operationId(), ...fields }, recover: false }
    const request = this.pending!.request, sentFingerprint = fingerprint(request.document)
    let committed = false
    this.state.saving = true
    try {
      const receipt = await this.api.save(target, request)
      if (ticket !== this.generation) return
      committed = true
      if (receipt.resumeId !== target || !receipt.versionId || !receipt.revision) throw new Error('Invalid save receipt')
      // Read the exact committed revision, even if another tab has advanced the current pointer meanwhile.
      const content = await this.api.revision(target, receipt.versionId, receipt.revision)
      if (ticket !== this.generation) return
      if (content.resumeId !== target || content.versionId !== receipt.versionId || content.revision !== receipt.revision) throw new Error('Invalid saved revision')
      const summary = this.state.view!.resume
      this.state.view = { resume: { ...summary, currentVersionId: content.versionId, currentRevision: content.revision, updatedAt: receipt.appliedAt }, content }
      if (fingerprint(normalizeDocument(this.state.draft)) === sentFingerprint) this.state.draft = cloneDocument(content.document)
      this.initial.value = fingerprint(content.document); this.pending = null
      this.state.notice = this.dirty ? recovering ? '已核实上次保存；之后继续输入的修改尚未保存，请再次保存。' : '已保存提交时的内容；保存期间继续输入的修改尚未保存。' : '内容已保存。'
      this.selectSavedPreview()
      if (updatePreview) void this.preview.generate()
    } catch (error) {
      if (ticket === this.generation) {
        const rejected = error instanceof ApiError && ([400, 401, 403, 404, 409, 413, 422].includes(error.status) || ['CSRF_NOT_READY', 'SESSION_CHANGED'].includes(error.code))
        if (this.pending) this.pending.recover = committed || !rejected
        this.state.error = errorMessage(error) + (this.pending?.recover ? ' 再次保存会先核实上次提交，当前输入不会被替换。' : '')
      }
    }
    finally { if (ticket === this.generation) this.state.saving = false }
  }
}
