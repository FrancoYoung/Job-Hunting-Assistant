import { createRouter, createWebHistory } from 'vue-router'
import { accountRoutes, installAccountRouteGuards, useAccountSession } from '@/modules/account'
import { profileRoutes } from '@/modules/profile'
import { jobsRoutes } from '@/modules/jobs'
import { resumeRoutes } from '@/modules/resume'
import { aitoolsRoutes } from '@/modules/ai-tools'
export const router = createRouter({
  history: createWebHistory(),
  routes: [{ path: '/', name: 'HomePage', component: { render: () => null }, meta: { owner: 'A', title: '首页' } }, ...accountRoutes, ...profileRoutes, ...jobsRoutes, ...resumeRoutes, ...aitoolsRoutes, { path: '/:pathMatch(.*)*', component: () => import('@/shared/components/NotFound.vue') }],
})
const disposeAccountGuards = installAccountRouteGuards(router, useAccountSession())
import.meta.hot?.dispose(disposeAccountGuards)
