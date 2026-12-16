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
const isProfileWorkspace = computed(() => /^\/profile(?:\/|$)/.test(route.path))
const usesGlassShell = computed(() => isJobsWorkspace.value || isResumeWorkspace.value || isProfileWorkspace.value || route.name === 'ForumPage' || String(route.name) === 'HomePage')
const usesAccountShell = computed(() => route.name === 'AccountPage' && session.isAuthenticated.value)
const usesPageFrame = computed(() => usesGlassShell.value || ['JourneyPage', 'AccountPage'].includes(String(route.name)))
const isAiWorkspace = computed(() => /^\/ai-tools(?:\/|$)/.test(route.path) && canShowPage.value && session.isAuthenticated.value)
function isMainLinkActive(path: string) {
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
{ to: '/ai-tools', title: 'AI 工具' },
{ to: '/applications', title: '投递追踪' },
{ to: '/community', title: '求职社区' }]
</script>
<template>
  <div class="app-shell" :class="{ 'index-shell': usesPageFrame, 'glass-shell': usesGlassShell, 'account-shell': usesAccountShell, 'ai-workspace-shell': isAiWorkspace }">
    <header class="site-header"><div class="topbar">
      <RouterLink to="/" class="brand" aria-label="见机 JobHunting 首页"><img src="@/shared/assets/jianji-logo.svg" width="126" height="42" alt="见机 JobHunting"></RouterLink>
      <nav aria-label="求职功能" class="primary-navigation">
        <RouterLink v-for="link in links" :key="link.to" :to="link.to" custom v-slot="{ href, navigate }">
          <a :href="href" :class="{ 'is-active': isMainLinkActive(link.to) }" :aria-current="isMainLinkActive(link.to) ? 'page' : undefined" @click="navigate">{{ link.title }}</a>
        </RouterLink>
      </nav>
      <div class="identity-control" aria-live="polite">
        <template v-if="isAuthenticated && user"><RouterLink to="/account" class="identity-name" :aria-label="`${user.username}，账号设置`" :title="`${user.username} · 账号设置`"><span>{{ user.username }}</span><AccountAvatar :username="user.username" /></RouterLink><button type="button" class="quick-signout" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '退出中…' : '退出' }}</button></template>
        <span v-else-if="status === 'LOADING'" class="badge">正在确认身份…</span>
        <template v-else-if="status === 'ERROR'"><span class="identity-warning">身份暂不可用</span><button type="button" @click="session.retry()">重试</button></template>
        <template v-else><span class="badge">{{ status === 'EXPIRED' ? '登录已过期' : status === 'DISABLED' ? '账号受限' : status === 'GUEST' ? '游客' : '未登录' }}</span><RouterLink :to="loginLocation">登录 / 注册</RouterLink><button v-if="status === 'GUEST'" type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出游客' }}</button></template>
      </div>
    </div><div v-if="isAuthenticated && user?.role === 'ADMIN'" class="admin-bar">
      <span class="admin-label">管理中心</span><nav aria-label="管理中心" class="admin-navigation"><RouterLink to="/admin/users">用户管理</RouterLink><RouterLink to="/admin/jobs">岗位数据管理</RouterLink><RouterLink to="/admin/deletion-jobs">账号删除任务</RouterLink></nav>
    </div></header>
    <ResumeSubNavigation v-if="isResumeWorkspace && !isResumeLibrary && canShowPage && isAuthenticated" />
    <JobsNavigation v-if="isJobsWorkspace && canShowPage" subnavigation :admin="isAuthenticated && user?.role === 'ADMIN'" />
    <JourneyReturnBar />
    <main class="app-main" :class="{ 'index-main': usesPageFrame, 'ai-workspace-main': isAiWorkspace }">
      <RouterView v-if="canShowPage" />
      <div v-else class="module-card" role="status"><h2>正在确认访问权限…</h2><p class="muted">请稍候。</p></div>
    </main>
    <FeatureLoginDialog />
  </div>
</template>
<style scoped>
.app-shell {
  --header-frame: min(1240px, calc(100% - 48px));
  --header-accent: #2056be;
  --glass-rim: #ffffffd9;
  --glass-blur: blur(18px) saturate(1.18);
  overflow-x: clip;
}
.index-shell { background: #fff; }
.app-main.index-main { width: 100%; max-width: var(--board-frame); margin-inline: auto; padding: 0 var(--board-gutter); }
.glass-shell { background: linear-gradient(105deg, #e6f1ff, #d4e5ff 80%, #bbd7fc); }
.glass-shell .app-main.index-main, .account-shell .app-main.index-main { max-width: none; padding: 0; }
.ai-workspace-shell { height: 100dvh; min-height: 0; }
.app-main.ai-workspace-main { display: flex; flex-direction: column; flex: 1 1 0; min-height: 0; max-width: none; margin: 0; padding: 0; }

.site-header {
  position: relative; z-index: 1; flex-shrink: 0;
  border-bottom: 1px solid var(--glass-rim);
  background: linear-gradient(110deg, #ffffffaa, #f5faff80 58%, #eaf3ff80);
  box-shadow: inset 0 1px 0 #fff, 0 3px 16px #526f9912;
  -webkit-backdrop-filter: var(--glass-blur); backdrop-filter: var(--glass-blur);
}
.topbar, .admin-bar { width: var(--header-frame); margin-inline: auto; }
.topbar { display: flex; align-items: center; gap: clamp(14px, 2.2vw, 32px); min-height: 66px; padding-block: 8px; }
.brand { display: inline-flex; flex: none; border-radius: 4px; }
.brand img { display: block; width: 112px; height: auto; }
.primary-navigation, .identity-control, .admin-bar, .admin-navigation { display: flex; align-items: center; gap: 8px; }
.primary-navigation a {
  position: relative; display: inline-flex; align-items: center; justify-content: center;
  min-height: 38px; padding: 7px 15px; border-radius: 7px;
  color: #283f58; text-decoration: none; font-size: 14px; font-weight: 500; white-space: nowrap;
}
.primary-navigation a:hover, .admin-navigation a:hover { color: var(--header-accent); background: #ffffffa8; }
.primary-navigation a.is-active { color: var(--header-accent); font-weight: 650; }
.primary-navigation a.is-active::after {
  content: ''; position: absolute; bottom: 0; inset-inline: 15px; height: 2px; background: currentColor; border-radius: 2px;
}
.identity-control { margin-left: auto; justify-content: flex-end; gap: 9px; font-size: 12px; }
.identity-control .badge { padding: 4px 8px; background: #ffffff8c; color: #536577; }
.identity-control a { color: var(--header-accent); text-decoration: none; white-space: nowrap; }
.identity-control a:hover { text-decoration: underline; }
.identity-name {
  display: inline-flex; align-items: center; gap: 9px; padding: 3px 4px 3px 13px; border: 1px solid var(--glass-rim); border-radius: 24px;
  background: #ffffff87; box-shadow: inset 0 1px 0 #fff, 0 2px 6px #526f9914; font-size: 14px;
}
.identity-control :deep(.account-avatar) { width: 30px; height: 30px; background: #eaf3fb; border: 1px solid #cbdce9; color: #2f567a; font-size: 15px; }
.identity-control button { background: #ffffffac; border: 1px solid #c9d7e5; border-radius: 6px; padding: 5px 9px; color: #485c70; }
.identity-warning { color: #86522d; }
.site-header :is(a, button):focus-visible { outline: 2px solid var(--header-accent); outline-offset: 2px; }
.admin-bar, .admin-navigation { flex-wrap: wrap; }
.admin-bar { padding-block: 0 9px; }
.admin-label { margin-right: 6px; font-size: 12px; color: var(--jh-muted); }
.admin-navigation a { padding: 7px 10px; border-radius: 6px; color: #4f6072; text-decoration: none; font-size: 13px; }
.admin-navigation a.router-link-active { color: var(--header-accent); background: #fff9; }

.account-shell {
  --account-frame: var(--header-frame);
  --account-accent: var(--header-accent);
  --account-muted: #485f77;
  --account-line: #7796b746;
  --account-rim: var(--glass-rim);
  --account-blur: var(--glass-blur);
  background-color: #e6effa;
  background-image:
    radial-gradient(ellipse 105% 54rem at 98% -36rem, transparent 81%, #f4faff91 94%, #ffffffa8 96%, #bad2ed33 96.7%, transparent 100%),
    radial-gradient(ellipse 60rem 36rem at 98% 8rem, #b5cef5 0%, transparent 86%),
    radial-gradient(ellipse 46rem 30rem at -8% 33rem, #c2e1f2 0%, transparent 90%),
    linear-gradient(125deg, #e4f0fb, #eef4fe 57%, #d7e7f7);
}
.identity-name > span { max-width: 10em; text-overflow: ellipsis; overflow: hidden; white-space: nowrap; }
@media (max-width: 1170px) {
  .topbar, .admin-bar { width: calc(100% - 2 * var(--board-gutter)); }
  .topbar { display: grid; grid-template-columns: auto 1fr; gap: 4px 12px; padding-block: 10px 4px; }
  .primary-navigation { grid-row: 2; grid-column: 1 / -1; flex-wrap: wrap; }
  .identity-control { grid-column: 2; grid-row: 1; flex-wrap: wrap; }
}
@media (max-width: 600px) {
  .primary-navigation { justify-content: space-between; gap: 0; }
  .primary-navigation a { min-height: 34px; padding: 5px clamp(5px, 2vw, 12px); font-size: 12px; }
  .primary-navigation a.is-active::after { inset-inline: 6px; }
}
@media (max-width: 575px) {
  .primary-navigation { display: grid; grid-template-columns: repeat(4, 1fr); }
  .primary-navigation a { min-height: 36px; font-size: 13px; }
}
@media (prefers-reduced-transparency: reduce) {
  .app-shell { --glass-blur: none; }
  .site-header { background: #f4f8fe; }
}
</style>
