import type { MissingField } from '@/modules/profile'

export function journeyProfileEditLink(field: MissingField['field'], targetId = '') {
  const path = field === 'preferences' ? '/profile/preferences' : '/profile'
  return targetId ? { path, query: { targetId } } : { path }
}
