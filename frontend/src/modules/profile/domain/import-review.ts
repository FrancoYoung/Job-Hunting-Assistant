import type { Experience, ImportPreview } from '../api/types'
import { newExperience } from './profile'
import { candidateFromText } from './resume-sections'

const normalized = (text: string) => text.trim().replace(/\s+/g, ' ').toLocaleLowerCase()
export function identicalExperience(a: Experience, b: Experience) {
  return a.module === b.module && a.customModule === b.customModule && normalized(a.title) === normalized(b.title)
    && normalized(a.organization) === normalized(b.organization) && a.startDate === b.startDate && a.endDate === b.endDate
    && normalized(a.originalText) === normalized(b.originalText) && a.mastery === b.mastery
}
export function duplicateOf(candidate: Experience, existing: Experience[]) {
  const exact = existing.find(entry => identicalExperience(entry, candidate))
  if (exact) return { kind: 'exact' as const, entry: exact }
  const possible = existing.find(entry => entry.module === candidate.module && (
    (!!entry.title.trim() && normalized(entry.title) === normalized(candidate.title))
    || (!!entry.organization.trim() && normalized(entry.organization) === normalized(candidate.organization)
      && !!entry.startDate && entry.startDate === candidate.startDate)))
  return possible ? { kind: 'possible' as const, entry: possible } : null
}
/** Split by a user-chosen line; source excerpts remain immutable evidence for edited bodies. */
export function splitCandidate(entry: Experience, atLine: number): Experience[] {
  const lines = entry.originalText.split('\n')
  if (!Number.isInteger(atLine) || atLine < 1 || atLine >= lines.length) throw new Error('请选择经历正文中有效的拆分位置。')
  const halves = [lines.slice(0, atLine).join('\n').trim(), lines.slice(atLine).join('\n').trim()]
  if (halves.some(part => !part)) throw new Error('拆分后的两段经历都需要内容。')
  return halves.map((body, index) => ({ ...(index ? candidateFromText(entry.module, body) : structuredClone(entry)),
    customModule: entry.customModule, originalText: body, confirmed: false, source: structuredClone(entry.source) }))
}
export function mergeCandidates(first: Experience, second: Experience): Experience {
  if (first.module !== second.module || first.source.origin !== second.source.origin || first.source.importId !== second.source.importId)
    throw new Error('请先将两条候选设为相同分类；不同来源的经历不能合并。')
  const originalText = `${first.originalText}\n\n${second.originalText}`
  const excerpt = first.source.excerpt === second.source.excerpt ? first.source.excerpt : `${first.source.excerpt}\n\n${second.source.excerpt}`
  if (originalText.length > 10000 || excerpt.length > 10000) throw new Error('合并后的经历超过 10000 字，请保留为独立条目。')
  return { ...structuredClone(first), originalText, confirmed: false, source: { ...first.source, excerpt } }
}
export function candidateFromUnassigned(item: NonNullable<ImportPreview['unassigned']>[number], origin: Experience['source']['origin'], importId?: string) {
  if (item.text.length > 10000) throw new Error('这段文字超过 10000 字，请在原文中分段后重新生成候选。')
  return { ...newExperience('CUSTOM'), customModule: '待分类经历', title: item.text.split('\n')[0]!.slice(0, 200), originalText: item.text,
    source: { origin, excerpt: item.text, ...(importId ? { importId } : {}) } }
}
