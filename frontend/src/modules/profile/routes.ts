import type { RouteRecordRaw } from 'vue-router'
export const profileRoutes: RouteRecordRaw[] = [
  { path: '/profile', name: 'ProfilePage', component: () => import('./pages/ProfilePage.vue'), meta: { owner: 'B', title: '个人经历库' } },
  { path: '/profile/import', name: 'PdfImportPage', component: () => import('./pages/PdfImportPage.vue'), meta: { owner: 'B', title: 'PDF 导入核对' } },
  { path: '/profile/preferences', name: 'PreferencesPage', component: () => import('./pages/PreferencesPage.vue'), meta: { owner: 'B', title: '求职偏好' } },
]
