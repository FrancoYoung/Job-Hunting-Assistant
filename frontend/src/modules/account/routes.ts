import type { RouteRecordRaw } from 'vue-router'
export const accountRoutes: RouteRecordRaw[] = [
  { path: '/applications', name: 'ApplicationsPage', component: () => import('./pages/ApplicationsPage.vue'), meta: { owner: 'A', title: '投递追踪' } },
  { path: '/journey', name: 'JourneyPage', component: () => import('./pages/JourneyPage.vue'), meta: { owner: 'A', title: '求职向导' } },
  { path: '/account', name: 'AccountPage', component: () => import('./pages/AccountPage.vue'), meta: { owner: 'A', title: '账号与登录' } },
  { path: '/account/continuation', name: 'AccountContinuationPage', component: () => import('./pages/ContinuationPage.vue'), meta: { owner: 'A', title: '登录后资料接续' } },
  { path: '/admin/users', name: 'UserAdminPage', component: () => import('./pages/UserAdminPage.vue'), meta: { owner: 'A', title: '用户管理' } },
  { path: '/admin/deletion-jobs', name: 'DeletionJobsPage', component: () => import('./pages/DeletionJobsPage.vue'), meta: { owner: 'A', title: '账号删除任务' } },
  { path: '/admin/deletion-jobs/:jobId', name: 'DeletionJobPage', component: () => import('./pages/DeletionJobPage.vue'), meta: { owner: 'A', title: '删除任务详情' } },
]
