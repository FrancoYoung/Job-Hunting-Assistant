import { describe, expect, it } from 'vitest'
import { changedSections, templates } from './templates'
describe('candidate confirmation selection', () => {
  const old = { sectionId: 's1', title: '课程项目', content: '负责开发', factIds: ['f1'] }
  it('normalizes legacy fields without selecting unchanged entries', () => {
    expect(changedSections([old], [{ ...old, kind: 'CUSTOM', organization: '', startDate: '', endDate: '' }])).toEqual([])
  })
  it('includes added experiences and metadata edits in review', () => {
    expect(changedSections([old], [{ ...old, organization: '课程组' }, { ...old, sectionId: 's2', factIds: ['f2'] }]).map(s => s.sectionId)).toEqual(['s1', 's2'])
  })
  it('offers eleven distinct stable template IDs', () => { expect(new Set(templates.map(t => t.id)).size).toBe(11) })
})
