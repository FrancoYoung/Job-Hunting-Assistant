import { ref, shallowRef, toValue, watch, type MaybeRefOrGetter } from 'vue'
import { loadCompleteness, loadProfile, type MissingField } from '@/modules/profile'

type AccountOwner = MaybeRefOrGetter<string | null | undefined>
type ReadState = 'idle' | 'loading' | 'ready' | 'error'

export function accountProfileEditLink(field: MissingField['field']) {
  if (field === 'preferences') return { path: '/profile/preferences' }
  const section = field === 'education' ? 'EDUCATION' : field === 'experience' ? 'PROJECT' : field
  return { path: '/profile', query: { section } }
}

export function useAccountProfileOverview(owner: AccountOwner) {
  function read<T>(request: () => Promise<T>) {
    const revision = ref(0)
    const value = shallowRef<T | null>(null)
    const state = ref<ReadState>('idle')
    watch([() => toValue(owner), revision], ([id], _, onCleanup) => {
      let active = true
      onCleanup(() => { active = false })
      value.value = null
      state.value = id ? 'loading' : 'idle'
      if (!id) return
      void request().then(result => {
        if (!active) return
        value.value = result
        state.value = 'ready'
      }, () => {
        if (active) state.value = 'error'
      })
    }, { immediate: true, flush: 'sync' })
    function retryIfFailed() {
      if (state.value === 'error') revision.value++
    }
    return { value, state, retryIfFailed }
  }

  const document = read(loadProfile)
  const check = read(loadCompleteness)
  function retry() {
    document.retryIfFailed()
    check.retryIfFailed()
  }
  return { profile: document.value, state: document.state, completeness: check.value, completenessState: check.state, retry }
}
