import type { ResumeDocumentV1 } from '../api/contracts-v1'
export type Mutable<T> = T extends readonly (infer U)[] ? Mutable<U>[] : T extends object ? { -readonly [K in keyof T]: Mutable<T[K]> } : T
export type EditableDocument = Mutable<ResumeDocumentV1>
export type EditableSection = EditableDocument['sections'][number]
export type EditableEntry = EditableSection['entries'][number]
export const cloneDocument = (value: ResumeDocumentV1): EditableDocument => JSON.parse(JSON.stringify(value))
export const fingerprint = (value: ResumeDocumentV1) => JSON.stringify(value)
export function blankEntry(): EditableEntry {
  return { entryId: crypto.randomUUID(), title: '', subtitle: null, period: null, bullets: [{ text: '', factIds: [], verification: 'MANUAL_UNVERIFIED' }] }
}
export function blankSection(): EditableSection {
  return { sectionId: crypto.randomUUID(), title: '', entries: [blankEntry()] }
}
export function blankDocument(): EditableDocument {
  return { schemaVersion: 'resume.v1', language: 'zh-CN', header: { name: '', headline: '', contacts: [] }, sections: [blankSection()],
    layout: { templateId: 'classic-cn-a4-v1', fontSizePt: 10.5, marginMm: 16, lineHeight: 1.15, sectionGapPt: 6 }, photo: null }
}
export function move<T>(items: T[], index: number, offset: number): void {
  const target = index + offset
  if (index < 0 || target < 0 || index >= items.length || target >= items.length) return
  const [item] = items.splice(index, 1)
  items.splice(target, 0, item)
}
export function normalizeDocument(value: ResumeDocumentV1): EditableDocument {
  const document = cloneDocument(value)
  document.header.contacts.forEach(contact => { if (contact.url === '') contact.url = null })
  document.sections.forEach(section => section.entries.forEach(entry => {
    if (entry.subtitle === '') entry.subtitle = null
    if (entry.period === '') entry.period = null
  }))
  return document
}
export function documentIssue(value: ResumeDocumentV1): string | null {
  if (!value.header.name.trim()) return '请填写姓名。'
  if (!value.header.headline.trim()) return '请填写个人定位，例如专业与求职方向。'
  if (!value.sections.length) return '至少保留一个内容模块。'
  for (const contact of value.header.contacts) if (!contact.label.trim() || !contact.value.trim()) return '请补全联系方式的名称和内容，或删除该项。'
  for (const section of value.sections) {
    if (!section.title.trim()) return '请填写每个模块的标题。'
    if (!section.entries.length) return `“${section.title}”至少需要一个条目。`
    for (const entry of section.entries) {
      if (!entry.title.trim()) return `请填写“${section.title}”中的条目名称。`
      if (!entry.bullets.length || entry.bullets.some(bullet => !bullet.text.trim())) return `请补全“${entry.title}”的描述，或删除空描述。`
    }
  }
  const bounds = [[value.layout.fontSizePt, 10.5, 11.5], [value.layout.marginMm, 16, 20], [value.layout.lineHeight, 1.12, 1.22], [value.layout.sectionGapPt, 6, 10]]
  if (bounds.some(([number, min, max]) => !Number.isFinite(number) || number < min || number > max)) return '请在标示的范围内填写字号、页边距、行距和模块间距。'
  return null
}
