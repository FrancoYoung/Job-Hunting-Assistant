import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { applyPreview, parseText } from './text-import'
import { emptyProfile, newExperience } from './profile'
import type { Basics, ExperienceModule } from '../api/types'
import { candidateFromUnassigned, duplicateOf, mergeCandidates, splitCandidate } from './import-review'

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

describe('multi-entry import review', () => {
  it('keeps unidentified text visible instead of silently dropping it', () => {
    const preview = parseText('这段文字没有分类\n课程项目\n选课系统\n负责页面。')
    expect(preview.unassigned).toEqual([{ startLine: 1, endLine: 1, text: '这段文字没有分类' }])
    const entry = candidateFromUnassigned(preview.unassigned![0]!, 'PDF_IMPORT', 'pdf-1')
    expect(entry.module).toBe('CUSTOM'); expect(entry.confirmed).toBe(false)
    expect(entry.source).toEqual({ origin: 'PDF_IMPORT', excerpt: '这段文字没有分类', importId: 'pdf-1' })
  })
  it('extracts explicit month ranges including December and keeps missing dates blank', () => {
    const result = parseText('项目经历\n选课系统 2025.09-2025.12\n负责页面。\n图书平台\n负责检索。')
    expect(result.experiences).toHaveLength(2)
    expect(result.experiences[0]).toMatchObject({ title: '选课系统', startDate: '2025-09', endDate: '2025-12' })
    expect(result.experiences[1]).toMatchObject({ startDate: '', endDate: '' })
  })
  it('keeps numbered responsibility bullets in their project', () => {
    const result = parseText('项目经历\n选课系统\n1. 需求分析\n2. 数据库设计\n3. 编写测试')
    expect(result.experiences).toHaveLength(1)
    expect(result.experiences[0]!.originalText).toContain('3. 编写测试')
  })
  it('splits and merges edited bodies without changing the source or mutating the original', () => {
    const entry = parseText('项目经历\n选课系统\n负责页面。\n另一项实践\n负责接口。').experiences[0]!
    const original = structuredClone(entry)
    const parts = splitCandidate(entry, 2)
    expect(parts).toHaveLength(2); expect(parts[1]!.factId).not.toBe(parts[0]!.factId)
    expect(parts.every(e => e.source.excerpt === original.source.excerpt && !e.confirmed)).toBe(true)
    const merged = mergeCandidates(parts[0]!, parts[1]!)
    expect(merged.originalText).toContain('另一项实践'); expect(merged.source.excerpt).toBe(original.source.excerpt)
    expect(entry).toEqual(original)
    expect(() => splitCandidate(entry, 0)).toThrow(); expect(() => splitCandidate(entry, 99)).toThrow()
    expect(() => mergeCandidates(entry, { ...entry, module: 'EDUCATION' })).toThrow()
  })
  it('deduplicates whitespace variations on repeated import and warns on changed content', () => {
    const preview = parseText('项目经历\n选课系统\n负责页面。'), original = preview.experiences[0]!
    const draft = applyPreview(emptyProfile(), preview)
    preview.experiences[0] = { ...original, factId: crypto.randomUUID(), originalText: '选课系统\n\n负责页面。 ' }
    expect(duplicateOf(preview.experiences[0]!, draft.experiences)?.kind).toBe('exact')
    expect(applyPreview(draft, preview).experiences).toHaveLength(1)
    expect(duplicateOf({ ...original, originalText: '负责页面和测试。' }, draft.experiences)?.kind).toBe('possible')
  })
  it('does not copy the first experience dates or organization into the second after splitting', () => {
    const entries = parseText('项目经历\n选课系统 2025.01–2025.06\n负责页面。\n图书平台 2025.09–2025.12\n负责检索。').experiences
    const merged = mergeCandidates({ ...entries[0]!, organization: '第一项目单位' }, entries[1]!)
    const parts = splitCandidate(merged, 3)
    expect(parts[0]).toMatchObject({ startDate: '2025-01', endDate: '2025-06', organization: '第一项目单位' })
    expect(parts[1]).toMatchObject({ title: '图书平台', startDate: '2025-09', endDate: '2025-12', organization: '' })
    const undated = splitCandidate({ ...merged, originalText: '选课系统\n负责页面。\n另一项实践\n负责接口。' }, 2)
    expect(undated[1]).toMatchObject({ startDate: '', endDate: '', organization: '' })
  })
  it('imports only edited selected candidates and preserves their source evidence', () => {
    const preview = parseText('项目经历\n选课系统\n负责页面。\n图书平台\n负责检索。')
    const entry = preview.experiences[1]!, source = entry.source.excerpt
    entry.title = '图书检索平台'; entry.originalText += '\n补充已核实的职责。'
    const result = applyPreview(emptyProfile(), preview, { basics: [], factIds: [entry.factId] }, true)
    expect(result.experiences).toHaveLength(1)
    expect(result.experiences[0]).toMatchObject({ title: '图书检索平台', confirmed: true, source: { excerpt: source } })
  })
})
