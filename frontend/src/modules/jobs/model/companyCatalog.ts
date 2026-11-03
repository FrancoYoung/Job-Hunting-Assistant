import { ref } from 'vue'
import type { Page, Posting, Resource } from '../api/business'

export interface CompanyProfile {
  industry: string
  listing: string
  overview: string
  source: string
  website: string
  logo: 'netease' | 'lenovo'
}
// Editorial company summaries, verified against these official sources on 2026-11-03.
const profiles: Record<string, CompanyProfile> = {
  网易: {
    industry: '互联网', listing: '已上市', logo: 'netease',
    overview: '网易成立于1997年，业务涵盖游戏、在线音乐、智能学习、资讯与电子邮件等互联网服务。旗下拥有网易云音乐、有道和网易严选等产品，围绕内容、社区与科技应用开展业务。',
    source: 'https://www.netease.com/', website: 'https://www.netease.com/',
  },
  联想: {
    industry: '智能设备与技术服务', listing: '已上市', logo: 'lenovo',
    overview: '联想是一家全球化科技企业，面向个人与企业提供智能设备、基础设施及相关解决方案与服务。业务涉及个人电脑、移动设备、服务器和企业服务，并持续推进人工智能在终端、企业和行业场景中的应用。',
    source: 'https://talent.lenovo.com.cn/understand/introduce', website: 'https://www.lenovo.com.cn/',
  },
}
export interface Company {
  name: string
  profile?: CompanyProfile
  positions: Resource<Posting>[]
  cities: string[]
}
export function groupCompanies(positions: Resource<Posting>[]): Company[] {
  const companies = new Map<string, Company>()
  const seen = new Set<string>()
  for (const position of positions) {
    if (seen.has(position.id) || position.value.status !== 'ACTIVE') continue
    seen.add(position.id)
    const name = position.value.company?.trim()
    if (!name) continue
    let company = companies.get(name)
    if (!company) {
      company = { name, profile: Object.hasOwn(profiles, name) ? profiles[name] : undefined, positions: [], cities: [] }
      companies.set(name, company)
    }
    company.positions.push(position)
    const cities = position.value.sourceEvidence?.cities ?? position.value.conditions.city.split(/[、,，/;；]/)
    company.cities = [...new Set([...company.cities, ...cities.map(c => c.trim()).filter(Boolean)])]
  }
  return [...companies.values()].sort((a, b) => a.name.localeCompare(b.name, 'zh-CN'))
}
type CompanyApi = { listPostings(kind: 'recruitments', query: Record<string, string>): Promise<Page<Resource<Posting>>> }
export function useCompanyCatalog(api: CompanyApi) {
  const companies = ref<Company[]>([]), loading = ref(false), error = ref('')
  let serial = 0
  function cancel() { serial++; loading.value = false }
  async function load() {
    const ticket = ++serial
    loading.value = true; error.value = ''; companies.value = []
    try {
      const positions: Resource<Posting>[] = []
      let total = 0
      for (let page = 1; ; page++) {
        const result = await api.listPostings('recruitments', { page: String(page), size: '100' })
        if (ticket !== serial) return
        if (page === 1) total = result.total
        if (!Number.isSafeInteger(total) || total < 0 || total > 5000) throw new Error('公司目录暂时无法完整载入，请到职位页按公司搜索。')
        if (result.total !== total || result.items.length !== Math.min(100, total - positions.length)) throw new Error('职位目录正在更新，请刷新公司列表重试。')
        positions.push(...result.items)
        if (positions.length >= total) break
      }
      if (new Set(positions.map(p => p.id)).size !== total) throw new Error('职位目录正在更新，请刷新公司列表重试。')
      if (ticket === serial) companies.value = groupCompanies(positions)
    } catch (e) { if (ticket === serial) error.value = e instanceof Error ? e.message : '公司列表读取失败，请重试。' }
    finally { if (ticket === serial) loading.value = false }
  }
  return { companies, loading, error, load, cancel }
}
