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
const usesGlassShell = computed(() => ['HomePage', 'ProfilePage', 'JobsPage', 'ResumeListPage'].includes(String(route.name)))
const usesAccountShell = computed(() => route.name === 'AccountPage' && session.isAuthenticated.value)
const usesPageFrame = computed(() => usesGlassShell.value || ['JourneyPage', 'AccountPage'].includes(String(route.name)) ||
  /^\/profile(?:\/|$)/.test(route.path))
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
{ to: '/profile', title: '我的经历' },
{ to: '/jobs', title: '找岗位' },
{ to: '/resumes', title: '我的简历' },
{ to: '/ai-tools', title: 'AI 工具' }]
</script>
<template>
  <div class="app-shell" :class="{ 'index-shell': usesPageFrame, 'glass-shell': usesGlassShell, 'account-shell': usesAccountShell }">
    <header v-if="!isAiWorkspace" class="site-header"><div class="topbar">
      <RouterLink to="/" class="brand" aria-label="见机 JobHunting 首页"><img src="@/shared/assets/jianji-logo.svg" width="126" height="42" alt="见机 JobHunting"></RouterLink>
      <nav aria-label="求职功能" class="primary-navigation">
        <RouterLink v-for="link in links" :key="link.to" :to="link.to" custom v-slot="{ href, navigate }">
          <a :href="href" :class="{ 'is-active': isMainLinkActive(link.to) }" :aria-current="isMainLinkActive(link.to) ? 'page' : undefined" @click="navigate">{{ link.title }}</a>
        </RouterLink>
      </nav>
      <div class="identity-control" aria-live="polite">
        <template v-if="isAuthenticated && user"><RouterLink to="/account" class="identity-name" :aria-label="`${user.username}，账号设置`" :title="`${user.username} · 账号设置`"><span>个人账户</span><AccountAvatar :username="user.username" /></RouterLink></template>
        <span v-else-if="status === 'LOADING'" class="badge">正在确认身份…</span>
        <template v-else-if="status === 'ERROR'"><span class="identity-warning">身份暂不可用</span><button type="button" @click="session.retry()">重试</button></template>
        <template v-else><span class="badge">{{ status === 'EXPIRED' ? '登录已过期' : status === 'DISABLED' ? '账号受限' : status === 'GUEST' ? '游客' : '未登录' }}</span><RouterLink :to="loginLocation">登录 / 注册</RouterLink><button v-if="status === 'GUEST'" type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出游客' }}</button></template>
      </div>
    </div><div v-if="isAuthenticated && user?.role === 'ADMIN'" class="admin-bar">
      <span class="admin-label">管理中心</span><nav aria-label="管理中心" class="admin-navigation"><RouterLink to="/admin/users">用户管理</RouterLink><RouterLink to="/admin/jobs">岗位数据管理</RouterLink><RouterLink to="/admin/deletion-jobs">账号删除任务</RouterLink></nav>
    </div></header>
    <ResumeSubNavigation v-if="isResumeWorkspace && !isResumeLibrary && canShowPage && isAuthenticated" />
    <JobsNavigation v-if="isJobsWorkspace && canShowPage" subnavigation :admin="isAuthenticated && user?.role === 'ADMIN'" />
    <JourneyReturnBar v-if="!isAiWorkspace" />
    <main class="app-main" :class="{ 'index-main': usesPageFrame, 'ai-workspace-main': isAiWorkspace }">
      <RouterView v-if="canShowPage" />
      <div v-else class="module-card" role="status"><h2>正在确认访问权限…</h2><p class="muted">请稍候。</p></div>
    </main>
    <FeatureLoginDialog />
  </div>
</template>
<style scoped>
.index-shell { background: #fff; }
.site-header { flex-shrink: 0; background: #fff; border-bottom: 1px solid #e9edf1; }
.topbar, .admin-bar, .app-main.index-main { width: 100%; max-width: var(--board-frame); margin-inline: auto; padding-inline: var(--board-gutter); }
.app-main.index-main { padding-block: 0; }
.app-main.ai-workspace-main { max-width: none; padding: 0; margin: 0; }
.topbar { min-height: 70px; display: grid; align-items: center; grid-template-columns: 1fr auto 1fr; gap: 20px; padding-block: 8px; }
.brand { display: inline-flex; width: fit-content; border-radius: 4px; }
.brand img { display: block; object-fit: contain; }
.primary-navigation { display: flex; align-items: center; justify-content: center; gap: 3px; }
.primary-navigation a { display: inline-flex; align-items: center; justify-content: center; min-height: 38px; padding: 7px 15px; color: #4f6072; border-radius: 7px; text-decoration: none; font-size: 14px; white-space: nowrap; transition: background-color 160ms, color 160ms; }
.primary-navigation a:hover { background: #f4f7f9; color: #264d73; }
.primary-navigation a.is-active { background: #eaf3fb; color: #28557e; font-weight: 600; }
.identity-control { display: flex; align-items: center; justify-self: end; justify-content: flex-end; gap: 9px; font-size: 12px; }
.identity-control .badge { padding: 4px 8px; background: #f1f5f8; color: #536577; }
.identity-control a { color: #274963; text-decoration: none; white-space: nowrap; }
.identity-control a:hover { text-decoration: underline; }
.identity-name { display: inline-flex; border-radius: 50%; }
.identity-control :deep(.account-avatar) { width: 33px; height: 33px; background: #eaf3fb; border: 1px solid #cbdce9; color: #2f567a; font-size: 15px; }
.identity-control button { background: #fff; border: 1px solid #d4dee6; border-radius: 6px; padding: 5px 9px; color: #485c70; }
.identity-warning { color: #86522d; }
.admin-bar, .admin-navigation { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.admin-bar { padding-block: 0 9px; }
.admin-label { margin-right: 6px; font-size: 12px; color: var(--jh-muted); }
.admin-navigation a { padding: 7px 10px; border-radius: 6px; color: #4f6072; text-decoration: none; font-size: 13px; }
.admin-navigation a:hover, .admin-navigation a.router-link-active { color: #28557e; background: #eaf3fb; }
@media (max-width: 900px) {
  .topbar { grid-template-columns: auto 1fr; row-gap: 4px; padding-block: 10px 4px; }
  .primary-navigation { grid-row: 2; grid-column: 1 / -1; justify-content: flex-start; flex-wrap: wrap; }
  .identity-control { grid-column: 2; grid-row: 1; flex-wrap: wrap; }
}
@media (max-width: 600px) {
  .topbar { column-gap: 8px; }
  .primary-navigation { justify-content: space-between; gap: 0; }
  .primary-navigation a { min-height: 34px; padding: 5px clamp(5px, 2vw, 12px); font-size: 12px; }
}
@media (prefers-reduced-motion: reduce) { .primary-navigation a { transition: none; } }
.glass-shell { min-width: 1000px; background: linear-gradient(105deg, #e6f1ff, #d4e5ff 80%, #bbd7fc); }
.glass-shell .app-main.index-main { max-width: none; padding: 0; }
.glass-shell .site-header { position: relative; z-index: 1; padding: 6px 1.8vw 0; border: 0; background: transparent; }
.glass-shell .topbar {
  min-height: 55px; max-width: 1570px; padding: 5px 2.1vw; border-radius: 36px;
  border: 1px solid #ffffffd6; background: linear-gradient(115deg, #ffffffbf, #f3f8ff69 60%, #eff7ff9c);
  box-shadow: inset 0 1px 1px #fff, 0 5px 17px #668bb315;
  -webkit-backdrop-filter: blur(16px); backdrop-filter: blur(16px);
}
.glass-shell .primary-navigation { gap: clamp(10px, 1.8vw, 30px); }
.glass-shell .primary-navigation a { position: relative; font-size: 15px; color: #20374e; }
.glass-shell .primary-navigation a.is-active { background: transparent; color: #174ed9; }
.glass-shell .primary-navigation a.is-active::after { content: ''; position: absolute; bottom: -5px; height: 3px; border-radius: 3px; background: #3066f0; left: 22%; right: 22%; }
.glass-shell .identity-control a { font-size: 14px; color: #154fde; }
.glass-shell .identity-name[aria-current="page"] { box-shadow: 0 0 0 2px white, 0 0 0 4px #5687e6; }
.app-shell {
  --header-frame: min(1160px, calc(100% - 80px));
  --header-accent: #2056be;
  --glass-rim: #ffffffd9;
  --glass-blur: blur(18px) saturate(1.18);
}
.account-shell {
  --account-frame: var(--header-frame);
  --account-accent: var(--header-accent);
  --account-muted: #485f77;
  --account-line: #7796b746;
  --account-rim: var(--glass-rim);
  --account-blur: var(--glass-blur);
  min-width: 1000px;
  background-color: #e6effa;
  background-image:
    radial-gradient(ellipse 105% 54rem at 98% -36rem, transparent 81%, #f4faff91 94%, #ffffffa8 96%, #bad2ed33 96.7%, transparent 100%),
    radial-gradient(ellipse 60rem 36rem at 98% 8rem, #b5cef5 0%, transparent 86%),
    radial-gradient(ellipse 46rem 30rem at -8% 33rem, #c2e1f2 0%, transparent 90%),
    linear-gradient(125deg, #e4f0fb, #eef4fe 57%, #d7e7f7);
}
</style>
