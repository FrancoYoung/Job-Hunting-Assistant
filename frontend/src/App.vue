<script setup lang="ts">
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { computed, onMounted } from 'vue'
import { canAccessRoute, useAccountSession, accountEntryLocation, FeatureLoginDialog, AccountAvatar, JourneyReturnBar } from '@/modules/account'
import { ResumeSubNavigation } from '@/modules/resume'
import { JobsNavigation } from '@/modules/jobs'
const session = useAccountSession()
const route = useRoute()
const canShowPage = computed(() => canAccessRoute(route, session))
const isResumeWorkspace = computed(() => /^\/resumes(?:\/|$)/.test(route.path))
const isResumeLibrary = computed(() => route.path === '/resumes' && route.query.new !== '1')
const isJobsWorkspace = computed(() => /^\/jobs(?:\/|$)/.test(route.path))
const isAiWorkspace = computed(() => /^\/ai-tools(?:\/|$)/.test(route.path) && canShowPage.value && session.isAuthenticated.value)
function isMainLinkActive(path: string) {
  if (path === '/resumes') return isResumeWorkspace.value
  if (path === '/ai-tools' && isResumeWorkspace.value) return false
  return route.path === path || route.path.startsWith(path + '/')
}
const { status, user, busy, isAuthenticated } = session
const loginLocation = computed(() => accountEntryLocation(route))
onMounted(() => { void session.initialize() })
async function signOut() {
  try { await session.logout() } catch { /* The session exposes the error and requires an explicit retry. */ }
}
const links = [{ to: '/', title: '首页' },
{ to: '/profile', title: '个人经历库' },
{ to: '/jobs', title: '岗位与匹配' },
{ to: '/resumes', title: '简历工作台' },
{ to: '/ai-tools', title: 'AI 优化与工具' }]
</script>
<template>
  <div class="app-shell">
    <header v-if="!isAiWorkspace" class="site-header"><div class="topbar">
      <div class="brand"><span class="brand-mark">J</span><div>求职助手<small>Job Hunting Assistant</small></div></div>
      <nav aria-label="求职功能" class="primary-navigation">
        <RouterLink v-for="link in links" :key="link.to" :to="link.to" custom v-slot="{ href, navigate }">
          <a :href="href" :class="{ 'is-active': isMainLinkActive(link.to) }" :aria-current="isMainLinkActive(link.to) ? 'page' : undefined" @click="navigate">{{ link.title }}</a>
        </RouterLink>
      </nav>
      <div class="identity-control" aria-live="polite">
        <template v-if="isAuthenticated && user"><RouterLink to="/account" class="identity-name" :aria-label="`${user.username}，账号设置`" :title="`${user.username} · 账号设置`"><AccountAvatar :username="user.username" /></RouterLink></template>
        <span v-else-if="status === 'LOADING'" class="badge">正在确认身份…</span>
        <template v-else-if="status === 'ERROR'"><span class="identity-warning">身份查询失败</span><button type="button" @click="session.retry()">重试</button></template>
        <template v-else><span class="badge">{{ status === 'EXPIRED' ? '登录已过期' : status === 'DISABLED' ? '账号受限' : status === 'GUEST' ? '游客' : '未登录' }}</span><RouterLink :to="loginLocation">登录 / 注册</RouterLink><button v-if="status === 'GUEST'" type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出游客' }}</button></template>
      </div>
    </div><div v-if="isAuthenticated && user?.role === 'ADMIN'" class="admin-bar">
      <span class="admin-label">管理中心</span><nav aria-label="管理中心" class="admin-navigation"><RouterLink to="/admin/users">用户管理</RouterLink><RouterLink to="/admin/jobs">岗位数据管理</RouterLink><RouterLink to="/admin/deletion-jobs">账号删除任务</RouterLink></nav>
    </div></header>
    <ResumeSubNavigation v-if="isResumeWorkspace && !isResumeLibrary && canShowPage && isAuthenticated" />
    <JobsNavigation v-if="isJobsWorkspace && canShowPage" subnavigation :admin="isAuthenticated && user?.role === 'ADMIN'" />
    <JourneyReturnBar v-if="!isAiWorkspace" />
    <main class="app-main" :class="{ 'resume-library-main': isResumeLibrary && canShowPage, 'ai-workspace-main': isAiWorkspace }">
      <RouterView v-if="canShowPage" />
      <div v-else class="module-card" role="status"><h2>正在确认访问权限…</h2><p class="muted">请稍候。</p></div>
    </main>
    <FeatureLoginDialog />
  </div>
</template>
<style scoped>
.site-header { background: #1d6b50; border-bottom: 1px solid #16543f; }
.app-main.resume-library-main { max-width: 1440px; padding: 0; }
.app-main.ai-workspace-main { max-width:none;padding:0;margin:0;width:100%; }
.topbar { max-width: 1440px; width: 100%; margin: 0 auto; min-height: 84px; padding: 18px 32px; display: flex; align-items: center; justify-content: space-between; gap: 24px; }
.brand { display: flex; flex-shrink: 0; align-items: center; gap: 10px; color: #fff; font-size: 20px; font-weight: 650; white-space: nowrap; }
.brand small { display: block; margin-top: 4px; color: #c5e2d2; font-size: 10px; font-weight: 400; }
.brand-mark { display: grid; place-items: center; width: 42px; height: 44px; background: #86d7b1; color: #14553d; border-radius: 9px; }
.primary-navigation { display: flex; align-items: center; gap: 6px; min-width: 0; overflow-x: auto; }
.primary-navigation a { flex-shrink: 0; padding: 11px 12px; border-radius: 8px; color: #e4f3ea; text-decoration: none; font-size: 14px; white-space: nowrap; }
.primary-navigation a:hover { background: #2d7a61; color: #fff; }
.primary-navigation a.is-active { background: #e8f5ed; color: #14553d; font-weight: 600; }
.identity-control { display: flex; flex-shrink: 0; align-items: center; gap: 12px; font-size: 13px; }
.identity-control a { color: #f2faf6; }
.identity-control .badge { background: #e4f2e9; color: #1d5d45; }
.identity-name { display: flex; align-items: center; gap: 10px; max-width: 220px; white-space: nowrap; }
.identity-control button { border: 1px solid #c5e2d2; border-radius: 6px; background: #fff; color: #1d5d45; padding: 7px 11px; }
.identity-warning { color: #ffe3a3; }
.admin-bar { display: flex; align-items: center; flex-wrap: wrap; gap: 16px; max-width: 1440px; margin: 0 auto; padding: 0 32px 14px; }
.admin-label { color: #c5e2d2; font-size: 12px; }
.admin-navigation { display: flex; gap: 8px; min-width: 0; max-width: 100%; overflow-x: auto; }
.admin-navigation a { flex-shrink: 0; padding: 7px 10px; border-radius: 6px; color: #e4f3ea; text-decoration: none; font-size: 13px; white-space: nowrap; }
.admin-navigation a.router-link-active { background: #e8f5ed; color: #14553d; }
@media(max-width: 1000px) { .topbar { flex-wrap: wrap; gap: 16px; padding: 16px 24px; } .identity-control { margin-left: auto; } .primary-navigation { order: 3; width: 100%; } .admin-bar { padding-left: 24px; padding-right: 24px; } }
@media(max-width: 600px) { .topbar { gap: 12px; padding: 14px 16px; } .brand { font-size: 18px; gap: 8px; } .brand small { display: none; } .brand-mark { width: 34px; height: 36px; } .identity-control { gap: 8px; font-size: 12px; } .identity-control button { padding: 7px 8px; } .identity-name { max-width: 180px; gap: 6px; } .primary-navigation { gap: 4px; } .primary-navigation a { padding: 9px 8px; font-size: 13px; } .admin-bar { padding-left: 16px; padding-right: 16px; gap: 8px; } }
</style>
<style scoped>
@media(max-width:600px){.primary-navigation{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));overflow:visible}.primary-navigation a{display:flex;align-items:center;justify-content:center;white-space:normal;min-height:42px;text-align:center;padding:8px 4px}}
</style>
