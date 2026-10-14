import { ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { useContinuation, validFlowIntent } from './continuation'
import type { CurrentUser, FlowIntent, ProfileTransfer, SessionStatus } from './api/types'

const intentId = '11111111-1111-4111-8111-111111111111'
const transferId = '22222222-2222-4222-8222-222222222222'
function intent(change: Partial<FlowIntent> = {}): FlowIntent {
  return { intentId, routeName: 'ResumeEditorPage', action: 'GENERATE_RESUME', draftId: 'draft-demo', draftRevision: '版本:甲',
    targetId: 'target-demo', targetRevision: 'revision:2', intentState: 'WAITING_LOGIN', transferId: null, transferState: null,
    targetState: 'PENDING', contextVersion: 1, expiresAt: '2030-01-01T10:00:00Z', targetDisplayName: '示例岗位', profileId: null, profileRevision: null, readyRoute: null, ...change }
}
function transfer(change: Partial<ProfileTransfer> = {}): ProfileTransfer {
  return { transferId, transferState: 'PENDING', inspectionState: null, inspectionId: null, inspectionExpiresAt: null, conflictSummary: null,
    allowedActions: [], profileId: null, profileRevision: null, retryAllowed: false, attemptCount: 0, errorCode: null, ...change }
}
function setup() {
  const status = ref<SessionStatus>('AUTHENTICATED')
  const user = ref<CurrentUser | null>({ userId: 'student-demo', username: 'student_demo', role: 'STUDENT' })
  const epoch = ref(1)
  const client = { capabilities: vi.fn().mockResolvedValue({ profileReady: false, targetReady: false, ready: false }),
    getIntent: vi.fn().mockResolvedValue(intent()), claim: vi.fn(), getTransfer: vi.fn().mockResolvedValue(transfer()),
    inspect: vi.fn(), apply: vi.fn(), retry: vi.fn(), target: vi.fn() }
  const state = useContinuation({ status, user, epoch }, client)
  return { state, client, status, user, epoch }
}

describe('continuation state', () => {
  it('shows readiness without creating or querying an invented intent when none is supplied', async () => {
    const { state, client } = setup()
    try {
      await state.load(undefined)
      expect(state.capabilities.value?.ready).toBe(false)
      expect(state.intent.value).toBeNull()
      expect(client.capabilities).toHaveBeenCalledTimes(1)
      expect(client.getIntent).not.toHaveBeenCalled()
      expect(client.claim).not.toHaveBeenCalled()
      expect(client.apply).not.toHaveBeenCalled()
    } finally { state.dispose() }
  })

  it('rejects arrays and non-UUID entry values before querying private data', async () => {
    const { state, client } = setup()
    try {
      for (const invalid of [[intentId], 'https://evil.example', `${intentId}\n`, 'guest-identity']) {
        await state.load(invalid)
        expect(state.problemCode.value).toBe('INVALID_INTENT')
      }
      expect(client.getIntent).not.toHaveBeenCalled()
    } finally { state.dispose() }
  })

  it('only claims when requested and reads the stable transfer returned by the server', async () => {
    const { state, client } = setup()
    try {
      await state.load(intentId)
      expect(state.canClaim.value).toBe(true)
      expect(client.claim).not.toHaveBeenCalled()
      client.claim.mockResolvedValue(intent({ intentState: 'WAITING_PROFILE', transferId, transferState: 'PENDING' }))
      await state.claim()
      expect(client.claim).toHaveBeenCalledWith(intentId)
      expect(client.getTransfer).toHaveBeenCalledWith(transferId)
      expect(state.transfer.value?.transferId).toBe(transferId)
      expect(client.apply).not.toHaveBeenCalled()
    } finally { state.dispose() }
  })

  it('keeps successful login and displays a conflict without manufacturing a merge choice', async () => {
    const { state, client, status } = setup()
    try {
      client.getIntent.mockResolvedValue(intent({ intentState: 'WAITING_PROFILE', transferId, transferState: 'PENDING' }))
      await state.load(intentId)
      const conflict = transfer({ transferState: 'NEEDS_RESOLUTION', inspectionState: 'CONFLICT', inspectionId: 'inspection-demo',
        conflictSummary: { affectedSections: ['education', 'projects'], itemCount: 2 }, allowedActions: ['OPEN_PROFILE_RESOLUTION', 'DEFER'] })
      client.inspect.mockRejectedValue(new ApiError(409, 'TRANSFER_CONFLICT', 'Conflict', conflict))
      await state.inspect()
      expect(status.value).toBe('AUTHENTICATED')
      expect(state.transfer.value?.conflictSummary?.itemCount).toBe(2)
      expect(state.canApply.value).toBe(false)
      expect(state.readyLocation.value).toBeNull()
      await state.apply()
      expect(client.apply).not.toHaveBeenCalled()
    } finally { state.dispose() }
  })

  it('keeps the intent and login when a provider is missing and does not call later steps', async () => {
    const { state, client, status } = setup()
    try {
      await state.load(intentId)
      client.claim.mockRejectedValue(new ApiError(503, 'DEPENDENCY_NOT_READY', 'Not ready'))
      await state.claim()
      expect(state.error.value).toContain('仍然已登录')
      expect(status.value).toBe('AUTHENTICATED')
      expect(state.intent.value?.intentState).toBe('WAITING_LOGIN')
      expect(client.inspect).not.toHaveBeenCalled()
      expect(client.target).not.toHaveBeenCalled()
    } finally { state.dispose() }
  })

  it('permits navigation only after both saved profile and target are confirmed ready', async () => {
    const { state, client } = setup()
    try {
      client.getIntent.mockResolvedValue(intent({ intentState: 'WAITING_TARGET', transferId, transferState: 'COMPLETED' }))
      client.getTransfer.mockResolvedValue(transfer({ transferState: 'COMPLETED', profileId: 'profile-demo', profileRevision: '版本:乙' }))
      await state.load(intentId)
      expect(state.readyLocation.value).toBeNull()
      expect(client.target).not.toHaveBeenCalled()
      client.target.mockResolvedValue(intent({ intentState: 'READY', transferId, transferState: 'COMPLETED', targetState: 'READY',
        readyRoute: { name: 'ResumeEditorPage', query: { intentId } } }))
      await state.continueTarget()
      expect(client.target).toHaveBeenCalledWith(intentId, 1)
      expect(state.readyLocation.value).toEqual({ name: 'ResumeEditorPage', query: { intentId } })
      expect(client.apply).not.toHaveBeenCalled()
      expect(validFlowIntent(intent({ intentState: 'READY', transferId, transferState: 'RUNNING', targetState: 'READY',
        readyRoute: { name: 'ResumeEditorPage', query: { intentId } } }))).toBe(false)
    } finally { state.dispose() }
  })

  it('keeps a completed profile when the target needs a new selection', async () => {
    const { state, client } = setup()
    try {
      client.getIntent.mockResolvedValue(intent({ intentState: 'WAITING_TARGET', transferId, transferState: 'COMPLETED', targetState: 'NEEDS_TARGET_SELECTION' }))
      client.getTransfer.mockResolvedValue(transfer({ transferState: 'COMPLETED', profileId: 'profile-demo', profileRevision: 'rev-opaque' }))
      await state.load(intentId)
      expect(state.transfer.value?.transferState).toBe('COMPLETED')
      expect(state.canContinueTarget.value).toBe(false)
      expect(state.readyLocation.value).toBeNull()
      await state.continueTarget()
      expect(client.target).not.toHaveBeenCalled()
    } finally { state.dispose() }
  })

  it('discards an old private response after logout or an account change', async () => {
    const { state, client, epoch } = setup()
    let finish!: (intent: FlowIntent) => void
    try {
      client.getIntent.mockImplementation(() => new Promise<FlowIntent>((resolve) => { finish = resolve }))
      const pending = state.load(intentId)
      epoch.value += 1
      finish(intent())
      await pending
      expect(state.intent.value).toBeNull()
      expect(state.transfer.value).toBeNull()
    } finally { state.dispose() }
  })
})
