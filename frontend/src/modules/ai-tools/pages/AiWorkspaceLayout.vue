<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { useAccountSession, useJobJourney } from '@/modules/account'
import { provideWorkspace } from '../composables/useWorkspace'
import { groupConversations, conversationStateLabel } from '../model/workspace'
const workspace = provideWorkspace(), account = useAccountSession(), route = useRoute()
const journey = useJobJourney()
watch([account.status, () => account.user.value?.userId], () => { journey.bindOwner(account.isAuthenticated.value ? account.user.value?.userId ?? null : null); if (journey.state.value.active) journey.step(4) }, { immediate: true })
const search = ref(''), mobileOpen = ref(false), collapsed = ref<string[]>([])
const sidebarClose = ref<HTMLButtonElement>(), sidebarToggle = ref<HTMLButtonElement>()
watch(mobileOpen, open => { void nextTick(() => { if (open) sidebarClose.value?.focus(); else sidebarToggle.value?.focus() }) })
function resize() { if (window.innerWidth > 700) mobileOpen.value = false }
onMounted(() => window.addEventListener('resize', resize))
onUnmounted(() => window.removeEventListener('resize', resize))
const groups = computed(() => groupConversations(workspace.resumes.value, workspace.conversations.value, search.value))
const activeResume = computed(() => workspace.resumes.value.find(r => r.id === route.query.resumeId))
const navigationQuery = computed(() => ({ ...(typeof route.query.resumeId === 'string' ? { resumeId: route.query.resumeId } : {}), ...(typeof route.query.conversationId === 'string' ? { conversationId: route.query.conversationId } : {}), ...(typeof route.query.versionId === 'string' ? { versionId: route.query.versionId } : {}) }))
function toggle(id: string) { collapsed.value = collapsed.value.includes(id) ? collapsed.value.filter(x => x !== id) : [...collapsed.value, id] }
watch(() => route.fullPath, () => { mobileOpen.value = false })
watch(account.epoch, () => { search.value = ''; collapsed.value = []; mobileOpen.value = false })
</script>
<template>
  <section class="ai-studio" @keydown.esc="mobileOpen = false">
    <button v-if="mobileOpen" class="sidebar-backdrop" aria-label="关闭侧栏" @click="mobileOpen = false"></button>
    <aside class="studio-sidebar" :class="{ 'mobile-open': mobileOpen }" aria-label="简历与会话">
      <button ref="sidebarClose" class="mobile-sidebar-close" aria-label="收起简历与会话侧栏" @click="mobileOpen = false">×</button>
      <RouterLink to="/" class="studio-brand"><span class="studio-mark">J</span><div>求职助手 <small>AI 简历工作区</small></div></RouterLink>
      <RouterLink :to="{ path: '/ai-tools', query: activeResume ? { resumeId: activeResume.id } : {} }" class="sidebar-new">＋ 新会话 <span aria-hidden="true">↗</span></RouterLink>
      <label class="sidebar-search"><span class="sr-only">搜索简历或会话</span><input v-model="search" type="search" placeholder="搜索简历或会话"></label>
      <div class="sidebar-section-title"><span>我的简历</span><button :disabled="workspace.loading.value" aria-label="刷新简历与会话" @click="workspace.refresh">↻</button><RouterLink to="/resumes?new=1" aria-label="创建新简历">＋</RouterLink></div>
      <nav class="resume-tree" aria-label="按简历组织的会话">
        <p v-if="workspace.loading.value && !groups.length" class="sidebar-empty" role="status">正在读取简历…</p>
        <p v-else-if="!groups.length" class="sidebar-empty">{{ search ? '没有匹配的简历或会话' : '还没有简历，从创建一份开始。' }}</p>
        <section v-for="group in groups" :key="group.id" class="resume-group">
          <div class="group-heading" :class="{ selected: route.query.resumeId === group.id }"><button class="group-toggle" :aria-expanded="!collapsed.includes(group.id)" :aria-label="`${collapsed.includes(group.id) ? '展开' : '收起'}${group.name}`" @click="toggle(group.id)">{{ collapsed.includes(group.id) ? '›' : '⌄' }}</button><RouterLink v-if="group.available" :to="{ path: '/ai-tools', query: { resumeId: group.id } }" :title="group.name"><span aria-hidden="true">▤</span> {{ group.name }}</RouterLink><span v-else class="group-unavailable">{{ group.name }}</span><RouterLink v-if="group.available" class="group-new" :aria-label="`为${group.name}新建会话`" :to="{ path: '/ai-tools', query: { resumeId: group.id } }">＋</RouterLink></div>
          <div v-if="!collapsed.includes(group.id)" class="group-conversations"><RouterLink v-for="conversation in group.conversations" :key="conversation.id" :to="{ path: '/ai-tools', query: { ...(conversation.resumeId ? { resumeId: conversation.resumeId } : {}), conversationId: conversation.id } }" :class="{ active: route.query.conversationId === conversation.id }" :aria-current="route.query.conversationId === conversation.id ? 'page' : undefined"><span class="conversation-dot" :class="conversation.state" aria-hidden="true"></span><span class="conversation-title">{{ conversation.title }}</span><small>{{ conversationStateLabel(conversation.state) }}</small></RouterLink><p v-if="!group.conversations.length" class="no-conversations">尚无会话，点击 ＋ 开始</p></div>
        </section>
      </nav>
      <footer class="sidebar-footer"><div class="provider-connection"><button :disabled="workspace.checking.value || !workspace.info.value?.configured" @click="workspace.checkConnection">{{ workspace.checking.value ? '正在检测 AI…' : '检测 AI 连接' }}</button><p v-if="workspace.connectionMessage.value" role="status">{{ workspace.connectionMessage.value }}</p><small v-if="!workspace.info.value?.configured">AI 服务暂不可用，请稍后重试</small></div><RouterLink :to="activeResume ? { path: '/resumes/editor', query: { id: activeResume.id } } : '/resumes'">{{ activeResume ? '← 返回这份简历' : '← 我的简历' }}</RouterLink><nav class="workspace-return" aria-label="求职功能"><RouterLink to="/profile">经历库</RouterLink><RouterLink to="/jobs">岗位与匹配</RouterLink><RouterLink to="/resumes">我的简历</RouterLink></nav><RouterLink to="/account" class="sidebar-account"><span>{{ account.user.value?.username.slice(0, 1).toUpperCase() || 'U' }}</span><div>{{ account.user.value?.username || '账号设置' }}<small>账号与设置</small></div><b aria-hidden="true">⋯</b></RouterLink></footer>
    </aside>
    <div class="studio-main" :inert="mobileOpen || undefined">
      <header class="studio-toolbar"><button ref="sidebarToggle" class="mobile-menu" aria-label="展开简历与会话侧栏" :aria-expanded="mobileOpen" @click="mobileOpen = !mobileOpen">☰</button><div class="studio-breadcrumb"><span>AI 优化</span><i>/</i><strong>{{ route.path.endsWith('/photo') ? '证件照' : route.path.endsWith('/translate') ? '中英互译' : activeResume?.name || '选择简历' }}</strong></div><nav aria-label="AI 工具栏" class="studio-tools"><RouterLink :to="{ path: '/ai-tools', query: navigationQuery }" exact-active-class="tool-active">会话</RouterLink><RouterLink :to="{ path: '/ai-tools/photo', query: navigationQuery }" active-class="tool-active"><span aria-hidden="true">▣</span> 证件照</RouterLink><RouterLink :to="{ path: '/ai-tools/translate', query: navigationQuery }" active-class="tool-active"><span aria-hidden="true">文/A</span> 中英互译</RouterLink></nav></header>
      <p v-if="workspace.error.value" class="workspace-error" role="alert">{{ workspace.error.value }} <button :disabled="workspace.loading.value" @click="workspace.refresh">重新读取</button></p>
      <RouterView />
    </div>
  </section>
</template>
<style scoped src="../workspace.css"></style>
