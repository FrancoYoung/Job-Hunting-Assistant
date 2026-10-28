import { readonly, ref } from 'vue'
import type { ContinuationContext } from './api/types'
import { isOpaqueReference } from './workflowReferences'

const storageKey = 'job-assistant.pending-continuation.v1'
const lifetimeMs = 30 * 60 * 1000
interface PendingContinuation {
  version: 1
  ownerUserId: string
  createdAt: number
  expiresAt: number
  context: ContinuationContext
}
const pending = ref<PendingContinuation | null>(null)
let loaded = false
let expiredOwner: string | null = null

function exactKeys(value: object, keys: string[]): boolean {
  return Object.keys(value).length === keys.length && keys.every((key) => Object.hasOwn(value, key))
}

export function pickContinuationContext(value: ContinuationContext): ContinuationContext {
  return { routeName: value.routeName, action: value.action, draftId: value.draftId, draftRevision: value.draftRevision,
    targetId: value.targetId, targetRevision: value.targetRevision }
}

export function isContinuationContext(value: unknown): value is ContinuationContext {
  if (!value || typeof value !== 'object') return false
  const context = value as ContinuationContext
  return context.routeName === 'ResumeEditorPage' && context.action === 'GENERATE_RESUME' &&
    [context.draftId, context.draftRevision, context.targetId, context.targetRevision].every(isOpaqueReference)
}

function validPending(value: unknown): value is PendingContinuation {
  if (!value || typeof value !== 'object' || !exactKeys(value, ['version', 'ownerUserId', 'createdAt', 'expiresAt', 'context'])) return false
  const item = value as PendingContinuation
  return item.version === 1 && isOpaqueReference(item.ownerUserId) &&
    Number.isSafeInteger(item.createdAt) && item.createdAt <= Date.now() && item.createdAt >= 0 &&
    item.expiresAt === item.createdAt + lifetimeMs && item.expiresAt > Date.now() &&
    isContinuationContext(item.context) && exactKeys(item.context, ['routeName', 'action', 'draftId', 'draftRevision', 'targetId', 'targetRevision'])
}

export function clearPendingContinuation(): void {
  pending.value = null
  loaded = true
  expiredOwner = null
  try { sessionStorage.removeItem(storageKey) } catch { /* Storage may be disabled. No authorization relies on it. */ }
}

export function readPendingContinuation(): PendingContinuation | null {
  if (!loaded) {
    loaded = true
    try {
      const text = sessionStorage.getItem(storageKey)
      if (text) pending.value = JSON.parse(text) as PendingContinuation
    } catch { clearPendingContinuation() }
  }
  if (pending.value && !validPending(pending.value)) clearPendingContinuation()
  return pending.value
}

/** Only session.ts supplies this hint, from a previously server-confirmed USER. Never a credential. */
export function rememberExpiredOwner(userId: string | null): void { expiredOwner = userId }
export function getExpiredOwner(): string | null { return expiredOwner }

/** Save references only after authentication was lost; a future server request must revalidate all of them. */
export function savePendingContinuation(ownerUserId: string, context: ContinuationContext): boolean {
  if (!isOpaqueReference(ownerUserId) || !isContinuationContext(context)) return false
  const createdAt = Date.now()
  const item: PendingContinuation = { version: 1, ownerUserId, createdAt, expiresAt: createdAt + lifetimeMs,
    context: pickContinuationContext(context) }
  try { sessionStorage.setItem(storageKey, JSON.stringify(item)) }
  catch { return false }
  loaded = true
  pending.value = item
  return true
}

export function reconcilePendingContinuation(userId: string | null, remoteIdentityChange = false): void {
  const item = readPendingContinuation()
  if ((userId && item && item.ownerUserId !== userId) || (remoteIdentityChange && !userId)) clearPendingContinuation()
  if (userId || remoteIdentityChange) expiredOwner = null
}

export function usePendingContinuation() {
  readPendingContinuation()
  return { pending: readonly(pending), refresh: readPendingContinuation, discard: clearPendingContinuation }
}
