import { computed, ref } from 'vue'
import { useAccountSession } from '@/modules/account'
import { confirmMigration, loadProfile, previewMigration, saveProfile } from '../api/client'
import { emptyProfile, validateProfile } from '../domain/profile'
import { createAccountProfileSave } from './useAccountProfileSave'
import { createAccountProfileLoad } from './useAccountProfileLoad'
import { useProfileDraft } from './useProfileDraft'

/** One account save coordinator across the library, import and preferences screens. */
export function createProfileSync(draft: ReturnType<typeof useProfileDraft>,
  api: { load: typeof loadProfile; preview: typeof previewMigration; save: typeof saveProfile; merge: typeof confirmMigration }, identity: () => number | null) {
  const saver = createAccountProfileSave(draft, api, identity)
  const needsReview = ref(false)
  function remember(document: Parameters<typeof saver.remember>[0], epoch: number | null) { saver.remember(document, epoch); needsReview.value = false }
  const reader = createAccountProfileLoad(draft, api.load, identity, remember)
  const loading = ref(false), ready = ref(false)
  let generation = 0, active: Promise<void> | null = null, currentIdentity: number | null = null
  const synced = computed(() => !!saver.savedContent.value && saver.content(draft.state.document) === saver.savedContent.value)
  function reset() { generation++; ready.value = false; loading.value = false; saver.reset(); reader.cancel(); needsReview.value = false }
  async function initialize() {
    if (currentIdentity !== identity()) { reset(); currentIdentity = identity() }
    const ticket = ++generation, epoch = identity(), before = JSON.stringify(draft.copy())
    loading.value = true; ready.value = false; saver.error.value = ''
    try {
      if (epoch === null) return
      const remote = await api.load(); validateProfile(remote)
      if (ticket !== generation || epoch !== identity()) return
      if (draft.state.externalChanged || draft.state.recoveryNeeded) return
      if (JSON.stringify(draft.copy()) !== before) {
        if (saver.content(JSON.parse(before)) === saver.content(remote)) remember(remote, epoch)
        else needsReview.value = true
        ready.value = true
        return
      }
      const local = draft.copy()
      const empty = saver.content(local) === saver.content(emptyProfile())
      if (empty && !draft.state.dirty && saver.content(local) !== saver.content(remote)) {
        // These values are already durable in the account while the optional browser copy is being written.
        remember(remote, epoch)
        draft.replace({ ...remote, profileId: local.profileId, revision: local.revision, migrationKeys: [] })
        await draft.save()
        if (ticket !== generation || epoch !== identity()) return
      }
      if (saver.content(draft.copy()) === saver.content(remote)) remember(remote, epoch)
      else if (!saver.savedContent.value) needsReview.value = true
      ready.value = true
    } catch (e) {
      if (ticket === generation && epoch === identity()) saver.error.value = e instanceof Error ? e.message : '经历库读取失败，请重试。'
    } finally { if (ticket === generation) loading.value = false }
  }
  async function save() {
    while (active) await active
    if (synced.value && !draft.state.dirty && !saver.error.value) return
    if (identity() === null) { await draft.save(); return }
    const task = saver.save(needsReview.value); active = task
    try { await task; if (synced.value) needsReview.value = false; if (saver.error.value.includes('资料已经变化') && draft.state.dirty) saver.error.value = '' } finally { if (active === task) active = null }
  }
  async function flush() {
    await save()
    return identity() === null ? !draft.state.dirty && !draft.state.error : synced.value && !saver.error.value && !saver.preview.value
  }
  async function confirm(strategy: 'MERGE' | 'REPLACE') {
    await saver.confirm(strategy)
    if (!saver.error.value && !saver.preview.value) needsReview.value = false
    // A merge may retain account-only fields. Load the authoritative result explicitly.
    if (strategy === 'MERGE' && !saver.error.value) await reader.inspect()
  }
  return { ...saver, save, flush, confirm, reader, loading, ready, synced, needsReview, initialize, reset }
}
let sync: ReturnType<typeof createProfileSync> | undefined
export function useProfileSync() {
  if (!sync) {
    const account = useAccountSession()
    sync = createProfileSync(useProfileDraft(), { load: loadProfile, preview: previewMigration, save: saveProfile, merge: confirmMigration }, () => account.isAuthenticated.value ? account.epoch.value : null)
  }
  return sync
}
