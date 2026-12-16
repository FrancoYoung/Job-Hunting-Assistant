import { request } from '@/shared/api/http'
import type { ResumeView } from '@/modules/resume'
import type { JourneyState } from './journey'

export const stageLabels = {
  PLANNED: '待投递', APPLIED: '已投递', INTERVIEW: '面试中', OFFER: '已录用', CLOSED: '已结束',
} as const
export type Stage = keyof typeof stageLabels
export const stages = Object.keys(stageLabels) as Stage[]

export interface ApplicationDraft {
  company: string
  position: string
  stage: Stage
  nextAt: string | null
  note: string
}

export interface Application extends ApplicationDraft {
  id: string
  version: number
  createdAt: string
  updatedAt: string
}

export type ApplicationInitial = Pick<Application, 'company' | 'position'> & { resumeNote?: string; resumeNotice?: string }

/** A download is a preparation step. The student chooses whether to add this label to their private note. */
export function exportedResumeNote(view: ResumeView, receipt: JourneyState['exported'], targetId: string) {
  if (!receipt || !targetId || receipt.targetId !== targetId || receipt.resumeId !== view.id ||
      receipt.versionId !== view.currentVersionId) return ''
  const index = view.versions.findIndex(v => v.id === receipt.versionId)
  const version = view.versions[index]
  if (!version || version.snapshot.targetId !== targetId || version.snapshot.revision !== receipt.revision) return ''
  return ['已导出简历', view.name, '第 ' + (index + 1) + ' 版', version.label].join(' · ')
}

export function sameOpening(first: Pick<Application, 'company' | 'position'>, second: Pick<Application, 'company' | 'position'>) {
  const normalize = (s: string) => s.normalize('NFKC').trim().replace(/\s+/g, ' ').toLowerCase()
  return !!first.company.trim() && !!first.position.trim() && normalize(first.company) === normalize(second.company)
    && normalize(first.position) === normalize(second.position)
}

const endpoint = '/api/account/applications'
const headers = { 'Content-Type': 'application/json' }

export const applicationApi = {
  list: () => request<Application[]>(endpoint),
  create: (draft: ApplicationDraft, requestId: string) =>
    request<Application>(endpoint, { method: 'POST', headers, body: JSON.stringify({ ...draft, requestId }) }),
  change: (item: Application, draft: ApplicationDraft) =>
    request<Application>(endpoint + '/' + encodeURIComponent(item.id), {
      method: 'PUT', headers, body: JSON.stringify({ ...draft, expectedVersion: item.version }),
    }),
  remove: (item: Application) =>
    request<{ deleted: boolean }>(endpoint + '/' + encodeURIComponent(item.id) + '?expectedVersion=' + item.version, { method: 'DELETE' }),
}

const pad = (n: number) => String(n).padStart(2, '0')
export const localDay = (d: Date) => [d.getFullYear(), pad(d.getMonth() + 1), pad(d.getDate())].join('-')

export function toLocalInput(iso: string | null) {
  if (!iso) return ''
  const date = new Date(iso)
  return localDay(date) + 'T' + pad(date.getHours()) + ':' + pad(date.getMinutes())
}

export function toInstant(input: string) {
  if (!input) return null
  const date = new Date(input)
  if (!Number.isFinite(date.getTime()) || toLocalInput(date.toISOString()) !== input) {
    throw new Error('请检查日期和时间，该时刻在当前时区不存在。')
  }
  return date.toISOString()
}

export function matchesApplication(item: Application, keyword: string) {
  const needle = keyword.trim().toLocaleLowerCase()
  return [item.company, item.position, item.note].some(value => value.toLocaleLowerCase().includes(needle))
}

export function hasAppointment(item: Application): item is Application & { nextAt: string } {
  return item.stage !== 'CLOSED' && !!item.nextAt
}

export function appointmentTitle(stage: Stage) {
  switch (stage) {
    case 'PLANNED': return '投递截止'
    case 'INTERVIEW': return '面试'
    case 'OFFER': return '回复录用'
    default: return '跟进'
  }
}

export function appointmentOrder(a: Application, b: Application) {
  const time = (item: Application) => hasAppointment(item) ? Date.parse(item.nextAt) : Infinity
  return time(a) - time(b) || Date.parse(b.updatedAt) - Date.parse(a.updatedAt)
}

// Keep local calendar dates intact even when the UTC date differs or the clocks change.
export function monthGrid(month: Date) {
  const year = month.getFullYear()
  const first = new Date(year, month.getMonth(), 1)
  const offset = (first.getDay() + 6) % 7
  const length = new Date(year, month.getMonth() + 1, 0).getDate()
  return Array.from({ length: Math.ceil((length + offset) / 7) * 7 }, (_, index) =>
    new Date(year, month.getMonth(), index - offset + 1))
}

const icsStamp = (time: Date) => time.toISOString().replace(/[-:]/g, '').replace(/\.\d{3}Z$/, 'Z')
function icsEscape(raw: string) {
  return raw.replace(/([\\;,])/g, '\\$1').replace(/\r\n?|\n/g, '\\n')
}

// RFC 5545 folds at 75 octets, including the leading space on continuation lines.
function foldLine(value: string) {
  const encoder = new TextEncoder()
  let output = ''
  let length = 0
  for (const char of value) {
    const bytes = encoder.encode(char).length
    if (length + bytes > 75) {
      output += '\r\n '
      length = 1
    }
    output += char
    length += bytes
  }
  return output
}

export function calendarFile(entries: Application[], now = new Date()) {
  const lines = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Jianji//Application Calendar//ZH', 'CALSCALE:GREGORIAN']
  for (const entry of entries.filter(hasAppointment)) {
    const start = new Date(entry.nextAt)
    const title = [appointmentTitle(entry.stage), entry.company, entry.position].join(' · ')
    lines.push('BEGIN:VEVENT', 'UID:' + icsEscape(entry.id) + '@job-assistant.local', 'SEQUENCE:' + entry.version,
      'DTSTAMP:' + icsStamp(now), 'DTSTART:' + icsStamp(start), 'SUMMARY:' + icsEscape(title), 'CLASS:PRIVATE',
      'BEGIN:VALARM', 'ACTION:DISPLAY', 'TRIGGER:-PT30M', 'DESCRIPTION:' + icsEscape(title), 'END:VALARM', 'END:VEVENT')
  }
  lines.push('END:VCALENDAR')
  return lines.map(foldLine).join('\r\n') + '\r\n'
}

export function downloadCalendar(entries: Application[]) {
  if (!entries.some(hasAppointment)) return
  const file = new Blob([calendarFile(entries)], { type: 'text/calendar;charset=utf-8' })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(file)
  link.download = '见机-求职日程.ics'
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}
