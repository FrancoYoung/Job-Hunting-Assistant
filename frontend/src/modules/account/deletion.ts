import { computed, getCurrentScope, onScopeDispose, readonly, ref, watch } from 'vue'
import { ApiError } from '@/shared/api/http'
import * as api from './api/client'
import type { AdminUser, DeletionJob, DeletionPreview } from './api/types'
import type { AccessSession } from './routeAccessPolicy'
import { useAccountSession } from './session'
import { isOpaqueReference, isWorkflowId } from './workflowReferences'

const modules = ['profile', 'jobs', 'resume', 'aitools']
const jobStates = ['PENDING', 'PREPARING', 'CLEANING', 'FINALIZING', 'RETRY_REQUIRED', 'BLOCKED_DEPENDENCY', 'COMPLETED']
const stepStates = ['PENDING', 'RUNNING', 'IN_PROGRESS', 'COMPLETED', 'RETRY_REQUIRED', 'BLOCKED_DEPENDENCY']
const validTime = (value: unknown) => typeof value === 'string' && Number.isFinite(Date.parse(value))
const validNullableTime = (value: unknown) => value === null || validTime(value)

function validUser(value: unknown): value is AdminUser {
  if (!value || typeof value !== 'object') return false
  const row = value as AdminUser
  return isOpaqueReference(row.userId) && typeof row.username === 'string' && ['STUDENT', 'ADMIN'].includes(row.role) &&
    ['ACTIVE', 'DISABLED', 'DELETING', 'DELETED'].includes(row.status) && validTime(row.createdAt) && Number.isSafeInteger(row.rowVersion) && row.rowVersion >= 1
}

export function validDeletionPreview(value: unknown): value is DeletionPreview {
  if (!value || typeof value !== 'object') return false
  const preview = value as DeletionPreview
  return validUser(preview.user) && Number.isSafeInteger(preview.expectedVersion) && preview.expectedVersion >= 1 &&
    typeof preview.canDelete === 'boolean' && (preview.blockReason === null || ['DEPENDENCY_NOT_READY', 'ACCOUNT_STATE_CONFLICT'].includes(preview.blockReason)) &&
    Array.isArray(preview.dependencies) && preview.dependencies.every((dependency) => dependency &&
      [...modules, 'account'].includes(dependency.module) && typeof dependency.ready === 'boolean') &&
    Array.isArray(preview.impactCategories) && preview.impactCategories.every((category) => typeof category === 'string') &&
    (preview.existingJobId === undefined || preview.existingJobId === null || isWorkflowId(preview.existingJobId))
}

export function validDeletionJob(value: unknown): value is DeletionJob {
  if (!value || typeof value !== 'object') return false
  const job = value as DeletionJob
  if (!isWorkflowId(job.jobId) || !isOpaqueReference(job.targetUserId) || !jobStates.includes(job.state) ||
    !['ACTIVE', 'DISABLED', 'DELETING', 'DELETED'].includes(job.accountStatus) || typeof job.retryAllowed !== 'boolean' ||
    !validTime(job.createdAt) || !validNullableTime(job.completedAt) || !(job.errorCode === null || isOpaqueReference(job.errorCode)) ||
    !Array.isArray(job.steps) || job.steps.length !== 8 ||
    !job.steps.every((step) => step && modules.includes(step.module) && ['PREPARE', 'CLEANUP'].includes(step.phase) &&
      stepStates.includes(step.state) && Number.isSafeInteger(step.attemptCount) && step.attemptCount >= 0 &&
      (step.errorCode === null || isOpaqueReference(step.errorCode)) && typeof step.retryAllowed === 'boolean' && validNullableTime(step.nextRetryAt)) ||
    new Set(job.steps.map((step) => `${step.module}:${step.phase}`)).size !== 8) return false
  return job.state !== 'COMPLETED' || (job.accountStatus === 'DELETED' && job.completedAt !== null && job.steps.every((step) => step.state === 'COMPLETED'))
}

function failureMessage(cause: unknown): string {
  if (!(cause instanceof ApiError)) return '请求未完成，请重试。'
  if (cause.code === 'DEPENDENCY_NOT_READY') return '数据清理能力尚未全部接入，删除尚未完成。请查看任务或重新获取预览。'
  if (cause.code === 'REVISION_CONFLICT' || cause.code === 'ACCOUNT_STATE_CONFLICT') return '账号状态已变化，请重新获取删除预览后确认。'
  if (cause.status === 403) return '当前账号无权执行这个管理操作。'
  if (cause.status === 404) return '账号或删除任务不存在，或当前账号无权查看。'
  if (cause.status === 501) return '账号删除服务当前不可用，请确认后端持久化存储已启用。'
  return cause.message
}

interface DeletionClient {
  preview: typeof api.getDeletionPreview
  create: typeof api.createDeletionJob
  list: typeof api.getDeletionJobs
  get: typeof api.getDeletionJob
  retry: typeof api.retryDeletionJob
}
const defaultClient: DeletionClient = { preview: api.getDeletionPreview, create: api.createDeletionJob,
  list: api.getDeletionJobs, get: api.getDeletionJob, retry: api.retryDeletionJob }

export function useDeletion(session: Pick<AccessSession, 'status' | 'user' | 'epoch'> = useAccountSession(), client: DeletionClient = defaultClient) {
  const previewUserId = ref<string | null>(null)
  const preview = ref<DeletionPreview | null>(null)
  const previewLoading = ref(false)
  const previewError = ref('')
  const previewStale = ref(false)
  const confirmationUsername = ref('')
  const submitting = ref(false)
  const createdJob = ref<DeletionJob | null>(null)
  const jobs = ref<DeletionJob[]>([])
  const listLoading = ref(false)
  const listError = ref('')
  const page = ref(1)
  const size = ref(20)
  const total = ref(0)
  const job = ref<DeletionJob | null>(null)
  const jobBusy = ref<string | null>(null)
  const jobError = ref('')
  const isAdmin = computed(() => session.status.value === 'AUTHENTICATED' && session.user.value?.role === 'ADMIN')
  const canSubmit = computed(() => isAdmin.value && !previewLoading.value && !submitting.value && !previewStale.value &&
    preview.value?.canDelete === true && preview.value.blockReason === null && !preview.value.existingJobId &&
    preview.value.user.role === 'STUDENT' && preview.value.user.userId !== session.user.value?.userId &&
    ['ACTIVE', 'DISABLED'].includes(preview.value.user.status) && preview.value.dependencies.every((dependency) => dependency.ready) &&
    modules.every((module) => preview.value?.dependencies.some((dependency) => dependency.module === module && dependency.ready)) &&
    confirmationUsername.value === preview.value.user.username)
  const pageCount = computed(() => Math.max(1, Math.ceil(total.value / size.value)))
  let previewVersion = 0, listVersion = 0, jobVersion = 0

  function clear(): void {
    previewVersion += 1; listVersion += 1; jobVersion += 1
    previewUserId.value = null; preview.value = null; previewLoading.value = false; previewError.value = ''; previewStale.value = false
    confirmationUsername.value = ''; submitting.value = false; createdJob.value = null
    jobs.value = []; listLoading.value = false; listError.value = ''; page.value = 1; total.value = 0
    job.value = null; jobBusy.value = null; jobError.value = ''
  }
  const stop = watch([session.epoch, isAdmin], clear, { flush: 'sync' })
  if (getCurrentScope()) onScopeDispose(() => { stop(); clear() })

  function closePreview(): void {
    if (submitting.value) return
    previewVersion += 1; previewUserId.value = null; preview.value = null; previewLoading.value = false
    previewError.value = ''; previewStale.value = false; confirmationUsername.value = ''
  }

  async function openPreview(userId: string): Promise<void> {
    if (!isAdmin.value || submitting.value || !isOpaqueReference(userId)) return
    const version = ++previewVersion, requestEpoch = session.epoch.value
    previewUserId.value = userId; preview.value = null; previewLoading.value = true; previewError.value = ''
    previewStale.value = false; confirmationUsername.value = ''; createdJob.value = null
    try {
      const result = await client.preview(userId)
      if (version !== previewVersion || requestEpoch !== session.epoch.value || !isAdmin.value) return
      if (!validDeletionPreview(result) || result.user.userId !== userId) throw new ApiError(200, 'INVALID_RESPONSE', '删除预览响应不符合约定，请重新查询。')
      preview.value = result
    } catch (cause) { if (version === previewVersion && requestEpoch === session.epoch.value && isAdmin.value) previewError.value = failureMessage(cause) }
    finally { if (version === previewVersion) previewLoading.value = false }
  }

  async function confirmDeletion(): Promise<void> {
    if (!canSubmit.value || !preview.value) return
    const snapshot = preview.value, requestEpoch = session.epoch.value, version = previewVersion
    submitting.value = true; previewError.value = ''
    try {
      const result = await client.create(snapshot.user.userId, { confirmationUsername: confirmationUsername.value, expectedVersion: snapshot.expectedVersion })
      if (version !== previewVersion || requestEpoch !== session.epoch.value || !isAdmin.value) return
      if (!validDeletionJob(result) || result.targetUserId !== snapshot.user.userId) throw new ApiError(200, 'INVALID_RESPONSE', '无法确认删除任务是否受理，请查询账号状态。')
      createdJob.value = result
      previewUserId.value = null; preview.value = null; confirmationUsername.value = ''
    } catch (cause) {
      if (version === previewVersion && requestEpoch === session.epoch.value && isAdmin.value) {
        previewError.value = failureMessage(cause)
        // Re-read a concrete preview before another admission attempt; never replay the write.
        previewStale.value = true
      }
    } finally { if (version === previewVersion) submitting.value = false }
  }

  async function loadList(nextPage = 1): Promise<void> {
    if (!isAdmin.value) { clear(); listError.value = '只有管理员可以查看删除任务。'; return }
    if (!Number.isSafeInteger(nextPage) || nextPage < 1) return
    const version = ++listVersion, requestEpoch = session.epoch.value
    listLoading.value = true; listError.value = ''; jobs.value = []; total.value = 0
    try {
      const result = await client.list(nextPage, size.value)
      if (version !== listVersion || requestEpoch !== session.epoch.value || !isAdmin.value) return
      if (!result || !Array.isArray(result.items) || !result.items.every(validDeletionJob) || result.page !== nextPage || result.size !== size.value ||
        !Number.isSafeInteger(result.total) || result.total < 0) throw new ApiError(200, 'INVALID_RESPONSE', '删除任务列表响应不符合约定。')
      jobs.value = result.items; page.value = result.page; total.value = result.total
      if (nextPage > Math.max(1, Math.ceil(result.total / size.value))) await loadList(Math.max(1, Math.ceil(result.total / size.value)))
    } catch (cause) { if (version === listVersion && requestEpoch === session.epoch.value && isAdmin.value) listError.value = failureMessage(cause) }
    finally { if (version === listVersion) listLoading.value = false }
  }

  async function loadJob(jobId: unknown): Promise<void> {
    const version = ++jobVersion, requestEpoch = session.epoch.value
    job.value = null; jobError.value = ''
    if (!isAdmin.value) { jobError.value = '只有管理员可以查看删除任务。'; return }
    if (!isWorkflowId(jobId)) { jobError.value = '删除任务标识无效。'; return }
    jobBusy.value = 'LOAD'
    try {
      const result = await client.get(jobId)
      if (version !== jobVersion || requestEpoch !== session.epoch.value || !isAdmin.value) return
      if (!validDeletionJob(result) || result.jobId !== jobId) throw new ApiError(200, 'INVALID_RESPONSE', '删除任务响应不符合约定。')
      job.value = result
    } catch (cause) { if (version === jobVersion && requestEpoch === session.epoch.value && isAdmin.value) jobError.value = failureMessage(cause) }
    finally { if (version === jobVersion) jobBusy.value = null }
  }

  async function retryJob(): Promise<void> {
    if (!isAdmin.value || !job.value?.retryAllowed || jobBusy.value || job.value.state === 'COMPLETED') return
    const jobId = job.value.jobId, version = ++jobVersion, requestEpoch = session.epoch.value
    jobBusy.value = 'RETRY'; jobError.value = ''
    try {
      const result = await client.retry(jobId)
      if (version !== jobVersion || requestEpoch !== session.epoch.value || !isAdmin.value) return
      if (!validDeletionJob(result) || result.jobId !== jobId) throw new ApiError(200, 'INVALID_RESPONSE', '无法确认删除重试结果，请刷新任务。')
      job.value = result
    } catch (cause) { if (version === jobVersion && requestEpoch === session.epoch.value && isAdmin.value) jobError.value = failureMessage(cause) }
    finally { if (version === jobVersion) jobBusy.value = null }
  }

  return { previewUserId: readonly(previewUserId), preview: readonly(preview), previewLoading: readonly(previewLoading),
    previewError: readonly(previewError), previewStale: readonly(previewStale), confirmationUsername, submitting: readonly(submitting),
    createdJob: readonly(createdJob), jobs: readonly(jobs), listLoading: readonly(listLoading), listError: readonly(listError),
    page: readonly(page), pageCount, total: readonly(total), job: readonly(job), jobBusy: readonly(jobBusy), jobError: readonly(jobError),
    isAdmin, canSubmit, closePreview, openPreview, confirmDeletion, loadList, loadJob, retryJob, dispose: () => { stop(); clear() } }
}
