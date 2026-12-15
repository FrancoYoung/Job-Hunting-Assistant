import { expect, it } from 'vitest'
import { newExperience } from './profile'
import { suggestions } from './diagnosis'

it('gives actionable hints without changing facts', () => {
  const entry = { ...newExperience('PROJECT'), confirmed: true, startDate: '2026-01', originalText: '参与团队项目' }
  expect(suggestions(entry)).toHaveLength(2)
  expect(entry.originalText).toBe('参与团队项目')
  expect(suggestions({ ...entry, originalText: '独立设计并交付查询页面' })).toEqual([])
  expect(suggestions({ ...entry, module: 'SKILL' })).toEqual([])
  expect(suggestions({ ...entry, module: 'SKILL', confirmed: false })).toHaveLength(1)
})
