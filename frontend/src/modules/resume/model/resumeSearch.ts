import type { ResumeSummary } from '../api/types'

export function filterResumesByName(items: readonly ResumeSummary[], search: string): readonly ResumeSummary[] {
  const keyword = search.trim().toLocaleLowerCase()
  return keyword ? items.filter(item => item.name.toLocaleLowerCase().includes(keyword)) : items
}
