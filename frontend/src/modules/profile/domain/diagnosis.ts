import type { Experience } from '../api/types'

export function suggestions(entry: Experience): string[] {
  const tips: string[] = []
  if (!entry.confirmed) tips.push('核对原文和导入字段，确认无误后再用于简历。')
  if (!['PROJECT', 'INTERNSHIP', 'RESEARCH', 'CAMPUS', 'COMPETITION'].includes(entry.module)) return tips
  if (!entry.startDate) tips.push('补充开始时间，方便按时间整理经历。')
  const text = entry.originalText.trim()
  if (!text) tips.push('写下任务背景、你亲自完成的工作和最终产出。')
  else {
    if (!/负责|主导|独立|设计|实现|开发|搭建|编写|组织|策划|协调|分析|调研|维护|built|led|implemented/i.test(text))
      tips.push('说明个人贡献，例如你具体负责了哪个环节。')
    if (!/上线|交付|获奖|获得|完成|通过|提升|降低|减少|缩短|落地|发表|覆盖|节省|产出|发布|提高|达成|improved|delivered|released/i.test(text))
      tips.push('补充实际结果，例如交付物、验收反馈或有依据的前后变化。')
  }
  return tips
}
