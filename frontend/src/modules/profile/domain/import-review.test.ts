import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { applyPreview, parseText } from './text-import'
import { emptyProfile, newExperience } from './profile'
import type { Basics, ExperienceModule } from '../api/types'

const cases = JSON.parse(readFileSync(new URL('../../../../../docs/modules/profile/text-import-cases.json', import.meta.url), 'utf8')) as {
  name: string; text: string; basics: Basics; modules: ExperienceModule[]; originals: string[]; warnings: number
}[]
describe('frontend/backend shared conservative import corpus', () => {
  it.each(cases)('$name', sample => {
    const preview = parseText(sample.text)
    expect(preview.basics).toEqual(sample.basics)
    expect(preview.experiences.map(v => v.module)).toEqual(sample.modules)
    expect(preview.experiences.map(v => v.originalText)).toEqual(sample.originals)
    expect(preview.experiences.every(v => !v.confirmed && v.source.excerpt === v.originalText)).toBe(true)
    expect(preview.warnings).toHaveLength(sample.warnings)
  })
})
describe('selective review import', () => {
  const text = '姓名：虚构同学\n邮箱：student@example.invalid\n教育背景\n示例大学\n课程项目\n选课系统\n负责前端页面。'
  it('imports only checked fields and experiences, always as unconfirmed candidates', () => {
    const draft = emptyProfile(); const preview = parseText(text)
    const next = applyPreview(draft, preview, { basics: ['email'], factIds: [preview.experiences[1]!.factId] })
    expect(next.basics.name).toBe(''); expect(next.basics.email).toBe('student@example.invalid'); expect(next.basics.confirmed).toBe(false)
    expect(next.experiences).toHaveLength(1); expect(next.experiences[0]!.module).toBe('PROJECT'); expect(next.experiences[0]!.confirmed).toBe(false)
    expect(draft).toEqual(emptyProfileWithId(draft.profileId))
  })
  it('remaps collided candidate IDs and keeps distinct dates rather than losing facts', () => {
    const draft = emptyProfile(); const preview = parseText(text)
    const entry = { ...preview.experiences[1]!, startDate: '2025-01', confirmed: true }
    draft.experiences = [entry]
    const next = applyPreview(draft, preview, { basics: [], factIds: [entry.factId] })
    expect(next.experiences).toHaveLength(2)
    expect(new Set(next.experiences.map(e => e.factId)).size).toBe(2)
    expect(next.experiences[0]!.confirmed).toBe(true); expect(next.experiences[1]!.confirmed).toBe(false)
  })
  it('only explicitly reviewed selected experiences become confirmed; basics and other entries stay pending', () => {
    const preview = parseText(text)
    const next = applyPreview(emptyProfile(), preview, { basics: ['name'], factIds: [preview.experiences[1]!.factId] }, true)
    expect(next.experiences).toHaveLength(1)
    expect(next.experiences[0]!.confirmed).toBe(true)
    expect(next.basics.confirmed).toBe(false)
    expect(preview.experiences.every(entry => !entry.confirmed)).toBe(true)
  })
  it('explicit confirmation also confirms a previously imported identical entry without duplication', () => {
    const preview = parseText(text), draft = applyPreview(emptyProfile(), preview)
    const selectedId = preview.experiences[1]!.factId
    const next = applyPreview(draft, preview, { basics: [], factIds: [selectedId] }, true)
    expect(next.experiences).toHaveLength(draft.experiences.length)
    expect(next.experiences.find(entry => entry.factId === selectedId)?.confirmed).toBe(true)
    expect(next.experiences.filter(entry => entry.factId !== selectedId).every(entry => !entry.confirmed)).toBe(true)
    expect(draft.experiences.every(entry => !entry.confirmed)).toBe(true)
  })
  it('rejects overflowing imports atomically', () => {
    const draft = emptyProfile()
    draft.experiences = Array.from({ length: 200 }, () => ({ ...newExperience('PROJECT'), title: '虚构项目' }))
    const before = structuredClone(draft)
    expect(() => applyPreview(draft, parseText(text))).toThrow()
    expect(draft).toEqual(before)
  })
})
function emptyProfileWithId(id: string) { return { ...emptyProfile(), profileId: id } }
