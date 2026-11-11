import type { RouteRecordRaw } from 'vue-router'
export const aitoolsRoutes: RouteRecordRaw[] = [
  { path: '/ai-tools', component: () => import('./pages/AiWorkspaceLayout.vue'), meta: { owner: 'E', title: 'AI 简历工作区' }, children: [
    { path: '', name: 'AiToolsPage', component: () => import('./pages/AiToolsPage.vue'), meta: { owner: 'E', title: 'AI 简历优化' } },
    { path: 'photo', name: 'PhotoPage', component: () => import('./pages/PhotoPage.vue'), meta: { owner: 'E', title: '证件照工具' } },
    { path: 'translate', name: 'TranslationPage', component: () => import('./pages/TranslationPage.vue'), meta: { owner: 'E', title: '中英互译' } },
  ] },
]
