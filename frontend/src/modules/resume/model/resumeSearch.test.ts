import { describe, expect, it } from 'vitest'
import type { ResumeSummary } from '../api/types'
import { filterResumesByName } from './resumeSearch'

const items: ResumeSummary[] = [
  { id: 'one', name: '我的前端求职简历', currentVersionId: 'v1', revision: 1, storageMode: 'MYSQL', updatedAt: '2026-11-03T01:00:00Z' },
  { id: 'two', name: 'Java Backend', currentVersionId: 'v2', revision: 1, storageMode: 'MYSQL', updatedAt: '2026-11-02T01:00:00Z' },
]
describe('resume name search', () => {
  it('matches Chinese substrings and case-insensitive names while trimming surrounding spaces', () => {
    expect(filterResumesByName(items, '前端').map(item => item.id)).toEqual(['one'])
    expect(filterResumesByName(items, '  JAVA  ').map(item => item.id)).toEqual(['two'])
  })
  it('restores the whole list for empty searches without changing the original collection', () => {
    expect(filterResumesByName(items, '   ')).toBe(items)
    expect(filterResumesByName(items, '不存在')).toEqual([])
    expect(items).toHaveLength(2)
    expect(filterResumesByName([], '前端')).toEqual([])
  })
})
