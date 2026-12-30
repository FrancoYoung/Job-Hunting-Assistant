import { createSSRApp, ref, computed } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMemoryHistory, createRouter } from 'vue-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import JobsPage from './JobsPage.vue'
import JdAnalysisPage from './JdAnalysisPage.vue'
import JobAdminPage from './JobAdminPage.vue'
import PostingEditor from '../components/PostingEditor.vue'
import PositionIndex from '../components/PositionIndex.vue'
import { emptyPosting, type ProfileStatus, type Recommendation } from '../api/business'
import { recommendationBlocker } from '../model/availability'
import { useJobsAvailability } from '../model/useJobsAvailability'

vi.mock('../model/useJobsAvailability', () => ({ useJobsAvailability: vi.fn() }))
let signedIn = ref(false)
let profileStatus = ref<ProfileStatus>('NOT_READY')
beforeEach(() => {
  signedIn = ref(false)
  profileStatus = ref<ProfileStatus>('NOT_READY')
  const recommendationMessage = computed(() => recommendationBlocker(signedIn.value, profileStatus.value))
  vi.mocked(useJobsAvailability).mockReturnValue({
    signedIn: computed(() => signedIn.value), isAdmin: computed(() => signedIn.value), checking: ref(false), availabilityError: ref(''),
    capabilities: ref({ storage: 'MYSQL', aiConfigured: false, sourceConfigured: false }),
    profileStatus, matchingMessage: computed(() => signedIn.value ? '个人经历服务尚未接入' : '登录后可保存 JD 和岗位目标'),
    canMatch: computed(() => false), recommendationMessage, canRecommend: computed(() => !recommendationMessage.value),
    refreshAvailability: vi.fn(async () => {}),
  })
})
async function render(component: typeof JobsPage | typeof JdAnalysisPage | typeof JobAdminPage, path: string) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:pathMatch(.*)*', component: JobsPage }] })
  await router.push(path)
  return renderToString(createSSRApp(component).use(router))
}
describe('岗位页面的功能门槛与下一步', () => {
  it('游客看到登录说明和禁用的推荐按钮，登录链接保留当前目的地', async () => {
    const html = await render(JobsPage, '/jobs')
    expect(html).toContain('/account?redirect=/jobs')
    expect(html).toMatch(/<button[^>]*disabled[^>]*>根据我的经历推荐/)
    expect(html).toContain('招聘职位')
    expect(html).toContain('岗位推荐')
    expect(html).toContain('暂时没有可浏览的招聘职位')
    expect(html).not.toContain('HR')
    expect(html).not.toContain('aria-label="岗位模块导航"')
    expect(html).not.toContain('登录已过期')
  })
  it('无岗位 AI 配置也可以从已确认经历开启推荐', async () => {
    signedIn.value = true
    profileStatus.value = 'READY'
    const html = await render(JobsPage, '/jobs')
    expect(html).toMatch(/<button(?![^>]*disabled)[^>]*>根据我的经历推荐/)
  })
  it('推荐链接保留模式，经历未确认也可以推荐并引导补充', async () => {
    signedIn.value = true
    profileStatus.value = 'EMPTY'
    const html = await render(JobsPage, '/jobs?sort=recommended&city=杭州')
    expect(html).toContain('为你推荐的职位')
    expect(html).toContain('补充并确认经历')
    expect(html).toContain('可以先看符合求职偏好')
    expect(html).toMatch(/<button(?![^>]*disabled)[^>]*>根据我的经历推荐/)
    expect(html).toContain('当前筛选下没有可推荐的职位')
    expect(html).toContain('可以放宽城市、学历或岗位方向等筛选条件。')
  })
  it('在折叠职位详情时仍显示匹配理由和真实引用', async () => {
    const posting = { id: 'job-1', revision: 1, updatedAt: '2026-12-02', value: { ...emptyPosting(), title: '前端开发实习生' } }
    const recommendation: Recommendation = {
      posting,
      match: {
        profileId: 'test-profile', profileRevision: '1', targetId: posting.id, targetRevision: '1',
        normalizationVersion: 'test', rule: { version: 'test', corePercent: 80, bonusPercent: 20 },
        status: 'CALCULATED', score: 80, evidenceCoverage: 100, rejectedEvidence: [],
        items: [{
          requirement: { id: 'req-vue', key: 'vue', label: 'Vue 开发', group: 'CORE', weight: 1, requiredLevel: null, sourceQuote: '', learningAdvice: '' },
          status: 'MATCHED', reason: 'SUPPORTED', credit: 1, action: 'USE_EVIDENCE', nextStep: '',
          evidence: [
            { key: 'vue', factId: 'fact-project', quote: '用 Vue 编写课程项目。', level: null, explicitlyAbsent: false },
            { key: 'vue', factId: 'fact-campus', quote: '用 Vue 做了活动报名页。', level: null, explicitlyAbsent: false },
            { key: 'vue', factId: 'fact-legacy', quote: '用 Vue 做了练习。', level: null, explicitlyAbsent: false },
          ],
        }],
      },
      conditions: [{ field: '学历', expected: '本科', actual: '', status: 'UNKNOWN' }],
      experienceTitles: { 'fact-project': '课程选课系统', 'fact-campus': '校园活动报名' },
    }
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/jobs', component: JobsPage },
        { path: '/jobs/positions/:id', name: 'JobDetailPage', component: JobsPage },
      ],
    })
    await router.push('/jobs?sort=recommended')
    const html = await renderToString(createSSRApp(PositionIndex, {
      items: [posting], categories: new Map(), ranked: [recommendation], returnTo: '/jobs?sort=recommended',
    }).use(router))
    expect(html).toMatch(/aria-expanded="false"[\s\S]*推荐理由[\s\S]*课程选课系统[\s\S]*用 Vue 编写课程项目。[\s\S]*class="row-drawer"/)
    expect(html).toMatch(/<details[\s\S]*校园活动报名[\s\S]*用 Vue 做了活动报名页。[\s\S]*>已确认经历原文<[\s\S]*用 Vue 做了练习。[\s\S]*<\/details>/)
    expect(html).toContain('学历（本科） · 待核对')
    expect(html).toContain('returnTo=/jobs?sort=recommended')
  })
  it('标注两类补充岗位并保留详情回链', async () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/jobs', component: JobsPage },
        { path: '/jobs/positions/:id', name: 'JobDetailPage', component: JobsPage },
      ],
    })
    await router.push('/jobs?city=杭州&sort=recommended')
    const ranked: Recommendation[] = [{
      posting: { id: 'preferred', revision: 1, updatedAt: '2026-12-02', value: { ...emptyPosting(), title: '数据分析实习生' } },
      basis: 'PREFERENCE',
      match: null,
      conditions: [{ field: '城市偏好', expected: '杭州', actual: '杭州', status: 'MATCHED' }],
    }, {
      posting: { id: 'discovery', revision: 1, updatedAt: '2026-12-02', value: { ...emptyPosting(), title: '前端开发实习生' } },
      basis: 'DISCOVERY',
      match: null,
      conditions: [],
    }]
    const html = await renderToString(createSSRApp(PositionIndex, {
      items: ranked.map(result => result.posting), categories: new Map(), ranked, returnTo: router.currentRoute.value.fullPath,
    }).use(router))
    expect(html).toMatch(/数据分析实习生[\s\S]*符合求职偏好[\s\S]*工作城市 杭州[\s\S]*前端开发实习生[\s\S]*可先看看/)
    expect(html).not.toMatch(/recommendation-quote|match-score/)
    expect(html).toContain('returnTo=/jobs?city=')
    expect(html).toContain('%26sort=recommended')
  })
  it('预览按链接筛选示例公司，保留返回真实职位的入口', async () => {
    const html = await render(JobsPage, '/jobs?preview=1&keyword=山序&city=杭州')
    expect(html).toContain('1 个示例职位')
    expect(html).toContain('产品设计实习生')
    expect(html).not.toContain('前端开发实习生')
    expect(html).toContain('查看真实职位')
    expect(html).not.toContain('/jobs/positions/preview-')
    expect(html).not.toContain('查看职位详情')
  })
  it('带筛选条件的页码超出范围时，可以返回筛选结果第一页', async () => {
    const html = await render(JobsPage, '/jobs?preview=1&city=杭州&page=9')
    expect(html).toContain('本页没有职位')
    expect(html).toContain('返回第一页')
    expect(html).not.toContain('没有符合条件的职位')
  })
  it('未配置 AI 的 JD 页面保留人工核对路径且不重复公共子导航', async () => {
    signedIn.value = true
    const html = await render(JdAnalysisPage, '/jobs/jd')
    expect(html).toContain('AI 提取尚未配置')
    expect(html).toContain('手工填写岗位名称')
    expect(html).toContain('个人经历服务尚未接入')
    expect(html).not.toContain('aria-label="岗位模块导航"')
    expect(html).toContain('保存原文并开始核对')
    expect(html).not.toContain('已保存岗位目标')
  })
  it('后台有独立的官方采集入口，未配置自定义来源仍可手工录入', async () => {
    signedIn.value = true
    const html = await render(JobAdminPage, '/admin/jobs')
    expect(html).toContain('href="/jobs"')
    expect(html).not.toContain('aria-label="岗位模块导航"')
    expect(html).toMatch(/aria-pressed="true"[^>]*>岗位画像/)
    expect(html).toMatch(/aria-pressed="false"[^>]*>招聘职位/)
    expect(html).toContain('岗位分类管理')
    expect(html).toMatch(/<button disabled[^>]*>执行一次采集/)
    expect(html).toContain('采集来源尚未配置')
    expect(html).toContain('仍可使用官方采集')
    expect(html).toContain('手工新增招聘职位')
    expect(html).toContain('草稿和归档记录不会出现在学生列表')
    expect(html).toContain('官方实习与校招采集')
    expect(html).toContain('一键采集并更新')
    expect(html).toContain('人工修改或归档的职位保留')
  })
  it('个人经历状态不可用时仍以岗位接口返回值判断自定义采集是否已配置', async () => {
    signedIn.value = true
    const state = useJobsAvailability()
    state.capabilities.value = { storage: 'MYSQL', aiConfigured: false, sourceConfigured: true }
    state.availabilityError.value = '功能状态检查失败，请刷新后重试。'
    const html = await render(JobAdminPage, '/admin/jobs')
    expect(html).toMatch(/自定义 JSON 来源采集<small[^>]*>已配置/)
    expect(html).toMatch(/<button(?![^>]*disabled)[^>]*>执行一次采集/)
    expect(html).not.toContain('配置检查失败')
  })
  it('岗位管理与普通 JD 核对使用各自的表单操作', async () => {
    const editor = (mode: 'jd' | 'profiles' | 'recruitments') =>
      renderToString(createSSRApp(PostingEditor, { value: emptyPosting(), mode, busy: false }))
    const description = await editor('jd')
    expect(description).toContain('确认岗位要求')
    expect(description).not.toMatch(/admin-(editor|btn)|保存岗位/)
    const profile = await editor('profiles')
    expect(profile).toContain('分类')
    expect(profile).not.toContain('公司名称')
    const recruitment = await editor('recruitments')
    expect(recruitment).toContain('公司名称')
    expect(recruitment).toContain('对应岗位方向')
    for (const html of [profile, recruitment]) {
      expect(html).toContain('admin-editor')
      expect(html).toContain('保存岗位')
    }
  })
})
