import { reactive } from 'vue'
import { photoError, type PhotoApi, type PhotoOptions, type PhotoRequest } from '../api/photos'
import type { SavedResumeRevisionV1 } from '../api/contracts-v1'
import type { MutationReceipt } from '../api/workspace'
export class PhotoController {
  readonly state = reactive<{ saved: SavedResumeRevisionV1 | null; dirty: boolean; options: PhotoOptions | null; selected: string; selectedSha256: string; url: string;
    loading: boolean; previewing: boolean; applying: boolean; error: string; receipt: MutationReceipt | null }>({
    saved: null, dirty: false, options: null, selected: '', selectedSha256: '', url: '', loading: false, previewing: false, applying: false, error: '', receipt: null,
  })
  private context = 0; private selection = 0; private listCall = 0
  private pending: { signature: string; input: PhotoRequest } | null = null
  constructor(private api: PhotoApi, private newId: () => string = () => crypto.randomUUID(),
    private urls = { create: (blob: Blob) => URL.createObjectURL(blob), revoke: (url: string) => URL.revokeObjectURL(url) }) {}
  clear(): void {
    this.context++; this.selection++; this.listCall++; this.pending = null
    if (this.state.url) this.urls.revoke(this.state.url)
    Object.assign(this.state, { saved: null, dirty: false, options: null, selected: '', selectedSha256: '', url: '', loading: false, previewing: false, applying: false, error: '', receipt: null })
  }
  setContext(saved: SavedResumeRevisionV1 | null, dirty: boolean): void {
    if (saved?.resumeId !== this.state.saved?.resumeId || saved?.revision !== this.state.saved?.revision) this.clear()
    this.state.saved = saved; this.state.dirty = dirty
  }
  async load(): Promise<void> {
    const saved = this.state.saved, context = this.context, call = ++this.listCall
    if (!saved) return
    this.state.loading = true; this.state.error = ''
    try {
      const value = await this.api.options(saved.resumeId)
      if (context !== this.context || call !== this.listCall) return
      this.state.options = value
      if (!value.ready || !value.items.some(item => item.assetId === this.state.selected && item.sha256 === this.state.selectedSha256)) this.resetSelection()
    } catch (error) { if (context === this.context && call === this.listCall) { this.state.options = null; this.state.error = photoError(error) } }
    finally { if (context === this.context && call === this.listCall) this.state.loading = false }
  }
  private resetSelection(): void {
    this.selection++; if (this.state.url) this.urls.revoke(this.state.url)
    this.state.selected = ''; this.state.selectedSha256 = ''; this.state.url = ''; this.state.previewing = false
  }
  async select(assetId: string): Promise<void> {
    const saved = this.state.saved, context = this.context
    const option = this.state.options?.items.find(item => item.assetId === assetId)
    if (!saved || this.state.applying || !this.state.options?.ready || !option) return
    this.resetSelection(); this.state.selected = assetId; this.state.selectedSha256 = option.sha256; const selection = this.selection
    this.state.previewing = true; this.state.error = ''; this.state.receipt = null
    try {
      const blob = await this.api.file(saved.resumeId, assetId, option.sha256)
      if (context !== this.context || selection !== this.selection) return
      this.state.url = this.urls.create(blob)
    } catch (error) { if (context === this.context && selection === this.selection) this.state.error = photoError(error) }
    finally { if (context === this.context && selection === this.selection) this.state.previewing = false }
  }
  async apply(): Promise<MutationReceipt | null> {
    const saved = this.state.saved, context = this.context
    if (!saved || this.state.dirty || this.state.applying || !this.state.options?.ready || !this.state.selected || !this.state.url) return null
    const fields = { expectedVersionId: saved.versionId, expectedRevision: saved.revision, assetId: this.state.selected, expectedSha256: this.state.selectedSha256 }, signature = JSON.stringify(fields)
    if (this.pending?.signature !== signature) this.pending = { signature, input: { operationId: this.newId(), ...fields } }
    this.state.applying = true; this.state.error = ''
    try {
      const receipt = await this.api.apply(saved.resumeId, this.pending.input)
      if (context !== this.context) return null
      if (receipt.resumeId !== saved.resumeId || !receipt.versionId || !receipt.revision) throw new Error('Invalid photo receipt')
      this.state.receipt = receipt; return receipt
    } catch (error) { if (context === this.context) this.state.error = photoError(error); return null }
    finally { if (context === this.context) this.state.applying = false }
  }
}
