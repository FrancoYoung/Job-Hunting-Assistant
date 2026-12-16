import { computed, onMounted, ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import * as api from '../api/business'
import { matchingBlocker, recommendationBlocker } from './availability'

export function useJobsAvailability() {
  const session = useAccountSession()
  const capabilities = ref<api.Capabilities | null>(null)
  const profileStatus = ref<api.ProfileStatus | null>(null)
  const checking = ref(true), availabilityError = ref('')
  const signedIn = computed(() => session.isAuthenticated.value)
  const isAdmin = computed(() => signedIn.value && session.user.value?.role === 'ADMIN')
  const matchingMessage = computed(() => matchingBlocker(signedIn.value, profileStatus.value, capabilities.value?.aiConfigured === true))
  const canMatch = computed(() => !checking.value && !availabilityError.value && !matchingMessage.value)
  const recommendationMessage = computed(() => recommendationBlocker(signedIn.value, profileStatus.value))
  const canRecommend = computed(() => !checking.value && !recommendationMessage.value)
  let generation = 0
  async function refreshAvailability() {
    const current = ++generation
    checking.value = true; availabilityError.value = ''; profileStatus.value = null; capabilities.value = null
    const results = await Promise.allSettled([api.capabilities(), api.profileReadiness()])
    if (current !== generation) return
    if (results[0].status === 'fulfilled') capabilities.value = results[0].value
    if (results[1].status === 'fulfilled') profileStatus.value = results[1].value.status
    if (results.some(result => result.status === 'rejected')) availabilityError.value = '功能状态检查失败，请刷新后重试。'
    checking.value = false
  }
  onMounted(() => { void refreshAvailability() })
  watch(session.epoch, () => { void refreshAvailability() })
  return { capabilities, profileStatus, checking, availabilityError, signedIn, isAdmin, matchingMessage, canMatch, recommendationMessage, canRecommend, refreshAvailability }
}
