import { ref, shallowRef } from 'vue'
import type { ProfileDocument } from '../api/types'
import { validateProfile } from '../domain/profile'
import type { createProfileDraft } from './useProfileDraft'

/** Reading an account never silently overwrites a browser draft. */
export function createAccountProfileLoad(draft: ReturnType<typeof createProfileDraft>, read: () => Promise<ProfileDocument>, identity: () => number | null, loaded?: (document: ProfileDocument, epoch: number | null) => void) {
  const preview = shallowRef<ProfileDocument | null>(null), busy = ref(false), error = ref(''), message = ref('')
  let epoch: number | null = null, baseline = ''
  function cancel() { preview.value = null; message.value = ''; error.value = '' }
  function unchanged() {
    if (epoch === null || identity() !== epoch) throw new Error('登录身份已变化，请重新读取账号资料。')
    if (JSON.stringify(draft.copy()) !== baseline || draft.state.externalChanged) throw new Error('草稿已变化，请重新读取并核对。')
  }
  async function inspect() {
    if (busy.value || draft.state.busy) return
    busy.value = true; cancel(); epoch = identity(); baseline = JSON.stringify(draft.copy())
    try {
      if (epoch === null) throw new Error('请先登录。')
      const value = await read(); validateProfile(value); unchanged()
      preview.value = value
    } catch (e) { error.value = e instanceof Error ? e.message : '账号资料读取失败。' }
    finally { busy.value = false }
  }
  async function confirm() {
    if (!preview.value || busy.value || draft.state.busy) return
    busy.value = true; error.value = ''; message.value = ''
    try {
      unchanged()
      // Checkpoint current edits before explicit replacement; never reuse the server revision as a local revision.
      const remote = preview.value
      if (draft.state.dirty || !draft.state.saved) await draft.save()
      if (draft.state.error || draft.state.dirty || draft.state.externalChanged) throw new Error(draft.state.error || '请先解决本机草稿冲突。')
      if (identity() !== epoch) throw new Error('登录身份已变化，请重新读取。')
      const local = draft.copy()
      draft.replace({ ...structuredClone(remote), profileId: local.profileId, revision: local.revision, migrationKeys: [] })
      loaded?.(remote, epoch)
      preview.value = null; message.value = '已载入账号经历供编辑。后续修改会自动保存，账号资料未因载入而改变。'
    } catch (e) { preview.value = null; error.value = e instanceof Error ? e.message : '载入失败，原草稿仍保留。' }
    finally { busy.value = false }
  }
  return { preview, busy, error, message, inspect, confirm, cancel }
}
