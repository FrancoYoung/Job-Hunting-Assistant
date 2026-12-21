<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { forum, type Notice } from '../api/forum'
import ForumAvatar from './ForumAvatar.vue'
import ForumIcon from './ForumIcon.vue'

const props = defineProps<{ owner: string }>()
const emit = defineEmits<{ unread: [count: number] }>()
const notices = ref<Notice[]>([])
const failed = ref(false)
const syncFailed = ref(false)
const loading = ref(false)
const retry = ref(0)
const marking = ref(false)
const unread = computed(() => notices.value.filter(item => !item.seen))
watch(() => unread.value.length, count => emit('unread', count), { immediate: true })

watch([() => props.owner, retry], async ([owner], [previous], cleanup) => {
  let active = true
  cleanup(() => { active = false })
  if (owner !== previous) {
    notices.value = []
    marking.value = false
    syncFailed.value = false
  }
  if (!owner) return
  loading.value = true
  failed.value = false
  try {
    const items = await forum.inbox()
    if (!active) return
    notices.value = items
    syncFailed.value = false
  } catch { if (active) failed.value = true }
  finally { if (active) loading.value = false }
}, { immediate: true })

async function mark(id?: string) {
  const owner = props.owner
  const ids = unread.value.filter(n => !id || n.id === id).map(n => n.id)
  if (!ids.length || marking.value) return
  marking.value = true
  try {
    await forum.seen(ids)
    if (props.owner !== owner) return
    for (const item of notices.value) {
      if (ids.includes(item.id)) item.seen = true
    }
    syncFailed.value = false
  } catch { if (props.owner === owner) syncFailed.value = true }
  finally { if (props.owner === owner) marking.value = false }
}
</script>

<template>
  <div class="inbox">
    <div class="controls">
      <small>最近 30 条评论和回复</small>
      <button type="button" :disabled="loading || marking" @click="retry++"><ForumIcon name="refresh" />刷新消息</button>
      <button type="button" :disabled="loading || marking || !unread.length" @click="mark()">全部已读</button>
    </div>
    <p v-if="loading" role="status">正在加载消息…</p>
    <p v-else-if="failed" role="alert">消息加载失败，请刷新重试。</p>
    <p v-else-if="syncFailed" role="alert">已读状态同步失败，请重试。</p>
    <p v-else-if="!notices.length" class="empty"><ForumIcon name="bell" />收到的评论和回复会出现在这里。</p>
    <RouterLink v-for="item in notices" :key="item.id"
      :to="{ path: '/community', query: { post: item.postId, focus: item.id } }" @click="mark(item.id)">
      <ForumAvatar :author="item.author" />
      <div class="byline">
        <strong>{{ item.author }}</strong>
        <span>{{ item.directReply ? '回复了你' : '评论了你的帖子' }}</span>
        <span v-if="!item.seen" class="unread">未读</span>
        <time>{{ new Date(item.createdAt).toLocaleString('zh-CN', { dateStyle: 'medium', timeStyle: 'short' }) }}</time>
      </div>
      <span class="excerpt">{{ item.excerpt }}</span>
      <small>《{{ item.title }}》</small>
    </RouterLink>
  </div>
</template>

<style scoped>
.inbox { color: var(--forum-muted); font-size: 14px; overflow-wrap: anywhere; }
.controls, .byline { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 10px; }
.controls { margin-bottom: 12px; }
.controls small { margin-right: auto; }
small, time { font-size: 13px; }
time { margin-left: auto; }
button { display: inline-flex; align-items: center; gap: 5px; font-size: 13px; border: 0; padding: 7px 9px; background: transparent; color: var(--forum-accent); border-radius: 7px; }
button svg { width: 15px; height: 15px; }
button:enabled:hover, a:hover { background: #f6f9ff; }
a { display: grid; grid-template-columns: auto minmax(0, 1fr); gap: 7px 12px; color: inherit; text-decoration: none; border-top: 1px solid var(--forum-line); padding: 17px 4px; }
.forum-avatar { width: 34px; height: 34px; grid-row: 1 / 4; }
strong, .excerpt { color: var(--forum-ink); }
.excerpt { line-height: 1.65; }
.unread { font-size: 12px; padding: 2px 7px; background: #ebf2ff; color: var(--forum-accent); border-radius: 6px; }
.empty { text-align: center; padding: 36px 0; }
.empty svg { display: block; width: 28px; height: 28px; margin: 0 auto 12px; color: #879eb9; }
[role=alert] { color: #a82d2d; }
@media (max-width: 540px) {
  .controls small, time { width: 100%; }
  .controls button { padding: 8px 6px; }
}
</style>
