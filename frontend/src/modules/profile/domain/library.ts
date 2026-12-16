import type { Experience, ExperienceModule } from '../api/types'

export type LibraryFilter = 'ALL' | ExperienceModule
export type ReviewFilter = 'ALL' | 'PENDING' | 'READY'
export function usableExperience(entry: Experience) {
  return (
    entry.confirmed &&
    Boolean(entry.title.trim() && entry.originalText.trim()) &&
    entry.originalText.length <= 6000 &&
    !(entry.module === 'SKILL' && entry.mastery === 'NOT_MASTERED')
  )
}
export function filterExperiences(
  entries: Experience[],
  query: string,
  category: LibraryFilter,
  review: ReviewFilter,
) {
  const needle = query.trim().toLocaleLowerCase()
  return entries.filter(
    (entry) =>
      (category === 'ALL' || entry.module === category) &&
      (review === 'ALL' || (review === 'READY' ? usableExperience(entry) : !entry.confirmed)) &&
      (!needle ||
        [entry.title, entry.organization, entry.originalText, entry.customModule].some((value) =>
          value.toLocaleLowerCase().includes(needle),
        )),
  )
}
export const writingHints: Record<
  ExperienceModule,
  { title: string; organization: string; description: string }
> = {
  EDUCATION: {
    title: '例如：软件工程 · 本科',
    organization: '学校名称',
    description: '填写专业、学历和相关课程；成绩与排名仅填写可确认的信息。',
  },
  PROJECT: {
    title: '例如：课程选课系统',
    organization: '课程 / 团队名称',
    description: '做了什么项目？你负责哪一部分？用了什么方法？最终完成了什么？',
  },
  INTERNSHIP: {
    title: '例如：前端开发实习生',
    organization: '公司名称',
    description: '在哪个团队担任什么角色？负责哪些任务？产出了什么可说明的成果？',
  },
  SKILL: {
    title: '例如：Java / 数据分析',
    organization: '学习或实践场景（选填）',
    description: '记录实际使用场景和能独立完成的任务，选择真实的掌握状态。',
  },
  RESEARCH: {
    title: '课题名称 / 研究角色',
    organization: '实验室 / 研究团队',
    description: '研究什么问题？你承担哪些工作？采用什么方法？有哪些实际产出？',
  },
  COMPETITION: {
    title: '竞赛名称 / 参赛项目',
    organization: '主办方 / 团队',
    description: '记录赛题、个人分工和实际结果，奖项按真实情况填写。',
  },
  CAMPUS: {
    title: '活动名称 / 担任职务',
    organization: '社团 / 学生组织',
    description: '组织了什么活动？你负责什么？活动的实际成果是什么？',
  },
  HONOR: { title: '荣誉名称', organization: '授予单位', description: '记录获得的荣誉、时间与授予条件。' },
  CERTIFICATE: {
    title: '证书名称',
    organization: '颁发机构',
    description: '记录证书等级、取得时间及有效期（如有）。',
  },
  LANGUAGE: {
    title: '语言 / 考试名称',
    organization: '考试机构（选填）',
    description: '填写可确认的考试成绩或实际语言使用场景。',
  },
  SELF_EVALUATION: {
    title: '个人优势',
    organization: '相关场景（选填）',
    description: '用具体经历说明自己的优势，避免空泛评价。',
  },
  CUSTOM: {
    title: '经历名称',
    organization: '相关组织（选填）',
    description: '记录背景、个人行动和实际结果，没有的信息可以留空。',
  },
}
