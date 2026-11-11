import { ref, shallowRef } from 'vue'
import type { MigrationPreview, MigrationRequest, ProfileDocument } from '../api/types'
import type { createProfileDraft } from './useProfileDraft'

type SaveApi = {
  preview: (draft: ProfileDocument) => Promise<MigrationPreview>
  save: (draft: ProfileDocument, revision: number) => Promise<ProfileDocument>
  merge: (request: MigrationRequest) => Promise<ProfileDocument>
}

/** Account writes use server revisions; the browser draft remains an independent backup. */
export function createAccountProfileSave(draft: ReturnType<typeof createProfileDraft>, api: SaveApi, identity: () => number | null) {
  const preview = shallowRef<MigrationPreview | null>(null)
  const busy = ref(false), error = ref(''), message = ref('')
  let reviewedIdentity: number | null = null
  let reviewedDraft = ''
  const savedContent = ref('')
  let baselineIdentity: number | null = null, baselineRevision: number | null = null
  const content = (document: ProfileDocument) => {
    const canonical = (value: unknown): unknown => Array.isArray(value) ? value.map(canonical) : value && typeof value === 'object'
      ? Object.fromEntries(Object.entries(value).sort(([a], [b]) => a.localeCompare(b)).map(([key, item]) => [key, canonical(item)])) : value
    return JSON.stringify(canonical({ basics: document.basics,
      experiences: document.experiences.map(e => ({ ...e, source: { ...e.source, importId: e.source.importId ?? null } })), preferences: document.preferences }))
  }
  function remember(document: ProfileDocument, epoch = identity()) {
    baselineIdentity = epoch; baselineRevision = document.revision; savedContent.value = content(document)
  }
  function reset() { cancel(); baselineIdentity = null; baselineRevision = null; savedContent.value = '' }
  function cancel() { preview.value = null; message.value = ''; error.value = '' }
  function unchanged(epoch: number | null, snapshot: string) {
    if (epoch === null || identity() !== epoch) throw new Error('登录状态已变化，请重新核对账号后保存。')
    if (draft.state.dirty || draft.state.externalChanged || JSON.stringify(draft.copy()) !== snapshot)
      throw new Error('资料已经变化，最新编辑仍保留，请再次保存。')
  }
  async function execute(action: () => Promise<void>) {
    if (busy.value || draft.state.busy) return
    const startedIdentity = identity()
    busy.value = true; error.value = ''; message.value = ''
    try { await action() }
    catch (e) { if (identity() === startedIdentity) { preview.value = null; error.value = `${e instanceof Error ? e.message : '账号保存失败。'} 本机草稿仍保留。` } }
    finally { busy.value = false; draft.state.busy = false }
  }
  async function write(review: MigrationPreview, strategy: 'MERGE' | 'REPLACE', epoch: number | null, snapshot: string) {
    unchanged(epoch, snapshot)
    const saved = strategy === 'REPLACE'
      ? await api.save(review.guest, review.account.revision)
      : await api.merge({ draft: review.guest, expectedRevision: review.account.revision, strategy,
        idempotencyKey: `guest:${review.guest.profileId}:${review.guest.revision}` })
    if (identity() === epoch) remember(saved, epoch)
    unchanged(epoch, snapshot)
    preview.value = null
    message.value = `已保存到账号 · 修订 ${saved.revision}。岗位匹配和简历工作台现在可以读取已确认资料。`
  }
  async function save(requireReview = false) {
    await execute(async () => {
      const epoch = identity()
      if (epoch === null) throw new Error('请先登录。')
      preview.value = null
      if (draft.state.dirty || !draft.state.saved) await draft.save()
      if (draft.state.error || draft.state.dirty || !draft.state.saved || draft.state.externalChanged)
        throw new Error(draft.state.error || '本机备份尚未保存，请先解决草稿冲突。')
      draft.state.busy = true
      const snapshot = JSON.stringify(draft.copy())
      unchanged(epoch, snapshot)
      const review = await api.preview(draft.copy())
      unchanged(epoch, snapshot)
      if (content(review.account) === content(review.guest)) {
        remember(review.account, epoch)
        message.value = `已保存到账号 · 修订 ${review.account.revision}。资料与账号一致，无需重复保存。`
      } else if (!requireReview && (!review.conflict || (baselineIdentity === epoch && baselineRevision === review.account.revision))) await write(review, 'REPLACE', epoch, snapshot)
      else { preview.value = review; reviewedIdentity = epoch; reviewedDraft = snapshot }
    })
  }
  async function confirm(strategy: 'MERGE' | 'REPLACE') {
    const review = preview.value
    if (!review) return
    await execute(async () => {
      draft.state.busy = true
      await write(review, strategy, reviewedIdentity, reviewedDraft)
    })
  }
  return { preview, busy, error, message, savedContent, content, remember, reset, save, confirm, cancel }
}
