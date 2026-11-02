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
  function cancel() { preview.value = null; message.value = ''; error.value = '' }
  function unchanged(epoch: number | null, snapshot: string) {
    if (epoch === null || identity() !== epoch) throw new Error('登录状态已变化，请重新核对账号后保存。')
    if (draft.state.dirty || draft.state.externalChanged || JSON.stringify(draft.copy()) !== snapshot)
      throw new Error('资料已经变化，请重新点击“保存到账号”核对。')
  }
  async function execute(action: () => Promise<void>) {
    if (busy.value || draft.state.busy) return
    busy.value = true; error.value = ''; message.value = ''
    try { await action() }
    catch (e) { preview.value = null; error.value = `${e instanceof Error ? e.message : '账号保存失败。'} 本机草稿仍保留。` }
    finally { busy.value = false; draft.state.busy = false }
  }
  async function write(review: MigrationPreview, strategy: 'MERGE' | 'REPLACE', epoch: number | null, snapshot: string) {
    unchanged(epoch, snapshot)
    const saved = strategy === 'REPLACE'
      ? await api.save(review.guest, review.account.revision)
      : await api.merge({ draft: review.guest, expectedRevision: review.account.revision, strategy,
        idempotencyKey: `guest:${review.guest.profileId}:${review.guest.revision}` })
    unchanged(epoch, snapshot)
    preview.value = null
    message.value = `已保存到账号 · 修订 ${saved.revision}。岗位匹配和简历工作台现在可以读取已确认资料。`
  }
  async function save() {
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
      const content = (document: ProfileDocument) => JSON.stringify({ basics: document.basics, experiences: document.experiences, preferences: document.preferences })
      if (review.account.revision > 0 && content(review.account) === content(review.guest))
        message.value = `已保存到账号 · 修订 ${review.account.revision}。资料与账号一致，无需重复保存。`
      else if (!review.conflict) await write(review, 'REPLACE', epoch, snapshot)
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
  return { preview, busy, error, message, save, confirm, cancel }
}
