import { describe, expect, it } from 'vitest'
import { calendarFile, exportedResumeNote, hasAppointment, localDay, matchesApplication, monthGrid, sameOpening, toInstant, toLocalInput, type Application } from './applications'
import type { ResumeView } from '@/modules/resume'

const interview: Application = {
  id: 'interview-one', stage: 'INTERVIEW', version: 2, position: 'Web 开发实习生', company: '青柠实验室',
  nextAt: '2026-12-23T01:30:00Z', createdAt: '2026-12-16T01:30:00Z', updatedAt: '2026-12-16T01:30:00Z',
  note: '面试会议号 999',
}

describe('导出后的投递计划', () => {
  it('只提供与回执、当前修订和目标一致的简历名称与版本，正文不会进入备注', () => {
    const receipt = { resumeId: 'r', versionId: 'v2', revision: 'same', targetId: 'job' }
    const view = { id: 'r', name: '校招简历', currentVersionId: 'v2', versions: [
      { id: 'v1' }, { id: 'v2', label: 'AI 优化', snapshot: { targetId: 'job', revision: 'same' } },
    ] } as ResumeView
    expect(exportedResumeNote(view, receipt, 'job')).toBe('已导出简历 · 校招简历 · 第 2 版 · AI 优化')
    expect(exportedResumeNote(view, null, 'job')).toBe('')
    for (const mismatch of [{ versionId: 'v1' }, { resumeId: 'else' }, { targetId: 'old' }, { revision: 'old' }]) {
      expect(exportedResumeNote(view, { ...receipt, ...mismatch }, 'job')).toBe('')
    }
    expect(exportedResumeNote(view, receipt, 'different')).toBe('')
    expect(exportedResumeNote({ ...view, currentVersionId: 'v3' }, receipt, 'job')).toBe('')
  })
  it('同岗提醒忽略大小写和中英文全半角，空公司或不同岗位不会误报', () => {
    expect(sameOpening(interview, { company: ' 青柠实验室 ', position: 'ＷＥＢ  开发实习生' })).toBe(true)
    expect(sameOpening(interview, { ...interview, position: '软件测试' })).toBe(false)
    expect(sameOpening({ company: '', position: '实习' }, { company: '', position: '实习' })).toBe(false)
  })
})
describe('求职日程', () => {
  it('按本地日期展开跨年与闰月，周一开始且日历不遗漏周日', () => {
    const leap = monthGrid(new Date(2024, 1, 24)).map(localDay)
    expect(leap[0]).toBe('2024-01-29')
    expect(leap).toContain('2024-02-29')
    expect(leap.at(-1)).toBe('2024-03-03')
    const december = monthGrid(new Date(2024, 11, 31)).map(localDay)
    expect(december[0]).toBe('2024-11-25')
    expect(december.at(-1)).toBe('2025-01-05')
  })

  it('设备本地输入往返 UTC 后不改变日历中的日期、小时或分钟', () => {
    const input = '2026-12-31T23:30'
    expect(toLocalInput(toInstant(input))).toBe(input)
    expect(toInstant('')).toBeNull()
    expect(() => toInstant('2026-02-30T13:00')).toThrow()
  })

  it('可通过中英文关键词查找备注和岗位，关闭记录后清出日程', () => {
    expect(matchesApplication(interview, ' web ')).toBe(true)
    expect(matchesApplication(interview, '会议号')).toBe(true)
    expect(hasAppointment({ ...interview, stage: 'CLOSED' })).toBe(false)
    expect(hasAppointment({ ...interview, nextAt: null })).toBe(false)
  })

  it('日历采用稳定标识、修订和 UTC 时刻，转义换行并按 UTF-8 字节折行，省略备注及关闭项', () => {
    const company = '青柠,就业;组\r\nBEGIN:VEVENT ' + '甲乙丙'.repeat(23)
    const ics = calendarFile([{ ...interview, company }, { ...interview, id: 'archived', stage: 'CLOSED' }])
    expect(ics).toContain('DTSTART:20261223T013000Z')
    expect(ics).toContain('UID:interview-one@job-assistant.local\r\nSEQUENCE:2')
    expect(ics).toContain('TRIGGER:-PT30M')
    expect(ics).not.toContain(interview.note)
    expect(ics).not.toContain('archived')
    expect(ics.match(/\r\nBEGIN:VEVENT\r\n/g)).toHaveLength(1)
    expect(ics.replace(/\r\n /g, '')).toContain('青柠\\,就业\\;组\\nBEGIN:VEVENT ' + '甲乙丙'.repeat(23))
    for (const line of ics.split('\r\n')) expect(new TextEncoder().encode(line).length).toBeLessThanOrEqual(75)
  })
})
