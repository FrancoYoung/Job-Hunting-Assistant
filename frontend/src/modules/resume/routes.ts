import type { RouteRecordRaw } from 'vue-router'
export const resumeRoutes: RouteRecordRaw[] = [
  { path: '/resumes', name: 'ResumeListPage', component: () => import('./pages/ResumeListPage.vue'), meta: { owner: 'D', title: '我的简历' } },
  { path: '/resumes/editor', name: 'ResumeEditorPage', component: () => import('./pages/ResumeEditorPage.vue'), meta: { owner: 'D', title: '简历工作台' } },
  { path: '/resumes/versions', name: 'ResumeVersionsPage', component: () => import('./pages/ResumeVersionsPage.vue'), meta: { owner: 'D', title: '简历版本' } },
]
