import type { Category, Page, Posting, Resource } from '../api/business'
import type { RecruitmentFilters } from './recruitmentCatalog'

// A fixed design sample. These identifiers are local to the preview and have no backend records.
const categories = {
  engineering: '技术研发',
  design: '产品设计',
  data: '数据分析',
  operations: '内容运营',
} as const

export const previewCategories: Resource<Category>[] = Object.entries(categories).map(([id, name]) => ({
  id: `preview-category-${id}`,
  revision: 1,
  updatedAt: '2026-11-18T01:00:00Z',
  value: { name, parentId: '' },
}))

interface Sample {
  id: string
  category: keyof typeof categories
  title: string
  company: string
  city: string
  education: string
  grade: string
  updated: string
  deadline: string
  responsibilities: string
  core: string[]
  bonus: string[]
}

function samplePosting(sample: Sample): Resource<Posting> {
  const id = `preview-position-${sample.id}`
  function requirements(labels: string[], group: 'CORE' | 'BONUS'): Posting['requirements'] {
    return labels.map((label, index) => ({
      id: `${id}-${group}-${index}`, key: label, label, group, weight: 1,
      requiredLevel: null, sourceQuote: label, learningAdvice: '',
    }))
  }
  return {
    id, revision: 1, updatedAt: `${sample.updated}T01:00:00Z`,
    value: {
      title: sample.title, company: sample.company, categoryId: `preview-category-${sample.category}`, directionId: '',
      conditions: { city: sample.city, education: sample.education, grade: sample.grade },
      responsibilities: sample.responsibilities, rawJd: '',
      requirements: [...requirements(sample.core, 'CORE'), ...requirements(sample.bonus, 'BONUS')],
      status: 'PREVIEW', source: 'PREVIEW', sourceUrl: '', sourceKey: '', validUntil: `${sample.deadline}T15:59:59Z`,
    },
  }
}

const postings = [
  samplePosting({
    id: 'frontend', category: 'engineering', title: '前端开发实习生', company: '澄海科技',
    city: '上海', education: '本科及以上', grade: '在校生', updated: '2026-11-18', deadline: '2026-12-10',
    responsibilities: '与设计师一起打磨协作工具的编辑界面，用 Vue 实现可复用组件，优化长列表的加载和滚动体验。',
    core: ['Vue', 'TypeScript', 'CSS 布局'], bonus: ['无障碍交互'],
  }),
  samplePosting({
    id: 'product-design', category: 'design', title: '产品设计实习生', company: '山序设计',
    city: '杭州', education: '本科及以上', grade: '在校生', updated: '2026-11-17', deadline: '2026-12-04',
    responsibilities: '参与阅读产品的书架改版，从访谈笔记中梳理使用障碍，在 Figma 中制作原型，并观察读者试用。',
    core: ['交互原型', '界面排版', 'Figma'], bonus: ['可用性测试'],
  }),
  samplePosting({
    id: 'data-analysis', category: 'data', title: '数据分析实习生', company: '南岸研究社',
    city: '北京', education: '本科及以上', grade: '在校生', updated: '2026-11-16', deadline: '2026-12-15',
    responsibilities: '整理城市出行问卷与站点数据，核对样本口径，用图表说明通勤时段与路线选择的关系。',
    core: ['SQL', '统计基础', '数据可视化'], bonus: ['Python'],
  }),
  samplePosting({
    id: 'backend', category: 'engineering', title: '后端开发工程师', company: '弦木软件',
    city: '深圳', education: '本科及以上', grade: '2027 届', updated: '2026-11-15', deadline: '2026-12-20',
    responsibilities: '参与团队文档服务的接口开发，编写权限检查与检索接口的测试，定位慢查询并验证索引优化效果。',
    core: ['Java', 'MySQL', '接口测试'], bonus: ['Spring Boot'],
  }),
  samplePosting({
    id: 'content', category: 'operations', title: '内容运营实习生', company: '泊岸文化',
    city: '杭州', education: '大专及以上', grade: '在校生', updated: '2026-11-14', deadline: '2026-11-30',
    responsibilities: '编辑城市文化通讯，整理采访素材与读者来信，跟进每期选题、校对与发布后的阅读反馈。',
    core: ['中文写作', '采访整理'], bonus: ['图文排版'],
  }),
  samplePosting({
    id: 'research', category: 'design', title: '用户研究助理', company: '青页实验室',
    city: '上海', education: '硕士及以上', grade: '2027 届', updated: '2026-11-13', deadline: '2026-12-08',
    responsibilities: '协助研究员招募无障碍阅读工具的试用者，整理访谈逐字稿，将观察记录归纳为可验证的设计问题。',
    core: ['定性访谈', '研究记录'], bonus: ['辅助技术使用经验'],
  }),
].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))

export function previewPositions(filters: RecruitmentFilters): Page<Resource<Posting>> {
  const size = 20
  const keyword = filters.keyword.trim().toLowerCase()
  const city = filters.city.trim().replace(/市$/, '')
  const education = filters.education.trim()
  const matching = postings.filter(({ value }) =>
    `${value.title} ${value.company}`.toLowerCase().includes(keyword)
    && (!filters.categoryId || value.categoryId === filters.categoryId)
    && (!city || value.conditions.city === city)
    && value.conditions.education.includes(education),
  )
  const offset = (filters.page - 1) * size
  return { items: matching.slice(offset, offset + size), total: matching.length, page: filters.page, size }
}
