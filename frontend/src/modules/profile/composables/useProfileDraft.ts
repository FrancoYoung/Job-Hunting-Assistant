import { computed, reactive, ref } from 'vue'
import type { ProfileDocument } from '../api/types'
import { checkProfile, emptyProfile } from '../domain/profile'
import { guestStorageKey, decodeGuest, saveGuestLocked, clearGuestLocked, type GuestLock, type GuestStorage } from '../domain/guest-storage'

function errorMessage(error: unknown) { return error instanceof Error ? error.message : '操作失败，请重试。' }
function editableContent({ basics, experiences, preferences }: ProfileDocument) {
  return JSON.stringify({ basics, experiences, preferences })
}

/** Injectable persistence keeps races and failed writes reproducible without a browser. */
export function createProfileDraft(storage: GuestStorage, lock: GuestLock) {
  const draftDocument = ref(emptyProfile())
  const baselineContent = ref(editableContent(draftDocument.value))
  const dirty = computed(() => editableContent(draftDocument.value) !== baselineContent.value)
  const state = reactive({ document: draftDocument, message: '', error: '', dirty, initialized: false,
    saved: false, recoveryNeeded: false, busy: false, externalChanged: false })
  let baselineRaw: string | null = null
  let edits = 0
  function reload() {
    if (state.busy) return
    try {
      const raw = storage.getItem(guestStorageKey)
      const loaded = decodeGuest(raw)
      baselineRaw = raw; baselineContent.value = editableContent(loaded); state.document = loaded; edits++
      state.error = ''; state.saved = loaded.revision > 0
      state.recoveryNeeded = false; state.externalChanged = false; state.message = state.saved ? '已读取本机草稿。' : ''
    } catch (e) {
      try { baselineRaw = storage.getItem(guestStorageKey) } catch { /* Keep the last known baseline. */ }
      state.error = errorMessage(e); state.recoveryNeeded = true
    }
    state.initialized = true
  }
  function inspectStorage() {
    try { state.externalChanged = storage.getItem(guestStorageKey) !== baselineRaw }
    catch (e) { state.error = errorMessage(e) }
  }
  function touch() { edits++; state.message = ''; state.error = '' }
  async function save() {
    if (state.busy) return
    state.busy = true
    try {
      const saved = await saveGuestLocked(storage, copy(), lock)
      baselineRaw = JSON.stringify(saved); baselineContent.value = editableContent(saved)
      state.externalChanged = false; state.saved = true; state.error = ''
      if (!state.dirty) {
        state.document = saved; state.message = `已保存到本机 · 修订 ${saved.revision}`
      } else {
        // The user may continue typing while waiting for the cross-tab lock.
        state.document.revision = saved.revision
        state.message = `已保存点击时的内容 · 修订 ${saved.revision}；之后的修改尚未保存。`
      }
    } catch (e) { state.error = errorMessage(e); state.message = ''; inspectStorage() }
    finally { state.busy = false }
  }
  function replace(document: ProfileDocument) { state.document = document; touch() }
  async function clear() {
    if (state.busy) return
    state.busy = true
    const version = edits
    try {
      await clearGuestLocked(storage, baselineRaw, lock)
      const empty = emptyProfile()
      baselineContent.value = editableContent(empty)
      baselineRaw = null; state.saved = false; state.externalChanged = false; state.recoveryNeeded = false; state.error = ''
      if (version === edits) { state.document = empty; state.message = '本机草稿已清除。' }
      else {
        state.document.profileId = empty.profileId; state.document.revision = 0; state.document.migrationKeys = []
        state.message = '本机已保存草稿已清除；操作期间的新修改仍在页面中。'
      }
    } catch (e) { state.error = errorMessage(e); inspectStorage() }
    finally { state.busy = false }
  }
  function download() {
    try {
      const content = state.recoveryNeeded ? storage.getItem(guestStorageKey) : JSON.stringify(state.document, null, 2)
      if (content === null) throw new Error('没有可导出的本机原始数据。')
      const url = URL.createObjectURL(new Blob([content], { type: state.recoveryNeeded ? 'text/plain' : 'application/json' }))
      const link = document.createElement('a'); link.href = url; link.download = state.recoveryNeeded ? 'profile-draft-recovery.txt' : 'profile-draft.json'
      link.click(); setTimeout(() => URL.revokeObjectURL(url), 0)
    } catch (e) { state.error = errorMessage(e) }
  }
  // Array filters/restores may contain nested Vue proxies; DTOs contain JSON values only.
  function copy() { return JSON.parse(JSON.stringify(state.document)) as ProfileDocument }
  return { state, completeness: computed(() => checkProfile(state.document)), touch, save, reload, replace, clear, download, copy, inspectStorage }
}

const session = createProfileDraft({
  getItem: key => localStorage.getItem(key), setItem: (key, value) => localStorage.setItem(key, value), removeItem: key => localStorage.removeItem(key),
}, async action => {
  if (typeof navigator === 'undefined' || !navigator.locks)
    return Promise.reject(new Error('当前浏览器不支持安全的多页面保存。请导出备份，或使用支持 Web Locks 的浏览器。'))
  return await navigator.locks.request(guestStorageKey, () => action())
})

export function useProfileDraft() {
  if (!session.state.initialized) session.reload()
  return session
}
