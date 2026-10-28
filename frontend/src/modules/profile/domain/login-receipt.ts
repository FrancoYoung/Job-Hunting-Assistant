import type { ProfileLoginReceipt } from '../api/types'

export const loginReceiptKey = 'job-assistant.profile.login-receipt.v1'
interface ReceiptStorage { getItem(key: string): string | null; setItem(key: string, value: string): void; removeItem(key: string): void }
export function validateLoginReceipt(value: unknown): asserts value is ProfileLoginReceipt {
  const item = value as ProfileLoginReceipt | null
  if (!item || typeof item.receipt !== 'string' || !/^[\x21-\x7e]{1,4096}$/.test(item.receipt) ||
      typeof item.expiresAt !== 'string' || !Number.isFinite(Date.parse(item.expiresAt)))
    throw new Error('无法读取登录接续凭据，请回到游客草稿重新准备；本机资料保留。')
}
export function saveLoginReceipt(storage: ReceiptStorage, value: ProfileLoginReceipt): void {
  validateLoginReceipt(value)
  // No resume body, identity ID, profile reference or token is written to URLs or logs.
  storage.setItem(loginReceiptKey, JSON.stringify({ receipt: value.receipt, expiresAt: value.expiresAt }))
}
export function readLoginReceipt(storage: ReceiptStorage): ProfileLoginReceipt | null {
  const raw = storage.getItem(loginReceiptKey)
  if (raw === null) return null
  let value: unknown
  try { value = JSON.parse(raw) } catch { throw new Error('登录接续凭据无法读取，请回到游客草稿重新准备；本机资料保留。') }
  validateLoginReceipt(value)
  return { receipt: value.receipt, expiresAt: value.expiresAt }
}
export function clearLoginReceipt(storage: ReceiptStorage, expectedReceipt: string): void {
  const existing = readLoginReceipt(storage)
  if (existing?.receipt === expectedReceipt) storage.removeItem(loginReceiptKey)
}
