import { createSSRApp, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'
import type { CurrentUser, SessionStatus } from '../api/types'
const account = vi.hoisted(() => ({ session: null as unknown }))
vi.mock('@/modules/account', async () => {
  const { accountEntryLocation } = await import('../routeAccessPolicy')
  return { useAccountSession: () => account.session, canAccessRoute: () => true, accountEntryLocation, FeatureLoginDialog: { render: () => null }, AccountAvatar: { render: () => null }, JourneyReturnBar: { render: () => null } }
})
import App from '../../../App.vue'

async function render(role: CurrentUser['role'] | null, path = '/jobs?keyword=vue') {
  account.session = { status: ref<SessionStatus>(role ? 'AUTHENTICATED' : 'GUEST'), user: ref(role ? { userId: 'test', username: 'fictional_user', role } : null),
    busy: ref(null), isAuthenticated: ref(Boolean(role)), initialize: vi.fn() }
  const component = { template: '<div>页面内容</div>' }
  const router = createRouter({ history: createMemoryHistory(), routes: ['/', '/account', '/profile', '/jobs', '/jobs/jd', '/jobs/recruitment', '/resumes', '/resumes/editor', '/resumes/versions', '/ai-tools', '/admin/users', '/admin/jobs', '/admin/deletion-jobs'].map(path => ({ path, name: path === '/account' ? 'AccountPage' : path, component: path === '/' ? { render: () => null } : component })) })
  await router.push(path); await router.isReady()
  return renderToString(createSSRApp(App).use(router))
}
describe('product navigation', () => {
  it('guests see Home and the four business entries with a header login link carrying the current page', async () => {
    const html = await render(null)
    expect(html).toContain('/account?redirect=/jobs?keyword=vue')
    for (const label of ['首页', '我的经历', '找岗位', '我的简历', 'AI 工具']) expect(html).toContain(label)
    for (const label of ['团队开发工作区', '账号与权限', '模块负责人', '成员 A', '管理中心']) expect(html).not.toContain(label)
  })
  it('students have account settings in the header and no admin entry', async () => {
    const html = await render('STUDENT')
    expect(html).toContain('fictional_user，账号设置'); expect(html).not.toContain('管理中心'); expect(html).not.toContain('登录 / 注册')
  })
  it('uses the glass account settings layout after sign-in and the entry layout for guests', async () => {
    expect(await render('STUDENT', '/account')).toContain('glass-shell')
    expect(await render('ADMIN', '/account')).toContain('glass-shell')
    expect(await render(null, '/account')).not.toContain('glass-shell')
  })
  it('places one jobs subnavigation between the header and main content for all public jobs pages', async () => {
    for (const role of [null, 'STUDENT'] as const) {
      for (const [path, label] of [['/jobs', '职位'], ['/jobs/jd', '粘贴 JD 分析'], ['/jobs/recruitment', '公司']]) {
        const html = await render(role, path)
        const nav = html.match(/<nav[^>]*aria-label="岗位模块导航"[\s\S]*?<\/nav>/)?.[0] ?? ''
        expect(html.match(/aria-label="岗位模块导航"/g)).toHaveLength(1)
        expect(html.indexOf(nav)).toBeGreaterThan(html.indexOf('</header>'))
        expect(html.indexOf(nav)).toBeLessThan(html.indexOf('<main'))
        expect(nav).toContain('jobs-subnavigation')
        expect(nav).toMatch(new RegExp(`aria-current="page"[^>]*>${label}</a>`))
        expect(nav).not.toContain('管理岗位数据')
      }
    }
    expect(await render('STUDENT', '/profile')).not.toContain('aria-label="岗位模块导航"')
    expect(await render('ADMIN', '/jobs')).toContain('管理岗位数据')
  })
  it('only admins receive the separate management navigation', async () => {
    const html = await render('ADMIN')
    expect(html).toContain('aria-label="管理中心"')
    for (const path of ['/admin/users', '/admin/jobs', '/admin/deletion-jobs']) expect(html).toContain(`href="${path}"`)
  })
  it('shows plain creation and editor labels with their return links', async () => {
    expect(await render('STUDENT', '/resumes')).not.toContain('aria-label="简历导航"')
    const creation = await render('STUDENT', '/resumes?new=1')
    const creationNavigation = creation.match(/<nav[^>]*aria-label="简历导航"[\s\S]*?<\/nav>/)?.[0] ?? ''
    expect(creationNavigation).toMatch(/<span[^>]*>从模版创建<\/span>/)
    expect(creationNavigation).toMatch(/href="\/resumes"[^>]*>返回我的简历<\/a>/)
    expect(creationNavigation.match(/<a\s/g)).toHaveLength(1)
    expect(creationNavigation).not.toContain('>新建简历</a>')
    for (const path of ['/resumes/editor?id=demo', '/resumes/editor?draft=1&template=minimal']) {
      const html = await render('STUDENT', path)
      expect(html.match(/aria-label="简历导航"/g)).toHaveLength(1)
      const navigation = html.match(/<nav[^>]*aria-label="简历导航"[\s\S]*?<\/nav>/)?.[0] ?? ''
      expect(navigation).toMatch(/<span[^>]*>编辑简历<\/span>/)
      expect(navigation).toMatch(/href="\/resumes"[^>]*>返回我的简历<\/a>/)
      expect(navigation.match(/<a\s/g)).toHaveLength(1)
      expect(navigation).not.toContain('>新建简历</a>')
      expect(navigation).not.toContain('aria-current="page"')
      expect(navigation).not.toContain('AI 定向优化')
    }
  })
  it('lets the independent AI workspace own navigation while preserving normal product navigation elsewhere', async () => {
    const targeted = await render('STUDENT', '/ai-tools?workspace=resume')
    expect(targeted).not.toContain('aria-label="简历导航"')
    const primary = targeted.match(/<nav[^>]*aria-label="求职功能"[\s\S]*?<\/nav>/)?.[0] ?? ''
    expect(primary).toBe('')
    expect(targeted).toContain('ai-workspace-main')
    const standalone = await render('STUDENT', '/ai-tools')
    expect(standalone).not.toContain('aria-label="简历导航"')
    expect(standalone).toContain('ai-workspace-main')
    expect(await render('STUDENT', '/profile')).toContain('aria-label="求职功能"')
    expect(await render(null, '/resumes')).not.toContain('aria-label="简历导航"')
  })
})
