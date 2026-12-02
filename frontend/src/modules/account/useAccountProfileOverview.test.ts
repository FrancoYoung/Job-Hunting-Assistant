import { effectScope, ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { loadCompleteness, loadProfile, type ProfileDocument } from '@/modules/profile'
import { useAccountProfileOverview } from './useAccountProfileOverview'

vi.mock('@/modules/profile', () => ({ loadProfile: vi.fn(), loadCompleteness: vi.fn() }))

function documentFor(id: string): ProfileDocument {
  return {
    profileId: id, revision: 1, basics: { name: id, phone: '', email: '', city: '', confirmed: false },
    experiences: [], migrationKeys: [],
    preferences: { directions: [], cities: [], jobType: null, availableFrom: null, internshipMonths: null, confirmed: false },
  }
}

describe('personal account profile overview', () => {
  it('clears identity-bound data immediately and ignores an earlier response after switching accounts', async () => {
    vi.resetAllMocks()
    const owner = ref<string | null>(null)
    let finish!: (value: ProfileDocument) => void
    vi.mocked(loadProfile).mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
      .mockResolvedValueOnce(documentFor('second'))
    vi.mocked(loadCompleteness).mockResolvedValue({ complete: true, missing: [] })
    const scope = effectScope()
    const model = scope.run(() => useAccountProfileOverview(owner))!
    try {
      expect(loadProfile).not.toHaveBeenCalled()
      owner.value = 'first'
      owner.value = 'second'
      expect(model.profile.value).toBeNull()
      await Promise.resolve()
      finish(documentFor('first'))
      await Promise.resolve()
      expect(model.profile.value?.profileId).toBe('second')
      owner.value = null
      expect(model.state.value).toBe('idle')
      expect(model.profile.value).toBeNull()
      expect(model.completeness.value).toBeNull()
    } finally { scope.stop() }
  })

  it('can show account records while a failed completeness check is retried', async () => {
    vi.resetAllMocks()
    vi.mocked(loadProfile).mockResolvedValue(documentFor('one'))
    vi.mocked(loadCompleteness).mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ complete: false, missing: [{ field: 'contact', message: '核对联系方式' }] })
    const scope = effectScope()
    const model = scope.run(() => useAccountProfileOverview(() => 'one'))!
    try {
      await Promise.resolve()
      expect(model.profile.value?.basics.name).toBe('one')
      expect(model.state.value).toBe('ready')
      expect(model.completenessState.value).toBe('error')
      expect(model.completeness.value).toBeNull()
      model.retry()
      expect(model.profile.value?.basics.name).toBe('one')
      expect(loadProfile).toHaveBeenCalledTimes(1)
      await Promise.resolve()
      expect(model.completenessState.value).toBe('ready')
      expect(model.completeness.value?.missing[0]?.field).toBe('contact')
    } finally { scope.stop() }
  })
})
