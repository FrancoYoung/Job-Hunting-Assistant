import type { RouteRecordRaw } from 'vue-router'
export const jobsRoutes: RouteRecordRaw[] = [
  { path: '/jobs', name: 'JobsPage', component: () => import('./pages/JobsPage.vue'), meta: { owner: 'C', title: '了解岗位方向' } },
  { path: '/jobs/jd', name: 'JdAnalysisPage', component: () => import('./pages/JdAnalysisPage.vue'), meta: { owner: 'C', title: '粘贴 JD 分析' } },
  { path: '/jobs/recruitment', name: 'RecruitmentPage', component: () => import('./pages/RecruitmentPage.vue'), meta: { owner: 'C', title: '查找公司职位' } },
  { path: '/admin/jobs', name: 'JobAdminPage', component: () => import('./pages/JobAdminPage.vue'), meta: { owner: 'C', title: '岗位数据管理' } },
]
