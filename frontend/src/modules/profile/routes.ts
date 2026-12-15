import type { RouteRecordRaw } from 'vue-router'
import { profileContinuationRedirect } from './domain/continuation-navigation'
export const profileRoutes: RouteRecordRaw[] = [
  { path: '/profile/forum', redirect: '/community' },
  { path: '/community', name: 'ForumPage', component: () => import('./pages/ForumPage.vue'), meta: { owner: 'B', title: '求职社区' } },
  { path: '/profile', name: 'ProfilePage', component: () => import('./pages/ProfilePage.vue'), beforeEnter: (to, from) => profileContinuationRedirect(to, from), meta: { owner: 'B', title: '个人经历库' } },
  { path: '/profile/import', name: 'PdfImportPage', component: () => import('./pages/PdfImportPage.vue'), meta: { owner: 'B', title: 'PDF 导入核对' } },
  { path: '/profile/preferences', name: 'PreferencesPage', component: () => import('./pages/PreferencesPage.vue'), meta: { owner: 'B', title: '求职偏好' } },
  { path: '/profile/continuation', name: 'ProfileContinuationPage', component: () => import('./pages/ProfileContinuationPage.vue'), meta: { owner: 'B', title: '登录资料接续' } },
]
