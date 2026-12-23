<script setup lang="ts">
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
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
const isAdmin = computed(() => session.isAuthenticated.value && session.user.value?.role === 'ADMIN')
const isAdminWorkspace = computed(() => isAdmin.value && /^\/admin\//i.test(route.path))
const usesGlassShell = computed(() => isJobsWorkspace.value || isResumeWorkspace.value || isProfileWorkspace.value || route.name === 'ForumPage' || String(route.name) === 'HomePage')
const usesAccountShell = computed(() => route.name === 'AccountPage' && session.isAuthenticated.value)
const usesPageFrame = computed(() => usesGlassShell.value || isAdminWorkspace.value || ['JourneyPage', 'AccountPage'].includes(String(route.name)))
const isAiWorkspace = computed(() => /^\/ai-tools(?:\/|$)/.test(route.path) && canShowPage.value && session.isAuthenticated.value)
function isMainLinkActive(path: string) {
  return route.path === path || route.path.startsWith(path + '/')
}
const { status, user, busy, isAuthenticated } = session
const loginLocation = computed(() => accountEntryLocation(route))
const adminLinks = [
  { to: '/admin/users', title: '用户管理' },
  { to: '/admin/jobs', title: '岗位数据管理' },
  { to: '/admin/deletion-jobs', title: '账号删除任务' },
]
const adminMenu = ref<HTMLDetailsElement | null>(null)
function closeAdminMenu(event?: Event) {
  const menu = adminMenu.value
  if (!menu?.open || (event?.target instanceof Node && menu.contains(event.target))) return
  menu.open = false
  syncMenuListeners()
}
function dismissAdminMenu() {
  closeAdminMenu()
  adminMenu.value?.querySelector('summary')?.focus()
}
function syncMenuListeners() {
  const open = adminMenu.value?.open
  for (const type of ['pointerdown', 'focusin']) {
    if (open) document.addEventListener(type, closeAdminMenu)
    else document.removeEventListener(type, closeAdminMenu)
  }
}
watch(() => route.fullPath, () => closeAdminMenu())
watch(isAdmin, () => closeAdminMenu())
onBeforeUnmount(() => closeAdminMenu())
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
  <div class="app-shell" :class="{ 'index-shell': usesPageFrame, 'glass-shell': usesGlassShell, 'account-shell': usesAccountShell, 'admin-shell': isAdminWorkspace, 'ai-workspace-shell': isAiWorkspace }">
    <header class="site-header"><div class="topbar">
      <RouterLink to="/" class="brand" aria-label="见机 JobHunting 首页"><img src="@/shared/assets/jianji-logo.svg" width="126" height="42" alt="见机 JobHunting"></RouterLink>
      <nav aria-label="求职功能" class="primary-navigation">
        <RouterLink v-for="link in links" :key="link.to" :to="link.to" custom v-slot="{ href, navigate }">
          <a :href="href" :class="{ 'is-active': isMainLinkActive(link.to) }" :aria-current="isMainLinkActive(link.to) ? 'page' : undefined" @click="navigate">{{ link.title }}</a>
        </RouterLink>
      </nav>
      <div class="identity-control" aria-live="polite">
        <details v-if="isAdmin" ref="adminMenu" class="admin-menu" :class="{ current: isAdminWorkspace }"
          @toggle="syncMenuListeners" @keydown.esc.prevent="dismissAdminMenu">
          <summary aria-label="管理中心">
            <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M12 2.5 20 6v5c0 5-3.4 8.5-8 10.5C7.4 19.5 4 16 4 11V6z"/><path d="m8.5 11.5 2.4 2.4 4.6-4.7"/>
            </svg>
            <span>管理中心</span>
          </summary>
          <nav aria-label="管理中心">
            <RouterLink v-for="link in adminLinks" :key="link.to" :to="link.to" @click="closeAdminMenu()">{{ link.title }}</RouterLink>
          </nav>
        </details>
        <template v-if="isAuthenticated && user"><RouterLink to="/account" class="identity-name" :aria-label="`${user.username}，账号设置`" :title="`${user.username} · 账号设置`"><span>{{ user.username }}</span><AccountAvatar :username="user.username" /></RouterLink><button type="button" class="quick-signout" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '退出中…' : '退出' }}</button></template>
        <span v-else-if="status === 'LOADING'" class="badge">正在确认身份…</span>
        <template v-else-if="status === 'ERROR'"><span class="identity-warning">身份暂不可用</span><button type="button" @click="session.retry()">重试</button></template>
        <template v-else><span class="badge">{{ status === 'EXPIRED' ? '登录已过期' : status === 'DISABLED' ? '账号受限' : status === 'GUEST' ? '游客' : '未登录' }}</span><RouterLink :to="loginLocation">登录 / 注册</RouterLink><button v-if="status === 'GUEST'" type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出游客' }}</button></template>
      </div>
    </div></header>
    <ResumeSubNavigation v-if="isResumeWorkspace && !isResumeLibrary && canShowPage && isAuthenticated" />
    <JobsNavigation v-if="isJobsWorkspace && canShowPage" subnavigation :admin="isAdmin" />
    <JourneyReturnBar />
    <main class="app-main" :class="{ 'index-main': usesPageFrame, 'ai-workspace-main': isAiWorkspace }">
      <nav v-if="isAdminWorkspace" aria-label="管理栏目" class="admin-tabs">
        <RouterLink v-for="link in adminLinks" :key="link.to" :to="link.to" custom v-slot="{ href, navigate }">
          <a :href="href" :aria-current="isMainLinkActive(link.to) ? 'page' : undefined" @click="navigate">{{ link.title }}</a>
        </RouterLink>
      </nav>
      <RouterView v-if="canShowPage" />
      <div v-else class="module-card" role="status"><h2>正在确认访问权限…</h2><p class="muted">请稍候。</p></div>
    </main>
    <FeatureLoginDialog />
  </div>
</template>
<style src="./styles/admin.css"></style>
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
.topbar { width: var(--header-frame); margin-inline: auto; }
.topbar { display: flex; align-items: center; gap: clamp(14px, 2.2vw, 32px); min-height: 66px; padding-block: 8px; }
.brand { display: inline-flex; flex: none; border-radius: 4px; }
.brand img { display: block; width: 112px; height: auto; }
.primary-navigation, .identity-control { display: flex; align-items: center; gap: 8px; }
.primary-navigation a {
  position: relative; display: inline-flex; align-items: center; justify-content: center;
  min-height: 38px; padding: 7px 15px; border-radius: 7px;
  color: #283f58; text-decoration: none; font-size: 14px; font-weight: 500; white-space: nowrap;
}
.primary-navigation a:hover { color: var(--header-accent); background: #ffffffa8; }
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
.site-header:has(.admin-menu[open]) { z-index: 40; }
.admin-menu { position: relative; color: #344e69; font-size: 14px; }
.admin-menu summary {
  display: flex; align-items: center; gap: 6px; min-height: 38px; padding: 0 13px 0 10px;
  border-radius: 20px; cursor: pointer; list-style: none; white-space: nowrap; font-weight: 550;
}
.admin-menu summary::-webkit-details-marker { display: none; }
.admin-menu summary::after {
  content: ''; width: 5px; height: 5px; margin: -3px 0 0 3px;
  border: solid currentColor; border-width: 0 1.5px 1.5px 0; transform: rotate(45deg);
}
.admin-menu[open] summary::after { transform: rotate(225deg); margin-top: 3px; }
.admin-menu summary:focus-visible { outline: 2px solid var(--header-accent); outline-offset: 2px; }
.admin-menu.current summary, .admin-menu summary:hover, .admin-menu[open] summary { background: #ffffffa8; color: var(--header-accent); }
.admin-menu nav {
  position: absolute; top: calc(100% + 8px); right: 0; padding: 6px; width: 164px; border: 1px solid white;
  border-radius: 14px; background: #f8fbff; box-shadow: 0 8px 28px #224a792b, 0 1px 3px #224a7912;
}
.admin-menu a { display: block; padding: 10px 14px; color: #314d68; border-radius: 9px; }
.admin-menu a:is(:hover, .router-link-active) { background: #e5efff; color: var(--header-accent); text-decoration: none; }
.admin-shell .app-main.index-main { width: var(--header-frame); max-width: none; padding: 26px 0 40px; }
.admin-tabs {
  display: flex; align-items: center; width: fit-content; max-width: 100%; margin-bottom: 22px;
  gap: 3px; padding: 3px; border: 1px solid var(--glass-rim); border-radius: 24px;
  background: #f3f8ff91; box-shadow: 0 2px 8px #294f8912, inset 0 0 0 1px #92add522;
  -webkit-backdrop-filter: var(--glass-blur); backdrop-filter: var(--glass-blur);
}
.admin-tabs a {
  border-radius: 20px; padding: 7px 19px; color: #3d5570; font: 600 14px/1.5 var(--jh-sans);
  text-decoration: none; text-align: center; white-space: nowrap;
}
.admin-tabs a:hover { background: #fff9; }
.admin-tabs a[aria-current] {
  background: linear-gradient(125deg, #396dce, var(--header-accent)); color: white;
  box-shadow: inset 0 1px 1px #ffffff36, 0 2px 5px #2b59a829;
}

.account-shell, .admin-shell {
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
  .topbar, .admin-shell .app-main.index-main { width: calc(100% - 2 * var(--board-gutter)); }
  .topbar { display: grid; grid-template-columns: auto 1fr; gap: 4px 12px; padding-block: 10px 4px; }
  .primary-navigation { grid-row: 2; grid-column: 1 / -1; flex-wrap: wrap; }
  .identity-control { grid-column: 2; grid-row: 1; flex-wrap: wrap; }
}
@media (max-width: 600px) {
  .admin-shell .app-main.index-main { padding-block: 18px 28px; }
  .admin-tabs { margin-bottom: 16px; width: 100%; }
  .admin-tabs a { flex: auto; padding: 8px 2px; font-size: clamp(12px, 3.4vw, 14px); }
  .admin-menu summary { padding-inline: 7px; gap: 3px; font-size: 13px; }
  .admin-menu nav { left: 0; right: auto; }
  .identity-control:has(.admin-menu) { gap: 5px; }
  .identity-control:has(.admin-menu) .identity-name { padding: 3px; }
  .identity-control:has(.admin-menu) .identity-name > span:first-child { display: none; }
  .primary-navigation { justify-content: space-between; gap: 0; }
  .primary-navigation a { min-height: 34px; padding: 5px clamp(5px, 2vw, 12px); font-size: 12px; }
  .primary-navigation a.is-active::after { inset-inline: 6px; }
}
@media (max-width: 575px) {
  .primary-navigation { display: grid; grid-template-columns: repeat(4, 1fr); }
  .primary-navigation a { min-height: 36px; font-size: 13px; }
}
@media (max-width: 359px) {
  .admin-menu summary span { display: none; }
  .admin-menu nav { left: -32px; }
}
@media (prefers-reduced-transparency: reduce) {
  .app-shell { --glass-blur: none; }
  .site-header { background: #f4f8fe; }
}
</style>
