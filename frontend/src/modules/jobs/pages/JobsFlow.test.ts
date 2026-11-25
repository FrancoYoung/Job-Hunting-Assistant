import { createSSRApp, ref, computed } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMemoryHistory, createRouter } from 'vue-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import JobsPage from './JobsPage.vue'
import JdAnalysisPage from './JdAnalysisPage.vue'
import JobAdminPage from './JobAdminPage.vue'
import { useJobsAvailability } from '../model/useJobsAvailability'

vi.mock('../model/useJobsAvailability', () => ({ useJobsAvailability: vi.fn() }))
let signedIn = ref(false)
beforeEach(() => {
  signedIn = ref(false)
  vi.mocked(useJobsAvailability).mockReturnValue({
    signedIn: computed(() => signedIn.value), isAdmin: computed(() => signedIn.value), checking: ref(false), availabilityError: ref(''),
    capabilities: ref({ storage: 'MYSQL', aiConfigured: false, sourceConfigured: false }),
    profileStatus: ref('NOT_READY' as const), matchingMessage: computed(() => signedIn.value ? '个人经历服务尚未接入' : '登录后可保存 JD 和岗位目标'),
    canMatch: computed(() => false), refreshAvailability: vi.fn(async () => {}),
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
    expect(html).toContain('岗位 AI 服务')
    expect(html).toContain('暂时没有可浏览的招聘职位')
    expect(html).not.toContain('HR')
    expect(html).not.toContain('aria-label="岗位模块导航"')
    expect(html).not.toContain('登录已过期')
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
    expect(html).toMatch(/<button disabled[^>]*>执行一次采集/)
    expect(html).toContain('采集来源尚未配置')
    expect(html).toContain('手工新增招聘职位')
    expect(html).toContain('草稿和归档记录不会出现在学生列表')
    expect(html).toContain('官方实习与校招采集')
    expect(html).toContain('一键采集并更新')
    expect(html).toContain('人工修改或归档的职位保留')
  })
})
