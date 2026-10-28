import { describe, expect, it } from 'vitest'
import { checkProfile, emptyProfile, newExperience, validateProfile } from './profile'
import { guestStorageKey, readGuest, saveGuest, type GuestStorage } from './guest-storage'
import { applyPreview, parseText } from './text-import'

function memoryStorage(): GuestStorage {
  const values = new Map<string, string>()
  return { getItem: key => values.get(key) ?? null, setItem: (key, value) => { values.set(key, value) }, removeItem: key => { values.delete(key) } }
}
function complete() {
  const doc = emptyProfile()
  doc.basics = { name: '虚构同学', phone: '', email: 'student@example.invalid', city: '', confirmed: true }
  doc.preferences = { directions: ['前端开发'], cities: [], jobType: null, availableFrom: null, internshipMonths: null, confirmed: true }
  doc.experiences = [
    { ...newExperience('EDUCATION'), title: '示例大学 软件工程本科', confirmed: true },
    { ...newExperience('PROJECT'), title: '课程选课系统', originalText: '负责前端页面，未注明技术栈。', confirmed: true },
  ]
  return doc
}
describe('profile completeness and validation', () => {
  it('accepts a course project with no internship or research', () => { expect(checkProfile(complete()).complete).toBe(true) })
  it('locates missing categories and ignores unconfirmed entries', () => {
    expect(checkProfile(emptyProfile()).missing.map(v => v.field)).toEqual(['basics', 'contact', 'education', 'preferences', 'experience'])
    const doc = complete(); doc.experiences.forEach(e => { e.confirmed = false })
    expect(checkProfile(doc).missing.map(v => v.field)).toEqual(['education', 'experience'])
  })
  it('preserves optional nulls and unknown skill mastery', () => {
    const doc = complete(); doc.experiences.push({ ...newExperience('SKILL'), title: '前端', confirmed: true })
    validateProfile(doc)
    expect(doc.preferences.jobType).toBeNull(); expect(doc.preferences.internshipMonths).toBeNull()
    expect(doc.experiences.at(-1)?.mastery).toBe('UNSPECIFIED')
  })
  it('rejects duplicate IDs and invalid dates rather than losing data', () => {
    const doc = complete(); doc.experiences[1]!.factId = doc.experiences[0]!.factId
    expect(() => validateProfile(doc)).toThrow()
    const other = complete(); other.preferences.availableFrom = '2026-02-30'
    expect(() => validateProfile(other)).toThrow('到岗日期')
  })
  it('rejects incomplete or hostile storage structures', () => {
    expect(() => validateProfile({ basics: null })).toThrow()
    const doc = complete(); (doc.experiences[0] as unknown as { module: string }).module = 'toString'
    expect(() => validateProfile(doc)).toThrow()
  })
  it('preserves PDF source references while validating imported backup data', () => {
    const doc = complete()
    doc.experiences[0]!.source = { origin: 'PDF_IMPORT', excerpt: '虚构课程项目', importId: 'fictional-original' }
    validateProfile(doc)
    const saved = saveGuest(memoryStorage(), doc)
    expect(saved.experiences[0]!.source.importId).toBe('fictional-original')
    doc.experiences[0]!.source.importId = 'x'.repeat(101)
    expect(() => validateProfile(doc)).toThrow()
  })
  it('rejects a custom section without a name or reversed month dates', () => {
    const doc = complete(); doc.experiences[0]!.module = 'CUSTOM'
    expect(() => validateProfile(doc)).toThrow('自定义')
    const other = complete(); other.experiences[0]!.startDate = '2026-10'; other.experiences[0]!.endDate = '2026-01'
    expect(() => validateProfile(other)).toThrow('结束时间')
  })
})
describe('guest persistence', () => {
  it('restores saved entries and stable identifiers after reload', () => {
    const storage = memoryStorage(); const doc = complete(); const saved = saveGuest(storage, doc)
    expect(readGuest(storage)).toEqual(saved); expect(saved.revision).toBe(1)
    expect(readGuest(storage).experiences[0]?.factId).toBe(doc.experiences[0]?.factId)
  })
  it('rejects stale saves from another tab', () => {
    const storage = memoryStorage(); const first = saveGuest(storage, complete()); const old = structuredClone(first)
    saveGuest(storage, first)
    expect(() => saveGuest(storage, old)).toThrow('其他页面')
    expect(readGuest(storage).revision).toBe(2)
  })
  it('does not overwrite corrupt drafts', () => {
    const storage = memoryStorage(); storage.setItem(guestStorageKey, '{broken')
    expect(() => readGuest(storage)).toThrow('旧数据已保留')
    expect(() => saveGuest(storage, complete())).toThrow()
    expect(storage.getItem(guestStorageKey)).toBe('{broken')
  })
  it('storage failures keep the caller draft and revision intact', () => {
    const storage = memoryStorage(); storage.setItem = () => { throw new Error('quota') }
    const doc = complete()
    expect(() => saveGuest(storage, doc)).toThrow('保存失败')
    expect(doc.revision).toBe(0)
  })
  it('a deleted draft cannot be recreated by a stale page', () => {
    const storage = memoryStorage(); const saved = saveGuest(storage, complete()); storage.removeItem(guestStorageKey)
    expect(() => saveGuest(storage, saved)).toThrow('清除')
  })
})
describe('conservative text candidate import', () => {
  const sample = '姓名：虚构同学\n邮箱：student@example.invalid\n教育背景\n示例大学 软件工程本科\n课程项目\n课程选课系统\n负责前端页面。'
  it('extracts only explicit content and leaves candidates unconfirmed', () => {
    const result = parseText(sample)
    expect(result.basics.phone).toBe(''); expect(result.experiences).toHaveLength(2)
    expect(result.experiences.every(e => !e.confirmed)).toBe(true)
    const project = result.experiences[1]!
    expect(project.originalText).toBe('课程选课系统\n负责前端页面。')
    expect(project.originalText).not.toMatch(/Vue|React|JavaScript/)
    expect(project.source.excerpt).toBe(project.originalText)
  })
  it('keeps current confirmed fields and de-duplicates repeated import', () => {
    const doc = complete(); const preview = parseText(sample); preview.basics.name = '另一个名字'
    const once = applyPreview(doc, preview); const twice = applyPreview(once, preview)
    expect(once.basics.name).toBe('虚构同学'); expect(once.basics.confirmed).toBe(true)
    expect(twice.experiences).toHaveLength(once.experiences.length)
    expect(doc.experiences).toHaveLength(2)
  })
  it('a malformed import never changes an existing draft', () => {
    const doc = complete(); const before = structuredClone(doc)
    expect(() => parseText('a'.repeat(30001))).toThrow()
    expect(doc).toEqual(before)
    expect(parseText('仅描述负责前端').experiences).toHaveLength(0)
  })
  it('filling a missing basic field requires renewed confirmation', () => {
    const doc = complete(); doc.basics.email = ''
    const result = applyPreview(doc, parseText(sample))
    expect(result.basics.email).toBe('student@example.invalid'); expect(result.basics.confirmed).toBe(false)
  })
})
