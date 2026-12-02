import type { Basics, ImportPreview, ProfileDocument } from '../api/types'
import { validateProfile } from './profile'
import { splitResumeSections } from './resume-sections'
import { identicalExperience } from './import-review'

/** Local fallback shares the backend's conservative section/entry rules. */
export function parseText(text: string): ImportPreview {
  if (!text.trim() || text.length > 30000) throw new Error('请输入不超过 30000 字的简历文字。')
  const lines = text.replace(/\r\n?/g, '\n').split('\n')
  const warnings = ['所有候选均未确认；原文未明确的信息保持空白，请核对后保存。']
  const { experiences, unassigned } = splitResumeSections(lines)
  if (!experiences.length) warnings.push('未识别到独立的经历标题，请在经历库手工录入；原资料未被修改。')
  return {
    basics: {
      name: labelled(lines, /^(?:姓名)[ \t\u3000]*[：:](.*)$/, '姓名', 100, v => !/[：:]/.test(v), warnings),
      phone: labelled(lines, /^(?:手机|电话|联系电话)[ \t\u3000]*[：:](.*)$/, '联系电话', 100, v => /^[+\d() -]{5,100}$/.test(v), warnings),
      email: labelled(lines, /^(?:邮箱|电子邮箱|Email)[ \t\u3000]*[：:](.*)$/, '邮箱', 200, v => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v), warnings),
      city: labelled(lines, /^(?:所在城市|现居城市)[ \t\u3000]*[：:](.*)$/, '所在城市', 100, () => true, warnings), confirmed: false,
    }, experiences, unassigned, method: 'RULES', warnings,
  }
}
function labelled(lines: string[], pattern: RegExp, label: string, max: number, valid: (value: string) => boolean, warnings: string[]) {
  const found = new Set<string>(); let invalid = false
  for (const line of lines) {
    const match = line.trim().match(pattern)
    if (!match) continue
    const value = match[1]!.trim()
    if (!value) continue // Never consume the following line as the value of an empty label.
    if (value.length > max || !valid(value)) invalid = true
    else found.add(value)
  }
  if (invalid || found.size > 1) { warnings.push(`${label}存在多种内容或格式无效，已留空，请手工核对。`); return '' }
  return [...found][0] ?? ''
}

export interface ImportSelection { basics: (keyof Omit<Basics, 'confirmed'>)[]; factIds: string[] }
export function selectAll(preview: ImportPreview): ImportSelection {
  return { basics: ['name', 'phone', 'email', 'city'], factIds: preview.experiences.map(e => e.factId) }
}
export function applyPreview(draft: ProfileDocument, preview: ImportPreview, selection = selectAll(preview), confirmSelected = false): ProfileDocument {
  const next = structuredClone(draft)
  // Fill blank basic fields only. Existing confirmed content always requires a separate edit.
  for (const key of ['name', 'phone', 'email', 'city'] as const) {
    if (selection.basics.includes(key) && !next.basics[key].trim() && preview.basics[key]) { next.basics[key] = preview.basics[key]; next.basics.confirmed = false }
  }
  for (const candidate of preview.experiences) {
    if (!selection.factIds.includes(candidate.factId)) continue
    const existing = next.experiences.find(e => identicalExperience(e, candidate))
    if (!existing) {
      const factId = next.experiences.some(e => e.factId === candidate.factId) ? crypto.randomUUID() : candidate.factId
      next.experiences.push({ ...structuredClone(candidate), factId, confirmed: confirmSelected && !!candidate.originalText.trim() })
    } else if (confirmSelected && candidate.originalText.trim()) existing.confirmed = true
  }
  validateProfile(next) // Validate before returning; the caller's current draft remains intact on failure.
  return next
}
