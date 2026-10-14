<script setup lang="ts">
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { computed, onMounted } from 'vue'
import { canAccessRoute, useAccountSession } from '@/modules/account'
const session = useAccountSession()
const route = useRoute()
const canShowPage = computed(() => canAccessRoute(route, session))
const { status, user, busy, isAuthenticated } = session
onMounted(() => { void session.initialize() })
async function signOut() {
  try { await session.logout() } catch { /* The session exposes the error and requires an explicit retry. */ }
}
const links = [{ to: '/account', title: '账号与权限', owner: 'A' },
{ to: '/profile', title: '个人经历库', owner: 'B' },
{ to: '/jobs', title: '岗位与匹配', owner: 'C' },
{ to: '/resumes', title: '简历工作台', owner: 'D' },
{ to: '/ai-tools', title: 'AI 优化与工具', owner: 'E' }]
</script>
<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand"><span class="brand-mark">J</span><div>求职助手<small>Job Hunting Assistant</small></div></div>
      <p class="nav-label">团队开发工作区</p>
      <nav aria-label="业务模块"><RouterLink v-for="link in links" :key="link.to" :to="link.to"><span>{{ link.title }}</span><small>{{ link.owner }}</small></RouterLink></nav>
      <div class="sidebar-note">五个模块 · 同一份事实库<br>模块负责人独立开发，公开接口协作。</div>
    </aside>
    <div class="content-shell"><header class="topbar"><span>大学生智能求职助手</span>
      <div class="identity-control" aria-live="polite">
        <template v-if="isAuthenticated && user"><RouterLink to="/account" class="identity-name">{{ user.username }}</RouterLink><button type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出' }}</button></template>
        <span v-else-if="status === 'LOADING'" class="badge">正在确认身份…</span>
        <template v-else-if="status === 'ERROR'"><span class="identity-warning">身份查询失败</span><button type="button" @click="session.retry()">重试</button></template>
        <template v-else><span class="badge">{{ status === 'EXPIRED' ? '登录已过期' : status === 'DISABLED' ? '账号受限' : status === 'GUEST' ? '游客' : '未登录' }}</span><RouterLink to="/account">登录 / 注册</RouterLink><button v-if="status === 'GUEST'" type="button" :disabled="Boolean(busy)" @click="signOut">{{ busy === 'LOGOUT' ? '正在退出…' : '退出游客' }}</button></template>
      </div>
    </header><main>
      <p v-if="route.name === 'PhotoPage'" class="photo-policy-note">证件照页面当前为占位，访问政策待与模块 E 确认。</p>
      <RouterView v-if="canShowPage" />
      <div v-else class="module-card" role="status"><h2>正在确认访问权限…</h2><p class="muted">请稍候。</p></div>
    </main></div>
  </div>
</template>
<style scoped>
.identity-control { display: flex; align-items: center; gap: 14px; font-size: 13px; }
.identity-name { max-width: 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.identity-control button { border: 1px solid #d4e2e1; border-radius: 6px; background: #fff; color: #24565a; padding: 7px 11px; }
.identity-warning { color: #983831; }
.photo-policy-note { background: #fff6df; color: #71541d; padding: 12px 16px; border-radius: 6px; font-size: 13px; }
@media(max-width: 500px) { .topbar { flex-wrap: wrap; gap: 14px; } .identity-name { max-width: 120px; } }
</style>
