import type { Basics, ExperienceModule, ImportPreview, ProfileDocument } from '../api/types'
import { newExperience, validateProfile } from './profile'

const headings: Record<string, ExperienceModule> = {
  教育经历: 'EDUCATION', 教育背景: 'EDUCATION', 项目经历: 'PROJECT', 课程项目: 'PROJECT', 实习经历: 'INTERNSHIP', 科研经历: 'RESEARCH',
  竞赛经历: 'COMPETITION', 校园经历: 'CAMPUS', 专业技能: 'SKILL', 技能: 'SKILL', 荣誉奖励: 'HONOR', 证书: 'CERTIFICATE', 语言能力: 'LANGUAGE', 自我评价: 'SELF_EVALUATION',
}
/** Exact headings and labelled fields only. Do not infer technology or accomplishments. */
export function parseText(text: string): ImportPreview {
  if (!text.trim() || text.length > 30000) throw new Error('请输入不超过 30000 字的简历文字。')
  const lines = text.replace(/\r\n?/g, '\n').split('\n')
  const warnings = ['所有候选均未确认；原文未明确的信息保持空白，请核对后保存。']
  const experiences: ImportPreview['experiences'] = []
  let active: ExperienceModule | undefined
  let section: string[] = []
  const append = () => {
    const original = section.join('\n').trim()
    if (!active || !original) return
    if (original.length > 10000) throw new Error('单个经历段落超过 10000 字，请分段录入。')
    experiences.push({ ...newExperience(active), title: (original.split('\n')[0] ?? '').slice(0, 200), originalText: original, source: { origin: 'TEXT_IMPORT', excerpt: original } })
  }
  for (const line of lines) {
    const key = line.trim().replace(/[：:]$/, '')
    const module = Object.hasOwn(headings, key) ? headings[key] : undefined
    if (module) { append(); active = module; section = [] }
    else if (active) section.push(line)
  }
  append()
  if (!experiences.length) warnings.push('未识别到独立的经历标题，请在经历库手工录入；原资料未被修改。')
  return {
    basics: {
      name: labelled(lines, /^(?:姓名)[ \t\u3000]*[：:](.*)$/, '姓名', 100, v => !/[：:]/.test(v), warnings),
      phone: labelled(lines, /^(?:手机|电话|联系电话)[ \t\u3000]*[：:](.*)$/, '联系电话', 100, v => /^[+\d() -]{5,100}$/.test(v), warnings),
      email: labelled(lines, /^(?:邮箱|电子邮箱|Email)[ \t\u3000]*[：:](.*)$/, '邮箱', 200, v => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v), warnings),
      city: labelled(lines, /^(?:所在城市|现居城市)[ \t\u3000]*[：:](.*)$/, '所在城市', 100, () => true, warnings), confirmed: false,
    }, experiences, warnings,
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
    const existing = next.experiences.find(e => e.module === candidate.module && e.customModule === candidate.customModule && e.title === candidate.title
      && e.organization === candidate.organization && e.startDate === candidate.startDate && e.endDate === candidate.endDate
      && e.originalText === candidate.originalText && e.mastery === candidate.mastery)
    if (!existing) {
      const factId = next.experiences.some(e => e.factId === candidate.factId) ? crypto.randomUUID() : candidate.factId
      next.experiences.push({ ...structuredClone(candidate), factId, confirmed: confirmSelected && !!candidate.originalText.trim() })
    } else if (confirmSelected && candidate.originalText.trim()) existing.confirmed = true
  }
  validateProfile(next) // Validate before returning; the caller's current draft remains intact on failure.
  return next
}
