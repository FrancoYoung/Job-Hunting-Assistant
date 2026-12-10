import { computed, getCurrentScope, onScopeDispose, readonly, ref, watch } from 'vue'
import { ApiError } from '@/shared/api/http'
import * as api from './api/client'
import type { ContinuationCapabilities, ContinuationContext, ContinuationTargetChange, FlowIntent, ProfileTransfer } from './api/types'
import type { AccessSession } from './routeAccessPolicy'
import { useAccountSession } from './session'
import { isOpaqueReference, isResolutionToken, isWorkflowId } from './workflowReferences'
import { clearPendingContinuation, getExpiredOwner, isContinuationContext, pickContinuationContext,
  readPendingContinuation, savePendingContinuation } from './pendingContinuation'

const intentStates = ['WAITING_LOGIN', 'WAITING_PROFILE', 'WAITING_TARGET', 'READY', 'EXPIRED']
const transferStates = ['PENDING', 'CHECKING', 'NEEDS_RESOLUTION', 'READY', 'RUNNING', 'COMPLETED', 'RETRY_REQUIRED', 'BLOCKED_DEPENDENCY', 'CANCELLED']
const targetStates = ['PENDING', 'RUNNING', 'READY', 'NEEDS_TARGET_SELECTION', 'RETRY_REQUIRED', 'BLOCKED_DEPENDENCY', 'CANCELLED']
const nullableReference = (value: unknown) => value === null || isOpaqueReference(value)
const nullableTime = (value: unknown) => value === null || (typeof value === 'string' && Number.isFinite(Date.parse(value)))

export function validFlowIntent(value: unknown): value is FlowIntent {
  if (!value || typeof value !== 'object') return false
  const intent = value as FlowIntent
  if (!isContinuationContext(intent) || !isWorkflowId(intent.intentId) || !intentStates.includes(intent.intentState) ||
    !(intent.transferId === null || isWorkflowId(intent.transferId)) ||
    !(intent.transferState === null || transferStates.includes(intent.transferState)) || !targetStates.includes(intent.targetState) ||
    !Number.isSafeInteger(intent.contextVersion) || intent.contextVersion < 1 ||
    typeof intent.expiresAt !== 'string' || !Number.isFinite(Date.parse(intent.expiresAt)) || typeof intent.targetDisplayName !== 'string' ||
    !nullableReference(intent.profileId) || !nullableReference(intent.profileRevision)) return false
  if (intent.readyRoute !== null && (!intent.readyRoute || intent.readyRoute.name !== 'ResumeEditorPage' ||
    !intent.readyRoute.query || intent.readyRoute.query.intentId !== intent.intentId)) return false
  return intent.intentState !== 'READY' || (intent.readyRoute !== null && intent.targetState === 'READY' &&
    (intent.transferState === null || intent.transferState === 'COMPLETED'))
}

export function validProfileTransfer(value: unknown): value is ProfileTransfer {
  if (!value || typeof value !== 'object') return false
  const transfer = value as ProfileTransfer
  return isWorkflowId(transfer.transferId) && transferStates.includes(transfer.transferState) &&
    (transfer.inspectionState === null || ['READY', 'CONFLICT', 'STALE'].includes(transfer.inspectionState)) &&
    nullableReference(transfer.inspectionId) && nullableTime(transfer.inspectionExpiresAt) &&
    (transfer.conflictSummary === null || (Array.isArray(transfer.conflictSummary?.affectedSections) &&
      transfer.conflictSummary.affectedSections.every((item) => typeof item === 'string') &&
      Number.isSafeInteger(transfer.conflictSummary.itemCount) && transfer.conflictSummary.itemCount >= 0)) &&
    Array.isArray(transfer.allowedActions) && transfer.allowedActions.every((item) => typeof item === 'string') &&
    nullableReference(transfer.profileId) && nullableReference(transfer.profileRevision) &&
    typeof transfer.retryAllowed === 'boolean' && Number.isSafeInteger(transfer.attemptCount) && transfer.attemptCount >= 0 &&
    nullableReference(transfer.errorCode)
}

function failureMessage(cause: unknown): string {
  if (!(cause instanceof ApiError)) return '接续暂未完成，请重试。'
  if (cause.code === 'DEPENDENCY_NOT_READY') return '经历或岗位服务尚未接入，接续暂不可用。你仍然已登录，请稍后重试。'
  if (cause.code === 'RESOURCE_NOT_FOUND' || cause.status === 404) return '接续入口不存在或不属于当前账号，请从自己的岗位选择重新开始。'
  if (cause.code === 'FLOW_INTENT_EXPIRED' || cause.status === 410) return '接续入口已过期，请重新选择目标岗位；此页面不会删除原资料。'
  if (cause.code === 'GUEST_ALREADY_BOUND') return '这个游客空间已绑定其他账号，无法接续到当前账号。'
  if (cause.status === 501) return '资料接续服务当前不可用，请稍后重试或联系管理员。'
  return cause.message
}

/** Public bridge for D/C. It validates references and creates one server-owned intent; it never generates a resume. */
export async function startContinuation(context: ContinuationContext) {
  if (!isContinuationContext(context)) throw new ApiError(400, 'VALIDATION_FAILED', '接续需要已保存的经历和目标岗位引用。')
  const session = useAccountSession()
  await session.initialize()
  const expiredUserId = getExpiredOwner()
  if (session.status.value === 'EXPIRED' && expiredUserId) {
    const saved = savePendingContinuation(expiredUserId, context)
    throw new ApiError(401, 'UNAUTHENTICATED', saved ? '登录已过期。重新登录同一账号后，可确认并恢复接续入口。' : '登录已过期，浏览器无法暂存接续引用，请登录后重新选择经历和岗位。')
  }
  if (!['GUEST', 'AUTHENTICATED'].includes(session.status.value)) {
    throw new ApiError(401, 'UNAUTHENTICATED', '请先完成经历填写并确认当前身份。')
  }
  const requestEpoch = session.epoch.value
  const requestUserId = session.user.value?.userId
  // Pick exact allowed fields; callers cannot smuggle a user ID, role, or experience body.
  let result: FlowIntent
  try { result = await api.createFlowIntent(pickContinuationContext(context)) }
  catch (cause) {
    // A 401 invalidates the identity before the rejected promise reaches this bridge. Only
    // preserve the owner captured before that request; an intervening logout/change must win.
    if (requestUserId && session.status.value === 'EXPIRED' && session.epoch.value === requestEpoch + 1 &&
      getExpiredOwner() === requestUserId && cause instanceof ApiError && (cause.status === 401 || cause.code === 'SESSION_CHANGED')) {
      savePendingContinuation(requestUserId, context)
    }
    throw cause
  }
  if (requestEpoch !== session.epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '身份已变化，请重新选择接续入口。')
  if (!validFlowIntent(result)) throw new ApiError(200, 'INVALID_RESPONSE', '接续入口响应不符合约定，请重新查询。')
  return { intent: result, location: { name: session.isAuthenticated.value ? 'AccountContinuationPage' : 'AccountPage', query: { intentId: result.intentId } } }
}

let resumingPending = false
/** Invoke only from an explicit confirmation. This creates an intent, never a resume or a replayed save. */
export async function resumePendingContinuation() {
  const session = useAccountSession()
  const item = readPendingContinuation()
  if (!item) throw new ApiError(410, 'PENDING_CONTINUATION_EXPIRED', '暂存接续已失效，请重新选择经历和岗位。')
  if (!session.isAuthenticated.value) throw new ApiError(401, 'UNAUTHENTICATED', '请先登录原账号。')
  if (item.ownerUserId !== session.user.value?.userId) {
    if (readPendingContinuation() === item) clearPendingContinuation()
    throw new ApiError(403, 'FORBIDDEN', '账号已改变，请从当前账号的资料重新开始。')
  }
  if (resumingPending) throw new ApiError(0, 'OPERATION_PENDING', '正在核对接续入口，请稍候。')
  resumingPending = true
  try {
    const result = await startContinuation(item.context)
    // The server checked ownership and revisions. The UI still needs a separate generation action.
    if (readPendingContinuation() === item) clearPendingContinuation()
    return result
  } catch (cause) {
    if (readPendingContinuation() === item && cause instanceof ApiError && [400, 403, 404, 409, 410].includes(cause.status) && cause.code !== 'CSRF_INVALID') clearPendingContinuation()
    throw cause
  } finally { resumingPending = false }
}

/** B supplies this token after its own conflict UI. A never manufactures or interprets the user's merge choice. */
export async function applyContinuationResolution(transferId: string, inspectionId: string, resolutionToken: string): Promise<ProfileTransfer> {
  if (!isWorkflowId(transferId) || !isOpaqueReference(inspectionId) || !isResolutionToken(resolutionToken)) {
    throw new ApiError(400, 'VALIDATION_FAILED', '请从经历资料的冲突处理页面提交有效选择。')
  }
  const session = useAccountSession(), requestEpoch = session.epoch.value
  const result = await api.applyProfileTransfer(transferId, { inspectionId, resolutionToken })
  if (requestEpoch !== session.epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '身份已变化，请重新查询资料接续状态。')
  if (!validProfileTransfer(result) || result.transferId !== transferId) throw new ApiError(200, 'INVALID_RESPONSE', '无法确认资料接续结果，请重新查询。')
  return result
}

export async function getContinuationContext(intentId: string): Promise<FlowIntent> {
  if (!isWorkflowId(intentId)) throw new ApiError(400, 'INVALID_INTENT', '接续入口标识无效。')
  const session = useAccountSession(), requestEpoch = session.epoch.value
  const result = await api.getFlowIntent(intentId)
  if (requestEpoch !== session.epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '身份已变化，请重新查询接续入口。')
  if (!validFlowIntent(result) || result.intentId !== intentId) throw new ApiError(200, 'INVALID_RESPONSE', '接续响应不符合约定。')
  return result
}

/** C owns target selection. A forwards only its validated references with the intent version. */
export async function updateContinuationTarget(intentId: string, change: ContinuationTargetChange): Promise<FlowIntent> {
  if (!isWorkflowId(intentId) || ![change.targetId, change.targetRevision].every(isOpaqueReference) ||
    !Number.isSafeInteger(change.expectedVersion) || change.expectedVersion < 1) throw new ApiError(400, 'VALIDATION_FAILED', '请选择有效岗位并重新核对接续版本。')
  const session = useAccountSession(), requestEpoch = session.epoch.value
  const result = await api.changeIntentTarget(intentId, { targetId: change.targetId, targetRevision: change.targetRevision, expectedVersion: change.expectedVersion })
  if (requestEpoch !== session.epoch.value) throw new ApiError(0, 'SESSION_CHANGED', '身份已变化，请重新查询接续入口。')
  if (!validFlowIntent(result) || result.intentId !== intentId) throw new ApiError(200, 'INVALID_RESPONSE', '无法确认目标更新结果，请重新查询。')
  return result
}

interface ContinuationClient {
  capabilities: typeof api.getContinuationCapabilities
  getIntent: typeof api.getFlowIntent
  claim: typeof api.claimFlowIntent
  getTransfer: typeof api.getProfileTransfer
  inspect: typeof api.inspectProfileTransfer
  apply: typeof api.applyProfileTransfer
  retry: typeof api.retryProfileTransfer
  target: typeof api.continueIntentTarget
}
const defaultClient: ContinuationClient = { capabilities: api.getContinuationCapabilities, getIntent: api.getFlowIntent,
  claim: api.claimFlowIntent, getTransfer: api.getProfileTransfer, inspect: api.inspectProfileTransfer,
  apply: api.applyProfileTransfer, retry: api.retryProfileTransfer, target: api.continueIntentTarget }

export function useContinuation(session: Pick<AccessSession, 'status' | 'user' | 'epoch'> = useAccountSession(), client: ContinuationClient = defaultClient) {
  const intent = ref<FlowIntent | null>(null)
  const transfer = ref<ProfileTransfer | null>(null)
  const capabilities = ref<ContinuationCapabilities | null>(null)
  const busy = ref<string | null>(null)
  const error = ref('')
  const problemCode = ref('')
  let requestVersion = 0
  const authenticated = computed(() => session.status.value === 'AUTHENTICATED' && Boolean(session.user.value))
  const canClaim = computed(() => authenticated.value && intent.value?.intentState === 'WAITING_LOGIN')
  const canInspect = computed(() => authenticated.value && transfer.value !== null && intent.value?.intentState !== 'EXPIRED' &&
    !['COMPLETED', 'RUNNING', 'CHECKING', 'CANCELLED'].includes(transfer.value.transferState))
  const canApply = computed(() => authenticated.value && transfer.value?.transferState === 'READY' &&
    transfer.value.inspectionState === 'READY' && Boolean(transfer.value.inspectionId))
  const canRetry = computed(() => authenticated.value && Boolean(transfer.value?.retryAllowed))
  const canContinueTarget = computed(() => authenticated.value && intent.value !== null &&
    !['WAITING_LOGIN', 'EXPIRED'].includes(intent.value.intentState) &&
    (intent.value.transferState === null || intent.value.transferState === 'COMPLETED') &&
    !['READY', 'RUNNING', 'CANCELLED', 'NEEDS_TARGET_SELECTION'].includes(intent.value.targetState))
  const readyLocation = computed(() => authenticated.value && intent.value?.intentState === 'READY' && intent.value.readyRoute
    ? { name: 'ResumeEditorPage', query: { intentId: intent.value.intentId } } : null)

  function clear(): void { requestVersion += 1; intent.value = null; transfer.value = null; capabilities.value = null; busy.value = null; error.value = ''; problemCode.value = '' }
  const stop = watch(session.epoch, clear, { flush: 'sync' })
  if (getCurrentScope()) onScopeDispose(() => { stop(); clear() })

  async function run(operation: string, task: (current: () => boolean) => Promise<void>): Promise<void> {
    if (busy.value) return
    if (!authenticated.value) { error.value = '请登录后查询或操作接续任务。'; return }
    const version = ++requestVersion
    const requestEpoch = session.epoch.value
    const current = () => version === requestVersion && requestEpoch === session.epoch.value && authenticated.value
    busy.value = operation
    error.value = ''; problemCode.value = ''
    try { await task(current) }
    catch (cause) { if (current()) { error.value = failureMessage(cause); problemCode.value = cause instanceof ApiError ? cause.code : 'REQUEST_FAILED' } }
    finally { if (version === requestVersion) busy.value = null }
  }

  async function readTransfer(transferId: string | null, current: () => boolean): Promise<void> {
    if (!transferId) { if (current()) transfer.value = null; return }
    const result = await client.getTransfer(transferId)
    if (!current()) return
    if (!validProfileTransfer(result) || result.transferId !== transferId) throw new ApiError(200, 'INVALID_RESPONSE', '资料接续响应不符合约定。')
    transfer.value = result
  }

  async function readIntent(intentId: string, current: () => boolean): Promise<void> {
    const result = await client.getIntent(intentId)
    if (!current()) return
    if (!validFlowIntent(result) || result.intentId !== intentId) throw new ApiError(200, 'INVALID_RESPONSE', '接续响应不符合约定。')
    intent.value = result
    await readTransfer(result.transferId, current)
  }

  async function load(intentId: unknown): Promise<void> {
    clear()
    await run('LOAD', async (current) => {
      if (intentId === undefined || intentId === null || intentId === '') {
        const result = await client.capabilities()
        if (!current()) return
        if (!result || [result.profileReady, result.targetReady, result.ready].some((value) => typeof value !== 'boolean')) throw new ApiError(200, 'INVALID_RESPONSE', '接续能力响应不符合约定。')
        capabilities.value = result
        return
      }
      if (!isWorkflowId(intentId)) throw new ApiError(400, 'INVALID_INTENT', '接续入口标识无效，请从岗位选择重新开始。')
      await readIntent(intentId, current)
    })
  }

  async function claim(): Promise<void> {
    if (!canClaim.value || !intent.value) return
    const intentId = intent.value.intentId
    await run('CLAIM', async (current) => {
      const result = await client.claim(intentId)
      if (!current()) return
      if (!validFlowIntent(result) || result.intentId !== intentId) throw new ApiError(200, 'INVALID_RESPONSE', '无法确认接续认领结果。')
      intent.value = result
      await readTransfer(result.transferId, current)
    })
  }

  async function transferOperation(operation: 'INSPECT' | 'APPLY' | 'RETRY'): Promise<void> {
    if (!transfer.value || !intent.value || (operation === 'INSPECT' && !canInspect.value) ||
      (operation === 'APPLY' && !canApply.value) || (operation === 'RETRY' && !canRetry.value)) return
    const transferId = transfer.value.transferId
    const intentId = intent.value.intentId
    const inspectionId = transfer.value.inspectionId
    await run(operation, async (current) => {
      let result: ProfileTransfer
      try {
        result = operation === 'INSPECT' ? await client.inspect(transferId) : operation === 'RETRY'
          ? await client.retry(transferId) : await client.apply(transferId, { inspectionId: inspectionId!, resolutionToken: null })
      } catch (cause) {
        if (current() && cause instanceof ApiError && ['TRANSFER_CONFLICT', 'REVISION_CONFLICT'].includes(cause.code) &&
          validProfileTransfer(cause.data) && cause.data.transferId === transferId) {
          transfer.value = cause.data
          problemCode.value = cause.code
          return
        }
        throw cause
      }
      if (!current()) return
      if (!validProfileTransfer(result) || result.transferId !== transferId) throw new ApiError(200, 'INVALID_RESPONSE', '无法确认资料接续操作结果。')
      transfer.value = result
      // Refresh the intent after a confirmed write; this is a read, never a replay of generation.
      await readIntent(intentId, current)
    })
  }

  async function continueTarget(): Promise<void> {
    if (!canContinueTarget.value || !intent.value) return
    const snapshot = intent.value
    await run('TARGET', async (current) => {
      const result = await client.target(snapshot.intentId, snapshot.contextVersion)
      if (!current()) return
      if (!validFlowIntent(result) || result.intentId !== snapshot.intentId) throw new ApiError(200, 'INVALID_RESPONSE', '无法确认目标岗位接续结果。')
      intent.value = result
    })
  }

  return { intent: readonly(intent), transfer: readonly(transfer), capabilities: readonly(capabilities), busy: readonly(busy),
    error: readonly(error), problemCode: readonly(problemCode), canClaim, canInspect, canApply, canRetry, canContinueTarget, readyLocation,
    load, claim, inspect: () => transferOperation('INSPECT'), apply: () => transferOperation('APPLY'),
    retry: () => transferOperation('RETRY'), continueTarget, dispose: () => { stop(); clear() } }
}
