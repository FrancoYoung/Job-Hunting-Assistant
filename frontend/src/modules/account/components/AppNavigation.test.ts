import { createSSRApp, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'
import type { CurrentUser, SessionStatus } from '../api/types'
const account = vi.hoisted(() => ({ session: null as unknown }))
vi.mock('@/modules/account', async () => {
  const { accountEntryLocation } = await import('../routeAccessPolicy')
  return { useAccountSession: () => account.session, canAccessRoute: () => true, accountEntryLocation, FeatureLoginDialog: { render: () => null } }
})
import App from '../../../App.vue'

async function render(role: CurrentUser['role'] | null, path = '/jobs?keyword=vue') {
  account.session = { status: ref<SessionStatus>(role ? 'AUTHENTICATED' : 'GUEST'), user: ref(role ? { userId: 'test', username: 'fictional_user', role } : null),
    busy: ref(null), isAuthenticated: ref(Boolean(role)), initialize: vi.fn() }
  const component = { template: '<div>页面内容</div>' }
  const router = createRouter({ history: createMemoryHistory(), routes: ['/account', '/profile', '/jobs', '/resumes', '/ai-tools', '/admin/users', '/admin/jobs', '/admin/deletion-jobs'].map(path => ({ path, name: path === '/account' ? 'AccountPage' : path, component })) })
  await router.push(path); await router.isReady()
  return renderToString(createSSRApp(App).use(router))
}
describe('product navigation', () => {
  it('guests see the four business entries and a header login link carrying the current page', async () => {
    const html = await render(null)
    expect(html).toContain('/account?redirect=/jobs?keyword=vue')
    for (const label of ['个人经历库', '岗位与匹配', '简历工作台', 'AI 优化与工具']) expect(html).toContain(label)
    for (const label of ['团队开发工作区', '账号与权限', '模块负责人', '成员 A', '管理中心']) expect(html).not.toContain(label)
  })
  it('students have account settings in the header and no admin entry', async () => {
    const html = await render('STUDENT')
    expect(html).toContain('fictional_user，账号设置'); expect(html).not.toContain('管理中心'); expect(html).not.toContain('登录 / 注册')
  })
  it('only admins receive the separate management navigation', async () => {
    const html = await render('ADMIN')
    expect(html).toContain('aria-label="管理中心"')
    for (const path of ['/admin/users', '/admin/jobs', '/admin/deletion-jobs']) expect(html).toContain(`href="${path}"`)
  })
})
