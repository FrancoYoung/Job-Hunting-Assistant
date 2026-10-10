import type { RouteRecordRaw } from 'vue-router'
export const accountRoutes: RouteRecordRaw[] = [
  { path: '/account', name: 'AccountPage', component: () => import('./pages/AccountPage.vue'), meta: { owner: 'A', title: '账号与登录' } },
  { path: '/admin/users', name: 'UserAdminPage', component: () => import('./pages/UserAdminPage.vue'), meta: { owner: 'A', title: '用户管理' } },
]
