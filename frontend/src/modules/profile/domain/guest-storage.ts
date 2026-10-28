import type { ProfileDocument } from '../api/types'
import { emptyProfile, validateProfile } from './profile'

export const guestStorageKey = 'job-assistant.profile.guest.v1'
export const backupMaxBytes = 16 * 1024 * 1024
export interface GuestStorage { getItem(key: string): string | null; setItem(key: string, value: string): void; removeItem(key: string): void }

export function readGuest(storage: GuestStorage): ProfileDocument {
  return decodeGuest(storage.getItem(guestStorageKey))
}
export function decodeGuest(value: string | null): ProfileDocument {
  if (value === null) return emptyProfile()
  let parsed: unknown
  try { parsed = JSON.parse(value); validateProfile(parsed) }
  catch { throw new Error('本机草稿无法读取。旧数据已保留，请先导出备份或明确清除后重新填写。') }
  return parsed
}
export function saveGuest(storage: GuestStorage, draft: ProfileDocument): ProfileDocument {
  validateProfile(draft)
  const raw = storage.getItem(guestStorageKey)
  const existing = raw !== null ? decodeGuest(raw) : null
  if ((existing && (existing.profileId !== draft.profileId || existing.revision !== draft.revision)) || (!existing && draft.revision !== 0))
    throw new Error('草稿已在其他页面更新或清除，请先重新读取，避免覆盖资料。')
  const saved = { ...draft, revision: draft.revision + 1 }
  try { storage.setItem(guestStorageKey, JSON.stringify(saved)) }
  catch { throw new Error('本机保存失败，浏览器存储可能不可用或已满。请导出备份；页面内容仍保留。') }
  return saved
}

export type GuestLock = <T>(action: () => T | Promise<T>) => Promise<T>
/** All B tabs use the same origin-scoped Web Lock for the read/compare/write sequence. */
export function saveGuestLocked(storage: GuestStorage, draft: ProfileDocument, lock: GuestLock) {
  const snapshot = structuredClone(draft)
  return lock(() => saveGuest(storage, snapshot))
}
export function clearGuestLocked(storage: GuestStorage, expectedRaw: string | null, lock: GuestLock) {
  return lock(() => {
    if (storage.getItem(guestStorageKey) !== expectedRaw) throw new Error('草稿已在其他页面更新，请先重新读取，避免删除新资料。')
    storage.removeItem(guestStorageKey)
  })
}

export async function readBackup(file: Pick<File, 'size' | 'text'>): Promise<ProfileDocument> {
  if (file.size > backupMaxBytes) throw new Error('备份文件不能超过 16 MiB。')
  const value: unknown = JSON.parse(await file.text())
  validateProfile(value)
  return value
}
