import { describe, expect, it, vi } from 'vitest'
import { jobsReturnLocation, recruitmentFilters, recruitmentQuery, sourceLink, useRecruitmentCatalog } from './recruitmentCatalog'
import { emptyPosting, type Page, type Posting, type Recommendation, type Resource } from '../api/business'
const filters = recruitmentFilters({ keyword: ' Vue ', city: '杭州', education: '本科', categoryId: 'dev', page: '2' })
const posting: Resource<Posting> = { id: 'job-1', revision: 1, updatedAt: '2026-11-03', value: emptyPosting() }
const page = (items: Resource<Posting>[]): Page<Resource<Posting>> => ({ items, total: items.length, page: 1, size: 20 })
function mockApi() { return { listPostings: vi.fn().mockResolvedValue(page([])), recommend: vi.fn().mockResolvedValue([]) } }
describe('recruitment catalog', () => {
  it('normalizes URL filters and keeps valid filter state across a detail round trip', () => {
    expect(filters).toEqual({ keyword: 'Vue', city: '杭州', education: '本科', categoryId: 'dev', page: 2 })
    expect(recruitmentFilters({ page: '-3', city: ['杭州'] }).page).toBe(1)
    expect(recruitmentFilters({ page: '999999999999999999999' }).page).toBe(1)
    expect(recruitmentQuery(recruitmentFilters({}))).toEqual({})
    expect(jobsReturnLocation('/jobs?keyword=Vue&page=2')).toBe('/jobs?keyword=Vue&page=2')
    expect(jobsReturnLocation('/jobs/recruitment?company=网易&tab=jobs')).toBe('/jobs/recruitment?company=网易&tab=jobs')
    for (const url of ['//evil.test', '/jobs/../account', '/jobs?bad=\\evil', 'https://evil.test', '/jobs#foreign', '/jobs/recruitment/../account', '/jobs/recruitment?bad=\nforeign']) expect(jobsReturnLocation(url)).toBe('/jobs')
  })
  it('uses only the actual recruitment endpoint and preserves every server filter', async () => {
    const api = mockApi(), state = useRecruitmentCatalog(api)
    await state.load(filters)
    expect(api.listPostings).toHaveBeenCalledWith('recruitments', { keyword: 'Vue', city: '杭州', education: '本科', categoryId: 'dev', page: '2', size: '20' })
    expect(state.items.value).toEqual([])
    expect(state.total.value).toBe(0)
    expect(api.recommend).not.toHaveBeenCalled()
  })
  it('requests supplementary recommendations without a profile revision or page and preserves education', async () => {
    const api = mockApi(), state = useRecruitmentCatalog(api)
    const result: Recommendation = { posting, match: null, basis: 'PREFERENCE', conditions: [] }
    api.recommend.mockResolvedValueOnce([result])
    await state.load(filters, true)
    expect(api.recommend).toHaveBeenCalledWith('recruitments', { keyword: 'Vue', city: '杭州', education: '本科', categoryId: 'dev', directionId: '' }, { includeAlternatives: true })
    expect(state.ranked.value).toEqual([result])
    expect(state.items.value).toEqual([posting])
    await state.load(filters, true)
    expect(state.ranked.value).toEqual([])
  })
  it('ignores a stale response after new filters, navigation or an identity change', async () => {
    let resolve!: (value: Page<Resource<Posting>>) => void
    const api = mockApi()
    api.listPostings.mockImplementationOnce(() => new Promise(yes => { resolve = yes }))
    const state = useRecruitmentCatalog(api), old = state.load(filters)
    await state.load(recruitmentFilters({ city: '北京' }))
    resolve(page([posting])); await old
    expect(state.items.value).toEqual([])
    api.listPostings.mockImplementationOnce(() => new Promise(yes => { resolve = yes }))
    const abandoned = state.load(filters); state.cancel(); resolve(page([posting])); await abandoned
    expect(state.items.value).toEqual([])
    expect(state.loading.value).toBe(false)
  })
  it('shows an error instead of a successful empty result and supports a clean retry', async () => {
    const api = mockApi(), state = useRecruitmentCatalog(api)
    api.listPostings.mockRejectedValueOnce(new Error('暂不可用'))
    await state.load(filters)
    expect(state.error.value).toBe('暂不可用')
    await state.load(filters)
    expect(state.error.value).toBe('')
    expect(state.loading.value).toBe(false)
  })
  it('only exposes normal source links', () => {
    expect(sourceLink('https://careers.example.test/job/1')).toBe('https://careers.example.test/job/1')
    for (const link of ['javascript:alert(1)', 'data:text/html,x', '//evil.test', 'https://user:pass@example.test']) expect(sourceLink(link)).toBeNull()
  })
})
