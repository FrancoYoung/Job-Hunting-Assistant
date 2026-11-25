<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { AccountAvatar, useAccountSession, useJobJourney } from '@/modules/account'
import { provideWorkspace } from '../composables/useWorkspace'
import { groupConversations, conversationStateLabel } from '../model/workspace'
import '@/styles/hero-scenery.css'

const workspace = provideWorkspace()
const account = useAccountSession()
const route = useRoute()
const journey = useJobJourney()
const search = ref('')
const mobileOpen = ref(false)
const collapsed = ref<string[]>([])
const sidebarClose = ref<HTMLButtonElement>()
const sidebarToggle = ref<HTMLButtonElement>()

const toolLinks = [
  { path: '/ai-tools', name: '简历对话' },
  { path: '/ai-tools/photo', name: '证件照' },
  { path: '/ai-tools/translate', name: '中英互译' },
]
const groups = computed(() => groupConversations(workspace.resumes.value, workspace.conversations.value, search.value))
const activeResume = computed(() => {
  const id = route.query.resumeId ?? workspace.conversations.value.find(item => item.id === route.query.conversationId)?.resumeId
  return workspace.resumes.value.find(item => item.id === id)
})
const navigationQuery = computed(() => ({
  ...(typeof route.query.resumeId === 'string' ? { resumeId: route.query.resumeId } : {}),
  ...(typeof route.query.conversationId === 'string' ? { conversationId: route.query.conversationId } : {}),
  ...(typeof route.query.versionId === 'string' ? { versionId: route.query.versionId } : {}),
  ...(typeof route.query.targetId === 'string' ? { targetId: route.query.targetId } : {}),
}))
function toggle(id: string) {
  collapsed.value = collapsed.value.includes(id) ? collapsed.value.filter(key => key !== id) : [...collapsed.value, id]
}
function resize() { if (window.innerWidth > 700) mobileOpen.value = false }
watch([account.status, () => account.user.value?.userId], () => {
  journey.bindOwner(account.isAuthenticated.value ? account.user.value?.userId ?? null : null)
  if (journey.state.value.active) journey.step(4)
}, { immediate: true })
watch(mobileOpen, async open => {
  await nextTick()
  if (open) sidebarClose.value?.focus()
  else sidebarToggle.value?.focus()
})
watch(() => route.fullPath, () => { mobileOpen.value = false })
watch(search, value => { if (value.trim()) collapsed.value = [] })
watch(account.epoch, () => { search.value = ''; collapsed.value = []; mobileOpen.value = false })
onMounted(() => window.addEventListener('resize', resize))
onUnmounted(() => window.removeEventListener('resize', resize))
</script>

<template>
  <section class="ai-studio" aria-label="AI 工具工作区" @keydown.esc="mobileOpen = false">
    <div class="hero-scenery studio-scenery" aria-hidden="true"></div>
    <header class="studio-toolbar" :inert="mobileOpen || undefined">
      <div class="studio-brand-area">
        <button ref="sidebarToggle" class="mobile-menu" type="button" aria-label="展开简历与会话侧栏"
          :aria-expanded="mobileOpen" aria-controls="ai-history" @click="mobileOpen = true">☰</button>
        <RouterLink to="/" class="studio-brand" aria-label="见机 JobHunting 首页">
          <img src="@/shared/assets/jianji-logo.svg" width="126" height="42" alt="见机 JobHunting">
        </RouterLink>
      </div>
      <nav aria-label="AI 工具栏" class="studio-tools">
        <RouterLink v-for="tool in toolLinks" :key="tool.path" :to="{ path: tool.path, query: navigationQuery }"
          exact-active-class="tool-active">{{ tool.name }}</RouterLink>
      </nav>
      <div class="toolbar-account">
        <RouterLink v-if="activeResume" :to="{ path: '/resumes/editor', query: { id: activeResume.id } }"
          class="return-resume" :title="activeResume.name">返回这份简历 <span aria-hidden="true">↗</span></RouterLink>
        <RouterLink v-else to="/resumes" class="return-resume">我的简历 <span aria-hidden="true">↗</span></RouterLink>
        <RouterLink v-if="account.user.value" to="/account" class="account-link"
          :aria-label="account.user.value.username + '，账号设置'" :title="account.user.value.username + ' · 账号设置'">
          <AccountAvatar :username="account.user.value.username" />
        </RouterLink>
      </div>
    </header>

    <div class="workspace-body">
      <button v-if="mobileOpen" type="button" class="sidebar-backdrop" aria-label="关闭侧栏" @click="mobileOpen = false"></button>
      <aside id="ai-history" class="studio-sidebar" :class="{ 'mobile-open': mobileOpen }" aria-labelledby="history-title">
        <header class="sidebar-heading">
          <h2 id="history-title">简历与会话</h2>
          <button class="icon-control" type="button" :disabled="workspace.loading.value" aria-label="刷新简历与会话"
            title="刷新简历与会话" @click="workspace.refresh">↻</button>
          <button ref="sidebarClose" class="mobile-sidebar-close" type="button" aria-label="收起简历与会话侧栏" @click="mobileOpen = false">×</button>
        </header>
        <RouterLink v-if="route.query.conversationId || route.path !== '/ai-tools'" class="sidebar-new"
          :to="{ path: '/ai-tools', query: activeResume ? { resumeId: activeResume.id } : {} }">
          <span aria-hidden="true">＋</span>新会话
        </RouterLink>
        <RouterLink v-else to="/resumes?new=1" class="sidebar-new"><span aria-hidden="true">＋</span>新建简历</RouterLink>
        <label class="sidebar-search"><i aria-hidden="true"></i><span class="sr-only">搜索简历或会话</span>
          <input v-model="search" type="search" placeholder="搜索简历或会话" aria-controls="resume-tree">
        </label>

        <nav id="resume-tree" class="resume-tree" aria-label="按简历组织的会话">
          <p v-if="workspace.loading.value && !groups.length" class="sidebar-empty" role="status">正在读取简历…</p>
          <p v-else-if="!groups.length && !workspace.error.value" class="sidebar-empty" role="status">
            {{ search.trim() ? '没有匹配的简历或会话' : '暂无简历和会话' }}
          </p>
          <section v-for="group in groups" :key="group.id" class="resume-group">
            <div class="group-heading" :class="{ selected: activeResume?.id === group.id }">
              <button v-if="group.conversations.length" type="button" class="group-toggle" :aria-expanded="!collapsed.includes(group.id)"
                :aria-label="(collapsed.includes(group.id) ? '展开' : '收起') + group.name" @click="toggle(group.id)">
                <i aria-hidden="true"></i>
              </button>
              <i v-else class="group-file" aria-hidden="true"></i>
              <RouterLink v-if="group.available" :to="{ path: '/ai-tools', query: { resumeId: group.id } }"
                :aria-current-value="route.query.resumeId === group.id && !route.query.conversationId ? 'page' : 'false'" :title="group.name">{{ group.name }}</RouterLink>
              <span v-else class="group-unavailable">{{ group.name }}</span>
              <RouterLink v-if="group.available" class="group-new" aria-current-value="false" :aria-label="'为' + group.name + '新建会话'" title="新建会话"
                :to="{ path: '/ai-tools', query: { resumeId: group.id } }">＋</RouterLink>
            </div>
            <div v-if="group.conversations.length && !collapsed.includes(group.id)" class="group-conversations">
              <RouterLink v-for="conversation in group.conversations" :key="conversation.id"
                :to="{ path: '/ai-tools', query: { ...(conversation.resumeId ? { resumeId: conversation.resumeId } : {}), conversationId: conversation.id } }"
                :class="{ active: route.query.conversationId === conversation.id }" :aria-current-value="route.query.conversationId === conversation.id ? 'page' : 'false'">
                <span class="conversation-dot" :class="conversation.state" aria-hidden="true"></span>
                <span class="conversation-title" :title="conversation.title">{{ conversation.title }}</span>
                <small>{{ conversationStateLabel(conversation.state) }}</small>
              </RouterLink>
            </div>
          </section>
        </nav>

        <footer class="sidebar-footer">
          <div class="provider-connection">
            <button type="button" :disabled="workspace.checking.value || !workspace.info.value?.configured"
              @click="workspace.checkConnection">{{ workspace.checking.value ? '正在检测 AI…' : '检测 AI 连接' }}</button>
            <p v-if="workspace.connectionMessage.value" role="status">{{ workspace.connectionMessage.value }}</p>
            <small v-else-if="workspace.info.value?.configured === false">AI 服务尚未配置</small>
          </div>
          <nav class="workspace-return" aria-label="求职功能">
            <RouterLink to="/profile">我的经历</RouterLink>
            <RouterLink to="/jobs">找岗位</RouterLink>
            <RouterLink v-if="activeResume" to="/resumes">简历库</RouterLink>
          </nav>
        </footer>
      </aside>
      <div class="studio-main" :inert="mobileOpen || undefined">
        <p v-if="workspace.error.value" class="workspace-error" role="alert">{{ workspace.error.value }}
          <button type="button" :disabled="workspace.loading.value" @click="workspace.refresh">重新读取</button>
        </p>
        <RouterView />
      </div>
    </div>
  </section>
</template>

<style scoped src="../workspace.css"></style>
