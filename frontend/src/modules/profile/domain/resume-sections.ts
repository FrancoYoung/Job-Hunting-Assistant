import type { ExperienceModule, ImportPreview } from '../api/types'
import { newExperience } from './profile'

const headings: Record<string, ExperienceModule> = {}
for (const [module, names] of Object.entries({
  EDUCATION: ['教育经历', '教育背景', '教育信息', 'education'], PROJECT: ['项目经历', '项目经验', '课程项目', '项目实践', 'projects', 'projectexperience'],
  INTERNSHIP: ['实习经历', '工作经历', '工作经验', '实习经验', '实习与工作经历', 'experience', 'workexperience', 'internships'],
  RESEARCH: ['科研经历', '科研项目', 'research'], COMPETITION: ['竞赛经历', '竞赛获奖'], CAMPUS: ['校园经历', '校园实践', '学生工作', '社团经历', '社会实践'],
  SKILL: ['专业技能', '技能', '技能特长', '技术技能', 'skills'], HONOR: ['荣誉奖励', '荣誉', '获奖情况', '获奖经历'],
  CERTIFICATE: ['证书', '资格证书'], LANGUAGE: ['语言能力'], SELF_EVALUATION: ['自我评价', '个人总结'],
})) for (const name of names) headings[name] = module as ExperienceModule
const heading = (line: string) => headings[line.trim().replace(/^[#一二三四五六七八九十、.\d\s]+/, '').replace(/[\s：:]/g, '').toLowerCase()]
const basic = (line: string) => /^(姓名|手机|电话|联系电话|邮箱|电子邮箱|Email|所在城市|现居城市)[ \t　]*[：:]/.test(line.trim())
const otherHeading = (line: string) => /^(个人信息|基本信息|联系方式|求职意向|求职目标|其他信息|个人简介)$/.test(line.trim().replace(/[：:]$/, ''))
const datePattern = '(?:19|20)\\d{2}[./年-](?:1[0-2]|0?[1-9])(?:月)?'
function startsEntry(line: string, afterBlank: boolean) {
  if (dateOnly(line)) return false
  const s = line.trim(), title = s.replace(/^\d+[、.)）]\s*/, '')
  if (!title || title.length > 120 || /^[•●·▪➢\-*]/.test(title) || /[。；;]/.test(title)
    || /^(负责|参与|使用|利用|通过|主要|完成|实现|开发了|设计了|技术栈|项目描述|项目职责|工作内容|项目成果|职责|成果|技能|熟悉|掌握)/.test(title)) return false
  const withoutDate = s.replace(new RegExp(datePattern, 'g'), '').replace(/[\s至今~～—–|/.-]|至|到|present/g, '')
  return /^(项目名称|项目名|公司名称|实习单位|学校名称|学校)[：:].+/.test(s)
    || (new RegExp(datePattern).test(s) && withoutDate.length >= 2)
    || /.*(大学|学院|学校|公司|研究院|系统|平台|项目|实验室)([\s|｜·：:].*)?$/.test(s)
    || afterBlank
}
function dateOnly(line: string) {
  return new RegExp(datePattern).test(line) && !line.replace(new RegExp(datePattern, 'g'), '').replace(/[\s至今~～—–|/.-]|至|到|present/g, '')
}
export function splitResumeSections(lines: string[]): Pick<ImportPreview, 'experiences' | 'unassigned'> {
  const spans: { module: ExperienceModule; start: number; end: number }[] = []
  let active: ExperienceModule | undefined, start = -1
  for (let i = 0; i <= lines.length; i++) {
    const line = lines[i] ?? '', next = heading(line)
    if (i === lines.length || next || basic(line) || otherHeading(line)) {
      if (start >= 0 && active) spans.push({ module: active, start, end: i - 1 })
      active = next; start = -1; continue
    }
    if (!active || !line.trim()) continue
    const boundaryDate = dateOnly(line) && i + 1 < lines.length && !heading(lines[i + 1]!) && startsEntry(lines[i + 1]!, false)
    if (start >= 0 && !dateOnly(lines.slice(start, i).join('\n')) && (startsEntry(line, i > 0 && !lines[i - 1]!.trim()) || boundaryDate)) { spans.push({ module: active, start, end: i - 1 }); start = -1 }
    if (start < 0) start = i
  }
  const experiences = spans.map(span => candidateFromText(span.module, lines.slice(span.start, span.end + 1).join('\n').trim()))
  const covered = new Set(spans.flatMap(span => Array.from({ length: span.end - span.start + 1 }, (_, i) => span.start + i)))
  const unassigned: NonNullable<ImportPreview['unassigned']> = []
  start = -1; let length = 0
  for (let i = 0; i <= lines.length; i++) {
    const line = lines[i] ?? '', pending = i < lines.length && !covered.has(i) && !!line.trim() && !heading(line) && !basic(line) && !otherHeading(line)
    if (start >= 0 && (!pending || length + line.length > 9000)) { unassigned.push({ startLine: start + 1, endLine: i, text: lines.slice(start, i).join('\n').trim() }); start = -1; length = 0 }
    if (pending) { if (start < 0) start = i; length += line.length + 1 }
  }
  return { experiences, unassigned }
}

export function candidateFromText(module: ExperienceModule, original: string) {
  if (original.length > 10000) throw new Error('单个经历段落超过 10000 字，请分段录入。')
  const first = original.split('\n').find(line => line.trim() && !dateOnly(line)) ?? original.split('\n')[0] ?? ''
  const title = first.replace(new RegExp(datePattern, 'g'), '').replace(/至今|present/g, '').replace(/^\s*\d+[、.)）]\s*/, '')
    .replace(/^(项目名称|项目名|公司名称|实习单位|学校名称|学校)[：:]\s*/, '').replace(/^[\s~～—–|/.-]+|[\s~～—–|/.-]+$/g, '') || first
  let organization = '', startDate = '', endDate = ''
  for (const line of original.split('\n')) {
    const match = line.trim().match(/^(?:公司名称|实习单位|学校名称|学校|单位|组织)[：:]\s*(.{1,200})$/)
    if (match) organization = match[1]!
    if (!startDate && /(?:至|到|~|～|—|–|-|present|至今)/.test(line)) {
      const dates = [...line.matchAll(new RegExp(datePattern, 'g'))].map(m => {
        const parts = m[0].replace('年', '-').replace('月', '').split(/[./-]/); return `${parts[0]}-${parts[1]!.padStart(2, '0')}`
      })
      startDate = dates[0] ?? ''; endDate = dates[1] ?? ''
    }
  }
  if (endDate && startDate > endDate) { startDate = ''; endDate = '' }
  return { ...newExperience(module), title: title.slice(0, 200), organization, startDate, endDate, originalText: original, source: { origin: 'TEXT_IMPORT' as const, excerpt: original } }
}
