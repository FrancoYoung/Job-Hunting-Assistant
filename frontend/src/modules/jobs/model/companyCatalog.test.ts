import { describe, expect, it, vi } from 'vitest'
import { emptyPosting, type Page, type Posting, type Resource } from '../api/business'
import { groupCompanies, useCompanyCatalog } from './companyCatalog'
const job = (id: string, company = '网易', status = 'ACTIVE'): Resource<Posting> => ({ id, revision: 1, updatedAt: '2026-11-03', value: { ...emptyPosting(), company, status, title: id, conditions: { city: '杭州、北京', education: '本科', grade: '' } } })
const page = (items: Resource<Posting>[], total = items.length, current = 1): Page<Resource<Posting>> => ({ items, total, page: current, size: 100 })
describe('company directory uses the recruitment catalog', () => {
  it('preserves a genuine empty directory without inventing companies', async () => {
    const state = useCompanyCatalog({ listPostings: vi.fn().mockResolvedValue(page([])) })
    await state.load()
    expect(state.companies.value).toEqual([])
    expect(state.error.value).toBe('')
    expect(state.loading.value).toBe(false)
  })
  it('groups exact company names, deduplicates jobs and cities, and excludes inactive or unnamed postings', () => {
    const companies = groupCompanies([job('n1'), job('n2', ' 网易 '), job('n1'), job('expired', '网易', 'EXPIRED'), job('draft', '网易', 'DRAFT'), job('no-company', ''), job('l1', '联想'), job('t1', '腾讯音乐娱乐集团'), job('unknown', '新公司')])
    const netease = companies.find(c => c.name === '网易')!
    expect(netease.positions.map(p => p.id)).toEqual(['n1', 'n2'])
    expect(netease.cities).toEqual(['杭州', '北京'])
    expect(netease.profile?.source).toBe('https://www.netease.com/')
    expect(companies.find(c => c.name === '腾讯音乐娱乐集团')?.profile?.logo).toBe('tme')
    expect(companies.find(c => c.name === '新公司')?.profile).toBeUndefined()
    expect(companies).toHaveLength(4)
  })
  it('loads every result page before publishing company job counts', async () => {
    const first = Array.from({ length: 100 }, (_, i) => job(String(i)))
    const api = { listPostings: vi.fn().mockResolvedValueOnce(page(first, 101)).mockResolvedValueOnce(page([job('100', '联想')], 101, 2)) }
    const state = useCompanyCatalog(api)
    await state.load()
    expect(api.listPostings).toHaveBeenNthCalledWith(2, 'recruitments', { page: '2', size: '100' })
    expect(state.companies.value.find(c => c.name === '网易')?.positions).toHaveLength(100)
    expect(state.companies.value.find(c => c.name === '联想')?.positions).toHaveLength(1)
    expect(state.error.value).toBe('')
  })
  it('does not present partial counts when a later page fails, and can retry', async () => {
    const api = { listPostings: vi.fn().mockResolvedValueOnce(page(Array.from({ length: 100 }, (_, i) => job(String(i))), 101)).mockRejectedValueOnce(new Error('网络不可用')) }
    const state = useCompanyCatalog(api)
    await state.load()
    expect(state.companies.value).toEqual([])
    expect(state.error.value).toBe('网络不可用')
    api.listPostings.mockResolvedValueOnce(page([job('new')]))
    await state.load()
    expect(state.companies.value[0]?.positions).toHaveLength(1)
    expect(state.error.value).toBe('')
  })
  it('rejects inconsistent pagination, duplicate page records and oversized catalogs', async () => {
    for (const result of [page([job('same'), job('same')], 2), page([], 1), page([], 5001)]) {
      const state = useCompanyCatalog({ listPostings: vi.fn().mockResolvedValue(result) })
      await state.load()
      expect(state.companies.value).toEqual([])
      expect(state.error.value).not.toBe('')
    }
  })
  it('ignores a response after leaving the page or starting a newer refresh', async () => {
    let resolve!: (value: Page<Resource<Posting>>) => void
    const api = { listPostings: vi.fn().mockImplementationOnce(() => new Promise(yes => { resolve = yes })).mockResolvedValue(page([job('latest', '联想')])) }
    const state = useCompanyCatalog(api), old = state.load()
    await state.load(); resolve(page([job('stale')])); await old
    expect(state.companies.value.map(c => c.name)).toEqual(['联想'])
    api.listPostings.mockImplementationOnce(() => new Promise(yes => { resolve = yes }))
    const abandoned = state.load(); state.cancel(); resolve(page([job('abandoned')])); await abandoned
    expect(state.companies.value).toEqual([])
    expect(state.loading.value).toBe(false)
  })
})
