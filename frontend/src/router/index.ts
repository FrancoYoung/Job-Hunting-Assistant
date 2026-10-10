import { createRouter, createWebHistory } from 'vue-router'
import { accountRoutes } from '@/modules/account'
import { profileRoutes } from '@/modules/profile'
import { jobsRoutes } from '@/modules/jobs'
import { resumeRoutes } from '@/modules/resume'
import { aitoolsRoutes } from '@/modules/ai-tools'
export const router = createRouter({
  history: createWebHistory(),
  routes: [{ path: '/', redirect: '/profile' }, ...accountRoutes, ...profileRoutes, ...jobsRoutes, ...resumeRoutes, ...aitoolsRoutes, { path: '/:pathMatch(.*)*', component: () => import('@/shared/components/NotFound.vue') }],
})
