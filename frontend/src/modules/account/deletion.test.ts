import { ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { useDeletion, validDeletionJob } from './deletion'
import type { AdminUser, CurrentUser, DeletionJob, DeletionPreview, DeletionStep, SessionStatus } from './api/types'

const userId = '33333333-3333-4333-8333-333333333333'
const jobId = '44444444-4444-4444-8444-444444444444'
const student: AdminUser = { userId, username: 'student_demo', role: 'STUDENT', status: 'ACTIVE', createdAt: '2026-10-01T10:00:00Z', rowVersion: 3 }
function preview(ready = true): DeletionPreview { return { user: student, expectedVersion: 3, canDelete: ready, blockReason: ready ? null : 'DEPENDENCY_NOT_READY',
  dependencies: ['profile', 'jobs', 'resume', 'aitools'].map((module) => ({ module: module as DeletionPreview['dependencies'][number]['module'], ready })),
  impactCategories: ['ACCOUNT_CREDENTIALS', 'PROFILE_DATA_AND_UPLOADS'], existingJobId: null } }
function job(change: Partial<DeletionJob> = {}): DeletionJob { return { jobId, targetUserId: userId, state: 'PENDING', accountStatus: 'DELETING',
  steps: ['profile', 'jobs', 'resume', 'aitools'].flatMap((module) => ['PREPARE', 'CLEANUP'].map((phase) => ({ module, phase,
    state: 'PENDING', attemptCount: 0, errorCode: null, retryAllowed: false, nextRetryAt: null } as DeletionStep))),
  retryAllowed: false, createdAt: '2026-10-14T10:00:00Z', completedAt: null, errorCode: null, ...change } }
function setup() {
  const status = ref<SessionStatus>('AUTHENTICATED')
  const user = ref<CurrentUser | null>({ userId: 'admin-demo', username: 'admin_demo', role: 'ADMIN' })
  const epoch = ref(1)
  const client = { preview: vi.fn().mockResolvedValue(preview()), create: vi.fn().mockResolvedValue(job()),
    list: vi.fn().mockResolvedValue({ items: [], page: 1, size: 20, total: 0 }), get: vi.fn().mockResolvedValue(job()), retry: vi.fn() }
  const state = useDeletion({ status, user, epoch }, client)
  return { state, client, status, user, epoch }
}

describe('account deletion state', () => {
  it('blocks deletion when any data owner is not ready even after username confirmation', async () => {
    const { state, client } = setup()
    try {
      client.preview.mockResolvedValue(preview(false))
      await state.openPreview(userId)
      state.confirmationUsername.value = student.username
      expect(state.canSubmit.value).toBe(false)
      await state.confirmDeletion()
      expect(client.create).not.toHaveBeenCalled()
      expect(state.preview.value?.user.status).toBe('ACTIVE')
    } finally { state.dispose() }
  })

  it('requires exact username confirmation and uses the preview version without optimistic deletion', async () => {
    const { state, client } = setup()
    let finish!: (job: DeletionJob) => void
    try {
      await state.openPreview(userId)
      state.confirmationUsername.value = 'another_user'
      await state.confirmDeletion()
      expect(client.create).not.toHaveBeenCalled()
      state.confirmationUsername.value = student.username
      client.create.mockImplementation(() => new Promise<DeletionJob>((resolve) => { finish = resolve }))
      const operation = state.confirmDeletion()
      expect(state.createdJob.value).toBeNull()
      expect(state.preview.value?.user.status).toBe('ACTIVE')
      expect(client.create).toHaveBeenCalledWith(userId, { confirmationUsername: student.username, expectedVersion: 3 })
      finish(job())
      await operation
      expect(state.createdJob.value?.state).toBe('PENDING')
      expect(state.createdJob.value?.completedAt).toBeNull()
      expect(state.previewUserId.value).toBeNull()
    } finally { state.dispose() }
  })

  it('requires a fresh preview after failed admission and never automatically repeats deletion', async () => {
    const { state, client } = setup()
    try {
      await state.openPreview(userId)
      state.confirmationUsername.value = student.username
      client.create.mockRejectedValue(new ApiError(503, 'DEPENDENCY_NOT_READY', 'Not ready'))
      await state.confirmDeletion()
      expect(state.createdJob.value).toBeNull()
      expect(state.previewStale.value).toBe(true)
      expect(state.preview.value?.user.status).toBe('ACTIVE')
      expect(state.previewError.value).toContain('删除尚未完成')
      await state.confirmDeletion()
      expect(client.create).toHaveBeenCalledTimes(1)
    } finally { state.dispose() }
  })

  it('does not accept a completed label if cleanup steps or final account state are incomplete', () => {
    expect(validDeletionJob(job({ state: 'COMPLETED', completedAt: '2026-10-14T11:00:00Z' }))).toBe(false)
    const completed = job({ state: 'COMPLETED', accountStatus: 'DELETED', completedAt: '2026-10-14T11:00:00Z' })
    completed.steps = completed.steps.map((step) => ({ ...step, state: 'COMPLETED' }))
    expect(validDeletionJob(completed)).toBe(true)
  })

  it('queries a real paginated task list and preserves a blocked state', async () => {
    const { state, client } = setup()
    try {
      const blocked = job({ state: 'BLOCKED_DEPENDENCY', errorCode: 'PROVIDER_NOT_READY' })
      client.list.mockResolvedValue({ items: [blocked], page: 2, size: 20, total: 21 })
      await state.loadList(2)
      expect(client.list).toHaveBeenCalledWith(2, 20)
      expect(state.jobs.value[0].state).toBe('BLOCKED_DEPENDENCY')
      expect(state.total.value).toBe(21)
    } finally { state.dispose() }
  })

  it('keeps a failed task readable and retries only when the user requests it', async () => {
    const { state, client, status } = setup()
    try {
      const failed = job({ state: 'RETRY_REQUIRED', retryAllowed: true })
      client.get.mockResolvedValue(failed)
      await state.loadJob(jobId)
      expect(client.retry).not.toHaveBeenCalled()
      client.retry.mockRejectedValue(new ApiError(503, 'DEPENDENCY_NOT_READY', 'Not ready'))
      await state.retryJob()
      expect(client.retry).toHaveBeenCalledWith(jobId)
      expect(state.job.value?.state).toBe('RETRY_REQUIRED')
      expect(state.jobError.value).toContain('删除尚未完成')
      expect(status.value).toBe('AUTHENTICATED')
    } finally { state.dispose() }
  })

  it('clears account-private previews and ignores delayed task data after an identity change', async () => {
    const { state, client, epoch } = setup()
    let finish!: (job: DeletionJob) => void
    try {
      await state.openPreview(userId)
      client.get.mockImplementation(() => new Promise<DeletionJob>((resolve) => { finish = resolve }))
      const pending = state.loadJob(jobId)
      epoch.value += 1
      expect(state.preview.value).toBeNull()
      finish(job())
      await pending
      expect(state.job.value).toBeNull()
    } finally { state.dispose() }
  })
})
