import { describe, expect, it } from 'vitest'
import { newExperience } from './profile'
import { filterExperiences, usableExperience } from './library'

describe('经历卡片检索与可用状态', () => {
  const project = { ...newExperience('PROJECT'), title: '交易平台', organization: '示例大学', originalText: 'Vue 页面与接口联调', confirmed: true }
  const pending = { ...newExperience('INTERNSHIP'), title: '开发实习', originalText: '页面维护', confirmed: false }
  const unknownSkill = { ...newExperience('SKILL'), title: 'Python', originalText: '尚未掌握', confirmed: true, mastery: 'NOT_MASTERED' as const }
  it('确认过但明确不会的技能不会被计入可用于简历，空描述也不能', () => {
    expect(usableExperience(unknownSkill)).toBe(false)
    expect(usableExperience({ ...project, originalText: ' ' })).toBe(false)
    expect(usableExperience({ ...project, originalText: '文'.repeat(6001) })).toBe(false)
    expect(filterExperiences([project, pending, unknownSkill], '', 'ALL', 'READY')).toEqual([project])
  })
  it('同时按学校、内容、类别与核对状态定位经历，不修改源数据', () => {
    const entries = [project, pending, unknownSkill]
    expect(filterExperiences(entries, ' Vue ', 'PROJECT', 'READY')).toEqual([project])
    expect(filterExperiences(entries, '示例大学', 'ALL', 'ALL')).toEqual([project])
    expect(filterExperiences(entries, '', 'ALL', 'PENDING')).toEqual([pending])
    expect(filterExperiences(entries, '交易', 'INTERNSHIP', 'ALL')).toEqual([])
    expect(entries).toHaveLength(3)
  })
})
