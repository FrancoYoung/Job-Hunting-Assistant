import { shallowReactive } from 'vue'
import { ApiError } from '@/shared/api/http'
import type { ProfileTransfer } from '@/modules/account'
import type { ContinuationReview, ContinuationStrategy, ProfileDocument, ProfileLoginReceipt, ServerDraftReference, ProfileContinuationTask } from '../api/types'
import { validateProfile } from './profile'
import { validateLoginReceipt } from './login-receipt'

export function continuationFailure(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 409) return '草稿或账号资料已经变化，请重新读取并核对；本机草稿仍保留。'
    if ([401, 403].includes(error.status)) return '当前身份不能执行此操作，请确认登录状态；本机草稿仍保留。'
    if ([501, 503].includes(error.status)) return '资料接续服务暂不可用，请稍后重试；本机草稿仍保留。'
  }
  return error instanceof Error ? error.message : '操作未确认完成，请重新读取；本机草稿仍保留。'
}

interface LocalDraftSnapshot { document: ProfileDocument; dirty: boolean; saved: boolean; busy: boolean; externalChanged: boolean }
interface GuestDraftDependencies {
  read: () => Promise<ProfileDocument>
  save: (document: ProfileDocument, expectedRevision: number) => Promise<ProfileDocument>
  local: () => LocalDraftSnapshot
  identity: () => { status: string; epoch: number }
  prepareLogin: (reference: ServerDraftReference) => Promise<ProfileLoginReceipt>
  storeReceipt: (receipt: ProfileLoginReceipt) => void
}
export function createServerGuestDraft(deps: GuestDraftDependencies) {
  const state = shallowReactive({ busy: false, error: '', message: '',
    preview: null as { local: ProfileDocument; server: ProfileDocument } | null, reference: null as ServerDraftReference | null, receiptExpiresAt: '' })
  let version = 0
  function reset() { version++; state.preview = null; state.reference = null; state.busy = false; state.error = ''; state.message = ''; state.receiptExpiresAt = '' }
  function invalidatePreview() { version++; state.preview = null; state.reference = null; state.busy = false; state.receiptExpiresAt = '' }
  function requireGuest() {
    if (deps.identity().status !== 'GUEST') throw new Error('请在登录前以游客身份保存服务器草稿；已有本机内容保留。')
    const local = deps.local()
    if (!local.saved || local.dirty || local.busy || local.externalChanged) throw new Error('请先保存并核对当前本机草稿，再读取服务器修订。')
    validateProfile(local.document)
    return local.document
  }
  function unchanged(local: ProfileDocument, epoch: number) {
    const now = deps.local()
    return deps.identity().status === 'GUEST' && deps.identity().epoch === epoch && !now.dirty && !now.externalChanged &&
      now.document.profileId === local.profileId && now.document.revision === local.revision
  }
  async function inspect() {
    if (state.busy) return
    const request = ++version; state.busy = true; state.error = ''; state.message = ''; state.preview = null
    try {
      const local = structuredClone(requireGuest()); const epoch = deps.identity().epoch
      const server = await deps.read(); validateProfile(server)
      if (request !== version) return
      if (!unchanged(local, epoch)) throw new Error('身份或本机草稿已经变化，请重新预览；本机内容未修改。')
      state.preview = { local, server }
    } catch (error) { if (request === version) state.error = continuationFailure(error) }
    finally { if (request === version) state.busy = false }
  }
  async function upload(confirmed: boolean) {
    if (!confirmed || !state.preview || state.busy) return
    const request = ++version; const preview = state.preview; const epoch = deps.identity().epoch
    state.busy = true; state.error = ''; state.message = ''
    try {
      requireGuest()
      if (!unchanged(preview.local, epoch)) throw new Error('本机草稿已经变化，请重新读取服务器修订。')
      const saved = await deps.save(structuredClone(preview.local), preview.server.revision); validateProfile(saved)
      if (request !== version) return
      if (deps.identity().epoch !== epoch || deps.identity().status !== 'GUEST') throw new Error('身份已经变化，请重新确认服务器资料；本机草稿仍保留。')
      if (saved.revision !== preview.server.revision + 1) throw new Error('无法确认服务器保存的修订，请重新读取，不重复覆盖。')
      state.reference = { draftId: saved.profileId, revision: String(saved.revision) }; state.preview = null
      state.message = unchanged(preview.local, epoch) ? '已保存到服务器游客空间，本机草稿保留。以下为本次保存的精确引用。' :
        '服务器已保存点击确认时的草稿；当前本机资料已有新修改，请保存后重新预览上传。'
    } catch (error) { if (request === version) state.error = continuationFailure(error) }
    finally { if (request === version) state.busy = false }
  }
  async function prepareLogin() {
    if (state.busy || !state.reference) return
    const reference = { ...state.reference }; const request = ++version; const epoch = deps.identity().epoch
    state.busy = true; state.error = ''; state.receiptExpiresAt = ''
    try {
      const local = structuredClone(requireGuest())
      const receipt = await deps.prepareLogin(reference); validateLoginReceipt(receipt)
      if (request !== version) return
      if (!unchanged(local, epoch)) throw new Error('身份或本机资料已经变化，请重新准备登录接续。')
      if (Date.parse(receipt.expiresAt) <= Date.now()) throw new Error('登录接续凭据已过期，请重新准备。')
      deps.storeReceipt(receipt); state.receiptExpiresAt = receipt.expiresAt
      state.message = '登录准备完成。接续引用仅保存在当前标签页，本机草稿保留；登录后还需确认目标账号与迁移方案。'
    } catch (error) { if (request === version) state.error = continuationFailure(error) }
    finally { if (request === version) state.busy = false }
  }
  return { state, inspect, upload, prepareLogin, reset, invalidatePreview }
}

export function transferIdFromQuery(value: unknown): string | null {
  return typeof value === 'string' && /^[a-zA-Z0-9][a-zA-Z0-9_-]{0,99}$/.test(value) ? value : null
}
export function continuationTasks(value: unknown): ProfileContinuationTask[] {
  if (!Array.isArray(value)) throw new Error('账号任务列表响应无效，请重新读取。')
  return value.map(item => {
    const task = item as ProfileContinuationTask | null
    if (!task || !transferIdFromQuery(task.transferId) || typeof task.completed !== 'boolean' || !['PROFILE', 'ACCOUNT'].includes(task.origin) ||
      !(task.inspectionId === null || (typeof task.inspectionId === 'string' && task.inspectionId.length > 0 && task.inspectionId.length <= 128 && !/[\u0000-\u001f\u007f]/.test(task.inspectionId))) ||
      !(task.expiresAt === null || (typeof task.expiresAt === 'string' && Number.isFinite(Date.parse(task.expiresAt))))) throw new Error('账号任务列表响应无效，请重新读取。')
    return { transferId: task.transferId, inspectionId: task.inspectionId, expiresAt: task.expiresAt, completed: task.completed, origin: task.origin }
  })
}
export function continuationTaskStatus(task: ProfileContinuationTask, now: number): string {
  if (task.completed) return '已完成'
  return !task.inspectionId || !task.expiresAt || Date.parse(task.expiresAt) <= now ? '需重新检查' : '待确认迁移'
}
function validateReview(value: ContinuationReview, expectedId: string) {
  if (!value || value.transferId !== expectedId || typeof value.completed !== 'boolean') throw new Error('接续响应无效，请从原接续入口重新打开。')
  validateProfile(value.guest); validateProfile(value.account)
  if (value.completed) {
    validateProfile(value.result)
    if (value.result!.revision < 1) throw new Error('未取得已保存的账号修订，请重新读取。')
  }
  if (!(value.inspectionId === null || typeof value.inspectionId === 'string') ||
    !(value.expiresAt === null || (typeof value.expiresAt === 'string' && Number.isFinite(Date.parse(value.expiresAt)))) ||
    !(value.origin === undefined || ['PROFILE', 'ACCOUNT'].includes(value.origin))) throw new Error('接续预检响应无效，请重新读取。')
}
interface ResolutionDependencies {
  read: (transferId: string) => Promise<ContinuationReview>
  inspect: (transferId: string) => Promise<ContinuationReview>
  inspectAccount: (transferId: string) => Promise<Pick<ProfileTransfer, 'transferId' | 'inspectionId'>>
  claim: (receipt: string) => Promise<ContinuationReview>
  sign: (transferId: string, inspectionId: string, strategy: ContinuationStrategy) => Promise<{ resolutionToken: string }>
  applyAccount: (transferId: string, inspectionId: string, token: string) => Promise<Pick<ProfileTransfer, 'transferId' | 'transferState'>>
  applyProfile: (transferId: string, inspectionId: string, token: string) => Promise<ContinuationReview>
  clearReceipt: (receipt: string) => void
  identity: () => { authenticated: boolean; epoch: number }
  now?: () => number
}
export function createContinuationResolution(deps: ResolutionDependencies) {
  const state = shallowReactive({ busy: false, error: '', message: '', review: null as ContinuationReview | null,
    transferState: '' as string, transferId: '' })
  let version = 0
  let activeReceipt: ProfileLoginReceipt | null = null
  const now = deps.now ?? Date.now
  function reset() { version++; state.busy = false; state.error = ''; state.message = ''; state.review = null; state.transferState = ''; state.transferId = ''; activeReceipt = null }
  function current(request: number, epoch: number) { return request === version && deps.identity().authenticated && deps.identity().epoch === epoch }
  function expired() { return !state.review?.expiresAt || Date.parse(state.review.expiresAt) <= now() }
  function acceptReview(result: ContinuationReview, id: string, origin?: 'PROFILE' | 'ACCOUNT') {
    validateReview(result, id)
    if (origin && result.origin && origin !== result.origin) throw new Error('接续入口与任务来源不一致，请重新打开原入口。')
    state.review = { ...result, origin: result.origin ?? origin }; state.transferId = id
    if (result.completed) {
      state.transferState = 'COMPLETED'; state.message = `资料迁移已完成 · 账号修订 ${result.result!.revision}。本机草稿保留。`
      if (state.review.origin === 'PROFILE' && activeReceipt) {
        try { deps.clearReceipt(activeReceipt.receipt); activeReceipt = null }
        catch { state.error = '资料已迁移，但未能清理本页接续凭据；请重新读取同一任务确认，不要新建任务。' }
      }
    } else if (!result.inspectionId || expired()) state.error = '当前没有有效预检，请点击“重新检查差异”后再确认方案。'
  }
  async function load(value: unknown, origin?: 'PROFILE' | 'ACCOUNT') {
    const id = transferIdFromQuery(value); const priorReceipt = id === state.transferId ? activeReceipt : null
    reset(); activeReceipt = priorReceipt
    if (!id) { state.error = '接续任务标识无效，请从原账号接续入口打开此页。'; return }
    state.transferId = id
    if (!deps.identity().authenticated) { state.error = '请先登录目标账号后再核对接续资料。'; return }
    const request = ++version; const epoch = deps.identity().epoch; state.busy = true
    try {
      const result = await deps.read(id); validateReview(result, id)
      if (!current(request, epoch)) return
      acceptReview(result, id, origin)
    } catch (error) { if (current(request, epoch)) state.error = continuationFailure(error) }
    finally { if (request === version) state.busy = false }
  }
  async function claim(receipt: ProfileLoginReceipt) {
    if (state.busy) return
    reset()
    if (!deps.identity().authenticated) { state.error = '请先登录目标账号后再接续资料。'; return }
    try { validateLoginReceipt(receipt) } catch (error) { state.error = continuationFailure(error); return }
    if (Date.parse(receipt.expiresAt) <= now()) { state.error = '登录前的接续凭据已过期，请从本机草稿重新准备；本机资料保留。'; return }
    const request = ++version; const epoch = deps.identity().epoch; state.busy = true
    try {
      const result = await deps.claim(receipt.receipt)
      const id = transferIdFromQuery(result?.transferId)
      if (!id) throw new Error('未取得有效的资料接续任务，请重新读取。')
      if (!current(request, epoch)) return
      activeReceipt = receipt; acceptReview(result, id, 'PROFILE')
    } catch (error) { if (current(request, epoch)) state.error = continuationFailure(error) }
    finally { if (request === version) state.busy = false }
  }
  async function inspect() {
    if (state.busy || !state.review || state.review.completed || !deps.identity().authenticated) return
    const id = state.review.transferId; const origin = state.review.origin
    if (!['PROFILE', 'ACCOUNT'].includes(origin ?? '')) { state.error = '无法确认任务来源，请从正确的接续入口重新打开。'; return }
    const request = ++version; const epoch = deps.identity().epoch; state.busy = true; state.error = ''; state.message = ''
    try {
      let result: ContinuationReview
      if (origin === 'ACCOUNT') {
        const accountInspection = await deps.inspectAccount(id)
        if (!current(request, epoch)) return
        if (!accountInspection || accountInspection.transferId !== id) throw new Error('账号预检响应与当前任务不一致，请重新打开原入口。')
        result = await deps.read(id)
        validateReview(result, id)
        if (!result.completed && accountInspection.inspectionId !== result.inspectionId) throw new Error('账号与经历预检尚未一致，请从原账号接续入口重新读取。')
      } else result = await deps.inspect(id)
      if (!current(request, epoch)) return
      acceptReview(result, id, origin)
    } catch (error) { if (current(request, epoch)) state.error = continuationFailure(error) }
    finally { if (request === version) state.busy = false }
  }
  async function submit(strategy: ContinuationStrategy, confirmed: boolean) {
    const review = state.review
    if (!confirmed || !review || review.completed || state.busy || !['MERGE', 'REPLACE'].includes(strategy)) return
    if (!deps.identity().authenticated) { state.error = '登录状态已变化，请重新登录并读取任务。'; return }
    if (!['PROFILE', 'ACCOUNT'].includes(review.origin ?? '')) { state.error = '无法确认任务来源，请从正确的接续入口重新打开。'; return }
    if (!review.inspectionId || expired()) { state.error = '本次预检已经过期或尚未建立，请先重新预检。'; return }
    const request = ++version; const epoch = deps.identity().epoch; const inspectionId = review.inspectionId!
    state.busy = true; state.error = ''; state.message = ''
    try {
      const signed = await deps.sign(review.transferId, inspectionId, strategy)
      if (!current(request, epoch)) return
      if (!signed || typeof signed.resolutionToken !== 'string' || !signed.resolutionToken.trim() || signed.resolutionToken.length > 512) throw new Error('未取得有效的迁移选择凭据，请重新核对。')
      if (expired()) throw new Error('预检在提交前已经过期，请先重新预检。')
      if (review.origin === 'PROFILE') {
        const saved = await deps.applyProfile(review.transferId, inspectionId, signed.resolutionToken)
        if (!current(request, epoch)) return
        acceptReview(saved, review.transferId, 'PROFILE')
        if (!saved.completed) state.message = '资料迁移尚未确认完成，请重新读取同一任务；本机草稿保留。'
        return
      }
      const result = await deps.applyAccount(review.transferId, inspectionId, signed.resolutionToken)
      if (!current(request, epoch)) return
      if (result.transferId !== review.transferId) throw new Error('接续响应与当前任务不一致，请重新读取。')
      state.transferState = result.transferState
      if (result.transferState === 'COMPLETED') {
        const saved = await deps.read(review.transferId); validateReview(saved, review.transferId)
        if (!current(request, epoch)) return
        if (!saved.completed) throw new Error('已收到完成响应，尚未读到保存结果；请重新读取同一任务，不要新建迁移。')
        acceptReview(saved, review.transferId, 'ACCOUNT')
      } else if (result.transferState === 'RUNNING') state.message = '迁移正在处理中，尚未确认完成。请稍后重新读取同一任务。'
      else state.message = '迁移尚未完成，请返回原账号接续入口查看状态并重试同一任务；本机草稿保留。'
    } catch (error) { if (current(request, epoch)) state.error = continuationFailure(error) }
    finally { if (request === version) state.busy = false }
  }
  return { state, load, claim, inspect, submit, reset, expired }
}
