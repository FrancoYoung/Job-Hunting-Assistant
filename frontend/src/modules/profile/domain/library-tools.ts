import type { Experience } from '../api/types'
import { emptyProfile, moduleLabels, newExperience, validateProfile } from './profile'
import { duplicateOf } from './import-review'
import { usableExperience } from './library'

export const backupLimit = 16 * 1024 * 1024
export const libraryLimit = 200

export function isSupplement(entry: Experience) {
  return (
    (entry.module === 'CUSTOM' && entry.customModule === '对话补充') || entry.title.startsWith('问答补充：')
  )
}

/**
 * Backup files may originate in another account. Rebuild every entry from
 * editable fields so the old owner's document IDs, attachment references,
 * confirmation state and migration receipts cannot enter the new library.
 */
export function parseBackup(text: string): Experience[] {
  let data: unknown
  try {
    data = JSON.parse(text.replace(/^\uFEFF/, ''))
  } catch {
    throw new Error('文件不是有效的 JSON，请选择从经历库导出的备份。')
  }
  validateProfile(data)
  return data.experiences
    .filter((entry) => !isSupplement(entry))
    .map((entry) => {
      if (typeof entry.module !== 'string' || typeof entry.source.origin !== 'string') {
        throw new Error('备份中的经历类别或来源无效。')
      }
      return {
        ...newExperience(entry.module),
        customModule: entry.customModule,
        title: entry.title,
        organization: entry.organization,
        startDate: entry.startDate,
        endDate: entry.endDate,
        originalText: entry.originalText,
        mastery: entry.mastery,
        source: { origin: 'TEXT_IMPORT' as const, excerpt: entry.originalText },
      }
    })
}

export type Match = { entry: Experience; kind: 'exact' | 'possible' }

/** Check selected rows in file order so deselecting the first copy frees the next one. */
export function planImport(existing: Experience[], candidates: Experience[], selected: Set<string>) {
  const accepted: Experience[] = []
  const matches = new Map<string, Match>()
  const seen = [...existing]
  for (const candidate of candidates) {
    const match = duplicateOf(candidate, seen)
    if (match) matches.set(candidate.factId, match)
    if (!selected.has(candidate.factId) || match?.kind === 'exact') continue
    accepted.push(candidate)
    seen.push(candidate)
  }
  return { accepted, matches, remaining: libraryLimit - seen.length }
}

export function selectNew(existing: Experience[], candidates: Experience[]) {
  const seen = [...existing]
  const ids = new Set<string>()
  for (const candidate of candidates) {
    if (seen.length >= libraryLimit) break
    if (duplicateOf(candidate, seen)) continue
    seen.push(candidate)
    ids.add(candidate.factId)
  }
  return ids
}

export function findDuplicates(entries: Experience[]) {
  const seen: Experience[] = []
  const results: Array<{ current: Experience; match: Match }> = []
  for (const current of entries) {
    const match = duplicateOf(current, seen)
    if (match) results.push({ current, match })
    seen.push(current)
  }
  return results
}

/** Backups contain only the selected entries. Omit private source excerpts and file references. */
export function backupText(rows: Experience[]) {
  const backup = emptyProfile()
  backup.experiences = rows.map((row) => ({
    ...row,
    source: { origin: 'TEXT_IMPORT', excerpt: row.originalText },
  }))
  validateProfile(backup)
  const result = JSON.stringify(backup, null, 2)
  if (new Blob([result]).size > backupLimit) throw new Error('备份过大，请先按类别筛选后分批导出。')
  return result
}

// CSV quoting preserves commas and newlines. Prefix formula-like values as
// text because spreadsheet applications may evaluate even quoted strings.
function cell(value: string) {
  const safe = /^[\s\u0000-\u001f]*[=+@\-＝＋－＠]/u.test(value) ? "'" + value : value
  return '"' + safe.replaceAll('"', '""') + '"'
}

export function csvText(rows: Experience[]) {
  const header = [
    '类别',
    '标题',
    '学校或组织',
    '开始月份',
    '结束月份',
    '核对状态',
    '可用于简历',
    '经历描述',
  ]
  const values = rows.map((entry) => [
    entry.customModule || moduleLabels[entry.module],
    entry.title,
    entry.organization,
    entry.startDate,
    entry.endDate,
    entry.confirmed ? '已确认' : '待核对',
    usableExperience(entry) ? '是' : '否',
    entry.originalText,
  ])
  return '\uFEFF' + [header, ...values].map((row) => row.map(cell).join(',')).join('\r\n')
}

export type SortOrder = 'original' | 'recent' | 'oldest' | 'title'

export function orderEntries(entries: Experience[], order: SortOrder) {
  if (order === 'original') return entries
  // Keep the stored order intact. Entries without dates go last in both directions.
  return [...entries].sort((first, second) => {
    if (order === 'title') return first.title.localeCompare(second.title, 'zh-CN')
    if (!first.startDate || !second.startDate) return Number(!first.startDate) - Number(!second.startDate)
    return first.startDate.localeCompare(second.startDate) * (order === 'recent' ? -1 : 1)
  })
}

/**
 * A version can contain both deleted and edited facts. Match by stable ID,
 * since two internships at one employer may share the same title and dates.
 * Keep unselected rows in their current positions and append recovered rows
 * in their original order. This also preserves references held by resumes.
 */
export function restoreSelected(current: Experience[], history: Experience[], ids: Set<string>) {
  const old = new Map(history.map((entry) => [entry.factId, entry]))
  const existing = new Set(current.map((entry) => entry.factId))
  const result: Experience[] = []
  for (const entry of current) {
    if (!ids.has(entry.factId)) {
      result.push(entry)
      continue
    }
    const previous = old.get(entry.factId)
    if (previous) result.push(previous)
  }
  for (const entry of history) {
    if (!existing.has(entry.factId) && ids.has(entry.factId)) result.push(entry)
  }
  return result
}
