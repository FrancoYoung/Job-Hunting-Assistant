import { describe, expect, it } from 'vitest'
import { createProfileDraft } from '../composables/useProfileDraft'
import { emptyProfile, newExperience } from './profile'
import { guestStorageKey, saveGuest, saveGuestLocked, clearGuestLocked, readGuest, readBackup, backupMaxBytes, type GuestLock, type GuestStorage } from './guest-storage'

function memoryStorage(): GuestStorage {
  const values = new Map<string, string>()
  return { getItem: key => values.get(key) ?? null, setItem: (key, value) => { values.set(key, value) }, removeItem: key => { values.delete(key) } }
}
function serialLock(): GuestLock {
  let tail = Promise.resolve()
  return action => {
    const result = tail.then(action)
    tail = result.then(() => undefined, () => undefined)
    return result
  }
}
describe('draft persistence under concurrent work', () => {
  it('only marks changes to editable content as unsaved and clears the flag after a revert', async () => {
    const storage = memoryStorage()
    const draft = createProfileDraft(storage, serialLock())
    draft.reload()
    draft.state.document.basics.name = '虚构课程同学'
    draft.touch()
    await draft.save()
    draft.touch()
    expect(draft.state.dirty).toBe(false)

    draft.state.document.basics.name = '临时编辑'
    draft.touch()
    expect(draft.state.dirty).toBe(true)
    draft.state.document.basics.name = '虚构课程同学'
    draft.touch()
    expect(draft.state.dirty).toBe(false)
    expect(readGuest(storage).revision).toBe(1)
  })
  it('saves filtered and restored reactive entries without leaking Vue proxies into storage', async () => {
    const storage = memoryStorage(), draft = createProfileDraft(storage, serialLock()); draft.reload()
    draft.state.document.experiences = ['甲', '乙'].map(title => ({ ...newExperience('PROJECT'), title, originalText: '真实项目描述。' }))
    const removed = draft.state.document.experiences[0]!
    draft.state.document.experiences = draft.state.document.experiences.filter(entry => entry.factId !== removed.factId)
    draft.touch(); await draft.save()
    expect(draft.state.error).toBe(''); expect(readGuest(storage).experiences.map(entry => entry.title)).toEqual(['乙'])
    draft.state.document.experiences.push(removed); draft.touch(); await draft.save()
    expect(draft.state.error).toBe(''); expect(readGuest(storage).experiences.map(entry => entry.title)).toEqual(['乙', '甲'])
  })
  it('serializes competing writers and rejects the stale revision', async () => {
    const storage = memoryStorage(); const lock = serialLock()
    const first = saveGuest(storage, emptyProfile()); const a = structuredClone(first); const b = structuredClone(first)
    a.basics.name = '虚构甲'; b.basics.name = '虚构乙'
    const results = await Promise.allSettled([saveGuestLocked(storage, a, lock), saveGuestLocked(storage, b, lock)])
    expect(results.map(v => v.status)).toEqual(['fulfilled', 'rejected'])
    expect(readGuest(storage).basics.name).toBe('虚构甲'); expect(readGuest(storage).revision).toBe(2)
  })
  it('refuses to clear a newer draft', async () => {
    const storage = memoryStorage(); const saved = saveGuest(storage, emptyProfile()); const baseline = storage.getItem(guestStorageKey)
    saveGuest(storage, saved)
    await expect(clearGuestLocked(storage, baseline, serialLock())).rejects.toThrow('避免删除新资料')
    expect(readGuest(storage).revision).toBe(2)
  })
  it('keeps edits made while a save is waiting for its lock', async () => {
    const storage = memoryStorage(); let release!: () => void
    const gate = new Promise<void>(resolve => { release = resolve })
    const draft = createProfileDraft(storage, async action => { await gate; return action() }); draft.reload()
    draft.state.document.basics.name = '点击时的虚构姓名'; draft.touch()
    const saving = draft.save()
    draft.state.document.basics.name = '之后的虚构修改'; draft.touch(); release(); await saving
    expect(readGuest(storage).basics.name).toBe('点击时的虚构姓名')
    expect(draft.state.document.basics.name).toBe('之后的虚构修改')
    expect(draft.state.document.revision).toBe(1); expect(draft.state.dirty).toBe(true)
    await draft.save(); expect(readGuest(storage).basics.name).toBe('之后的虚构修改')
  })
  it('notifies about an external write without replacing page edits', async () => {
    const storage = memoryStorage(); const lock = serialLock(); const first = saveGuest(storage, emptyProfile())
    const draft = createProfileDraft(storage, lock); draft.reload()
    draft.state.document.basics.name = '页面的虚构修改'; draft.touch()
    saveGuest(storage, first); draft.inspectStorage()
    expect(draft.state.externalChanged).toBe(true)
    expect(draft.state.document.basics.name).toBe('页面的虚构修改')
    await draft.save(); expect(draft.state.error).toContain('其他页面')
    expect(readGuest(storage).basics.name).toBe(''); expect(draft.state.dirty).toBe(true)
  })
  it('preserves the draft when locking or browser storage fails', async () => {
    const storage = memoryStorage(); const draft = createProfileDraft(storage, () => Promise.reject(new Error('锁不可用')))
    draft.reload(); draft.state.document.basics.name = '虚构同学'; draft.touch(); await draft.save()
    expect(draft.state.document.revision).toBe(0); expect(draft.state.dirty).toBe(true); expect(draft.state.error).toContain('锁不可用')
    expect(storage.getItem(guestStorageKey)).toBeNull()
  })
  it('treats an empty stored string as corruption and preserves it', async () => {
    const storage = memoryStorage(); storage.setItem(guestStorageKey, '')
    const draft = createProfileDraft(storage, serialLock()); draft.reload(); await draft.save()
    expect(draft.state.recoveryNeeded).toBe(true); expect(storage.getItem(guestStorageKey)).toBe('')
    await draft.clear(); expect(storage.getItem(guestStorageKey)).toBeNull()
  })
  it('loads a document and its comparison baseline from the same storage read', () => {
    const storage = memoryStorage(); saveGuest(storage, emptyProfile())
    const get = storage.getItem; let reads = 0
    storage.getItem = key => { reads++; return get(key) }
    const draft = createProfileDraft(storage, serialLock()); draft.reload()
    expect(reads).toBe(1); expect(draft.state.document.revision).toBe(1)
  })
  it('keeps new typing that happens while clearing is waiting for its lock', async () => {
    const storage = memoryStorage(); saveGuest(storage, emptyProfile()); let release!: () => void
    const gate = new Promise<void>(resolve => { release = resolve })
    const draft = createProfileDraft(storage, async action => { await gate; return action() }); draft.reload()
    const oldId = draft.state.document.profileId; const clearing = draft.clear()
    draft.state.document.basics.name = '清除期间的虚构修改'; draft.touch(); release(); await clearing
    expect(storage.getItem(guestStorageKey)).toBeNull()
    expect(draft.state.document.basics.name).toBe('清除期间的虚构修改'); expect(draft.state.document.profileId).not.toBe(oldId)
    expect(draft.state.document.revision).toBe(0); expect(draft.state.dirty).toBe(true)
  })
})
describe('backup round trips', () => {
  it('restores a valid export larger than the old 2 MiB limit', async () => {
    const doc = emptyProfile()
    doc.experiences = Array.from({ length: 110 }, () => ({ ...newExperience('PROJECT'), title: '虚构课程项目', originalText: '测'.repeat(10000), source: { origin: 'MANUAL' as const, excerpt: '' } }))
    const text = JSON.stringify(doc, null, 2); const size = new Blob([text]).size
    expect(size).toBeGreaterThan(2 * 1024 * 1024)
    expect(await readBackup({ size, text: async () => text })).toEqual(doc)
  })
  it('rejects oversized input before reading and malformed input without changing a draft', async () => {
    await expect(readBackup({ size: backupMaxBytes + 1, text: async () => { throw new Error('must not read') } })).rejects.toThrow('16 MiB')
    await expect(readBackup({ size: 1, text: async () => '{' })).rejects.toThrow()
  })
})
