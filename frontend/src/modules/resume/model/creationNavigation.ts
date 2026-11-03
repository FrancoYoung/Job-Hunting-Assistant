import { computed } from 'vue'
import type { Router } from 'vue-router'

export function resumeCreationNavigation(router: Router) {
  const creating = computed(() => router.currentRoute.value.query.new === '1')
  const open = () => router.push({ path: '/resumes', query: { ...router.currentRoute.value.query, new: '1' } })
  const close = () => router.push('/resumes')
  return { creating, open, close }
}
