import { computed, nextTick, ref, shallowReactive, shallowReadonly, watch, type Ref } from 'vue'
import { loadProfile, loadCompleteness } from '@/modules/profile'
import { getTargetDetails } from '@/modules/jobs'
import { getResume, listResumes } from '@/modules/resume'
import { loadCopilotAvailability, loadCopilotReview } from '@/modules/ai-tools'
import { ApiError } from '@/shared/api/http'
import type { JourneyState } from './journey'

interface JourneySession {
  isAuthenticated: Readonly<Ref<boolean>>
  user: Readonly<Ref<{ userId: string } | null>>
  epoch: Readonly<Ref<number>>
}

type ReadState = 'idle' | 'loading' | 'ready' | 'error'

/** Loads only current-owner references. Each reader can settle or retry without waiting for its siblings. */
export function useJourneyResources(session: JourneySession, journey: Readonly<Ref<JourneyState>>) {
  const owner = computed(() => session.isAuthenticated.value ? session.user.value?.userId : undefined)

  function resource<T>(load: (id: string) => Promise<T>, id?: () => string, revision = () => '') {
    const refresh = ref(0)
    const result = shallowReactive({
      data: null as T | null,
      state: 'idle' as ReadState,
      error: null as Error | null,
      unavailable: false,
      retry() {
        if (result.state !== 'idle' && result.state !== 'loading') refresh.value++
      },
    })

    watch([owner, session.epoch, id ?? (() => ''), revision, refresh], async ([userId, epoch, resourceId, version], last, onCleanup) => {
      let active = true
      onCleanup(() => { active = false })
      // Only a manual refresh of the exact same selection can keep the previous value.
      if (userId !== last[0] || epoch !== last[1] || resourceId !== last[2] || version !== last[3]) result.data = null
      result.error = null
      result.unavailable = false
      if (!userId || (id && !resourceId)) {
        result.state = 'idle'
        return
      }
      result.state = 'loading'
      // Session and journey identity can change in the same tick. Clear old data above
      // immediately, but send the request only after both have settled.
      await nextTick()
      if (!active) return
      try {
        const value = await load(resourceId)
        if (active) {
          result.data = value
          result.state = 'ready'
        }
      } catch (cause) {
        if (!active) return
        result.error = cause instanceof Error ? cause : new Error('读取失败，请重试。')
        result.unavailable = cause instanceof ApiError && cause.code !== 'INVALID_RESPONSE' && [404, 410].includes(cause.status)
        // Never carry data forward after a denial or an unconfirmed read. The selected ID
        // remains in the journey so a temporary network failure is recoverable in place.
        result.data = null
        result.state = 'error'
      }
    }, { immediate: true, flush: 'sync' })
    return shallowReadonly(result)
  }

  const profile = resource(loadProfile)
  const completeness = resource(loadCompleteness)
  const resumes = resource(listResumes)
  const target = resource(getTargetDetails, () => journey.value.targetId)
  const resume = resource(getResume, () => journey.value.resumeId, () => journey.value.versionId)
  const conversation = resource(loadCopilotReview, () => journey.value.conversationId)
  const availability = resource(loadCopilotAvailability)
  const readers = { profile, completeness, resumes, target, resume, conversation, availability }
  function refreshAll() {
    for (const reader of Object.values(readers)) reader.retry()
  }
  return { ...readers, refreshAll }
}
