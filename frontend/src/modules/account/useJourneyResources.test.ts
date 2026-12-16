import { computed, effectScope, nextTick, ref, type EffectScope } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { loadCompleteness, loadProfile, type ProfileCheck, type ProfileDocument } from '@/modules/profile'
import { getTargetDetails, type JobTargetDetails } from '@/modules/jobs'
import { getResume, listResumes } from '@/modules/resume'
import { loadCopilotAvailability, loadCopilotReview } from '@/modules/ai-tools'
import { ApiError } from '@/shared/api/http'
import { readJourney } from './journey'
import { useJourneyResources } from './useJourneyResources'

vi.mock('@/modules/profile', () => ({ loadCompleteness: vi.fn(), loadProfile: vi.fn() }))
vi.mock('@/modules/jobs', () => ({ getTargetDetails: vi.fn() }))
vi.mock('@/modules/resume', () => ({ getResume: vi.fn(), listResumes: vi.fn() }))
vi.mock('@/modules/ai-tools', () => ({ loadCopilotAvailability: vi.fn(), loadCopilotReview: vi.fn() }))

const missingContact: ProfileCheck = { complete: false, missing: [{ field: 'contact', message: '核对联系方式' }] }
const complete: ProfileCheck = { complete: true, missing: [] }
const document: ProfileDocument = {
  profileId: 'profile-a', revision: 1, basics: { name: '学生', phone: '', email: '', city: '', confirmed: true },
  experiences: [], migrationKeys: [], preferences: { directions: [], cities: [], jobType: null, availableFrom: null,
    internshipMonths: null, confirmed: false },
}
const details = (id: string): JobTargetDetails => ({
  target: { targetId: id, title: id, revision: '1', sourceType: 'CATALOG', coreRequirements: [], bonusRequirements: [] },
  company: '招聘单位', responsibilities: '', rawJd: '', sourceUrl: '', retrievedAt: null,
})
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>(finish => { resolve = finish })
  return { promise, resolve }
}

let scope: EffectScope
beforeEach(() => {
  vi.resetAllMocks()
  scope = effectScope()
  vi.mocked(loadProfile).mockResolvedValue(document)
  vi.mocked(loadCompleteness).mockResolvedValue(missingContact)
  vi.mocked(listResumes).mockResolvedValue([])
  vi.mocked(getTargetDetails).mockImplementation(async id => details(id))
  vi.mocked(loadCopilotAvailability).mockResolvedValue({ configured: true, model: 'fixture', mode: '', csrfHeader: '', csrfToken: '' })
})
afterEach(() => scope.stop())

function fixture() {
  const user = ref<{ userId: string } | null>({ userId: 'student-one' })
  const epoch = ref(1)
  const journey = ref(readJourney({ targetId: 'target-one' }))
  const session = { user, isAuthenticated: computed(() => user.value !== null), epoch }
  const sections = scope.run(() => useJourneyResources(session, journey))!
  return { sections, user, journey, epoch }
}
async function settleReads() {
  await nextTick()
  await Promise.resolve()
}

describe('journey section reads', () => {
  it('makes saved experiences and server self-check available while AI is still loading', async () => {
    const slow = deferred<Awaited<ReturnType<typeof loadCopilotAvailability>>>()
    vi.mocked(loadCopilotAvailability).mockReturnValueOnce(slow.promise)
    const { sections } = fixture()
    await settleReads()
    expect(sections.profile.data).toEqual(document)
    expect(sections.completeness.data).toEqual(missingContact)
    expect(sections.target.state).toBe('ready')
    expect(sections.resumes.state).toBe('ready')
    expect(sections.availability.state).toBe('loading')
    expect(sections.resume.state).toBe('idle')
    expect(getResume).not.toHaveBeenCalled()
    expect(loadCopilotReview).not.toHaveBeenCalled()
    slow.resolve({ configured: false, model: '', mode: '', csrfHeader: '', csrfToken: '' })
    await settleReads()
    expect(sections.availability.data?.configured).toBe(false)
  })

  it('retries only the unavailable completeness check without losing readable profile or job data', async () => {
    vi.mocked(loadCompleteness).mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR', '断网')).mockResolvedValueOnce(complete)
    const { sections } = fixture()
    await settleReads()
    expect(sections.completeness.state).toBe('error')
    expect(sections.profile.state).toBe('ready')
    sections.completeness.retry()
    sections.completeness.retry()
    await settleReads()
    expect(loadCompleteness).toHaveBeenCalledTimes(2)
    expect(loadProfile).toHaveBeenCalledTimes(1)
    expect(getTargetDetails).toHaveBeenCalledTimes(1)
    expect(listResumes).toHaveBeenCalledTimes(1)
    expect(loadCopilotAvailability).toHaveBeenCalledTimes(1)
    expect(sections.completeness.data).toEqual(complete)
  })

  it.each([
    [0, 'NETWORK_ERROR', false], [403, 'FORBIDDEN', false], [503, 'SERVICE_UNAVAILABLE', false],
    [404, 'INVALID_RESPONSE', false], [404, 'JOBS_NOT_FOUND', true], [410, 'GONE', true],
  ] as const)('distinguishes target resolution failures: %s %s', async (status, code, unavailable) => {
    vi.mocked(getTargetDetails).mockRejectedValueOnce(new ApiError(status, code, '读取岗位失败'))
    const { sections, journey } = fixture()
    await settleReads()
    expect(sections.target.state).toBe('error')
    expect(sections.target.unavailable).toBe(unavailable)
    expect(journey.value.targetId).toBe('target-one')
    sections.target.retry()
    await settleReads()
    expect(sections.target.data?.target.targetId).toBe('target-one')
    expect(sections.target.unavailable).toBe(false)
    expect(loadProfile).toHaveBeenCalledTimes(1)
  })

  it('ignores a superseded target without restarting other reads', async () => {
    const old = deferred<JobTargetDetails>()
    vi.mocked(getTargetDetails).mockReturnValueOnce(old.promise)
    const { sections, journey } = fixture()
    await settleReads()
    journey.value.targetId = 'target-two'
    await settleReads()
    old.resolve(details('target-one'))
    await settleReads()
    expect(sections.target.data?.target.targetId).toBe('target-two')
    expect(loadCompleteness).toHaveBeenCalledTimes(1)
    expect(loadCopilotAvailability).toHaveBeenCalledTimes(1)
  })

  it('clears private sections immediately and ignores an old account response when identity changes', async () => {
    const old = deferred<ProfileDocument>()
    vi.mocked(loadProfile).mockReturnValueOnce(old.promise).mockResolvedValueOnce({ ...document, profileId: 'profile-b' })
    const { sections, user, epoch, journey } = fixture()
    await settleReads()
    user.value = null
    epoch.value++
    expect(sections.target.data).toBeNull()
    expect(sections.completeness.state).toBe('idle')
    journey.value = readJourney(null)
    user.value = { userId: 'student-two' }
    await settleReads()
    old.resolve(document)
    await settleReads()
    expect(sections.profile.data?.profileId).toBe('profile-b')
    expect(sections.target.state).toBe('idle')
    expect(getTargetDetails).toHaveBeenCalledTimes(1)
  })
})
