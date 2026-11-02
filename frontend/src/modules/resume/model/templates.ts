import type { ResumeDesign, ResumeSection } from '../api/types'
export const templates = [
  { id: 'minimal', name: '极简单栏', caption: '清晰克制 · 通用网申', tag: '通用' },
  { id: 'campus', name: '校招标准', caption: '教育与校园经历更醒目', tag: '应届生' },
  { id: 'technical', name: '技术项目', caption: '突出项目、技能与个人贡献', tag: '开发 / 算法' },
  { id: 'business', name: '商务专业', caption: '清晰呈现实习职责与成果', tag: '产品 / 运营' },
  { id: 'sidebar', name: '现代双栏', caption: '技能与经历分区，信息层次分明', tag: '双栏' },
  { id: 'english', name: '英文简洁', caption: '适合英文内容的简洁版式', tag: 'English' },
]
export const defaultDesign = (): ResumeDesign => ({ templateId: 'minimal', templateVersion: 1, color: '#24594b', fontSize: 11, lineHeight: 1.6, margin: 18 })
export const sectionKinds: Record<string, string> = { EDUCATION: '教育背景', SKILL: '专业技能', PROJECT: '项目经历', INTERNSHIP: '实习经历', RESEARCH: '科研经历', COMPETITION: '竞赛经历', CAMPUS: '校园经历', HONOR: '荣誉奖项', CERTIFICATE: '证书', LANGUAGE: '语言能力', SELF_EVALUATION: '个人简介', CUSTOM: '其他经历' }
export function kindLabel(kind: string | undefined, language = 'zh-CN') {
  if (language === 'en') return ({ EDUCATION: 'Education', SKILL: 'Skills', PROJECT: 'Projects', INTERNSHIP: 'Experience', RESEARCH: 'Research', LANGUAGE: 'Languages' } as Record<string, string>)[kind ?? ''] ?? 'Activities & achievements'
  return sectionKinds[kind ?? ''] ?? '其他经历'
}
/** Pure comparison is also used to limit confirmation to actual server candidate edits. */
export function changedSections(base: ResumeSection[], candidate: ResumeSection[]): ResumeSection[] {
  const old = new Map(base.map(section => [section.sectionId, section]))
  const normalize = (s: ResumeSection) => JSON.stringify([s.title, s.content, s.factIds, s.kind ?? 'CUSTOM', s.organization ?? '', s.startDate ?? '', s.endDate ?? ''])
  return candidate.filter(section => !old.has(section.sectionId) || normalize(old.get(section.sectionId)!) !== normalize(section))
}
