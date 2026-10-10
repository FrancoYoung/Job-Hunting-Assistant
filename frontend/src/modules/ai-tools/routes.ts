import type { RouteRecordRaw } from 'vue-router'
export const aitoolsRoutes: RouteRecordRaw[] = [
  { path: '/ai-tools', name: 'AiToolsPage', component: () => import('./pages/AiToolsPage.vue'), meta: { owner: 'E', title: 'AI 简历优化' } },
  { path: '/ai-tools/photo', name: 'PhotoPage', component: () => import('./pages/PhotoPage.vue'), meta: { owner: 'E', title: 'AI 证件照' } },
]
