import { createRouter, createWebHistory } from 'vue-router'
import { accountRoutes, HomePage, installAccountRouteGuards, useAccountSession } from '@/modules/account'
import { profileRoutes } from '@/modules/profile'
import { jobsRoutes } from '@/modules/jobs'
import { resumeRoutes } from '@/modules/resume'
import { aitoolsRoutes } from '@/modules/ai-tools'
export const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.path !== from.path || to.query.new !== from.query.new || to.query.id !== from.query.id) return { top: 0 }
    return false
  },
  routes: [{ path: '/', name: 'HomePage', component: HomePage, meta: { owner: 'A', title: '首页' } }, ...accountRoutes, ...profileRoutes, ...jobsRoutes, ...resumeRoutes, ...aitoolsRoutes, { path: '/:pathMatch(.*)*', component: () => import('@/shared/components/NotFound.vue') }],
})
const disposeAccountGuards = installAccountRouteGuards(router, useAccountSession())
router.afterEach(to => {
  if (typeof document === 'undefined') return
  const title = typeof to.meta.title === 'string' ? to.meta.title.trim() : ''
  document.title = title ? `${title} · 见机 JobHunting` : '见机 JobHunting'
})
import.meta.hot?.dispose(disposeAccountGuards)
