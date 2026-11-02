<script setup lang="ts">
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { computed, onMounted } from 'vue'
import { canAccessRoute, useAccountSession, accountEntryLocation, FeatureLoginDialog } from '@/modules/account'
const session = useAccountSession()
const route = useRoute()
const canShowPage = computed(() => canAccessRoute(route, session))
const { status, user, busy, isAuthenticated } = session
const loginLocation = computed(() => accountEntryLocation(route))
onMounted(() => { void session.initialize() })
async function signOut() {
  try { await session.logout() } catch { /* The session exposes the error and requires an explicit retry. */ }
}
const links = [{ to: '/profile', title: '个人经历库' },
{ to: '/jobs', title: '岗位与匹配' },
{ to: '/resumes', title: '简历工作台' },
{ to: '/ai-tools', title: 'AI 优化与工具' }]
</script>
<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand"><span class="brand-mark">J</span><div>求职助手<small>Job Hunting Assistant</small></div></div>
      <p class="nav-label">求职工作台</p>
      <nav aria-label="求职功能"><RouterLink v-for="link in links" :key="link.to" :to="link.to">{{ link.title }}</RouterLink></nav>
      <template v-if="isAuthenticated && user?.role === 'ADMIN'">
        <p class="nav-label admin-label">管理中心</p>
        <nav aria-label="管理中心"><RouterLink to="/admin/users">用户管理</RouterLink><RouterLink to="/admin/jobs">岗位数据管理</RouterLink><RouterLink to="/admin/deletion-jobs">账号删除任务</RouterLink></nav>
      </template>
      <div class="sidebar-note">整理真实经历，准备适合目标岗位的简历。</div>
    </aside>
    <div class="content-shell"><header class="topbar"><span>大学生智能求职助手</span>
      <div class="identity-control" aria-live="polite">
        <template v-if="isAuthenticated && user"><RouterLink to="/account" class="identity-name" :aria-label="`${user.username}，账号设置`" title="账号设置">{{ user.username }}<span class="settings-label">账号设置</span></RouterLink></template>
        <span v-else-if="status === 'LOADING'" class="badge">正在确认身份…</span>
        <template v-else-if="status === 'ERROR'"><span class="identity-warning">身份查询失败</span><button type="button" @click="session.retry()">重试</button></template>
        <template v-else><span class="badge">{{ status === 'EXPIRED' ? '登录已过期' : status === 'DISABLED' ? '账号受限' : status === 'GUEST' ? '游客' : '未登录' }}</span><RouterLink :to="loginLocation">登录 / 注册</RouterLink><button v-if="status === 'GUEST'" type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出游客' }}</button></template>
      </div>
    </header><main>
      <RouterView v-if="canShowPage" />
      <div v-else class="module-card" role="status"><h2>正在确认访问权限…</h2><p class="muted">请稍候。</p></div>
    </main></div>
    <FeatureLoginDialog />
  </div>
</template>
<style scoped>
.identity-control { display: flex; align-items: center; gap: 14px; font-size: 13px; }
.identity-name { max-width: 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.settings-label { margin-left: 10px; color: #64777e; font-size: 12px; }.admin-label { margin-top: 24px; }
.identity-control button { border: 1px solid #d4e2e1; border-radius: 6px; background: #fff; color: #24565a; padding: 7px 11px; }
.identity-warning { color: #983831; }
@media(max-width: 500px) { .topbar { flex-wrap: wrap; gap: 14px; } .identity-name { max-width: 120px; } }
</style>
