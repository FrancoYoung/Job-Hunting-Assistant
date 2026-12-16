import { ref } from 'vue'
import type { Page, Posting, Recommendation, RecommendationFilters, Resource } from '../api/business'

export interface RecruitmentFilters { keyword: string; city: string; education: string; categoryId: string; employmentType?: string; page: number }
export function recruitmentFilters(query: Record<string, unknown>): RecruitmentFilters {
  const text = (key: string, max: number) => typeof query[key] === 'string' ? query[key].trim().slice(0, max) : ''
  const page = typeof query.page === 'string' && /^\d+$/.test(query.page) ? Number(query.page) : 1
  const employmentType = text('employmentType', 40)
  return {
    keyword: text('keyword', 100),
    city: text('city', 100),
    education: text('education', 100),
    categoryId: text('categoryId', 100),
    ...(employmentType ? { employmentType } : {}),
    page: Number.isSafeInteger(page) && page > 0 && page <= 100000 ? page : 1,
  }
}
export function recruitmentQuery(filters: RecruitmentFilters): Record<string, string> {
  return Object.fromEntries(Object.entries(filters).filter(([key, value]) => key === 'page' ? value !== 1 : Boolean(value)).map(([key, value]) => [key, String(value)]))
}
export function jobsReturnLocation(value: unknown): string {
  return typeof value === 'string' && /^\/jobs(?:\/recruitment)?(?:\?[^#\\\u0000-\u001f]*)?$/.test(value) ? value : '/jobs'
}
export function sourceLink(value: string): string | null {
  try { const url = new URL(value); return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url.href : null } catch { return null }
}
export function postingDate(value: string): string {
  const date = new Date(value)
  return Number.isNaN(date.valueOf()) ? '更新时间未说明' : date.toLocaleDateString('zh-CN')
}
export function deadlineDate(value: string): string {
  const date = new Date(value)
  return Number.isNaN(date.valueOf()) ? '日期未说明' : date.toISOString().slice(0, 10).replaceAll('-', '/')
}

interface CatalogApi {
  listPostings(kind: 'recruitments', query: Record<string, string>): Promise<Page<Resource<Posting>>>
  recommend(kind: 'recruitments', filters: RecommendationFilters, options: { includeAlternatives: true }): Promise<Recommendation[]>
}
/** Both sorting modes share cancellation, filters and error semantics. */
export function useRecruitmentCatalog(api: CatalogApi) {
  const items = ref<Resource<Posting>[]>([]), ranked = ref<Recommendation[] | null>(null)
  const total = ref(0), loading = ref(false), error = ref(''), mode = ref<'latest' | 'recommended'>('latest')
  let serial = 0
  function cancel() { serial++; items.value = []; ranked.value = null; total.value = 0; error.value = ''; loading.value = false }
  async function load(filters: RecruitmentFilters, recommended = false) {
    const ticket = ++serial
    loading.value = true; error.value = ''; items.value = []; ranked.value = null; total.value = 0
    mode.value = recommended ? 'recommended' : 'latest'
    try {
      if (recommended) {
        const result = await api.recommend('recruitments', {
          keyword: filters.keyword, city: filters.city, education: filters.education, categoryId: filters.categoryId, directionId: '',
        }, { includeAlternatives: true })
        if (ticket !== serial) return
        ranked.value = result; items.value = result.map(r => r.posting); total.value = result.length
      } else {
        const result = await api.listPostings('recruitments', { ...recruitmentQuery(filters), page: String(filters.page), size: '20' })
        if (ticket !== serial) return
        items.value = result.items; total.value = result.total
      }
    } catch (e) { if (ticket === serial) error.value = e instanceof Error ? e.message : '职位读取失败，请重试。' }
    finally { if (ticket === serial) loading.value = false }
  }
  return { items, ranked, total, loading, error, mode, load, cancel }
}
