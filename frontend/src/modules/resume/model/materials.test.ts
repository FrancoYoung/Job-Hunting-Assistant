import { describe, expect, it } from 'vitest'
import type { MaterialRequirement } from '@/modules/jobs'
import type { Experience } from '@/modules/profile'
import { materialCoverage, planMaterials, sectionBody } from './materials'

function fact(factId: string, module: Experience['module'] = 'PROJECT'): Experience {
  return { factId, module, customModule: '', title: factId, organization: '', startDate: '', endDate: '',
    originalText: '已确认原文', confirmed: true, mastery: 'UNSPECIFIED', source: { origin: 'MANUAL', excerpt: '' } }
}
function req(label: string, factIds: string[], group: MaterialRequirement['group'] = 'CORE', weight = 1) {
  return { label, factIds, group, weight }
}
describe('面向岗位的简历选材', () => {
  it('从同一条原文取出服务端核对过的正文，兼容没有偏移量的材料', () => {
    const entry = { ...fact('web'), originalText: '课程项目\n实现筛选' }
    expect(sectionBody({ bodyOffsets: { web: 5 } }, entry)).toBe('实现筛选')
    expect(sectionBody(null, entry)).toBe(entry.originalText)
    expect(sectionBody({ bodyOffsets: { web: 9000 } }, entry)).toBe(entry.originalText)
  })
  it('相同的经历库按岗位返回不同正文，先保留教育，区分核心要求与加分项', () => {
    const facts = [fact('test'), fact('db'), fact('web'), fact('school', 'EDUCATION'), fact('other')]
    const web = planMaterials(facts, [req('SQL', ['db'], 'BONUS', 100), req('JavaScript', ['web'])])
    const test = planMaterials(facts, [req('接口测试', ['test'])])
    expect(web.suggested).toEqual(['school', 'web', 'db'])
    expect(test.suggested).toEqual(['school', 'test'])
    expect(test.general).toEqual(['test', 'db', 'web', 'school', 'other'])
    expect(web.links.get('web')?.map(item => item.label)).toEqual(['JavaScript'])
  })
  it('考虑完整经历库，优先提供实践材料和新增依据，避免重复堆叠相同技能', () => {
    const early = Array.from({ length: 22 }, (_, i) => fact('skill' + i, 'SKILL'))
    const facts = [...early, fact('web'), fact('design'), fact('test')]
    const plan = planMaterials(facts, [
      req('Vue', [...early.map(item => item.factId), 'web']), req('HTML', ['design', 'web']), req('用例设计', ['test']),
    ])
    expect(plan.suggested).toEqual(['web', 'test'])
    expect(plan.general).toHaveLength(20)
    expect(planMaterials([early[0], fact('web')], [req('Vue', ['skill0', 'web'])]).suggested).toEqual(['web'])
  })
  it('无证据时不声称定向选材，问答补充保留为手选项', () => {
    const qa = { ...fact('qa', 'CUSTOM'), customModule: '对话补充' }
    const plan = planMaterials([fact('school', 'EDUCATION'), qa], [req('Python', ['qa', 'missing'])])
    expect(plan.suggested).toEqual([])
    expect(plan.general).toEqual(['school'])
    expect(plan.links.get('qa')).toHaveLength(1)
  })
  it('重新统计手动选择后的关联项，不把加分项混入核心要求', () => {
    const items = [req('Vue', ['a', 'b']), req('SQL', ['b']), req('可视化', ['a'], 'BONUS')]
    expect(materialCoverage(items, ['a'])).toEqual({ total: 2, referenced: 1, missing: [items[1]] })
    expect(materialCoverage(items, ['b'])).toEqual({ total: 2, referenced: 2, missing: [] })
  })
  it('自动选择遵守总字数和条数上限，超长时仍可纳入后面的短经历', () => {
    const long = Array.from({ length: 5 }, (_, i) => ({ ...fact('project' + i), originalText: '字'.repeat(6000) }))
    const facts = [...long, fact('short')]
    const plan = planMaterials(facts, facts.map(f => req(f.title, [f.factId])))
    expect(plan.suggested).toEqual(['project0', 'project1', 'project2', 'project3', 'short'])
    expect(plan.general).toEqual(plan.suggested)
    const imported = long.map(f => ({ ...f, sectionContent: f.originalText.slice(10) }))
    expect(planMaterials(imported, []).general).toHaveLength(5)
  })
})
